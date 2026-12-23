package com.phonelogapp.collector.store

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDoneException
import android.database.sqlite.SQLiteStatement
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.diff.ChangeKind
import com.phonelog.core.diff.MetaEntry
import com.phonelog.core.diff.ObservationWindow
import com.phonelog.core.diff.TimeBucket
import com.phonelog.core.insight.InsightsEngine
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.BatteryInfo
import com.phonelog.core.model.Confidence
import com.phonelog.core.model.DeviceState
import com.phonelog.core.model.MemoryInfo
import com.phonelog.core.model.Observation
import com.phonelog.core.model.Snapshot
import com.phonelog.core.model.StorageInfo
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Cómo se disparó una captura. Se guarda para poder explicar un hueco. */
enum class CaptureTrigger { MANUAL, APP_OPEN, PERIODIC, RECONCILE }

/** En qué acabó una captura. `PARTIAL` es un resultado válido, no un fallo. */
enum class CaptureStatus { COMPLETE, PARTIAL, FAILED }

/**
 * Un intento de captura, con o sin snapshot resultante.
 *
 * @param status `FAILED` también se guarda: es lo que distingue «Android no me dejó» de
 *     «nadie abrió la app», y el usuario merece saber cuál de las dos fue.
 */
data class CaptureAttempt(
    val startedAt: Instant,
    val finishedAt: Instant?,
    val trigger: CaptureTrigger,
    val status: CaptureStatus,
    val snapshotId: String?,
    val error: String?,
)

/**
 * Almacén local de observaciones sobre SQLite.
 *
 * Traduce entre los `record` de `phonelog-core` (el contrato canónico) y las filas de
 * [SnapshotDatabase]. Fuera de esta clase nadie escribe SQL.
 *
 * Garantías:
 *
 *  - **Atomicidad.** Guardar una captura escribe la cabecera, sus apps, sus observaciones y
 *    sus capacidades dentro de una transacción. Una captura interrumpida no deja un snapshot
 *    con la mitad de las apps, que es la forma silenciosa de corromper un historial.
 *  - **Idempotencia.** Se usa `INSERT OR REPLACE` con claves naturales: guardar dos veces la
 *    misma captura no duplica nada.
 *  - **`null` es no observable.** Ni al leer ni al escribir se convierte un valor ausente en
 *    cero.
 */
/**
 * @param databaseName nombre del fichero SQLite. Solo se cambia en las pruebas
 *     instrumentadas, que necesitan su propia base para no tocar el historial real del
 *     teléfono: en producción siempre es [SnapshotDatabase.DATABASE_NAME].
 */
