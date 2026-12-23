package com.phonelogapp.expansion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.phonelog.core.expansion.AlertPolicy
import com.phonelogapp.MainActivity
import com.phonelogapp.R
import com.phonelogapp.collector.CaptureOutcome
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.SnapshotRepository
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Avisos opcionales tras una captura de fondo. Apagados mientras nadie los encienda.
 *
 * Cuándo merece la pena avisar lo decide [AlertPolicy]; aquí solo se reúnen los candidatos y se
 * publica, como mucho, uno.
 */
internal class SmartAlerts(private val context: Context) {
    private val repository = SnapshotRepository.shared(context)
    private val preferences = CapturePreferences(context)
    private val policy = AlertPolicy()

    fun afterCapture(outcome: CaptureOutcome, now: Instant = Instant.now()) {
        val settings = preferences.alertSettings()
        if (!(settings.security() || settings.storage() || settings.changes()) || !allowed(context)) {
            return
        }
        val current = outcome.snapshot ?: return
        val candidates = ArrayList<AlertPolicy.Alert>()
        if (settings.storage() || settings.changes()) {
            val previous = repository.listRecent(2).firstOrNull { it.id() != current.id() }
            candidates.addAll(policy.fromCapture(previous, current, outcome.changes))
        }
        if (settings.security()) {
            candidates.addAll(securityAlerts(now))
        }
        val sent = load()
        val alert = policy.choose(candidates, settings, sent, now, ZoneId.systemDefault()).orElse(null) ?: return
        publish(alert)
        save(sent + (alert.key() to now), now)
    }

    /** El análisis de seguridad lee todos los paquetes: una vez al día basta. */
    private fun securityAlerts(now: Instant): List<AlertPolicy.Alert> {
        val guardian = SecurityGuardian(context, repository, preferences)
        val last = guardian.lastScan()
        if (last != null && last.plus(Duration.ofHours(24)).isAfter(now)) return emptyList()
        return try {
            val raised = guardian.scan().getJSONArray("raised")
            (0 until raised.length()).map { raised.getJSONObject(it) }.map {
                AlertPolicy.Alert(
                    AlertPolicy.Topic.SECURITY,
                    "risk-${it.getString("packageName")}",
                    "Conviene revisar ${it.getString("label")}",
                    "${it.getString("detail")} Tiene explicación en muchos casos; en Security Guardian verás cuál es la señal.",
                )
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "no se pudo analizar para avisos", error)
            emptyList()
        }
    }

    private fun publish(alert: AlertPolicy.Alert) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Avisos de PHONELOG", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Cambios importantes observados en el teléfono. Como mucho uno al día."
            },
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            NOTIFICATION,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_phonelog)
                .setContentTitle(alert.title()).setContentText(alert.text())
                .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text()))
                // El aviso nombra apps: en la pantalla de bloqueo solo se ve que hay uno.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    private fun load(): Map<String, Instant> {
        val sent = JSONObject(preferences.extension("alerts")).optJSONObject("sent") ?: return emptyMap()
        return sent.keys().asSequence().associateWith { Instant.ofEpochMilli(sent.getLong(it)) }
    }

    private fun save(sent: Map<String, Instant>, now: Instant) {
        val json = JSONObject()
        sent.filterValues { it.plus(Duration.ofDays(30)).isAfter(now) }.forEach { (key, at) -> json.put(key, at.toEpochMilli()) }
        preferences.saveExtension("alerts", JSONObject().put("sent", json).toString())
    }

    companion object {
        private const val TAG = "PhonelogAlerts"
        private const val CHANNEL = "phonelog-alerts"
        private const val NOTIFICATION = 1

        fun allowed(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}
