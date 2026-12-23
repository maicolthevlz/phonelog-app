package com.phonelogapp.expansion

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.phonelog.core.expansion.DuplicateFinder
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest

/**
 * Analiza y borra **solo** lo que el usuario eligió en el selector de Android. No hay permiso
 * general de almacenamiento ni recorrido del sistema de archivos.
 *
 * Nunca preselecciona nada y nunca llama «basura» a un archivo: informa de tamaño, antigüedad y
 * copias exactas, y quien decide es el usuario.
 */
internal class AuthorizedCleaner(private val context: Context) {
    data class Item(
        val id: String,
        val uri: Uri,
        val name: String,
        val size: Long?,
        val modified: Long?,
        val mime: String?,
    )

    private val items = linkedMapOf<String, Item>()

    /** @param step (fase, hechos, total); lanza para cancelar */
    fun scan(roots: List<Uri>, tree: Boolean, step: (String, Int, Int) -> Unit): JSONObject {
        items.clear()
        val warnings = JSONArray()
        var complete = true
        val found = LinkedHashMap<String, Item>()
        for (root in roots.take(MAX_FILES)) {
            try {
                if (tree) {
                    val start = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
                    complete = walk(start, found, warnings, step) && complete
                } else {
                    info(root).let { found[it.id] = it }
                    step("list", found.size, roots.size)
                }
            } catch (error: SecurityException) {
                warnings.put("Android retiró el acceso a una de las selecciones.")
            } catch (error: IllegalArgumentException) {
                warnings.put("No se pudo leer una de las selecciones: ${error.message}")
            }
        }
        if (!complete || roots.size > MAX_FILES) {
            warnings.put("Hay más de $MAX_FILES elementos: el análisis es parcial. Prueba con una carpeta más concreta.")
        }

        val unreadable = HashSet<String>()
        val result = DuplicateFinder().find(
            found.values.mapNotNull { item -> item.size?.let { DuplicateFinder.FileRef(item.id, it) } },
            HASH_BUDGET,
            object : DuplicateFinder.Reader {
                override fun quick(file: DuplicateFinder.FileRef) = quickHash(found.getValue(file.id()))
                override fun full(file: DuplicateFinder.FileRef) = fullHash(found.getValue(file.id()), step)
                override fun checkpoint(done: Int, total: Int) = step("compare", done, total)
                override fun unreadable(file: DuplicateFinder.FileRef, error: Exception) {
                    // Cancelar no es un archivo ilegible: tiene que salir del bucle.
                    if (error is LifeArchive.Cancelled) throw error
                    unreadable.add(file.id())
                }
            },
        )
        items.putAll(found)
        if (unreadable.isNotEmpty()) warnings.put("${unreadable.size} archivos no se pudieron leer y no se comparan.")
        if (result.unverified().isNotEmpty()) {
            warnings.put("${result.unverified().size} archivos muy grandes coinciden en tamaño y extremos, pero no se leyeron enteros: no se afirma que sean copias.")
        }

        val group = HashMap<String, Int>()
        val copies = HashSet<String>()
        var duplicateBytes = 0L
        result.groups().forEachIndexed { index, files ->
            files.forEach { group[it.id()] = index }
            // Se propone conservar el más antiguo: suele ser el original.
            val original = files.minByOrNull { found.getValue(it.id()).modified ?: Long.MAX_VALUE } ?: files.first()
            files.filter { it !== original }.forEach { copies.add(it.id()); duplicateBytes += it.bytes() }
        }

        val now = System.currentTimeMillis()
        val rows = JSONArray()
        found.values.sortedByDescending { it.size ?: -1 }.forEach { item ->
            rows.put(
                JSONObject().put("id", item.id).put("name", item.name).put("bytes", item.size ?: JSONObject.NULL)
                    .put("modified", item.modified ?: JSONObject.NULL).put("kind", kindOf(item))
                    .put("group", group[item.id] ?: JSONObject.NULL).put("duplicate", item.id in copies)
                    .put("large", (item.size ?: 0) >= LARGE_BYTES)
                    .put("old", item.modified != null && item.modified > 0 && now - item.modified > OLD_MILLIS),
            )
        }
        return JSONObject().put("files", rows).put("warnings", warnings).put("duplicateBytes", duplicateBytes)
            .put(
                "message",
                "${found.size} archivos autorizados. Grandes: desde 100 MB. Antiguos: sin cambios en 6 meses. " +
                    "Copia: contenido idéntico comprobado byte a byte (SHA-256). Que algo sea antiguo o grande no significa que sobre.",
            )
    }

