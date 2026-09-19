package com.example.pulsecoach.coreengine.validation

import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.HeartRateZone
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutPlanSnapshot

/*
 * Plan validation.
 *
 * Spec 6.2 lists every limit. Spec 4.2 adds two more gates: a plan cannot be
 * started until its schema and engine versions are supported by the watch, and
 * an unsupported plan is rejected before sync (spec 6.2, spec 16).
 *
 * Validation is a pure function returning a result rather than throwing, so
 * the UI can present every problem at once and the caller cannot accidentally
 * treat a rejected plan as valid.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/** Everything the validator needs about the user that is not in the plan. */
data class ProfileContext(
    /** Spec 6.2: "no target zone unless the profile has a valid zone configuration". */
    val hasValidZoneConfiguration: Boolean = false,
    val availableEquipment: Set<String> = emptySet(),
) {
    companion object {
        val none = ProfileContext()
    }
}

/** Spec 6.2 limits, kept in one place so tests and UI share them. */
object PlanLimits {
    const val MIN_BLOCKS = 1
    const val MAX_BLOCKS = 30

    /** Spec 6.2: "total planned duration no more than 180 minutes". */
    const val MAX_TOTAL_MINUTES = 180

    /** Spec 6.2: "timed durations from 5 seconds to 60 minutes". */
    const val MIN_TIMED_SECONDS = 5
    const val MAX_TIMED_SECONDS = 60 * 60

    const val MIN_REPETITIONS = 1
    const val MAX_REPETITIONS = 50

    /** Spec 6.2: "strength blocks contain 1 to 10 set prescriptions". */
    const val MIN_SET_PRESCRIPTIONS = 1
    const val MAX_SET_PRESCRIPTIONS = 10

    /** Spec 6.2: intervals must be a sane repeat count. */
    const val MIN_INTERVAL_REPETITIONS = 1
    const val MAX_INTERVAL_REPETITIONS = 50
}

/** A single reason a plan is not usable. Codes are stable for logging. */
data class PlanViolation(
    val code: Code,
    val blockId: String? = null,
    val detail: String = "",
) {
    enum class Code {
        TOO_FEW_BLOCKS,
        TOO_MANY_BLOCKS,
        TOTAL_DURATION_EXCEEDED,
        TIMED_DURATION_OUT_OF_RANGE,
        REPETITIONS_OUT_OF_RANGE,
        PRESCRIPTION_COUNT_OUT_OF_RANGE,
        LOAD_NOT_POSITIVE,
        TARGET_RIR_OUT_OF_RANGE,
        UNILATERAL_TARGET_NOT_EVEN,
        ZONE_WITHOUT_CONFIGURATION,
        SUPERSET_NOT_CONSECUTIVE,
        SINGLETON_SUPERSET_GROUP,
        INTERVAL_REPETITIONS_OUT_OF_RANGE,
        INVALID_POLICY_FOR_MODE,
        MINIMUM_REPS_ABOVE_TARGET,
        BODYWEIGHT_MAXIMUM_BELOW_TARGET,
        UNSUPPORTED_SCHEMA_VERSION,
        UNSUPPORTED_ENGINE_VERSION,
        UNSUPPORTED_BLOCK_TYPE,
        EMPTY_PLAN,
    }
}

sealed interface PlanValidationResult {
    data object Valid : PlanValidationResult

    data class Invalid(
        val violations: List<PlanViolation>,
    ) : PlanValidationResult {
        init {
            require(violations.isNotEmpty()) { "An invalid result must carry at least one violation" }
        }
    }

    val isValid: Boolean get() = this is Valid

    fun violationsOrEmpty(): List<PlanViolation> = (this as? Invalid)?.violations ?: emptyList()
}

/**
 * The plan validator.
 *
 * Spec 6.2 validation list and contracts 3.2 invariants.
 */
