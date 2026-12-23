package com.phonelogapp.collector

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.WritableArray
import com.facebook.react.bridge.WritableMap
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.compare.AppComparison
import com.phonelog.core.compare.ComparisonResult
import com.phonelog.core.compare.Coverage
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.focus.DistractionLoop
import com.phonelog.core.insight.Insight
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.Snapshot
import com.phonelog.core.timeline.ChangeCategory
import com.phonelog.core.timeline.TimelinePage
import com.phonelog.core.timeline.TimelineSection
import com.phonelogapp.collector.store.SnapshotRepository
import java.time.Instant

/**
 * Serialización de los tipos de `phonelog-core` al puente de React Native.
 *
 * Es la única frontera donde el modelo canónico se convierte en algo que JavaScript entiende,
 * y mantiene dos invariantes del contrato:
 *
 *  - **`null` viaja como `null`.** Un campo no observable llega al cliente como `null`
 *    explícito, no como clave ausente ni como cero. El tipo TypeScript es `number | null` y
 *    esta capa es la que lo hace cierto.
 *  - **Los instantes viajan como ISO-8601 en UTC.** El cliente formatea en es-ES con la zona
 *    del dispositivo; el transporte no lleva zona para que no haya dos fuentes de verdad.
 *
 * Los enteros grandes van como `double`: los tamaños en bytes que maneja la app (≤ 2^53) no
 * pierden precisión.
 */
internal object CoreWire {

    fun capability(capability: Capability): WritableMap = Arguments.createMap().apply {
        putString("id", capability.id().wire())
        putString("label", capability.id().label())
        putString("grants", capability.id().grants())
        putString("state", capability.state().wire())
        putString("detail", capability.detail())
        putBoolean("available", capability.usable())
        // Lo que decide si la pantalla ofrece un atajo a Ajustes. Se calcula en el núcleo
        // para que el cliente no tenga que conocer la semántica de los seis estados.
        putBoolean("actionable", capability.actionable())
        putInt("checkedAtSdkInt", capability.checkedAtSdkInt())
    }

    fun registry(registry: CapabilityRegistry): WritableMap = Arguments.createMap().apply {
        val list = Arguments.createArray()
        registry.all().forEach { list.pushMap(capability(it)) }
        putArray("capabilities", list)
        putBoolean("degraded", registry.degraded())
        // Proyección al contrato de snapshot: lo que ya consumen las pantallas existentes.
        val snapshotView = registry.toSnapshotCapabilities()
        putBoolean("usageAccess", snapshotView.usageAccess())
        putBoolean("appStorageStats", snapshotView.appStorageStats())
        putString("packageVisibility", snapshotView.packageVisibility().wire())
    }

    fun snapshot(snapshot: Snapshot): WritableMap = Arguments.createMap().apply {
        putString("schemaVersion", snapshot.schemaVersion())
        putString("id", snapshot.id())
        putString("capturedAt", iso(snapshot.capturedAt()))
        putMap("device", device(snapshot))
        putMap(
            "capabilities",
            Arguments.createMap().apply {
                val capabilities = snapshot.capabilities()
                putBoolean("usageAccess", capabilities?.usageAccess() == true)
                putBoolean("appStorageStats", capabilities?.appStorageStats() == true)
                putString("packageVisibility", capabilities?.packageVisibility()?.wire() ?: "filtered")
            },
        )
        val apps = Arguments.createArray()
        snapshot.apps().forEach { apps.pushMap(app(it)) }
        putArray("apps", apps)
        val observations = Arguments.createArray()
        snapshot.observations().forEach { observation ->
            observations.pushMap(
                Arguments.createMap().apply {
                    putString("field", observation.field())
                    putString("source", observation.source())
                    putString("confidence", observation.confidence().wire())
                    putStringOrNull("note", observation.note())
                },
            )
        }
        putArray("observations", observations)
    }

