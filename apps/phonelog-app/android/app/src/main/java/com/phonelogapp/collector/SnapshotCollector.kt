package com.phonelogapp.collector

import android.content.Context
import com.phonelogapp.collector.probes.CapabilityProbe
import com.phonelogapp.collector.probes.Capabilities
import com.phonelogapp.collector.probes.Device
import com.phonelogapp.collector.probes.DeviceProbe
import com.phonelogapp.collector.probes.InventoryApp
import com.phonelogapp.collector.probes.PackageInventoryProbe
import com.phonelogapp.collector.probes.StorageStatsProbe
import com.phonelogapp.collector.probes.Usage
import com.phonelogapp.collector.probes.UsageStatsProbe
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Orquesta una captura completa y la serializa al contrato del snapshot.
 *
 * Reglas que cumple, y que no son negociables:
 *
 * - **Un campo sin fuente no se rellena**: si falta un permiso o una lectura falla, el
 *   campo viaja como `null` ("no observable"), nunca como `0` (P5).
 * - **Ninguna lectura lenta en el hilo de UI**: el módulo ejecuta `capture()` en su
 *   propio executor; aquí solo se encadenan lecturas que ya son de fondo.
 * - **Una captura nunca falla entera por una lectura**: los probes devuelven resultado
 *   parcial y `observations` declara qué se pudo observar.
 */
object SnapshotCollector {

    private const val SCHEMA_VERSION = "1.0"
    private const val FALLBACK_WINDOW_SECONDS = 24L * 60L * 60L

    /**
     * @param store almacén usado para saber cuándo fue la captura anterior (ventana de uso).
     */
    fun capture(context: Context, store: SnapshotStore): JSONObject {
        val capturedAt = Instant.now()
        val capabilities = CapabilityProbe.read(context)
        val inventory = PackageInventoryProbe.read(context)

        // El almacenamiento por app es la lectura cara: solo se pide si hay permiso.
        val storageByPackage = if (capabilities.appStorageStats) {
            StorageStatsProbe.read(context, inventory.map { it.packageName })
        } else {
            emptyMap()
        }

        // El uso declarado es el de la ventana "desde la captura anterior": es lo que
        // convierte capturas sueltas en un historial comparable.
        val windowFrom = store.lastCapturedAt() ?: capturedAt.minusSeconds(FALLBACK_WINDOW_SECONDS)
        val usageByPackage = if (capabilities.usageAccess) {
            UsageStatsProbe.read(context, windowFrom, capturedAt)
        } else {
            emptyMap()
        }

        val iso = SnapshotStore.formatter.format(capturedAt)
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("id", "snp_" + iso.replace(":", "-"))
            .put("capturedAt", iso)
            .put("device", deviceJson(DeviceProbe.read(context)))
            .put("capabilities", capabilitiesJson(capabilities))
            .put("apps", appsJson(inventory, storageByPackage, usageByPackage))
            .put("observations", observationsJson(capabilities))
    }

    // ── Serialización ─────────────────────────────────────────────────────────

    /** Capacidades en el formato del contrato; también lo usa `getCapabilities()`. */
    fun capabilitiesJson(capabilities: Capabilities): JSONObject = JSONObject()
        .put("usageAccess", capabilities.usageAccess)
        .put("appStorageStats", capabilities.appStorageStats)
        .put("packageVisibility", capabilities.packageVisibility)

    private fun deviceJson(device: Device): JSONObject = JSONObject()
        .put("manufacturer", device.manufacturer)
        .put("model", device.model)
        .put("androidRelease", device.androidRelease)
        .putOrNull("sdkInt", device.sdkInt)
        .put("securityPatch", device.securityPatch)
        .putOrNull(
            "storage",
            device.storage?.let { storage ->
                JSONObject()
                    .put("totalBytes", storage.totalBytes)
                    .put("freeBytes", storage.freeBytes)
            },
        )
        .putOrNull(
            "memory",
            device.memory?.let { memory ->
                JSONObject()
                    .put("totalBytes", memory.totalBytes)
                    .put("availBytes", memory.availBytes)
                    .put("lowMemory", memory.lowMemory)
            },
        )
        .putOrNull(
            "battery",
            device.battery?.let { battery ->
                JSONObject()
                    .put("levelPercent", battery.levelPercent)
                    .put("charging", battery.charging)
                    .putOrNull("cycleCount", battery.cycleCount)
            },
        )

