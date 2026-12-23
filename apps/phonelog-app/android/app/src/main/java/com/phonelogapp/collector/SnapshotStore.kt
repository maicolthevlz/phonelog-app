package com.phonelogapp.collector

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Almacén local de capturas (ADR-0003): un documento JSON por snapshot + un índice.
 *
 * - `snapshot_snp_<iso>.json` — el snapshot completo, en el mismo formato que exporta el
 *   bundle y que ingiere el workbench (un solo formato, cero conversiones).
 * - `index.json` — `id`, instante y capacidades de cada captura, para poder listar el
 *   historial sin abrir todos los ficheros.
 *
 * La escritura es atómica (fichero temporal + rename): una captura interrumpida nunca
 * deja un JSON a medias, que es la única forma de corromper el historial.
 */
class SnapshotStore(private val directory: File = File(".")) {

    constructor(context: android.content.Context) : this(File(context.filesDir, "snapshots"))

    private val indexFile = File(directory, "index.json")

    init {
        directory.mkdirs()
    }

    /** Guarda (o reemplaza) una captura y actualiza el índice. */
    @Synchronized
    fun save(snapshot: JSONObject) {
        val id = snapshot.getString("id")
        writeAtomically(File(directory, "snapshot_$id.json"), snapshot.toString())
        updateIndex(snapshot)
    }

    /** Todas las capturas guardadas, en orden cronológico. */
    @Synchronized
    fun listJson(): JSONArray {
        val snapshots = JSONArray()
        for (file in snapshotFiles()) {
            val snapshot = readSnapshot(file) ?: continue
            snapshots.put(snapshot)
        }
        return snapshots
    }

    /**
     * Instante de la captura más reciente, o `null` si aún no hay ninguna.
     *
     * Se usa como inicio de la ventana de uso de la siguiente captura: el uso que se
     * declara es el de "desde la captura anterior hasta ahora".
     */
    @Synchronized
    fun lastCapturedAt(): Instant? {
        for (file in snapshotFiles().asReversed()) {
            val capturedAt = readSnapshot(file)?.optString("capturedAt").orEmpty()
            if (capturedAt.isNotEmpty()) {
                try {
                    return Instant.parse(capturedAt)
                } catch (error: java.time.format.DateTimeParseException) {
                    continue
                }
            }
        }
        return null
    }

    /** El bundle que el usuario exporta a mano hacia el workbench (ADR-0001). */
    fun bundleJson(exportedAt: Instant, changes: JSONArray): String =
        JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("exportedAt", formatter.format(exportedAt))
            .put("device", deviceLabel())
            .put("snapshots", listJson())
            .put("changes", changes)
            .toString()

    private fun snapshotFiles(): List<File> =
        directory
            .listFiles { file -> file.isFile && file.name.startsWith("snapshot_") && file.name.endsWith(".json") }
            ?.sortedBy { it.name }
            ?: emptyList()

    private fun readSnapshot(file: File): JSONObject? = try {
        JSONObject(file.readText())
    } catch (error: org.json.JSONException) {
        // Un fichero ilegible no debe impedir mostrar el resto del historial.
        null
    }

    private fun updateIndex(snapshot: JSONObject) {
        val index = try {
            JSONObject(indexFile.readText())
        } catch (error: Exception) {
            JSONObject().put("schemaVersion", SCHEMA_VERSION)
        }
        val entries = index.optJSONArray("snapshots")
        val kept = mutableListOf<JSONObject>()
        if (entries != null) {
            for (position in 0 until entries.length()) {
                val entry = entries.optJSONObject(position) ?: continue
                if (entry.optString("id") != snapshot.getString("id")) {
                    kept.add(entry)
                }
            }
        }
        val capabilities = snapshot.optJSONObject("capabilities")
        kept.add(
            JSONObject()
                .put("id", snapshot.getString("id"))
                .put("capturedAt", snapshot.getString("capturedAt"))
                .put("appCount", snapshot.optJSONArray("apps")?.length() ?: 0)
                .put("usageAccess", capabilities?.optBoolean("usageAccess") ?: false)
                .put("appStorageStats", capabilities?.optBoolean("appStorageStats") ?: false)
                .put("packageVisibility", capabilities?.optString("packageVisibility") ?: "filtered")
        )
        val sorted = JSONArray()
        kept.sortedBy { it.optString("capturedAt") }.forEach(sorted::put)
        index.put("snapshots", sorted)
        writeAtomically(indexFile, index.toString())
    }

    private fun writeAtomically(target: File, contents: String) {
        val temporary = File(directory, target.name + ".tmp")
        temporary.writeText(contents)
        if (!temporary.renameTo(target)) {
            // Algunos volúmenes no permiten rename sobre un fichero existente.
            target.writeText(contents)
            temporary.delete()
        }
    }

    private fun deviceLabel(): String =
        listOf(
            Build.MANUFACTURER,
            Build.MODEL,
        ).filter { !it.isNullOrBlank() }.joinToString(" ") + " \u00B7 Android " + Build.VERSION.RELEASE

    companion object {
        const val SCHEMA_VERSION = "1.0"

        /** Formato fijo (segundos, UTC): los nombres de fichero ordenan cronológicamente. */
        internal val formatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
    }
}
