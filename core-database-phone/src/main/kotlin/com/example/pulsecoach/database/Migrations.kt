package com.example.pulsecoach.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Spec 10.1 / spec 18.2: schema migrations.
 *
 * Spec 18.2 requires that "every migration preserves existing rows", so the only
 * migration in the MVP is purely additive: it adds a column and backfills it,
 * and it never drops or recreates a table. A destructive migration would satisfy
 * Room's version check while silently destroying the user's history, which is
 * exactly what the spec forbids.
 */
object Migrations {
    /** The column added by [MIGRATION_1_2]. */
    const val COLUMN_IS_ESTIMATED_ONE_REP_MAX_PR = "isEstimatedOneRepMaxPr"

    /**
     * Version 1 → 2: tracks estimated-1RM personal records separately from
     * absolute-load records (contracts 9: "A load PR and e1RM PR are
     * independent").
     *
     * `strength_set` gains `isEstimatedOneRepMaxPr`, defaulting to 0 for every
     * existing row so no historical set is retroactively claimed as a record.
     */
    val MIGRATION_1_2: Migration =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Additive only: a NOT NULL column needs a default to be valid for
                // the rows already present.
                db.execSQL(
                    "ALTER TABLE `strength_set` ADD COLUMN `$COLUMN_IS_ESTIMATED_ONE_REP_MAX_PR` " +
                        "INTEGER NOT NULL DEFAULT 0",
                )

                // Spec 10.1: record that the data-policy version moved with the
                // schema, so a later migration can tell how far a device has come.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schema_metadata` (" +
                        "`key` TEXT NOT NULL PRIMARY KEY, " +
                        "`value` TEXT NOT NULL)",
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO `schema_metadata` (`key`, `value`) " +
                        "VALUES ('dataPolicyVersion', '2')",
                )
            }
        }

    /** Applied in order; Room requires the chain to be contiguous. */
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