class SnapshotRepository(
    context: Context,
    databaseName: String = SnapshotDatabase.DATABASE_NAME,
) {

    private val helper = SnapshotDatabase(context.applicationContext, databaseName)

    // ── Escritura ─────────────────────────────────────────────────────────────

    /**
     * Guarda una captura completa en una transacción.
     *
     * @param registry capacidades comprobadas durante la captura; se guardan con sus seis
     *     estados posibles y no proyectadas a booleanos
     * @param partialErrors lecturas que fallaron, para que el motor no lea su ausencia como
     *     un cambio
     */
    fun save(
        snapshot: Snapshot,
        registry: CapabilityRegistry,
        status: CaptureStatus,
        partialErrors: List<String> = emptyList(),
    ) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            AppStateWriter(db).use { save(db, it, snapshot, registry, status, partialErrors) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Agrupa escrituras en una sola transacción: o quedan todas o ninguna.
     *
     * [store] reutiliza las sentencias compiladas entre capturas, que es lo que hace viable
     * escribir un año entero de una vez.
     */
    fun batch(block: (store: (StoredSnapshot) -> Unit) -> Unit) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            AppStateWriter(db).use { writer ->
                block { save(db, writer, it.snapshot, it.registry, it.status, it.partialErrors) }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun save(
        db: SQLiteDatabase,
        writer: AppStateWriter,
        snapshot: Snapshot,
        registry: CapabilityRegistry,
        status: CaptureStatus,
        partialErrors: List<String>,
    ) {
            val seq = nextSeq(db)
            db.insertWithOnConflict(
                SnapshotDatabase.TABLE_SNAPSHOT,
                null,
                snapshotValues(snapshot, status, partialErrors).apply { put("seq", seq) },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            // Se borran primero las filas hijas: si una captura se reescribe con menos apps
            // (porque la visibilidad cambió), las antiguas no deben sobrevivir. Los enlaces ya
            // se fueron en cascada con la fila reemplazada, porque apuntan a su `seq`.
            val id = arrayOf(snapshot.id())
            db.delete(SnapshotDatabase.TABLE_OBSERVATION, "snapshot_id = ?", id)
            db.delete(SnapshotDatabase.TABLE_CAPABILITY, "snapshot_id = ?", id)

            for (app in snapshot.apps()) {
                writer.link(seq, app)
            }
            for (observation in snapshot.observations()) {
                db.insertWithOnConflict(
                    SnapshotDatabase.TABLE_OBSERVATION,
                    null,
                    observationValues(snapshot.id(), observation),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            for (capability in registry.all()) {
                db.insertWithOnConflict(
                    SnapshotDatabase.TABLE_CAPABILITY,
                    null,
                    capabilityValues(snapshot.id(), capability),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
    }

    /** Guarda cambios ya detectados. El id lo pone el motor, así que recalcular no duplica. */
    fun saveChanges(events: List<ChangeEvent>, detectedAt: Instant) {
        if (events.isEmpty()) {
            return
        }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (event in events) {
                db.insertWithOnConflict(
                    SnapshotDatabase.TABLE_CHANGE,
                    null,
                    changeValues(event, detectedAt),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Abre un intento de captura y devuelve su identificador de fila. */
    fun beginAttempt(trigger: CaptureTrigger, startedAt: Instant): Long {
        val values = ContentValues().apply {
            put("started_millis", startedAt.toEpochMilli())
            put("trigger", trigger.name)
            put("status", "RUNNING")
        }
        return helper.writableDatabase.insert(SnapshotDatabase.TABLE_CAPTURE_ATTEMPT, null, values)
    }

    /** Cierra un intento. Un fallo se registra igual que un éxito. */
    fun finishAttempt(
        attemptId: Long,
        status: CaptureStatus,
        finishedAt: Instant,
        snapshotId: String?,
        error: String?,
    ) {
        val values = ContentValues().apply {
            put("finished_millis", finishedAt.toEpochMilli())
            put("status", status.name)
            putStringOrNull("snapshot_id", snapshotId)
            // El mensaje se recorta: un stacktrace entero en la base de datos no ayuda a
            // nadie y puede arrastrar rutas del dispositivo.
            putStringOrNull("error", error?.take(500))
        }
        helper.writableDatabase.update(
            SnapshotDatabase.TABLE_CAPTURE_ATTEMPT,
            values,
            "id = ?",
            arrayOf(attemptId.toString()),
        )
    }

    // ── Lectura ───────────────────────────────────────────────────────────────

    /**
     * Todo el historial, en orden cronológico.
     *
     * Cada estado distinto de aplicación se crea **una sola vez** y lo comparten todas las
     * capturas que lo vieron igual: antes, 90 días eran 91.800 objetos y el
     * `lowmemorykiller` llegó a matar el proceso. Aun así recorre los enlaces de todo el
     * historial, así que no es para pintar una pantalla: para eso están [listSummaries],
     * [appsOf] y [listRecent]. Para recorrerlo entero sin retenerlo, [forEachSnapshot].
     */
    // Sin techo de fecha: si el reloj del teléfono estuvo adelantado, esas capturas existen y
    // callarlas haría que una exportación pareciera completa sin serlo.
    fun list(): List<Snapshot> = readRange(Long.MIN_VALUE, Long.MAX_VALUE, StateReader())

    /**
     * Las [limit] capturas más recientes, de la más antigua a la más nueva.
     *
     * Es la alternativa acotada a [list] para quien solo necesita el pasado próximo: el
     * motor de cambios compara contra la captura anterior, y las pantallas muestran los
     * últimos días. Cargar un año de historial para eso es trabajo y memoria tirados.
     *
     * Devuelve el mismo orden que [list] —cronológico— aunque internamente seleccione por
     * las más recientes, para que quien lo use pueda tratarlo igual.
     */
    fun listRecent(limit: Int): List<Snapshot> {
        if (limit <= 0) {
            return emptyList()
        }
        // Primero se acotan los instantes con el índice de `captured_at_millis`, que es
        // barato, y solo después se reconstruyen las capturas de ese tramo.
        val from = helper.readableDatabase.rawQuery(
            """
            SELECT MIN(captured_at_millis) FROM (
                SELECT captured_at_millis FROM ${SnapshotDatabase.TABLE_SNAPSHOT}
                ORDER BY captured_at_millis DESC LIMIT ?
            )
            """.trimIndent(),
            arrayOf(limit.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        } ?: return emptyList()

        return readRange(from, Long.MAX_VALUE, StateReader())
    }

    /**
     * Cabecera de una captura **sin sus aplicaciones**.
     *
     * Es la proyección ligera: lo que casi todas las pantallas necesitan de una captura
     * antigua es su instante, su espacio libre y su batería —no las 255 filas de
     * aplicaciones que la acompañan—. Una cabecera son unos cientos de bytes; una captura
     * reconstruida entera, decenas de KB.
     *
     * @param appCount cuántas aplicaciones tenía, para poder enseñar «255 aplicaciones»
     *     sin cargarlas
     */
    data class SnapshotSummary(
        val id: String,
        val capturedAt: Instant,
        val status: CaptureStatus,
        val storageTotalBytes: Long?,
        val storageFreeBytes: Long?,
        val batteryLevel: Int?,
        val batteryCharging: Boolean?,
        val batteryCycles: Int?,
        val appCount: Int,
        /** Uso total de la ventana de la captura; `null` si no se pudo observar. */
        val usageTotalMillis: Long?,
        val usageAccess: Boolean,
    )

    /**
     * Cabeceras de todo el historial, de la más antigua a la más reciente.
     *
     * Es la consulta del arranque. No toca los enlaces ni los estados: el número de
     * aplicaciones y el uso total se guardaron con la captura, así que su coste depende solo
     * de cuántas capturas hay, no de cuántas aplicaciones tenía cada una.
     *
     * Las aplicaciones de la captura que el usuario mire se piden después con [appsOf].
     */
    fun listSummaries(): List<SnapshotSummary> {
        val summaries = mutableListOf<SnapshotSummary>()
        helper.readableDatabase.rawQuery(
            """
            SELECT s.id, s.captured_at_millis, s.status, s.storage_total_bytes,
                   s.storage_free_bytes, s.battery_level, s.battery_charging, s.battery_cycles,
                   s.app_count, s.usage_total_millis, c.state AS usage_state
            FROM ${SnapshotDatabase.TABLE_SNAPSHOT} s
            LEFT JOIN ${SnapshotDatabase.TABLE_CAPABILITY} c
                ON c.snapshot_id = s.id AND c.capability = ?
            ORDER BY s.captured_at_millis ASC
            """.trimIndent(),
            arrayOf(CapabilityId.USAGE_ACCESS.wire()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.string("id") ?: continue
                summaries.add(
                    SnapshotSummary(
                        id = id,
                        capturedAt = Instant.ofEpochMilli(cursor.getLong(1)),
                        status = runCatching { CaptureStatus.valueOf(cursor.getString(2)) }
                            .getOrDefault(CaptureStatus.COMPLETE),
                        storageTotalBytes = cursor.long("storage_total_bytes"),
                        storageFreeBytes = cursor.long("storage_free_bytes"),
                        batteryLevel = cursor.long("battery_level")?.toInt(),
                        batteryCharging = cursor.long("battery_charging")?.let { it != 0L },
                        batteryCycles = cursor.int("battery_cycles"),
                        appCount = cursor.int("app_count") ?: 0,
                        usageTotalMillis = cursor.long("usage_total_millis"),
                        usageAccess = cursor.string("usage_state") ==
                            CapabilityState.AVAILABLE.wire(),
                    ),
                )
            }
        }
        return summaries
    }

    /**
     * Las aplicaciones de **una** captura, cargadas cuando hacen falta.
     *
     * La otra mitad de [listSummaries]: primero las cabeceras, baratas, y las aplicaciones
     * solo de la captura que se esté mirando. Es la carga bajo demanda que evita
     * reconstruir el historial entero para enseñar una pantalla.
     */
    fun appsOf(snapshotId: String): List<AppEntry> {
        val apps = mutableListOf<AppEntry>()
        helper.readableDatabase.rawQuery(
            "SELECT * FROM ${SnapshotDatabase.TABLE_APP} WHERE snapshot_id = ?",
            arrayOf(snapshotId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                apps.add(cursor.toAppEntry())
            }
        }
        return apps
    }

    /**
     * Una página del historial completo, de la más reciente hacia atrás.
     *
     * Para recorridos largos que sí necesitan las aplicaciones: en lugar de cargarlo todo
     * y quedarse sin memoria, se avanza por tramos de [limit].
     *
     * @param offset cuántas capturas saltar, contando desde la más reciente
     */
    fun listPage(offset: Int, limit: Int): List<Snapshot> {
        if (limit <= 0) {
            return emptyList()
        }
        val window = helper.readableDatabase.rawQuery(
            """
            SELECT MIN(captured_at_millis), MAX(captured_at_millis) FROM (
                SELECT captured_at_millis FROM ${SnapshotDatabase.TABLE_SNAPSHOT}
                ORDER BY captured_at_millis DESC LIMIT ? OFFSET ?
            )
            """.trimIndent(),
            arrayOf(limit.toString(), offset.coerceAtLeast(0).toString()),
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                cursor.getLong(0) to cursor.getLong(1)
            } else {
                null
            }
        } ?: return emptyList()

        return listBetween(Instant.ofEpochMilli(window.first), Instant.ofEpochMilli(window.second))
    }

    /**
     * Historial de un rango, por el índice de `captured_at_millis`.
     *
     * Los enlaces se leen como parejas de enteros y los estados se cargan una vez cada uno
     * ([StateReader]): una aplicación que no cambió en todo el rango es un único objeto.
     */
    fun listBetween(from: Instant, to: Instant): List<Snapshot> =
        readRange(from.toEpochMilli(), to.toEpochMilli(), StateReader())

    /** Lo que mira `InsightsEngine`: su ventana de referencia, no el historial entero. */
    fun listForInsights(): List<Snapshot> {
        val last = lastCapturedAt() ?: return emptyList()
        val window = listBetween(last.minus(InsightsEngine.BASELINE_DAYS.toLong(), ChronoUnit.DAYS), last)
        return if (window.size >= InsightsEngine.MIN_CAPTURES) window else listRecent(InsightsEngine.MIN_CAPTURES)
    }

    /**
     * Lo justo para responder «¿qué cambió entre estas dos fechas?».
     *
     * El motor compara contra la captura vigente en la fecha inicial, que puede ser anterior
     * a ella; se busca esa y se lee desde ahí, no desde el principio del historial.
     */
    fun listForComparison(from: Instant, to: Instant): List<Snapshot> {
        val first = minOf(from, to).toEpochMilli()
        val start = helper.readableDatabase.rawQuery(
            "SELECT MAX(captured_at_millis) FROM ${SnapshotDatabase.TABLE_SNAPSHOT} " +
                "WHERE captured_at_millis <= ?",
            arrayOf(first.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else first
        }
        return readRange(start, maxOf(from, to).toEpochMilli(), StateReader())
    }

    /**
     * Recorre el historial de la captura más antigua a la más reciente **sin retenerlo**.
     *
     * Para exportar: en memoria hay como mucho [batch] capturas y los estados de una caché
     * acotada. Se avanza por `(instante, seq)` y no por desplazamiento, así que el coste no
     * crece con la posición ni se salta nada si dos capturas comparten milisegundo.
     *
     * @param untilMillis no se leen capturas posteriores, para que una captura que llegue
     *     durante la exportación no cambie lo que ya se anunció
     */
    fun forEachSnapshot(
        untilMillis: Long = Long.MAX_VALUE,
        batch: Int = 40,
        block: (Snapshot) -> Unit,
    ) = forEachStored(untilMillis, batch) { block(it.snapshot) }

    /**
     * Una captura con lo que el contrato de [Snapshot] no lleva: cómo acabó, qué falló al
     * leerla y sus capacidades con los seis estados. Es lo que necesita una copia fiel.
     */
    class StoredSnapshot(
        val snapshot: Snapshot,
        val registry: CapabilityRegistry,
        val status: CaptureStatus,
        val partialErrors: List<String>,
        /** Identificador de fila de cada app, en el mismo orden que `snapshot.apps()`. */
        val stateIds: LongArray = LongArray(0),
    )

    /** Como [forEachSnapshot], con la captura tal y como está guardada. */
    fun forEachStored(
        untilMillis: Long = Long.MAX_VALUE,
        batch: Int = 40,
        block: (StoredSnapshot) -> Unit,
    ) {
        val states = StateReader(limit = 4_000)
        var lastMillis = Long.MIN_VALUE
        var lastSeq = Long.MIN_VALUE
        while (true) {
            val seqs = ArrayList<Long>(batch)
            helper.readableDatabase.rawQuery(
                """
                SELECT captured_at_millis, seq FROM ${SnapshotDatabase.TABLE_SNAPSHOT}
                WHERE captured_at_millis <= ?
                  AND (captured_at_millis > ? OR (captured_at_millis = ? AND seq > ?))
                ORDER BY captured_at_millis ASC, seq ASC LIMIT ?
                """.trimIndent(),
                arrayOf(
                    untilMillis.toString(),
                    lastMillis.toString(),
                    lastMillis.toString(),
                    lastSeq.toString(),
                    batch.coerceAtLeast(1).toString(),
                ),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    lastMillis = cursor.getLong(0)
                    lastSeq = cursor.getLong(1)
                    seqs.add(lastSeq)
                }
            }
            if (seqs.isEmpty()) {
                return
            }
            readStored("s.seq IN (${seqs.joinToString(",")})", emptyArray(), states).forEach(block)
            states.trim()
        }
    }

    private fun readRange(fromMillis: Long, toMillis: Long, states: StateReader): List<Snapshot> =
        readWhere(
            "s.captured_at_millis BETWEEN ? AND ?",
            arrayOf(fromMillis.toString(), toMillis.toString()),
            states,
        )

    /**
     * @param where condición sobre la captura, con el alias `s`. Solo la escribe esta clase
     *     —nunca llega de fuera— y sus valores van enlazados o son enteros propios.
     */
    private fun readWhere(
        where: String,
        args: Array<String>,
        states: StateReader,
    ): List<Snapshot> = readStored(where, args, states).map { it.snapshot }

    private fun readStored(
        where: String,
        args: Array<String>,
        states: StateReader,
    ): List<StoredSnapshot> {
        val db = helper.readableDatabase

        val idsBySeq = HashMap<Long, LongArrayBuilder>()
        db.rawQuery(
            """
            SELECT link.snapshot_seq, link.app_state_id
            FROM ${SnapshotDatabase.TABLE_SNAPSHOT} s
            JOIN ${SnapshotDatabase.TABLE_SNAPSHOT_APP} link ON link.snapshot_seq = s.seq
            WHERE $where
            """.trimIndent(),
            args,
        ).use { cursor ->
            var seq = Long.MIN_VALUE
            var ids = LongArrayBuilder()
            while (cursor.moveToNext()) {
                val rowSeq = cursor.getLong(0)
                if (rowSeq != seq) {
                    seq = rowSeq
                    ids = idsBySeq.getOrPut(rowSeq) { LongArrayBuilder() }
                }
                ids.add(cursor.getLong(1))
            }
        }
        states.load(db, idsBySeq.values)

        // Las notas de procedencia y las capacidades se repiten casi siempre idénticas de una
        // captura a otra, así que también se comparten.
        val sharedObservations = HashMap<Observation, Observation>()
        val observationsBySnapshot = HashMap<String, MutableList<Observation>>()
        db.rawQuery(
            """
            SELECT o.* FROM ${SnapshotDatabase.TABLE_OBSERVATION} o
            JOIN ${SnapshotDatabase.TABLE_SNAPSHOT} s ON s.id = o.snapshot_id
            WHERE $where
            """.trimIndent(),
            args,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val snapshotId = cursor.string("snapshot_id") ?: continue
                val observation = cursor.toObservation()
                observationsBySnapshot.getOrPut(snapshotId) { mutableListOf() }
                    .add(sharedObservations.getOrPut(observation) { observation })
            }
        }

        // En bloque: consultarlas por captura convertiría esta lectura en N+1.
        val sharedCapabilities = HashMap<Capability, Capability>()
        val capabilitiesBySnapshot = HashMap<String, MutableList<Capability>>()
        db.rawQuery(
            """
            SELECT c.* FROM ${SnapshotDatabase.TABLE_CAPABILITY} c
            JOIN ${SnapshotDatabase.TABLE_SNAPSHOT} s ON s.id = c.snapshot_id
            WHERE $where
            """.trimIndent(),
            args,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val snapshotId = cursor.string("snapshot_id") ?: continue
                cursor.toCapability()?.let { capability ->
                    capabilitiesBySnapshot.getOrPut(snapshotId) { mutableListOf() }
                        .add(sharedCapabilities.getOrPut(capability) { capability })
                }
            }
        }

        val snapshots = mutableListOf<StoredSnapshot>()
        db.rawQuery(
            "SELECT s.* FROM ${SnapshotDatabase.TABLE_SNAPSHOT} s WHERE $where " +
                "ORDER BY s.captured_at_millis ASC, s.seq ASC",
            args,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.string("id") ?: continue
                val stored = capabilitiesBySnapshot[id]
                val registry = if (stored.isNullOrEmpty()) {
                    CapabilityRegistry.empty()
                } else {
                    CapabilityRegistry.of(stored)
                }
                val link = cursor.long("seq")?.let(idsBySeq::get)
                snapshots.add(
                    StoredSnapshot(
                        cursor.toSnapshot(
                            apps = link?.let(states::entries) ?: emptyList(),
                            observations = observationsBySnapshot[id] ?: emptyList(),
                            registry = registry,
                        ),
                        registry,
                        runCatching { CaptureStatus.valueOf(cursor.string("status") ?: "") }
                            .getOrDefault(CaptureStatus.COMPLETE),
                        parseStrings(cursor.string("partial_errors")),
                        link?.let { it.values.copyOf(it.size) } ?: LongArray(0),
                    ),
                )
            }
        }
        return snapshots
    }

    /** Enteros sin envolver: un año de enlaces son cientos de miles. */
    private class LongArrayBuilder {
        var values = LongArray(64)
        var size = 0

        fun add(value: Long) {
            if (size == values.size) {
                values = values.copyOf(size * 2)
            }
            values[size++] = value
        }
    }

    /**
     * Carga cada estado de aplicación una vez y reparte la misma instancia.
     *
     * @param limit cuántos estados conservar entre tramos en un recorrido largo
     */
    private inner class StateReader(private val limit: Int = Int.MAX_VALUE) {
        private val loaded = HashMap<Long, AppEntry>()
        private var inUse = HashSet<Long>()

        fun load(db: SQLiteDatabase, links: Collection<LongArrayBuilder>) {
            inUse = HashSet()
            for (link in links) {
                for (index in 0 until link.size) {
                    inUse.add(link.values[index])
                }
            }
            val missing = inUse.filter { it !in loaded }
            // Por tramos: una lista `IN` sin techo haría crecer la sentencia con el historial.
            for (chunk in missing.chunked(500)) {
                db.rawQuery(
                    "SELECT * FROM ${SnapshotDatabase.TABLE_APP_STATE} " +
                        "WHERE id IN (${chunk.joinToString(",")})",
                    null,
                ).use { cursor ->
                    val id = cursor.getColumnIndexOrThrow("id")
                    while (cursor.moveToNext()) {
                        loaded[cursor.getLong(id)] = cursor.toAppEntry()
                    }
                }
            }
        }

        fun entries(link: LongArrayBuilder): List<AppEntry> {
            val entries = ArrayList<AppEntry>(link.size)
            for (index in 0 until link.size) {
                loaded[link.values[index]]?.let(entries::add)
            }
            return entries
        }

        /** Suelta los estados que el último tramo no usó, si la caché pasó de su límite. */
        fun trim() {
            if (loaded.size > limit) {
                loaded.keys.retainAll(inUse)
            }
        }
    }

    /** Una captura completa por su identificador, o `null` si ya no existe. */
    fun find(snapshotId: String): Snapshot? =
        readWhere("s.id = ?", arrayOf(snapshotId), StateReader()).firstOrNull()

    /** Un punto en la serie de una aplicación. `null` es «no observable», nunca cero. */
    data class AppPoint(
        val capturedAt: Instant,
        val versionName: String?,
        val storageBytes: Long?,
        val foregroundMillis: Long?,
    )

    /**
     * La evolución de **una** aplicación, de la más antigua a la más reciente.
     *
     * Entra por el índice de paquete, así que no depende de cuántas aplicaciones más haya.
     */
    fun appHistory(packageName: String, limit: Int = 2_000): List<AppPoint> {
        val points = ArrayList<AppPoint>()
        helper.readableDatabase.rawQuery(
            """
            SELECT s.captured_at_millis, state.version_name, state.storage_bytes,
                   state.foreground_millis
            FROM ${SnapshotDatabase.TABLE_APP_STATE} state
            JOIN ${SnapshotDatabase.TABLE_SNAPSHOT_APP} link ON link.app_state_id = state.id
            JOIN ${SnapshotDatabase.TABLE_SNAPSHOT} s ON s.seq = link.snapshot_seq
            WHERE state.package_name = ?
            ORDER BY s.captured_at_millis DESC LIMIT ?
            """.trimIndent(),
            arrayOf(packageName, limit.coerceIn(1, 20_000).toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                points.add(
                    AppPoint(
                        Instant.ofEpochMilli(cursor.getLong(0)),
                        cursor.string("version_name"),
                        cursor.long("storage_bytes"),
                        cursor.long("foreground_millis"),
                    ),
                )
            }
        }
        points.reverse()
        return points
    }

    /** Instante de la captura más reciente, o `null` si el historial está vacío. */
    fun lastCapturedAt(): Instant? =
        helper.readableDatabase.rawQuery(
            "SELECT MAX(captured_at_millis) AS last FROM ${SnapshotDatabase.TABLE_SNAPSHOT}",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) Instant.ofEpochMilli(cursor.getLong(0)) else null
        }

    fun firstCapturedAt(): Instant? =
        helper.readableDatabase.rawQuery(
            "SELECT MIN(captured_at_millis) FROM ${SnapshotDatabase.TABLE_SNAPSHOT}",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) Instant.ofEpochMilli(cursor.getLong(0)) else null
        }

    /** Todo paquete visto alguna vez, con su nombre más reciente. */
    fun observedApps(): Map<String, String> =
        helper.readableDatabase.rawQuery(
            "SELECT package_name, label, MAX(id) FROM ${SnapshotDatabase.TABLE_APP_STATE} GROUP BY package_name",
            null,
        ).use { cursor ->
            val apps = HashMap<String, String>()
            while (cursor.moveToNext()) {
                apps[cursor.getString(0)] = cursor.getString(1) ?: cursor.getString(0)
            }
            apps
        }

    fun count(): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT}",
            null,
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /**
     * Etiquetas ya observadas, por paquete y versión, tomadas de la captura más reciente.
     *
     * Existe por rendimiento: `ApplicationInfo.loadLabel()` abre el APK del paquete para
     * leer su tabla de recursos, y hacerlo con 255 paquetes costaba 3.971 ms — el 34% de la
     * captura. El nombre visible de una app solo cambia cuando cambia su versión, así que
     * la pareja `(paquete, versionCode)` identifica una etiqueta ya conocida y permite
     * saltarse esa lectura. No es una caché nueva que mantener: son datos que el historial
     * ya guarda.
     */
    fun knownLabels(): Map<String, Pair<Long?, String>> {
        val labels = HashMap<String, Pair<Long?, String>>()
        helper.readableDatabase.rawQuery(
            """
            SELECT package_name, version_code, label
            FROM ${SnapshotDatabase.TABLE_APP}
            WHERE snapshot_id = (
                SELECT id FROM ${SnapshotDatabase.TABLE_SNAPSHOT}
                ORDER BY captured_at_millis DESC LIMIT 1
            )
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val packageName = cursor.getString(0) ?: continue
                val versionCode = if (cursor.isNull(1)) null else cursor.getLong(1)
                val label = cursor.getString(2) ?: continue
                labels[packageName] = versionCode to label
            }
        }
        return labels
    }

    /**
     * Capacidades guardadas con una captura, con sus seis estados.
     *
     * Si la captura es anterior a esta tabla, se reconstruye de forma conservadora desde los
     * booleanos del contrato (ver `CapabilityRegistry.fromSnapshotCapabilities`).
     */
    fun capabilitiesOf(snapshotId: String): CapabilityRegistry {
        val capabilities = mutableListOf<Capability>()
        helper.readableDatabase.query(
            SnapshotDatabase.TABLE_CAPABILITY,
            null,
            "snapshot_id = ?",
            arrayOf(snapshotId),
            null,
            null,
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toCapability()?.let(capabilities::add)
            }
        }
        return if (capabilities.isEmpty()) CapabilityRegistry.empty() else CapabilityRegistry.of(capabilities)
    }

    /** Cambios guardados dentro de un rango, los más recientes primero. */
    fun listChanges(from: Instant, to: Instant): List<ChangeEvent> {
        val events = mutableListOf<ChangeEvent>()
        helper.readableDatabase.query(
            SnapshotDatabase.TABLE_CHANGE,
            null,
            "at_millis BETWEEN ? AND ?",
            arrayOf(from.toEpochMilli().toString(), to.toEpochMilli().toString()),
            null,
            null,
            "at_millis DESC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toChangeEvent()?.let(events::add)
            }
        }
        return events
    }

    /** Los [limit] cambios más recientes, del más nuevo al más antiguo. */
    fun recentChanges(limit: Int): List<ChangeEvent> {
        val events = mutableListOf<ChangeEvent>()
        helper.readableDatabase.query(
            SnapshotDatabase.TABLE_CHANGE, null, null, null, null, null,
            "at_millis DESC", limit.coerceAtLeast(0).toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toChangeEvent()?.let(events::add)
            }
        }
        return events
    }

    /** Una página de cambios con las cuentas que necesita la pantalla. */
    class ChangePage(
        val events: List<ChangeEvent>,
        val total: Int,
        val countByKind: Map<ChangeKind, Int>,
        val deduplicated: Int,
    )

    /**
     * Cambios paginados en SQL, con el mismo criterio que `TimelineEngine.page`: los que cuentan
     * el mismo hecho (tipo, paquete, instante y variación) son uno solo, y el orden es total.
     *
     * @param kinds tipos que se quieren ver; las cuentas incluyen siempre todos
     */
    fun changePage(kinds: Set<ChangeKind>, offset: Int, limit: Int): ChangePage {
        val db = helper.readableDatabase
        val fact = "kind, IFNULL(package_name, '-'), at_millis, delta"
        val counts = HashMap<ChangeKind, Int>()
        db.rawQuery(
            "SELECT kind, COUNT(*) FROM (SELECT kind FROM ${SnapshotDatabase.TABLE_CHANGE} GROUP BY $fact) GROUP BY kind",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching { ChangeKind.valueOf(cursor.getString(0)) }.getOrNull()?.let { counts[it] = cursor.getInt(1) }
            }
        }
        val stored = db.rawQuery("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_CHANGE}", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val events = ArrayList<ChangeEvent>()
        db.rawQuery(
            """
            SELECT * FROM ${SnapshotDatabase.TABLE_CHANGE}
            WHERE kind IN (${kinds.joinToString(",") { "'${it.name}'" }})
            GROUP BY $fact
            ORDER BY at_millis DESC, magnitude DESC, id ASC LIMIT ? OFFSET ?
            """.trimIndent(),
            arrayOf(limit.toString(), offset.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toChangeEvent()?.let(events::add)
            }
        }
        return ChangePage(events, kinds.sumOf { counts[it] ?: 0 }, counts, stored - counts.values.sum())
    }

    /** Recorre todos los cambios, del más antiguo al más reciente, sin retenerlos. */
    fun forEachChange(block: (ChangeEvent) -> Unit) {
        helper.readableDatabase.query(
            SnapshotDatabase.TABLE_CHANGE, null, null, null, null, null, "at_millis ASC, id ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toChangeEvent()?.let(block)
            }
        }
    }

    /** El instante de todos los cambios: para contarlos no hace falta cargarlos. */
    fun changeTimes(): LongArray =
        helper.readableDatabase.rawQuery(
            "SELECT at_millis FROM ${SnapshotDatabase.TABLE_CHANGE} ORDER BY at_millis",
            null,
        ).use { cursor ->
            val times = LongArray(cursor.count)
            var index = 0
            while (cursor.moveToNext()) {
                times[index++] = cursor.getLong(0)
            }
            times
        }

    /** Intentos de captura recientes, para explicar huecos. */
    fun recentAttempts(limit: Int = 50): List<CaptureAttempt> {
        val attempts = mutableListOf<CaptureAttempt>()
        helper.readableDatabase.query(
            SnapshotDatabase.TABLE_CAPTURE_ATTEMPT,
            null,
            null,
            null,
            null,
            null,
            "started_millis DESC",
            limit.coerceIn(1, 500).toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                attempts.add(
                    CaptureAttempt(
                        startedAt = Instant.ofEpochMilli(cursor.getLong(cursor.getColumnIndexOrThrow("started_millis"))),
                        finishedAt = cursor.long("finished_millis")?.let(Instant::ofEpochMilli),
                        trigger = runCatching { CaptureTrigger.valueOf(cursor.string("trigger") ?: "") }
                            .getOrDefault(CaptureTrigger.MANUAL),
                        status = runCatching { CaptureStatus.valueOf(cursor.string("status") ?: "") }
                            .getOrDefault(CaptureStatus.FAILED),
                        snapshotId = cursor.string("snapshot_id"),
                        error = cursor.string("error"),
                    ),
                )
            }
        }
        return attempts
    }

    // ── Privacidad ────────────────────────────────────────────────────────────

    /**
     * Borra todo el historial. Operación destructiva: la confirma la interfaz, no esta clase.
     *
     * Se borra en una transacción y se recupera el espacio con `VACUUM`: sin eso, los datos
     * borrados seguirían en el fichero y «eliminar el historial» sería una verdad a medias.
     */
    fun deleteAll() {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            // El cascade se encarga de snapshot_app/observation/capability.
            db.delete(SnapshotDatabase.TABLE_SNAPSHOT, null, null)
            db.delete(SnapshotDatabase.TABLE_CHANGE, null, null)
            db.delete(SnapshotDatabase.TABLE_CAPTURE_ATTEMPT, null, null)
            // Los estados no cuelgan de ningún snapshot, así que el cascade no los alcanza.
            db.delete(SnapshotDatabase.TABLE_APP_STATE, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        db.execSQL("VACUUM")
    }

    /**
     * Aplica la retención: borra lo anterior a [keepDays] días.
     *
     * @return cuántas capturas se borraron
     */
    fun applyRetention(keepDays: Int, now: Instant): Int {
        if (keepDays <= 0) {
            return 0
        }
        val cutoff = now.minusSeconds(keepDays * 86_400L).toEpochMilli()
        val db = helper.writableDatabase
        db.beginTransaction()
        return try {
            val removed = db.delete(
                SnapshotDatabase.TABLE_SNAPSHOT,
                "captured_at_millis < ?",
                arrayOf(cutoff.toString()),
            )
            db.delete(SnapshotDatabase.TABLE_CHANGE, "at_millis < ?", arrayOf(cutoff.toString()))
            // Los enlaces se van en cascada con su snapshot, pero los estados a los que ya
            // no apunta nadie son los que ocupan sitio: sin esta recogida, aplicar la
            // retención no liberaría prácticamente nada.
            if (removed > 0) {
                purgeOrphanAppStates(db)
            }
            db.setTransactionSuccessful()
            removed
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Devuelve al sistema el espacio que la retención dejó libre.
     *
     * Borrar filas no encoge el fichero: SQLite marca las páginas como reutilizables y el
     * `.db` sigue ocupando lo mismo en disco. Para una app cuyo argumento es «mira cuánto
     * espacio tienes», dejar 40 MB muertos sería contradictorio.
     *
     * Va aparte de [applyRetention] porque `VACUUM` no puede ejecutarse dentro de una
     * transacción y reescribe la base entera: es una operación cara que conviene hacer
     * después de un borrado grande, no en cada captura.
     */
    fun compact() {
        helper.writableDatabase.execSQL("VACUUM")
    }

    fun close() {
        helper.close()
    }

    /** Qué haría [restoreFrom], sin hacerlo. */
    data class RestorePlan(
        val snapshots: Int,
        val alreadyPresent: Int,
        val changes: Int,
        val from: Instant?,
        val to: Instant?,
    ) {
        val toAdd: Int get() = snapshots - alreadyPresent
    }

    /**
     * Compara un historial ya validado con este.
     *
     * Una captura con el mismo identificador y **distinto contenido** no se puede combinar sin
     * perder una de las dos, así que se rechaza la operación entera en lugar de elegir.
     */
    fun planRestore(staging: SnapshotRepository, checkpoint: (Int) -> Unit = {}): RestorePlan {
        var total = 0
        var present = 0
        staging.forEachBatch { batch ->
            val known = existing(batch)
            present += batch.count { it.snapshot.id() in known }
            total += batch.size
            checkpoint(total)
        }
        val heads = staging.listSummaries()
        return RestorePlan(
            total,
            present,
            staging.changeTimes().size,
            heads.firstOrNull()?.capturedAt,
            heads.lastOrNull()?.capturedAt,
        )
    }

    /**
     * Añade a este historial lo que le falte de [staging], **todo o nada**.
     *
     * Va en una sola transacción: un conflicto, un fallo de disco, una cancelación o la muerte
     * del proceso dejan el historial exactamente como estaba. Nunca se modifica una captura
     * existente.
     *
     * @param checkpoint se llama con las capturas recorridas; si lanza, se deshace todo
     * @return cuántas capturas se añadieron
     */
    fun restoreFrom(staging: SnapshotRepository, checkpoint: (Int) -> Unit = {}): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            var added = 0
            var seen = 0
            AppStateWriter(db).use { writer ->
                staging.forEachBatch { batch ->
                    val known = existing(batch)
                    for (stored in batch) {
                        if (stored.snapshot.id() !in known) {
                            save(
                                db, writer, stored.snapshot, stored.registry, stored.status,
                                stored.partialErrors,
                            )
                            added++
                        }
                    }
                    seen += batch.size
                    checkpoint(seen)
                }
            }
            // Los cambios solo acompañan a capturas nuevas, y nunca reemplazan uno existente.
            if (added > 0) {
                val detectedAt = Instant.now()
                staging.forEachChange { event ->
                    db.insertWithOnConflict(
                        SnapshotDatabase.TABLE_CHANGE,
                        null,
                        changeValues(event, detectedAt),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
            }
            db.setTransactionSuccessful()
            return added
        } finally {
            db.endTransaction()
        }
    }

    private fun forEachBatch(block: (List<StoredSnapshot>) -> Unit) {
        val pending = ArrayList<StoredSnapshot>(RESTORE_BATCH)
        forEachStored(batch = RESTORE_BATCH) {
            pending.add(it)
            if (pending.size == RESTORE_BATCH) {
                block(pending)
                pending.clear()
            }
        }
        if (pending.isNotEmpty()) {
            block(pending)
        }
    }

    /** Los identificadores de [incoming] que ya están aquí, tras comprobar que son iguales. */
    private fun existing(incoming: List<StoredSnapshot>): Set<String> {
        val ids = incoming.map { it.snapshot.id() }
        val mine = readWhere(
            "s.id IN (${ids.joinToString(",") { "?" }})",
            ids.toTypedArray(),
            StateReader(),
        ).associateBy { it.id() }
        for (stored in incoming) {
            val old = mine[stored.snapshot.id()] ?: continue
            require(comparable(old) == comparable(stored.snapshot)) {
                "La captura ${old.id()} ya existe con otro contenido. No se modificó el historial."
            }
        }
        return mine.keys
    }

    /** El orden de apps y notas depende de los identificadores de fila, no del contenido. */
    private fun comparable(snapshot: Snapshot): Any = listOf(
        snapshot.schemaVersion(),
        snapshot.capturedAt(),
        snapshot.device(),
        snapshot.capabilities(),
        snapshot.apps().toSet(),
        snapshot.observations().toSet(),
    )

    private fun parseStrings(json: String?): List<String> =
        if (json.isNullOrEmpty()) {
            emptyList()
        } else {
            runCatching { JSONArray(json).let { a -> (0 until a.length()).map(a::getString) } }
                .getOrDefault(emptyList())
        }

    // ── Mapeo ─────────────────────────────────────────────────────────────────

    private fun snapshotValues(
        snapshot: Snapshot,
        status: CaptureStatus,
        partialErrors: List<String>,
    ): ContentValues {
        val device = snapshot.device()
        return ContentValues().apply {
            put("id", snapshot.id())
            put("schema_version", snapshot.schemaVersion() ?: "1.0")
            put("captured_at_millis", snapshot.capturedAt().toEpochMilli())
            put("status", status.name)
            putStringOrNull("manufacturer", device?.manufacturer())
            putStringOrNull("model", device?.model())
            putStringOrNull("android_release", device?.androidRelease())
            putLongOrNull("sdk_int", device?.sdkInt()?.toLong())
            putStringOrNull("security_patch", device?.securityPatch())
            putLongOrNull("storage_total_bytes", device?.storage()?.totalBytes())
            putLongOrNull("storage_free_bytes", device?.storage()?.freeBytes())
            putLongOrNull("memory_total_bytes", device?.memory()?.totalBytes())
            putLongOrNull("memory_avail_bytes", device?.memory()?.availBytes())
            putLongOrNull("memory_low", device?.memory()?.let { if (it.lowMemory()) 1L else 0L })
            putLongOrNull("battery_level", device?.battery()?.levelPercent()?.toLong())
            putLongOrNull("battery_charging", device?.battery()?.let { if (it.charging()) 1L else 0L })
            putLongOrNull("battery_cycles", device?.battery()?.cycleCount()?.toLong())
            put("app_count", snapshot.apps().map { it.packageName() }.distinct().size)
            putLongOrNull("usage_total_millis", snapshot.foregroundTotalMillis().orElse(null))
            putStringOrNull(
                "partial_errors",
                if (partialErrors.isEmpty()) null else JSONArray(partialErrors).toString(),
            )
        }
    }

    /**
     * Huella de un estado de aplicación.
     *
     * **Tiene que dar exactamente lo mismo que `SnapshotDatabase.FINGERPRINT_SQL`**, que es
     * la versión en SQL que usa la migración de v1 a v2. Si divergieran, los estados
     * migrados y los nuevos no se reconocerían como iguales: todo seguiría funcionando,
     * pero una aplicación sin cambios dejaría de deduplicarse y el ahorro se evaporaría en
     * silencio. Hay una prueba instrumentada que compara las dos implementaciones sobre la
     * misma fila.
     *
     * Reglas que hay que respetar al tocar esto:
     *  - `null` se escribe como cadena vacía, igual que hace `ifnull(x, '')` en SQL;
     *  - el separador es `char(31)` (US), que no aparece en nombres ni versiones, y evita
     *    que dos campos contiguos se confundan al pegarse;
     *  - los números van en decimal sin signo ni separador de miles, que es como los
     *    convierte SQLite al concatenarlos.
     */
    private fun fingerprintOf(app: AppEntry): String {
        val separator = ''
        return buildString {
            append(app.packageName()).append(separator)
            append(app.label() ?: app.packageName()).append(separator)
            append(app.versionName() ?: "").append(separator)
            append(app.versionCode()?.toString() ?: "").append(separator)
            append(app.firstInstallTime()?.toEpochMilli()?.toString() ?: "").append(separator)
            append(app.lastUpdateTime()?.toEpochMilli()?.toString() ?: "").append(separator)
            append(app.storageBytes()?.toString() ?: "").append(separator)
            append(app.dataBytes()?.toString() ?: "").append(separator)
            append(app.cacheBytes()?.toString() ?: "").append(separator)
            append(app.foregroundMillis()?.toString() ?: "").append(separator)
            append(app.lastTimeUsed()?.toEpochMilli()?.toString() ?: "")
        }
    }

    /**
     * Borra los estados a los que ya no apunta ninguna captura.
     *
     * Sin esto, la retención dejaría de liberar espacio: los enlaces caerían en cascada con
     * su snapshot, pero las filas de datos —que son las que pesan— se quedarían para
     * siempre. Se llama después de cualquier borrado de capturas.
     *
     * @return cuántos estados se recogieron
     */
    private fun purgeOrphanAppStates(db: SQLiteDatabase): Int = db.delete(
        SnapshotDatabase.TABLE_APP_STATE,
        """
        id NOT IN (SELECT app_state_id FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP})
        """.trimIndent(),
        null,
    )

    /**
     * Enlaza aplicaciones con capturas, reutilizando su estado si ya existe.
     *
     * Es el corazón del ahorro de v2: una aplicación que no cambió respecto a cualquier
     * captura anterior no escribe una fila de datos nueva, solo un enlace de dos enteros.
     *
     * Las sentencias van compiladas porque se repiten una vez por aplicación. Y el estado ya
     * resuelto se recuerda **por identidad**: al restaurar, todas las capturas que comparten
     * un estado comparten también la instancia, y solo la primera tiene que buscarlo.
     */
    private inner class AppStateWriter(db: SQLiteDatabase) : AutoCloseable {
        private val insertState = db.compileStatement(
            """
            INSERT OR IGNORE INTO ${SnapshotDatabase.TABLE_APP_STATE} (
                package_name, label, version_name, version_code, first_install_time,
                last_update_time, storage_bytes, data_bytes, cache_bytes, foreground_millis,
                last_time_used, fingerprint
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent(),
        )
        private val findState = db.compileStatement(
            "SELECT id FROM ${SnapshotDatabase.TABLE_APP_STATE} WHERE fingerprint = ?",
        )
        private val insertLink = db.compileStatement(
            "INSERT OR IGNORE INTO ${SnapshotDatabase.TABLE_SNAPSHOT_APP} " +
                "(snapshot_seq, app_state_id) VALUES (?,?)",
        )
        private val resolved = java.util.IdentityHashMap<AppEntry, Long>()

        fun link(seq: Long, app: AppEntry) {
            val stateId = resolved[app] ?: stateId(app).also {
                if (resolved.size >= MAX_RESOLVED) {
                    resolved.clear()
                }
                resolved[app] = it
            }
            insertLink.bindLong(1, seq)
            insertLink.bindLong(2, stateId)
            insertLink.execute()
        }

        private fun stateId(app: AppEntry): Long {
            val fingerprint = fingerprintOf(app)
            // Primero se busca: entre dos capturas casi ninguna aplicación cambia.
            find(fingerprint)?.let { return it }
            insertState.run {
                bindString(1, app.packageName())
                bindString(2, app.label() ?: app.packageName())
                bindOrNull(3, app.versionName())
                bindOrNull(4, app.versionCode())
                bindOrNull(5, app.firstInstallTime()?.toEpochMilli())
                bindOrNull(6, app.lastUpdateTime()?.toEpochMilli())
                bindOrNull(7, app.storageBytes())
                bindOrNull(8, app.dataBytes())
                bindOrNull(9, app.cacheBytes())
                bindOrNull(10, app.foregroundMillis())
                bindOrNull(11, app.lastTimeUsed()?.toEpochMilli())
                bindString(12, fingerprint)
                val id = executeInsert()
                // Sin estado no hay enlace, y una captura a la que le falta una app sin decirlo
                // es peor que una captura que falla: se aborta la transacción entera.
                return if (id != -1L) id else checkNotNull(find(fingerprint)) {
                    "No se pudo guardar el estado de ${app.packageName()}"
                }
            }
        }

        private fun find(fingerprint: String): Long? {
            findState.bindString(1, fingerprint)
            return try {
                findState.simpleQueryForLong()
            } catch (missing: SQLiteDoneException) {
                null
            }
        }

        override fun close() {
            insertState.close()
            findState.close()
            insertLink.close()
        }
    }

    private fun SQLiteStatement.bindOrNull(index: Int, value: String?) {
        if (value == null) bindNull(index) else bindString(index, value)
    }

    private fun SQLiteStatement.bindOrNull(index: Int, value: Long?) {
        if (value == null) bindNull(index) else bindLong(index, value)
    }

    /**
     * El entero con el que los enlaces nombran a una captura.
     *
     * Reutilizar el de una captura ya borrada es seguro: sus enlaces se fueron en cascada.
     */
    private fun nextSeq(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT IFNULL(MAX(seq), 0) + 1 FROM ${SnapshotDatabase.TABLE_SNAPSHOT}", null)
            .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 1L }

    private fun observationValues(snapshotId: String, observation: Observation): ContentValues =
        ContentValues().apply {
            put("snapshot_id", snapshotId)
            put("field", observation.field())
            put("source", observation.source())
            put("confidence", observation.confidence().wire())
            putStringOrNull("note", observation.note())
        }

    private fun capabilityValues(snapshotId: String, capability: Capability): ContentValues =
        ContentValues().apply {
            put("snapshot_id", snapshotId)
            put("capability", capability.id().wire())
            put("state", capability.state().wire())
            putStringOrNull("detail", capability.detail())
            put("sdk_int", capability.checkedAtSdkInt())
        }

    private fun changeValues(event: ChangeEvent, detectedAt: Instant): ContentValues =
        ContentValues().apply {
            put("id", event.id())
            put("kind", event.kind().name)
            put("at_millis", event.at().toEpochMilli())
            put("detected_at_millis", detectedAt.toEpochMilli())
            put("bucket", event.bucket().wire())
            put("title", event.title())
            put("delta", event.delta())
            put("magnitude", event.magnitude())
            putStringOrNull("sub", event.sub())
            putStringOrNull("note", event.note())
            put("confidence", event.confidence().wire())
            put("source", event.source())
            putStringOrNull("package_name", event.packageName())
            putLongOrNull("window_from_millis", event.window()?.from()?.toEpochMilli())
            putLongOrNull("window_to_millis", event.window()?.to()?.toEpochMilli())
            putStringOrNull("meta_json", metaJson(event.meta()))
        }

    private fun metaJson(meta: List<MetaEntry>?): String? {
        if (meta.isNullOrEmpty()) {
            return null
        }
        val array = JSONArray()
        for (entry in meta) {
            array.put(JSONObject().put("k", entry.k()).put("v", entry.v()))
        }
        return array.toString()
    }

    private fun Cursor.toSnapshot(
        apps: List<AppEntry>,
        observations: List<Observation>,
        registry: CapabilityRegistry,
    ): Snapshot {
        // Basta con conocer la capacidad total: el espacio libre puede no haberse podido medir
        // y viaja como `null`. Exigir ambos borraría el dato que sí se tiene.
        val storage = long("storage_total_bytes")?.let { total ->
            StorageInfo(total, long("storage_free_bytes"))
        }
        val memory = long("memory_total_bytes")?.let { total ->
            MemoryInfo(total, long("memory_avail_bytes"), long("memory_low") == 1L)
        }
        val battery = int("battery_level")?.let { level ->
            BatteryInfo(level, long("battery_charging") == 1L, int("battery_cycles"))
        }
        return Snapshot(
            string("schema_version") ?: "1.0",
            string("id"),
            Instant.ofEpochMilli(getLong(getColumnIndexOrThrow("captured_at_millis"))),
            DeviceState(
                string("manufacturer"),
                string("model"),
                string("android_release"),
                int("sdk_int"),
                string("security_patch"),
                storage,
                memory,
                battery,
            ),
            // Proyección al contrato de snapshot; el registro completo vive en su tabla.
            registry.toSnapshotCapabilities(),
            apps,
            observations,
        )
    }

    private fun Cursor.toCapability(): Capability? {
        val id = runCatching { CapabilityId.fromWire(string("capability") ?: "") }.getOrNull()
            ?: return null
        val state = runCatching { CapabilityState.fromWire(string("state") ?: "") }.getOrNull()
            ?: return null
        return Capability.of(id, state, string("detail"), int("sdk_int") ?: 0)
    }

    private fun Cursor.toAppEntry(): AppEntry = AppEntry(
        string("package_name"),
        string("label"),
        string("version_name"),
        long("version_code"),
        long("first_install_time")?.let(Instant::ofEpochMilli),
        long("last_update_time")?.let(Instant::ofEpochMilli),
        long("storage_bytes"),
        long("data_bytes"),
        long("cache_bytes"),
        long("foreground_millis"),
        long("last_time_used")?.let(Instant::ofEpochMilli),
    )

    private fun Cursor.toObservation(): Observation = Observation(
        string("field"),
        string("source"),
        runCatching { Confidence.fromWire(string("confidence") ?: "") }.getOrDefault(Confidence.MEDIA),
        string("note"),
    )

    private fun Cursor.toChangeEvent(): ChangeEvent? {
        val kind = runCatching { ChangeKind.valueOf(string("kind") ?: "") }.getOrNull() ?: return null
        val bucket = runCatching { TimeBucket.fromWire(string("bucket") ?: "") }
            .getOrDefault(TimeBucket.ANTES)
        val from = long("window_from_millis")
        val to = long("window_to_millis")
        return ChangeEvent.builder(
            kind,
            Instant.ofEpochMilli(getLong(getColumnIndexOrThrow("at_millis"))),
            bucket,
        )
            .id(string("id"))
            .title(string("title") ?: "")
            .delta(string("delta") ?: "")
            .magnitude(int("magnitude") ?: 1)
            .sub(string("sub"))
            .note(string("note"))
            .confidence(
                runCatching { Confidence.fromWire(string("confidence") ?: "") }
                    .getOrDefault(Confidence.MEDIA),
            )
            .source(string("source") ?: "desconocido")
            .packageName(string("package_name"))
            .window(
                if (from != null && to != null) {
                    ObservationWindow(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to))
                } else {
                    null
                },
            )
            .meta(parseMeta(string("meta_json")))
            .build()
    }

    private fun parseMeta(json: String?): List<MetaEntry> {
        if (json.isNullOrEmpty()) {
            return emptyList()
        }
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                MetaEntry(item.optString("k"), item.optString("v"))
            }
        } catch (error: org.json.JSONException) {
            // Un meta ilegible no debe impedir mostrar el evento.
            emptyList()
        }
    }

    // ── Lectura de cursores con `null` honesto ────────────────────────────────

    private fun Cursor.string(column: String): String? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getString(index)
    }

    private fun Cursor.long(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getLong(index)
    }

    private fun Cursor.int(column: String): Int? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getInt(index)
    }

    private fun ContentValues.putStringOrNull(key: String, value: String?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun ContentValues.putLongOrNull(key: String, value: Long?) {
        if (value == null) putNull(key) else put(key, value)
    }

    companion object {
        private const val RESTORE_BATCH = 40
        private const val MAX_RESOLVED = 8_000

        @Volatile
        private var shared: SnapshotRepository? = null

        /**
         * El historial del teléfono, con **una sola** conexión para todo el proceso.
         *
         * Con una conexión por módulo, una restauración larga hacía que la captura de fondo
         * fallara con `SQLITE_BUSY`; compartiéndola, simplemente espera su turno. No se cierra:
         * vive lo que viva el proceso.
         */
        fun shared(context: Context): SnapshotRepository =
            shared ?: synchronized(this) {
                shared ?: SnapshotRepository(context.applicationContext).also { shared = it }
            }
    }
}
