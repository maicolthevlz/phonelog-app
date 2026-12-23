package com.phonelogapp.collector

import android.content.Context
import android.util.AtomicFile
import com.phonelog.core.expansion.AlertPolicy
import java.io.File

/**
 * Preferencias de observación del usuario.
 *
 * `SharedPreferences` y no la base de datos: son cuatro ajustes que se leen en el arranque del
 * proceso, antes de que nadie abra el historial. Meterlos en SQLite obligaría a abrir la base
 * de datos en `Application.onCreate()`, que es exactamente el trabajo que no se debe hacer ahí.
 *
 * Los valores por defecto son deliberadamente conservadores: la observación en segundo plano
 * viene **activada** porque sin ella la app solo ve lo que pasa cuando está abierta (y
 * entonces el historial tendría huecos permanentes), pero la retención viene limitada para que
 * el historial no crezca sin techo en el dispositivo de nadie.
 */
class CapturePreferences(context: Context) {

    private val directory = context.applicationContext.filesDir

    private val preferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun backgroundCaptureEnabled(): Boolean =
        preferences.getBoolean(KEY_BACKGROUND_ENABLED, DEFAULT_BACKGROUND_ENABLED)

    fun setBackgroundCaptureEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_BACKGROUND_ENABLED, enabled).apply()
    }

    /** Intervalo mínimo entre capturas de fondo, acotado a lo que WorkManager puede cumplir. */
    fun intervalHours(): Long =
        preferences.getLong(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS).coerceIn(1L, 24L)

    fun setIntervalHours(hours: Long) {
        preferences.edit().putLong(KEY_INTERVAL_HOURS, hours.coerceIn(1L, 24L)).apply()
    }

    /** Días de historial que se conservan. `0` significa «sin límite». */
    fun retentionDays(): Int =
        preferences.getInt(KEY_RETENTION_DAYS, DEFAULT_RETENTION_DAYS).coerceIn(0, 3_650)

    fun setRetentionDays(days: Int) {
        preferences.edit().putInt(KEY_RETENTION_DAYS, days.coerceIn(0, 3_650)).apply()
    }

    /** Si se debe capturar al abrir la app. */
    fun captureOnOpen(): Boolean = preferences.getBoolean(KEY_CAPTURE_ON_OPEN, true)

    fun setCaptureOnOpen(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_CAPTURE_ON_OPEN, enabled).apply()
    }

    /**
     * Si el usuario ya pasó por la presentación.
     *
     * Vive aquí y no en el estado de React porque el proceso muere: sin persistirlo, cada
     * arranque volvía a mostrar las tres pantallas de bienvenida a alguien que ya las había
     * visto.
     */
    fun onboardingDone(): Boolean = preferences.getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingDone(done: Boolean) {
        preferences.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    /** `system`, `light` o `dark`. */
    fun themeMode(): String = preferences.getString(KEY_THEME, null)?.takeIf { it in THEMES } ?: "system"

    fun setThemeMode(mode: String) {
        require(mode in THEMES) { "Tema desconocido" }
        preferences.edit().putString(KEY_THEME, mode).apply()
    }

    /** Avisos: todo apagado hasta que el usuario elija qué le interesa. */
    fun alertSettings() = AlertPolicy.Settings(
        preferences.getBoolean(KEY_ALERT_SECURITY, false),
        preferences.getBoolean(KEY_ALERT_STORAGE, false),
        preferences.getBoolean(KEY_ALERT_CHANGES, false),
        preferences.getInt(KEY_ALERT_HOURS, DEFAULT_ALERT_HOURS).coerceIn(12, 24 * 7),
    )

    fun setAlertSettings(settings: AlertPolicy.Settings) {
        preferences.edit()
            .putBoolean(KEY_ALERT_SECURITY, settings.security())
            .putBoolean(KEY_ALERT_STORAGE, settings.storage())
            .putBoolean(KEY_ALERT_CHANGES, settings.changes())
            .putInt(KEY_ALERT_HOURS, settings.minHours())
            .apply()
    }

    /**
     * Si se avisa con una notificación cuando hay un bucle de distracción.
     *
     * Viene **desactivado**: en Android 13+ exige el permiso de notificaciones, y ese permiso
     * se pide solo cuando el usuario enciende el aviso, con la explicación delante.
     */
    fun loopAlertsEnabled(): Boolean = preferences.getBoolean(KEY_LOOP_ALERTS, false)

    fun setLoopAlertsEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_LOOP_ALERTS, enabled).apply()
    }

    /** Final del último bucle avisado (epoch ms), o `null` si nunca se avisó. */
    fun lastAlertedLoopEnd(): Long? =
        preferences.getLong(KEY_LAST_ALERTED_LOOP_END, -1L).takeIf { it >= 0 }

    /** Momento del último aviso (epoch ms), o `null` si nunca se avisó. */
    fun lastLoopAlertAt(): Long? =
        preferences.getLong(KEY_LAST_LOOP_ALERT_AT, -1L).takeIf { it >= 0 }

    fun recordLoopAlert(loopEnd: Long, alertedAt: Long) {
        preferences.edit()
            .putLong(KEY_LAST_ALERTED_LOOP_END, loopEnd)
            .putLong(KEY_LAST_LOOP_ALERT_AT, alertedAt)
            .apply()
    }

    /**
     * Datos de las funciones avanzadas, un fichero por función.
     *
     * Antes vivían dentro de las preferencias, que Android lee enteras al arrancar el proceso:
     * cientos de KB de análisis de seguridad cargados solo para saber si hay captura de fondo.
     * Lo que quedara allí se lee una última vez y se muda al guardar.
     */
    fun extension(key: String): String = synchronized(LOCK) {
        require(key in EXTENSIONS)
        val file = extensionFile(key)
        if (file.baseFile.exists()) {
            file.readFully().toString(Charsets.UTF_8)
        } else {
            preferences.getString("extension_$key", "{}") ?: "{}"
        }
    }

    fun saveExtension(key: String, json: String) = synchronized(LOCK) {
        require(key in EXTENSIONS && json.length <= 2_000_000)
        val file = extensionFile(key)
        // AtomicFile: si el proceso muere escribiendo, se conserva la versión anterior.
        val stream = file.startWrite()
        try {
            stream.write(json.toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: java.io.IOException) {
            file.failWrite(stream)
            throw IllegalStateException("No se pudo guardar el resultado", error)
        }
        if (preferences.contains("extension_$key")) {
            preferences.edit().remove("extension_$key").apply()
        }
    }

    private fun extensionFile(key: String) = AtomicFile(File(directory, "extension-$key.json"))

    companion object {
        // Bounded extension metadata shares the existing preference store; snapshots stay SQLite.
        private val EXTENSIONS = setOf("security", "operations", "experiments", "alerts")
        private val THEMES = setOf("system", "light", "dark")
        private val LOCK = Any()
        private const val FILE = "phonelog-preferences"
        private const val KEY_BACKGROUND_ENABLED = "background_capture_enabled"
        private const val KEY_INTERVAL_HOURS = "background_interval_hours"
        private const val KEY_RETENTION_DAYS = "retention_days"
        private const val KEY_CAPTURE_ON_OPEN = "capture_on_open"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ALERT_SECURITY = "alert_security"
        private const val KEY_ALERT_STORAGE = "alert_storage"
        private const val KEY_ALERT_CHANGES = "alert_changes"
        private const val KEY_ALERT_HOURS = "alert_min_hours"
        private const val DEFAULT_ALERT_HOURS = 24
        private const val KEY_LOOP_ALERTS = "loop_alerts_enabled"
        private const val KEY_LAST_ALERTED_LOOP_END = "loop_alert_last_loop_end"
        private const val KEY_LAST_LOOP_ALERT_AT = "loop_alert_last_at"

        const val DEFAULT_BACKGROUND_ENABLED = true
        const val DEFAULT_INTERVAL_HOURS = 6L

        /** Un año: suficiente para ver estacionalidad, acotado para no crecer sin fin. */
        const val DEFAULT_RETENTION_DAYS = 365
    }
}