    /** Cabecera de una captura: lo que pide el arranque, sin sus aplicaciones. */
    fun summary(summary: SnapshotRepository.SnapshotSummary): WritableMap =
        Arguments.createMap().apply {
            putString("id", summary.id)
            putString("capturedAt", iso(summary.capturedAt))
            putString("status", summary.status.name)
            putDoubleOrNull("storageTotalBytes", summary.storageTotalBytes?.toDouble())
            putDoubleOrNull("storageFreeBytes", summary.storageFreeBytes?.toDouble())
            putDoubleOrNull("batteryLevel", summary.batteryLevel?.toDouble())
            putBoolean("batteryCharging", summary.batteryCharging == true)
            putDoubleOrNull("batteryCycles", summary.batteryCycles?.toDouble())
            putInt("appCount", summary.appCount)
            putDoubleOrNull("usageMillis", summary.usageTotalMillis?.toDouble())
            putBoolean("usageAccess", summary.usageAccess)
        }

    fun appPoint(point: SnapshotRepository.AppPoint): WritableMap = Arguments.createMap().apply {
        putString("capturedAt", iso(point.capturedAt))
        putStringOrNull("versionName", point.versionName)
        putDoubleOrNull("storageBytes", point.storageBytes?.toDouble())
        putDoubleOrNull("foregroundMillis", point.foregroundMillis?.toDouble())
    }

    /**
     * Un bucle de distracción. `ongoing` dice si sigue abierto ahora mismo; las apps van de
     * más visitada a menos, cada una con sus visitas y su tiempo dentro del bucle.
     */
    fun loop(loop: DistractionLoop, ongoing: Boolean): WritableMap = Arguments.createMap().apply {
        putString("start", iso(loop.start()))
        putString("end", iso(loop.end()))
        putInt("hops", loop.hops())
        putInt("returns", loop.returns())
        putDouble("durationMillis", loop.durationMillis().toDouble())
        putBoolean("ongoing", ongoing)
        val apps = Arguments.createArray()
        loop.apps().forEach { app ->
            apps.pushMap(Arguments.createMap().apply {
                putString("packageName", app.packageName())
                putInt("visits", app.visits())
                putDouble("foregroundMillis", app.foregroundMillis().toDouble())
            })
        }
        putArray("apps", apps)
    }

    private fun device(snapshot: Snapshot): WritableMap = Arguments.createMap().apply {
        val device = snapshot.device()
        putStringOrNull("manufacturer", device?.manufacturer())
        putStringOrNull("model", device?.model())
        putStringOrNull("androidRelease", device?.androidRelease())
        putDoubleOrNull("sdkInt", device?.sdkInt()?.toDouble())
        putStringOrNull("securityPatch", device?.securityPatch())
        val storage = device?.storage()
        if (storage == null) {
            putNull("storage")
        } else {
            putMap(
                "storage",
                Arguments.createMap().apply {
                    putDoubleOrNull("totalBytes", storage.totalBytes()?.toDouble())
                    putDoubleOrNull("freeBytes", storage.freeBytes()?.toDouble())
                },
            )
        }
        val memory = device?.memory()
        if (memory == null) {
            putNull("memory")
        } else {
            putMap(
                "memory",
                Arguments.createMap().apply {
                    putDoubleOrNull("totalBytes", memory.totalBytes()?.toDouble())
                    putDoubleOrNull("availBytes", memory.availBytes()?.toDouble())
                    putBoolean("lowMemory", memory.lowMemory())
                },
            )
        }
        val battery = device?.battery()
        if (battery == null) {
            putNull("battery")
        } else {
            putMap(
                "battery",
                Arguments.createMap().apply {
                    putDoubleOrNull("levelPercent", battery.levelPercent()?.toDouble())
                    putBoolean("charging", battery.charging())
                    putDoubleOrNull("cycleCount", battery.cycleCount()?.toDouble())
                },
            )
        }
    }

    fun app(app: AppEntry): WritableMap = Arguments.createMap().apply {
        putString("packageName", app.packageName())
        putString("label", app.label())
        putStringOrNull("versionName", app.versionName())
        putDoubleOrNull("versionCode", app.versionCode()?.toDouble())
        putStringOrNull("firstInstallTime", app.firstInstallTime()?.let(::iso))
        putStringOrNull("lastUpdateTime", app.lastUpdateTime()?.let(::iso))
        putDoubleOrNull("storageBytes", app.storageBytes()?.toDouble())
        putDoubleOrNull("dataBytes", app.dataBytes()?.toDouble())
        putDoubleOrNull("cacheBytes", app.cacheBytes()?.toDouble())
        putDoubleOrNull("foregroundMillis", app.foregroundMillis()?.toDouble())
        putStringOrNull("lastTimeUsed", app.lastTimeUsed()?.let(::iso))
    }

