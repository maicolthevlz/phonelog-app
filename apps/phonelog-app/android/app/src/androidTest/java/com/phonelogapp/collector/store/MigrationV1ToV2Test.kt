package com.phonelogapp.collector.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La migración de v1 a v2, partiendo de **datos de v1**, no de una base nueva.
 *
 * Es la prueba que de verdad importa: una base recién creada pasa por `onCreate` y nunca
 * ejercita `onUpgrade`, así que probar solo eso daría una falsa seguridad. Aquí se
 * construye el esquema de v1 a mano, se rellena como lo hacía aquella versión y se abre
 * con el helper actual para que migre.
 *
 * **La regla que no se puede romper: no se pierde ni una observación.**
 */
@RunWith(AndroidJUnit4::class)
class MigrationV1ToV2Test {

    private lateinit var context: Context
    private lateinit var databaseName: String

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = StoreFixtures.uniqueDatabaseName("migration")
    }

    @After
    fun tearDown() {
        StoreFixtures.deleteDatabase(context, databaseName)
    }

    @Test
    fun migrarConservaTodasLasFilasDeAplicacion() {
        val snapshots = 4
        val apps = 25
        createLegacyDatabase(snapshots = snapshots, appsPerSnapshot = apps, changingApps = 1)

        // Abrir con el helper actual dispara onUpgrade(1 -> 2).
        val repository = SnapshotRepository(context, databaseName)
        try {
            assertEquals(snapshots, repository.count())

            // Cada captura conserva exactamente sus aplicaciones.
            repository.list().forEach { snapshot ->
                assertEquals(
                    "la captura ${snapshot.id()} perdió aplicaciones al migrar",
                    apps,
                    snapshot.apps().size,
                )
            }

            // Y los enlaces totales son los mismos que filas tenía v1.
            assertEquals(
                snapshots * apps,
                countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}"),
            )
        } finally {
            repository.close()
        }
    }

    @Test
    fun migrarDeduplicaLoQueNoCambiaba() {
        val snapshots = 4
        val apps = 25
        createLegacyDatabase(snapshots = snapshots, appsPerSnapshot = apps, changingApps = 1)

        SnapshotRepository(context, databaseName).use { }

        // 24 aplicaciones idénticas en las cuatro capturas + 1 distinta por captura = 28,
        // frente a las 100 filas que ocupaba v1.
        val states = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")
        assertEquals(28, states)
        assertTrue("v2 debe guardar bastantes menos filas que v1", states < snapshots * apps / 2)
    }

    @Test
    fun migrarConservaLosValoresNoObservables() {
        // Un `NULL` que se convierta en 0 al migrar haría que el motor inventara un cambio.
        createLegacyDatabase(snapshots = 1, appsPerSnapshot = 3, changingApps = 0)

        val repository = SnapshotRepository(context, databaseName)
        try {
            val app = repository.list().first().apps().first()
            assertNull("el uso no observable debe seguir siendo nulo", app.foregroundMillis())
            assertNull(app.lastTimeUsed())
            assertNull(app.storageBytes())
        } finally {
            repository.close()
        }
    }

    @Test
    fun migrarDejaLaTablaViejaComoVistaConLaMismaForma() {
        createLegacyDatabase(snapshots = 2, appsPerSnapshot = 5, changingApps = 1)

        SnapshotRepository(context, databaseName).use { }

        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            // `app` ya no es tabla; tiene que existir como vista.
            db.rawQuery(
                "SELECT type FROM sqlite_master WHERE name = ?",
                arrayOf(SnapshotDatabase.TABLE_APP),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("view", cursor.getString(0))
            }

            // Y debe devolver lo mismo que la tabla de v1.
            db.rawQuery(
                "SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP}",
                null,
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(10, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrarEsIdempotenteAlVolverAAbrir() {
        createLegacyDatabase(snapshots = 2, appsPerSnapshot = 6, changingApps = 1)

        SnapshotRepository(context, databaseName).use { }
        val afterFirst = countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}")

        // Abrir otra vez ya no migra (la versión es 2), y nada puede duplicarse.
        SnapshotRepository(context, databaseName).use { }
        assertEquals(afterFirst, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_APP_STATE}"))
        assertEquals(12, countOf("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT_APP}"))
    }

    @Test
    fun bajarDeVersionFallaEnVezDeBorrarElHistorial() {
        createLegacyDatabase(snapshots = 1, appsPerSnapshot = 2, changingApps = 0)
        SnapshotRepository(context, databaseName).use { }

        // Se simula un APK más viejo marcando la base con una versión futura.
        SQLiteDatabase.openOrCreateDatabase(
            context.getDatabasePath(databaseName),
            null,
        ).use { db -> db.version = SnapshotDatabase.VERSION + 1 }

        // `SQLiteOpenHelper` abre el fichero de forma perezosa: construir el repositorio no
        // toca la base, así que hay que pedirle algo para que `onDowngrade` se dispare.
        val failure = runCatching {
            SnapshotRepository(context, databaseName).use { repository -> repository.count() }
        }
        assertTrue(
            "bajar de versión debe fallar de forma visible, no borrar datos",
            failure.isFailure,
        )
        // Y el historial sigue ahí: el fallo no destruyó nada.
        SQLiteDatabase.openOrCreateDatabase(
            context.getDatabasePath(databaseName),
            null,
        ).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM ${SnapshotDatabase.TABLE_SNAPSHOT}", null)
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                }
        }
    }

    // ── Construcción de una base v1 ───────────────────────────────────────────

    /**
     * Crea una base con **el esquema exacto de v1** y la rellena como hacía aquella
     * versión: una fila por aplicación y por captura, con todos sus campos repetidos.
     *
     * @param changingApps cuántas aplicaciones cambian de tamaño entre capturas. El resto
     *     se repite idéntico, que es lo que v2 debe deduplicar.
     */
    private fun createLegacyDatabase(snapshots: Int, appsPerSnapshot: Int, changingApps: Int) {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(LEGACY_CREATE_SNAPSHOT)
            db.execSQL(LEGACY_CREATE_APP)
            db.execSQL(LEGACY_CREATE_OBSERVATION)
            db.execSQL(LEGACY_CREATE_CAPABILITY)
            db.execSQL(LEGACY_CREATE_CHANGE)
            db.execSQL(LEGACY_CREATE_CAPTURE_ATTEMPT)

            db.beginTransaction()
            try {
                for (s in 0 until snapshots) {
                    val id = "snp_$s"
                    db.execSQL(
                        """
                        INSERT INTO snapshot (
                            id, schema_version, captured_at_millis, status,
                            manufacturer, model, android_release, sdk_int, security_patch,
                            storage_total_bytes, storage_free_bytes
                        ) VALUES (?, '1.0', ?, 'COMPLETE', 'samsung', 'SM-A145M', '15', 35,
                                  '2026-05-05', 115488063488, ?)
                        """.trimIndent(),
                        arrayOf(id, 1_795_000_000_000L + s * 3_600_000L, 21_000_000_000L + s),
                    )
                    for (a in 0 until appsPerSnapshot) {
                        val changing = a < changingApps
                        db.execSQL(
                            """
                            INSERT INTO app (
                                snapshot_id, package_name, label, version_name, version_code,
                                first_install_time, last_update_time, storage_bytes,
                                data_bytes, cache_bytes, foreground_millis, last_time_used
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """.trimIndent(),
                            arrayOf<Any?>(
                                id,
                                "com.example.app$a",
                                "App $a",
                                "1.$a",
                                a.toLong(),
                                1_640_995_200_000L,
                                1_700_000_000_000L + a,
                                // Sin permiso de uso, v1 guardaba NULL en estos campos.
                                if (changing) 100_000_000L + s * 1_000L else null,
                                null,
                                null,
                                if (changing) 60_000L * s else null,
                                null,
                            ),
                        )
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            // Así quedaba marcada una base de la versión 1.
            db.version = 1
        }
    }

    private fun countOf(sql: String): Int =
        SnapshotDatabase(context, databaseName).readableDatabase.use { db ->
            db.rawQuery(sql, null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }

    private inline fun SnapshotRepository.use(block: (SnapshotRepository) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    private companion object {
        const val LEGACY_CREATE_SNAPSHOT = """
            CREATE TABLE IF NOT EXISTS snapshot (
                id                  TEXT PRIMARY KEY NOT NULL,
                schema_version      TEXT NOT NULL,
                captured_at_millis  INTEGER NOT NULL,
                status              TEXT NOT NULL,
                manufacturer        TEXT,
                model               TEXT,
                android_release     TEXT,
                sdk_int             INTEGER,
                security_patch      TEXT,
                storage_total_bytes INTEGER,
                storage_free_bytes  INTEGER,
                memory_total_bytes  INTEGER,
                memory_avail_bytes  INTEGER,
                memory_low          INTEGER,
                battery_level       INTEGER,
                battery_charging    INTEGER,
                battery_cycles      INTEGER,
                partial_errors      TEXT
            )
        """

        const val LEGACY_CREATE_APP = """
            CREATE TABLE IF NOT EXISTS app (
                snapshot_id         TEXT NOT NULL,
                package_name        TEXT NOT NULL,
                label               TEXT NOT NULL,
                version_name        TEXT,
                version_code        INTEGER,
                first_install_time  INTEGER,
                last_update_time    INTEGER,
                storage_bytes       INTEGER,
                data_bytes          INTEGER,
                cache_bytes         INTEGER,
                foreground_millis   INTEGER,
                last_time_used      INTEGER,
                PRIMARY KEY (snapshot_id, package_name),
                FOREIGN KEY (snapshot_id) REFERENCES snapshot(id) ON DELETE CASCADE
            )
        """

        const val LEGACY_CREATE_OBSERVATION = """
            CREATE TABLE IF NOT EXISTS observation (
                snapshot_id TEXT NOT NULL,
                field       TEXT NOT NULL,
                source      TEXT NOT NULL,
                confidence  TEXT NOT NULL,
                note        TEXT,
                PRIMARY KEY (snapshot_id, field),
                FOREIGN KEY (snapshot_id) REFERENCES snapshot(id) ON DELETE CASCADE
            )
        """

        const val LEGACY_CREATE_CAPABILITY = """
            CREATE TABLE IF NOT EXISTS capability (
                snapshot_id TEXT NOT NULL,
                capability  TEXT NOT NULL,
                state       TEXT NOT NULL,
                detail      TEXT,
                sdk_int     INTEGER NOT NULL,
                PRIMARY KEY (snapshot_id, capability),
                FOREIGN KEY (snapshot_id) REFERENCES snapshot(id) ON DELETE CASCADE
            )
        """

        const val LEGACY_CREATE_CHANGE = """
            CREATE TABLE IF NOT EXISTS change_event (
                id                  TEXT PRIMARY KEY NOT NULL,
                kind                TEXT NOT NULL,
                at_millis           INTEGER NOT NULL,
                detected_at_millis  INTEGER NOT NULL,
                bucket              TEXT NOT NULL,
                title               TEXT NOT NULL,
                delta               TEXT NOT NULL,
                magnitude           INTEGER NOT NULL,
                sub                 TEXT,
                note                TEXT,
                confidence          TEXT NOT NULL,
                source              TEXT NOT NULL,
                package_name        TEXT,
                window_from_millis  INTEGER,
                window_to_millis    INTEGER,
                meta_json           TEXT
            )
        """

        const val LEGACY_CREATE_CAPTURE_ATTEMPT = """
            CREATE TABLE IF NOT EXISTS capture_attempt (
                id              INTEGER PRIMARY KEY AUTOINCREMENT,
                started_millis  INTEGER NOT NULL,
                finished_millis INTEGER,
                trigger         TEXT NOT NULL,
                status          TEXT NOT NULL,
                snapshot_id     TEXT,
                error           TEXT
            )
        """
    }
}
