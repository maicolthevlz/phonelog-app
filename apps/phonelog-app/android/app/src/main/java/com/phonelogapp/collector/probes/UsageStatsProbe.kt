package com.phonelogapp.collector.probes

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.time.Instant

/** Uso en primer plano agregado para la ventana observada. */
data class Usage(val foregroundMillis: Long, val lastTimeUsed: Long?)

/**
 * Uso por aplicación (R3, R6).
 *
 * Dos fuentes, en este orden:
 *
 *  1. `queryEvents` emparejando ACTIVITY_RESUMED/PAUSED: da la duración exacta de la ventana
 *     (la que hay entre la captura anterior y esta), pero R6: conserva eventos solo unos días
 *     y devuelve `null` si el dispositivo no se ha desbloqueado desde el arranque.
 *  2. `queryUsageStats(INTERVAL_DAILY)`: agregados por cubos; sobrevive más tiempo pero la
 *     suma de cubos puede solaparse con la ventana.
 *
 * En ambos casos el dato es un agregado, nunca el instante de una sesión (P3).
 */
object UsageStatsProbe {

    fun read(context: Context, from: Instant, to: Instant): Map<String, Usage> {
        if (!CapabilityProbe.hasUsageAccess(context)) {
            // Sin permiso los campos llegan como no observables, no como cero.
            return emptyMap()
        }
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val begin = from.toEpochMilli()
        val end = to.toEpochMilli()
        if (end <= begin) {
            return emptyMap()
        }
        val fromEvents = readFromEvents(manager, begin, end)
        return fromEvents.ifEmpty { readFromAggregates(manager, begin, end) }
    }

    private fun readFromEvents(manager: UsageStatsManager, begin: Long, end: Long): Map<String, Usage> {
        val events = manager.queryEvents(begin, end) ?: return emptyMap()
        val openSessions = HashMap<String, Long>()
        val totals = HashMap<String, Long>()
        val lastSeen = HashMap<String, Long>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val packageName = event.packageName ?: continue
            lastSeen[packageName] = maxOf(lastSeen[packageName] ?: 0L, event.timeStamp)
            when (event.eventType) {
                // Los valores de ACTIVITY_RESUMED/PAUSED coinciden en todas las versiones
                // soportadas con los antiguos MOVE_TO_FOREGROUND/BACKGROUND.
                UsageEvents.Event.ACTIVITY_RESUMED ->
                    openSessions.putIfAbsent(packageName, event.timeStamp)

                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                -> {
                    val started = openSessions.remove(packageName) ?: continue
                    if (event.timeStamp > started) {
                        totals[packageName] = (totals[packageName] ?: 0L) + (event.timeStamp - started)
                    }
                }
            }
        }
        // Una sesión abierta al cerrar la ventana se cuenta hasta el final de la ventana:
        // es la única duración que se puede afirmar sin esperar al evento de pausa.
        for ((packageName, started) in openSessions) {
            if (end > started) {
                totals[packageName] = (totals[packageName] ?: 0L) + (end - started)
            }
        }
        return totals
            .filterValues { it > 0 }
            .mapValues { (packageName, millis) -> Usage(millis, lastSeen[packageName]) }
    }

    private fun readFromAggregates(manager: UsageStatsManager, begin: Long, end: Long): Map<String, Usage> {
        @Suppress("DEPRECATION")
        val stats = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, begin, end) ?: return emptyMap()
        val totals = HashMap<String, Long>()
        val lastSeen = HashMap<String, Long>()
        for (stat in stats) {
            val packageName = stat.packageName ?: continue
            if (stat.totalTimeInForeground <= 0) {
                continue
            }
            totals[packageName] = (totals[packageName] ?: 0L) + stat.totalTimeInForeground
            // `0` significa "sin dato" en UsageStats: solo se guarda un instante positivo,
            // y el mapa es de `Long` no nulo porque una clave ausente ya es "no observable".
            if (stat.lastTimeUsed in begin..end && stat.lastTimeUsed > 0) {
                lastSeen[packageName] = maxOf(lastSeen[packageName] ?: 0L, stat.lastTimeUsed)
            }
        }
        return totals.mapValues { (packageName, millis) -> Usage(millis, lastSeen[packageName]) }
    }
}
