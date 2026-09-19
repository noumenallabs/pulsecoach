package com.example.pulsecoach.coremodel

import java.time.Instant

/**
 * Exercise catalogue.
 *
 * Spec 6.1 fixes identity and the deleted-definition behaviour.
 * Contracts 3.1 fixes mode defaults, name uniqueness, and missing-definition
 * rendering.
 */

@JvmInline
value class ExerciseId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "ExerciseId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class RoutineId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "RoutineId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class PlanId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "PlanId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class SessionId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "SessionId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class BlockId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "BlockId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class SetId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "SetId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class PrescriptionId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "PrescriptionId must not be blank" }
    }

    override fun toString(): String = value
}

/** Spec 6.1 `ExerciseDefinition.bodyPart`. */
enum class BodyPart {
    CHEST,
    BACK,
    SHOULDERS,
    UPPER_ARMS,
    LOWER_ARMS,
    UPPER_LEGS,
    LOWER_LEGS,
    HIPS,
    GLUTES,
    WAIST,
    CARDIO,
    FULL_BODY,
    OTHER,
}

/** Spec 6.1 `ExerciseDefinition.equipment`. */
enum class Equipment { BARBELL, DUMBBELL, CABLE, MACHINE, KETTLEBELL, BAND, BODYWEIGHT, OTHER }

/** Spec 6.1 `ExerciseDefinition.targetMuscle`. */
enum class Muscle {
    PECTORALIS_MAJOR,
    LATISSIMUS_DORSI,
    TRAPEZIUS,
    RHOMBOIDS,
    DELTOID_ANTERIOR,
    DELTOID_LATERAL,
    DELTOID_POSTERIOR,
    BICEPS_BRACHII,
    TRICEPS_BRACHII,
    FOREARMS,
    RECTUS_ABDOMINIS,
    OBLIQUES,
    ERECTOR_SPINAE,
    QUADRICEPS,
    HAMSTRINGS,
    GLUTEUS_MAXIMUS,
    ADDUCTORS,
    CALVES,
}

/** Spec 6.1 `ExerciseDefinition.source`. */
enum class ExerciseSource { BUILT_IN, USER_CREATED, IMPORTED }

/**
 * Spec 6.2 / contracts 3.1: `defaultMode` is `CARDIO` for catalogue cardio
 * entries, otherwise `REPS`.
 */
enum class SetMode { REPS, TIMED, CARDIO }

/** Contracts 6.1: optional exercise media requires separate licensing. */
data class LicensedMediaRef(
    val mediaId: String,
    val licenseId: String,
    val attribution: String,
) {
    init {
        require(mediaId.isNotBlank()) { "mediaId must not be blank" }
        require(licenseId.isNotBlank()) { "A media licence identifier is required" }
    }
}

/**
 * Spec 6.1: `ExerciseDefinition`.
 *
 * `deletedAt` is a tombstone, not a delete: contract 3.1 requires a deleted
 * definition to remain renderable in history using its persisted historical
 * name, and spec 10.3 requires replayed plans not to resurrect it.
 */
data class ExerciseDefinition(
    val exerciseId: ExerciseId,
    val name: String,
    val bodyPart: BodyPart,
    val equipment: Equipment?,
    val targetMuscle: Muscle?,
    val secondaryMuscles: Set<Muscle> = emptySet(),
    val source: ExerciseSource,
    val defaultMode: SetMode,
    val defaultBodyweight: Boolean,
    val description: String? = null,
    val mediaRef: LicensedMediaRef? = null,
    val deletedAt: Instant? = null,
) {
    init {
        require(name.isNotBlank()) { "Exercise name must not be blank" }
        // Contracts 3.1: descriptions are optional and limited to 1,000 characters.
        require(description == null || description.length <= MAX_DESCRIPTION_LENGTH) {
            "Exercise description must not exceed $MAX_DESCRIPTION_LENGTH characters, " +
                "was ${description?.length}"
        }
    }

    val isDeleted: Boolean get() = deletedAt != null

    companion object {
        const val MAX_DESCRIPTION_LENGTH = 1000

        /**
         * Contracts 3.1: "`defaultMode` is `CARDIO` for catalogue cardio
         * entries, otherwise `REPS`."
         */
        fun defaultModeFor(bodyPart: BodyPart): SetMode =
            if (bodyPart == BodyPart.CARDIO) SetMode.CARDIO else SetMode.REPS

        /** Contracts 3.1: case-insensitive uniqueness across all definitions. */
        fun normaliseName(name: String): String = name.trim().lowercase()
    }
}

/**
 * Contracts 3.1: "Missing definitions remain visible in history as
 * `Unknown exercise` with the persisted historical name when available."
 *
 * This is a rendering-time projection; the historical record is untouched.
 */
data class ExerciseDisplay(
    val exerciseId: ExerciseId,
    val displayName: String,
    val isUnknown: Boolean,
    val isDeleted: Boolean,
)

fun resolveExerciseDisplay(
    exercise: ExerciseDefinition?,
    historicalName: String?,
): ExerciseDisplay {
    val id = exercise?.exerciseId ?: ExerciseId("unknown")
    return when {
        exercise == null -> {
            ExerciseDisplay(
                exerciseId = id,
                displayName = historicalName?.takeIf { it.isNotBlank() } ?: UNKNOWN_EXERCISE_LABEL,
                isUnknown = true,
                isDeleted = false,
            )
        }

        exercise.isDeleted -> {
            ExerciseDisplay(
                exerciseId = exercise.exerciseId,
                displayName = historicalName?.takeIf { it.isNotBlank() } ?: exercise.name,
                isUnknown = false,
                isDeleted = true,
            )
        }

        else -> {
            ExerciseDisplay(
                exerciseId = exercise.exerciseId,
                displayName = exercise.name,
                isUnknown = false,
                isDeleted = false,
            )
        }
    }
}

const val UNKNOWN_EXERCISE_LABEL = "Unknown exercise"

/**
 * Spec 6.1 and contracts 3.1: custom exercise names are nonblank and
 * case-insensitively unique across built-in and custom definitions.
 */
object ExerciseNameValidator {
    sealed interface Result {
        data object Ok : Result

        data class Rejected(
            val reason: Reason,
        ) : Result
    }

    enum class Reason { BLANK_NAME, DUPLICATE_NAME, MISSING_BODY_PART, DESCRIPTION_TOO_LONG }

    fun validate(
        name: String,
        bodyPart: BodyPart?,
        description: String?,
        existing: Collection<ExerciseDefinition>,
        excluding: ExerciseId? = null,
    ): Result {
        if (name.isBlank()) return Result.Rejected(Reason.BLANK_NAME)
        if (bodyPart == null) return Result.Rejected(Reason.MISSING_BODY_PART)
        if (description != null && description.length > ExerciseDefinition.MAX_DESCRIPTION_LENGTH) {
            return Result.Rejected(Reason.DESCRIPTION_TOO_LONG)
        }
        val target = ExerciseDefinition.normaliseName(name)
        val clash =
            existing.any {
                it.exerciseId != excluding && ExerciseDefinition.normaliseName(it.name) == target
            }
        return if (clash) Result.Rejected(Reason.DUPLICATE_NAME) else Result.Ok
    }
}
