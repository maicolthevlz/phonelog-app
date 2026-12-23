package com.phonelogapp.collector.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Esquema local de PHONELOG (ADR-0006).
 *
 * SQLite directo mediante `SQLiteOpenHelper`, no Room. El motivo no es ideológico:
 *
 *  - Room exige un procesador de anotaciones (KSP) en un build de React Native que ya
 *    arrastra codegen de la New Architecture; añadir otro es coste de build y una fuente
 *    más de fallos de configuración, a cambio de generar el SQL que aquí se escribe a mano.
 *  - Todo lo que el producto necesita de la base de datos — transacciones, índices,
 *    migraciones versionadas, consultas por rango y paginación — es API de SQLite, no de
 *    Room.
 *  - Las entidades ya existen como `record` de Java en `phonelog-core`, que es el contrato
 *    canónico. Con Room habría que duplicarlas como entidades anotadas y mantener dos
 *    modelos en paralelo, que es exactamente lo que la arquitectura evita.
 *
 * Decisiones del esquema:
 *
 *  - **Un snapshot es una fila + N filas de app.** Guardar el JSON entero en una columna
 *    sería más simple de escribir pero impediría consultar «el tamaño de Spotify a lo largo
 *    del tiempo» sin leer y parsear todo el historial.
 *  - **`NULL` significa no observable.** Ninguna columna de dato tiene `DEFAULT 0`: un cero
 *    y un «no se pudo medir» no son lo mismo y la base de datos no debe borrar esa
 *    diferencia.
 *  - **`capability` es una tabla propia**, no tres booleanos: el registro tiene seis estados
 *    y crecerá.
 */
/**
 * @param databaseName se parametriza **solo** para las pruebas instrumentadas, que abren
 *     su propia base para no tocar el historial real del teléfono. En producción siempre
 *     es [DATABASE_NAME].
 */
