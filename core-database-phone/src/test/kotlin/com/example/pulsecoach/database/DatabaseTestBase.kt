package com.example.pulsecoach.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/**
 * Spec 10.1: a real Room database on the Android runtime, hosted by Robolectric.
 *
 * An in-memory database is used rather than a fake DAO because the behaviour
 * under test *is* SQL behaviour: unique constraints for idempotency, foreign-key
 * cascades for deletion, and migration row preservation cannot be verified
 * against a hand-written map.
 */
@RunWith(RobolectricTestRunner::class)
abstract class DatabaseTestBase {
    protected lateinit var database: PulseCoachDatabase

    /** A fixed instant so retention cutoffs are exact rather than approximate. */
    protected val now: Instant = Instant.parse("2026-09-15T12:00:00Z")

    @Before
    fun openDatabase() {
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    PulseCoachDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    // ---------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------

    protected fun session(
        id: String,
        status: String = SessionStatusNames.COMPLETED,
        completedAt: Instant? = now,
        durationSeconds: Long? = 1_800,
        watchAcknowledgedAt: Instant? = null,
        isHighIntensity: Boolean = false,
        routineId: String? = null,
    ) = WorkoutSessionEntity(
        sessionId = id,
        routineId = routineId,
        planId = null,
        status = status,
        startedAtEpochMillis = (completedAt ?: now).minusSeconds(1_800).toEpochMilli(),
        completedAtEpochMillis = completedAt?.toEpochMilli(),
        durationSeconds = durationSeconds,
        volumeKg = 1_000.0,
        totalReps = 30,
        isHighIntensity = isHighIntensity,
        watchAcknowledgedAtEpochMillis = watchAcknowledgedAt?.toEpochMilli(),
    )

    protected fun block(
        id: String,
        sessionId: String,
        position: Int = 0,
        exerciseId: String = "bench-press",
    ) = SessionBlockEntity(
        blockId = id,
        sessionId = sessionId,
        position = position,
        exerciseId = exerciseId,
        phaseKind = "WORK",
        historicalExerciseName = "Barbell Bench Press",
    )

    protected fun strengthSet(
        id: String,
        blockId: String,
        setIndex: Int = 0,
        completedReps: Int? = 8,
        completedLoadKg: Double? = 60.0,
        isCompleted: Boolean = true,
    ) = StrengthSetEntity(
        setId = id,
        blockId = blockId,
        setIndex = setIndex,
        prescribedReps = 8,
        prescribedLoadKg = 60.0,
        completedReps = completedReps,
        completedLoadKg = completedLoadKg,
        rir = 2.0,
        isCompleted = isCompleted,
        isLoadPr = false,
        isEstimatedOneRepMaxPr = false,
    )

    protected fun exercise(
        id: String,
        deletedAt: Instant? = null,
    ) = ExerciseEntity(
        exerciseId = id,
        canonicalName = "Barbell Bench Press",
        primaryMuscle = "PECTORALIS_MAJOR",
        bodyPart = "CHEST",
        equipment = "BARBELL",
        isPerSide = false,
        instructions = "Press the bar.",
        source = "BUILT_IN",
        sourceVersion = 1,
        defaultMode = "REPS",
        deletedAtEpochMillis = deletedAt?.toEpochMilli(),
        updatedAtEpochMillis = now.toEpochMilli(),
    )

    protected fun routine(
        id: String,
        version: Int = 1,
        deletedAt: Instant? = null,
    ) = RoutineTemplateEntity(
        routineId = id,
        name = "Push Day",
        defaultProgressionPolicy = "LINEAR",
        version = version,
        deletedAtEpochMillis = deletedAt?.toEpochMilli(),
        updatedAtEpochMillis = now.toEpochMilli(),
    )

    protected fun prescription(
        id: String,
        routineId: String,
        version: Int = 1,
        position: Int = 0,
        targetReps: Int = 8,
    ) = ExercisePrescriptionEntity(
        prescriptionId = id,
        routineId = routineId,
        exerciseId = "bench-press",
        position = position,
        setCount = 3,
        targetReps = targetReps,
        targetSeconds = null,
        targetLoadKg = 60.0,
        restSeconds = 90,
        supersetGroupId = null,
        progressionPolicy = "LINEAR",
        version = version,
    )

    protected fun syncReceipt(
        key: String,
        entityId: String = "session-1",
    ) = SyncReceiptEntity(
        receiptId = "receipt-$key",
        idempotencyKey = key,
        entityKind = "COMPLETED_SESSION",
        entityId = entityId,
        acknowledgedAtEpochMillis = null,
        createdAtEpochMillis = now.toEpochMilli(),
    )
}
