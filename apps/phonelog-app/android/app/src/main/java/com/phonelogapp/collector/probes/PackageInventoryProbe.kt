package com.phonelogapp.collector.probes

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

/**
 * Inventario de paquetes visibles para la app.
 *
 * R5: en Android 11+ esta lista puede estar **filtrada**; no es "todas las apps del
 * teléfono", es "todas las que el sistema deja ver". El snapshot declara la capacidad
 * (`packageVisibility`) para que nadie lea la ausencia de una app como desinstalación.
 */
data class InventoryApp(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long?,
    val firstInstallTime: Long?,
    val lastUpdateTime: Long?,
)

object PackageInventoryProbe {

    /**
     * @param knownLabels etiquetas ya observadas, por paquete, con la versión en la que se
     *     leyeron. Cuando la versión coincide se reutiliza la etiqueta en lugar de abrir el
     *     APK para leerla: `loadLabel()` costaba 3.971 ms con 255 paquetes, y el nombre
     *     visible de una app no cambia sin cambiar su versión. Vacío en la primera captura,
     *     que es la única que paga el precio completo.
     */
    fun read(
        context: Context,
        knownLabels: Map<String, Pair<Long?, String>> = emptyMap(),
    ): List<InventoryApp> {
        val pm = context.packageManager
        val packages = installedPackages(pm)
        return packages
            .map { info -> toInventoryApp(pm, info, knownLabels) }
            .sortedBy { it.label.lowercase() }
    }

    private fun installedPackages(pm: PackageManager): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }

    private fun toInventoryApp(
        pm: PackageManager,
        info: PackageInfo,
        knownLabels: Map<String, Pair<Long?, String>>,
    ): InventoryApp {
        val version = versionCode(info)
        val cached = knownLabels[info.packageName]
        // Solo vale si la versión es la misma: una actualización puede renombrar la app, y
        // enseñar el nombre viejo sería peor que pagar la lectura.
        val label = if (cached != null && cached.first == version) {
            cached.second
        } else {
            info.applicationInfo?.loadLabel(pm)?.toString()
        }
        return InventoryApp(
            packageName = info.packageName,
            label = label?.takeIf { it.isNotBlank() } ?: info.packageName,
            versionName = info.versionName,
            versionCode = version,
            // `0` significa "no declarado" en PackageInfo: se traduce a no observable.
            firstInstallTime = info.firstInstallTime.takeIf { it > 0 },
            lastUpdateTime = info.lastUpdateTime.takeIf { it > 0 },
        )
    }

    private fun versionCode(info: PackageInfo): Long? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
}
