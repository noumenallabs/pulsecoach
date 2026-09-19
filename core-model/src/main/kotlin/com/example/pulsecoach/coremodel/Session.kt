package com.example.pulsecoach.coremodel

import java.time.Instant

/*
 * Result and history model.
 *
 * Spec 6.3 fixes `LoggedSet`, `SetResult`, and `SessionExerciseSnapshot`.
 * Contracts 3.3 fixes the honesty rules: an unchecked set is distinct from a
 * completed set with zero results, mode fields never cross modes, and
 * unchecked sets contribute nothing to any aggregate.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/** Spec 6.3 `SetResult`. */
sealed interface SetResult {
    val completed: Boolean

    /** Contracts 3.3: effort can only be recorded on a reps set. */
    val effort: EffortRating? get() = null

    data class Reps(
        val loadKg: MassKg?,
        val repetitions: Int,
        override val effort: EffortRating? = null,
        override val completed: Boolean,
    ) : SetResult {
        init {
            require(repetitions >= 0) { "Repetitions must not be negative, was $repetitions" }
            require(loadKg == null || loadKg.kilograms >= 0.0) {
                "Load must not be negative, was ${loadKg?.kilograms}"
            }
        }

        /** Spec 11.3: this set's external-load volume contribution. */
        val volumeKg: Double
            get() = if (!completed) 0.0 else (loadKg?.kilograms ?: 0.0) * repetitions
    }

    data class Timed(
        val loadKg: MassKg?,
        val secondsHeld: Seconds,
        override val completed: Boolean,
    ) : SetResult {
        init {
            require(loadKg == null || loadKg.kilograms >= 0.0) {
                "Load must not be negative, was ${loadKg?.kilograms}"
            }
        }
    }

    data class Cardio(
        val minutes: Double,
        val speedKph: SpeedKph? = null,
        override val completed: Boolean,
    ) : SetResult {
        init {
            require(minutes.isFinite()) { "Cardio minutes must be finite, was $minutes" }
            require(minutes >= 0.0) { "Cardio minutes must not be negative, was $minutes" }
        }
    }
}

/** Spec 6.3 `WorkoutPhase`/session phase vocabulary. */
enum class WorkoutPhase { PREPARING, WARMUP, WORK, REST, COOLDOWN, FREE, FINISHED }

/** Spec 6.4 `SessionStatus`. */
enum class SessionStatus { CREATED, ACTIVE, PAUSED, COMPLETING, COMPLETED, ABORTED }

/**
 * Spec 6.3 `LoggedSet`.
 *
 * `prescriptionSnapshot` is the immutable target the set was logged against, so
 * a later routine edit cannot reinterpret historical success (contracts 3.3).
 */
data class LoggedSet(
    val setId: SetId,
    val sessionId: SessionId,
    val blockId: BlockId,
    val setIndex: Int,
    val prescriptionSnapshot: SetTarget,
    val result: SetResult? = null,
    val completedAt: Instant? = null,
) {
    init {
        require(setIndex >= 0) { "setIndex must not be negative, was $setIndex" }
    }

    /**
     * Contracts 3.3: "`completed=false` is distinct from a completed set with
     * zero/short results."
     */
    val isCompleted: Boolean get() = result?.completed == true

    val isUnchecked: Boolean get() = result == null || result?.completed == false
}

/** Spec 11.3 / contracts 9: how a record was set. */
enum class RecordKind { ABSOLUTE_LOAD, ESTIMATED_ONE_REP_MAX }

/** Spec 11.3 `ProgressionDecision` projection stored on a session exercise. */
data class ProgressionDecision(
    val policy: ProgressionPolicy,
    val kind: ProgressionKind,
    val targetLoadKg: Double? = null,
    val targetReps: Int? = null,
    val targetSeconds: Int? = null,
    val targetSetCount: Int? = null,
    val reasonCode: String,
    val reasonArguments: Map<String, String> = emptyMap(),
    val policyVersion: Int = 1,
    val sourceSessionId: String? = null,
) {
    init {
        require(reasonCode.isNotBlank()) { "A progression decision requires a reason code" }
    }
}

/**
 * Spec 6.3 `SessionExerciseSnapshot`.
 *
 * `historicalName` preserves readability after the definition is deleted
 * (spec 6.1, contracts 3.1).
 *
 * Constructed through [of] so the set list is defensively copied; the
 * constructor stays public because the engine legitimately derives new
 * snapshots with `copy()` during set editing (Kotlin 2.3 will reject
 * `copy()` on a non-public constructor).
 */
