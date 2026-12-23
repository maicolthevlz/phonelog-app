package com.phonelogapp.collector

import android.content.Context
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.diff.DiffEngine
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.BatteryInfo
import com.phonelog.core.model.Confidence
import com.phonelog.core.model.DeviceState
import com.phonelog.core.model.MemoryInfo
import com.phonelog.core.model.Observation
import com.phonelog.core.model.Snapshot
import com.phonelog.core.model.StorageInfo
import com.phonelogapp.BuildConfig
import com.phonelogapp.collector.probes.CapabilityRegistryProbe
import com.phonelogapp.collector.probes.DeviceProbe
import com.phonelogapp.collector.probes.PackageInventoryProbe
import com.phonelogapp.collector.probes.StorageStatsProbe
import com.phonelogapp.collector.probes.UsageStatsProbe
import com.phonelogapp.collector.store.CaptureStatus
import com.phonelogapp.collector.store.CaptureTrigger
import com.phonelogapp.collector.store.SnapshotRepository
import java.time.Instant
import java.time.ZoneId

/** Lo que una captura produjo, incluido lo que no se pudo leer. */
data class CaptureOutcome(
    val snapshot: Snapshot?,
    val registry: CapabilityRegistry,
    val status: CaptureStatus,
    val changes: List<ChangeEvent>,
    val partialErrors: List<String>,
)

/**
 * Orquesta una captura y la persiste.
 *
 * Reglas que cumple, y que son las mismas que ya regían el colector original:
 *
 *  - **Un campo sin fuente no se rellena.** Si falta un permiso o una lectura falla, el campo
 *    viaja como `null` («no observable»), nunca como `0`.
 *  - **Una captura nunca falla entera por una lectura.** Cada probe se aísla; lo que falla se
 *    registra en `partialErrors` y la captura se guarda con estado `PARTIAL`.
 *  - **Nada de esto corre en el hilo principal.** El llamador (el puente o el worker) ya está
 *    en un hilo de trabajo; aquí solo se encadenan lecturas.
 *
 * La diferencia con la versión anterior es que ahora produce `Snapshot` de `phonelog-core` en
 * lugar de `JSONObject`, y eso permite que el motor canónico de cambios corra **en el
 * dispositivo** justo después de capturar, sin duplicar reglas de diff en Kotlin.
 */
