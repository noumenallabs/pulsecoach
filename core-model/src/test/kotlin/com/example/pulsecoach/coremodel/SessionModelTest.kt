package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Logged sets, session volume, and history integrity.
 *
 * Spec 6.3 honesty rules and spec 11.3 volume.
 * Contracts 3.3 invariants.
 */
class SessionModelTest {
    private val sessionId = SessionId("s-1")
    private val blockId = BlockId("b-1")

    private fun repsTarget(
        reps: Int = 8,
        load: Double? = 60.0,
        perSide: Boolean = false,
    ) = SetTarget.Reps(
        loadKg = load?.let { MassKg(it) },
        repetitions = reps,
        isBodyweight = load == null,
        isPerSide = perSide,
    )

    private fun loggedSet(
        id: String,
        index: Int,
        result: SetResult?,
        target: SetTarget = repsTarget(),
    ) = LoggedSet(
        setId = SetId(id),
        sessionId = sessionId,
        blockId = blockId,
        setIndex = index,
        prescriptionSnapshot = target,
        result = result,
        completedAt = if (result?.completed == true) Instant.parse("2026-09-15T06:10:00Z") else null,
    )

    private fun exercise(sets: List<LoggedSet>) =
        SessionExerciseSnapshot.of(
            exerciseId = ExerciseId("ex-bench"),
            historicalName = "Barbell Bench Press",
            prescription =
                ExercisePrescription.of(
                    prescriptionId = PrescriptionId("p-1"),
                    exerciseId = ExerciseId("ex-bench"),
                    mode = SetMode.REPS,
                    targets = listOf(repsTarget()),
                    restAfterRoundSeconds = Seconds(90),
                    isBodyweight = false,
                    isPerSide = false,
                ),
            sets = sets,
        )

    // --- Completion semantics -------------------------------------------------

    @Test
    fun `an unchecked set is distinct from a completed set with zero reps`() {
        // Contracts 3.3: "`completed=false` is distinct from a completed set
        // with zero/short results."
        val unchecked =
            loggedSet(
                id = "set-1",
                index = 0,
                result =
                    SetResult.Reps(
                        loadKg = MassKg(60.0),
                        repetitions = 0,
                        completed = false,
                    ),
            )
        val completedZero =
            loggedSet(
                id = "set-2",
                index = 1,
                result =
                    SetResult.Reps(
                        loadKg = MassKg(60.0),
                        repetitions = 0,
                        completed = true,
                    ),
            )

        assertTrue(unchecked.isUnchecked)
        assertFalse(unchecked.isCompleted)

        assertTrue(completedZero.isCompleted)
        assertFalse(completedZero.isUnchecked)
    }

    @Test
    fun `a set with no result at all is unchecked`() {
        val neverTouched = loggedSet(id = "set-1", index = 0, result = null)

        assertTrue(neverTouched.isUnchecked)
        assertFalse(neverTouched.isCompleted)
    }

    // --- Volume ---------------------------------------------------------------

