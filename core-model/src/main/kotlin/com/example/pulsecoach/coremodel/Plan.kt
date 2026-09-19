package com.example.pulsecoach.coremodel

import java.time.Instant

/*
 * Plan, block, and prescription model.
 *
 * Spec 6.2 defines `WorkoutPlanSnapshot`, `WorkoutBlock`, and `SetTarget`.
 * Contracts 2 states the accepted snapshot is immutable: "Editing a reusable
 * routine after acceptance must not mutate the active or completed session."
 *
 * Every collection is copied on construction so a caller holding the original
 * list cannot mutate a snapshot after it has been accepted or persisted.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 *
 * The four data classes here have public primary constructors, and their
 * validation lives in `init`. They were originally declared
 * `internal constructor` so that callers would have to go through the `of(...)`
 * factories. That was ineffective, and the compiler says so: a data class gets a
 * generated public `copy()` that takes every parameter, so any caller could
 * already rebuild an instance field by field. The modifier advertised an
 * encapsulation it did not provide. Making the constructor public removes no
 * guarantee — the `init` blocks are what actually reject an invalid instance,
 * and they run on the `copy()` path as well, which `PlanModelTest` asserts
 * rather than assumes. `of(...)` remains the entry point to prefer, because it
 * is the one that copies the caller's lists.
 */

/** Spec 6.2 `WorkoutBlock.Timed.phase` and the engine's phase vocabulary. */
enum class PhaseKind { WARMUP, WORK, REST, COOLDOWN, FREE }

/**
 * Spec 6.2: heart-rate zones are always user-configured. The engine never
 * invents one (spec 8.3 forbids a universal maximum heart rate).
 */
enum class HeartRateZone { ZONE_1, ZONE_2, ZONE_3, ZONE_4, ZONE_5 }

/** Spec 6.2 `ActivityType`. */
enum class ActivityType { STRENGTH, CARDIO, INTERVALS, MOBILITY, MIXED }

/** Spec 6.2 `WorkoutPlanSnapshot.activityType` companion for planning. */
enum class TrainingGoal { GENERAL_FITNESS, FAT_LOSS, MUSCLE_GAIN, ENDURANCE, MOBILITY }

enum class ExperienceLevel { BEGINNER, INTERMEDIATE, ADVANCED }

/** Spec 6.2 `WorkoutPlanSnapshot.blocks`. */
sealed interface WorkoutBlock {
    val blockId: BlockId
    val title: String

    /** Spec 6.2 `WorkoutBlock.Timed`. */
    data class Timed(
        override val blockId: BlockId,
        override val title: String,
        val phase: PhaseKind,
        val durationSeconds: Seconds,
        val targetZone: HeartRateZone? = null,
    ) : WorkoutBlock

    /** Spec 6.2 `WorkoutBlock.RepeatedInterval`. */
    data class RepeatedInterval(
        override val blockId: BlockId,
        override val title: String,
        val repetitions: Int,
        val workSeconds: Seconds,
        val restSeconds: Seconds,
        val targetZone: HeartRateZone? = null,
    ) : WorkoutBlock

    /**
     * Spec 6.2 `WorkoutBlock.ManualSet`.
     *
     * `restAfterRoundSeconds` is the explicit template-defined rest. Contracts
     * 10 requires this because openGym's inferred rest behaviour is ambiguous;
     * the engine must not guess when rest begins.
     */
    data class ManualSet(
        override val blockId: BlockId,
        override val title: String,
        val exerciseId: ExerciseId,
        val prescriptions: List<SetTarget>,
        val restSeconds: Seconds,
        val isPerSide: Boolean,
        val supersetGroupId: String?,
        val restAfterRoundSeconds: Seconds?,
    ) : WorkoutBlock {
        init {
            require(prescriptions.isNotEmpty()) { "A manual-set block requires at least one set" }
        }

        // Spec 6.2: strength blocks contain 1 to 10 set prescriptions.
        val setCount: Int get() = prescriptions.size

        /** Contracts 10: rest only after the final exercise of a superset round. */
        val effectiveRestAfterRoundSeconds: Seconds
            get() = restAfterRoundSeconds ?: restSeconds

        companion object {
            /** Copies the caller's prescription list so the block stays immutable. */
            fun of(
                blockId: BlockId,
                title: String,
                exerciseId: ExerciseId,
                prescriptions: List<SetTarget>,
                restSeconds: Seconds,
                isPerSide: Boolean = false,
                supersetGroupId: String? = null,
                restAfterRoundSeconds: Seconds? = null,
            ): ManualSet =
                ManualSet(
                    blockId = blockId,
                    title = title,
                    exerciseId = exerciseId,
                    prescriptions = prescriptions.toList(),
                    restSeconds = restSeconds,
                    isPerSide = isPerSide,
                    supersetGroupId = supersetGroupId,
                    restAfterRoundSeconds = restAfterRoundSeconds,
                )
        }
    }
}

/**
 * Spec 6.2 `SetTarget`.
 *
 * Mode-specific fields never cross variants (spec 6.3), so a timed target
 * cannot carry repetitions and a cardio target cannot carry a load.
 */
