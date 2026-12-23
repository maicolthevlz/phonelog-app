package com.phonelogapp.expansion

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.modules.core.DeviceEventManagerModule
import com.phonelog.core.archive.ArchiveException
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.expansion.AskEngine
import com.phonelog.core.expansion.HistoryAnalysis
import com.phonelog.core.export.Exporter
import com.phonelog.core.model.Snapshot
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.SnapshotRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.FileNotFoundException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Puente de las funciones avanzadas. Solo adapta: las reglas viven en `phonelog-core` y los datos
 * salen del mismo repositorio que el resto de la app.
 *
 * Hay dos hilos: uno para consultas y otro para lo que puede tardar minutos (copias, limpieza),
 * de modo que exportar no deje las demás pantallas esperando.
 */
class ExpansionModule(private val context: ReactApplicationContext) : ReactContextBaseJavaModule(context) {
    private val queries = Executors.newSingleThreadExecutor { Thread(it, "phonelog-queries") }
    private val longTasks = Executors.newSingleThreadExecutor { Thread(it, "phonelog-tasks") }
    private val repository = SnapshotRepository.shared(context)
    private val preferences = CapturePreferences(context)
    private val analysis = HistoryAnalysis()
    private val askEngine = AskEngine()
    private val guardian = SecurityGuardian(context, repository, preferences)
    private val experiments = ExperimentStore(repository, preferences)
    private val cleaner = AuthorizedCleaner(context)
    private val archive = LifeArchive(context, repository, preferences) { phase, done, total -> progress(phase, done, total) }

    /** Lo que hay que hacer cuando vuelva el selector del sistema que está abierto. */
    private class Pending(val promise: Promise, val onResult: (Intent?) -> Any?)

    private var pending: Pending? = null

    /** El último archivo elegido, para reintentar con contraseña sin volver a buscarlo. */
    @Volatile
    private var archiveUri: Uri? = null

    @Volatile
    private var cleanCancelled = false
    private var lastProgress = 0L

