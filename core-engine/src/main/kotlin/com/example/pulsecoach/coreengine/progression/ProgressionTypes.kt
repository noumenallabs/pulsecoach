package com.example.pulsecoach.coreengine.progression

import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.IncrementUnit
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.SetMode
import java.time.Instant

/**
 * Contracts 7.1: `exercise override > routine default > mode default`, with an
 * invalid policy for the mode resolving to `OFF`.
 *
 * Selection is separated from the engine because the phone needs to explain the
 * choice in the policy editor without evaluating any history.
 */
object ProgressionPolicyResolver {
    /**
     * Contracts 7.1: "Reps default: `LINEAR`. Timed default: `OFF`. Cardio:
     * `OFF` only."
     */
    fun modeDefault(mode: SetMode): ProgressionPolicy =
        when (mode) {
            SetMode.REPS -> ProgressionPolicy.LINEAR
            SetMode.TIMED -> ProgressionPolicy.OFF
            SetMode.CARDIO -> ProgressionPolicy.OFF
        }

    /**
     * Resolves the effective policy, demoting anything illegal for the mode to
     * `OFF` rather than failing: contracts 7.1 asks for `OFF`, and a user must
     * never be blocked from starting a workout by a stale setting.
     */
    fun resolve(
        exerciseOverride: ProgressionPolicy?,
        routineDefault: ProgressionPolicy?,
        mode: SetMode,
    ): ProgressionPolicy {
        val candidate =
            exerciseOverride
                ?: routineDefault
                ?: modeDefault(mode)
        return if (isValidFor(candidate, mode)) candidate else ProgressionPolicy.OFF
    }

    /**
     * Contracts 7.1: `Timed` accepts `OFF` and `TIME`; `Cardio` accepts `OFF`
     * only; `Reps` accepts every load and repetition policy.
     */
    fun isValidFor(
        policy: ProgressionPolicy,
        mode: SetMode,
    ): Boolean =
        when (mode) {
            SetMode.CARDIO -> policy == ProgressionPolicy.OFF
            SetMode.TIMED -> policy == ProgressionPolicy.OFF || policy == ProgressionPolicy.TIMED
            SetMode.REPS -> policy != ProgressionPolicy.TIMED
        }
}

/**
 * Contracts 7.2: one logged session's evidence for a single exercise.
 *
 * This is deliberately a flat, storage-agnostic shape. The phone has to build
 * it from the session tables, and the engine must not know about those tables;
 * keeping the boundary here is what makes the engine testable without a
 * database.
 */
data class ExerciseSessionRecord(
    val sessionId: String,
    val at: Instant,
    val mode: SetMode,
    val bodyPart: BodyPart?,
    val prescribedSetCount: Int,
    val targetReps: Int?,
    val targetSeconds: Int?,
    val targetLoadKg: Double?,
    /** Repetitions completed per set, in order. Empty for a timed session. */
    val completedReps: List<Int> = emptyList(),
    val completedSetCount: Int = completedReps.size,
    /** Hold durations in seconds, in order. Empty for a reps session. */
    val completedHoldSeconds: List<Int> = emptyList(),
    /**
     * Spec 25 / contracts 9: a working weight the user explicitly confirmed.
     * Excluded from one-rep-max estimation.
     */
    val confirmedWorkingWeightKg: Double? = null,
) {
    init {
        require(prescribedSetCount >= 0) { "prescribedSetCount must not be negative" }
        require(completedSetCount >= 0) { "completedSetCount must not be negative" }
    }

    /** Contracts 7.2: the lowest completed repetition count, or null if none. */
    val lowestCompletedReps: Int? get() = completedReps.minOrNull()

    /** Contracts 7.2: the highest completed repetition count, or null if none. */
    val highestCompletedReps: Int? get() = completedReps.maxOrNull()

    /** Contracts 7.5: Greyskull looks only at the final set. */
    val finalSetReps: Int? get() = completedReps.lastOrNull()

    /**
     * Contracts 7.2: "For legacy entries without one, use the current
     * prescription as fallback" — a record with no target at all cannot be
     * judged and is treated as legacy.
     */
    val hasUsableTarget: Boolean
        get() =
            when (mode) {
                SetMode.REPS -> (targetReps ?: 0) > 0
                SetMode.TIMED -> (targetSeconds ?: 0) > 0
                SetMode.CARDIO -> false
            }
}

/**
 * The prescription being decided for. Its fields are the *base* targets; a
 * decision may override some of them, and `OFF`/`FIRST` leave them untouched.
 */
data class ProgressionRequest(
    val policy: ProgressionPolicy,
    val mode: SetMode,
    val bodyPart: BodyPart?,
    val prescribedSetCount: Int,
    val targetReps: Int?,
    val targetSeconds: Int?,
    val targetLoadKg: Double?,
    val incrementUnit: IncrementUnit = IncrementUnit.KILOGRAMS,
    val exerciseIncrementOverrideKg: Double? = null,
    /** Contracts 10 / 25.3: per-side work progresses in multiples of two. */
    val isPerSide: Boolean = false,
    /** Contracts 7.6: the bottom of a double-progression range, if configured. */
    val minimumReps: Int? = null,
    /** Contracts 7.7: the repetition ceiling for unloaded bodyweight work. */
    val maximumBodyweightReps: Int? = null,
)

/** Spec 25.2 / contracts 7.9: which target fields a policy is allowed to write. */
data class ProgressionFields(
    val load: Boolean = false,
    val reps: Boolean = false,
    val seconds: Boolean = false,
    val setCount: Boolean = false,
) {
    companion object {
        val NONE = ProgressionFields()

        /** A load policy writes load and repetitions, never seconds or sets. */
        val LOAD_AND_REPS = ProgressionFields(load = true, reps = true)

        val LOAD_ONLY = ProgressionFields(load = true)

        /** The unloaded-bodyweight policy writes repetitions and set count. */
        val REPS_AND_SETS = ProgressionFields(reps = true, setCount = true)

        val SECONDS_ONLY = ProgressionFields(seconds = true)

        val ALL = ProgressionFields(load = true, reps = true, seconds = true, setCount = true)
    }
}

/**
 * Contracts 7.9: a target as it currently stands on a created session.
 *
 * Separate from `ProgressionRequest` because application is about not shrinking
 * what already exists, which is a different question from what the policy wants.
 */
data class TargetSnapshot(
    val loadKg: Double?,
    val reps: Int?,
    val seconds: Int?,
    val setCount: Int,
)