    @Test
    fun `reps volume sums weight times reps for completed reps sets`() {
        // Contracts 3.3: "Reps volume is the sum of `weight * reps` for
        // completed reps sets only."
        val snapshot =
            exercise(
                listOf(
                    loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                    loggedSet("s2", 1, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                    loggedSet("s3", 2, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                ),
            )

        assertEquals(60.0 * 8 * 3, snapshot.repsVolumeKg, 1e-9)
    }

    @Test
    fun `unchecked sets contribute nothing to volume`() {
        // Spec 6.3: "Unchecked sets contribute nothing to progression, volume,
        // effort, or personal records."
        val snapshot =
            exercise(
                listOf(
                    loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                    loggedSet("s2", 1, SetResult.Reps(MassKg(100.0), 10, completed = false)),
                    loggedSet("s3", 2, result = null),
                ),
            )

        assertEquals(60.0 * 8, snapshot.repsVolumeKg, 1e-9)
        assertEquals(1, snapshot.completedSetCount)
    }

    @Test
    fun `timed and cardio sets add zero to legacy volume`() {
        // Contracts 3.3: "Timed, cardio, and unloaded bodyweight sets add zero
        // to this legacy volume metric."
        val snapshot =
            SessionExerciseSnapshot.of(
                exerciseId = ExerciseId("ex-1"),
                historicalName = "Mixed",
                prescription =
                    ExercisePrescription.of(
                        prescriptionId = PrescriptionId("p-1"),
                        exerciseId = ExerciseId("ex-1"),
                        mode = SetMode.REPS,
                        targets = listOf(repsTarget()),
                        restAfterRoundSeconds = Seconds(60),
                        isBodyweight = false,
                        isPerSide = false,
                    ),
                sets =
                    listOf(
                        loggedSet("s1", 0, SetResult.Timed(MassKg(20.0), Seconds(45), completed = true)),
                        loggedSet("s2", 1, SetResult.Cardio(20.0, SpeedKph(8.0), completed = true)),
                        loggedSet("s3", 2, SetResult.Reps(MassKg(50.0), 5, completed = true)),
                    ),
            )

        assertEquals(50.0 * 5, snapshot.repsVolumeKg, 1e-9)
    }

    @Test
    fun `an unloaded bodyweight set has zero external-load volume`() {
        // Spec 6.3: "Unloaded bodyweight sets have zero external-load volume;
        // PulseCoach does not invent body mass as lifted load."
        val snapshot =
            exercise(
                listOf(
                    loggedSet(
                        id = "s1",
                        index = 0,
                        result = SetResult.Reps(loadKg = null, repetitions = 20, completed = true),
                        target = repsTarget(reps = 20, load = null),
                    ),
                ),
            )

        assertEquals(0.0, snapshot.repsVolumeKg, 1e-9)
        assertEquals("The set still counts as completed", 1, snapshot.completedSetCount)
    }

    @Test
    fun `per-side volume needs no multiplier because total reps are stored`() {
        // Spec 6.3: "Per-side sets store total repetitions, so calculations
        // must not multiply them again."
        val perSideTarget = repsTarget(reps = 16, load = 20.0, perSide = true)
        val snapshot =
            exercise(
                listOf(
                    loggedSet(
                        id = "s1",
                        index = 0,
                        result = SetResult.Reps(MassKg(20.0), 16, completed = true),
                        target = perSideTarget,
                    ),
                ),
            )

        assertEquals(
            "16 total reps at 20 kg is 320 kg of volume, not 640",
            20.0 * 16,
            snapshot.repsVolumeKg,
            1e-9,
        )
    }

    // --- Effort separation ----------------------------------------------------

    @Test
    fun `effort can only be recorded on a reps set`() {
        // Contracts 3.3: "RIR/RPE can be recorded only on reps sets."
        val reps =
            SetResult.Reps(
                loadKg = MassKg(60.0),
                repetitions = 8,
                effort = EffortRating.fromRir(2.0),
                completed = true,
            )
        val timed = SetResult.Timed(loadKg = null, secondsHeld = Seconds(45), completed = true)
        val cardio = SetResult.Cardio(minutes = 20.0, completed = true)

        assertEquals(2.0, reps.effort!!.rir, 1e-9)
        assertNull("A timed set has no effort channel", timed.effort)
        assertNull("A cardio set has no effort channel", cardio.effort)
    }

    // --- Prescription snapshot integrity --------------------------------------

    @Test
    fun `a completed session keeps its original target after the plan changes`() {
        // Contracts 3.3: "Completed sessions retain their exact prescription
        // snapshot; later routine edits cannot change how historical success is
        // evaluated."
        val originalTarget = repsTarget(reps = 8, load = 60.0)
        val snapshot =
            exercise(
                listOf(
                    loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true), originalTarget),
                ),
            )

        // The routine is later edited to a heavier, higher-rep prescription.
        val editedTarget = repsTarget(reps = 12, load = 80.0)

        assertEquals(
            "The historical target must be unaffected",
            originalTarget,
            snapshot.sets[0].prescriptionSnapshot,
        )
        assertEquals(8, (snapshot.sets[0].prescriptionSnapshot as SetTarget.Reps).repetitions)
        assertEquals(12, (editedTarget as SetTarget.Reps).repetitions)
    }

