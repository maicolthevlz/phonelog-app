package com.phonelogapp.expansion

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.diff.ChangeKind
import com.phonelog.core.diff.TimeBucket
import com.phonelog.core.timeline.TimelineEngine
import com.phonelog.core.timeline.TimelineQuery
import com.phonelogapp.collector.AppIcons
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.CaptureStatus
import com.phonelogapp.collector.store.SnapshotRepository
import com.phonelogapp.collector.store.StoreFixtures
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** Los módulos de ampliación contra el Android de verdad, sin tocar el historial del usuario. */
@RunWith(AndroidJUnit4::class)
class ExpansionIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferences = CapturePreferences(context)
    private val saved = HashMap<String, String>()
    private lateinit var name: String
    private lateinit var repository: SnapshotRepository

    @Before
    fun prepare() {
        for (key in listOf("experiments", "security")) {
            saved[key] = preferences.extension(key)
            preferences.saveExtension(key, "{}")
        }
        name = StoreFixtures.uniqueDatabaseName("expansion")
        repository = SnapshotRepository(context, name)
    }

    @After
    fun clean() {
        saved.forEach(preferences::saveExtension)
        repository.close()
        StoreFixtures.deleteDatabase(context, name)
    }

    /** La página que arma SQL tiene que ser la misma que arma el motor con todo en memoria. */
    @Test
    fun laPaginaDeSqlEsLaDelMotor() {
        val start = Instant.parse("2026-11-01T10:00:00Z")
        val kinds = ChangeKind.values()
        val events = (0 until 400).map { index ->
            ChangeEvent.builder(kinds[index % kinds.size], start.plusSeconds(index / 3 * 3_600L), TimeBucket.ANTES)
                .id("c%04d".format(index)).title("t$index").delta("d").magnitude(1 + index * 7 % 3)
                .packageName(if (index % 4 == 0) null else "com.app${index % 9}").build()
        }
        repository.saveChanges(events, start)
        val engine = TimelineEngine()
        val now = Instant.parse("2026-11-07T12:00:00Z")
        for (category in com.phonelog.core.timeline.ChangeCategory.values()) {
            for (offset in listOf(0, 50, 390, 900)) {
                val query = TimelineQuery(category, null, offset, 50, now, ZoneId.of("UTC"))
                val expected = engine.page(events, query)
                val page = repository.changePage(kinds.filterTo(HashSet()) { category.accepts(it) }, offset, 50)
                assertEquals("$category $offset", expected.total(), page.total)
                assertEquals(
                    "$category $offset",
                    expected.sections().flatMap { it.events() }.map { it.id() },
                    page.events.map { it.id() },
                )
            }
        }
    }

    @Test
    fun losIconosSonRealesYSeGuardanUnaSolaVez() {
        val icons = AppIcons(context)
        val system = "com.android.settings"
        val first = icons.uris(listOf(system, context.packageName, "no.existe.nada", "../../databases/phonelog", ""))
        assertEquals(setOf(system, context.packageName), first.keys)
        val file = File(requireNotNull(Uri.parse(first.getValue(system)).path))
        val bitmap = BitmapFactory.decodeFile(file.path)
        assertNotNull(bitmap)
        assertEquals(144, bitmap.width)
        val written = file.lastModified()

        val started = System.nanoTime()
        assertEquals(first, icons.uris(listOf(system, context.packageName)))
        Log.i("PhonelogBench", "2 iconos en caché: ${(System.nanoTime() - started) / 1_000} µs · ${file.length()} bytes")
        assertEquals("no se vuelve a dibujar", written, file.lastModified())

        // Un icono de una versión anterior se retira al dibujar el nuevo.
        val stale = File(file.parentFile, "$system-1-1.webp").apply { writeText("viejo") }
        file.delete()
        icons.uris(listOf(system))
        assertTrue(file.exists())
        assertFalse(stale.exists())
    }

    @Test
    fun unExperimentoSeCreaSePausaSeTerminaYSeBorra() {
        val registry = CapabilityRegistry.of(listOf(Capability.of(CapabilityId.USAGE_ACCESS, CapabilityState.AVAILABLE, null, 33)))
        repeat(3) { day ->
            repository.save(
                StoreFixtures.snapshot("e$day", Instant.now().minusSeconds((3 - day) * 86_400L), usedApps = 2),
                registry, CaptureStatus.COMPLETE,
            )
        }
        val app = repository.listRecent(1).single().apps().first().packageName()
        val store = ExperimentStore(repository, preferences)
        val id = store.create(app, "  Menos tiempo  ", "USAGE").getJSONObject(0).run {
            assertEquals("Menos tiempo", getString("title"))
            assertEquals("running", getString("status"))
            assertEquals("INSUFFICIENT", getJSONObject("result").getString("verdict"))
            getString("id")
        }
        fun status(action: String, title: String? = null) = store.update(id, action, title).getJSONObject(0)
        assertEquals("Otro nombre", status("rename", "Otro nombre").getString("title"))
        assertEquals("paused", status("pause").getString("status"))
        rejected { store.update(id, "pause", null) }
        assertEquals("running", status("resume").getString("status"))
        // Otra instancia lo lee del disco: sobrevive a cerrar la app.
        assertEquals(1, ExperimentStore(repository, CapturePreferences(context)).list().length())
        assertEquals("finished", status("finish").getString("status"))
        rejected { store.update(id, "resume", null) }
        rejected { store.create("no.esta.instalada", "x", "USAGE") }
        rejected { store.create(app, "", "USAGE") }
        rejected { store.create(app, "x", "BATERIA") }
        assertEquals(0, store.update(id, "remove", null).length())
    }

    @Test
    fun elGuardianAnalizaElTelefonoYComparaConLaVezAnterior() {
        val guardian = SecurityGuardian(context, repository, preferences)
        var started = System.nanoTime()
        val first = guardian.scan()
        val firstMillis = (System.nanoTime() - started) / 1_000_000
        val apps = first.getJSONArray("apps")
        assertTrue(apps.length() > 20)
        assertEquals("el primer análisis es la referencia, no una noticia", 0, first.getJSONArray("history").length())
        val priority = (0 until apps.length()).map(apps::getJSONObject).filter { it.getString("level") == "Revisión prioritaria" }
        for (app in priority) {
            assertTrue("toda señal se explica y se puede revisar", app.getJSONArray("evidence").length() > 0)
            assertFalse("una app de fábrica no alarma: ${app.getString("packageName")}", app.getBoolean("system"))
        }

        started = System.nanoTime()
        val second = guardian.scan()
        Log.i(
            "PhonelogBench",
            "guardian: ${apps.length()} apps | primero=${firstMillis}ms segundo=${(System.nanoTime() - started) / 1_000_000}ms | " +
                "prioritarias=${priority.size} | sin leer=${first.getJSONArray("failures").length()}",
        )
        assertEquals("sin cambios no hay novedades", 0, second.getJSONArray("raised").length())
        assertNotNull(guardian.lastScan())

        // Se falsea la referencia: a esta app le «faltaba» un permiso que hoy sí tiene.
        val state = JSONObject(preferences.extension("security"))
        val packages = state.getJSONObject("packages")
        val target = packages.keys().asSequence().firstOrNull { key ->
            val granted = packages.getJSONObject(key).getJSONArray("granted")
            (0 until granted.length()).any { granted.getString(it) == "android.permission.CAMERA" }
        } ?: return
        val granted = packages.getJSONObject(target).getJSONArray("granted")
        (granted.length() - 1 downTo 0).forEach { if (granted.getString(it) == "android.permission.CAMERA") granted.remove(it) }
        preferences.saveExtension("security", state.toString())
        val history = guardian.scan().getJSONArray("history")
        assertTrue((0 until history.length()).any {
            history.getJSONObject(it).getString("packageName") == target && history.getJSONObject(it).getString("detail").contains("CAMERA")
        })
    }

    private fun rejected(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        fail("debía rechazarse")
    }
}
