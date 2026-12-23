package com.phonelogapp.expansion

import android.content.Context
import com.phonelog.core.archive.ArchiveException
import com.phonelog.core.archive.ArchiveReader
import com.phonelog.core.archive.ArchiveWriter
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.BatteryInfo
import com.phonelog.core.model.Confidence
import com.phonelog.core.model.DeviceState
import com.phonelog.core.model.MemoryInfo
import com.phonelog.core.model.Observation
import com.phonelog.core.model.Snapshot
import com.phonelog.core.model.StorageInfo
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.CaptureStatus
import com.phonelogapp.collector.store.SnapshotRepository
import com.phonelogapp.collector.store.SnapshotRepository.StoredSnapshot
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Copia y restauración del historial completo, sin tenerlo nunca entero en memoria.
 *
 * **Exportar** recorre la base por tramos y escribe registros: cada estado distinto de una
 * aplicación va una sola vez y las capturas lo nombran por número, igual que en la base.
 *
 * **Importar** va en dos pasos. Primero se lee el archivo entero a una base temporal propia y se
 * comprueba hasta el último byte; el historial ni se abre. Solo después, y con confirmación, se
 * añade lo que falte en una única transacción. Un archivo cortado, alterado o contradictorio se
 * rechaza completo: no existe la restauración a medias.
 *
 * Un archivo con huella válida está *íntegro*, no *autenticado*: demuestra que no se dañó, no
 * quién lo hizo. Por eso cada campo se valida igualmente.
 */
