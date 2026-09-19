package com.example.pulsecoach.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 18.2: "Every Room migration preserves existing rows."
 *
 * This is the highest-stakes test in the module: a migration that drops a table
 * satisfies Room's version check while destroying the user's history. Each test
 * therefore builds a real version-1 database, seeds real rows into it, opens it
 * through [PulseCoachDatabase] so Room runs and *validates* the migration, and
 * then reads the rows back through the current DAOs.
 *
 * ## Why the version-1 database is built by hand
 *
 * The conventional tool here is `androidx.room.testing.MigrationTestHelper`. It
 * cannot be used on this project: its `SupportSQLiteDriver.open` compares the
 * configured database name against the requested file with
 * `substringAfterLast('/')`, which never matches a Windows path
 * (`...\databases\x.db`), so every call throws `IllegalArgumentException` before
 * touching SQLite. Building the old database from Room's own exported schema —
 * exactly what `MigrationTestHelper` does internally — exercises the same code
 * path and additionally lets Room validate the migrated schema on open, which
 * `MigrationTestHelper` only does when explicitly asked.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val databaseName = "migration-test.db"

    private lateinit var database: PulseCoachDatabase

    @Before
    fun removeAnyLeftoverFile() {
        // The migration only runs the first time the file is opened, so a file
        // left behind by an earlier test would silently skip it.
        context.getDatabasePath(databaseName).delete()
    }

    @After
    fun closeDatabase() {
        if (::database.isInitialized) database.close()
    }

    // =================================================================
    // The exported version-1 schema is the contract the migration is written
    // against, so it is asserted directly. Regenerating it from the *current*
    // entity set produces a file that already contains the new column, which
    // makes the migration look correct while testing nothing.
    // =================================================================

    /** S 18.2: the frozen version-1 schema must not contain the added column. */
    @Test
    fun `the exported version 1 schema predates the added column`() {
        val sql = version1CreateStatement("strength_set")
        assertFalse(
            sql.contains("`${Migrations.COLUMN_IS_ESTIMATED_ONE_REP_MAX_PR}`"),
            "The exported version-1 schema already contains the column the migration adds, " +
                "so the migration would fail on a real device with 'duplicate column name'",
        )
    }

    /** S 18.2: version 1 and version 2 are genuinely different schemas. */
    @Test
    fun `version 1 and version 2 export different identity hashes`() {
        assertTrue(
            identityHash(1) != identityHash(2),
            "Both schema exports describe the same database, so the migration is untested",
        )
    }

    // =================================================================
    // 18.2 Row preservation
    // =================================================================

    /** S 18.2: a session row survives the 1 -> 2 migration. */
    @Test
    fun `a session row survives the migration`() {
        createVersion1()
        execVersion1(
            """
            INSERT INTO workout_session
                (sessionId, routineId, planId, status, startedAtEpochMillis,
                 completedAtEpochMillis, durationSeconds, volumeKg, totalReps,
                 isHighIntensity, watchAcknowledgedAtEpochMillis)
            VALUES ('s1', NULL, NULL, 'COMPLETED', 100, 200, 1800, 1234.5, 30, 0, NULL)
            """.trimIndent(),
        )

        val session = migrate().sessionDao().byId("s1")

        assertNotNull(session, "The session row was lost by the migration")
        assertEquals(1800L, session.durationSeconds)
        assertEquals(1234.5, session.volumeKg)
        assertEquals(30, session.totalReps)
    }

    /** S 18.2: existing sets survive and default to "not an e1RM record". */
    @Test
    fun `existing strength sets survive with the new column defaulted`() {
        createVersion1()
        seedVersion1StrengthSet()

        val set = migrate().sessionDao().setsFor("b1").single()

        assertEquals(60.0, set.completedLoadKg, "The completed load was lost")
        assertEquals(8, set.completedReps)
        assertEquals(0.0, set.rir, "A valid zero RIR was lost")
        assertTrue(set.isLoadPr, "The existing load PR flag was lost")
        // Contracts 9: no historical set may be retroactively claimed as an
        // estimated-1RM record.
        assertFalse(
            set.isEstimatedOneRepMaxPr,
            "An existing set was retroactively marked as an e1RM record",
        )
    }

    /** S 18.2: every table's rows survive, not just the two that changed. */
    @Test
    fun `rows in untouched tables survive the migration`() {
        createVersion1()
        execVersion1(
            """
            INSERT INTO exercise_catalog
                (exerciseId, canonicalName, primaryMuscle, bodyPart, equipment, isPerSide,
                 instructions, source, sourceVersion, defaultMode, deletedAtEpochMillis,
                 updatedAtEpochMillis)
            VALUES ('bench-press', 'Barbell Bench Press', 'PECTORALIS_MAJOR', 'CHEST',
                    'BARBELL', 0, 'Press.', 'BUILT_IN', 1, 'REPS', NULL, 100)
            """.trimIndent(),
        )
        execVersion1(
            """
            INSERT INTO routine_template
                (routineId, name, defaultProgressionPolicy, version, deletedAtEpochMillis,
                 updatedAtEpochMillis)
            VALUES ('routine-1', 'Push Day', 'LINEAR', 1, NULL, 100)
            """.trimIndent(),
        )

        val migrated = migrate()

        assertEquals("Barbell Bench Press", migrated.exerciseDao().byId("bench-press")?.canonicalName)
        assertEquals("Push Day", migrated.routineDao().byId("routine-1")?.name)
        assertTrue(migrated.sessionDao().all().isEmpty(), "The migration invented a session")
    }

    /** S 18.2: the migration adds a column, it does not replace the table. */
    @Test
    fun `the migration does not drop any table`() {
        createVersion1()
        val before = tableNames()

        val after = tableNamesAfterMigrating()

        assertTrue(
            after.containsAll(before),
            "The migration removed tables: ${before - after}",
        )
    }

    /** S 10.1: the migration records the data-policy version it applied. */
    @Test
    fun `the migration records the data policy version`() {
        createVersion1()

        val migrated = migrate()

        migrated.rawQuery("SELECT value FROM schema_metadata WHERE key = 'dataPolicyVersion'").use { cursor ->
            assertTrue(cursor.moveToFirst(), "The data-policy version was not recorded")
            assertEquals("2", cursor.getString(0))
        }
    }

    // =================================================================
    // The migrated schema must be indistinguishable from a fresh one
    // =================================================================

    /**
     * S 18.2: the migrated schema is usable through the current database API, not
     * merely present in SQLite. A migration that leaves the schema valid but
     * unusable from Room would pass a raw-SQL check and still break the app.
     */
    @Test
    fun `the migrated database is usable through the current daos`() {
        createVersion1()
        seedVersion1StrengthSet()

        val migrated = migrate()

        // Writing through the DAO proves the migrated schema accepts every
        // column the entity declares, not just the ones the migration touched.
        migrated.sessionDao().insertSets(
            listOf(
                StrengthSetEntity(
                    setId = "set2",
                    blockId = "b1",
                    setIndex = 1,
                    prescribedReps = 8,
                    prescribedLoadKg = 60.0,
                    completedReps = 8,
                    completedLoadKg = 60.0,
                    rir = 1.0,
                    isCompleted = true,
                    isLoadPr = false,
                    isEstimatedOneRepMaxPr = true,
                ),
            ),
        )

        val sets = migrated.sessionDao().setsFor("b1")
        assertEquals(2, sets.size)
        assertFalse(sets[0].isEstimatedOneRepMaxPr, "The migrated row changed")
        assertTrue(sets[1].isEstimatedOneRepMaxPr, "The new column is not writable")
    }

    /**
     * S 18.2: a migrated database and a freshly created one must have the same
     * shape. Without an explicit default on the entity, a fresh install would
     * create the column bare while the migration creates it `DEFAULT 0` — a
     * divergence that only shows up on a device that upgraded.
     */
    @Test
    fun `a migrated database has the same strength set shape as a fresh one`() {
        createVersion1()
        seedVersion1StrengthSet()
        val migrated = migrate()
        val migratedColumns = migrated.columnsOf("strength_set")

        // A separate, freshly created database for comparison.
        context.getDatabasePath("fresh.db").delete()
        val fresh =
            Room
                .databaseBuilder(context, PulseCoachDatabase::class.java, "fresh.db")
                .allowMainThreadQueries()
                .build()
        val freshColumns =
            try {
                readRows(fresh.openHelper.writableDatabase.query("PRAGMA table_info(`strength_set`)"))
            } finally {
                fresh.close()
            }

        assertEquals(freshColumns, migratedColumns, "A migrated schema differs from a fresh one")
    }

    // =================================================================
    // Helpers
    // =================================================================

    /**
     * Creates the database exactly as version 1 shipped, using the SQL Room
     * exported for that version. `user_version` is set to 1 so that opening the
     * file through [PulseCoachDatabase] takes the upgrade path rather than the
     * create path.
     */
    private fun createVersion1() {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.beginTransaction()
            try {
                version1CreateStatements().forEach(db::execSQL)
                db.version = 1
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    /** Opens the database, letting Room run and validate [Migrations.ALL]. */
    private fun migrate(): PulseCoachDatabase {
        database =
            Room
                .databaseBuilder(context, PulseCoachDatabase::class.java, databaseName)
                .addMigrations(*Migrations.ALL)
                .allowMainThreadQueries()
                .build()
        // Force the open so the migration runs here, where a schema mismatch
        // fails the test, rather than at some later first query.
        database.openHelper.writableDatabase
        return database
    }

    private fun seedVersion1StrengthSet() {
        execVersion1(
            """
            INSERT INTO workout_session
                (sessionId, routineId, planId, status, startedAtEpochMillis,
                 completedAtEpochMillis, durationSeconds, volumeKg, totalReps,
                 isHighIntensity, watchAcknowledgedAtEpochMillis)
            VALUES ('s1', NULL, NULL, 'COMPLETED', 100, 200, 1800, 0.0, 0, 0, NULL)
            """.trimIndent(),
        )
        execVersion1(
            """
            INSERT INTO session_block
                (blockId, sessionId, position, exerciseId, phaseKind, historicalExerciseName)
            VALUES ('b1', 's1', 0, 'bench-press', 'WORK', 'Barbell Bench Press')
            """.trimIndent(),
        )
        // The version-1 column list, which has no e1RM flag.
        execVersion1(
            """
            INSERT INTO strength_set
                (setId, blockId, setIndex, prescribedReps, prescribedLoadKg,
                 completedReps, completedLoadKg, rir, isCompleted, isLoadPr)
            VALUES ('set1', 'b1', 0, 8, 60.0, 8, 60.0, 0.0, 1, 1)
            """.trimIndent(),
        )
    }

    /** Runs a statement against the version-1 file, before any migration. */
    private fun execVersion1(sql: String) {
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, 0)
        try {
            db.execSQL(sql)
        } finally {
            db.close()
        }
    }

    /**
     * Every statement the version-1 database needs: each table, then each of its
     * indices. Room exports indices separately from the `CREATE TABLE`, and its
     * schema validation compares them, so omitting them makes a faithful
     * migration look broken.
     */
    private fun version1CreateStatements(): List<String> =
        version1Entities().flatMap { entity ->
            val statements = mutableListOf(substitute(entity, entity.getString("createSql")))
            val indices = entity.optJSONArray("indices")
            for (i in 0 until (indices?.length() ?: 0)) {
                statements += substitute(entity, indices!!.getJSONObject(i).getString("createSql"))
            }
            statements
        }

    private fun version1CreateStatement(tableName: String): String =
        version1Entities()
            .first { it.getString("tableName") == tableName }
            .let { substitute(it, it.getString("createSql")) }

    /**
     * Room's exported schema writes the table name as a `${TABLE_NAME}`
     * placeholder that the generated database code substitutes. Executing the
     * exported SQL verbatim would create a table literally named
     * `${TABLE_NAME}` and leave the real tables missing.
     */
    private fun substitute(
        entity: JSONObject,
        sql: String,
    ): String = sql.replace("\${TABLE_NAME}", entity.getString("tableName"))

    private fun version1Entities(): List<JSONObject> {
        val entities = JSONObject(version1SchemaJson()).getJSONObject("database").getJSONArray("entities")
        return (0 until entities.length()).map { entities.getJSONObject(it) }
    }

    /** Spec 18.2: Room's exported schema is published as a test asset. */
    private fun version1SchemaJson(): String =
        context.assets
            .open("${PulseCoachDatabase::class.java.name}/1.json")
            .bufferedReader()
            .use { it.readText() }

    private fun identityHash(version: Int): String {
        val json =
            if (version == 1) {
                version1SchemaJson()
            } else {
                context.assets
                    .open("${PulseCoachDatabase::class.java.name}/2.json")
                    .bufferedReader()
                    .use { it.readText() }
            }
        return JSONObject(json).getJSONObject("database").getString("identityHash")
    }

    private fun tableNames(): List<String> {
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, 0)
        return try {
            readRows(db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null))
        } finally {
            db.close()
        }
    }

    private fun tableNamesAfterMigrating(): List<String> =
        readRows(
            migrate()
                .openHelper.writableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'table'"),
        )

    private fun PulseCoachDatabase.rawQuery(sql: String) = openHelper.writableDatabase.query(sql)

    private fun PulseCoachDatabase.columnsOf(table: String): List<String> =
        readRows(openHelper.writableDatabase.query("PRAGMA table_info(`$table`)"))

    /** Flattens a cursor to one pipe-separated string per row, for comparison. */
    private fun readRows(cursor: android.database.Cursor): List<String> {
        val rows = mutableListOf<String>()
        try {
            while (cursor.moveToNext()) {
                rows +=
                    (0 until cursor.columnCount).joinToString("|") { index ->
                        if (cursor.getType(index) == android.database.Cursor.FIELD_TYPE_NULL) {
                            "null"
                        } else {
                            cursor.getString(index)
                        }
                    }
            }
        } finally {
            cursor.close()
        }
        return rows
    }
}
