package com.phonelogapp.collector.store

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelogapp.collector.store.StoreFixtures.registry
import com.phonelogapp.collector.store.StoreFixtures.snapshot
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * El almacén contra SQLite de Android de verdad.
 *
 * Lo que estas pruebas cubren y la JVM no puede: el esquema real, el `ON DELETE CASCADE`
 * (que Android desactiva por defecto), la vista `app` que mantiene el contrato de lectura
 * de v1, y que una captura guardada se reconstruye **idéntica** al volver a leerla.
 *
 * Cada prueba usa su propia base y la borra al terminar: el historial del teléfono no se
 * toca.
 */
@RunWith(AndroidJUnit4::class)
class SnapshotRepositoryTest {

    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var repository: SnapshotRepository

    private val start: Instant = Instant.parse("2026-11-19T09:00:00Z")

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = StoreFixtures.uniqueDatabaseName("repo")
        repository = SnapshotRepository(context, databaseName)
    }

    @After
    fun tearDown() {
        repository.close()
        StoreFixtures.deleteDatabase(context, databaseName)
    }

    @Test
    fun guardarYLeerDevuelveLaMismaCaptura() {
        val original = snapshot("snp_1", start, appCount = 5, usedApps = 2)
        repository.save(original, registry(), CaptureStatus.COMPLETE, emptyList())

        val stored = repository.list()
        assertEquals(1, stored.size)
        val read = stored.first()

        assertEquals(original.id(), read.id())
        assertEquals(original.capturedAt(), read.capturedAt())
        assertEquals(original.apps().size, read.apps().size)
        assertEquals(
            original.device().storage()?.freeBytes(),
            read.device().storage()?.freeBytes(),
        )

        // Campo a campo en una aplicación con uso: es donde más fácil se pierde un dato.
        val before = original.apps().first { it.foregroundMillis() != null }
        val after = read.apps().first { it.packageName() == before.packageName() }
        assertEquals(before.label(), after.label())
        assertEquals(before.versionName(), after.versionName())
        assertEquals(before.versionCode(), after.versionCode())
        assertEquals(before.storageBytes(), after.storageBytes())
        assertEquals(before.foregroundMillis(), after.foregroundMillis())
        assertEquals(before.lastTimeUsed(), after.lastTimeUsed())
    }

    @Test
    fun unCampoNoObservableSigueSiendoNuloAlVolverALeerlo() {
        // La regla de oro del producto: `null` es «no observable», nunca cero. Si el
        // almacén lo convirtiera en 0, el motor de cambios inventaría un cambio.
        repository.save(
            snapshot("snp_1", start, appCount = 3, usedApps = 0),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        val app = repository.list().first().apps().first()
        assertNull("el uso sin permiso debe seguir siendo nulo", app.foregroundMillis())
        assertNull(app.lastTimeUsed())
    }

    @Test
    fun aplicacionesQueNoCambianCompartenUnaSolaFilaDeDatos() {
        // El ahorro de v2, medido donde se produce: tres capturas en las que solo cambia
        // una aplicación no deben escribir tres inventarios completos.
        val appCount = 50
        repeat(3) { index ->
            repository.save(
                snapshot(
                    "snp_$index",
                    start.plus(index.toLong(), ChronoUnit.HOURS),
                    appCount = appCount,
                    usedApps = 1,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        val states = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")
        val links = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}")

        // 49 aplicaciones iguales en las tres capturas + 1 que cambia en cada una = 52.
        // En v1 habrían sido 150 filas con todos sus campos.
        assertEquals(52, states)
        assertEquals(150, links)
        assertTrue("los estados deben ser muchos menos que los enlaces", states < links / 2)
    }

    @Test
    fun cuandoTodoCambiaNoSeDeduplicaNada() {
        // El contrapunto de la prueba anterior: si de verdad cambió todo, v2 no puede
        // ahorrar, y pretender lo contrario sería perder datos.
        repeat(3) { index ->
            repository.save(
                snapshot(
                    "snp_$index",
                    start.plus(index.toLong(), ChronoUnit.HOURS),
                    appCount = 10,
                    storageShift = index * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        assertEquals(30, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}"))
    }

    @Test
    fun laVistaAppMantieneElContratoDeLecturaDeV1() {
        repository.save(
            snapshot("snp_1", start, appCount = 4, usedApps = 1),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        // Exactamente la consulta que usaban las pantallas en v1, contra la vista.
        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery(
                "SELECT snapshot_id, package_name, label, storage_bytes, foreground_millis " +
                    "FROM ${SnapshotDatabase.TABLE_APP} WHERE snapshot_id = ?",
                arrayOf("snp_1"),
            ).use { cursor ->
                assertEquals(4, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("snp_1", cursor.getString(0))
                assertNotNull(cursor.getString(2))
            }
        }
    }

    @Test
    fun laCacheDeEtiquetasSigueFuncionandoSobreElEsquemaNuevo() {
        // `knownLabels()` es la optimización que bajó la captura de 11,6 s a 4,0 s en el
        // teléfono. Si v2 la rompiera, el coste volvería sin que nadie lo notara.
        repository.save(
            snapshot("snp_1", start, appCount = 6),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        val labels = repository.knownLabels()
        assertEquals(6, labels.size)
        val (versionCode, label) = labels.getValue("com.example.app3")
        assertEquals(3L, versionCode)
        assertEquals("App 3", label)
    }

    @Test
    fun reescribirUnaCapturaConMenosAplicacionesNoDejaRestos() {
        repository.save(
            snapshot("snp_1", start, appCount = 10),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )
        // La misma captura observada de nuevo con menos aplicaciones visibles: las que ya
        // no están no pueden sobrevivir, o el inventario mentiría.
        repository.save(
            snapshot("snp_1", start, appCount = 4),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        assertEquals(1, repository.count())
        assertEquals(4, repository.list().first().apps().size)
        assertEquals(4, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}"))
    }

    @Test
    fun borrarUnaCapturaArrastraSusEnlacesPeroNoLosDeOtras() {
        repository.save(
            snapshot("snp_1", start, appCount = 5),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )
        repository.save(
            snapshot("snp_2", start.plus(1, ChronoUnit.DAYS), appCount = 5),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        SnapshotDatabase(context, databaseName).writableDatabase.use { db ->
            db.delete(SnapshotDatabase.TABLE_SNAPSHOT, "id = ?", arrayOf("snp_1"))
        }

        // El cascade tiene que haber limpiado los enlaces de la captura borrada.
        assertEquals(
            0,
            countOf(
                "SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP} " +
                    "WHERE snapshot_id = 'snp_1'",
            ),
        )
        assertEquals(5, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}"))
        assertEquals(1, repository.count())
    }

    @Test
    fun laRetencionBorraLoViejoYLiberaSusEstados() {
        // Capturas repartidas a lo largo de 40 días, cada una con su propio inventario.
        repeat(5) { index ->
            repository.save(
                snapshot(
                    "snp_$index",
                    start.minus((40 - index * 10).toLong(), ChronoUnit.DAYS),
                    appCount = 20,
                    storageShift = index * 1_000_000L,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }
        assertEquals(100, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}"))

        val removed = repository.applyRetention(25, start)

        assertTrue("debería haber borrado las capturas de hace más de 25 días", removed >= 2)
        assertEquals(5 - removed, repository.count())
        // Lo que importa: los estados de las capturas borradas no se quedan ocupando sitio.
        val remaining = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")
        assertEquals((5 - removed) * 20, remaining)
    }

    @Test
    fun laRetencionNoBorraNadaCuandoTodoEstaDentroDelPlazo() {
        repository.save(
            snapshot("snp_1", start, appCount = 5),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        assertEquals(0, repository.applyRetention(30, start))
        assertEquals(1, repository.count())
        assertEquals(5, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}"))
    }

    @Test
    fun elHistorialSobreviveACerrarYReabrirLaBase() {
        repository.save(
            snapshot("snp_1", start, appCount = 7, usedApps = 2),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )
        repository.close()

        // Equivalente a que el proceso muera y la app vuelva a abrirse.
        val reopened = SnapshotRepository(context, databaseName)
        try {
            assertEquals(1, reopened.count())
            assertEquals(7, reopened.list().first().apps().size)
        } finally {
            reopened.close()
        }
        repository = SnapshotRepository(context, databaseName)
    }

    @Test
    fun borrarTodoDejaLaBaseVaciaSinEstadosHuerfanos() {
        repeat(3) { index ->
            repository.save(
                snapshot("snp_$index", start.plus(index.toLong(), ChronoUnit.HOURS), appCount = 8),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        repository.deleteAll()

        assertEquals(0, repository.count())
        assertEquals(0, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}"))
        assertEquals(0, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}"))
    }

    @Test
    fun listRecentDevuelveSoloLasUltimasCapturasEnOrdenCronologico() {
        // La alternativa acotada a `list()`, que con historiales largos llegó a provocar
        // que el sistema matara el proceso por memoria.
        repeat(10) { index ->
            repository.save(
                snapshot("snp_$index", start.plus(index.toLong(), ChronoUnit.HOURS), appCount = 4),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        val recent = repository.listRecent(3)

        assertEquals(3, recent.size)
        // Las tres últimas, pero devueltas de la más antigua a la más reciente, igual que
        // `list()`, para que quien las consuma no tenga que distinguir.
        assertEquals("snp_7", recent.first().id())
        assertEquals("snp_9", recent.last().id())
        assertEquals(4, recent.first().apps().size)
    }

    @Test
    fun listRecentToleraLimitesImposibles() {
        repository.save(
            snapshot("snp_1", start, appCount = 2),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        assertTrue(repository.listRecent(0).isEmpty())
        assertTrue(repository.listRecent(-5).isEmpty())
        // Pedir más de las que hay devuelve las que hay, no falla.
        assertEquals(1, repository.listRecent(100).size)
    }

    @Test
    fun lasCabecerasTraenLoNecesarioSinCargarLasAplicaciones() {
        // La proyección ligera: lo que debería usarse al abrir la app en vez de `list()`.
        repeat(4) { index ->
            repository.save(
                snapshot(
                    "snp_$index",
                    start.plus(index.toLong(), ChronoUnit.HOURS),
                    appCount = 12,
                    freeBytes = 20_000_000_000L + index,
                ),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        val summaries = repository.listSummaries()

        assertEquals(4, summaries.size)
        // Orden cronológico, igual que `list()`.
        assertEquals("snp_0", summaries.first().id)
        assertEquals("snp_3", summaries.last().id)

        val last = summaries.last()
        assertEquals(20_000_000_000L + 3, last.storageFreeBytes)
        assertEquals(53, last.batteryLevel)
        assertEquals(true, last.batteryCharging)
        // El número de aplicaciones viaja sin cargarlas: es lo que permite enseñar
        // «12 aplicaciones» sin reconstruir doce objetos por captura.
        assertEquals(12, last.appCount)
    }

    @Test
    fun lasAplicacionesSeCarganSoloDeLaCapturaQueSePide() {
        repository.save(
            snapshot("snp_1", start, appCount = 5, usedApps = 2),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )
        repository.save(
            snapshot("snp_2", start.plus(1, ChronoUnit.HOURS), appCount = 9),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        assertEquals(5, repository.appsOf("snp_1").size)
        assertEquals(9, repository.appsOf("snp_2").size)
        assertTrue(repository.appsOf("no-existe").isEmpty())

        // Y lo que devuelve es idéntico a lo que daría la captura reconstruida entera.
        val fromFullLoad = repository.list().first { it.id() == "snp_1" }.apps()
        val onDemand = repository.appsOf("snp_1")
        assertEquals(
            fromFullLoad.map { it.packageName() }.sorted(),
            onDemand.map { it.packageName() }.sorted(),
        )
        val used = onDemand.first { it.foregroundMillis() != null }
        val same = fromFullLoad.first { it.packageName() == used.packageName() }
        assertEquals(same.foregroundMillis(), used.foregroundMillis())
        assertEquals(same.storageBytes(), used.storageBytes())
    }

    @Test
    fun laPaginacionRecorreElHistorialPorTramos() {
        repeat(10) { index ->
            repository.save(
                snapshot("snp_$index", start.plus(index.toLong(), ChronoUnit.HOURS), appCount = 3),
                registry(),
                CaptureStatus.COMPLETE,
                emptyList(),
            )
        }

        // La primera página son las más recientes.
        val first = repository.listPage(offset = 0, limit = 4)
        assertEquals(4, first.size)
        assertEquals("snp_9", first.last().id())

        val second = repository.listPage(offset = 4, limit = 4)
        assertEquals(4, second.size)
        assertEquals("snp_5", second.last().id())

        // Recorriendo todas las páginas se ve el historial entero y sin repetir.
        val all = (0 until 3).flatMap { repository.listPage(it * 4, 4) }.map { it.id() }
        assertEquals(10, all.toSet().size)

        assertTrue(repository.listPage(0, 0).isEmpty())
        assertTrue(repository.listPage(99, 4).isEmpty())
    }

    @Test
    fun laHuellaDeKotlinCoincideConLaDeSql() {
        // Si divergieran, los estados migrados desde v1 y los de las capturas nuevas no se
        // reconocerían como iguales: nada fallaría, pero el ahorro desaparecería en
        // silencio. Por eso se comparan sobre la misma fila.
        repository.save(
            snapshot("snp_1", start, appCount = 3, usedApps = 1),
            registry(),
            CaptureStatus.COMPLETE,
            emptyList(),
        )

        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery(
                """
                SELECT fingerprint, ${SnapshotDatabase.FINGERPRINT_SQL}
                FROM ${SnapshotDatabase.TABLE_APP_STATE}
                """.trimIndent(),
                null,
            ).use { cursor ->
                assertTrue(cursor.count > 0)
                while (cursor.moveToNext()) {
                    assertEquals(
                        "la huella escrita por Kotlin y la calculada en SQL deben coincidir",
                        cursor.getString(0),
                        cursor.getString(1),
                    )
                }
            }
        }
    }

    private fun countOf(sql: String): Int =
        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery(sql, null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }
}