class SnapshotDatabase(context: Context, databaseName: String = DATABASE_NAME) :
    SQLiteOpenHelper(context, databaseName, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // Las claves ajenas no están activas por defecto en Android: sin esto, borrar un
        // snapshot dejaría sus apps huérfanas y el historial mentiría sobre su tamaño.
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_SNAPSHOT)
        db.execSQL(CREATE_APP_STATE)
        db.execSQL(CREATE_SNAPSHOT_APP)
        db.execSQL(CREATE_APP_VIEW)
        db.execSQL(CREATE_OBSERVATION)
        db.execSQL(CREATE_CAPABILITY)
        db.execSQL(CREATE_CHANGE)
        db.execSQL(CREATE_CAPTURE_ATTEMPT)
        for (statement in CREATE_INDICES) {
            db.execSQL(statement)
        }
    }

    /**
     * Migraciones hacia delante, una por versión.
     *
     * No hay `DROP TABLE`: el historial del usuario es el producto. Una migración que
     * pierda observaciones es un fallo, no un atajo — si una versión futura necesita un
     * cambio incompatible, copia los datos a la forma nueva.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Cada `if` es acumulativo para que una instalación muy vieja pueda subir de golpe.
        if (oldVersion < 2) {
            migrateToInternedAppStates(db)
        }
        if (oldVersion < 3) {
            migrateToCompactLinks(db)
        }
        for (statement in CREATE_INDICES) {
            db.execSQL(statement)
        }
    }

    /**
     * v1 → v2: deja de repetir el inventario completo en cada captura.
     *
     * **El problema que resuelve.** En v1 cada snapshot escribía una fila por aplicación
     * visible, cambiara o no. Medido en un Galaxy A14 con 255 aplicaciones: 6 capturas
     * ocupaban 573.440 bytes, unos 93 KB por captura. Con el intervalo por defecto de 6 h
     * eso proyecta ~133 MB al año, y la retención por defecto es de 365 días.
     *
     * **La observación que lo hace posible.** Entre dos capturas consecutivas la inmensa
     * mayoría de las aplicaciones no cambia en nada observable: misma versión, mismo
     * tamaño, sin uso nuevo. En la medición real solo 2 de 255 tenían uso. Guardar 253
     * filas idénticas por captura es el desperdicio.
     *
     * **La forma nueva.** `app_state` guarda cada estado distinto **una sola vez**,
     * identificado por una huella de todos sus campos; `snapshot_app` enlaza cada captura
     * con los estados que tenía. Una aplicación que no cambia en un año apunta siempre a
     * la misma fila.
     *
     * **Por qué no rompe nada.** `app` sobrevive como **vista** con exactamente las mismas
     * columnas que la tabla de v1, así que toda consulta de lectura —incluida la caché de
     * etiquetas de [SnapshotRepository.knownLabels]— sigue funcionando sin cambios.
     *
     * La conversión va dentro de la transacción que abre `SQLiteOpenHelper`: si algo falla,
     * la base de datos se queda en v1 intacta y la app vuelve a intentarlo al abrir. No se
     * borra una sola observación: la tabla vieja solo desaparece cuando sus datos ya están
     * copiados.
     */
    private fun migrateToInternedAppStates(db: SQLiteDatabase) {
        db.execSQL(CREATE_APP_STATE)
        db.execSQL(V2_CREATE_SNAPSHOT_APP)

        // Un estado por combinación distinta de campos. `INSERT OR IGNORE` contra el índice
        // único de `fingerprint` deduplica sin necesidad de leer antes.
        db.execSQL(
            """
            INSERT OR IGNORE INTO $TABLE_APP_STATE (
                package_name, label, version_name, version_code, first_install_time,
                last_update_time, storage_bytes, data_bytes, cache_bytes,
                foreground_millis, last_time_used, fingerprint
            )
            SELECT DISTINCT
                package_name, label, version_name, version_code, first_install_time,
                last_update_time, storage_bytes, data_bytes, cache_bytes,
                foreground_millis, last_time_used, $FINGERPRINT_SQL
            FROM $LEGACY_TABLE_APP
            """.trimIndent(),
        )

        // Y el enlace de cada captura con el estado que le corresponde, por huella.
        db.execSQL(
            """
            INSERT OR IGNORE INTO $TABLE_SNAPSHOT_APP (snapshot_id, app_state_id)
            SELECT old.snapshot_id, state.id
            FROM $LEGACY_TABLE_APP old
            JOIN $TABLE_APP_STATE state ON state.fingerprint = ${fingerprintSql("old.")}
            """.trimIndent(),
        )

        // La tabla vieja se va solo ahora, con sus datos ya en la forma nueva, y su nombre
        // queda libre para la vista que mantiene el contrato de lectura.
        db.execSQL("DROP TABLE IF EXISTS $LEGACY_TABLE_APP")
        db.execSQL(V2_CREATE_APP_VIEW)
    }

    /**
     * v2 → v3: enlaces de dos enteros y cabeceras que se bastan solas.
     *
     * **Enlaces.** En v2 cada enlace repetía el identificador de la captura, un texto de 24
     * caracteres, en la tabla y en el índice de su clave: con 255 aplicaciones eran unos
     * 65 KB por captura que no decían nada nuevo. Ahora cada captura tiene un entero propio
     * (`seq`) y el enlace es `(seq, estado)`.
     *
     * `seq` es una columna explícita y no el `rowid` implícito a propósito: `VACUUM` puede
     * renumerar los `rowid` de una tabla sin `INTEGER PRIMARY KEY`, y eso reasignaría las
     * aplicaciones de una captura a otra sin dar ningún error.
     *
     * **Cabeceras.** `app_count` y `usage_total_millis` se calculan una vez al guardar. Así
     * la lista de capturas no tiene que recorrer los enlaces de todo el historial.
     *
     * Va dentro de la transacción de `SQLiteOpenHelper`, y comprueba que no se ha perdido
     * ningún enlace **antes** de retirar la tabla vieja: si falta uno, lanza, la transacción
     * se deshace y la base sigue en v2 con todos sus datos.
     */
    private fun migrateToCompactLinks(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE $TABLE_SNAPSHOT ADD COLUMN seq INTEGER")
        db.execSQL("ALTER TABLE $TABLE_SNAPSHOT ADD COLUMN app_count INTEGER")
        db.execSQL("ALTER TABLE $TABLE_SNAPSHOT ADD COLUMN usage_total_millis INTEGER")
        db.execSQL("UPDATE $TABLE_SNAPSHOT SET seq = rowid")
        // El índice único tiene que existir antes de que haya claves ajenas hacia `seq`.
        db.execSQL(CREATE_SNAPSHOT_SEQ_INDEX)

        db.execSQL("DROP VIEW IF EXISTS $TABLE_APP")
        db.execSQL("ALTER TABLE $TABLE_SNAPSHOT_APP RENAME TO $V2_TABLE_SNAPSHOT_APP")
        db.execSQL(CREATE_SNAPSHOT_APP)
        db.execSQL(
            """
            INSERT INTO $TABLE_SNAPSHOT_APP (snapshot_seq, app_state_id)
            SELECT s.seq, old.app_state_id
            FROM $V2_TABLE_SNAPSHOT_APP old
            JOIN $TABLE_SNAPSHOT s ON s.id = old.snapshot_id
            """.trimIndent(),
        )

        val before = countRows(db, V2_TABLE_SNAPSHOT_APP)
        val after = countRows(db, TABLE_SNAPSHOT_APP)
        check(before == after) {
            "La migración a v3 copió $after de $before enlaces; se deshace sin tocar el historial."
        }

        db.execSQL(
            """
            UPDATE $TABLE_SNAPSHOT SET
                app_count = (
                    SELECT COUNT(*) FROM $TABLE_SNAPSHOT_APP link
                    WHERE link.snapshot_seq = $TABLE_SNAPSHOT.seq
                ),
                usage_total_millis = (
                    SELECT SUM(state.foreground_millis) FROM $TABLE_SNAPSHOT_APP link
                    JOIN $TABLE_APP_STATE state ON state.id = link.app_state_id
                    WHERE link.snapshot_seq = $TABLE_SNAPSHOT.seq
                )
            """.trimIndent(),
        )

        // Borrar la tabla se lleva también su índice `idx_snapshot_app_state`; `onUpgrade`
        // lo vuelve a crear después sobre la tabla nueva.
        db.execSQL("DROP TABLE $V2_TABLE_SNAPSHOT_APP")
        db.execSQL(CREATE_APP_VIEW)
    }

    private fun countRows(db: SQLiteDatabase, table: String): Long =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }

    /**
     * Bajar de versión no se soporta borrando: un APK más viejo instalado sobre datos más
     * nuevos debe fallar de forma visible, no destruir el historial en silencio (que es lo
     * que hace la implementación por defecto de `SQLiteOpenHelper`).
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw IllegalStateException(
            "La base de datos es de la versión $oldVersion y esta app espera $newVersion. " +
                "No se borra el historial: instala una versión más reciente de PHONELOG.",
        )
    }

    companion object {
        const val DATABASE_NAME = "phonelog.db"

        /** Versión del esquema. Subirla obliga a añadir su rama en [onUpgrade]. */
        const val VERSION = 3

        const val TABLE_SNAPSHOT = "snapshot"

        /**
         * Nombre que leen todas las consultas del historial.
         *
         * Desde v2 **es una vista**, no una tabla: se escribe en [TABLE_APP_STATE] y
         * [TABLE_SNAPSHOT_APP], y se lee por aquí con la misma forma de siempre.
         */
        const val TABLE_APP = "app"

        /** Estados distintos de aplicación, cada uno guardado una sola vez. */
        const val TABLE_APP_STATE = "app_state"

        /** Qué estados tenía cada captura. Es la tabla que crece, y pesa dos enteros. */
        const val TABLE_SNAPSHOT_APP = "snapshot_app"

        /** La tabla de v1, que la migración vacía y elimina. */
        private const val LEGACY_TABLE_APP = "app"

        /** Los enlaces de v2, apartados mientras la migración a v3 los copia. */
        private const val V2_TABLE_SNAPSHOT_APP = "snapshot_app_v2"
        const val TABLE_OBSERVATION = "observation"
        const val TABLE_CAPABILITY = "capability"
        const val TABLE_CHANGE = "change_event"
        const val TABLE_CAPTURE_ATTEMPT = "capture_attempt"

        /**
         * `captured_at_millis` se guarda como entero y no como texto ISO: es la columna por la
         * que se ordena y se filtra en todas las consultas, y comparar enteros no depende del
         * formato ni de la zona horaria.
         *
         * `status` distingue una captura completa de una parcial, para que el motor sepa que un
         * campo ausente puede ser un fallo de lectura y no un cambio real.
         */
        private const val CREATE_SNAPSHOT = """
            CREATE TABLE IF NOT EXISTS $TABLE_SNAPSHOT (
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
                partial_errors      TEXT,
                seq                 INTEGER,
                app_count           INTEGER,
                usage_total_millis  INTEGER
            )
        """

        /** `seq` es la clave a la que apuntan los enlaces: tiene que ser única. */
        private const val CREATE_SNAPSHOT_SEQ_INDEX =
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_snapshot_seq ON $TABLE_SNAPSHOT(seq)"

        /**
         * Estado observable de una aplicación en un instante, guardado **una sola vez**.
         *
         * `fingerprint` es la huella de todos los campos juntos y lleva índice único: dos
         * capturas que ven la misma aplicación igual comparten fila. Es lo que convierte
         * 93 KB por captura en unos pocos KB.
         *
         * Se construye en SQL ([FINGERPRINT_SQL]) y en Kotlin
         * ([SnapshotRepository.fingerprintOf]) con **la misma receta**, porque la migración
         * la calcula en SQL y las capturas nuevas en Kotlin: si divergieran, una aplicación
         * sin cambios dejaría de deduplicarse y volvería el problema sin avisar. Hay una
         * prueba instrumentada que compara las dos.
         */
        private const val CREATE_APP_STATE = """
            CREATE TABLE IF NOT EXISTS $TABLE_APP_STATE (
                id                  INTEGER PRIMARY KEY AUTOINCREMENT,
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
                fingerprint         TEXT NOT NULL UNIQUE
            )
        """

        /**
         * Qué estados tenía cada captura.
         *
         * `ON DELETE CASCADE`: borrar el historial (o aplicar la retención) no debe dejar
         * enlaces apuntando a un snapshot inexistente. Los estados que se quedan sin
         * ningún enlace los recoge [SnapshotRepository.purgeOrphanAppStates].
         */
        private const val CREATE_SNAPSHOT_APP = """
            CREATE TABLE IF NOT EXISTS $TABLE_SNAPSHOT_APP (
                snapshot_seq  INTEGER NOT NULL,
                app_state_id  INTEGER NOT NULL,
                PRIMARY KEY (snapshot_seq, app_state_id),
                FOREIGN KEY (snapshot_seq) REFERENCES $TABLE_SNAPSHOT(seq) ON DELETE CASCADE,
                FOREIGN KEY (app_state_id) REFERENCES $TABLE_APP_STATE(id)
            ) WITHOUT ROWID
        """

        /**
         * Enlaces y vista **tal y como eran en v2**. Solo los usa la migración desde v1, que
         * tiene que pasar por la forma intermedia. No se tocan: describen el pasado.
         */
        private const val V2_CREATE_SNAPSHOT_APP = """
            CREATE TABLE IF NOT EXISTS $TABLE_SNAPSHOT_APP (
                snapshot_id   TEXT NOT NULL,
                app_state_id  INTEGER NOT NULL,
                PRIMARY KEY (snapshot_id, app_state_id),
                FOREIGN KEY (snapshot_id) REFERENCES $TABLE_SNAPSHOT(id) ON DELETE CASCADE,
                FOREIGN KEY (app_state_id) REFERENCES $TABLE_APP_STATE(id)
            )
        """

        /**
         * `app` con la forma exacta que tenía en v1.
         *
         * Existe para que el cambio de almacenamiento no se filtre a quien lee: las
         * consultas del historial, el detalle por paquete y la caché de etiquetas siguen
         * escritas contra `app` y no se enteran de que debajo hay dos tablas.
         */
        private const val CREATE_APP_VIEW = """
            CREATE VIEW IF NOT EXISTS $TABLE_APP AS
            SELECT
                snapshot.id             AS snapshot_id,
                state.package_name      AS package_name,
                state.label             AS label,
                state.version_name      AS version_name,
                state.version_code      AS version_code,
                state.first_install_time AS first_install_time,
                state.last_update_time  AS last_update_time,
                state.storage_bytes     AS storage_bytes,
                state.data_bytes        AS data_bytes,
                state.cache_bytes       AS cache_bytes,
                state.foreground_millis AS foreground_millis,
                state.last_time_used    AS last_time_used
            FROM $TABLE_SNAPSHOT snapshot
            JOIN $TABLE_SNAPSHOT_APP link ON link.snapshot_seq = snapshot.seq
            JOIN $TABLE_APP_STATE state ON state.id = link.app_state_id
        """

        /** La vista de v2, para la migración desde v1. */
        private const val V2_CREATE_APP_VIEW = """
            CREATE VIEW IF NOT EXISTS $TABLE_APP AS
            SELECT
                link.snapshot_id        AS snapshot_id,
                state.package_name      AS package_name,
                state.label             AS label,
                state.version_name      AS version_name,
                state.version_code      AS version_code,
                state.first_install_time AS first_install_time,
                state.last_update_time  AS last_update_time,
                state.storage_bytes     AS storage_bytes,
                state.data_bytes        AS data_bytes,
                state.cache_bytes       AS cache_bytes,
                state.foreground_millis AS foreground_millis,
                state.last_time_used    AS last_time_used
            FROM $TABLE_SNAPSHOT_APP link
            JOIN $TABLE_APP_STATE state ON state.id = link.app_state_id
        """

        /**
         * La huella, en SQL, para la migración.
         *
         * `ifnull(x, '')` y no `coalesce` sin más: un `NULL` dentro de `||` haría `NULL` la
         * concatenación entera y todas las filas con cualquier campo no observable
         * colapsarían en la misma huella. El separador evita que dos campos distintos se
         * confundan al pegarse («12»+«3» frente a «1»+«23»).
         *
         * @param alias tabla de la que salen las columnas, con el punto incluido
         *     (`"old."`). **Es obligatorio cuando la consulta tiene un `JOIN`**: la tabla
         *     vieja y `app_state` comparten todos estos nombres de columna, así que sin
         *     cualificar SQLite responde `ambiguous column name` y la migración no corre.
         *     Vacío cuando se consulta una sola tabla.
         */
        fun fingerprintSql(alias: String = ""): String = listOf(
            "${alias}package_name",
            "${alias}label",
            "ifnull(${alias}version_name, '')",
            "ifnull(${alias}version_code, '')",
            "ifnull(${alias}first_install_time, '')",
            "ifnull(${alias}last_update_time, '')",
            "ifnull(${alias}storage_bytes, '')",
            "ifnull(${alias}data_bytes, '')",
            "ifnull(${alias}cache_bytes, '')",
            "ifnull(${alias}foreground_millis, '')",
            "ifnull(${alias}last_time_used, '')",
        ).joinToString(" || char(31) || ")

        /** La huella sin cualificar, para consultas sobre una sola tabla. */
        val FINGERPRINT_SQL: String = fingerprintSql()

        private const val CREATE_OBSERVATION = """
            CREATE TABLE IF NOT EXISTS $TABLE_OBSERVATION (
                snapshot_id TEXT NOT NULL,
                field       TEXT NOT NULL,
                source      TEXT NOT NULL,
                confidence  TEXT NOT NULL,
                note        TEXT,
                PRIMARY KEY (snapshot_id, field),
                FOREIGN KEY (snapshot_id) REFERENCES $TABLE_SNAPSHOT(id) ON DELETE CASCADE
            )
        """

        private const val CREATE_CAPABILITY = """
            CREATE TABLE IF NOT EXISTS $TABLE_CAPABILITY (
                snapshot_id TEXT NOT NULL,
                capability  TEXT NOT NULL,
                state       TEXT NOT NULL,
                detail      TEXT,
                sdk_int     INTEGER NOT NULL,
                PRIMARY KEY (snapshot_id, capability),
                FOREIGN KEY (snapshot_id) REFERENCES $TABLE_SNAPSHOT(id) ON DELETE CASCADE
            )
        """

        /**
         * Los cambios se guardan porque recalcular todo el historial en cada apertura sería
         * caro, pero el identificador lo pone el motor: reingerir el mismo par de capturas
         * sustituye la fila en lugar de duplicar el evento.
         *
         * `detected_at_millis` es distinto de `at_millis` a propósito: uno es cuándo ocurrió
         * el cambio (cuando se sabe) y el otro cuándo PHONELOG se dio cuenta.
         */
        private const val CREATE_CHANGE = """
            CREATE TABLE IF NOT EXISTS $TABLE_CHANGE (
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

        /**
         * Intentos de captura, incluidos los que fallaron.
         *
         * Es lo que permite declarar un hueco con honestidad: sin esta tabla, «no hay
         * snapshot» y «se intentó y Android lo impidió» serían indistinguibles.
         */
        private const val CREATE_CAPTURE_ATTEMPT = """
            CREATE TABLE IF NOT EXISTS $TABLE_CAPTURE_ATTEMPT (
                id              INTEGER PRIMARY KEY AUTOINCREMENT,
                started_millis  INTEGER NOT NULL,
                finished_millis INTEGER,
                trigger         TEXT NOT NULL,
                status          TEXT NOT NULL,
                snapshot_id     TEXT,
                error           TEXT
            )
        """

        /**
         * Índices por las columnas que realmente se consultan:
         *
         *  - el historial se lista y se filtra por instante de captura;
         *  - el detalle de una app recorre su serie por paquete;
         *  - la línea temporal pagina por instante del cambio y filtra por tipo;
         *  - «¿qué cambió desde…?» pide los cambios de un rango.
         */
        private val CREATE_INDICES = listOf(
            CREATE_SNAPSHOT_SEQ_INDEX,
            "CREATE INDEX IF NOT EXISTS idx_snapshot_captured_at ON $TABLE_SNAPSHOT(captured_at_millis)",
            // Serie de una aplicación en el tiempo: se entra por paquete en los estados y se
            // sale por el enlace. Un índice sobre la vista no es posible ni haría falta.
            "CREATE INDEX IF NOT EXISTS idx_app_state_package ON $TABLE_APP_STATE(package_name)",
            // Reconstruir una captura es recorrer sus enlaces; la clave primaria ya ordena
            // por snapshot, y este índice sirve al camino contrario (de estado a capturas),
            // que es el que usa la recogida de huérfanos tras la retención.
            "CREATE INDEX IF NOT EXISTS idx_snapshot_app_state ON $TABLE_SNAPSHOT_APP(app_state_id)",
            "CREATE INDEX IF NOT EXISTS idx_change_at ON $TABLE_CHANGE(at_millis)",
            "CREATE INDEX IF NOT EXISTS idx_change_kind ON $TABLE_CHANGE(kind)",
            "CREATE INDEX IF NOT EXISTS idx_change_package ON $TABLE_CHANGE(package_name)",
            "CREATE INDEX IF NOT EXISTS idx_attempt_started ON $TABLE_CAPTURE_ATTEMPT(started_millis)",
        )
    }
}