class PlanValidator(
    /** Spec 9.4 and spec 16: the highest schema version this build understands. */
    private val supportedSchemaVersion: Int = CURRENT_SCHEMA_VERSION,
    private val supportedEngineVersion: Int = CURRENT_ENGINE_VERSION,
) {
    fun validate(
        plan: WorkoutPlanSnapshot,
        profile: ProfileContext,
    ): PlanValidationResult {
        val violations = mutableListOf<PlanViolation>()

        // --- Version gates come first: an unsupported plan must never be
        // partially evaluated and then started (spec 16).
        if (plan.schemaVersion > supportedSchemaVersion) {
            violations +=
                PlanViolation(
                    PlanViolation.Code.UNSUPPORTED_SCHEMA_VERSION,
                    detail = "plan schema ${plan.schemaVersion} exceeds supported $supportedSchemaVersion",
                )
        }
        if (plan.engineVersion > supportedEngineVersion) {
            violations +=
                PlanViolation(
                    PlanViolation.Code.UNSUPPORTED_ENGINE_VERSION,
                    detail = "plan engine ${plan.engineVersion} exceeds supported $supportedEngineVersion",
                )
        }

        if (plan.blocks.isEmpty()) {
            violations += PlanViolation(PlanViolation.Code.EMPTY_PLAN)
            return PlanValidationResult.Invalid(violations)
        }

        if (plan.blocks.size < PlanLimits.MIN_BLOCKS) {
            violations += PlanViolation(PlanViolation.Code.TOO_FEW_BLOCKS)
        }
        if (plan.blocks.size > PlanLimits.MAX_BLOCKS) {
            violations +=
                PlanViolation(
                    PlanViolation.Code.TOO_MANY_BLOCKS,
                    detail = "${plan.blocks.size} blocks exceeds ${PlanLimits.MAX_BLOCKS}",
                )
        }

        val totalMinutes = plan.totalPlannedDuration.value / 60
        if (totalMinutes > PlanLimits.MAX_TOTAL_MINUTES) {
            violations +=
                PlanViolation(
                    PlanViolation.Code.TOTAL_DURATION_EXCEEDED,
                    detail = "$totalMinutes minutes exceeds ${PlanLimits.MAX_TOTAL_MINUTES}",
                )
        }

        plan.blocks.forEachIndexed { index, block ->
            violations += validateBlock(block, plan, profile)
        }

        violations += validateSupersetAdjacency(plan)

        return if (violations.isEmpty()) {
            PlanValidationResult.Valid
        } else {
            PlanValidationResult.Invalid(violations)
        }
    }

    private fun validateBlock(
        block: WorkoutBlock,
        plan: WorkoutPlanSnapshot,
        profile: ProfileContext,
    ): List<PlanViolation> {
        val out = mutableListOf<PlanViolation>()
        val id = block.blockId.value

        when (block) {
            is WorkoutBlock.Timed -> {
                out += validateTimedDuration(id, block.durationSeconds)
                out += validateZone(id, block.targetZone, profile)
            }

            is WorkoutBlock.RepeatedInterval -> {
                if (block.repetitions !in PlanLimits.MIN_INTERVAL_REPETITIONS..PlanLimits.MAX_INTERVAL_REPETITIONS) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.INTERVAL_REPETITIONS_OUT_OF_RANGE,
                            blockId = id,
                            detail = "${block.repetitions}",
                        )
                }
                out += validateTimedDuration(id, block.workSeconds)
                // Rest may legitimately be zero between intervals.
                if (block.restSeconds.value > PlanLimits.MAX_TIMED_SECONDS) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE,
                            blockId = id,
                            detail = "rest ${block.restSeconds.value}s exceeds ${PlanLimits.MAX_TIMED_SECONDS}s",
                        )
                }
                out += validateZone(id, block.targetZone, profile)
            }

            is WorkoutBlock.ManualSet -> {
                if (block.prescriptions.size !in PlanLimits.MIN_SET_PRESCRIPTIONS..PlanLimits.MAX_SET_PRESCRIPTIONS) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.PRESCRIPTION_COUNT_OUT_OF_RANGE,
                            blockId = id,
                            detail = "${block.prescriptions.size}",
                        )
                }
                block.prescriptions.forEach { target ->
                    out += validateSetTarget(id, target, block.isPerSide)
                }
            }
        }

        return out
    }

    private fun validateTimedDuration(
        blockId: String,
        duration: Seconds,
    ): List<PlanViolation> =
        if (duration.value < PlanLimits.MIN_TIMED_SECONDS ||
            duration.value > PlanLimits.MAX_TIMED_SECONDS
        ) {
            listOf(
                PlanViolation(
                    PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE,
                    blockId = blockId,
                    detail =
                        "${duration.value}s outside " +
                            "${PlanLimits.MIN_TIMED_SECONDS}..${PlanLimits.MAX_TIMED_SECONDS}",
                ),
            )
        } else {
            emptyList()
        }

    private fun validateZone(
        blockId: String,
        zone: HeartRateZone?,
        profile: ProfileContext,
    ): List<PlanViolation> =
        if (zone != null && !profile.hasValidZoneConfiguration) {
            listOf(
                PlanViolation(
                    PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION,
                    blockId = blockId,
                    detail = "target zone $zone requires a valid zone configuration",
                ),
            )
        } else {
            emptyList()
        }

    private fun validateSetTarget(
        blockId: String,
        target: SetTarget,
        blockIsPerSide: Boolean,
    ): List<PlanViolation> {
        val out = mutableListOf<PlanViolation>()

        when (target) {
            is SetTarget.Reps -> {
                if (target.repetitions !in PlanLimits.MIN_REPETITIONS..PlanLimits.MAX_REPETITIONS) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.REPETITIONS_OUT_OF_RANGE,
                            blockId = blockId,
                            detail = "${target.repetitions}",
                        )
                }
                val load = target.loadKg
                if (load != null && !load.isPositive) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.LOAD_NOT_POSITIVE,
                            blockId = blockId,
                            detail = "${load.kilograms}",
                        )
                }
                val rir = target.targetRir
                if (rir != null && rir !in 0.0..10.0) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.TARGET_RIR_OUT_OF_RANGE,
                            blockId = blockId,
                            detail = "$rir",
                        )
                }
                // Spec 6.2: unilateral repetition targets are even.
                if ((target.isPerSide || blockIsPerSide) && target.repetitions % 2 != 0) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.UNILATERAL_TARGET_NOT_EVEN,
                            blockId = blockId,
                            detail = "${target.repetitions}",
                        )
                }
            }

            is SetTarget.Timed -> {
                out += validateTimedDuration(blockId, target.seconds)
                val load = target.loadKg
                if (load != null && !load.isPositive) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.LOAD_NOT_POSITIVE,
                            blockId = blockId,
                            detail = "${load.kilograms}",
                        )
                }
            }

            is SetTarget.Cardio -> {
                if (target.minutes <= 0.0) {
                    out +=
                        PlanViolation(
                            PlanViolation.Code.REPETITIONS_OUT_OF_RANGE,
                            blockId = blockId,
                            detail = "cardio ${target.minutes} minutes",
                        )
                }
            }
        }

        return out
    }

    /**
     * Spec 6.2: "only consecutive manual-set blocks may share a
     * `supersetGroupId`" and "Reordering or deleting a prescription removes
     * orphaned superset links."
     *
     * A group that appears once is orphaned and must be removed rather than
     * silently treated as a one-member superset (contracts 10).
     */
    private fun validateSupersetAdjacency(plan: WorkoutPlanSnapshot): List<PlanViolation> {
        val out = mutableListOf<PlanViolation>()

        val manualBlocks = plan.blocks.mapNotNull { it as? WorkoutBlock.ManualSet }
        val groups = manualBlocks.mapNotNull { it.supersetGroupId }.distinct()

        for (group in groups) {
            val indices =
                plan.blocks.indices.filter { index ->
                    (plan.blocks[index] as? WorkoutBlock.ManualSet)?.supersetGroupId == group
                }

            if (indices.size < 2) {
                out +=
                    PlanViolation(
                        PlanViolation.Code.SINGLETON_SUPERSET_GROUP,
                        blockId = plan.blocks[indices.first()].blockId.value,
                        detail = "group $group has only ${indices.size} member",
                    )
                continue
            }

            // Adjacency: every consecutive pair must differ by exactly one index.
            val isConsecutive = indices.zipWithNext().all { (a, b) -> b - a == 1 }
            if (!isConsecutive) {
                out +=
                    PlanViolation(
                        PlanViolation.Code.SUPERSET_NOT_CONSECUTIVE,
                        blockId = plan.blocks[indices.first()].blockId.value,
                        detail = "group $group spans non-consecutive indices $indices",
                    )
            }
        }

        return out
    }

    companion object {
        /** Spec 6.2 with contracts 3.1: the protocol version this build writes. */
        const val CURRENT_SCHEMA_VERSION = 1

        /** The engine version this build implements. */
        const val CURRENT_ENGINE_VERSION = 1
    }
}

