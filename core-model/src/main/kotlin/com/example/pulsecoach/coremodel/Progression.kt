package com.example.pulsecoach.coremodel

/**
 * Progression policy vocabulary and the strength-decision result types.
 *
 * Spec 11.3 and spec 25 define the policies. Contracts 7.1 defines policy
 * selection and decision output.
 *
 * Only `OFF`, `LINEAR`, and `DELOAD-capable linear` are enabled in the MVP;
 * the remaining identifiers are persisted now so that the database schema does
 * not need an incompatible migration later (contracts 7 closing note).
 */
enum class ProgressionPolicy {
    OFF,
    LINEAR,
    GREYSKULL,
    DOUBLE_PROGRESSION,
    UNLOADED_BODYWEIGHT,
    TIMED,
}

/** Spec 25: "Each decision returns FIRST, UP, HOLD, DELOAD, or OFF". */
enum class ProgressionKind { FIRST, UP, HOLD, DELOAD, OFF }

/**
 * Spec 11.3 / contracts 7.1: the decision output.
 *
 * The reason is a stable code plus arguments, never pre-rendered prose, so the
 * phone can localise it and the tests can assert on it (spec 20.23).
 */
data class ProgressionProposal(
    val policy: ProgressionPolicy,
    val kind: ProgressionKind,
    val targetLoadKg: Double? = null,
    val targetReps: Int? = null,
    val targetSeconds: Int? = null,
    val targetSetCount: Int? = null,
    val reasonCode: ProgressionReasonCode,
    val reasonArguments: Map<String, String> = emptyMap(),
    val policyVersion: Int = 1,
    val sourceSessionId: String? = null,
    val previousTargetLoadKg: Double? = null,
    val previousTargetReps: Int? = null,
    val previousTargetSeconds: Int? = null,
) {
    /** Spec 20.23: every proposal is auditable end to end. */
    val isAuditable: Boolean get() = reasonCode != ProgressionReasonCode.UNKNOWN
}

/**
 * Stable reason codes. Spec 11.2.6 requires machine-readable codes and a
 * separate user-readable rationale; these are the machine-readable half.
 */
enum class ProgressionReasonCode {
    FIRST_SESSION_BASELINE,
    SUCCESS_ADD_INCREMENT,
    SUCCESS_DOUBLE_INCREMENT,
    MISS_HOLD,
    MISSES_DELOAD,
    PROGRESSION_OFF,
    INVALID_POLICY_FOR_MODE,
    SUCCESS_AT_TOP_RESET_REPS,
    MISS_HOLD_REDUCE_REPS,
    SUCCESS_AT_MAX_REPS_ADD_SET,
    AT_SET_CAP_HOLD,
    ADDED_LOAD_DETECTED,
    LEGACY_NO_TARGET,
    INSUFFICIENT_HISTORY,
    UNKNOWN,
}

/** Spec 11.3 rule 4: equipment/profile increment configuration. */
enum class IncrementUnit { KILOGRAMS, POUNDS }

/**
 * Spec 25.2 and contracts 7.3: heavy lower-body groups use a larger default
 * increment. Spec 25.2: "Default increments are equipment/profile
 * configuration, never inferred from display units."
 */
object IncrementDefaults {
    private val HEAVY_GROUPS =
        setOf(
            BodyPart.UPPER_LEGS,
            BodyPart.LOWER_LEGS,
            BodyPart.BACK,
            BodyPart.HIPS,
            BodyPart.GLUTES,
        )

    const val HEAVY_KG = 5.0
    const val STANDARD_KG = 2.5
    const val HEAVY_LB = 10.0
    const val STANDARD_LB = 5.0

    /** Contracts 7.3: "Timed increment defaults to 5 seconds." */
    const val TIMED_SECONDS = 5

    /**
     * Contracts 7.3: "Exercise-specific positive increment overrides the
     * default." An unknown exercise falls back to the non-heavy increment.
     */
    fun loadIncrementKg(
        bodyPart: BodyPart?,
        exerciseIncrementOverrideKg: Double? = null,
    ): Double {
        if (exerciseIncrementOverrideKg != null && exerciseIncrementOverrideKg > 0.0) {
            return exerciseIncrementOverrideKg
        }
        return if (bodyPart != null && bodyPart in HEAVY_GROUPS) HEAVY_KG else STANDARD_KG
    }

    fun loadIncrementPounds(bodyPart: BodyPart?): Double =
        if (bodyPart != null && bodyPart in HEAVY_GROUPS) HEAVY_LB else STANDARD_LB
}

/**
 * Spec 25.2 / contracts 7.3: deload arithmetic.
 *
 * Factor 0.9, snapped to the nearest available increment, subtracting one
 * increment when snapping would not reduce the target, never below one
 * increment.
 */
object DeloadCalculator {
    const val FACTOR = 0.9

    fun deload(
        currentTarget: Double,
        increment: Double,
    ): Double {
        require(increment > 0.0) { "Increment must be positive, was $increment" }
        require(currentTarget > 0.0) { "Current target must be positive, was $currentTarget" }

        val scaled = currentTarget * FACTOR
        var snapped = roundToIncrement(scaled, increment)

        // Contracts 7.3: "If snapping would not reduce load, subtract one increment."
        if (snapped >= currentTarget) {
            snapped -= increment
        }

        // Contracts 7.3: "Never deload below one increment."
        return snapped.coerceAtLeast(increment)
    }

    /**
     * Spec 25.3 Timed progression: "three consecutive misses reduce the target
     * by 10% and snap to 5 seconds".
     */
    fun deloadSeconds(
        currentSeconds: Int,
        incrementSeconds: Int = IncrementDefaults.TIMED_SECONDS,
    ): Int {
        require(currentSeconds > 0) { "Current target must be positive, was $currentSeconds" }
        require(incrementSeconds > 0) { "Increment must be positive, was $incrementSeconds" }
        val scaled = (currentSeconds * FACTOR).toInt()
        val snapped = (scaled / incrementSeconds) * incrementSeconds
        val reduced = if (snapped >= currentSeconds) snapped - incrementSeconds else snapped
        return reduced.coerceAtLeast(incrementSeconds)
    }
}
