package com.phonelogapp.expansion

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.diff.ChangeKind
import com.phonelog.core.diff.TimeBucket
import com.phonelog.core.expansion.AlertPolicy
import com.phonelog.core.model.Confidence
import com.phonelogapp.collector.CaptureOutcome
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.CaptureStatus
import com.phonelogapp.collector.store.StoreFixtures
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * El aviso, publicado de verdad en Android. Necesita el permiso de notificaciones: sin él la
 * prueba se omite, no se da por buena. Repone los ajustes y retira el aviso al terminar.
 */
@RunWith(AndroidJUnit4::class)
class AlertsIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val preferences = CapturePreferences(context)
    private lateinit var settings: AlertPolicy.Settings
    private lateinit var sent: String

    @Before
    fun prepare() {
        settings = preferences.alertSettings()
        sent = preferences.extension("alerts")
        preferences.setAlertSettings(AlertPolicy.Settings(false, false, true, 24))
        preferences.saveExtension("alerts", "{}")
        manager.cancelAll()
    }

    @After
    fun restore() {
        preferences.setAlertSettings(settings)
        preferences.saveExtension("alerts", sent)
        manager.cancelAll()
    }

    @Test
    fun deDiaPublicaUnSoloAvisoDiscretoYDeNocheNinguno() {
        assumeTrue("sin permiso de notificaciones", SmartAlerts.allowed(context))
        val alerts = SmartAlerts(context)

        alerts.afterCapture(installed("uno"), at(23))
        Thread.sleep(1_000)
        assertTrue("de noche no se avisa", posted().isEmpty())

        alerts.afterCapture(installed("uno"), at(12))
        val shown = waitForOne()
        assertNotNull("Android no mostró el aviso", shown)
        val notification = shown!!.notification
        assertEquals("Cambios en tus aplicaciones", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull("tocarlo debe abrir la app", notification.contentIntent)
        assertEquals(
            NotificationManager.IMPORTANCE_LOW,
            manager.getNotificationChannel(notification.channelId).importance,
        )

        manager.cancelAll()
        alerts.afterCapture(installed("dos"), at(13))
        Thread.sleep(1_000)
        assertTrue("como mucho uno al día", posted().isEmpty())
    }

    @Test
    fun conLosAvisosApagadosNoPublicaNada() {
        preferences.setAlertSettings(AlertPolicy.Settings(false, false, false, 24))
        SmartAlerts(context).afterCapture(installed("tres"), at(12))
        Thread.sleep(1_000)
        assertTrue(posted().isEmpty())
    }

    private fun at(hour: Int): Instant =
        ZonedDateTime.now(ZoneId.systemDefault()).with(LocalTime.of(hour, 0)).toInstant()

    private fun posted(): List<StatusBarNotification> = manager.activeNotifications.toList()

    private fun waitForOne(): StatusBarNotification? {
        repeat(30) {
            posted().firstOrNull()?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    private fun installed(id: String): CaptureOutcome {
        val now = Instant.now()
        return CaptureOutcome(
            StoreFixtures.snapshot("snp_aviso_$id", now),
            StoreFixtures.registry(),
            CaptureStatus.COMPLETE,
            listOf(
                ChangeEvent(
                    id, ChangeKind.APP_INSTALLED, now, TimeBucket.HOY, "App de prueba", "nueva", 1,
                    null, null, Confidence.ALTA, "prueba", emptyList(), "com.example.$id", null,
                ),
            ),
            emptyList(),
        )
    }
}
