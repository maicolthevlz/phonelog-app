package com.phonelogapp.collector

import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelogapp.collector.store.CaptureTrigger
import com.phonelogapp.collector.store.SnapshotRepository
import com.phonelogapp.collector.store.StoreFixtures
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Lo que gasta una captura en segundo plano: tiempo de procesador y tiempo total.
 *
 * Lee el teléfono de verdad, pero guarda en una base aparte. El tiempo de procesador es el del
 * proceso entero; el trabajo que hace el sistema al contestar no se ve desde aquí.
 * `adb logcat -s PhonelogBench:I`.
 */
@RunWith(AndroidJUnit4::class)
class CaptureCostBenchmarkTest {

    @Test
    fun costeDeUnaCaptura() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = StoreFixtures.uniqueDatabaseName("coste")
        val repository = SnapshotRepository(context, name)
        try {
            val service = CaptureService(context, repository)
            repeat(6) { index ->
                val wall = SystemClock.elapsedRealtime()
                val cpu = Process.getElapsedCpuTime()
                val outcome = service.capture(CaptureTrigger.PERIODIC, Instant.now())
                val cpuMs = Process.getElapsedCpuTime() - cpu
                val wallMs = SystemClock.elapsedRealtime() - wall
                val apps = outcome.snapshot?.apps()?.size ?: 0
                Log.i("PhonelogBench", "captura ${index + 1}: cpu=${cpuMs}ms total=${wallMs}ms apps=$apps")
                assertTrue("una captura no debería pasar de 30 s", wallMs < 30_000)
                // Dos capturas en el mismo segundo tendrían el mismo identificador.
                Thread.sleep(1_100)
            }
        } finally {
            repository.close()
            StoreFixtures.deleteDatabase(context, name)
        }
    }
}