class CaptureService(
    private val context: Context,
    private val repository: SnapshotRepository = SnapshotRepository.shared(context),
) {

    private val diffEngine = DiffEngine()

    /**
     * Captura, guarda y calcula los cambios contra el historial.
     *
     * @param trigger de dónde vino la captura; queda registrado para explicar los huecos
     */
    fun capture(trigger: CaptureTrigger, now: Instant = Instant.now()): CaptureOutcome {
        val attemptId = repository.beginAttempt(trigger, now)
        val partialErrors = mutableListOf<String>()

        try {
            val timings = Timings()

            val registry = timings.phase("capabilities") { CapabilityRegistryProbe.read(context) }

            // Las etiquetas de la captura anterior evitan releer el APK de cada paquete.
            val knownLabels = timings.phase("labels") {
                guard(partialErrors, "apps[].labelCache") { repository.knownLabels() } ?: emptyMap()
            }

            val inventory = timings.phase("inventory") {
                guard(partialErrors, "apps") {
                    PackageInventoryProbe.read(context, knownLabels)
                } ?: emptyList()
            }

            // El almacenamiento por app es la lectura cara: solo se pide si la capacidad está
            // comprobada como disponible.
            val storageByPackage = timings.phase("storageStats") {
                if (registry.isAvailable(CapabilityId.APP_STORAGE_STATS)) {
                    guard(partialErrors, "apps[].storageBytes") {
                        StorageStatsProbe.read(context, inventory.map { it.packageName })
                    } ?: emptyMap()
                } else {
                    emptyMap()
                }
            }

            // El uso declarado es el de la ventana «desde la captura anterior»: es lo que
            // convierte capturas sueltas en un historial comparable.
            val windowFrom = repository.lastCapturedAt() ?: now.minusSeconds(FALLBACK_WINDOW_SECONDS)
            val usageByPackage = timings.phase("usage") {
                if (registry.isAvailable(CapabilityId.USAGE_ACCESS)) {
                    guard(partialErrors, "apps[].foregroundMillis") {
                        UsageStatsProbe.read(context, windowFrom, now)
                    } ?: emptyMap()
                } else {
                    emptyMap()
                }
            }

            val device = timings.phase("device") {
                guard(partialErrors, "device") { DeviceProbe.read(context) }
            }

            val snapshot = Snapshot(
                SCHEMA_VERSION,
                idFor(now),
                now,
                deviceState(device),
                registry.toSnapshotCapabilities(),
                inventory.map { app ->
                    val storage = storageByPackage[app.packageName]
                    val usage = usageByPackage[app.packageName]
                    AppEntry(
                        app.packageName,
                        app.label,
                        app.versionName,
                        app.versionCode,
                        app.firstInstallTime?.let(Instant::ofEpochMilli),
                        app.lastUpdateTime?.let(Instant::ofEpochMilli),
                        storage?.appBytes,
                        storage?.dataBytes,
                        storage?.cacheBytes,
                        usage?.foregroundMillis,
                        usage?.lastTimeUsed?.let(Instant::ofEpochMilli),
                    )
                },
                observations(registry),
            )

            val status = if (partialErrors.isEmpty()) CaptureStatus.COMPLETE else CaptureStatus.PARTIAL
            timings.phase("save") { repository.save(snapshot, registry, status, partialErrors) }

            // El motor canónico, en el dispositivo: se compara la captura nueva contra las
            // últimas, que es todo lo que necesita. Los cambios anteriores ya están guardados;
            // recalcular el historial entero aquí hacía más cara cada captura que la anterior.
            val changes = timings.phase("diff") {
                guard(partialErrors, "changes") {
                    diffEngine.latestChanges(repository.listRecent(diffEngine.latestWindow()), now)
                } ?: emptyList()
            }
            if (changes.isNotEmpty()) {
                timings.phase("saveChanges") { repository.saveChanges(changes, now) }
            }

            timings.log()
            repository.finishAttempt(attemptId, status, Instant.now(), snapshot.id(), null)
            return CaptureOutcome(snapshot, registry, status, changes, partialErrors)
        } catch (error: Throwable) {
            // Un fallo completo también se registra: es lo que distingue «Android no me dejó»
            // de «nadie abrió la app» cuando luego se explica un hueco.
            repository.finishAttempt(
                attemptId,
                CaptureStatus.FAILED,
                Instant.now(),
                null,
                error.message ?: error.javaClass.simpleName,
            )
            throw error
        }
    }

    fun repository(): SnapshotRepository = repository

    /**
     * Ejecuta una lectura aislada. Lo que falla se anota y devuelve `null`, en lugar de tumbar
     * la captura entera: media captura honesta vale más que ninguna.
     */
    private fun <T> guard(errors: MutableList<String>, field: String, block: () -> T): T? = try {
        block()
    } catch (error: SecurityException) {
        errors.add("$field: permiso retirado durante la captura")
        null
    } catch (error: RuntimeException) {
        errors.add("$field: ${error.javaClass.simpleName}")
        null
    }

    private fun deviceState(device: com.phonelogapp.collector.probes.Device?): DeviceState =
        DeviceState(
            device?.manufacturer,
            device?.model,
            device?.androidRelease,
            device?.sdkInt,
            device?.securityPatch,
            device?.storage?.let { StorageInfo(it.totalBytes, it.freeBytes) },
            device?.memory?.let { MemoryInfo(it.totalBytes, it.availBytes, it.lowMemory) },
            device?.battery?.let { BatteryInfo(it.levelPercent, it.charging, it.cycleCount) },
        )

    /**
     * Procedencia de cada familia de datos, calculada de la captura real.
     *
     * Cuando una capacidad falta, la observación lo dice con el motivo que dio el sistema, en
     * lugar de desaparecer del snapshot.
     */
    private fun observations(registry: CapabilityRegistry): List<Observation> {
        val observations = mutableListOf(
            Observation(
                "device.storage.freeBytes",
                "StatFs",
                Confidence.ALTA,
                "Medición directa en el instante de la captura.",
            ),
            Observation("device.memory", "ActivityManager.MemoryInfo", Confidence.ALTA, "Medición directa."),
            Observation(
                "device.battery",
                "BatteryManager (ACTION_BATTERY_CHANGED)",
                Confidence.ALTA,
                "Lectura pegajosa del sistema; no requiere permiso.",
            ),
            Observation(
                "apps[].versionName",
                "PackageManager",
                Confidence.ALTA,
                "lastUpdateTime lo proporciona el sistema.",
            ),
            Observation(
                "capabilities.usageAccess",
                "AppOpsManager",
                Confidence.ALTA,
                "Estado declarado por el sistema.",
            ),
        )

        val storageStats = registry.get(CapabilityId.APP_STORAGE_STATS)
        observations.add(
            Observation(
                "apps[].storageBytes",
                "StorageStatsManager",
                if (storageStats.usable()) Confidence.MEDIA else Confidence.BAJA,
                if (storageStats.usable()) {
                    "Agregado por intervalos; no hay instante exacto por sesión."
                } else {
                    storageStats.detail()
                },
            ),
        )

        val usageAccess = registry.get(CapabilityId.USAGE_ACCESS)
        observations.add(
            Observation(
                "apps[].foregroundMillis",
                "UsageStatsManager",
                if (usageAccess.usable()) Confidence.MEDIA else Confidence.BAJA,
                if (usageAccess.usable()) {
                    "Datos agregados por intervalo; Android puede descartar eventos."
                } else {
                    usageAccess.detail()
                },
            ),
        )

        val inventory = registry.get(CapabilityId.PACKAGE_INVENTORY)
        observations.add(
            Observation(
                "apps[]",
                "PackageManager.getInstalledPackages",
                if (inventory.usable()) Confidence.ALTA else Confidence.MEDIA,
                if (inventory.usable()) {
                    "Inventario completo."
                } else {
                    inventory.detail()
                },
            ),
        )
        return observations
    }

    /**
     * Cronómetro por fase de la captura.
     *
     * Existe porque «la captura tarda 12 s» no dice qué optimizar: el reparto entre leer el
     * inventario, pedir tamaños a `StorageStatsManager` y escribir en SQLite es lo que decide
     * dónde merece la pena trabajar. Solo se escribe en compilaciones de depuración.
     */
    private class Timings {
        private val phases = LinkedHashMap<String, Long>()

        fun <T> phase(name: String, block: () -> T): T {
            val started = System.nanoTime()
            try {
                return block()
            } finally {
                phases[name] = (System.nanoTime() - started) / 1_000_000L
            }
        }

        fun log() {
            if (!BuildConfig.DEBUG) return
            val total = phases.values.sum()
            val detail = phases.entries.joinToString(" ") { "${it.key}=${it.value}ms" }
            android.util.Log.d(TAG, "captura total=${total}ms $detail")
        }
    }

    private fun idFor(instant: Instant): String =
        "snp_" + ISO.format(instant.atZone(ZoneId.of("UTC")).toLocalDateTime()).replace(":", "-")

    companion object {
        private const val TAG = "PhonelogCapture"

        const val SCHEMA_VERSION = "1.0"

        /** Ventana de uso de la primera captura, cuando no hay anterior con la que acotarla. */
        private const val FALLBACK_WINDOW_SECONDS = 24L * 60L * 60L

        private val ISO: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
    }
}
