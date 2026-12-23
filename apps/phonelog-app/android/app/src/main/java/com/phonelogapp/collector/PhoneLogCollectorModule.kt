package com.phonelogapp.collector

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.phonelog.core.compare.ComparisonEngine
import com.phonelog.core.diff.ChangeKind
import com.phonelog.core.expansion.AlertPolicy
import com.phonelog.core.export.Exporter
import com.phonelog.core.focus.DistractionLoopDetector
import com.phonelog.core.focus.LoopThresholds
import com.phonelog.core.insight.InsightsEngine
import com.phonelog.core.timeline.ChangeCategory
import com.phonelog.core.timeline.TimelineEngine
import com.phonelog.core.timeline.TimelineQuery
import com.phonelogapp.collector.probes.CapabilityRegistryProbe
import com.phonelogapp.collector.probes.ForegroundSessionsProbe
import com.phonelogapp.collector.store.CaptureTrigger
import com.phonelogapp.collector.store.SnapshotRepository
import com.phonelogapp.collector.work.CaptureWorker
import com.phonelogapp.collector.work.LoopAlertWorker
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Puente nativo entre el cliente React Native y Android (ADR-0005, ADR-0006).
 *
 * | Método                               | Devuelve                                        |
 * |--------------------------------------|-------------------------------------------------|
 * | `getCapabilities()`                  | el registro completo, con los seis estados      |
 * | `capture()`                          | la captura recién hecha y guardada              |
 * | `listSnapshotSummaries()`            | cabeceras de todo el historial (arranque)       |
 * | `listRecentSnapshots(limit)`         | las últimas capturas, completas                 |
 * | `getSnapshot(id)`                    | una captura completa, bajo demanda              |
 * | `getAppHistory(package, limit)`      | la serie de una aplicación                      |
 * | `listRecentChanges(limit)`           | los últimos cambios                             |
 * | `listSnapshots()`                    | el historial completo (compatibilidad)          |
 * | `getTimeline(category,search,off,lim)`| una página de la línea temporal                |
 * | `getInsights()`                      | observaciones estadísticas (vacío si no hay base)|
 * | `compareRange(fromIso, toIso)`       | «¿qué cambió desde…?» completo                  |
 * | `listChanges(fromIso, toIso)`        | cambios guardados de un rango                   |
 * | `getAppIcons(packages)`              | rutas locales de los iconos reales              |
 * | `deleteHistory()`                    | borra todo (la confirmación es de la interfaz)  |
 * | `applyRetention(days)`               | aplica la retención y devuelve lo borrado       |
 * | `setBackgroundCapture(on, hours)`    | programa o cancela la captura periódica         |
 * | `openUsageAccessSettings()`          | abre Ajustes → Acceso de uso                    |
 *
 * **Seguridad del puente** (MASVS-PLATFORM):
 *
 *  - Solo estos métodos quedan expuestos. No hay un `invoke(name, args)` genérico ni acceso a
 *    ficheros, ni a `Runtime`, ni a la base de datos desde JavaScript.
 *  - **Toda entrada se valida** antes de usarse: las fechas se parsean con
 *    `Instant.parse` y una cadena inválida se rechaza con un error explícito en lugar de
 *    caer en un valor por defecto silencioso; los enteros se acotan; los enumerados se
 *    resuelven contra su tabla y nunca se interpolan en SQL.
 *  - Ningún parámetro llega a una consulta como texto: el almacén usa siempre argumentos
 *    enlazados.
 *  - La app no carga contenido web remoto, así que no hay origen no confiable que pueda
 *    alcanzar este puente. Si algún día se añadiera un WebView, este módulo **no** debe
 *    registrarse en él.
 *
 * El puente devuelve datos, no decisiones: las reglas viven en `phonelog-core` y aquí solo se
 * invocan y se serializan.
 */
