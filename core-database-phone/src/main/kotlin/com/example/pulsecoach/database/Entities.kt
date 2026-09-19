package com.example.pulsecoach.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Spec 10.1: the phone Room tables.
 *
 * Only the tables the MVP actually writes are modelled here: the profile,
 * preferences, the exercise catalogue, routines and their prescriptions, plan
 * snapshots, sessions with their blocks and sets, metric samples, cue logs, and
 * the import/sync receipts that make ingest idempotent (spec 18.2).
 *
 * All timestamps are UTC instants stored as epoch milliseconds (spec 10.1: "All
 * timestamps are UTC `Instant`"). Durations and distances are SI base units.
 *
 * A plain block comment rather than KDoc: this describes the file, and KDoc
 * attaches to a declaration. Written as KDoc it became a "dangling" comment that
 * a reader could mistake for documentation of the entity below it.
 */

/** Spec 10.1: "one local profile and zone configuration." */
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val profileId: String,
    val displayName: String?,
    val trainingGoal: String,
    val experienceLevel: String,
    /** Spec 10.1 / spec 8.2: the zone boundaries, as a JSON-encoded map. */
    val zoneConfigurationJson: String?,
    val updatedAtEpochMillis: Long,
)

/** Spec 10.1: "voice, units, Health Connect, retention." */
@Entity(tableName = "preferences")
data class PreferencesEntity(
    @PrimaryKey val preferenceKey: String,
    val value: String,
    val updatedAtEpochMillis: Long,
)

/**
 * Spec 10.1: "stable exercise ID, names, muscles, equipment, laterality,
 * instructions, source, source version, and active/tombstone status."
 */
@Entity(tableName = "exercise_catalog")
data class ExerciseEntity(
    @PrimaryKey val exerciseId: String,
    val canonicalName: String,
    val primaryMuscle: String?,
    val bodyPart: String?,
    val equipment: String?,
    val isPerSide: Boolean,
    val instructions: String?,
    val source: String,
    val sourceVersion: Int,
    val defaultMode: String,
    /** Spec 10.3: a tombstone, not a delete — history keeps its snapshot. */
    val deletedAtEpochMillis: Long?,
    val updatedAtEpochMillis: Long,
)

/** Spec 10.1: "routine identity, defaults, version, and deletion state." */
@Entity(tableName = "routine_template")
data class RoutineTemplateEntity(
    @PrimaryKey val routineId: String,
    val name: String,
    val defaultProgressionPolicy: String?,
    val version: Int,
    val deletedAtEpochMillis: Long?,
    val updatedAtEpochMillis: Long,
)

/**
 * Spec 10.1 / spec 18.2: "Routine edits do not alter completed prescription
 * snapshots."
 *
 * The row is immutable once written: editing a routine writes a new version
 * rather than mutating this one.
 */
