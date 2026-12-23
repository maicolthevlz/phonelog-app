package com.phonelogapp.expansion

import com.phonelog.core.model.*
import com.phonelog.core.diff.*
import org.json.JSONObject
import java.time.Instant
import java.security.MessageDigest

/**
 * Lector de la versión 1 de Life Archive (un único JSON de hasta 8 MiB) y validadores comunes.
 *
 * Ya no se escriben archivos así; [wrap] queda para probar que los antiguos se siguen abriendo.
 */
internal object ArchiveCodec {
    const val MAX_BYTES = 8 * 1024 * 1024
    fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun wrap(payload: String): String = JSONObject().put("format", "phonelog-life-archive").put("version", 1)
        .put("sha256", digest(payload.toByteArray(Charsets.UTF_8))).put("payload", payload).toString()
    data class Archive(val snapshots: List<Snapshot>, val changes: List<ChangeEvent>)
    fun parse(text: String): Archive {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Archivo mayor que 8 MiB" }
        checkDepth(text)
        val envelope = JSONObject(text)
        require(envelope.getString("format") == "phonelog-life-archive" && envelope.getInt("version") == 1) { "Formato de archivo incompatible" }
        val payload = envelope.getString("payload")
        checkDepth(payload)
        require(digest(payload.toByteArray(Charsets.UTF_8)) == envelope.getString("sha256")) { "La huella SHA-256 no coincide" }
        val root = JSONObject(payload)
        require(root.getString("schemaVersion") == "1.0") { "Versión de historial incompatible" }
        val array = root.getJSONArray("snapshots")
        require(array.length() in 0..10000) { "Máximo 10000 capturas" }
        val snapshots = (0 until array.length()).map { snapshot(array.getJSONObject(it)) }
        require(snapshots.map { it.id() }.toSet().size == snapshots.size) { "IDs de captura duplicados" }
        val changes = root.getJSONArray("changes")
        require(changes.length() <= 100000)
        val events = (0 until changes.length()).map { change(changes.getJSONObject(it)) }
        require(events.map { it.id() }.toSet().size == events.size) { "IDs de cambio duplicados" }
        return Archive(snapshots, events)
    }
    fun JSONObject.string(k: String): String? = if (isNull(k)) null else getString(k).also { require(it.length <= 4096) }
    fun JSONObject.number(k: String): Long? = if (isNull(k)) null else {
        val value = get(k)
        require(value is Int || value is Long) { "$k debe ser un entero no negativo" }
        (value as Number).toLong().also { require(it >= 0) }
    }
    fun packageName(value: String): String = value.also {
        require(it.matches(PACKAGE) && it.length <= 255) { "nombre de paquete no válido" }
    }
    private val PACKAGE = Regex("[A-Za-z0-9_.]+")
    fun checkDepth(text: String) {
        var depth = 0; var inString = false; var escaped = false
        for (ch in text) {
            if (inString) { if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') inString = false }
            else if (ch == '"') inString = true
            else if (ch == '{' || ch == '[') { depth++; require(depth <= 24) { "JSON demasiado anidado" } }
            else if (ch == '}' || ch == ']') { depth--; require(depth >= 0) }
        }
        require(depth == 0 && !inString) { "JSON incompleto" }
    }
    private fun JSONObject.instant(k: String): Instant? = string(k)?.let { Instant.parse(it) }
    private fun snapshot(s: JSONObject): Snapshot {
        require(s.getString("schemaVersion") == "1.0")
        val id = s.getString("id"); require(id.isNotBlank() && id.length <= 200)
        val at = Instant.parse(s.getString("capturedAt")); require(!at.isAfter(Instant.now().plusSeconds(300)))
        val d = s.optJSONObject("device")
        val st = d?.optJSONObject("storage")
        val mem = d?.optJSONObject("memory")
        val bat = d?.optJSONObject("battery")
        val device = d?.let { DeviceState(it.string("manufacturer"), it.string("model"), it.string("androidRelease"), it.number("sdkInt")?.toInt(), it.string("securityPatch"),
            st?.let { v -> StorageInfo(requireNotNull(v.number("totalBytes")), v.number("freeBytes")) },
            mem?.let { v -> MemoryInfo(requireNotNull(v.number("totalBytes")), v.number("availBytes"), v.getBoolean("lowMemory")) },
            bat?.let { v -> BatteryInfo(v.number("levelPercent")?.toInt(), v.getBoolean("charging"), v.number("cycleCount")?.toInt()) }) }
        val cap = s.optJSONObject("capabilities")
        require(d != null && cap != null) { "El archivo debe contener el estado del dispositivo y la proyección histórica de capacidades" }
        val capabilities = cap?.let { Capabilities(it.getBoolean("usageAccess"), it.getBoolean("appStorageStats"), PackageVisibility.fromWire(it.getString("packageVisibility"))) }
        val apps = s.getJSONArray("apps"); require(apps.length() <= 5000)
        val entries = (0 until apps.length()).map { i ->
            val a = apps.getJSONObject(i)
            val pkg = packageName(a.getString("packageName"))
            AppEntry(pkg, a.string("label"), a.string("versionName"), a.number("versionCode"), a.instant("firstInstallTime"), a.instant("lastUpdateTime"),
                a.number("storageBytes"), a.number("dataBytes"), a.number("cacheBytes"), a.number("foregroundMillis"), a.instant("lastTimeUsed"))
        }
        require(entries.map { it.packageName() }.toSet().size == entries.size)
        val observations = s.getJSONArray("observations"); require(observations.length() <= 100)
        val obs = (0 until observations.length()).map { i -> val o = observations.getJSONObject(i)
            Observation(o.getString("field"), o.getString("source"), Confidence.fromWire(o.getString("confidence")), o.string("note")) }
        return Snapshot("1.0", id, at, device, capabilities, entries, obs)
    }
    fun change(e: JSONObject): ChangeEvent {
        val meta = e.getJSONArray("meta"); require(meta.length() <= 100)
        val window = e.optJSONObject("window")?.let { ObservationWindow(Instant.parse(it.getString("from")), Instant.parse(it.getString("to"))) }
        return ChangeEvent(e.getString("id"), ChangeKind.valueOf(e.getString("kind")), Instant.parse(e.getString("at")), TimeBucket.fromWire(e.getString("bucket")),
            e.getString("title"), e.getString("delta"), e.getInt("magnitude").also { require(it in 1..3) }, e.string("sub"), e.string("note"),
            Confidence.fromWire(e.getString("confidence")), e.getString("source"),
            (0 until meta.length()).map { val m = meta.getJSONObject(it); MetaEntry(m.getString("k"), m.getString("v")) }, e.string("packageName"), window)
    }
}