class PhoneLogCollectorModule(private val context: ReactApplicationContext) :
    ReactContextBaseJavaModule(context) {

    /**
     * Un solo hilo, propio del colector: ni el hilo de UI ni el de React Native tocan
     * `StorageStatsManager` ni recorren el inventario de paquetes. Un único hilo además
     * serializa las capturas, así que dos peticiones simultáneas no compiten por la base de
     * datos.
     */
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "phonelog-collector") }

    /** Leer el historial no debe esperar a que termine una captura, que tarda segundos. */
    private val readExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "phonelog-reader") }

    /** Comparar años de historial lleva segundos: que no retenga las lecturas de las pantallas. */
    private val analysisExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "phonelog-analysis") }

    private val iconExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "phonelog-icons") }
    private val icons = AppIcons(context)

    private val capture = CaptureService(context)
    private val preferences = CapturePreferences(context)
    private val timelineEngine = TimelineEngine()
    private val insightsEngine = InsightsEngine()
    private val comparisonEngine = ComparisonEngine()

    override fun getName(): String = NAME

    @ReactMethod
    fun getCapabilities(promise: Promise) = runRead(promise) {
        CoreWire.registry(CapabilityRegistryProbe.read(context))
    }

    @ReactMethod
    fun capture(promise: Promise) = runAsync(promise) {
        captureResult(capture.capture(CaptureTrigger.MANUAL), captured = true)
    }

    /**
     * Captura al abrir, pero solo si la última ya está vieja.
     *
     * Sin esto, abrir la app no observaba nada: el historial dependía por completo de que
     * WorkManager decidiera ejecutarse, y el usuario podía abrir PHONELOG diez veces sin que
     * se registrara una sola captura. Con el umbral, abrir la app tampoco es una excusa para
     * recorrer el inventario cada vez que se vuelve del segundo plano.
     *
     * @param minMinutes antigüedad mínima de la última captura para capturar de nuevo
     */
    @ReactMethod
    fun captureIfStale(minMinutes: Int, promise: Promise) = runAsync(promise) {
        val threshold = minMinutes.coerceIn(0, 24 * 60).toLong()
        val last = capture.repository().lastCapturedAt()
        val now = Instant.now()
        val stale = last == null || last.isBefore(now.minusSeconds(threshold * 60L))

        if (!preferences.onboardingDone() || !preferences.captureOnOpen() || !stale) {
            Arguments.createMap().apply {
                putBoolean("captured", false)
                putNull("snapshot")
                putString("status", "SKIPPED")
                putMap("capabilities", CoreWire.registry(CapabilityRegistryProbe.read(context)))
                putArray("partialErrors", CoreWire.strings(emptyList()))
                putInt("changeCount", 0)
            }
        } else {
            captureResult(capture.capture(triggerFor(last, now), now), captured = true)
        }
    }

    /**
     * Distingue abrir la app de volver después de un hueco.
     *
     * Si la observación en segundo plano debía haber corrido varias veces y no lo hizo
     * —el sistema la retrasó, el usuario restringió la app, el teléfono estuvo apagado—,
     * la captura de la reapertura no es una más: es la que cierra un tramo sin observar.
     * Marcarla como [CaptureTrigger.RECONCILE] deja eso escrito en `capture_attempt`, que
     * es lo que permite después explicar el hueco en lugar de disimularlo.
     *
     * Lo que **no** hace, a propósito: inventar capturas para los momentos en que nadie
     * miró. Un snapshot fabricado para un instante no observado sería una mentira con
     * forma de dato. El hueco se declara; no se rellena.
     */
    private fun triggerFor(last: Instant?, now: Instant): CaptureTrigger {
        if (last == null) {
            // La primera captura de la vida de la app no cierra ningún hueco.
            return CaptureTrigger.APP_OPEN
        }
        val expected = preferences.intervalHours() * 3_600L
        val elapsed = now.epochSecond - last.epochSecond
        // Dos intervalos es la señal de que el segundo plano se saltó al menos un turno;
        // uno solo entra dentro de lo que WorkManager puede retrasar sin que pase nada.
        return if (elapsed >= expected * GAP_INTERVALS) {
            CaptureTrigger.RECONCILE
        } else {
            CaptureTrigger.APP_OPEN
        }
    }

    private fun captureResult(outcome: CaptureOutcome, captured: Boolean) =
        Arguments.createMap().apply {
            putBoolean("captured", captured)
            if (outcome.snapshot == null) {
                putNull("snapshot")
            } else {
                putMap("snapshot", CoreWire.snapshot(outcome.snapshot))
            }
            putString("status", outcome.status.name)
            putMap("capabilities", CoreWire.registry(outcome.registry))
            // Los errores parciales viajan al cliente: una captura incompleta se declara.
            putArray("partialErrors", CoreWire.strings(outcome.partialErrors))
            putInt("changeCount", outcome.changes.size)
        }

    /** Las preferencias de observación, tal y como están guardadas ahora mismo. */
    @ReactMethod
    fun getPreferences(promise: Promise) = runRead(promise) {
        Arguments.createMap().apply {
            putBoolean("backgroundEnabled", preferences.backgroundCaptureEnabled())
            putInt("intervalHours", preferences.intervalHours().toInt())
            putInt("retentionDays", preferences.retentionDays())
            putBoolean("captureOnOpen", preferences.captureOnOpen())
            putBoolean("onboardingDone", preferences.onboardingDone())
            putString("themeMode", preferences.themeMode())
            putBoolean("alertSecurity", preferences.alertSettings().security())
            putBoolean("alertStorage", preferences.alertSettings().storage())
            putBoolean("alertChanges", preferences.alertSettings().changes())
            putInt("alertMinHours", preferences.alertSettings().minHours())
            putBoolean("loopAlerts", preferences.loopAlertsEnabled())
        }
    }

    /**
     * Guarda las preferencias presentes en el mapa; las ausentes no se tocan.
     *
     * Cambiar el intervalo reprograma el trabajo periódico, y cambiar la retención la aplica
     * en el momento: un ajuste que no surte efecto hasta la próxima captura es un ajuste que
     * el usuario cree roto.
     */
    @ReactMethod
    fun setPreferences(values: ReadableMap, promise: Promise) = runAsync(promise) {
        if (values.hasKey("captureOnOpen")) {
            preferences.setCaptureOnOpen(values.getBoolean("captureOnOpen"))
        }
        if (values.hasKey("loopAlerts")) {
            val enabled = values.getBoolean("loopAlerts")
            preferences.setLoopAlertsEnabled(enabled)
            if (enabled) {
                LoopAlertWorker.ensureChannel(context)
                LoopAlertWorker.schedule(context)
            } else {
                LoopAlertWorker.cancel(context)
            }
        }
        if (values.hasKey("onboardingDone")) {
            preferences.setOnboardingDone(values.getBoolean("onboardingDone"))
            if (preferences.onboardingDone() && preferences.backgroundCaptureEnabled()) {
                CaptureWorker.schedule(context, preferences.intervalHours())
            }
        }
        if (values.hasKey("themeMode")) {
            preferences.setThemeMode(values.getString("themeMode") ?: "")
        }
        if (listOf("alertSecurity", "alertStorage", "alertChanges", "alertMinHours").any(values::hasKey)) {
            val current = preferences.alertSettings()
            fun flag(key: String, old: Boolean) = if (values.hasKey(key)) values.getBoolean(key) else old
            preferences.setAlertSettings(
                AlertPolicy.Settings(
                    flag("alertSecurity", current.security()),
                    flag("alertStorage", current.storage()),
                    flag("alertChanges", current.changes()),
                    if (values.hasKey("alertMinHours")) values.getInt("alertMinHours") else current.minHours(),
                ),
            )
        }
        if (values.hasKey("retentionDays")) {
            val days = values.getInt("retentionDays").coerceIn(0, 3_650)
            preferences.setRetentionDays(days)
            if (days > 0) {
                capture.repository().applyRetention(days, Instant.now())
            }
        }
        if (values.hasKey("backgroundEnabled") || values.hasKey("intervalHours")) {
            val enabled = if (values.hasKey("backgroundEnabled")) {
                values.getBoolean("backgroundEnabled")
            } else {
                preferences.backgroundCaptureEnabled()
            }
            val hours = if (values.hasKey("intervalHours")) {
                values.getInt("intervalHours").coerceIn(1, 24).toLong()
            } else {
                preferences.intervalHours()
            }
            preferences.setBackgroundCaptureEnabled(enabled)
            preferences.setIntervalHours(hours)
            if (enabled) CaptureWorker.reschedule(context, hours) else CaptureWorker.cancel(context)
        }
        true
    }

    @ReactMethod
    fun listSnapshots(promise: Promise) = runRead(promise) {
        val array = Arguments.createArray()
        capture.repository().list().forEach { array.pushMap(CoreWire.snapshot(it)) }
        array
    }

    /** Cabeceras de todo el historial: lo que lee el arranque en lugar de [listSnapshots]. */
    @ReactMethod
    fun listSnapshotSummaries(promise: Promise) = runRead(promise) {
        val array = Arguments.createArray()
        capture.repository().listSummaries().forEach { array.pushMap(CoreWire.summary(it)) }
        array
    }

    /** Las [limit] capturas más recientes, completas. Acotado: no es otra vía al historial. */
    @ReactMethod
    fun listRecentSnapshots(limit: Int, promise: Promise) = runRead(promise) {
        val array = Arguments.createArray()
        capture.repository().listRecent(limit.coerceIn(1, MAX_RECENT))
            .forEach { array.pushMap(CoreWire.snapshot(it)) }
        array
    }

    /** Una captura completa, cuando el usuario la mira. `null` si la retención ya la borró. */
    @ReactMethod
    fun getSnapshot(id: String?, promise: Promise) = runRead(promise) {
        val snapshotId = id?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("id es obligatorio y llegó vacío")
        capture.repository().find(snapshotId)?.let(CoreWire::snapshot)
    }

    @ReactMethod
    fun getAppHistory(packageName: String?, limit: Int, promise: Promise) = runRead(promise) {
        val name = packageName?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("packageName es obligatorio y llegó vacío")
        val array = Arguments.createArray()
        capture.repository().appHistory(name, limit).forEach { array.pushMap(CoreWire.appPoint(it)) }
        array
    }

    /** Los cambios más recientes, acotados. El historial completo se pagina en [getTimeline]. */
    @ReactMethod
    fun listRecentChanges(limit: Int, promise: Promise) = runRead(promise) {
        val array = Arguments.createArray()
        capture.repository().recentChanges(limit.coerceIn(1, 5_000))
            .forEach { array.pushMap(CoreWire.change(it)) }
        array
    }

    /**
     * Una página de la línea temporal.
     *
     * Los cuatro parámetros vienen de JavaScript y los cuatro se validan: la categoría contra
     * su tabla, el texto se usa solo como filtro en memoria, y `offset`/`limit` se acotan en
     * [TimelineQuery] (que además tiene un techo duro de 500).
     */
    @ReactMethod
    fun getTimeline(category: String?, search: String?, offset: Int, limit: Int, promise: Promise) =
        runRead(promise) {
            val resolved = resolveCategory(category)
            val query = TimelineQuery(
                resolved,
                search,
                offset.coerceAtLeast(0),
                if (limit <= 0) TimelineQuery.DEFAULT_LIMIT else limit,
                Instant.now(),
                ZoneId.systemDefault(),
            )
            val repository = capture.repository()
            CoreWire.timelinePage(
                if (search.isNullOrBlank()) {
                    val kinds = ChangeKind.values().filterTo(HashSet()) { query.category().accepts(it) }
                    val page = repository.changePage(kinds, query.offset(), query.limit())
                    timelineEngine.assemble(page.events, page.total, countsOf(page), page.deduplicated, query)
                } else {
                    // Buscar sin acentos no lo sabe hacer SQLite: ahí sí se recorren los textos.
                    timelineEngine.page(repository.listChanges(Instant.EPOCH, FAR_FUTURE), query)
                },
            )
        }

    private fun countsOf(page: SnapshotRepository.ChangePage): Map<ChangeCategory, Int> {
        val counts = ChangeCategory.values().associateWithTo(HashMap()) { 0 }
        for ((kind, count) in page.countByKind) {
            counts.merge(ChangeCategory.of(kind), count, Int::plus)
            counts.merge(ChangeCategory.ALL, count, Int::plus)
        }
        return counts
    }

    /** Iconos reales de los paquetes pedidos, como rutas de fichero. */
    @ReactMethod
    fun getAppIcons(packages: ReadableArray, promise: Promise) {
        // Hilo propio: dibujar iconos no debe esperar a que termine una captura.
        iconExecutor.execute {
            try {
                val names = (0 until minOf(packages.size(), MAX_ICONS)).mapNotNull { packages.getString(it) }
                promise.resolve(
                    Arguments.createMap().apply { icons.uris(names).forEach { (name, uri) -> putString(name, uri) } },
                )
            } catch (error: Exception) {
                promise.reject("E_ICONS", error.message, error)
            }
        }
    }

    @ReactMethod
    fun getInsights(promise: Promise) = runOn(analysisExecutor, promise) {
        val array = Arguments.createArray()
        insightsEngine.analyze(capture.repository().listForInsights(), Instant.now())
            .forEach { array.pushMap(CoreWire.insight(it)) }
        array
    }

    /** La función estrella. Las dos fechas se validan antes de tocar el historial. */
    @ReactMethod
    fun compareRange(fromIso: String?, toIso: String?, promise: Promise) = runOn(analysisExecutor, promise) {
        val from = parseInstant(fromIso, "fromIso")
        val to = parseInstant(toIso, "toIso")
        // Solo el tramo pedido, desde la captura vigente en la fecha inicial.
        val range = capture.repository().listForComparison(from, to)
        CoreWire.comparison(comparisonEngine.compare(range, from, to))
    }

    /**
     * Bucles de distracción entre [fromIso] y [toIso] (por defecto, las últimas 24 h).
     *
     * Lee los eventos de uso en memoria, los pasa por el detector del núcleo y devuelve solo
     * el resultado: ni las visitas ni los bucles se guardan. El último bucle va marcado como
     * `ongoing` si terminó hace menos del hueco que el detector tolera.
     */
    @ReactMethod
    fun listDistractionLoops(fromIso: String?, toIso: String?, promise: Promise) = runAsync(promise) {
        val now = Instant.now()
        val to = if (toIso.isNullOrBlank()) now else parseInstant(toIso, "toIso")
        val from = if (fromIso.isNullOrBlank()) to.minus(Duration.ofHours(24)) else parseInstant(fromIso, "fromIso")
        val sessions = ForegroundSessionsProbe.read(context, from, to)
        val detector = DistractionLoopDetector(
            LoopThresholds.defaults().ignoring(ForegroundSessionsProbe.ignoredPackages(context)),
        )
        val loops = detector.detect(sessions)
        val open = detector.ongoing(sessions, now).orElse(null)
        val array = Arguments.createArray()
        loops.forEach { array.pushMap(CoreWire.loop(it, it == open)) }
        array
    }

    @ReactMethod
    fun listChanges(fromIso: String?, toIso: String?, promise: Promise) = runRead(promise) {
        // Rango abierto por defecto: sin fechas se devuelve todo el historial de cambios.
        val from = if (fromIso.isNullOrBlank()) Instant.EPOCH else parseInstant(fromIso, "fromIso")
        val to = if (toIso.isNullOrBlank()) Instant.now() else parseInstant(toIso, "toIso")
        val array = Arguments.createArray()
        capture.repository().listChanges(from, to).forEach { array.pushMap(CoreWire.change(it)) }
        array
    }

    /**
     * Borra todo el historial.
     *
     * La confirmación es responsabilidad de la interfaz: un puente no puede saber si el
     * usuario entendió lo que pulsaba, así que no decide por él — pero tampoco pregunta.
     */
    @ReactMethod
    fun deleteHistory(promise: Promise) = runAsync(promise) {
        capture.repository().deleteAll()
        true
    }

    /** @param days días a conservar; 0 o negativo no borra nada. */
    @ReactMethod
    fun applyRetention(days: Int, promise: Promise) = runAsync(promise) {
        capture.repository().applyRetention(days.coerceIn(0, 3_650), Instant.now())
    }

    @ReactMethod
    fun setBackgroundCapture(enabled: Boolean, intervalHours: Int, promise: Promise) =
        runAsync(promise) {
            if (enabled) {
                CaptureWorker.reschedule(context, intervalHours.coerceIn(1, 24).toLong())
            } else {
                CaptureWorker.cancel(context)
            }
            enabled
        }

    @ReactMethod
    fun recentAttempts(promise: Promise) = runRead(promise) {
        val array = Arguments.createArray()
        capture.repository().recentAttempts().forEach { attempt ->
            array.pushMap(
                Arguments.createMap().apply {
                    putString("startedAt", CoreWire.iso(attempt.startedAt))
                    if (attempt.finishedAt == null) {
                        putNull("finishedAt")
                    } else {
                        putString("finishedAt", CoreWire.iso(attempt.finishedAt))
                    }
                    putString("trigger", attempt.trigger.name)
                    putString("status", attempt.status.name)
                    if (attempt.snapshotId == null) putNull("snapshotId")
                    else putString("snapshotId", attempt.snapshotId)
                    if (attempt.error == null) putNull("error") else putString("error", attempt.error)
                },
            )
        }
        array
    }

    /**
     * El acceso de uso no se concede con un diálogo de runtime, sino en Ajustes. La app no
     * puede abrir el diálogo; puede llevar al usuario a la pantalla correcta y volver a
     * consultar la capacidad al regresar.
     *
     * Devuelve `false` si el OEM no tiene esa pantalla, y entonces la interfaz mantiene las
     * instrucciones escritas en lugar de un botón que no hace nada.
     */
    @ReactMethod
    fun openUsageAccessSettings(promise: Promise) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            promise.resolve(true)
        } catch (error: ActivityNotFoundException) {
            promise.resolve(false)
        }
    }

    /** Si Android deja a la app mostrar notificaciones ahora mismo (permiso y ajustes). */
    @ReactMethod
    fun areNotificationsEnabled(promise: Promise) {
        val manager = context.getSystemService(NotificationManager::class.java)
        promise.resolve(manager?.areNotificationsEnabled() ?: false)
    }

    /**
     * Abre los ajustes de notificaciones de PHONELOG, para cuando el permiso se negó y Android
     * ya no vuelve a mostrar el diálogo.
     */
    @ReactMethod
    fun openNotificationSettings(promise: Promise) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            promise.resolve(true)
        } catch (error: ActivityNotFoundException) {
            promise.resolve(false)
        }
    }

    override fun invalidate() {
        executor.shutdownNow()
        iconExecutor.shutdownNow()
        readExecutor.shutdownNow()
        analysisExecutor.shutdownNow()
        // La base no se cierra: la comparten el módulo de expansión y el worker.
        super.invalidate()
    }

    // ── Validación de entradas ────────────────────────────────────────────────

    /**
     * Parsea un instante ISO-8601. Una cadena inválida es un error del cliente y se rechaza:
     * caer en «ahora» por defecto produciría una comparación que parece válida y no lo es.
     */
    private fun parseInstant(value: String?, parameter: String): Instant {
        if (value.isNullOrBlank()) {
            throw IllegalArgumentException("$parameter es obligatorio y llegó vacío")
        }
        return try {
            Instant.parse(value)
        } catch (error: DateTimeParseException) {
            throw IllegalArgumentException("$parameter no es una fecha ISO-8601 válida: $value")
        }
    }

    /** Categoría contra su tabla; lo desconocido no filtra en lugar de romper la pantalla. */
    private fun resolveCategory(value: String?): ChangeCategory {
        if (value.isNullOrBlank()) {
            return ChangeCategory.ALL
        }
        return try {
            ChangeCategory.fromWire(value)
        } catch (error: IllegalArgumentException) {
            ChangeCategory.ALL
        }
    }

    private fun runAsync(promise: Promise, block: () -> Any?) = runOn(executor, promise, block)

    private fun runRead(promise: Promise, block: () -> Any?) = runOn(readExecutor, promise, block)

    private fun runOn(target: ExecutorService, promise: Promise, block: () -> Any?) {
        target.execute {
            try {
                promise.resolve(block())
            } catch (error: IllegalArgumentException) {
                // Entrada inválida desde JavaScript: se distingue para que el cliente pueda
                // tratarlo como error de programación y no como falta de permiso.
                promise.reject("E_PHONELOG_INPUT", error.message, error)
            } catch (error: SecurityException) {
                // El cliente traduce "permission" a una petición de Acceso de uso.
                promise.reject("E_PHONELOG_PERMISSION", "SecurityException: ${error.message}", error)
            } catch (error: Throwable) {
                promise.reject("E_PHONELOG", error.message ?: error.javaClass.simpleName, error)
            }
        }
    }

    companion object {
        const val NAME = "PhoneLogCollector"

        private const val MAX_RECENT = 30
        private const val MAX_ICONS = 100
        private val FAR_FUTURE: Instant = Instant.ofEpochMilli(Long.MAX_VALUE)

        /**
         * Cuántos intervalos de segundo plano tienen que pasar sin observar para que la
         * captura de la reapertura cuente como reconciliación de un hueco.
         *
         * Dos y no uno: WorkManager no promete puntualidad y retrasar una ejecución entra
         * dentro de lo normal. Marcar eso como hueco llenaría el historial de avisos que
         * no significan nada.
         */
        private const val GAP_INTERVALS = 2L
    }
}