@Entity(
    tableName = "exercise_prescription",
    foreignKeys = [
        ForeignKey(
            entity = RoutineTemplateEntity::class,
            parentColumns = ["routineId"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("routineId")],
)
data class ExercisePrescriptionEntity(
    @PrimaryKey val prescriptionId: String,
    val routineId: String,
    val exerciseId: String,
    val position: Int,
    val setCount: Int,
    val targetReps: Int?,
    val targetSeconds: Int?,
    val targetLoadKg: Double?,
    val restSeconds: Int?,
    val supersetGroupId: String?,
    val progressionPolicy: String?,
    /** Spec 18.2: the snapshot version this row belongs to. */
    val version: Int,
)

/**
 * Spec 10.1: "immutable accepted plans." Named `plan_snapshot` in the spec; the
 * table name is kept verbatim so a spec reader can match them.
 */
@Entity(tableName = "plan_snapshot")
data class PlanSnapshotEntity(
    @PrimaryKey val planId: String,
    val routineId: String?,
    val planJson: String,
    val version: Int,
    /** Spec 18.3: "a plan must be acknowledged before it can be started." */
    val acknowledgedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
)

/** Spec 10.1: "completed and aborted session summary." */
@Entity(
    tableName = "workout_session",
    indices = [Index("completedAtEpochMillis"), Index("routineId")],
)
data class WorkoutSessionEntity(
    @PrimaryKey val sessionId: String,
    val routineId: String?,
    val planId: String?,
    val status: String,
    val startedAtEpochMillis: Long,
    val completedAtEpochMillis: Long?,
    /**
     * Spec 10.1 / contracts 12.1: "Unknown duration is omitted rather than
     * displayed as zero." Nullable, and null means unknown — never 0.
     */
    val durationSeconds: Long?,
    val volumeKg: Double,
    val totalReps: Int,
    val isHighIntensity: Boolean,
    /** Spec 10.2: acknowledged watch sessions are the deletable ones. */
    val watchAcknowledgedAtEpochMillis: Long?,
)

/** Spec 10.1: "block-level results." */
@Entity(
    tableName = "session_block",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId")],
)
data class SessionBlockEntity(
    @PrimaryKey val blockId: String,
    val sessionId: String,
    val position: Int,
    val exerciseId: String,
    val phaseKind: String,
    /** Spec 10.1: the historical name, so a deleted exercise still renders. */
    val historicalExerciseName: String,
)

/** Spec 10.1: "prescribed and completed load, repetitions, RIR, and PR flags." */
@Entity(
    tableName = "strength_set",
    foreignKeys = [
        ForeignKey(
            entity = SessionBlockEntity::class,
            parentColumns = ["blockId"],
            childColumns = ["blockId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("blockId")],
)
data class StrengthSetEntity(
    @PrimaryKey val setId: String,
    val blockId: String,
    val setIndex: Int,
    val prescribedReps: Int?,
    val prescribedLoadKg: Double?,
    val completedReps: Int?,
    val completedLoadKg: Double?,
    /** Spec 10.1 / contracts 8: RIR 0..10 in 0.5 steps; 0 is a valid value. */
    val rir: Double?,
    val isCompleted: Boolean,
    val isLoadPr: Boolean,
    /**
     * Contracts 9: a load PR and an e1RM PR are independent records.
     *
     * The default matches the migration exactly, so a database created fresh
     * and a database migrated from version 1 have byte-identical schemas.
     */
    @ColumnInfo(defaultValue = "0")
    val isEstimatedOneRepMaxPr: Boolean,
)

/** Spec 10.1: "bounded raw samples." */
@Entity(
    tableName = "metric_sample",
    indices = [Index("sessionId"), Index("recordedAtEpochMillis")],
)
data class MetricSampleEntity(
    @PrimaryKey val sampleId: String,
    val sessionId: String,
    val metricKind: String,
    val value: Double,
    val unit: String,
    val recordedAtEpochMillis: Long,
    val sourceTimestampEpochMillis: Long,
)

/** Spec 10.1: "cue outcome and playback status." */
@Entity(
    tableName = "cue_log",
    indices = [Index("sessionId")],
)
data class CueLogEntity(
    @PrimaryKey val cueId: String,
    val sessionId: String,
    val sequence: Long,
    val kind: String,
    val priorityRank: Int,
    val spokenAtEpochMillis: Long?,
    val outcome: String,
    val createdAtEpochMillis: Long,
)

/** Spec 10.1: "source, source record ID, content fingerprint, and outcome." */
@Entity(
    tableName = "import_receipt",
    indices = [Index(value = ["source", "sourceRecordId"], unique = true)],
)
data class ImportReceiptEntity(
    @PrimaryKey val receiptId: String,
    val source: String,
    val sourceRecordId: String,
    val contentFingerprint: String,
    val outcome: String,
    val createdAtEpochMillis: Long,
)

/**
 * Spec 10.1 / spec 18.2: "idempotency and acknowledgement state."
 *
 * The unique index on the idempotency key is what actually enforces "ingest of
 * the same completed session twice is idempotent": a duplicate insert cannot
 * create a second row.
 */
@Entity(
    tableName = "sync_receipt",
    indices = [Index(value = ["idempotencyKey"], unique = true)],
)
data class SyncReceiptEntity(
    @PrimaryKey val receiptId: String,
    val idempotencyKey: String,
    val entityKind: String,
    val entityId: String,
    val acknowledgedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
)