internal class LifeArchive(
    private val context: Context,
    private val repository: SnapshotRepository,
    private val preferences: CapturePreferences,
    private val stagingName: String = "phonelog-restore.db",
    private val progress: (phase: String, done: Int, total: Int) -> Unit = { _, _, _ -> },
) {
    class Cancelled : RuntimeException("Operación cancelada. El historial no cambió.")

    data class Exported(val snapshots: Int, val changes: Int, val experiments: Int, val sha256: String)

    data class Preview(
        val plan: SnapshotRepository.RestorePlan,
        val experiments: Int,
        val model: String?,
        val encrypted: Boolean,
        val legacy: Boolean,
        val token: String,
    )

    data class Restored(val snapshots: Int, val experiments: Int)

    private class Staged(val store: SnapshotRepository, val experiments: JSONArray, val preview: Preview)

    private val cancelled = AtomicBoolean(false)
    private var staged: Staged? = null

    val backup: File get() = File(context.filesDir, "phonelog-before-restore.phonelog")

    /** Se puede llamar desde cualquier hilo; surte efecto en el siguiente registro. */
    fun cancel() = cancelled.set(true)

    /** Antes de empezar una operación: una cancelación antigua no debe parar la siguiente. */
    fun arm() = cancelled.set(false)

    private fun step(phase: String, done: Int, total: Int) {
        if (cancelled.get()) {
            throw Cancelled()
        }
        progress(phase, done, total)
    }

    // ── Exportar ──────────────────────────────────────────────────────────────

    /**
     * Escribe el archivo y lo **vuelve a leer** para comprobar que lo guardado es lo exportado.
     *
     * @param open abre el destino; se llama una vez
     * @param reopen abre lo ya escrito para verificarlo
     */
    fun export(password: CharArray?, open: () -> OutputStream, reopen: () -> InputStream): Exported {
        val total = repository.count()
        // Lo que se capture a partir de ahora no entra: la copia es de este instante.
        val until = repository.lastCapturedAt()?.toEpochMilli() ?: Long.MIN_VALUE
        var snapshots = 0
        var changes = 0
        val experiments = JSONObject(preferences.extension("experiments")).optJSONArray("items") ?: JSONArray()
        val records: Long
        ArchiveWriter(BufferedOutputStream(open(), BUFFER), password).use { writer ->
            writer.write(
                JSONObject().put("t", "meta").put("schema", SCHEMA)
                    .put("createdAt", Instant.now().toEpochMilli()).put("snapshots", total).toString(),
            )
            val written = HashSet<Long>()
            repository.forEachStored(until) { stored ->
                val apps = stored.snapshot.apps()
                check(apps.size == stored.stateIds.size) { "Captura incompleta: ${stored.snapshot.id()}" }
                for (index in apps.indices) {
                    if (written.add(stored.stateIds[index])) {
                        writer.write(appJson(stored.stateIds[index], apps[index]).toString())
                    }
                }
                writer.write(snapshotJson(stored).toString())
                step("export", ++snapshots, total)
            }
            repository.forEachChange { event ->
                writer.write(changeJson(event).toString())
                if (++changes % 200 == 0) step("export", snapshots, total)
            }
            writer.write(JSONObject().put("t", "x").put("experiments", experiments).toString())
            writer.finish()
            records = writer.count()
        }
        ArchiveReader(BufferedInputStream(reopen(), BUFFER), password).use { reader ->
            while (reader.next() != null) {
                if (reader.count() % 500 == 0L) {
                    step("verify", reader.count().toInt(), records.toInt())
                }
            }
            check(reader.count() == records) { "El archivo guardado no coincide con lo exportado" }
            return Exported(snapshots, changes, experiments.length(), reader.sha256())
        }
    }

    // ── Leer y comprobar ──────────────────────────────────────────────────────

    /** Lee el archivo a la base temporal y dice qué añadiría. El historial no se toca. */
    fun preview(source: InputStream, password: CharArray?): Preview {
        discard()
        val store = SnapshotRepository(context, stagingName)
        try {
            val input = BufferedInputStream(source, BUFFER)
            input.mark(1)
            val legacy = input.read() == '{'.code
            input.reset()
            val contents = if (legacy) readLegacy(input, store) else read(input, password, store)
            val plan = repository.planRestore(store) { step("compare", it, contents.snapshots) }
            val preview = Preview(
                plan, contents.experiments.length(), contents.model, contents.encrypted, legacy,
                contents.token,
            )
            mergedExperiments(contents.experiments) // que no quepan se dice ahora, no después
            staged = Staged(store, contents.experiments, preview)
            return preview
        } catch (error: Throwable) {
            store.close()
            context.deleteDatabase(stagingName)
            throw error
        }
    }

    private class Contents(
        val snapshots: Int,
        val experiments: JSONArray,
        val model: String?,
        val encrypted: Boolean,
        val token: String,
    )

    private fun read(input: InputStream, password: CharArray?, store: SnapshotRepository): Contents {
        ArchiveReader(input, password).use { reader ->
            val apps = HashMap<Long, AppEntry>()
            val snapshotIds = HashSet<String>()
            val changeIds = HashSet<String>()
            var experiments = JSONArray()
            var model: String? = null
            var total = 0
            store.batch { save ->
                val events = ArrayList<ChangeEvent>(CHANGE_BATCH)
                while (true) {
                    val text = reader.next() ?: break
                    try {
                        ArchiveCodec.checkDepth(text)
                        val record = JSONObject(text)
                        if (reader.count() == 1L) {
                            require(record.getString("t") == "meta") { "falta la cabecera" }
                            require(record.getString("schema") == SCHEMA) { "esquema desconocido" }
                            total = record.getInt("snapshots")
                            continue
                        }
                        when (record.getString("t")) {
                            "a" -> {
                                require(apps.size < MAX_STATES) { "demasiados estados" }
                                require(apps.put(record.getLong("i"), app(record)) == null) { "estado repetido" }
                            }
                            "s" -> {
                                val stored = snapshot(record, apps)
                                require(snapshotIds.add(stored.snapshot.id())) { "captura repetida" }
                                model = stored.snapshot.device()?.model() ?: model
                                save(stored)
                                step("read", snapshotIds.size, maxOf(total, snapshotIds.size))
                            }
                            "c" -> {
                                val event = ArchiveCodec.change(record)
                                require(changeIds.add(event.id())) { "cambio repetido" }
                                events.add(event)
                                if (events.size == CHANGE_BATCH) {
                                    store.saveChanges(events, Instant.now())
                                    events.clear()
                                    step("read", snapshotIds.size, total)
                                }
                            }
                            "x" -> experiments = experiments(record.getJSONArray("experiments"))
                            else -> throw IllegalArgumentException("registro desconocido")
                        }
                    } catch (error: RuntimeException) {
                        if (error is Cancelled || error is android.database.SQLException) throw error
                        throw invalid(reader.count(), error)
                    } catch (error: JSONException) {
                        throw invalid(reader.count(), error)
                    }
                }
                // Solo aquí se sabe que el archivo está completo; si no, la transacción no llega.
                store.saveChanges(events, Instant.now())
            }
            return Contents(snapshotIds.size, experiments, model, reader.encrypted(), reader.sha256())
        }
    }

    private fun invalid(record: Long, cause: Exception) = ArchiveException(
        ArchiveException.Reason.CORRUPT,
        "El registro $record no es válido (${cause.message}). No se ha importado nada.",
        cause,
    )

    /** Los archivos de la primera versión, que siguen pudiéndose leer. */
    private fun readLegacy(input: InputStream, store: SnapshotRepository): Contents {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= ArchiveCodec.MAX_BYTES) { "Archivo antiguo mayor que 8 MiB" }
            bytes.write(buffer, 0, count)
        }
        val content = bytes.toByteArray()
        val archive = ArchiveCodec.parse(content.toString(Charsets.UTF_8))
        store.batch { save ->
            archive.snapshots.forEachIndexed { index, snapshot ->
                val sdk = snapshot.device()?.sdkInt() ?: 0
                val projected = CapabilityRegistry.fromSnapshotCapabilities(snapshot.capabilities(), sdk)
                // Aquel formato solo guardaba tres capacidades como sí/no.
                val registry = CapabilityRegistry.of(projected.all().map {
                    Capability.of(it.id(), it.state(), "Estado histórico tomado de un archivo antiguo.", sdk)
                })
                save(
                    StoredSnapshot(
                        snapshot, registry, CaptureStatus.PARTIAL,
                        listOf("Restaurado desde un archivo de la versión 1."),
                    ),
                )
                step("read", index + 1, archive.snapshots.size)
            }
            store.saveChanges(archive.changes, Instant.now())
        }
        return Contents(
            archive.snapshots.size, JSONArray(), archive.snapshots.firstOrNull()?.device()?.model(),
            encrypted = false, token = ArchiveCodec.digest(content),
        )
    }

    // ── Restaurar ─────────────────────────────────────────────────────────────

    /** Añade lo que falte. Antes deja una copia verificada del historial actual. */
    fun restore(token: String): Restored {
        val ready = requireNotNull(staged) { "Primero hay que abrir y comprobar un archivo" }
        require(ready.preview.token == token) { "La vista previa ya no corresponde a ese archivo" }
        val experiments = mergedExperiments(ready.experiments)
        if (repository.count() > 0) {
            writeBackup()
        }
        val total = ready.preview.plan.snapshots
        val added = repository.restoreFrom(ready.store) { step("restore", it, total) }
        if (experiments.second > 0) {
            // El historial ya está confirmado: si esto fallara, se dice lo que sí se hizo.
            try {
                preferences.saveExtension("experiments", JSONObject().put("items", experiments.first).toString())
            } catch (error: RuntimeException) {
                throw IllegalStateException(
                    "Se añadieron $added capturas, pero no se pudieron guardar los experimentos.", error,
                )
            }
        }
        discard()
        return Restored(added, experiments.second)
    }

    private fun writeBackup() {
        val temporary = File(context.filesDir, "phonelog-before-restore.tmp")
        try {
            export(null, temporary::outputStream, temporary::inputStream)
            check(temporary.renameTo(backup)) { "No se pudo guardar la copia previa" }
        } finally {
            temporary.delete()
        }
    }

    /** Descarta la vista previa y su base temporal. */
    fun discard() {
        staged?.store?.close()
        staged = null
        context.deleteDatabase(stagingName)
    }

    private fun mergedExperiments(incoming: JSONArray): Pair<JSONArray, Int> {
        val items = JSONObject(preferences.extension("experiments")).optJSONArray("items") ?: JSONArray()
        val known = (0 until items.length()).mapTo(HashSet()) { items.getJSONObject(it).getString("id") }
        var added = 0
        for (index in 0 until incoming.length()) {
            val item = incoming.getJSONObject(index)
            if (known.add(item.getString("id"))) {
                items.put(item)
                added++
            }
        }
        require(items.length() <= MAX_EXPERIMENTS) { "Se superaría el máximo de $MAX_EXPERIMENTS experimentos" }
        return items to added
    }

    // ── Registros ─────────────────────────────────────────────────────────────

    private fun appJson(id: Long, app: AppEntry) = JSONObject().put("t", "a").put("i", id)
        .put("p", app.packageName()).putOpt("l", app.label())
        .putOpt("vn", app.versionName()).putOpt("vc", app.versionCode())
        .putOpt("fi", app.firstInstallTime()?.toEpochMilli()).putOpt("lu", app.lastUpdateTime()?.toEpochMilli())
        .putOpt("sb", app.storageBytes()).putOpt("db", app.dataBytes()).putOpt("cb", app.cacheBytes())
        .putOpt("fg", app.foregroundMillis()).putOpt("lt", app.lastTimeUsed()?.toEpochMilli())

    private fun app(json: JSONObject): AppEntry = with(ArchiveCodec) {
        AppEntry(
            packageName(json.getString("p")), json.string("l"), json.string("vn"), json.number("vc"),
            json.millis("fi"), json.millis("lu"), json.number("sb"), json.number("db"),
            json.number("cb"), json.number("fg"), json.millis("lt"),
        )
    }

    private fun JSONObject.millis(key: String): Instant? =
        if (isNull(key)) null else Instant.ofEpochMilli(getLong(key))

    private fun snapshotJson(stored: StoredSnapshot): JSONObject {
        val snapshot = stored.snapshot
        val json = JSONObject().put("t", "s").put("id", snapshot.id())
            .put("at", snapshot.capturedAt().toEpochMilli()).put("schema", snapshot.schemaVersion())
            .put("status", stored.status.name)
        if (stored.partialErrors.isNotEmpty()) json.put("errors", JSONArray(stored.partialErrors))
        snapshot.device()?.let { device ->
            val fields = JSONObject().putOpt("manufacturer", device.manufacturer()).putOpt("model", device.model())
                .putOpt("android", device.androidRelease()).putOpt("sdk", device.sdkInt())
                .putOpt("patch", device.securityPatch())
            device.storage()?.let {
                fields.put("storage", JSONObject().put("total", it.totalBytes()).putOpt("free", it.freeBytes()))
            }
            device.memory()?.let {
                fields.put(
                    "memory",
                    JSONObject().put("total", it.totalBytes()).putOpt("avail", it.availBytes()).put("low", it.lowMemory()),
                )
            }
            device.battery()?.let {
                fields.put(
                    "battery",
                    JSONObject().putOpt("level", it.levelPercent()).put("charging", it.charging())
                        .putOpt("cycles", it.cycleCount()),
                )
            }
            json.put("device", fields)
        }
        json.put("caps", JSONArray().apply {
            stored.registry.all().forEach {
                put(
                    JSONObject().put("id", it.id().wire()).put("state", it.state().wire())
                        .putOpt("detail", it.detail()).put("sdk", it.checkedAtSdkInt()),
                )
            }
        })
        json.put("obs", JSONArray().apply {
            snapshot.observations().forEach {
                put(
                    JSONObject().put("field", it.field()).put("source", it.source())
                        .put("confidence", it.confidence().wire()).putOpt("note", it.note()),
                )
            }
        })
        return json.put("apps", JSONArray().apply { stored.stateIds.forEach { put(it) } })
    }

    private fun snapshot(json: JSONObject, states: Map<Long, AppEntry>): StoredSnapshot = with(ArchiveCodec) {
        require(json.getString("schema") == SCHEMA) { "esquema de captura desconocido" }
        val id = json.getString("id")
        require(id.isNotBlank() && id.length <= 200) { "identificador no válido" }
        val at = json.getLong("at")
        require(at in 0..MAX_MILLIS) { "fecha imposible" }
        val device = json.optJSONObject("device")?.let { d ->
            DeviceState(
                d.string("manufacturer"), d.string("model"), d.string("android"), d.number("sdk")?.toInt(),
                d.string("patch"),
                d.optJSONObject("storage")?.let {
                    StorageInfo(requireNotNull(it.number("total")), it.number("free"))
                },
                d.optJSONObject("memory")?.let {
                    MemoryInfo(requireNotNull(it.number("total")), it.number("avail"), it.getBoolean("low"))
                },
                d.optJSONObject("battery")?.let {
                    BatteryInfo(it.number("level")?.toInt(), it.getBoolean("charging"), it.number("cycles")?.toInt())
                },
            )
        }
        val registry = json.getJSONArray("caps").objects(100).map {
            Capability.of(
                CapabilityId.fromWire(it.getString("id")), CapabilityState.fromWire(it.getString("state")),
                it.string("detail"), it.getInt("sdk"),
            )
        }.let { if (it.isEmpty()) CapabilityRegistry.empty() else CapabilityRegistry.of(it) }
        val observations = json.getJSONArray("obs").objects(100).map {
            Observation(
                it.getString("field"), it.getString("source"),
                Confidence.fromWire(it.getString("confidence")), it.string("note"),
            )
        }
        val links = json.getJSONArray("apps")
        require(links.length() <= 5_000) { "demasiadas aplicaciones" }
        val packages = HashSet<String>()
        val apps = (0 until links.length()).map { index ->
            val app = requireNotNull(states[links.getLong(index)]) { "falta el estado de una aplicación" }
            require(packages.add(app.packageName())) { "aplicación repetida" }
            app
        }
        val errors = json.optJSONArray("errors")
        require((errors?.length() ?: 0) <= 500) { "demasiados avisos" }
        StoredSnapshot(
            Snapshot(SCHEMA, id, Instant.ofEpochMilli(at), device, registry.toSnapshotCapabilities(), apps, observations),
            registry,
            CaptureStatus.valueOf(json.getString("status")),
            if (errors == null) emptyList() else (0 until errors.length()).map { errors.getString(it).take(1_000) },
        )
    }

    private fun JSONArray.objects(max: Int): List<JSONObject> {
        require(length() <= max) { "lista demasiado larga" }
        return (0 until length()).map(::getJSONObject)
    }

    private fun changeJson(event: ChangeEvent): JSONObject {
        val json = JSONObject().put("t", "c").put("id", event.id()).put("kind", event.kind().name)
            .put("at", event.at().toString()).put("bucket", event.bucket().wire()).put("title", event.title())
            .put("delta", event.delta()).put("magnitude", event.magnitude()).putOpt("sub", event.sub())
            .putOpt("note", event.note()).put("confidence", event.confidence().wire())
            .put("source", event.source()).putOpt("packageName", event.packageName())
        event.window()?.let {
            json.put("window", JSONObject().put("from", it.from().toString()).put("to", it.to().toString()))
        }
        return json.put("meta", JSONArray().apply {
            event.meta().forEach { put(JSONObject().put("k", it.k()).put("v", it.v())) }
        })
    }

    private fun experiments(items: JSONArray): JSONArray {
        items.objects(MAX_EXPERIMENTS).forEach { item ->
            require(item.getString("id").length in 1..100) { "experimento sin identificador" }
            require(item.getString("title").length in 1..120) { "título de experimento no válido" }
            ArchiveCodec.packageName(item.getString("packageName"))
            ExperimentStore.spec(item)
            require(item.toString().length <= 20_000) { "experimento demasiado grande" }
        }
        return items
    }

    companion object {
        private const val SCHEMA = "1.0"
        private const val BUFFER = 64 * 1024
        private const val CHANGE_BATCH = 500
        const val MAX_EXPERIMENTS = 200

        /** Unos veinte años de historial de un teléfono con 255 aplicaciones. */
        private const val MAX_STATES = 300_000

        /** Año 2100. No se rechaza el futuro cercano: un reloj adelantado deja capturas así. */
        private const val MAX_MILLIS = 4_102_444_800_000L
    }
}
