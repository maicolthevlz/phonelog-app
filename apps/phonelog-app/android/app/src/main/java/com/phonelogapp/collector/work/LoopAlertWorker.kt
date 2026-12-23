package com.phonelogapp.collector.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.phonelog.core.focus.DistractionLoop
import com.phonelog.core.focus.DistractionLoopDetector
import com.phonelog.core.focus.LoopAlertPolicy
import com.phonelog.core.focus.LoopAlertText
import com.phonelog.core.focus.LoopThresholds
import com.phonelogapp.R
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.probes.ForegroundSessionsProbe
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Comprueba en segundo plano si hubo un bucle de distracción y, si toca, avisa.
 *
 * Corre con WorkManager cada 15 min, el mínimo que admite, y Android puede retrasarlo más
 * (Doze, App Standby). Por eso el aviso llega minutos después del bucle, no en el segundo:
 * avisar al instante exigiría un servicio en primer plano permanente, con su notificación fija
 * y su gasto de batería, y eso es peor que el problema.
 *
 * Igual que la pantalla Bucles, lee los eventos de uso en memoria y no guarda las visitas: lo
 * único que persiste es cuándo se avisó, para no repetir el aviso.
 */
class LoopAlertWorker(context: Context, parameters: WorkerParameters) :
    Worker(context, parameters) {

    override fun doWork(): Result {
        val preferences = CapturePreferences(applicationContext)
        if (!preferences.loopAlertsEnabled()) {
            return Result.success()
        }
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
            ?: return Result.success()
        if (!manager.areNotificationsEnabled()) {
            // Sin permiso no hay nada que hacer; la interfaz lo muestra y ofrece los ajustes.
            return Result.success()
        }
        return try {
            val now = Instant.now()
            val sessions = ForegroundSessionsProbe.read(applicationContext, now.minus(LOOKBACK), now)
            val detector = DistractionLoopDetector(
                LoopThresholds.defaults().ignoring(ForegroundSessionsProbe.ignoredPackages(applicationContext)),
            )
            val loop = LoopAlertPolicy().pick(
                detector.detect(sessions),
                now,
                preferences.lastAlertedLoopEnd()?.let(Instant::ofEpochMilli),
                preferences.lastLoopAlertAt()?.let(Instant::ofEpochMilli),
            ).orElse(null)
            if (loop != null) {
                notify(manager, loop)
                preferences.recordLoopAlert(loop.end().toEpochMilli(), now.toEpochMilli())
            }
            Result.success()
        } catch (error: SecurityException) {
            // Se retiró el acceso de uso: no hay datos que leer hasta que vuelva.
            Result.success()
        }
    }

    private fun notify(manager: NotificationManager, loop: DistractionLoop) {
        ensureChannel(applicationContext)
        val packageManager = applicationContext.packageManager
        val body = LoopAlertText.body(loop) { label(packageManager, it) }
        val launch = packageManager.getLaunchIntentForPackage(applicationContext.packageName)
        val tap = launch?.let {
            PendingIntent.getActivity(
                applicationContext,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification = android.app.Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_loop)
            .setContentTitle(LoopAlertText.title())
            .setContentText(body)
            .setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setCategory(android.app.Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .apply { if (tap != null) setContentIntent(tap) }
            .build()
        // Un único id: un aviso nuevo reemplaza al anterior en vez de apilarse.
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun label(packageManager: PackageManager, packageName: String): String? =
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (error: PackageManager.NameNotFoundException) {
            null
        }

    companion object {
        const val UNIQUE_NAME = "phonelog-loop-alerts"
        const val CHANNEL_ID = "distraction-loops"
        private const val NOTIFICATION_ID = 4_201

        /** Basta con mirar la última hora: un bucle más viejo ya no se avisaría. */
        private val LOOKBACK: Duration = Duration.ofHours(1)

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bucles de distracción",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Aviso cuando llevas un rato saltando entre apps sin quedarte en ninguna."
            }
            manager.createNotificationChannel(channel)
        }

        /** Programa (o conserva) la comprobación periódica. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<LoopAlertWorker>(15, TimeUnit.MINUTES)
                .addTag(UNIQUE_NAME)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}