sealed interface SetTarget {
    val isBodyweight: Boolean get() = false
    val isPerSide: Boolean get() = false

    data class Reps(
        val loadKg: MassKg?,
        val repetitions: Int,
        val targetRir: Double? = null,
        override val isBodyweight: Boolean = false,
        override val isPerSide: Boolean = false,
    ) : SetTarget {
        init {
            require(repetitions in MIN_REPS..MAX_REPS) {
                "Repetitions must be between $MIN_REPS and $MAX_REPS, was $repetitions"
            }
            require(loadKg == null || loadKg.isPositive) {
                "Load must be positive when present, was ${loadKg?.kilograms}"
            }
            require(targetRir == null || targetRir in EffortRating.RIR_MIN..EffortRating.RIR_MAX) {
                "Target RIR must be between ${EffortRating.RIR_MIN} and " +
                    "${EffortRating.RIR_MAX}, was $targetRir"
            }
            // Spec 6.2: unilateral repetition targets are even and progress in
            // increments of 2.
            require(!isPerSide || repetitions % 2 == 0) {
                "Unilateral repetition targets must be even, was $repetitions"
            }
        }

        companion object {
            const val MIN_REPS = 1
            const val MAX_REPS = 50
        }
    }

    data class Timed(
        val loadKg: MassKg?,
        val seconds: Seconds,
    ) : SetTarget {
        /**
         * A timed hold carries no bodyweight flag of its own (spec 6.2 gives the
         * field to [Reps] only), so its bodyweight-ness is derived from the one
         * signal it does carry: whether a load was prescribed at all. A plank or
         * a dead hang is unloaded work; a farmer's carry is not.
         *
         * Derived here rather than at each call site because the engine builds a
         * prescription from a block's targets in two places — loading a plan and
         * adding an exercise to a freestyle session — and when both computed this
         * rule inline they disagreed, so the same block produced a bodyweight
         * prescription by one route and a loaded one by the other.
         */
        override val isBodyweight: Boolean get() = loadKg == null

        init {
            require(loadKg == null || loadKg.isPositive) {
                "Load must be positive when present, was ${loadKg?.kilograms}"
            }
        }
    }

    data class Cardio(
        val minutes: Double,
        val speedKph: SpeedKph? = null,
    ) : SetTarget {
        init {
            require(minutes.isFinite()) { "Cardio minutes must be finite, was $minutes" }
            require(minutes > 0.0) { "Cardio minutes must be positive, was $minutes" }
        }
    }
}

/**
 * Spec 6.2 `WorkoutPlanSnapshot.safety`.
 *
 * Spec 8.3: the app "must not invent a universal safe maximum heart rate".
 * Every ceiling is optional and user-supplied or explicitly labelled an
 * estimate.
 */
data class SafetyConfiguration(
    val clinicianCeilingBpm: Int? = null,
    val estimatedCeilingBpm: Int? = null,
    val ceilingCuesEnabled: Boolean = true,
    val heartRateCoachingOptIn: Boolean = false,
) {
    init {
        require(clinicianCeilingBpm == null || clinicianCeilingBpm > 0) {
            "A clinician ceiling must be positive, was $clinicianCeilingBpm"
        }
        require(estimatedCeilingBpm == null || estimatedCeilingBpm > 0) {
            "An estimated ceiling must be positive, was $estimatedCeilingBpm"
        }
    }

    /**
     * The clinician value takes precedence when both are configured.
     * Returns null when no ceiling is configured, in which case ceiling-based
     * cues cannot fire (spec 8.3).
     */
    val effectiveCeilingBpm: Int?
        get() = clinicianCeilingBpm ?: estimatedCeilingBpm

    companion object {
        val none = SafetyConfiguration()
    }
}

/**
 * Spec 6.2 `WorkoutPlanSnapshot`.
 *
 * `schemaVersion` and `engineVersion` gate synchronisation: spec 4.2 states a
 * plan cannot start until the watch supports both.
 */
