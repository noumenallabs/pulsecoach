package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Exercise catalogue identity and validation.
 *
 * Spec 6.1 catalogue rules.
 * Contracts 3.1 invariants and "tests to preserve".
 */
class ExerciseDefinitionTest {
    private fun definition(
        id: String = "ex-1",
        name: String = "Barbell Bench Press",
        bodyPart: BodyPart = BodyPart.CHEST,
        defaultMode: SetMode = SetMode.REPS,
        defaultBodyweight: Boolean = false,
        deletedAt: Instant? = null,
    ) = ExerciseDefinition(
        exerciseId = ExerciseId(id),
        name = name,
        bodyPart = bodyPart,
        equipment = Equipment.BARBELL,
        targetMuscle = Muscle.PECTORALIS_MAJOR,
        source = ExerciseSource.BUILT_IN,
        defaultMode = defaultMode,
        defaultBodyweight = defaultBodyweight,
        deletedAt = deletedAt,
    )

    @Test
    fun `a catalogue cardio entry defaults to cardio mode`() {
        // Contracts 3.1: "`defaultMode` is `CARDIO` for catalogue cardio
        // entries, otherwise `REPS`."
        assertEquals(SetMode.CARDIO, ExerciseDefinition.defaultModeFor(BodyPart.CARDIO))
        assertEquals(SetMode.REPS, ExerciseDefinition.defaultModeFor(BodyPart.CHEST))
        assertEquals(SetMode.REPS, ExerciseDefinition.defaultModeFor(BodyPart.UPPER_LEGS))
    }

    @Test
    fun `an explicit prescription mode overrides the catalogue default`() {
        // Spec 6.1: "An explicit prescription mode overrides the exercise default."
        val catalogueDefault = ExerciseDefinition.defaultModeFor(BodyPart.CHEST)

        val prescription =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId("p-1"),
                exerciseId = ExerciseId("ex-1"),
                // The catalogue says REPS, the prescription says TIMED.
                mode = SetMode.TIMED,
                targets = listOf(SetTarget.Timed(loadKg = null, seconds = Seconds(45))),
                restAfterRoundSeconds = Seconds(60),
                isBodyweight = false,
                isPerSide = false,
            )

