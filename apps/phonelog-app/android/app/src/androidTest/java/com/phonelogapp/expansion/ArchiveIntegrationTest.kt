package com.phonelogapp.expansion

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelog.core.archive.ArchiveException
import com.phonelog.core.archive.ArchiveException.Reason
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState
import com.phonelog.core.diff.ChangeEvent
import com.phonelog.core.diff.ChangeKind
import com.phonelog.core.diff.MetaEntry
import com.phonelog.core.diff.ObservationWindow
import com.phonelog.core.diff.TimeBucket
import com.phonelog.core.export.Exporter
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.BatteryInfo
import com.phonelog.core.model.Capabilities
import com.phonelog.core.model.Confidence
import com.phonelog.core.model.DeviceState
import com.phonelog.core.model.Observation
import com.phonelog.core.model.PackageVisibility
import com.phonelog.core.model.Snapshot
import com.phonelog.core.model.StorageInfo
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.CaptureStatus
import com.phonelogapp.collector.store.SnapshotRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

/** Copia y restauración contra SQLite de verdad, con archivos buenos, rotos y enormes. */
@RunWith(AndroidJUnit4::class)
class ArchiveIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferences = CapturePreferences(context)
    private val names = ArrayList<String>()
    private val stores = ArrayList<SnapshotRepository>()
    private lateinit var file: File
    private lateinit var savedExperiments: String

    @Before
    fun prepare() {
        // No en la caché: con el teléfono lleno Android la vacía a mitad de la prueba.
        file = File(context.filesDir, "archive-test-${System.nanoTime()}.phonelog")
        // Las preferencias son las de la app instalada: se dejan como estaban.
        savedExperiments = preferences.extension("experiments")
        preferences.saveExtension("experiments", "{}")
    }

    @After
    fun clean() {
        preferences.saveExtension("experiments", savedExperiments)
        file.delete()
        stores.forEach { it.close() }
        names.forEach { context.deleteDatabase(it) }
    }

    private fun store(): SnapshotRepository {
        val name = "archive-test-${System.nanoTime()}.db"
        names.add(name)
        return SnapshotRepository(context, name).also(stores::add)
    }

    private fun archive(store: SnapshotRepository, step: (String, Int, Int) -> Unit = { _, _, _ -> }): LifeArchive {
        val name = "archive-staging-${System.nanoTime()}.db"
        names.add(name)
        return LifeArchive(context, store, preferences, name, step)
    }

    private fun snapshot(index: Int, model: String = "fixture", usage: Long = index * 1_000L) = Snapshot(
        "1.0", "s$index", START.plusSeconds(index * 21_600L),
        DeviceState("Test", model, "15", 35, "2026-01-01", StorageInfo(64_000_000_000L, 9_000_000_000L - index), null, BatteryInfo(50, true, 7)),
        Capabilities(true, true, PackageVisibility.FILTERED),
        listOf(
            AppEntry("com.fija", "Ñandú 🔋", "1", 1L, START, START, 1_000L, 10L, null, null, null),
            AppEntry("com.varia", "Varía", null, null, null, null, null, null, null, usage, START),
        ),
        listOf(Observation("storage", "StorageStatsManager", Confidence.ALTA, "nota")),
    )

    private val registry = CapabilityRegistry.of(
        listOf(
            Capability.of(CapabilityId.USAGE_ACCESS, CapabilityState.AVAILABLE, "comprobado", 35),
            Capability.of(CapabilityId.APP_STORAGE_STATS, CapabilityState.AVAILABLE, null, 35),
        ),
    )

    private fun fill(store: SnapshotRepository, count: Int, from: Int = 0) = store.batch { save ->
        for (index in from until from + count) {
            save(
                SnapshotRepository.StoredSnapshot(
                    snapshot(index), registry, if (index % 5 == 0) CaptureStatus.PARTIAL else CaptureStatus.COMPLETE,
                    if (index % 5 == 0) listOf("apps[].storageBytes: fallo") else emptyList(),
                ),
            )
        }
    }

    private fun change(id: String) = ChangeEvent.builder(ChangeKind.APP_UPDATED, START.plusSeconds(60), TimeBucket.ANTES)
        .id(id).title("Ñandú").delta("v1 → v2").magnitude(2).sub("sub").confidence(Confidence.ALTA).source("test")
        .meta(listOf(MetaEntry("k", "v"))).packageName("com.fija").window(ObservationWindow(START, START.plusSeconds(60))).build()

    private fun export(store: SnapshotRepository, password: String? = null) =
        archive(store).export(password?.toCharArray(), file::outputStream, file::inputStream)

    private fun sorted(store: SnapshotRepository) = store.list().map { it.id() to it.apps().toSet() to it.device() to it.capabilities() }

    private fun rejected(reason: Reason, password: String? = null, target: SnapshotRepository = store()) {
        val before = sorted(target)
        try {
            archive(target).preview(file.inputStream(), password?.toCharArray())
            fail("debía rechazarse: $reason")
        } catch (error: ArchiveException) {
            assertEquals(reason, error.reason())
        }
        assertEquals(before, sorted(target))
    }

    @Test
    fun todoLoGuardadoSobreviveAlViaje() {
        val origin = store()
        fill(origin, 90)
        origin.saveChanges(listOf(change("c1"), change("c2")), START)
        preferences.saveExtension(
            "experiments",
            """{"items":[{"id":"e1","title":"Menos uso","packageName":"com.varia","metric":"USAGE","startedAt":"2026-01-05T00:00:00Z","pauses":[{"from":"2026-01-06T00:00:00Z"}]}]}""",
        )
        for (password in listOf(null, "una clave larga")) {
            val done = export(origin, password)
            assertEquals(90, done.snapshots)
            assertEquals(2, done.changes)
            assertEquals(1, done.experiments)

            preferences.saveExtension("experiments", "{}")
            val target = store()
            val life = archive(target)
            val preview = life.preview(file.inputStream(), password?.toCharArray())
            assertEquals(90, preview.plan.toAdd)
            assertEquals(password != null, preview.encrypted)
            assertEquals("la vista previa no toca el historial", 0, target.count())

            assertEquals(LifeArchive.Restored(90, 1), life.restore(preview.token))
            assertEquals(sorted(origin), sorted(target))
            assertEquals(origin.recentChanges(10).toSet(), target.recentChanges(10).toSet())
            assertEquals(origin.capabilitiesOf("s3"), target.capabilitiesOf("s3"))
            var errors = 0
            target.forEachStored { errors += it.partialErrors.size }
            assertEquals(18, errors)
            assertTrue(preferences.extension("experiments").contains("Menos uso"))
        }
    }

    @Test
    fun repetirLaRestauracionNoDuplicaNada() {
        val origin = store()
        fill(origin, 50)
        export(origin)
        val target = store()
        fill(target, 30)
        val life = archive(target)
        val preview = life.preview(file.inputStream(), null)
        assertEquals(30, preview.plan.alreadyPresent)
        assertEquals(20, life.restore(preview.token).snapshots)
        val again = life.preview(file.inputStream(), null)
        assertEquals(0, again.plan.toAdd)
        assertEquals(0, life.restore(again.token).snapshots)
        assertEquals(50, target.count())
        assertTrue("deja una copia previa", life.backup.length() > 0)
        life.backup.delete()
    }

    @Test
    fun unConflictoCancelaTodo() {
        val origin = store()
        fill(origin, 50)
        export(origin)
        val target = store()
        target.save(snapshot(45, model = "otro teléfono"), registry, CaptureStatus.COMPLETE)
        try {
            archive(target).preview(file.inputStream(), null)
            fail("el mismo id con otro contenido no se puede combinar")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("s45"))
        }
        // Y aunque el conflicto apareciera después de la vista previa, la transacción lo para.
        try {
            target.restoreFrom(origin)
            fail("debía deshacerse")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(1, target.count())
    }

    @Test
    fun cancelarAMitadNoDejaRastro() {
        val origin = store()
        fill(origin, 120)
        val target = store()
        fill(target, 1, from = 500)
        try {
            target.restoreFrom(origin) { seen -> if (seen >= 80) throw LifeArchive.Cancelled() }
            fail("debía cancelarse")
        } catch (_: LifeArchive.Cancelled) {
        }
        assertEquals(1, target.count())

        lateinit var life: LifeArchive
        life = archive(origin) { phase, done, _ -> if (phase == "export" && done == 60) life.cancel() }
        life.arm()
        try {
            life.export(null, file::outputStream, file::inputStream)
            fail("debía cancelarse")
        } catch (_: LifeArchive.Cancelled) {
        }
        rejected(Reason.CORRUPT)
    }

    @Test
    fun archivosDanadosSeRechazanEnteros() {
        val origin = store()
        fill(origin, 60)
        export(origin, "clave correcta")
        rejected(Reason.PASSWORD_REQUIRED)
        rejected(Reason.WRONG_PASSWORD, "otra clave")

        export(origin)
        val good = file.readBytes()
        file.writeBytes(good.copyOf(good.size - 1))
        rejected(Reason.CORRUPT)
        file.writeBytes(good.copyOf(good.size / 2))
        rejected(Reason.CORRUPT)
        file.writeBytes(good.clone().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x55).toByte() })
        rejected(Reason.CORRUPT)
        file.writeText("esto es una foto")
        rejected(Reason.NOT_AN_ARCHIVE)
        file.writeBytes(ByteArray(0))
        rejected(Reason.NOT_AN_ARCHIVE)
    }

    @Test
    fun unArchivoIntegroPeroAbsurdoTambienSeRechaza() {
        val meta = """{"t":"meta","schema":"1.0","snapshots":1}"""
        val app = """{"t":"a","i":1,"p":"com.a"}"""
        fun snap(apps: String, id: String = "x", at: String = "1767225600000") =
            """{"t":"s","id":"$id","at":$at,"schema":"1.0","status":"COMPLETE","caps":[],"obs":[],"apps":$apps}"""
        val cases = listOf(
            listOf(snap("[]")), // sin cabecera
            listOf(meta, snap("[7]")), // estado que no existe
            listOf(meta, app, snap("[1,1]")), // la misma app dos veces
            listOf(meta, app, snap("[1]"), snap("[1]")), // la misma captura dos veces
            listOf(meta, app, app), // el mismo estado dos veces
            listOf(meta, """{"t":"a","i":1,"p":"../../etc"}"""),
            listOf(meta, snap("[]", at = "99999999999999999")),
            listOf(meta, """{"t":"a","i":1,"p":"com.a","sb":-5}"""),
            listOf(meta, "[".repeat(60) + "]".repeat(60)),
            listOf(meta, """{"t":"nuevo"}"""),
            listOf(meta, "no es json"),
        )
        for (records in cases) {
            com.phonelog.core.archive.ArchiveWriter(file.outputStream(), null).use { writer ->
                records.forEach(writer::write)
                writer.finish()
            }
            rejected(Reason.CORRUPT)
        }
    }

    @Test
    fun losArchivosDeLaPrimeraVersionSeSiguenAbriendo() {
        val original = snapshot(3)
        file.writeText(ArchiveCodec.wrap(Exporter.toJson(listOf(original), listOf(change("c")), START)))
        val target = store()
        val life = archive(target)
        val preview = life.preview(file.inputStream(), null)
        assertTrue(preview.legacy)
        assertEquals(1, life.restore(preview.token).snapshots)
        assertEquals(original.apps().toSet(), target.list().single().apps().toSet())
        assertEquals(original.capabilities(), target.list().single().capabilities())

        val damaged = JSONObject(file.readText()).put("sha256", "00").toString()
        file.writeText(damaged)
        try {
            archive(store()).preview(file.inputStream(), null)
            fail("huella distinta")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun laVistaPreviaCaducaYNoSeRestauraOtraCosa() {
        val origin = store()
        fill(origin, 5)
        export(origin)
        val life = archive(store())
        life.preview(file.inputStream(), null)
        try {
            life.restore("otra huella")
            fail("token ajeno")
        } catch (_: IllegalArgumentException) {
        }
        life.discard()
        try {
            life.restore("x")
            fail("sin vista previa")
        } catch (_: IllegalArgumentException) {
        }
        assertFalse(context.databaseList().any { it.startsWith("archive-staging") })
    }

    @Test
    fun losExperimentosInvalidosNoEntran() {
        preferences.saveExtension(
            "experiments",
            JSONObject().put("items", JSONArray().put(JSONObject().put("id", "e").put("title", "t").put("packageName", "com.a").put("startedAt", "ayer"))).toString(),
        )
        val origin = store()
        fill(origin, 1)
        export(origin)
        rejected(Reason.CORRUPT)
    }

    /** Un año con 255 apps: el tamaño que el formato anterior no podía ni exportar. */
    @Test
    fun unAnoEnteroCabeYSeRestaura() {
        val origin = store()
        val apps = 255
        val count = 1_460
        val fixed = (0 until apps).map { AppEntry("com.app$it", "Aplicación $it", "1.$it", it.toLong(), START, START, it * 1_000_000L, it * 1_000L, 500L, null, null) }
        origin.batch { save ->
            repeat(count) { index ->
                val list = fixed.mapIndexed { i, app ->
                    if (i >= 37) app else AppEntry(app.packageName(), app.label(), app.versionName(), app.versionCode(), START, START, app.storageBytes() + index * 4_096L, app.dataBytes(), 500L, (index * 37L + i) * 1_000, START.plusSeconds(index * 60L))
                }
                val base = snapshot(index)
                save(SnapshotRepository.StoredSnapshot(Snapshot("1.0", base.id(), base.capturedAt(), base.device(), base.capabilities(), list, base.observations()), registry, CaptureStatus.COMPLETE, emptyList()))
            }
        }
        var started = System.nanoTime()
        fun lap() = ((System.nanoTime() - started) / 1_000_000).also { started = System.nanoTime() }
        val runtime = Runtime.getRuntime()
        var peak = 0L
        val watch = { _: String, _: Int, _: Int -> peak = maxOf(peak, runtime.totalMemory() - runtime.freeMemory()) }
        val source = archive(origin, watch)
        lap()
        source.export("clave del año".toCharArray(), file::outputStream, file::inputStream)
        val exportMillis = lap()
        val target = store()
        val life = archive(target, watch)
        val preview = life.preview(file.inputStream(), "clave del año".toCharArray())
        val previewMillis = lap()
        assertEquals(count, life.restore(preview.token).snapshots)
        val restoreMillis = lap()
        assertEquals(count, target.count())
        assertEquals(origin.listRecent(1).single().apps().toSet(), target.listRecent(1).single().apps().toSet())
        Log.i(
            "PhonelogBench",
            "archivo de un año cifrado | $count capturas · $apps apps | ${file.length() / 1024} KB | " +
                "exportar+verificar=${exportMillis}ms leer+comprobar=${previewMillis}ms restaurar=${restoreMillis}ms | " +
                "pico de memoria=${peak / 1024 / 1024} MB de ${runtime.maxMemory() / 1024 / 1024} MB",
        )
    }

    private companion object {
        val START: Instant = Instant.parse("2025-11-18T18:00:00Z")
    }
}