/**
 * Resolves the effective progression policy for a prescription.
 *
 * Contracts 7.1: `exercise override > routine default > mode default`.
 * Reps default is LINEAR, timed default is OFF, cardio is OFF only, and an
 * invalid policy for the mode resolves to OFF.
 */
object ProgressionPolicyResolver {
    fun resolve(
        exerciseMode: SetMode,
        exerciseOverride: ProgressionPolicy?,
        routineDefault: ProgressionPolicy,
    ): ProgressionPolicy {
        val candidate = exerciseOverride ?: defaultFor(exerciseMode, routineDefault)
        return if (isValidForMode(exerciseMode, candidate)) candidate else ProgressionPolicy.OFF
    }

    private fun defaultFor(
        mode: SetMode,
        routineDefault: ProgressionPolicy,
    ): ProgressionPolicy =
        when (mode) {
            // Contracts 7.1: "Reps default: `LINEAR`."
            SetMode.REPS -> {
                if (routineDefault == ProgressionPolicy.OFF) {
                    ProgressionPolicy.LINEAR
                } else {
                    routineDefault
                }
            }

            // Contracts 7.1: "Timed default: `OFF`; allowed: `OFF`, `TIME`."
            SetMode.TIMED -> {
                routineDefault
            }

            // Contracts 7.1: "Cardio: `OFF` only."
            SetMode.CARDIO -> {
                ProgressionPolicy.OFF
            }
        }

