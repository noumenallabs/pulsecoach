package com.example.pulsecoach.database

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Spec 10.1: the phone database.
 *
 * `schema_metadata` is intentionally not a Room entity: it is created and
 * written by [Migrations] as part of the schema itself, so a migration can
 * record what it did without depending on the entity set it is migrating.
 */
@Database(
    entities = [
        UserProfileEntity::class,
        PreferencesEntity::class,
        ExerciseEntity::class,
        RoutineTemplateEntity::class,
        ExercisePrescriptionEntity::class,
        PlanSnapshotEntity::class,
        WorkoutSessionEntity::class,
        SessionBlockEntity::class,
        StrengthSetEntity::class,
        MetricSampleEntity::class,
        CueLogEntity::class,
        ImportReceiptEntity::class,
        SyncReceiptEntity::class,
    ],
    version = PulseCoachDatabase.VERSION,
    exportSchema = true,
)
abstract class PulseCoachDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao

    abstract fun preferencesDao(): PreferencesDao

    abstract fun exerciseDao(): ExerciseDao

    abstract fun routineDao(): RoutineDao

    abstract fun planDao(): PlanDao

    abstract fun sessionDao(): SessionDao

    abstract fun metricDao(): MetricDao

    abstract fun cueLogDao(): CueLogDao

    abstract fun importReceiptDao(): ImportReceiptDao

    abstract fun syncReceiptDao(): SyncReceiptDao

    companion object {
        const val NAME = "pulsecoach.db"

        /**
         * Spec 18.2: every migration must preserve existing rows, so the version
         * only moves when a migration is written alongside it.
         */
        const val VERSION = 2
    }
}
