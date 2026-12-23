package com.phonelogapp.collector.probes

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs

/** Estado del dispositivo observable sin permisos (P4: los permisos son opcionales). */
data class Device(
    val manufacturer: String?,
    val model: String?,
    val androidRelease: String?,
    val sdkInt: Int?,
    val securityPatch: String?,
    val storage: Storage?,
    val memory: Memory?,
    val battery: Battery?,
) {
    data class Storage(val totalBytes: Long, val freeBytes: Long)

    data class Memory(val totalBytes: Long, val availBytes: Long, val lowMemory: Boolean)

    data class Battery(val levelPercent: Int, val charging: Boolean, val cycleCount: Int?)
}

object DeviceProbe {

    fun read(context: Context): Device = Device(
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        androidRelease = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
        securityPatch = Build.VERSION.SECURITY_PATCH.ifBlank { null },
        storage = storage(context),
        memory = memory(context),
        battery = battery(context),
    )

    /** StatFs no requiere ningún permiso: el espacio libre es directamente observable. */
    private fun storage(context: Context): Device.Storage? = try {
        val stat = StatFs(context.filesDir.absolutePath)
        Device.Storage(totalBytes = stat.totalBytes, freeBytes = stat.availableBytes)
    } catch (error: IllegalArgumentException) {
        // Un volumen sin sistema de ficheros legible: se declara no observable, no se inventa.
        null
    }

    private fun memory(context: Context): Device.Memory? {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return Device.Memory(
            totalBytes = info.totalMem,
            availBytes = info.availMem,
            lowMemory = info.lowMemory,
        )
    }

    /**
     * La batería se lee del broadcast *sticky* `ACTION_BATTERY_CHANGED`: con `null` como
     * receptor no se registra nada ni se pide permiso, solo se recoge la última lectura.
     */
    private fun battery(context: Context): Device.Battery? {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) {
            return null
        }
        val statusCode = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
            statusCode == BatteryManager.BATTERY_STATUS_FULL
        // `> 0` y no `>= 0`: `EXTRA_CYCLE_COUNT` existe desde API 34, pero un fabricante que
        // no lo alimenta deja el extra a cero en lugar de omitirlo. Un teléfono que ya se ha
        // cargado alguna vez no tiene cero ciclos, así que ese cero es «no declarado», y
        // enseñarlo como dato sería inventarse una medición. Mismo criterio que
        // `firstInstallTime` en el inventario de paquetes.
        val cycleCount = if (Build.VERSION.SDK_INT >= 34) {
            status.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1).takeIf { it > 0 }
        } else {
            null
        }
        return Device.Battery(
            levelPercent = level * 100 / scale,
            charging = charging,
            cycleCount = cycleCount,
        )
    }
}
