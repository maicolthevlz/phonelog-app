package com.phonelogapp.collector.probes

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState

/**
 * Comprueba contra el sistema el estado real de cada capacidad.
 *
 * Este probe es el único sitio de la app autorizado a decir que una capacidad está
 * disponible, y solo lo dice después de preguntárselo a Android. No hay caché: el usuario
 * puede retirar el Acceso de uso en Ajustes mientras la app está en segundo plano, así que
 * un estado guardado es un estado potencialmente falso.
 *
 * La diferencia entre los seis estados importa porque llevan a interfaces distintas:
 *
 * | Estado                     | Qué le ofrece la pantalla al usuario            |
 * |----------------------------|-------------------------------------------------|
 * | `AVAILABLE`                | nada: el dato está ahí                          |
 * | `REQUIRES_AUTHORIZATION`   | un atajo a Ajustes y qué se gana                |
 * | `DENIED`                   | la misma explicación, sin insistir               |
 * | `RESTRICTED_BY_ANDROID`    | por qué Android no lo permite; sin botón inútil |
 * | `UNSUPPORTED`              | que este teléfono no puede; sin botón            |
 * | `TEMPORARILY_UNAVAILABLE`  | reintentar                                       |
 */
object CapabilityRegistryProbe {

    /** El registro completo, comprobado ahora. */
    fun read(context: Context): CapabilityRegistry {
        val sdk = Build.VERSION.SDK_INT
        val usageAccess = usageAccess(context, sdk)
        return CapabilityRegistry.of(
            listOf(
                usageAccess,
                appStorageStats(context, sdk, usageAccess),
                packageInventory(context, sdk),
                deviceStorage(context, sdk),
                deviceState(sdk),
                backgroundCapture(context, sdk),
            ),
        )
    }

    /**
     * Acceso de uso. Es un permiso *appop*: no hay diálogo de runtime y el modo que devuelve
     * `AppOpsManager` distingue «todavía no» de «el usuario dijo que no», que es justo la
     * diferencia que la pantalla necesita para no volver a empujar a quien ya rechazó.
     */
    // NewApi: `sdk` es Build.VERSION.SDK_INT (inyectado para las pruebas); la llamada nueva va tras `sdk >= Q`.
    @SuppressLint("NewApi")
    private fun usageAccess(context: Context, sdk: Int): Capability {
        val appOps = context.getSystemService(AppOpsManager::class.java)
            ?: return Capability.of(
                CapabilityId.USAGE_ACCESS,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El servicio de permisos del sistema no respondió.",
                sdk,
            )

        val mode = try {
            if (sdk >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
        } catch (error: SecurityException) {
            return Capability.of(
                CapabilityId.USAGE_ACCESS,
                CapabilityState.RESTRICTED_BY_ANDROID,
                "El sistema no permite consultar este permiso en este perfil.",
                sdk,
            )
        }

        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> Capability.available(CapabilityId.USAGE_ACCESS, sdk)

            // El usuario lo apagó explícitamente (o nunca lo encendió y el OEM usa IGNORED
            // como valor inicial). Se trata como denegado: no se insiste.
            AppOpsManager.MODE_IGNORED -> Capability.of(
                CapabilityId.USAGE_ACCESS,
                CapabilityState.DENIED,
                "El Acceso de uso está desactivado para PHONELOG en Ajustes.",
                sdk,
            )

            // Política del dispositivo o perfil gestionado: conceder permisos no lo arregla.
            AppOpsManager.MODE_ERRORED -> Capability.of(
                CapabilityId.USAGE_ACCESS,
                CapabilityState.RESTRICTED_BY_ANDROID,
                "Una política del dispositivo bloquea el Acceso de uso.",
                sdk,
            )

            // MODE_DEFAULT: sin decidir. Es el estado de una instalación nueva.
            else -> Capability.of(
                CapabilityId.USAGE_ACCESS,
                CapabilityState.REQUIRES_AUTHORIZATION,
                "Hay que activar el Acceso de uso en Ajustes para ver uso y tamaño por app.",
                sdk,
            )
        }
    }

    /**
     * Tamaño por app. Depende del mismo permiso que el Acceso de uso, pero se comprueba
     * aparte porque puede fallar sola: el volumen puede no estar disponible aunque el
     * permiso esté concedido, y entonces el estado honesto es «temporalmente».
     */
    private fun appStorageStats(context: Context, sdk: Int, usageAccess: Capability): Capability {
        if (usageAccess.state() != CapabilityState.AVAILABLE) {
            // Hereda el motivo del permiso que le falta, sin repetir la comprobación.
            return Capability.of(
                CapabilityId.APP_STORAGE_STATS,
                usageAccess.state(),
                usageAccess.detail(),
                sdk,
            )
        }
        val manager = context.getSystemService(StorageStatsManager::class.java)
            ?: return Capability.of(
                CapabilityId.APP_STORAGE_STATS,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El servicio de estadísticas de almacenamiento no respondió.",
                sdk,
            )
        // El volumen de datos interno (ver nota en StorageStatsProbe).
        val uuid = StorageManager.UUID_DEFAULT
        // Comprobación real contra el propio paquete: consultarse a uno mismo no requiere
        // permiso, así que si esto falla el problema es del servicio, no del usuario.
        return try {
            manager.queryStatsForPackage(uuid, context.packageName, Process.myUserHandle())
            Capability.available(CapabilityId.APP_STORAGE_STATS, sdk)
        } catch (error: PackageManager.NameNotFoundException) {
            Capability.of(
                CapabilityId.APP_STORAGE_STATS,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El sistema no encontró el paquete al comprobar la capacidad.",
                sdk,
            )
        } catch (error: SecurityException) {
            Capability.of(
                CapabilityId.APP_STORAGE_STATS,
                CapabilityState.DENIED,
                "El sistema rechazó la consulta de tamaño por aplicación.",
                sdk,
            )
        } catch (error: RuntimeException) {
            Capability.of(
                CapabilityId.APP_STORAGE_STATS,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "La consulta de tamaño por aplicación falló en este momento.",
                sdk,
            )
        }
    }