    private val listener = object : BaseActivityEventListener() {
        override fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?) {
            if (requestCode != REQUEST) return
            val current = pending ?: return
            pending = null
            if (resultCode != Activity.RESULT_OK) {
                current.promise.resolve(CANCELLED)
            } else {
                run(current.promise, longTasks) { current.onResult(data) }
            }
        }
    }

    init {
        context.addActivityEventListener(listener)
        // Una vista previa a medias de un proceso anterior no sirve para nada.
        longTasks.execute { archive.discard() }
    }

    override fun getName() = "PhoneLogExpansion"

    // ── Análisis y preguntas ──────────────────────────────────────────────────

    private var cachedReport: Pair<String, HistoryAnalysis.Report>? = null

    /** El informe recorre todo el historial: se reutiliza mientras no haya nada nuevo. */
    private fun report(): HistoryAnalysis.Report {
        val times = repository.changeTimes()
        val key = "${repository.count()}|${repository.lastCapturedAt()}|${times.size}|${LocalDate.now()}"
        cachedReport?.let { if (it.first == key) return it.second }
        return analysis.analyze(
            repository.list(), repository.recentChanges(200), times, ZoneId.systemDefault(), Instant.now(),
        ).also { cachedReport = key to it }
    }

    private fun rows(list: List<HistoryAnalysis.Row>) = JSONArray().apply {
        list.forEach {
            put(JSONObject().put("title", it.title()).put("detail", it.detail()).put("packageName", it.packageName() ?: JSONObject.NULL))
        }
    }

    @ReactMethod
    fun analyze(promise: Promise) = run(promise) {
        val r = report()
        JSONObject().put("storage", rows(r.storage())).put("habits", rows(r.habits())).put("updates", rows(r.updates()))
            .put("radar", rows(r.radar())).put("weekly", rows(r.weekly())).put("monthly", rows(r.monthly()))
            .put("chronicle", rows(r.chronicle())).put("snapshots", r.snapshots()).put("observedDays", r.observedDays())
            .put("from", r.from() ?: JSONObject.NULL).put("to", r.to() ?: JSONObject.NULL)
    }

    @ReactMethod
    fun ask(question: String, promise: Promise) = run(promise) {
        val history = object : AskEngine.History {
            override fun between(from: Instant, to: Instant): List<Snapshot> = repository.listForComparison(from, to)
            override fun changes(from: Instant, to: Instant): List<ChangeEvent> = repository.listChanges(from, to)
            override fun first(): Instant? = repository.firstCapturedAt()
            override fun last(): Instant? = repository.lastCapturedAt()
        }
        rows(askEngine.ask(question, repository.observedApps(), history, ZoneId.systemDefault(), Instant.now()))
    }

    // ── Experimentos ──────────────────────────────────────────────────────────

    @ReactMethod
    fun experiments(promise: Promise) = run(promise) { experiments.list() }

    @ReactMethod
    fun startExperiment(packageName: String, title: String, metric: String, promise: Promise) =
        run(promise) { experiments.create(packageName, title, metric) }

    @ReactMethod
    fun updateExperiment(id: String, action: String, title: String?, promise: Promise) =
        run(promise) { experiments.update(id, action, title) }

    // ── Seguridad ─────────────────────────────────────────────────────────────

    @ReactMethod
    fun security(promise: Promise) = run(promise) { guardian.scan() }

    @ReactMethod
    fun openSettings(kind: String, packageName: String?, promise: Promise) {
        try {
            val target = packageName?.let {
                require(it.matches(Regex("[A-Za-z0-9_.]+"))) { "Paquete no válido" }
                Uri.parse("package:$it")
            }
            val intent = when (kind) {
                "app" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, requireNotNull(target))
                "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                "freespace" -> Intent("android.os.storage.action.MANAGE_STORAGE")
                "apps" -> Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS)
                "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                "notifications" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, target)
                "device_admin" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
                "protect" -> Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS").setPackage("com.google.android.gms")
                else -> throw IllegalArgumentException("Pantalla desconocida")
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            promise.resolve(JSONObject().put("message", "Ajustes de Android abiertos").toString())
        } catch (error: ActivityNotFoundException) {
            promise.resolve(JSONObject().put("message", manualRoute(kind)).toString())
        } catch (error: SecurityException) {
            promise.resolve(JSONObject().put("message", manualRoute(kind)).toString())
        } catch (error: IllegalArgumentException) {
            promise.reject("E_EXPANSION", error.message, error)
        }
    }

    private fun manualRoute(kind: String) = "Este teléfono no deja abrir esa pantalla directamente. " + when (kind) {
        "protect" -> "Ve a Play Store → tu perfil → Play Protect."
        "accessibility" -> "Ve a Ajustes → Accesibilidad."
        "notifications" -> "Ve a Ajustes → Notificaciones → Acceso a notificaciones."
        "overlay" -> "Ve a Ajustes → Aplicaciones → Acceso especial → Mostrar sobre otras apps."
        "device_admin" -> "Ve a Ajustes → Seguridad → Administradores del dispositivo."
        else -> "Ve a Ajustes → Aplicaciones, o a Ajustes → Almacenamiento."
    }

    // ── Limpieza ──────────────────────────────────────────────────────────────

    @ReactMethod
    fun pickFiles(folder: Boolean, promise: Promise) {
        val intent = Intent(if (folder) Intent.ACTION_OPEN_DOCUMENT_TREE else Intent.ACTION_OPEN_DOCUMENT).apply {
            if (!folder) {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        launch(intent, promise) { data ->
            val uris = LinkedHashSet<Uri>()
            data?.data?.let(uris::add)
            data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
            cleanCancelled = false
            cleaner.scan(uris.toList(), folder, ::cleanStep)
        }
    }

    private fun cleanStep(phase: String, done: Int, total: Int) {
        if (cleanCancelled) throw LifeArchive.Cancelled()
        progress(phase, done, total)
    }

    @ReactMethod
    fun previewFile(id: String, promise: Promise) {
        try {
            cleaner.preview(id)
            promise.resolve(JSONObject().put("message", "Vista previa abierta").toString())
        } catch (error: ActivityNotFoundException) {
            promise.reject("E_PREVIEW", "Ninguna app de este teléfono abre ese tipo de archivo", error)
        } catch (error: Exception) {
            promise.reject("E_PREVIEW", error.message, error)
        }
    }

    @ReactMethod
    fun deleteFiles(idsJson: String, confirmation: String, promise: Promise) = run(promise, longTasks) {
        require(confirmation == "ELIMINAR ARCHIVOS") { "Confirmación explícita requerida" }
        cleanCancelled = false
        cleaner.delete(idsJson, ::cleanStep).also(::operation)
    }

    @ReactMethod
    // NewApi: `require(Build.VERSION.SDK_INT >= 30)` rechaza la promesa antes de getMediaUri y createTrashRequest; lint no interpreta require.
    @SuppressLint("NewApi")
    fun trashFiles(idsJson: String, promise: Promise) {
        UiThreadUtil.runOnUiThread {
            try {
                check(pending == null) { "Ya hay un selector abierto" }
                val activity = requireNotNull(context.currentActivity) { "La aplicación debe estar visible" }
                require(Build.VERSION.SDK_INT >= 30) { "Este Android no tiene papelera; puedes eliminar con confirmación" }
                val chosen = cleaner.selected(idsJson)
                val uris = chosen.map {
                    requireNotNull(runCatching { MediaStore.getMediaUri(context, it.uri) }.getOrNull()) {
                        "La papelera de Android no admite «${it.name}». Puedes eliminarlo con confirmación."
                    }
                }
                val request = MediaStore.createTrashRequest(context.contentResolver, uris, true)
                pending = Pending(promise) { cleaner.verifyTrash(chosen).also(::operation) }
                activity.startIntentSenderForResult(request.intentSender, REQUEST, null, 0, 0, 0)
            } catch (error: Exception) {
                pending = null
                promise.reject("E_TRASH", error.message, error)
            }
        }
    }

    @ReactMethod
    fun clearOwnCache(confirmation: String, promise: Promise) = run(promise, longTasks) {
        require(confirmation == "BORRAR CACHE")
        cleaner.clearCache().also(::operation)
    }

    @ReactMethod
    fun operations(promise: Promise) = run(promise) {
        JSONObject(preferences.extension("operations")).optJSONArray("items") ?: JSONArray()
    }

    private fun operation(result: JSONObject) {
        val list = JSONObject(preferences.extension("operations")).optJSONArray("items") ?: JSONArray()
        list.put(JSONObject(result.toString()).put("at", Instant.now().toString()))
        val kept = JSONArray()
        for (i in maxOf(0, list.length() - 50) until list.length()) kept.put(list.get(i))
        preferences.saveExtension("operations", JSONObject().put("items", kept).toString())
    }

    // ── Life Archive ──────────────────────────────────────────────────────────

    /** @param password vacía o `null` para no cifrar */
    @ReactMethod
    fun exportArchive(password: String?, promise: Promise) {
        val secret = password?.takeIf { it.isNotEmpty() }?.toCharArray()
        if (secret != null && secret.size < MIN_PASSWORD) {
            promise.reject("E_PASSWORD", "La contraseña debe tener al menos $MIN_PASSWORD caracteres")
            return
        }
        create("application/octet-stream", "phonelog-${LocalDate.now()}.phonelog", promise) { uri ->
            archive.arm()
            try {
                val done = writing(uri) {
                    archive.export(secret, { output(uri) }, { requireNotNull(context.contentResolver.openInputStream(uri)) })
                }
                JSONObject().put("sha256", done.sha256).put(
                    "message",
                    "Copia guardada y comprobada: ${done.snapshots} capturas, ${done.changes} cambios y " +
                        "${done.experiments} experimentos. " +
                        if (secret == null) {
                            "No está cifrada: quien tenga el archivo puede leerla."
                        } else {
                            "Está cifrada. Sin la contraseña no se puede recuperar, y PHONELOG no la guarda."
                        },
                )
            } finally {
                secret?.fill('\u0000')
            }
        }
    }

    @ReactMethod
    fun previewArchive(promise: Promise) {
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), promise) { data ->
            archiveUri = requireNotNull(data?.data)
            preview(null)
        }
    }

    /** Vuelve a leer el mismo archivo, ahora con contraseña. */
    @ReactMethod
    fun unlockArchive(password: String, promise: Promise) = run(promise, longTasks) { preview(password.toCharArray()) }

    private fun preview(password: CharArray?): JSONObject {
        archive.arm()
        val uri = requireNotNull(archiveUri) { "Primero elige un archivo" }
        val preview = try {
            archive.preview(requireNotNull(context.contentResolver.openInputStream(uri)), password)
        } finally {
            password?.fill('\u0000')
        }
        val plan = preview.plan
        val retention = preferences.retentionDays()
        val old = retention > 0 && plan.from != null && plan.from.isBefore(Instant.now().minusSeconds(retention * 86_400L))
        return JSONObject().put("token", preview.token).put("count", plan.snapshots).put("toAdd", plan.toAdd)
            .put("changes", plan.changes).put("experiments", preview.experiments)
            .put("from", plan.from?.toString() ?: JSONObject.NULL).put("to", plan.to?.toString() ?: JSONObject.NULL)
            .put("model", preview.model ?: JSONObject.NULL).put("encrypted", preview.encrypted).put("legacy", preview.legacy)
            .put(
                "message",
                "Archivo íntegro" + (if (preview.legacy) " (formato antiguo)" else "") +
                    ". Eso demuestra que no está dañado, no quién lo hizo." +
                    if (old) {
                        " Contiene capturas anteriores a los $retention días que conservas: si vuelves a tocar ese ajuste, se borrarán."
                    } else {
                        ""
                    },
            )
    }

    @ReactMethod
    fun restoreArchive(token: String, confirmation: String, promise: Promise) = run(promise, longTasks) {
        require(confirmation == "RESTAURAR HISTORIAL") { "Confirmación explícita requerida" }
        archive.arm()
        val done = archive.restore(token)
        JSONObject().put("added", done.snapshots).put(
            "message",
            "${done.snapshots} capturas y ${done.experiments} experimentos añadidos. Lo que ya tenías no se tocó.",
        )
    }

    @ReactMethod
    fun discardArchive(promise: Promise) = run(promise, longTasks) { archive.discard(); JSONObject() }

    /** No pasa por ningún ejecutor: si esperara su turno, llegaría cuando ya no hay qué cancelar. */
    @ReactMethod
    fun cancelTask(promise: Promise) {
        archive.cancel()
        cleanCancelled = true
        promise.resolve("{}")
    }

    // ── Exportar para leer fuera ──────────────────────────────────────────────

    /**
     * Guarda el historial en un formato abierto, escrito por tramos.
     *
     * No se entrega a JavaScript ni al diálogo de compartir: Android limita a cerca de 1 MB lo
     * que cabe en un `Intent`, y unos pocos días de historial ya lo superan.
     */
    @ReactMethod
    fun saveExport(kind: String, promise: Promise) {
        val json = when (kind) {
            "json" -> true
            "apps", "changes" -> false
            else -> {
                promise.reject("E_EXPORT", "Formato desconocido")
                return
            }
        }
        val name = "phonelog-$kind-${LocalDate.now()}." + if (json) "json" else "csv"
        create(if (json) "application/json" else "text/csv", name, promise) { uri ->
            archive.arm()
            val count = writing(uri) {
                output(uri).bufferedWriter().use { writer ->
                    when (kind) {
                        "json" -> writeJson(writer)
                        "apps" -> repository.listRecent(1).let { writer.write(Exporter.appsToCsv(it)); it.lastOrNull()?.apps()?.size ?: 0 }
                        else -> writeChanges(writer)
                    }
                }
            }
            JSONObject().put("message", "Guardado: $count ${if (json) "capturas" else "filas"}. El archivo no está cifrado.")
        }
    }

    private fun writeJson(writer: BufferedWriter): Int {
        var count = 0
        val total = repository.count()
        writer.write("{\"schemaVersion\":\"1.0\",\"exportedAt\":\"${Instant.now()}\",\"snapshots\":[")
        repository.forEachSnapshot(repository.lastCapturedAt()?.toEpochMilli() ?: 0L) {
            if (count++ > 0) writer.write(",")
            writer.write(Exporter.snapshotJson(it))
            progress("export", count, total)
        }
        writer.write("],\"changes\":[")
        var first = true
        repository.forEachChange {
            if (!first) writer.write(",")
            first = false
            writer.write(Exporter.changeJson(it))
        }
        writer.write("]}")
        return count
    }

    private fun writeChanges(writer: BufferedWriter): Int {
        var count = 0
        writer.write(Exporter.changesToCsv(emptyList()))
        repository.forEachChange {
            writer.write(Exporter.changesToCsv(listOf(it)).substringAfter('\n'))
            count++
        }
        return count
    }

    // ── Infraestructura ───────────────────────────────────────────────────────

    private fun output(uri: Uri): OutputStream =
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "No se pudo abrir el destino" }

    /** Si la escritura no termina, intenta no dejar un archivo inservible con buen aspecto. */
    private fun <T> writing(uri: Uri, block: () -> T): T = try {
        block()
    } catch (error: Throwable) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        throw error
    }

    private fun create(type: String, name: String, promise: Promise, write: (Uri) -> Any?) = launch(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
            .putExtra(Intent.EXTRA_TITLE, name),
        promise,
    ) { data -> write(requireNotNull(data?.data)) }

    private fun launch(intent: Intent, promise: Promise, onResult: (Intent?) -> Any?) {
        UiThreadUtil.runOnUiThread {
            try {
                check(pending == null) { "Ya hay una operación del sistema en curso" }
                val activity = requireNotNull(context.currentActivity) { "La aplicación debe estar visible" }
                pending = Pending(promise, onResult)
                activity.startActivityForResult(intent, REQUEST)
            } catch (error: Exception) {
                pending = null
                promise.reject("E_PICKER", error.message, error)
            }
        }
    }

    private fun progress(phase: String, done: Int, total: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProgress < 150 && done != total) return
        lastProgress = now
        if (!context.hasActiveReactInstance()) return
        context.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit(
            "PhoneLogProgress",
            Arguments.createMap().apply {
                putString("phase", phase)
                putInt("done", done)
                putInt("total", total)
            },
        )
    }

    private fun run(promise: Promise, executor: Executor = queries, block: () -> Any?) {
        executor.execute {
            try {
                promise.resolve(block().toString())
            } catch (cancelled: LifeArchive.Cancelled) {
                promise.resolve(CANCELLED)
            } catch (error: ArchiveException) {
                promise.reject("E_ARCHIVE_${error.reason()}", error.message, error)
            } catch (error: SQLiteFullException) {
                promise.reject("E_SPACE", "No hay espacio suficiente en el teléfono. El historial no cambió.", error)
            } catch (error: FileNotFoundException) {
                promise.reject("E_FILE", "El archivo ya no está disponible", error)
            } catch (error: Exception) {
                promise.reject("E_EXPANSION", error.message ?: error.javaClass.simpleName, error)
            } catch (error: OutOfMemoryError) {
                promise.reject("E_MEMORY", "No hay memoria suficiente para esta operación. El historial no cambió.", error)
            }
        }
    }

    override fun invalidate() {
        pending?.promise?.reject("E_CANCELLED", "El módulo se cerró")
        pending = null
        context.removeActivityEventListener(listener)
        archive.cancel()
        cleanCancelled = true
        queries.shutdown()
        longTasks.shutdown()
        super.invalidate()
    }

    private companion object {
        const val REQUEST = 7301
        const val MIN_PASSWORD = 8
        const val CANCELLED = "{\"cancelled\":true}"
    }
}