        assertEquals(SetMode.REPS, catalogueDefault)
        assertEquals(
            "The explicit prescription mode must be authoritative",
            SetMode.TIMED,
            prescription.mode,
        )
    }

    @Test
    fun `an unknown mode is never silently treated as valid`() {
        // Spec 6.1: "Unknown modes are rejected rather than guessed during an
        // active session." The only way an unknown mode can arrive is as text
        // from the protocol, so it must fail to resolve.
        val resolved = runCatching { SetMode.valueOf("HYBRID") }.exceptionOrNull()

        assertTrue(
            "An unknown mode string must not resolve to a valid mode, got $resolved",
            resolved is IllegalArgumentException,
        )
    }

    @Test
    fun `a blank exercise name is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            definition(name = "   ")
        }
    }

    @Test
    fun `a description of exactly one thousand characters is accepted`() {
        val description = "x".repeat(ExerciseDefinition.MAX_DESCRIPTION_LENGTH)

        val exercise =
            ExerciseDefinition(
                exerciseId = ExerciseId("ex-1"),
                name = "Custom",
                bodyPart = BodyPart.BACK,
                equipment = null,
                targetMuscle = null,
                source = ExerciseSource.USER_CREATED,
                defaultMode = SetMode.REPS,
                defaultBodyweight = false,
                description = description,
            )

        assertEquals(1000, exercise.description!!.length)
    }

    @Test
    fun `a description longer than one thousand characters is rejected`() {
        // Contracts 3.1: "Descriptions are optional and limited to 1,000 characters."
        assertThrows(IllegalArgumentException::class.java) {
            ExerciseDefinition(
                exerciseId = ExerciseId("ex-1"),
                name = "Custom",
                bodyPart = BodyPart.BACK,
                equipment = null,
                targetMuscle = null,
                source = ExerciseSource.USER_CREATED,
                defaultMode = SetMode.REPS,
                defaultBodyweight = false,
                description = "x".repeat(1001),
            )
        }
    }

    @Test
    fun `a deleted definition reports itself as deleted`() {
        val exercise = definition(deletedAt = Instant.parse("2026-09-15T10:00:00Z"))

        assertTrue(exercise.isDeleted)
    }

    @Test
    fun `a deleted definition still renders with its persisted historical name`() {
        // Spec 6.1: "Deleted or missing definitions remain visible in history
        // using their persisted historical name."
        val exercise =
            definition(
                name = "Weighted Dip",
                deletedAt = Instant.parse("2026-09-15T10:00:00Z"),
            )

        val display = resolveExerciseDisplay(exercise, historicalName = "Chest Dip")

        assertEquals("Chest Dip", display.displayName)
        assertTrue(display.isDeleted)
        assertFalse(display.isUnknown)
    }

    @Test
    fun `a missing definition renders as an unknown exercise with its historical name`() {
        // Contracts 3.1: "Missing definitions remain visible in history as
        // `Unknown exercise` with the persisted historical name when available."
        val display = resolveExerciseDisplay(exercise = null, historicalName = "Old Machine Row")

        assertEquals("Old Machine Row", display.displayName)
        assertTrue(display.isUnknown)
    }

    @Test
    fun `a missing definition with no historical name falls back to the unknown label`() {
        val display = resolveExerciseDisplay(exercise = null, historicalName = null)

        assertEquals(UNKNOWN_EXERCISE_LABEL, display.displayName)
        assertTrue(display.isUnknown)
    }

    @Test
    fun `a live definition renders under its own name`() {
        val display = resolveExerciseDisplay(definition(name = "Barbell Row"), historicalName = null)

        assertEquals("Barbell Row", display.displayName)
        assertFalse(display.isUnknown)
        assertFalse(display.isDeleted)
    }

    // --- Name uniqueness -----------------------------------------------------

    @Test
    fun `a duplicate name differing only by case is rejected`() {
        // Spec 6.1: "User-created names are nonblank and case-insensitively unique."
        val existing = listOf(definition(name = "Bulgarian Split Squat"))

        val result =
            ExerciseNameValidator.validate(
                name = "bulgarian split squat",
                bodyPart = BodyPart.UPPER_LEGS,
                description = null,
                existing = existing,
            )

        assertEquals(
            ExerciseNameValidator.Reason.DUPLICATE_NAME,
            (result as ExerciseNameValidator.Result.Rejected).reason,
        )
    }

    @Test
    fun `a duplicate name with different surrounding whitespace is rejected`() {
        val existing = listOf(definition(name = "Bulgarian Split Squat"))

        val result =
            ExerciseNameValidator.validate(
                name = "  Bulgarian Split Squat  ",
                bodyPart = BodyPart.UPPER_LEGS,
                description = null,
                existing = existing,
            )

        assertEquals(
            ExerciseNameValidator.Reason.DUPLICATE_NAME,
            (result as ExerciseNameValidator.Result.Rejected).reason,
        )
    }

    @Test
    fun `a custom exercise without a name is rejected`() {
        // Contracts 3.1: "A custom exercise without a name or body part is rejected."
        val result =
            ExerciseNameValidator.validate(
                name = "   ",
                bodyPart = BodyPart.BACK,
                description = null,
                existing = emptyList(),
            )

        assertEquals(
            ExerciseNameValidator.Reason.BLANK_NAME,
            (result as ExerciseNameValidator.Result.Rejected).reason,
        )
    }

    @Test
    fun `a custom exercise without a body part is rejected`() {
        val result =
            ExerciseNameValidator.validate(
                name = "Mystery Lift",
                bodyPart = null,
                description = null,
                existing = emptyList(),
            )

        assertEquals(
            ExerciseNameValidator.Reason.MISSING_BODY_PART,
            (result as ExerciseNameValidator.Result.Rejected).reason,
        )
    }

    @Test
    fun `renaming an exercise to its own name is allowed`() {
        // Editing without changing the name must not trip the duplicate check.
        val existing = listOf(definition(id = "ex-1", name = "Bulgarian Split Squat"))

        val result =
            ExerciseNameValidator.validate(
                name = "Bulgarian Split Squat",
                bodyPart = BodyPart.UPPER_LEGS,
                description = null,
                existing = existing,
                excluding = ExerciseId("ex-1"),
            )

        assertEquals(ExerciseNameValidator.Result.Ok, result)
    }

    @Test
    fun `a distinct name is accepted`() {
        val existing = listOf(definition(name = "Bulgarian Split Squat"))

        val result =
            ExerciseNameValidator.validate(
                name = "Reverse Lunge",
                bodyPart = BodyPart.UPPER_LEGS,
                description = null,
                existing = existing,
            )

        assertEquals(ExerciseNameValidator.Result.Ok, result)
    }

    @Test
    fun `an over-long description is rejected by the validator`() {
        val result =
            ExerciseNameValidator.validate(
                name = "Long Described",
                bodyPart = BodyPart.BACK,
                description = "x".repeat(1001),
                existing = emptyList(),
            )

        assertEquals(
            ExerciseNameValidator.Reason.DESCRIPTION_TOO_LONG,
            (result as ExerciseNameValidator.Result.Rejected).reason,
        )
    }
}
