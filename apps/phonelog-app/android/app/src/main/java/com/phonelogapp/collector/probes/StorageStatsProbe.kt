package com.phonelogapp.collector.probes

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.storage.StorageManager
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Almacenamiento por aplicación (app + datos + caché), agregado por el sistema. */
data class AppStorage(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long)

/**
 * Almacenamiento por paquete (R4): usa `StorageStatsManager.queryStatsForPackage`. La
 * documentación de Android es explícita: **su propio paquete no requiere permiso**;
 * consultar cualquier otro exige `PACKAGE_USAGE_STATS` y lanza `SecurityException` sin él.
 * PHONELOG no tiene caso de uso para su propio tamaño, así que sin permiso devuelve vacío.
 *
 * Es la lectura más lenta de la captura — la propia documentación avisa de que "puede tardar
 * varios segundos" y debe hacerse en un hilo de trabajo: se ejecuta siempre fuera del hilo
 * principal y un paquete que falla no tumba la captura — se devuelve resultado parcial y
 * cada campo ausente viaja como no observable.
 */
object StorageStatsProbe {

    /**
     * Hilos que consultan en paralelo.
     *
     * Medido en un Galaxy A14 (Android 15, 255 paquetes): en serie esta fase costaba
     * 7.144 ms, el 62% de la captura entera. Cada `queryStatsForPackage` es una llamada
     * Binder al `system_server` que pasa la mayor parte del tiempo esperando E/S, así que
     * son independientes y se solapan bien. Cuatro es deliberadamente conservador: el pool
     * de hilos Binder del sistema es compartido con el resto del teléfono y saturarlo para
     * medir tamaños de apps sería justo el tipo de abuso que esta app no debe cometer.
     */
    private const val PARALLELISM = 4

    fun read(context: Context, packageNames: List<String>): Map<String, AppStorage> {
        if (!CapabilityProbe.hasUsageAccess(context)) {
            return emptyMap()
        }
        val manager = context.getSystemService(StorageStatsManager::class.java) ?: return emptyMap()
        // `UUID_DEFAULT` es el volumen de datos interno, que es donde vive todo lo que
        // PHONELOG observa. `StorageManager` no expone una propiedad `uuid`: el UUID de un
        // volumen concreto se obtiene con `getUuidForPath`, y para el volumen por defecto
        // esta constante existe desde API 26 (nuestro mínimo).
        val uuid = StorageManager.UUID_DEFAULT
        val user = Process.myUserHandle()
        // Concurrente porque la escriben los hilos del pool: cada uno toca su propia clave,
        // pero el mapa en sí tiene que soportar inserciones simultáneas.
        val result = ConcurrentHashMap<String, AppStorage>()

        if (packageNames.size < PARALLELISM) {
            packageNames.forEach { queryInto(manager, uuid, user, it, result) }
            return result
        }

        val pool = Executors.newFixedThreadPool(PARALLELISM) { runnable ->
            Thread(runnable, "phonelog-storage").apply { isDaemon = true }
        }
        try {
            val tasks = packageNames.map { packageName ->
                Callable { queryInto(manager, uuid, user, packageName, result) }
            }
            // `invokeAll` espera a que terminen todas; cada tarea ya se traga lo suyo, así
            // que ninguna propaga una excepción que pudiera tumbar la captura.
            pool.invokeAll(tasks)
        } catch (error: InterruptedException) {
            // Si el hilo de captura se interrumpe, se devuelve lo que se alcanzó a leer y
            // se restaura la marca para que quien esté por encima la vea.
            Thread.currentThread().interrupt()
        } finally {
            pool.shutdownNow()
        }
        return result
    }

    /** Una consulta aislada: lo que falla se omite, nunca tumba la captura. */
    private fun queryInto(
        manager: StorageStatsManager,
        uuid: java.util.UUID,
        user: android.os.UserHandle,
        packageName: String,
        result: MutableMap<String, AppStorage>,
    ) {
        try {
            val stats = manager.queryStatsForPackage(uuid, packageName, user)
            result[packageName] = AppStorage(
                appBytes = stats.appBytes,
                dataBytes = stats.dataBytes,
                cacheBytes = stats.cacheBytes,
            )
        } catch (error: PackageManager.NameNotFoundException) {
            // El paquete desapareció entre el inventario y la consulta: se omite.
        } catch (error: SecurityException) {
            // El permiso se retiró a mitad de la captura: se conserva lo ya leído.
        } catch (error: RuntimeException) {
            // Parcial a propósito: una app problemática no rompe la captura entera.
        }
    }
}