    fun change(event: ChangeEvent): WritableMap = Arguments.createMap().apply {
        putString("id", event.id())
        putString("kind", event.kind().name)
        // `tag` y `glyph` los decide el núcleo: la identidad visual del evento es parte del
        // dato, no una tabla duplicada en el cliente.
        putString("tag", event.tag())
        putString("glyph", event.glyph())
        putString("at", iso(event.at()))
        putString("bucket", event.bucket().wire())
        putString("category", ChangeCategory.of(event.kind()).wire())
        putString("title", event.title())
        putString("delta", event.delta())
        putInt("magnitude", event.magnitude())
        putStringOrNull("sub", event.sub())
        putStringOrNull("note", event.note())
        putString("confidence", event.confidence().wire())
        putString("source", event.source())
        putStringOrNull("packageName", event.packageName())
        val meta = Arguments.createArray()
        event.meta().forEach { entry ->
            meta.pushMap(
                Arguments.createMap().apply {
                    putString("k", entry.k())
                    putString("v", entry.v())
                },
            )
        }
        putArray("meta", meta)
        val window = event.window()
        if (window == null) {
            putNull("window")
        } else {
            putMap(
                "window",
                Arguments.createMap().apply {
                    putString("from", iso(window.from()))
                    putString("to", iso(window.to()))
                },
            )
        }
    }

    fun timelinePage(page: TimelinePage): WritableMap = Arguments.createMap().apply {
        val sections = Arguments.createArray()
        page.sections().forEach { sections.pushMap(section(it)) }
        putArray("sections", sections)
        putInt("total", page.total())
        putInt("offset", page.offset())
        putInt("limit", page.limit())
        putInt("returned", page.returned())
        putBoolean("hasMore", page.hasMore())
        putInt("deduplicated", page.deduplicated())
        putMap(
            "counts",
            Arguments.createMap().apply {
                ChangeCategory.values().forEach { category ->
                    putInt(category.wire(), page.count(category))
                }
            },
        )
    }

    private fun section(section: TimelineSection): WritableMap = Arguments.createMap().apply {
        putString("bucket", section.bucket().wire())
        putString("label", section.label())
        val events = Arguments.createArray()
        section.events().forEach { events.pushMap(change(it)) }
        putArray("events", events)
    }

    fun insight(insight: Insight): WritableMap = Arguments.createMap().apply {
        putString("id", insight.id())
        putString("kind", insight.kind().wire())
        putString("at", iso(insight.at()))
        putString("title", insight.title())
        putString("detail", insight.detail())
        putStringOrNull("packageName", insight.packageName())
        putDouble("deviationRatio", insight.deviationRatio())
        putInt("sampleCount", insight.sampleCount())
        putString("confidence", insight.confidence().wire())
        putInt("magnitude", insight.magnitude())
    }

