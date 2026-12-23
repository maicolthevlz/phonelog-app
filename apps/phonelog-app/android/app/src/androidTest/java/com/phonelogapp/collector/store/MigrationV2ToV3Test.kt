package com.phonelogapp.collector.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phonelogapp.collector.store.StoreFixtures.registry
import com.phonelogapp.collector.store.StoreFixtures.snapshot
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v2 → v3 sobre una base v2 de verdad: enlaces por texto, sin `seq` ni totales.
 *
 * La base se rellena con el almacén actual y se **degrada** a la forma exacta de v2, de modo
 * que lo que se compara al final es el historial completo, campo por campo, y no un recuento.
 */
@RunWith(AndroidJUnit4::class)
class MigrationV2ToV3Test {

    private lateinit var context: Context
    private lateinit var databaseName: String
    private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = StoreFixtures.uniqueDatabaseName("v2v3")
    }

    @After
    fun tearDown() = StoreFixtures.deleteDatabase(context, databaseName)

    @Test
    fun migrarConservaElHistorialCampoPorCampo() {
        val original = open { repository ->
            repeat(12) { index ->
                repository.save(
                    snapshot(
                        StoreFixtures.realisticId(index),
                        start.plus(index * 6L, ChronoUnit.HOURS),
                        appCount = 20 + index % 3,
                        // Una captura sin ningún uso observado: su total tiene que ser null.
                        usedApps = if (index == 4) 0 else 3,
                        storageShift = (index / 5) * 1_000_000L,
                    ),
                    registry(),
                    CaptureStatus.COMPLETE,
                )
            }
            repository.list()
        }
        downgradeToV2()

        open { repository ->
            assertEquals(original, repository.list())
            val summaries = repository.listSummaries()
            assertEquals(original.map { it.id() }, summaries.map { it.id })
            assertEquals(original.map { it.apps().size }, summaries.map { it.appCount })
            assertEquals(
                original.map { it.foregroundTotalMillis().orElse(null) },
                summaries.map { it.usageTotalMillis },
            )
            assertNull(summaries[4].usageTotalMillis)
        }
    }

    @Test
    fun trasMigrarSePuedeSeguirCapturandoYBorrando() {
        open { repository ->
            repeat(3) { index ->
                repository.save(
                    snapshot("snp_$index", start.plus(index.toLong(), ChronoUnit.DAYS), appCount = 8),
                    registry(),
                    CaptureStatus.COMPLETE,
                )
            }
        }
        downgradeToV2()

        open { repository ->
            repository.save(
                snapshot("snp_3", start.plus(3, ChronoUnit.DAYS), appCount = 9),
                registry(),
                CaptureStatus.COMPLETE,
            )
            assertEquals(listOf(8, 8, 8, 9), repository.list().map { it.apps().size })
            assertEquals(2, repository.applyRetention(1, start.plus(3, ChronoUnit.DAYS)))
            repository.compact()
            // `VACUUM` no puede mover las aplicaciones de una captura a otra.
            assertEquals(listOf(8, 9), repository.list().map { it.apps().size })
        }
    }

    private fun <T> open(block: (SnapshotRepository) -> T): T {
        val repository = SnapshotRepository(context, databaseName)
        try {
            return block(repository)
        } finally {
            repository.close()
        }
    }

    private fun downgradeToV2() {
        SQLiteDatabase.openDatabase(
            context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE,
        ).use { db ->
            db.execSQL("PRAGMA foreign_keys = OFF")
            db.execSQL("DROP VIEW app")
            db.execSQL(
                """
                CREATE TABLE links_v2 (
                    snapshot_id TEXT NOT NULL, app_state_id INTEGER NOT NULL,
                    PRIMARY KEY (snapshot_id, app_state_id),
                    FOREIGN KEY (snapshot_id) REFERENCES snapshot(id) ON DELETE CASCADE,
                    FOREIGN KEY (app_state_id) REFERENCES app_state(id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO links_v2 SELECT s.id, l.app_state_id FROM snapshot_app l " +
                    "JOIN snapshot s ON s.seq = l.snapshot_seq",
            )
            db.execSQL("DROP TABLE snapshot_app")
            db.execSQL("ALTER TABLE links_v2 RENAME TO snapshot_app")
            db.execSQL("CREATE INDEX idx_snapshot_app_state ON snapshot_app(app_state_id)")

            // `snapshot` se rehace sin las tres columnas de v3 (DROP COLUMN exige SQLite 3.35).
            val columns = "id, schema_version, captured_at_millis, status, manufacturer, model, " +
                "android_release, sdk_int, security_patch, storage_total_bytes, " +
                "storage_free_bytes, memory_total_bytes, memory_avail_bytes, memory_low, " +
                "battery_level, battery_charging, battery_cycles, partial_errors"
            db.execSQL(
                """
                CREATE TABLE old_snapshot (
                    id TEXT PRIMARY KEY NOT NULL, schema_version TEXT NOT NULL,
                    captured_at_millis INTEGER NOT NULL, status TEXT NOT NULL,
                    manufacturer TEXT, model TEXT, android_release TEXT, sdk_int INTEGER,
                    security_patch TEXT, storage_total_bytes INTEGER, storage_free_bytes INTEGER,
                    memory_total_bytes INTEGER, memory_avail_bytes INTEGER, memory_low INTEGER,
                    battery_level INTEGER, battery_charging INTEGER, battery_cycles INTEGER,
                    partial_errors TEXT
                )
                """.trimIndent(),
            )
            db.execSQL("INSERT INTO old_snapshot SELECT $columns FROM snapshot")
            db.execSQL("DROP TABLE snapshot")
            db.execSQL("PRAGMA legacy_alter_table = ON")
            db.execSQL("ALTER TABLE old_snapshot RENAME TO snapshot")
            db.execSQL("CREATE INDEX idx_snapshot_captured_at ON snapshot(captured_at_millis)")
            db.execSQL(
                """
                CREATE VIEW app AS SELECT link.snapshot_id AS snapshot_id, state.*
                FROM snapshot_app link JOIN app_state state ON state.id = link.app_state_id
                """.trimIndent(),
            )
            db.version = 2
        }
    }
}