    /** Contracts 7.1: "Invalid policy for mode: `OFF`." */
    fun isValidForMode(
        mode: SetMode,
        policy: ProgressionPolicy,
    ): Boolean =
        when (mode) {
            SetMode.REPS -> {
                policy in
                    setOf(
                        ProgressionPolicy.OFF,
                        ProgressionPolicy.LINEAR,
                        ProgressionPolicy.GREYSKULL,
                        ProgressionPolicy.DOUBLE_PROGRESSION,
                        ProgressionPolicy.UNLOADED_BODYWEIGHT,
                    )
            }

            SetMode.TIMED -> {
                policy in setOf(ProgressionPolicy.OFF, ProgressionPolicy.TIMED)
            }

            SetMode.CARDIO -> {
                policy == ProgressionPolicy.OFF
            }
        }

    /**
     * Contracts 7.7: the unloaded-bodyweight override applies "before named
     * strength policies and is triggered by the last logged working weight
     * being zero, not only by a bodyweight flag".
     */
    fun applyBodyweightOverride(
        mode: SetMode,
        bodyPart: BodyPart,
        lastLoggedWorkingWeightKg: Double?,
        declaredPolicy: ProgressionPolicy,
    ): ProgressionPolicy {
        if (mode != SetMode.REPS) return declaredPolicy
        if (lastLoggedWorkingWeightKg == null || lastLoggedWorkingWeightKg > 0.0) {
            return declaredPolicy
        }
        if (declaredPolicy == ProgressionPolicy.OFF) return ProgressionPolicy.OFF
        return ProgressionPolicy.UNLOADED_BODYWEIGHT
    }
}