    fun comparison(result: ComparisonResult): WritableMap = Arguments.createMap().apply {
        putMap("coverage", coverage(result.coverage()))
        putBoolean("comparable", result.comparable())
        putBoolean("hasChanges", result.hasChanges())
        if (result.from() == null) putNull("from") else putMap("from", snapshot(result.from()))
        if (result.to() == null) putNull("to") else putMap("to", snapshot(result.to()))

        val storage = result.storage()
        putMap(
            "storage",
            Arguments.createMap().apply {
                putDoubleOrNull("freeBefore", storage.freeBefore()?.toDouble())
                putDoubleOrNull("freeAfter", storage.freeAfter()?.toDouble())
                putDoubleOrNull("freeDelta", storage.freeDelta()?.toDouble())
                putDoubleOrNull("usedDelta", storage.usedDelta()?.toDouble())
                putString("freeDeltaLabel", storage.freeDeltaLabel())
                putBoolean("observable", storage.observable())
                putBoolean("changed", storage.changed())
            },
        )

        putMap("apps", appComparison(result.apps()))

        val usage = result.usage()
        putMap(
            "usage",
            Arguments.createMap().apply {
                putDoubleOrNull("totalMillis", usage.totalMillis()?.toDouble())
                putString("totalLabel", usage.totalLabel())
                putBoolean("observable", usage.observable())
                putBoolean("complete", usage.complete())
                putInt("snapshotsCounted", usage.snapshotsCounted())
                putInt("snapshotsInRange", usage.snapshotsInRange())
                putStringOrNull("unavailableReason", usage.unavailableReason())
                val perApp = Arguments.createArray()
                usage.perApp().forEach { entry ->
                    perApp.pushMap(
                        Arguments.createMap().apply {
                            putString("packageName", entry.packageName())
                            putString("label", entry.label())
                            putDouble("millis", entry.millis().toDouble())
                            putString("millisLabel", entry.millisLabel())
                            putInt("windows", entry.windows())
                        },
                    )
                }
                putArray("perApp", perApp)
            },
        )

        val events = Arguments.createArray()
        result.events().forEach { events.pushMap(change(it)) }
        putArray("events", events)
        putArray("limitations", strings(result.limitations()))
    }

    private fun coverage(coverage: Coverage): WritableMap = Arguments.createMap().apply {
        putString("requestedFrom", iso(coverage.requestedFrom()))
        putString("requestedTo", iso(coverage.requestedTo()))
        putStringOrNull("resolvedFrom", coverage.resolvedFrom()?.let(::iso))
        putStringOrNull("resolvedTo", coverage.resolvedTo()?.let(::iso))
        putInt("snapshotsInRange", coverage.snapshotsInRange())
        putInt("usableSnapshots", coverage.usableSnapshots())
        putBoolean("exact", coverage.exact())
        putBoolean("comparable", coverage.comparable())
        putBoolean("usageComplete", coverage.usageComplete())
        putDouble("resolvedSpanMillis", coverage.resolvedSpan().toMillis().toDouble())
        putDouble("requestedSpanMillis", coverage.requestedSpan().toMillis().toDouble())
    }

    private fun appComparison(comparison: AppComparison): WritableMap = Arguments.createMap().apply {
        val installed = Arguments.createArray()
        comparison.installed().forEach { installed.pushMap(app(it)) }
        putArray("installed", installed)

        // «disappeared», no «uninstalled»: el nombre del campo también tiene que ser honesto.
        val disappeared = Arguments.createArray()
        comparison.disappeared().forEach { disappeared.pushMap(app(it)) }
        putArray("disappeared", disappeared)

        val updated = Arguments.createArray()
        comparison.updated().forEach { update ->
            updated.pushMap(
                Arguments.createMap().apply {
                    putString("packageName", update.packageName())
                    putString("label", update.label())
                    putString("versionTransition", update.versionTransition())
                    putMap("before", app(update.before()))
                    putMap("after", app(update.after()))
                },
            )
        }
        putArray("updated", updated)
        putArray("grew", sizeChanges(comparison.grew()))
        putArray("shrank", sizeChanges(comparison.shrank()))
        putBoolean("hasChanges", comparison.hasChanges())
    }

    private fun sizeChanges(changes: List<AppComparison.AppSizeChange>): WritableArray {
        val array = Arguments.createArray()
        changes.forEach { change ->
            array.pushMap(
                Arguments.createMap().apply {
                    putString("packageName", change.packageName())
                    putString("label", change.label())
                    putDouble("deltaBytes", change.deltaBytes().toDouble())
                    putString("deltaLabel", change.deltaLabel())
                },
            )
        }
        return array
    }

    fun strings(values: List<String>): WritableArray {
        val array = Arguments.createArray()
        values.forEach(array::pushString)
        return array
    }

    fun iso(instant: Instant): String = ISO.format(instant)

    private val ISO: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(java.time.ZoneOffset.UTC)

    private fun WritableMap.putStringOrNull(key: String, value: String?) {
        if (value == null) putNull(key) else putString(key, value)
    }

    private fun WritableMap.putDoubleOrNull(key: String, value: Double?) {
        if (value == null) putNull(key) else putDouble(key, value)
    }
}
