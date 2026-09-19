package com.example.pulsecoach.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Spec 10.1 / spec 18.2: the phone DAOs.
 *
 * Every write that participates in sync is idempotent, because the watch may
 * legitimately retransmit anything it has not had acknowledged (spec 9.4.7).
 */
@Dao
interface ProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(profile: UserProfileEntity)

    @Query("SELECT * FROM user_profile LIMIT 1")
    fun current(): UserProfileEntity?

    @Query("DELETE FROM user_profile")
    fun deleteAll()
}

@Dao
interface PreferencesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(preference: PreferencesEntity)

    @Query("SELECT * FROM preferences WHERE preferenceKey = :key")
    fun byKey(key: String): PreferencesEntity?

    @Query("DELETE FROM preferences")
    fun deleteAll()
}

@Dao
interface ExerciseDao {
    /** Spec 18.2: re-ingesting the same definition replaces rather than duplicates. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(exercises: List<ExerciseEntity>)

    @Query("SELECT * FROM exercise_catalog WHERE exerciseId = :id")
    fun byId(id: String): ExerciseEntity?

    /** Spec 10.3: a tombstoned definition is still readable, just marked deleted. */
    @Query("SELECT * FROM exercise_catalog WHERE deletedAtEpochMillis IS NOT NULL")
    fun tombstoned(): List<ExerciseEntity>

    @Query("SELECT COUNT(*) FROM exercise_catalog")
    fun count(): Int
}

@Dao
interface RoutineDao {
    /**
     * Spec 18.2: a routine is updated in place rather than replaced.
     *
     * `OnConflictStrategy.REPLACE` would DELETE the existing row first, and the
     * `exercise_prescription` foreign key cascades on delete — so saving a
     * routine would silently wipe every prescription attached to it, including
     * the historical versions that old sessions still reference. An explicit
     * upsert updates the single row and leaves its children alone.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIfAbsent(routine: RoutineTemplateEntity): Long

    @Query(
        """
        UPDATE routine_template
           SET name = :name,
               defaultProgressionPolicy = :policy,
               version = :version,
               deletedAtEpochMillis = :deletedAt,
               updatedAtEpochMillis = :updatedAt
         WHERE routineId = :id
        """,
    )
    fun update(
        id: String,
        name: String,
        policy: String?,
        version: Int,
        deletedAt: Long?,
        updatedAt: Long,
    ): Int

    /** Inserts a routine, or updates it in place when it already exists. */
    fun upsert(routine: RoutineTemplateEntity) {
        val inserted = insertIfAbsent(routine)
        if (inserted == -1L) {
            update(
                id = routine.routineId,
                name = routine.name,
                policy = routine.defaultProgressionPolicy,
                version = routine.version,
                deletedAt = routine.deletedAtEpochMillis,
                updatedAt = routine.updatedAtEpochMillis,
            )
        }
    }

    /**
     * Spec 18.2: "Routine edits do not alter completed prescription snapshots."
     *
     * Prescriptions are therefore never UPDATEd in place; a new version is
     * inserted and old rows are left for the version they belonged to.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertPrescriptions(prescriptions: List<ExercisePrescriptionEntity>)

    @Query("SELECT * FROM routine_template WHERE routineId = :id")
    fun byId(id: String): RoutineTemplateEntity?

    @Query("SELECT * FROM exercise_prescription WHERE routineId = :id ORDER BY position")
    fun prescriptionsFor(id: String): List<ExercisePrescriptionEntity>

    @Query("SELECT * FROM exercise_prescription WHERE routineId = :id AND version = :version ORDER BY position")
    fun prescriptionsForVersion(
        id: String,
        version: Int,
    ): List<ExercisePrescriptionEntity>

    @Query("SELECT * FROM routine_template WHERE deletedAtEpochMillis IS NULL")
    fun active(): List<RoutineTemplateEntity>
}

@Dao
interface PlanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(plan: PlanSnapshotEntity)

    @Query("SELECT * FROM plan_snapshot WHERE planId = :id")
    fun byId(id: String): PlanSnapshotEntity?

    /** Spec 18.3: the acknowledgement that unlocks starting a plan. */
    @Query("UPDATE plan_snapshot SET acknowledgedAtEpochMillis = :at WHERE planId = :id")
    fun acknowledge(
        id: String,
        at: Long,
    )

    @Query("SELECT * FROM plan_snapshot")
    fun all(): List<PlanSnapshotEntity>
}

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSession(session: WorkoutSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertBlocks(blocks: List<SessionBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSets(sets: List<StrengthSetEntity>)

    @Query("SELECT * FROM workout_session WHERE sessionId = :id")
    fun byId(id: String): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_session ORDER BY startedAtEpochMillis DESC")
    fun all(): List<WorkoutSessionEntity>

    @Query("SELECT * FROM session_block WHERE sessionId = :id ORDER BY position")
    fun blocksFor(id: String): List<SessionBlockEntity>

    @Query("SELECT * FROM strength_set WHERE blockId = :blockId ORDER BY setIndex")
    fun setsFor(blockId: String): List<StrengthSetEntity>

    /** Spec 10.3: deleting one workout removes only that workout. */
    @Query("DELETE FROM workout_session WHERE sessionId = :id")
    fun deleteById(id: String)

    /** Spec 10.3: "delete all local history." */
    @Query("DELETE FROM workout_session")
    fun deleteAll()

    @Query("SELECT COUNT(*) FROM workout_session")
    fun count(): Int
}

@Dao
interface MetricDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(samples: List<MetricSampleEntity>)

    @Query("SELECT * FROM metric_sample WHERE sessionId = :id ORDER BY recordedAtEpochMillis")
    fun forSession(id: String): List<MetricSampleEntity>

    @Query("SELECT COUNT(*) FROM metric_sample")
    fun count(): Int

    /** Spec 6.5: raw samples are retained for 30 days. */
    @Query("DELETE FROM metric_sample WHERE recordedAtEpochMillis < :cutoff")
    fun deleteOlderThan(cutoff: Long): Int
}

@Dao
interface CueLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(entries: List<CueLogEntity>)

    @Query("SELECT * FROM cue_log WHERE sessionId = :id ORDER BY sequence")
    fun forSession(id: String): List<CueLogEntity>
}

@Dao
interface ImportReceiptDao {
    /** Spec 18.2: the unique key makes a repeated import a no-op. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(receipt: ImportReceiptEntity): Long

    @Query("SELECT * FROM import_receipt WHERE source = :source AND sourceRecordId = :recordId")
    fun find(
        source: String,
        recordId: String,
    ): ImportReceiptEntity?

    @Query("SELECT COUNT(*) FROM import_receipt")
    fun count(): Int
}

@Dao
interface SyncReceiptDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(receipt: SyncReceiptEntity): Long

    @Query("SELECT * FROM sync_receipt WHERE idempotencyKey = :key")
    fun find(key: String): SyncReceiptEntity?

    @Query("UPDATE sync_receipt SET acknowledgedAtEpochMillis = :at WHERE idempotencyKey = :key")
    fun acknowledge(
        key: String,
        at: Long,
    )

    @Query("SELECT COUNT(*) FROM sync_receipt")
    fun count(): Int
}