    /**
     * Inventario de aplicaciones.
     *
     * En Android 11+ sin `QUERY_ALL_PACKAGES` la lista llega **filtrada**, y eso es
     * `RESTRICTED_BY_ANDROID`, no `AVAILABLE`: marcar como disponible una lista incompleta
     * es lo que haría que la app confundiera «ya no la veo» con «la desinstalaste».
     *
     * PHONELOG no declara `QUERY_ALL_PACKAGES` a propósito: Play lo restringe a casos de uso
     * concretos (antivirus, gestores de ficheros) y observar el propio teléfono no es uno de
     * ellos. El coste es esta limitación, y se declara en lugar de esquivarse.
     */
    // NewApi: la llamada con PackageInfoFlags va tras `sdk >= TIRAMISU`.
    @SuppressLint("NewApi")
    private fun packageInventory(context: Context, sdk: Int): Capability {
        val visible = try {
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstalledPackages(0)
            }.size
        } catch (error: RuntimeException) {
            return Capability.of(
                CapabilityId.PACKAGE_INVENTORY,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El gestor de paquetes no respondió.",
                sdk,
            )
        }

        if (sdk < Build.VERSION_CODES.R || hasQueryAllPackages(context, sdk)) {
            return Capability.available(CapabilityId.PACKAGE_INVENTORY, sdk)
        }
        return Capability.of(
            CapabilityId.PACKAGE_INVENTORY,
            CapabilityState.RESTRICTED_BY_ANDROID,
            "Android limita la lista de aplicaciones visibles: se observan $visible. " +
                "Una app ausente puede estar instalada pero oculta para PHONELOG.",
            sdk,
        )
    }

    // NewApi: la llamada con PackageInfoFlags va tras `sdk >= TIRAMISU`.
    @SuppressLint("NewApi")
    private fun hasQueryAllPackages(context: Context, sdk: Int): Boolean = try {
        val info = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        }
        info.requestedPermissions?.contains(android.Manifest.permission.QUERY_ALL_PACKAGES) == true
    } catch (error: PackageManager.NameNotFoundException) {
        false
    }

    /** Espacio del volumen de datos. No requiere permiso; puede fallar si el volumen se retira. */
    private fun deviceStorage(context: Context, sdk: Int): Capability = try {
        val path = context.filesDir ?: throw IllegalStateException("sin directorio de datos")
        val stat = android.os.StatFs(path.absolutePath)
        if (stat.blockCountLong > 0) {
            Capability.available(CapabilityId.DEVICE_STORAGE, sdk)
        } else {
            Capability.of(
                CapabilityId.DEVICE_STORAGE,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El sistema devolvió un tamaño de volumen vacío.",
                sdk,
            )
        }
    } catch (error: RuntimeException) {
        Capability.of(
            CapabilityId.DEVICE_STORAGE,
            CapabilityState.TEMPORARILY_UNAVAILABLE,
            "No se pudo medir el volumen de datos ahora mismo.",
            sdk,
        )
    } catch (error: IllegalStateException) {
        Capability.of(
            CapabilityId.DEVICE_STORAGE,
            CapabilityState.TEMPORARILY_UNAVAILABLE,
            "No se pudo medir el volumen de datos ahora mismo.",
            sdk,
        )
    }

    /** Versión, modelo, memoria y batería: campos de `Build` y servicios sin permiso. */
    private fun deviceState(sdk: Int): Capability = Capability.available(CapabilityId.DEVICE_STATE, sdk)

    /**
     * Observación en segundo plano.
     *
     * `isBackgroundRestricted` es el único indicador fiable y existe desde API 28. Cuando el
     * usuario (o el fabricante) restringe la app, WorkManager no ejecutará el trabajo
     * periódico: eso no es un permiso que se pueda pedir, así que se declara restringido en
     * lugar de ofrecer un botón que no arregla nada.
     */
    // NewApi: con `sdk < P` la función sale antes de usar isBackgroundRestricted.
    @SuppressLint("NewApi")
    private fun backgroundCapture(context: Context, sdk: Int): Capability {
        if (sdk < Build.VERSION_CODES.P) {
            // Antes de API 28 no hay forma de saberlo; no se afirma que funcione.
            return Capability.of(
                CapabilityId.BACKGROUND_CAPTURE,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "Esta versión de Android no informa de si la app está restringida.",
                sdk,
            )
        }
        val activityManager = context.getSystemService(ActivityManager::class.java)
            ?: return Capability.of(
                CapabilityId.BACKGROUND_CAPTURE,
                CapabilityState.TEMPORARILY_UNAVAILABLE,
                "El servicio de actividad no respondió.",
                sdk,
            )
        return if (activityManager.isBackgroundRestricted) {
            Capability.of(
                CapabilityId.BACKGROUND_CAPTURE,
                CapabilityState.RESTRICTED_BY_ANDROID,
                "La app está restringida en segundo plano: solo se capturará al abrirla.",
                sdk,
            )
        } else {
            Capability.available(CapabilityId.BACKGROUND_CAPTURE, sdk)
        }
    }
}
