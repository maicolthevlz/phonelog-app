package com.phonelogapp.collector.probes

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process

/**
 * Estado de las capacidades de observación, tal y como lo declara el sistema.
 *
 * No se deduce ni se asume: `usageAccess` se consulta a `AppOpsManager` en cada captura
 * porque el usuario puede retirarlo en cualquier momento desde Ajustes.
 */
data class Capabilities(
    val usageAccess: Boolean,
    val appStorageStats: Boolean,
    val packageVisibility: String, // "filtered" | "all"
)

object CapabilityProbe {

    /** `AppOpsManager.OPSTR_GET_USAGE_STATS` concedido por el usuario en Ajustes (R3). */
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun read(context: Context): Capabilities {
        val usageAccess = hasUsageAccess(context)
        return Capabilities(
            usageAccess = usageAccess,
            // R4: StorageStatsManager usa *el mismo* permiso que UsageStatsManager.
            appStorageStats = usageAccess,
            packageVisibility = packageVisibility(context),
        )
    }

    /**
     * R5: desde Android 11 la visibilidad de paquetes está filtrada salvo que el manifiesto
     * declare `QUERY_ALL_PACKAGES` (y Play lo apruebe). Se decide leyendo el manifiesto real
     * en lugar de estimarlo.
     */
    private fun packageVisibility(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "all"
        }
        val requested = requestedPermissions(context)
        return if (requested.contains(android.Manifest.permission.QUERY_ALL_PACKAGES)) {
            "all"
        } else {
            "filtered"
        }
    }

    private fun requestedPermissions(context: Context): Array<String> {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        }
        return info.requestedPermissions ?: emptyArray()
    }
}
