package com.phonelogapp.collector.store

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelogapp.collector.store.StoreFixtures.registry
import com.phonelogapp.collector.store.StoreFixtures.snapshot
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Qué pasa con un historial de verdad: 30, 90 y 365 días.
 *
 * Hasta ahora el almacén solo se había visto con seis capturas de un día. Estas pruebas
 * fabrican historiales sintéticos **en una base aparte** —el historial real del teléfono
 * no se toca— y miden lo que importa cuando la app lleva meses instalada: cuánto ocupa,
 * cuánto tarda en listar y en reconstruir, y si la retención libera espacio de verdad.
 *
 * Los números se escriben en `Log.i` con la etiqueta `PhonelogBench`, para poder leerlos
 * con `adb logcat -s PhonelogBench:I`.
 *
 * Los umbrales son holgados a propósito: esto no es una prueba de velocidad del
 * dispositivo, es una red para detectar que algo se ha vuelto cuadrático.
 */
@RunWith(AndroidJUnit4::class)
class HistoryScaleBenchmarkTest {

    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var repository: SnapshotRepository

    /** Lo que el teléfono real tiene: 255 aplicaciones visibles. */
    private val appCount = 255

    /** Las que de verdad cambian entre dos capturas: en el A14 fueron 2 de 255. */
    private val changingApps = 3