    @Test
    fun `set indices must not be negative`() {
        assertThrows(IllegalArgumentException::class.java) {
            loggedSet(id = "s1", index = -1, result = null)
        }
    }

    // --- Finalization ---------------------------------------------------------

    @Test
    fun `finalization drops exercises with no completed set`() {
        // Contracts 4.8: "filters out exercises with no completed set."
        val performed =
            exercise(
                listOf(loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true))),
            )
        val unperformed =
            SessionExerciseSnapshot.of(
                exerciseId = ExerciseId("ex-squat"),
                historicalName = "Squat",
                prescription = performed.prescription,
                sets =
                    listOf(
                        loggedSet("s9", 0, SetResult.Reps(MassKg(100.0), 5, completed = false)),
                    ),
            )

        val retained = listOf(performed, unperformed).retainingPerformedExercises()

        assertEquals(1, retained.size)
        assertEquals(ExerciseId("ex-bench"), retained[0].exerciseId)
    }

    @Test
    fun `a completed session aggregates volume and set counts`() {
        val completed =
            CompletedSession.of(
                sessionId = sessionId,
                planId = PlanId("plan-1"),
                status = SessionStatus.COMPLETED,
                startedAt = Instant.parse("2026-09-15T05:00:00Z"),
                finishedAt = Instant.parse("2026-09-15T06:00:00Z"),
                activeDurationMs = ElapsedMillis(3_300_000),
                exercises =
                    listOf(
                        exercise(
                            listOf(
                                loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                                loggedSet("s2", 1, SetResult.Reps(MassKg(60.0), 8, completed = true)),
                                loggedSet("s3", 2, SetResult.Reps(MassKg(60.0), 8, completed = false)),
                            ),
                        ),
                    ),
            )

        assertEquals(60.0 * 8 * 2, completed.totalVolumeKg, 1e-9)
        assertEquals(2, completed.completedSetCount)
    }

    @Test
    fun `a completed session must be completed or aborted`() {
        assertThrows(IllegalArgumentException::class.java) {
            CompletedSession.of(
                sessionId = sessionId,
                planId = PlanId("plan-1"),
                status = SessionStatus.ACTIVE,
                startedAt = Instant.parse("2026-09-15T05:00:00Z"),
                finishedAt = Instant.parse("2026-09-15T06:00:00Z"),
                activeDurationMs = ElapsedMillis(1_000),
                exercises = emptyList(),
            )
        }
    }

    @Test
    fun `an aborted session is a valid historical record`() {
        // Spec 7: "aborting preserves the partial session instead of deleting it."
        val aborted =
            CompletedSession.of(
                sessionId = sessionId,
                planId = PlanId("plan-1"),
                status = SessionStatus.ABORTED,
                startedAt = Instant.parse("2026-09-15T05:00:00Z"),
                finishedAt = Instant.parse("2026-09-15T05:20:00Z"),
                activeDurationMs = ElapsedMillis(1_200_000),
                exercises =
                    listOf(
                        exercise(listOf(loggedSet("s1", 0, SetResult.Reps(MassKg(60.0), 8, completed = true)))),
                    ),
            )

        assertEquals(SessionStatus.ABORTED, aborted.status)
        assertEquals(
            "The partial work is preserved rather than discarded",
            60.0 * 8,
            aborted.totalVolumeKg,
            1e-9,
        )
    }
}