    /** Recorre una carpeta con una sola consulta por directorio. `false` si se alcanzó el límite. */
    private fun walk(
        start: Uri,
        found: MutableMap<String, Item>,
        warnings: JSONArray,
        step: (String, Int, Int) -> Unit,
    ): Boolean {
        val pending = ArrayDeque(listOf(start))
        val visited = HashSet<String>()
        while (pending.isNotEmpty()) {
            val folder = pending.removeFirst()
            if (!visited.add(folder.toString())) continue
            step("list", found.size, 0)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getDocumentId(folder))
            try {
                context.contentResolver.query(children, COLUMNS, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(start, cursor.getString(0))
                        val mime = cursor.getString(1)
                        if (mime == Document.MIME_TYPE_DIR) {
                            if (visited.size + pending.size >= MAX_FOLDERS) return false
                            pending.add(uri)
                        } else {
                            if (found.size >= MAX_FILES) return false
                            val item = Item(
                                idOf(uri), uri, cursor.getString(2) ?: "archivo", cursor.longOrNull(3),
                                cursor.longOrNull(4), mime,
                            )
                            found[item.id] = item
                        }
                    }
                }
            } catch (error: SecurityException) {
                warnings.put("Android no permite abrir una de las subcarpetas.")
            }
        }
        return true
    }

    private fun Cursor.longOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index).takeIf { it >= 0 }

    private fun idOf(uri: Uri) = ArchiveCodec.digest(uri.toString().toByteArray())

    private fun kindOf(item: Item): String {
        val mime = item.mime ?: ""
        val name = item.name.lowercase()
        return when {
            mime.startsWith("image/") -> "Imágenes"
            mime.startsWith("video/") -> "Vídeos"
            mime.startsWith("audio/") -> "Audio"
            name.endsWith(".apk") || mime == "application/vnd.android.package-archive" -> "Instaladores"
            ARCHIVES.any(name::endsWith) -> "Comprimidos"
            mime.startsWith("text/") || DOCUMENTS.any(name::endsWith) -> "Documentos"
            else -> "Otros"
        }
    }

    private fun open(item: Item): InputStream =
        requireNotNull(context.contentResolver.openInputStream(item.uri)) { "El proveedor no abrió el archivo" }

    /** Huella de los extremos: dos vídeos distintos del mismo tamaño se descartan sin leerlos. */
    private fun quickHash(item: Item): String {
        val size = requireNotNull(item.size)
        val digest = MessageDigest.getInstance("SHA-256")
        open(item).use { stream ->
            val edge = ByteArray(EDGE)
            digest.update(edge, 0, fill(stream, edge))
            if (size > 2L * EDGE && skip(stream, size - 2L * EDGE)) {
                digest.update(edge, 0, fill(stream, edge))
            }
        }
        return hex(digest)
    }

    private fun fullHash(item: Item, step: (String, Int, Int) -> Unit): String {
        val size = requireNotNull(item.size)
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        open(item).use { stream ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                require(total <= size) { "El archivo cambió durante la lectura" }
                digest.update(buffer, 0, count)
                if (total % (64L * 1024 * 1024) < count) step("hash", (total / (size / 100 + 1)).toInt(), 100)
            }
        }
        require(total == size) { "El tamaño declarado no coincide" }
        return hex(digest)
    }

    private fun fill(stream: InputStream, into: ByteArray): Int {
        var used = 0
        while (used < into.size) {
            val count = stream.read(into, used, into.size - used)
            if (count < 0) break
            used += count
        }
        return used
    }

    private fun skip(stream: InputStream, bytes: Long): Boolean {
        var left = bytes
        while (left > 0) {
            val skipped = stream.skip(left)
            if (skipped <= 0) return false
            left -= skipped
        }
        return true
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }

    private fun info(uri: Uri): Item {
        var name = uri.lastPathSegment ?: "archivo"
        var size: Long? = null
        var modified: Long? = null
        val cursor = requireNotNull(context.contentResolver.query(uri, null, null, null, null)) { "Archivo no disponible" }
        cursor.use { c ->
            require(c.moveToFirst()) { "Archivo no disponible" }
            fun long(column: String): Long? = c.getColumnIndex(column).takeIf { it >= 0 }?.let { c.longOrNull(it) }
            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
            size = long(OpenableColumns.SIZE)
            modified = long(Document.COLUMN_LAST_MODIFIED) ?: long(MediaStore.MediaColumns.DATE_MODIFIED)?.times(1000L)
        }
        // MediaStore puede dar un tamaño viejo justo después de una escritura: si el propio
        // archivo dice cuánto mide, se le cree a él. Nunca se sustituye lo desconocido por cero.
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                if (descriptor.length >= 0) size = descriptor.length
            }
        } catch (_: Exception) {
        }
        return Item(idOf(uri), uri, name, size, modified, context.contentResolver.getType(uri))
    }

    fun selected(json: String): List<Item> {
        val ids = JSONArray(json)
        require(ids.length() in 1..MAX_FILES) { "Selecciona al menos un archivo" }
        return (0 until ids.length()).map {
            requireNotNull(items[ids.getString(it)]) { "Archivo fuera del análisis autorizado" }
        }.distinctBy { it.id }
    }

    fun preview(id: String) {
        val item = requireNotNull(items[id]) { "Selecciona y analiza el archivo primero" }
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(item.uri, item.mime ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Borra lo confirmado y comprueba, archivo por archivo, que ya no está. */
    fun delete(json: String, step: (String, Int, Int) -> Unit): JSONObject {
        val chosen = selected(json)
        val results = JSONArray()
        var bytes = 0L
        var removed = 0
        var stopped = false
        for ((index, item) in chosen.withIndex()) {
            try {
                step("delete", index, chosen.size)
            } catch (cancelled: LifeArchive.Cancelled) {
                stopped = true // lo ya borrado se informa igual
                break
            }
            val row = JSONObject().put("name", item.name)
            try {
                val current = info(item.uri)
                require(current.size == item.size && sameTime(current.modified, item.modified)) { "El archivo cambió; vuelve a analizarlo" }
                require(DocumentsContract.isDocumentUri(context, item.uri)) { "El proveedor no permite eliminarlo" }
                val accepted = DocumentsContract.deleteDocument(context.contentResolver, item.uri)
                val gone = accepted && !exists(item.uri)
                if (gone) {
                    removed++
                    bytes += item.size ?: 0
                    items.remove(item.id)
                }
                row.put("success", gone)
                if (accepted && !gone) row.put("error", "el proveedor aceptó, pero el archivo sigue ahí")
            } catch (error: Exception) {
                row.put("success", false).put("error", error.message ?: error.javaClass.simpleName)
            }
            results.put(row)
        }
        return JSONObject().put("kind", "delete").put("bytes", bytes).put("results", results).put(
            "message",
            "$removed de ${chosen.size} archivos eliminados y comprobados." +
                (if (stopped) " Se detuvo a petición tuya." else "") +
                " El espacio libre puede tardar en reflejarlo.",
        )
    }

    private fun sameTime(a: Long?, b: Long?) = a == null || b == null || a / 1000 == b / 1000

    private fun exists(uri: Uri): Boolean = try {
        context.contentResolver.query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.moveToFirst() } ?: false
    } catch (_: Exception) {
        false // el proveedor ya no lo conoce
    }

    // NewApi: solo se llama desde trashFiles, que exige SDK_INT >= 30 antes de abrir la papelera.
    @SuppressLint("NewApi")
    fun verifyTrash(selected: List<Item>): JSONObject {
        val results = JSONArray()
        selected.forEach { item ->
            val verified = try {
                val uri = MediaStore.getMediaUri(context, item.uri)
                uri != null && context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_TRASHED), null, null, null)
                    ?.use { it.moveToFirst() && it.getInt(0) == 1 } == true
            } catch (_: Exception) {
                false
            }
            results.put(JSONObject().put("name", item.name).put("verifiedTrashed", verified))
            if (verified) items.remove(item.id)
        }
        return JSONObject().put("kind", "trash").put("results", results).put(
            "message",
            "Diálogo de papelera aceptado. Lo que está en la papelera sigue ocupando espacio hasta que Android la vacía, así que no se cuenta como recuperado.",
        )
    }

    fun clearCache(): JSONObject {
        val root = context.cacheDir.canonicalFile
        var bytes = 0L
        var failed = 0
        root.walkBottomUp().forEach { file ->
            if (file != root) {
                if (!file.canonicalPath.startsWith(root.path + java.io.File.separator)) {
                    failed++
                } else {
                    val length = if (file.isFile) file.length() else 0
                    if (file.delete()) bytes += length else failed++
                }
            }
        }
        return JSONObject().put("kind", "own-cache").put("bytes", bytes).put("failures", failed)
            .put("message", "Solo la caché interna de PHONELOG. Historial, preferencias y archivos privados conservados.")
    }

    private companion object {
        const val MAX_FILES = 5_000
        const val MAX_FOLDERS = 2_000
        const val EDGE = 64 * 1024
        const val HASH_BUDGET = 2L * 1024 * 1024 * 1024
        const val LARGE_BYTES = 100L * 1024 * 1024
        const val OLD_MILLIS = 180L * 86_400_000
        val ARCHIVES = listOf(".zip", ".rar", ".7z", ".tar", ".gz", ".xz")
        val DOCUMENTS = listOf(".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".odt", ".epub")
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
    }
}