    private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = StoreFixtures.uniqueDatabaseName("bench")
        repository = SnapshotRepository(context, databaseName)
    }

    @After
    fun tearDown() {
        repository.close()
        StoreFixtures.deleteDatabase(context, databaseName)
    }

    /**
     * Cuánto cuesta abrir la aplicación con cada estrategia.
     *
     * Es la medición que justifica el cambio: `list()` reconstruye el historial entero
     * (91.800 objetos con 90 días) y la vía ligera lee cabeceras y pide las aplicaciones
     * solo de la captura que se mira. La segunda es la que debería usar el arranque.
     */
    @Test
    fun abrirLaAppConCabecerasEsMuchoMasBaratoQueReconstruirTodo() {
        val days = 90
        repeat(days * 4) { index ->
            repository.save(
                snapshot(
                    StoreFixtures.realisticId(index),
                    start.plus(index.toLong() * 6, ChronoUnit.HOURS),
                    appCount = appCount,
                    usedApps = changingApps,
                    storageShift = (index / 40) * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        // Lo que de verdad necesita el arranque: todas las cabeceras y las aplicaciones de
        // la captura más reciente, que es la única que se enseña al abrir.
        var summaries = 0
        var apps = 0
        val lightMillis = measure {
            val heads = repository.listSummaries()
            summaries = heads.size
            apps = repository.appsOf(heads.last().id).size
        }
        val recentMillis = measure { repository.listRecent(2) }
        val pageMillis = measure { repository.listPage(0, 20) }

        Log.i(
            TAG,
            "arranque con $days días · ${days * 4} capturas | " +
                "cabeceras+apps=${lightMillis}ms ($summaries cabeceras, $apps apps) · " +
                "listRecent(2)=${recentMillis}ms · listPage(0,20)=${pageMillis}ms · " +
                "list() en v2 sobre un Galaxy A14 = 7499ms",
        )

        assertEquals(days * 4, summaries)
        assertEquals(appCount, apps)
        // `list()` tardó 7,5 s en este mismo dispositivo con este mismo historial. La vía
        // ligera tiene que estar en otro orden de magnitud, no ser un poco mejor.
        assertTrue("la vía ligera tardó ${lightMillis}ms", lightMillis < 1_500)
        assertTrue("listRecent(2) tardó ${recentMillis}ms", recentMillis < 1_000)
    }

    @Test
    fun treintaDias() = runScale(days = 30)

    @Test
    fun noventaDias() = runScale(days = 90)

    /**
     * Un año entero: 1.460 capturas, 372.300 enlaces.
     *
     * Con el esquema v2 y `list()` sin compartir, esta prueba mataba el proceso de
     * instrumentación. Ahora mide todo lo que la app ejecuta de verdad con ese historial.
     */
    @Test
    fun unAnoCompleto() = runLong(365)

    /** Tres años: 4.380 capturas y más de un millón de enlaces. */
    @Test
    fun tresAnos() = runLong(3 * 365)

    private fun runLong(days: Int) {
        val writeMillis = fill(days)
        val bytes = context.getDatabasePath(databaseName).length()

        val summariesMillis = measure { assertEquals(days * 4, repository.listSummaries().size) }
        val latest = repository.listSummaries().last().id
        val appsMillis = measure { assertEquals(appCount, repository.appsOf(latest).size) }
        val diffWindowMillis = measure { repository.listRecent(8) }
        val appMillis = measure { assertEquals(days * 4, repository.appHistory("com.example.app1", days * 4).size) }

        var history = emptyList<com.phonelog.core.model.Snapshot>()
        val heapBefore = usedHeap()
        val listMillis = measure { history = repository.list() }
        val listHeap = usedHeap() - heapBefore
        assertEquals(days * 4, history.size)

        val last = history.last().capturedAt()
        val insightsMillis = measure {
            val window = repository.listForInsights()
            assertEquals(
                "leer solo la ventana da lo mismo que leerlo todo",
                com.phonelog.core.insight.InsightsEngine().analyze(history, last),
                com.phonelog.core.insight.InsightsEngine().analyze(window, last),
            )
        }
        val compareMillis = measure {
            val range = repository.listForComparison(start, last)
            com.phonelog.core.compare.ComparisonEngine().compare(range, start, last)
        }
        val reportMillis = measure {
            com.phonelog.core.expansion.HistoryAnalysis().analyze(
                history, emptyList(), LongArray(0), java.time.ZoneOffset.UTC, last,
            )
        }
        history = emptyList()

        var walked = 0
        val walkBefore = usedHeap()
        var walkPeak = 0L
        val walkMillis = measure {
            repository.forEachSnapshot {
                walked += 1
                if (walked % 400 == 0) walkPeak = maxOf(walkPeak, usedHeap() - walkBefore)
            }
        }
        assertEquals(days * 4, walked)

        Log.i(
            TAG,
            "$days días · ${days * 4} capturas | ${bytes / 1024} KB | escribir=${writeMillis}ms | " +
                "cabeceras=${summariesMillis}ms apps=${appsMillis}ms ventanaDiff=${diffWindowMillis}ms " +
                "serieApp=${appMillis}ms | list()=${listMillis}ms (${listHeap / 1024} KB vivos) " +
                "insights=${insightsMillis}ms comparar=${compareMillis}ms informe=${reportMillis}ms | " +
                "recorrido=${walkMillis}ms (${walkPeak / 1024} KB)",
        )
        // Lo que se ejecuta al abrir la app.
        assertTrue("cabeceras de $days días: ${summariesMillis}ms", summariesMillis < 1_500)
        assertTrue("apps de una captura: ${appsMillis}ms", appsMillis < 500)
    }

    /**
     * Antes y después, en el mismo teléfono y con los mismos datos: reconstruir una
     * `AppEntry` por aplicación y captura, como hacía `list()`, frente a compartir estados.
     */
    @Test
    fun compartirEstadosFrenteAReconstruirCadaFila() {
        val days = 30
        fill(days)
        var rows: List<Any>? = null
        val oldBefore = usedHeap()
        val oldMillis = measure { rows = rebuildEveryRow() }
        val oldHeap = usedHeap() - oldBefore
        assertEquals(days * 4 * appCount, rows!!.size)
        rows = null

        var history: List<Any>? = null
        val newBefore = usedHeap()
        val newMillis = measure { history = repository.list() }
        val newHeap = usedHeap() - newBefore
        assertEquals(days * 4, history!!.size)

        Log.i(
            TAG,
            "$days días | una fila por app: ${oldMillis}ms ${oldHeap / 1024} KB · " +
                "estados compartidos: ${newMillis}ms ${newHeap / 1024} KB",
        )
        assertTrue("memoria $newHeap frente a $oldHeap", newHeap < oldHeap / 2)
    }

    private fun rebuildEveryRow(): List<Any> {
        val rows = ArrayList<Any>()
        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery("SELECT * FROM ${SnapshotDatabase.TABLE_APP}", null).use { cursor ->
                fun long(name: String) = cursor.getColumnIndexOrThrow(name)
                    .let { if (cursor.isNull(it)) null else cursor.getLong(it) }
                fun text(name: String) = cursor.getString(cursor.getColumnIndexOrThrow(name))
                while (cursor.moveToNext()) {
                    rows.add(
                        text("snapshot_id") to com.phonelog.core.model.AppEntry(
                            text("package_name"), text("label"), text("version_name"),
                            long("version_code"),
                            long("first_install_time")?.let(Instant::ofEpochMilli),
                            long("last_update_time")?.let(Instant::ofEpochMilli),
                            long("storage_bytes"), long("data_bytes"), long("cache_bytes"),
                            long("foreground_millis"),
                            long("last_time_used")?.let(Instant::ofEpochMilli),
                        ),
                    )
                }
            }
        }
        return rows
    }

    private fun usedHeap(): Long {
        val runtime = Runtime.getRuntime()
        repeat(2) {
            runtime.gc()
            Thread.sleep(60)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private fun fill(days: Int): Long = measure {
        repeat(days * 4) { index ->
            repository.save(
                snapshot(
                    StoreFixtures.realisticId(index),
                    start.plus(index.toLong() * 6, ChronoUnit.HOURS),
                    appCount = appCount,
                    usedApps = changingApps,
                    storageShift = (index / 40) * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }
    }

    @Test
    fun elCrecimientoEsLinealEntreTreintaYNoventaDias() {
        val thirty = fillAndMeasure(days = 30)
        repository.deleteAll()
        val ninety = fillAndMeasure(days = 90)

        val perCaptureThirty = thirty / (30.0 * 4)
        val perCaptureNinety = ninety / (90.0 * 4)
        val ratio = perCaptureNinety / perCaptureThirty

        Log.i(
            TAG,
            "linealidad | 30d=${thirty / 1024} KB (${"%.0f".format(perCaptureThirty)} B/captura) · " +
                "90d=${ninety / 1024} KB (${"%.0f".format(perCaptureNinety)} B/captura) · " +
                "razón=${"%.2f".format(ratio)} · proyección 1 año=" +
                "${"%.1f".format(perCaptureNinety * 365 * 4 / 1024 / 1024)} MB",
        )

        // Si triplicar el historial más que triplicara el coste por captura, algo habría
        // pasado a ser cuadrático y un año sería inviable.
        assertTrue(
            "el coste por captura se disparó al crecer el historial (razón $ratio)",
            ratio < 1.5,
        )
    }

    private fun fillAndMeasure(days: Int): Long {
        repeat(days * 4) { index ->
            repository.save(
                snapshot(
                    StoreFixtures.realisticId(index),
                    start.plus(index.toLong() * 6, ChronoUnit.HOURS),
                    appCount = appCount,
                    usedApps = changingApps,
                    storageShift = (index / 40) * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }
        repository.compact()
        return context.getDatabasePath(databaseName).length()
    }

    /**
     * Rellena [days] días a cuatro capturas diarias —el intervalo por defecto— y mide.
     */
    private fun runScale(days: Int) {
        val captures = days * 4
        val writeMillis = measure {
            repeat(captures) { index ->
                repository.save(
                    snapshot(
                        StoreFixtures.realisticId(index),
                        start.plus(index.toLong() * 6, ChronoUnit.HOURS),
                        appCount = appCount,
                        usedApps = changingApps,
                        // Un cambio de tamaño cada 40 capturas, para que el historial no
                        // sea artificialmente estático.
                        storageShift = (index / 40) * 1_000_000L,
                    ),
                    registry(),
                    CaptureStatus.COMPLETE,
                    emptyList(),
                )
            }
        }

        val bytes = context.getDatabasePath(databaseName).length()
        val states = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")
        val links = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}")

        // En v1 cada captura escribía una fila completa por aplicación. Esa es la
        // referencia contra la que se mide el ahorro.
        val v1Rows = captures.toLong() * appCount
        val savedRatio = 1.0 - states.toDouble() / v1Rows

        val listMillis = measure { repository.list() }
        val lastMillis = measure { repository.lastCapturedAt() }
        val labelsMillis = measure { repository.knownLabels() }
        // El rango sí se mide siempre: es la consulta acotada, la que debería usarse con
        // historiales largos, y la que tiene que seguir siendo barata.
        val rangeMillis = measure {
            repository.listBetween(
                start.plus(days.toLong() - 2, ChronoUnit.DAYS),
                start.plus(days.toLong(), ChronoUnit.DAYS),
            )
        }

        Log.i(
            TAG,
            "$days días · $captures capturas · $appCount apps | " +
                "${bytes / 1024} KB (${"%.1f".format(bytes / 1024.0 / 1024.0)} MB) | " +
                "estados=$states enlaces=$links (v1 habría escrito $v1Rows filas, " +
                "ahorro ${"%.1f".format(savedRatio * 100)}%) | " +
                "escribir=${writeMillis}ms " +
                "list()=${listMillis}ms " +
                "lastCapturedAt()=${lastMillis}ms knownLabels()=${labelsMillis}ms " +
                "rango=${rangeMillis}ms",
        )

        assertEquals(captures, repository.count())
        assertTrue(
            "los estados deberían ser una fracción de lo que v1 escribía",
            states < v1Rows / 10,
        )
        // Estas dos son las consultas del arranque: si se vuelven lentas, la app tarda en
        // abrir con un historial largo.
        assertTrue("lastCapturedAt() tardó ${lastMillis}ms", lastMillis < 1_000)
        assertTrue("knownLabels() tardó ${labelsMillis}ms", labelsMillis < 2_000)
    }

    @Test
    fun laRetencionLiberaEspacioEnUnHistorialLargo() {
        // 30 días y no 90: con 360 capturas esta prueba tumbaba el proceso de
        // instrumentación, y 120 ya demuestran lo mismo —que los estados huérfanos se
        // recogen y el fichero encoge— sin llevarse por delante el resto de la suite.
        val captures = 30 * 4
        repeat(captures) { index ->
            repository.save(
                snapshot(
                    StoreFixtures.realisticId(index),
                    start.plus(index.toLong() * 6, ChronoUnit.HOURS),
                    appCount = appCount,
                    usedApps = changingApps,
                    storageShift = (index / 40) * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        val before = context.getDatabasePath(databaseName).length()
        val statesBefore = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")

        // Se conservan 30 días de los 90 guardados.
        val removed = repository.applyRetention(10, start.plus(30, ChronoUnit.DAYS))
        repository.compact()

        val after = context.getDatabasePath(databaseName).length()
        val statesAfter = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")

        Log.i(
            TAG,
            "retención 30→10 días | borradas=$removed capturas | " +
                "${before / 1024} KB → ${after / 1024} KB | " +
                "estados $statesBefore → $statesAfter",
        )

        assertTrue("debería haber borrado capturas", removed > 0)
        assertTrue("los estados huérfanos deben recogerse", statesAfter < statesBefore)
        assertTrue("la base debe encoger tras compactar", after < before)
        assertEquals(captures - removed, repository.count())
    }

    private fun measure(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return (System.nanoTime() - started) / 1_000_000L
    }

    private fun countOf(sql: String): Int =
        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery(sql, null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }

    private companion object {
        const val TAG = "PhonelogBench"
    }
}
