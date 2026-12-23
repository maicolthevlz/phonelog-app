package com.phonelogapp.expansion

import com.phonelog.core.expansion.Experiments
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.SnapshotRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Los experimentos del usuario: guardarlos y medirlos. Las cuentas las hace [Experiments].
 *
 * Un experimento no guarda resultados, solo sus fechas. Así, si el historial crece o se restaura,
 * el resultado se recalcula con todo lo que haya.
 */
internal class ExperimentStore(
    private val repository: SnapshotRepository,
    private val preferences: CapturePreferences,
) {
    fun list(now: Instant = Instant.now()): JSONArray {
        val items = load()
        if (items.length() == 0) return items
        val measured = repository.listSummaries()
            .filter { it.usageAccess && it.usageTotalMillis != null }
            .mapTo(HashSet()) { it.capturedAt }
        val engine = Experiments()
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            val points = repository.appHistory(item.getString("packageName"), MAX_POINTS).map {
                // Si en esa ventana se midió el uso de otras apps y de esta no hay nada, fue cero.
                // Si no se midió nada, no se sabe, y no se inventa.
                val usage = if (it.capturedAt in measured) it.foregroundMillis ?: 0L else null
                Experiments.Point(it.capturedAt, usage, it.storageBytes)
            }
            val result = engine.evaluate(points, spec(item), ZoneId.systemDefault(), now)
            item.put("status", status(item)).put(
                "result",
                JSONObject().put("verdict", result.verdict().name).put("headline", result.headline())
                    .put("daysBefore", result.daysBefore()).put("daysDuring", result.daysDuring())
                    .put("before", result.before() ?: JSONObject.NULL).put("during", result.during() ?: JSONObject.NULL)
                    .put("change", result.change() ?: JSONObject.NULL)
                    .put("explanation", JSONArray(result.explanation())),
            )
        }
        return items
    }

    fun create(packageName: String, title: String, metric: String): JSONArray {
        val apps = repository.listRecent(1).lastOrNull()?.apps() ?: emptyList()
        val app = requireNotNull(apps.firstOrNull { it.packageName() == packageName }) {
            "Esa app no figura en la última captura"
        }
        val items = load()
        require(items.length() < LifeArchive.MAX_EXPERIMENTS) { "Máximo ${LifeArchive.MAX_EXPERIMENTS} experimentos" }
        val item = JSONObject().put("id", UUID.randomUUID().toString()).put("title", checkTitle(title))
            .put("packageName", packageName).put("label", app.label() ?: packageName)
            .put("metric", metric).put("startedAt", Instant.now().toString())
        spec(item)
        return save(items.put(item))
    }

    fun update(id: String, action: String, title: String?): JSONArray {
        val items = load()
        val index = (0 until items.length()).firstOrNull { items.getJSONObject(it).getString("id") == id }
        requireNotNull(index) { "Ese experimento ya no existe" }
        val item = items.getJSONObject(index)
        val now = Instant.now().toString()
        val status = status(item)
        when (action) {
            "rename" -> item.put("title", checkTitle(title ?: ""))
            "pause" -> {
                require(status == "running") { "Solo se puede pausar un experimento en marcha" }
                item.put("pauses", (item.optJSONArray("pauses") ?: JSONArray()).put(JSONObject().put("from", now)))
            }
            "resume" -> {
                require(status == "paused") { "El experimento no está en pausa" }
                closePause(item, now)
            }
            "finish" -> {
                require(status != "finished") { "El experimento ya estaba terminado" }
                if (status == "paused") closePause(item, now)
                item.put("finishedAt", now)
            }
            "remove" -> items.remove(index)
            else -> throw IllegalArgumentException("Acción desconocida")
        }
        if (action != "remove") spec(item)
        return save(items)
    }

    private fun closePause(item: JSONObject, now: String) {
        val pauses = item.getJSONArray("pauses")
        pauses.getJSONObject(pauses.length() - 1).put("to", now)
    }

    private fun load() = JSONObject(preferences.extension("experiments")).optJSONArray("items") ?: JSONArray()

    private fun save(items: JSONArray): JSONArray {
        preferences.saveExtension("experiments", JSONObject().put("items", items).toString())
        return list()
    }

    private fun checkTitle(title: String): String = title.trim().also {
        require(it.length in 1..120) { "Ponle un nombre de hasta 120 caracteres" }
    }

    companion object {
        private const val MAX_POINTS = 5_000

        fun status(item: JSONObject): String {
            val pauses = item.optJSONArray("pauses")
            return when {
                !item.isNull("finishedAt") -> "finished"
                pauses != null && pauses.length() > 0 && pauses.getJSONObject(pauses.length() - 1).isNull("to") -> "paused"
                else -> "running"
            }
        }

        /** Lee las fechas; lanza si el experimento no tiene sentido. */
        fun spec(item: JSONObject): Experiments.Spec {
            val pauses = item.optJSONArray("pauses") ?: JSONArray()
            require(pauses.length() <= 200) { "demasiadas pausas" }
            return Experiments.Spec(
                Experiments.Metric.valueOf(item.optString("metric").ifEmpty { "USAGE" }),
                Instant.parse(item.getString("startedAt")),
                if (item.isNull("finishedAt")) null else Instant.parse(item.getString("finishedAt")),
                (0 until pauses.length()).map { index ->
                    val pause = pauses.getJSONObject(index)
                    Experiments.Pause(
                        Instant.parse(pause.getString("from")),
                        if (pause.isNull("to")) null else Instant.parse(pause.getString("to")),
                    )
                },
            )
        }
    }
}
