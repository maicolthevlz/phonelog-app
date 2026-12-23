package com.phonelogapp.collector.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.phonelogapp.collector.CaptureService
import com.phonelogapp.collector.store.CaptureTrigger
import com.phonelogapp.expansion.SmartAlerts
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Captura periódica en segundo plano.
 *
 * Lo que este worker **no** promete, y por qué:
 *
 *  - **No promete puntualidad.** WorkManager respeta Doze y App Standby: el sistema decide
 *    cuándo ejecutar. Pedir exactitud exigiría una alarma exacta o un servicio en primer
 *    plano, y observar el almacenamiento no justifica ninguno de los dos. El intervalo es un
 *    mínimo, no una cita.
 *  - **No promete ejecutarse.** Si el usuario restringe la app en segundo plano, no corre. La
 *    capacidad `BACKGROUND_CAPTURE` lo declara y la interfaz lo dice.
 *
 * Lo que sí garantiza: que un hueco quede registrado. Cada ejecución abre un intento en la
 * tabla `capture_attempt`, así que un fallo deja rastro y el motor de observaciones puede
 * distinguir «no se observó» de «no cambió nada».
 */
class CaptureWorker(context: Context, parameters: WorkerParameters) :
    Worker(context, parameters) {

    override fun doWork(): Result {
        return try {
            val service = CaptureService(applicationContext)
            val outcome = service.capture(CaptureTrigger.PERIODIC, Instant.now())
            try {
                SmartAlerts(applicationContext).afterCapture(outcome)
            } catch (error: RuntimeException) {
                // La captura ya está guardada: un aviso que falla no debe repetirla.
                Log.w("PhonelogAlerts", "aviso omitido", error)
            }
            Result.success()
        } catch (error: SecurityException) {
            // El permiso se retiró: reintentar no lo va a devolver. La próxima ejecución
            // periódica capturará lo que pueda, con menos campos.
            Result.success()
        } catch (error: Exception) {
            // Un fallo transitorio (volumen ocupado, servicio no disponible) merece reintento
            // con la política de backoff de WorkManager.
            Result.retry()
        }
    }

    companion object {
        /**
         * Nombre único del trabajo periódico. Con `ExistingPeriodicWorkPolicy.KEEP`, programar
         * dos veces no crea dos trabajos: es la prevención de duplicados, y sobrevive a los
         * reinicios porque WorkManager persiste su cola.
         */
        const val UNIQUE_NAME = "phonelog-periodic-capture"

        /**
         * Intervalo por defecto: 6 h.
         *
         * El mínimo que admite WorkManager para trabajo periódico es 15 min, pero capturar
         * cada 15 min gastaría batería recorriendo `StorageStatsManager` sobre ~90 apps para
         * observar datos que cambian en horas, no en minutos.
         */
        const val DEFAULT_INTERVAL_HOURS = 6L

        /**
         * Programa (o conserva) la captura periódica.
         *
         * Las restricciones son deliberadamente laxas en red (no se usa) y exigentes en
         * batería: `setRequiresBatteryNotLow` evita que la observación sea lo que agote el
         * teléfono del usuario.
         */
        fun schedule(context: Context, intervalHours: Long = DEFAULT_INTERVAL_HOURS) {
            val safeInterval = intervalHours.coerceIn(1L, 24L)
            val request = PeriodicWorkRequestBuilder<CaptureWorker>(safeInterval, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .setRequiresCharging(false)
                        .build(),
                )
                .addTag(UNIQUE_NAME)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                // KEEP y no REPLACE: reabrir la app no debe reiniciar el contador del
                // intervalo, porque entonces una app que se abre a menudo nunca capturaría
                // en segundo plano.
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** Reprograma con otro intervalo. Aquí sí se reemplaza: el usuario lo pidió. */
        fun reschedule(context: Context, intervalHours: Long) {
            val safeInterval = intervalHours.coerceIn(1L, 24L)
            val request = PeriodicWorkRequestBuilder<CaptureWorker>(safeInterval, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiresBatteryNotLow(true).build(),
                )
                .addTag(UNIQUE_NAME)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        /** Detiene la observación en segundo plano. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}