    private fun appsJson(
        inventory: List<InventoryApp>,
        storageByPackage: Map<String, com.phonelogapp.collector.probes.AppStorage>,
        usageByPackage: Map<String, Usage>,
    ): JSONArray {
        val apps = JSONArray()
        for (app in inventory) {
            val storage = storageByPackage[app.packageName]
            val usage = usageByPackage[app.packageName]
            apps.put(
                JSONObject()
                    .put("packageName", app.packageName)
                    .put("label", app.label)
                    .put("versionName", app.versionName)
                    .putOrNull("versionCode", app.versionCode)
                    .putOrNull("firstInstallTime", app.firstInstallTime?.let(::isoOrNull))
                    .putOrNull("lastUpdateTime", app.lastUpdateTime?.let(::isoOrNull))
                    .putOrNull("storageBytes", storage?.appBytes)
                    .putOrNull("dataBytes", storage?.dataBytes)
                    .putOrNull("cacheBytes", storage?.cacheBytes)
                    .putOrNull("foregroundMillis", usage?.foregroundMillis)
                    .putOrNull("lastTimeUsed", usage?.lastTimeUsed?.let(::isoOrNull))
            )
        }
        return apps
    }

    /**
     * Procedencia de cada familia de datos, calculada de la captura real: cuando un
     * permiso falta, la observación lo dice en lugar de desaparecer (P3).
     */
    private fun observationsJson(capabilities: Capabilities): JSONArray {
        val observations = JSONArray()
            .put(
                observation(
                    "device.storage.freeBytes",
                    "StatFs",
                    "alta",
                    "Medición directa en el instante de la captura.",
                ),
            )
            .put(observation("device.memory", "ActivityManager.MemoryInfo", "alta", "Medición directa."))
            .put(
                observation(
                    "device.battery",
                    "BatteryManager (ACTION_BATTERY_CHANGED)",
                    "alta",
                    "Lectura pegajosa del sistema; no requiere permiso.",
                ),
            )
            .put(observation("apps[].versionName", "PackageManager", "alta", "lastUpdateTime lo proporciona el sistema."))
            .put(observation("capabilities.usageAccess", "AppOpsManager", "alta", "Estado declarado por el sistema."))

        observations.put(
            if (capabilities.appStorageStats) {
                observation(
                    "apps[].storageBytes",
                    "StorageStatsManager",
                    "media",
                    "Agregado por intervalos; no hay instante exacto por sesión.",
                )
            } else {
                observation(
                    "apps[].storageBytes",
                    "StorageStatsManager",
                    "baja",
                    "Sin Acceso de uso: el campo llega como no disponible.",
                )
            },
        )
        observations.put(
            if (capabilities.usageAccess) {
                observation(
                    "apps[].foregroundMillis",
                    "UsageStatsManager",
                    "media",
                    "Datos agregados por intervalo; Android puede descartar eventos.",
                )
            } else {
                observation(
                    "apps[].foregroundMillis",
                    "UsageStatsManager",
                    "baja",
                    "Sin Acceso de uso: el campo llega como no disponible.",
                )
            },
        )
        return observations
    }

    private fun observation(field: String, source: String, confidence: String, note: String?): JSONObject =
        JSONObject()
            .put("field", field)
            .put("source", source)
            .put("confidence", confidence)
            .putOrNull("note", note)

    private fun isoOrNull(millis: Long): String = SnapshotStore.formatter.format(Instant.ofEpochMilli(millis))

    /** `null` significa "no observable": en JSON viaja como `null`, no como clave ausente. */
    private fun JSONObject.putOrNull(name: String, value: Any?): JSONObject = put(name, value ?: JSONObject.NULL)
}
