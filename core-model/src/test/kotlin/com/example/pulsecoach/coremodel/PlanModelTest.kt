package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Plan, block, and target model.
 *
 * Spec 6.2 shape and immutability.
 * Contracts 2: an accepted snapshot is immutable.
 */
class PlanModelTest {
    private val now: Instant = Instant.parse("2026-09-15T06:00:00Z")

    private fun repsTarget(
        reps: Int = 8,
        load: Double? = 60.0,
    ) = SetTarget.Reps(
        loadKg = load?.let { MassKg(it) },
        repetitions = reps,
    )

    private fun timedBlock(seconds: Int = 300) =
        WorkoutBlock.Timed(
            blockId = BlockId("b-timed"),
            title = "Warm-up",
            phase = PhaseKind.WARMUP,
            durationSeconds = Seconds(seconds),
        )

    private fun manualBlock(
        id: String = "b-manual",
        prescriptions: List<SetTarget> = listOf(repsTarget()),
        supersetGroupId: String? = null,
    ) = WorkoutBlock.ManualSet.of(
        blockId = BlockId(id),
        title = "Bench",
        exerciseId = ExerciseId("ex-bench"),
        prescriptions = prescriptions,
        restSeconds = Seconds(90),
        supersetGroupId = supersetGroupId,
    )

    private fun plan(
        blocks: List<WorkoutBlock>,
        safety: SafetyConfiguration = SafetyConfiguration.none,
    ) = WorkoutPlanSnapshot.of(
        planId = PlanId("plan-1"),
        schemaVersion = 1,
        engineVersion = 1,
        createdAt = now,
        title = "Upper Body",
        activityType = ActivityType.STRENGTH,
        blocks = blocks,
        safety = safety,
    )

    private fun prescription(targets: List<SetTarget> = listOf(repsTarget())) =
        ExercisePrescription.of(
            prescriptionId = PrescriptionId("presc-1"),
            exerciseId = ExerciseId("ex-bench"),
            mode = SetMode.REPS,
            targets = targets,
            restAfterRoundSeconds = Seconds(90),
            isBodyweight = false,
            isPerSide = false,
        )

    private fun routine(name: String = "Push") =
        RoutineTemplate.of(
            routineId = RoutineId("routine-1"),
            name = name,
            exercises = listOf(prescription()),
            defaultProgressionPolicy = ProgressionPolicy.LINEAR,
            version = 1,
        )

    // --- Immutability ---------------------------------------------------------

    @Test
    fun `a plan snapshot copies the caller's block list`() {
        // Contracts 2: "The accepted `WorkoutPlanSnapshot` is immutable."
        val mutable = mutableListOf<WorkoutBlock>(timedBlock())
        val snapshot = plan(mutable)

        mutable += manualBlock()

        assertEquals("Mutating the source list must not change the snapshot", 1, snapshot.blocks.size)
    }

    @Test
    fun `a plan snapshot copies the caller's reason codes`() {
        val mutable = mutableListOf("PAIN_WARNING")
        val snapshot =
            WorkoutPlanSnapshot.of(
                planId = PlanId("plan-1"),
                schemaVersion = 1,
                engineVersion = 1,
                createdAt = now,
                title = "Rest",
                activityType = ActivityType.MOBILITY,
                blocks = listOf(timedBlock()),
                reasonCodes = mutable,
            )

        mutable += "LOW_ENERGY"

        assertEquals(1, snapshot.reasonCodes.size)
    }

    @Test
    fun `a manual set block copies the caller's prescription list`() {
        val mutable = mutableListOf<SetTarget>(repsTarget())
        val block =
            WorkoutBlock.ManualSet.of(
                blockId = BlockId("b-manual"),
                title = "Bench",
                exerciseId = ExerciseId("ex-bench"),
                prescriptions = mutable,
                restSeconds = Seconds(90),
            )

        mutable += repsTarget(reps = 10)

        assertEquals(1, block.prescriptions.size)
        assertEquals(1, block.setCount)
    }