data class WorkoutPlanSnapshot(
    val planId: PlanId,
    val schemaVersion: Int,
    val engineVersion: Int,
    val createdAt: Instant,
    val title: String,
    val activityType: ActivityType,
    val blocks: List<WorkoutBlock>,
    val safety: SafetyConfiguration,
    val templateVersion: Int?,
    val reasonCodes: List<String>,
    val rationale: String?,
) {
    init {
        require(title.isNotBlank()) { "Plan title must not be blank" }
        require(schemaVersion > 0) { "schemaVersion must be positive" }
        require(engineVersion > 0) { "engineVersion must be positive" }
    }

    val totalPlannedDuration: Seconds
        get() =
            Seconds(
                blocks.sumOf { block ->
                    when (block) {
                        is WorkoutBlock.Timed -> {
                            block.durationSeconds.value
                        }

                        is WorkoutBlock.RepeatedInterval -> {
                            block.repetitions * (block.workSeconds.value + block.restSeconds.value)
                        }

                        is WorkoutBlock.ManualSet -> {
                            block.prescriptions.sumOf { target ->
                                when (target) {
                                    is SetTarget.Reps -> 0
                                    is SetTarget.Timed -> target.seconds.value
                                    is SetTarget.Cardio -> (target.minutes * 60).toInt()
                                }
                            }
                        }
                    }
                },
            )

    fun blockIndex(blockId: BlockId): Int = blocks.indexOfFirst { it.blockId == blockId }

    companion object {
        /**
         * Contracts 2: "The accepted `WorkoutPlanSnapshot` is immutable."
         * The list copies guarantee that holding the original collection cannot
         * mutate an accepted snapshot.
         */
        fun of(
            planId: PlanId,
            schemaVersion: Int,
            engineVersion: Int,
            createdAt: Instant,
            title: String,
            activityType: ActivityType,
            blocks: List<WorkoutBlock>,
            safety: SafetyConfiguration = SafetyConfiguration.none,
            templateVersion: Int? = null,
            reasonCodes: List<String> = emptyList(),
            rationale: String? = null,
        ): WorkoutPlanSnapshot =
            WorkoutPlanSnapshot(
                planId = planId,
                schemaVersion = schemaVersion,
                engineVersion = engineVersion,
                createdAt = createdAt,
                title = title,
                activityType = activityType,
                blocks = blocks.toList(),
                safety = safety,
                templateVersion = templateVersion,
                reasonCodes = reasonCodes.toList(),
                rationale = rationale,
            )
    }
}

/**
 * Spec 6.1 `ExercisePrescription` and contracts 3.2.
 *
 * `incrementOverride`, `minimumReps`, and `maximumBodyweightReps` are the
 * progression inputs the contract draws from the routine rather than the plan.
 */
data class ExercisePrescription(
    val prescriptionId: PrescriptionId,
    val exerciseId: ExerciseId,
    val mode: SetMode,
    val targets: List<SetTarget>,
    val restAfterRoundSeconds: Seconds,
    val isBodyweight: Boolean,
    val isPerSide: Boolean,
    val supersetGroupId: String?,
    val progressionOverride: ProgressionPolicy?,
    val progressionVersion: Int,
    val incrementOverrideKg: Double?,
    val minimumReps: Int?,
    val maximumBodyweightReps: Int?,
) {
    init {
        require(targets.isNotEmpty()) { "A prescription requires at least one set target" }
        require(incrementOverrideKg == null || incrementOverrideKg > 0.0) {
            "An increment override must be positive, was $incrementOverrideKg"
        }
    }

    val setCount: Int get() = targets.size

    /** Contracts 3.2: per-side applies only to reps mode. */
    val effectiveIsPerSide: Boolean
        get() = isPerSide && mode == SetMode.REPS

    companion object {
        fun of(
            prescriptionId: PrescriptionId,
            exerciseId: ExerciseId,
            mode: SetMode,
            targets: List<SetTarget>,
            restAfterRoundSeconds: Seconds,
            isBodyweight: Boolean,
            isPerSide: Boolean,
            supersetGroupId: String? = null,
            progressionOverride: ProgressionPolicy? = null,
            progressionVersion: Int = 1,
            incrementOverrideKg: Double? = null,
            minimumReps: Int? = null,
            maximumBodyweightReps: Int? = null,
        ): ExercisePrescription =
            ExercisePrescription(
                prescriptionId = prescriptionId,
                exerciseId = exerciseId,
                mode = mode,
                targets = targets.toList(),
                restAfterRoundSeconds = restAfterRoundSeconds,
                isBodyweight = isBodyweight,
                isPerSide = isPerSide,
                supersetGroupId = supersetGroupId,
                progressionOverride = progressionOverride,
                progressionVersion = progressionVersion,
                incrementOverrideKg = incrementOverrideKg,
                minimumReps = minimumReps,
                maximumBodyweightReps = maximumBodyweightReps,
            )
    }
}

/** Spec 6.1 `RoutineTemplate`. */
data class RoutineTemplate(
    val routineId: RoutineId,
    val name: String,
    val exercises: List<ExercisePrescription>,
    val defaultProgressionPolicy: ProgressionPolicy,
    val version: Int,
    val iconKey: String?,
    val createdAt: Instant?,
    val updatedAt: Instant?,
    val deletedAt: Instant?,
) {
    init {
        require(name.isNotBlank()) { "Routine name must not be blank" }
        require(version > 0) { "Routine version must be positive" }
    }

    val isDeleted: Boolean get() = deletedAt != null

    companion object {
        fun of(
            routineId: RoutineId,
            name: String,
            exercises: List<ExercisePrescription>,
            defaultProgressionPolicy: ProgressionPolicy,
            version: Int,
            iconKey: String? = null,
            createdAt: Instant? = null,
            updatedAt: Instant? = null,
            deletedAt: Instant? = null,
        ): RoutineTemplate =
            RoutineTemplate(
                routineId = routineId,
                name = name,
                exercises = exercises.toList(),
                defaultProgressionPolicy = defaultProgressionPolicy,
                version = version,
                iconKey = iconKey,
                createdAt = createdAt,
                updatedAt = updatedAt,
                deletedAt = deletedAt,
            )
    }
}