data class SessionExerciseSnapshot(
    val exerciseId: ExerciseId,
    val historicalName: String,
    val prescription: ExercisePrescription,
    val progressionDecision: ProgressionDecision?,
    val sets: List<LoggedSet>,
    val confirmedWorkingWeightKg: MassKg?,
    val mode: SetMode,
) {
    init {
        require(historicalName.isNotBlank()) { "A session exercise requires a historical name" }
    }

    /** Contracts 3.3: "Removing sets cannot reduce an exercise below one set." */
    val completedSetCount: Int get() = sets.count { it.isCompleted }
    val hasAnyCompletedSet: Boolean get() = sets.any { it.isCompleted }

    /**
     * Contracts 3.3: "Reps volume is the sum of `weight * reps` for completed
     * reps sets only. Timed, cardio, and unloaded bodyweight sets add zero."
     * Per-side sets need no multiplier because the total is stored.
     */
    val repsVolumeKg: Double
        get() = sets.sumOf { (it.result as? SetResult.Reps)?.volumeKg ?: 0.0 }

    /** Copies the caller's set list so the snapshot cannot be mutated in place. */
    fun frozen(): SessionExerciseSnapshot = copy(sets = sets.toList())

    companion object {
        fun of(
            exerciseId: ExerciseId,
            historicalName: String,
            prescription: ExercisePrescription,
            sets: List<LoggedSet>,
            progressionDecision: ProgressionDecision? = null,
            confirmedWorkingWeightKg: MassKg? = null,
            mode: SetMode = prescription.mode,
        ): SessionExerciseSnapshot =
            SessionExerciseSnapshot(
                exerciseId = exerciseId,
                historicalName = historicalName,
                prescription = prescription,
                progressionDecision = progressionDecision,
                sets = sets.toList(),
                confirmedWorkingWeightKg = confirmedWorkingWeightKg,
                mode = mode,
            )
    }
}

/** Spec 6.3 `ActiveSession` with the engine's checkpoint fields. */
data class ActiveSession(
    val sessionId: SessionId,
    val plan: WorkoutPlanSnapshot,
    val status: SessionStatus,
    val blockIndex: Int,
    val repetitionIndex: Int? = null,
    val phase: WorkoutPhase,
    val phaseStartedElapsedMs: ElapsedMillis,
    val pausedDurationMs: ElapsedMillis = ElapsedMillis(0),
    val lastEventSequence: Long = 0,
    val lastMetricAt: Instant? = null,
    val exercises: List<SessionExerciseSnapshot> = emptyList(),
    val pausedAtElapsedMs: ElapsedMillis? = null,
    val completedAt: Instant? = null,
    /**
     * Spec 8.1: the signed adjustment applied to the current phase by the rest
     * controls. Extending a rest adds to it; reducing a rest subtracts. It is
     * explicit rather than folded into the phase anchor so that the adjustment
     * is auditable and survives a checkpoint round-trip.
     */
    val restExtensionMs: ElapsedMillis = ElapsedMillis(0),
) {
    init {
        require(blockIndex >= 0) { "blockIndex must not be negative, was $blockIndex" }
        require(lastEventSequence >= 0) { "lastEventSequence must not be negative" }
    }

    val currentBlock: WorkoutBlock? get() = plan.blocks.getOrNull(blockIndex)

    /** Spec 7: a completed or aborted session cannot return to active. */
    val isTerminal: Boolean
        get() = status == SessionStatus.COMPLETED || status == SessionStatus.ABORTED
}

/**
 * Spec 6.4 / contracts 4.8: the immutable completed record.
 *
 * Constructed via [of] so the caller's collections are copied: a completed
 * session is history and must not be mutable through a retained list reference
 * (spec 20.21). The constructor stays public so `copy()` remains available to
 * the persistence layer when rehydrating rows.
 */
data class CompletedSession(
    val sessionId: SessionId,
    val planId: PlanId,
    val status: SessionStatus,
    val startedAt: Instant,
    val finishedAt: Instant,
    val activeDurationMs: ElapsedMillis,
    val exercises: List<SessionExerciseSnapshot>,
    val reasonCodes: List<String>,
) {
    init {
        require(status == SessionStatus.COMPLETED || status == SessionStatus.ABORTED) {
            "A completed session must be COMPLETED or ABORTED, was $status"
        }
    }

    val totalVolumeKg: Double get() = exercises.sumOf { it.repsVolumeKg }

    val completedSetCount: Int get() = exercises.sumOf { it.completedSetCount }

    companion object {
        fun of(
            sessionId: SessionId,
            planId: PlanId,
            status: SessionStatus,
            startedAt: Instant,
            finishedAt: Instant,
            activeDurationMs: ElapsedMillis,
            exercises: List<SessionExerciseSnapshot>,
            reasonCodes: List<String> = emptyList(),
        ): CompletedSession =
            CompletedSession(
                sessionId = sessionId,
                planId = planId,
                status = status,
                startedAt = startedAt,
                finishedAt = finishedAt,
                activeDurationMs = activeDurationMs,
                exercises = exercises.toList(),
                reasonCodes = reasonCodes.toList(),
            )
    }
}

/**
 * Contracts 4.8: "filters out exercises with no completed set".
 * Used at finalization so a wholly unperformed exercise is not persisted.
 */
fun List<SessionExerciseSnapshot>.retainingPerformedExercises(): List<SessionExerciseSnapshot> =
    filter { it.hasAnyCompletedSet }