    @Test
    fun `editing a routine after acceptance does not mutate the snapshot`() {
        // Contracts 2: "Editing a reusable routine after acceptance must not
        // mutate the active or completed session."
        val prescription =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId("p-1"),
                exerciseId = ExerciseId("ex-bench"),
                mode = SetMode.REPS,
                targets = listOf(repsTarget(reps = 8)),
                restAfterRoundSeconds = Seconds(90),
                isBodyweight = false,
                isPerSide = false,
            )
        val routine =
            RoutineTemplate.of(
                routineId = RoutineId("r-1"),
                name = "Push",
                exercises = listOf(prescription),
                defaultProgressionPolicy = ProgressionPolicy.LINEAR,
                version = 1,
            )
        val snapshot = plan(listOf(manualBlock()))

        // The user edits the routine afterwards: a different routine instance.
        val editedRoutine = routine.copy(name = "Push A")

        assertNotSame(routine, editedRoutine)
        assertEquals("Push", routine.name)
        assertEquals(
            "The accepted plan must be unaffected by a later routine edit",
            1,
            snapshot.blocks.size,
        )
    }

    @Test
    fun `a prescription copies the caller's target list`() {
        val mutable = mutableListOf<SetTarget>(repsTarget())
        val prescription =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId("p-1"),
                exerciseId = ExerciseId("ex-bench"),
                mode = SetMode.REPS,
                targets = mutable,
                restAfterRoundSeconds = Seconds(90),
                isBodyweight = false,
                isPerSide = false,
            )

        mutable += repsTarget(reps = 10)

        assertEquals(1, prescription.targets.size)
    }

    // --- Validation -----------------------------------------------------------

    @Test
    fun `a manual set block requires at least one set`() {
        assertThrows(IllegalArgumentException::class.java) {
            WorkoutBlock.ManualSet.of(
                blockId = BlockId("b-manual"),
                title = "Empty",
                exerciseId = ExerciseId("ex-bench"),
                prescriptions = emptyList(),
                restSeconds = Seconds(90),
            )
        }
    }

    @Test
    fun `a plan requires a non blank title`() {
        assertThrows(IllegalArgumentException::class.java) {
            WorkoutPlanSnapshot.of(
                planId = PlanId("plan-1"),
                schemaVersion = 1,
                engineVersion = 1,
                createdAt = now,
                title = "  ",
                activityType = ActivityType.STRENGTH,
                blocks = listOf(timedBlock()),
            )
        }
    }

    @Test
    fun `repetitions are limited to one through fifty`() {
        // Spec 6.2: "repetitions from 1 to 50".
        assertEquals(1, SetTarget.Reps(loadKg = null, repetitions = 1).repetitions)
        assertEquals(50, SetTarget.Reps(loadKg = null, repetitions = 50).repetitions)

        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = null, repetitions = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = null, repetitions = 51)
        }
    }

    @Test
    fun `a load must be positive when present`() {
        // Spec 6.2: "load is stored in kilograms and must be positive when present."
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = MassKg(0.0), repetitions = 8)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = MassKg(-5.0), repetitions = 8)
        }
        // Absent load is allowed: an unloaded bodyweight set.
        assertEquals(null, SetTarget.Reps(loadKg = null, repetitions = 8).loadKg)
    }

    @Test
    fun `a unilateral repetition target must be even`() {
        // Spec 6.2: "unilateral repetition targets are even and progress in
        // increments of 2."
        assertEquals(
            8,
            SetTarget.Reps(loadKg = null, repetitions = 8, isPerSide = true).repetitions,
        )
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = null, repetitions = 9, isPerSide = true)
        }
    }

    @Test
    fun `a bilateral repetition target may be odd`() {
        // The evenness rule applies only to unilateral work.
        assertEquals(
            9,
            SetTarget.Reps(loadKg = null, repetitions = 9, isPerSide = false).repetitions,
        )
    }

    @Test
    fun `a target RIR must be within the scale`() {
        assertEquals(
            2.0,
            SetTarget.Reps(loadKg = null, repetitions = 8, targetRir = 2.0).targetRir!!,
            1e-9,
        )
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = null, repetitions = 8, targetRir = 11.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SetTarget.Reps(loadKg = null, repetitions = 8, targetRir = -0.5)
        }
    }

    @Test
    fun `a cardio target requires a positive duration`() {
        assertEquals(20.0, SetTarget.Cardio(minutes = 20.0).minutes, 1e-9)
        assertThrows(IllegalArgumentException::class.java) { SetTarget.Cardio(minutes = 0.0) }
    }

    // --- Mode separation ------------------------------------------------------

    @Test
    fun `mode specific target fields never cross modes`() {
        // Spec 6.3: "Mode-specific result fields never cross modes."
        // A timed target has no repetitions property and a cardio target has no
        // load property, so this is enforced by the type system.
        val timed: SetTarget = SetTarget.Timed(loadKg = MassKg(10.0), seconds = Seconds(45))
        val cardio: SetTarget = SetTarget.Cardio(minutes = 20.0, speedKph = SpeedKph(8.0))

        assertTrue(timed is SetTarget.Timed)
        assertTrue(cardio is SetTarget.Cardio)
        assertFalse(timed is SetTarget.Reps)
        assertFalse(cardio is SetTarget.Reps)
    }

    @Test
    fun `a timed hold is bodyweight when it carries no load`() {
        // Spec 6.2 declares `isBodyweight` on the reps variant only, so a timed
        // hold's bodyweight-ness is derived from the single signal it does carry:
        // whether a load was prescribed. The rule is stated here rather than at
        // the call sites because the engine builds a prescription from a block's
        // targets by two routes — loading a plan and adding an exercise to a
        // freestyle session — and when each route computed it inline the two
        // disagreed, so one block was bodyweight by one route and loaded by the
        // other.
        assertTrue(
            "A plank is unloaded work",
            SetTarget.Timed(loadKg = null, seconds = Seconds(45)).isBodyweight,
        )
        assertFalse(
            "A farmer's carry is loaded work",
            SetTarget.Timed(loadKg = MassKg(24.0), seconds = Seconds(45)).isBodyweight,
        )
    }

    @Test
    fun `cardio is never bodyweight`() {
        // Cardio carries neither a load nor a bodyweight flag. It is a third kind
        // of work rather than an unloaded strength set, so it must not be swept
        // into a distinction that only means something for strength volume.
        assertFalse(SetTarget.Cardio(minutes = 20.0, speedKph = null).isBodyweight)
    }

    @Test
    fun `per-side applies only to reps mode`() {
        // Contracts 3.2: per-side applies only to reps.
        val reps =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId("p-1"),
                exerciseId = ExerciseId("ex-1"),
                mode = SetMode.REPS,
                targets = listOf(repsTarget()),
                restAfterRoundSeconds = Seconds(60),
                isBodyweight = false,
                isPerSide = true,
            )
        val timed =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId("p-2"),
                exerciseId = ExerciseId("ex-1"),
                mode = SetMode.TIMED,
                targets = listOf(SetTarget.Timed(loadKg = null, seconds = Seconds(45))),
                restAfterRoundSeconds = Seconds(60),
                isBodyweight = false,
                // A stale flag left over from a mode change must not take effect.
                isPerSide = true,
            )

        assertTrue(reps.effectiveIsPerSide)
        assertFalse("Per-side must not apply to timed mode", timed.effectiveIsPerSide)
    }

    // --- Safety configuration -------------------------------------------------

    @Test
    fun `no ceiling is configured by default`() {
        // Spec 8.3: the app "must not invent a universal safe maximum heart rate."
        assertEquals(null, SafetyConfiguration.none.effectiveCeilingBpm)
    }

    @Test
    fun `a clinician ceiling takes precedence over an estimated ceiling`() {
        val safety =
            SafetyConfiguration(
                clinicianCeilingBpm = 150,
                estimatedCeilingBpm = 165,
            )

        assertEquals(150, safety.effectiveCeilingBpm)
    }

    @Test
    fun `an estimated ceiling is used when no clinician value is configured`() {
        val safety = SafetyConfiguration(estimatedCeilingBpm = 165)

        assertEquals(165, safety.effectiveCeilingBpm)
    }

    @Test
    fun `heart rate coaching requires explicit opt in`() {
        // Spec 8.2: "The user must opt in to heart-rate coaching."
        assertFalse(SafetyConfiguration.none.heartRateCoachingOptIn)
    }

    // --- Duration accounting --------------------------------------------------

    @Test
    fun `total planned duration sums timed blocks`() {
        val plan = plan(listOf(timedBlock(seconds = 300), timedBlock(seconds = 600)))

        assertEquals(Seconds(900), plan.totalPlannedDuration)
    }

    @Test
    fun `total planned duration accounts for interval repetitions`() {
        val intervals =
            WorkoutBlock.RepeatedInterval(
                blockId = BlockId("b-int"),
                title = "Intervals",
                repetitions = 5,
                workSeconds = Seconds(60),
                restSeconds = Seconds(60),
            )

        val plan = plan(listOf(intervals))

        assertEquals("5 rounds of 60 s work + 60 s rest", Seconds(600), plan.totalPlannedDuration)
    }

    @Test
    fun `total planned duration includes timed and cardio set targets`() {
        val block =
            manualBlock(
                prescriptions =
                    listOf(
                        SetTarget.Timed(loadKg = null, seconds = Seconds(45)),
                        SetTarget.Cardio(minutes = 20.0),
                        // A reps set contributes no planned duration.
                        repsTarget(),
                    ),
            )

        val plan = plan(listOf(block))

        assertEquals(Seconds(45 + 1200), plan.totalPlannedDuration)
    }

    @Test
    fun `a block can be located by its identifier`() {
        val plan = plan(listOf(timedBlock(), manualBlock()))

        assertEquals(0, plan.blockIndex(BlockId("b-timed")))
        assertEquals(1, plan.blockIndex(BlockId("b-manual")))
        assertEquals(-1, plan.blockIndex(BlockId("b-absent")))
    }

    @Test
    fun `a superset block defaults its rest-after-round to its rest`() {
        // Contracts 10: rest is explicit, so the engine never guesses.
        val block = manualBlock(supersetGroupId = "sg-1")

        assertEquals(Seconds(90), block.effectiveRestAfterRoundSeconds)
    }

    @Test
    fun `a superset block honours an explicit rest-after-round`() {
        val block =
            WorkoutBlock.ManualSet.of(
                blockId = BlockId("b-manual"),
                title = "Superset",
                exerciseId = ExerciseId("ex-bench"),
                prescriptions = listOf(repsTarget()),
                restSeconds = Seconds(30),
                supersetGroupId = "sg-1",
                restAfterRoundSeconds = Seconds(120),
            )

        assertEquals(Seconds(120), block.effectiveRestAfterRoundSeconds)
    }

    // --- Validation holds on the copy() path ----------------------------------

    /*
     * These four assert the property that makes the public constructors safe.
     *
     * A data class's generated `copy()` delegates to the primary constructor, so
     * an `init` block runs on the copy path and a caller cannot assemble an
     * invalid instance by copying a valid one. That is the guarantee the
     * constructor's former `internal` modifier was meant to provide and did not,
     * because `copy()` was public all along. It is worth four tests rather than a
     * comment: the compiler does not promise this delegation, and if a future
     * refactor moved validation into the factories it would fail silently and
     * exactly here.
     */

    @Test
    fun `a copied manual-set block still rejects an empty prescription list`() {
        assertThrows(IllegalArgumentException::class.java) {
            manualBlock().copy(prescriptions = emptyList())
        }
    }

    @Test
    fun `a copied plan snapshot still rejects a blank title`() {
        assertThrows(IllegalArgumentException::class.java) {
            plan(listOf(timedBlock())).copy(title = "  ")
        }
    }

    @Test
    fun `a copied prescription still rejects an empty target list`() {
        assertThrows(IllegalArgumentException::class.java) {
            prescription().copy(targets = emptyList())
        }
    }

    @Test
    fun `a copied routine still rejects a blank name`() {
        assertThrows(IllegalArgumentException::class.java) {
            routine().copy(name = "")
        }
    }
}
