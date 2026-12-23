package com.phonelogapp.collector.probes

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.phonelog.core.focus.ForegroundSession
import java.time.Instant

/**
 * Visitas en primer plano, una por par ACTIVITY_RESUMED → PAUSED/STOPPED, para el detector de
 * bucles de distracción.
 *
 * A diferencia de [UsageStatsProbe], aquí sí hacen falta los instantes de cada visita: un bucle
 * es una secuencia, no un total. Se leen en memoria, se analizan y se descartan; **no se guardan**
 * en el historial. Android conserva estos eventos solo unos días (R6), así que el detector solo
 * puede mirar el pasado reciente.
 */
object ForegroundSessionsProbe {

    fun read(context: Context, from: Instant, to: Instant): List<ForegroundSession> {
        if (!CapabilityProbe.hasUsageAccess(context)) {
            return emptyList()
        }
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val begin = from.toEpochMilli()
        val end = to.toEpochMilli()
        if (end <= begin) {
            return emptyList()
        }
        val events = manager.queryEvents(begin, end) ?: return emptyList()
        val open = HashMap<String, Long>()
        val sessions = ArrayList<ForegroundSession>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val packageName = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open.putIfAbsent(packageName, event.timeStamp)

                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                -> {
                    val started = open.remove(packageName) ?: continue
                    if (event.timeStamp >= started) {
                        sessions += session(packageName, started, event.timeStamp)
                    }
                }
            }
        }
        // Lo que sigue abierto al final de la ventana se cuenta hasta el final: es lo que
        // permite ver un bucle que todavía está pasando.
        for ((packageName, started) in open) {
            if (end >= started) {
                sessions += session(packageName, started, end)
            }
        }
        return sessions
    }

    /**
     * Paquetes que no son una visita: el lanzador, la interfaz del sistema y la propia PhoneLog.
     * Pasar por el inicio entre dos apps no corta un bucle ni cuenta como salto.
     */
    fun ignoredPackages(context: Context): Set<String> {
        val ignored = mutableSetOf(context.packageName, "com.android.systemui")
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = context.packageManager.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
        launchers.mapNotNullTo(ignored) { it.activityInfo?.packageName }
        return ignored
    }

    private fun session(packageName: String, start: Long, end: Long) =
        ForegroundSession(packageName, Instant.ofEpochMilli(start), Instant.ofEpochMilli(end))
}
