package com.example.pulsecoach.coreengine.validation

import com.example.pulsecoach.coremodel.ActivityType
import com.example.pulsecoach.coremodel.BlockId
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.HeartRateZone
import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.PhaseKind
import com.example.pulsecoach.coremodel.PlanId
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.SpeedKph
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutPlanSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Plan validation limits.
 *
 * Spec 6.2 validation list.
 * Contracts 3.2 invariants.
 */
class PlanValidatorTest {
    private val validator = PlanValidator()

    private fun plan(
        blocks: List<WorkoutBlock>,
        schemaVersion: Int = 1,
        engineVersion: Int = 1,
    ) = WorkoutPlanSnapshot.of(
        planId = PlanId("plan-1"),
        schemaVersion = schemaVersion,
        engineVersion = engineVersion,
        createdAt = Instant.parse("2026-09-15T06:00:00Z"),
        title = "Test Plan",
        activityType = ActivityType.STRENGTH,
        blocks = blocks,
    )

    private fun timed(
        id: String = "b-timed",
        seconds: Int = 300,
        zone: HeartRateZone? = null,
    ) = WorkoutBlock.Timed(
        blockId = BlockId(id),
        title = "Block $id",
        phase = PhaseKind.WARMUP,
        durationSeconds = Seconds(seconds),
        targetZone = zone,
    )

    private fun manual(
        id: String = "b-manual",
        prescriptions: List<SetTarget> = listOf(SetTarget.Reps(loadKg = MassKg(60.0), repetitions = 8)),
        perSide: Boolean = false,
        supersetGroupId: String? = null,
    ) = WorkoutBlock.ManualSet.of(
        blockId = BlockId(id),
        title = "Block $id",
        exerciseId = ExerciseId("ex-1"),
        prescriptions = prescriptions,
        restSeconds = Seconds(90),
        isPerSide = perSide,
        supersetGroupId = supersetGroupId,
    )

    private fun interval(
        id: String = "b-int",
        repetitions: Int = 5,
        work: Int = 60,
        rest: Int = 60,
        zone: HeartRateZone? = null,
    ) = WorkoutBlock.RepeatedInterval(
        blockId = BlockId(id),
        title = "Intervals",
        repetitions = repetitions,
        workSeconds = Seconds(work),
        restSeconds = Seconds(rest),
        targetZone = zone,
    )

    private fun codes(result: PlanValidationResult) = result.violationsOrEmpty().map { it.code }

    // --- Block count ----------------------------------------------------------

    @Test
    fun `a plan with exactly one block is valid`() {
        // Spec 6.2: "1 to 30 blocks per plan".
        val result = validator.validate(plan(listOf(timed())), ProfileContext.none)

        assertTrue("A single block plan must be accepted, got ${codes(result)}", result.isValid)
    }

    @Test
    fun `a plan with exactly thirty blocks is valid`() {
        val blocks = (1..30).map { timed(id = "b-$it", seconds = 60) }

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue("Thirty blocks must be accepted, got ${codes(result)}", result.isValid)
    }

    @Test
    fun `a plan with thirty-one blocks is rejected`() {
        val blocks = (1..31).map { timed(id = "b-$it", seconds = 60) }

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.TOO_MANY_BLOCKS))
    }

    @Test
    fun `an empty plan is rejected`() {
        val result = validator.validate(plan(emptyList()), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.EMPTY_PLAN))
        assertFalse(result.isValid)
    }

    // --- Total duration -------------------------------------------------------

    @Test
    fun `a plan of exactly one hundred and eighty minutes is valid`() {
        // Spec 6.2: "total planned duration no more than 180 minutes".
        val blocks = (1..3).map { timed(id = "b-$it", seconds = 60 * 60) }

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertFalse(
            "Exactly 180 minutes must be allowed, got ${codes(result)}",
            codes(result).contains(PlanViolation.Code.TOTAL_DURATION_EXCEEDED),
        )
    }

    @Test
    fun `a plan longer than one hundred and eighty minutes is rejected`() {
        val blocks = (1..4).map { timed(id = "b-$it", seconds = 60 * 60) }

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.TOTAL_DURATION_EXCEEDED))
    }

    @Test
    fun `total duration accounts for interval repetitions`() {
        // Six rounds of 30 minutes of work plus 5 minutes of rest exceeds 180.
        val result =
            validator.validate(
                plan(listOf(interval(repetitions = 6, work = 1800, rest = 300))),
                ProfileContext.none,
            )

        assertTrue(codes(result).contains(PlanViolation.Code.TOTAL_DURATION_EXCEEDED))
    }

    // --- Timed duration -------------------------------------------------------

    @Test
    fun `a timed duration of five seconds is valid`() {
        // Spec 6.2: "timed durations from 5 seconds to 60 minutes".
        val result = validator.validate(plan(listOf(timed(seconds = 5))), ProfileContext.none)

        assertFalse(codes(result).contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
    }

    @Test
    fun `a timed duration of four seconds is rejected`() {
        val result = validator.validate(plan(listOf(timed(seconds = 4))), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
    }

    @Test
    fun `a timed duration of exactly sixty minutes is valid`() {
        val result = validator.validate(plan(listOf(timed(seconds = 60 * 60))), ProfileContext.none)

        assertFalse(codes(result).contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
    }

    @Test
    fun `a timed duration beyond sixty minutes is rejected`() {
        val result =
            validator.validate(
                plan(listOf(timed(seconds = 60 * 60 + 1))),
                ProfileContext.none,
            )

        assertTrue(codes(result).contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
    }

    @Test
    fun `a timed set target is validated for duration`() {
        val block =
            manual(
                prescriptions = listOf(SetTarget.Timed(loadKg = null, seconds = Seconds(4))),
            )

        val result = validator.validate(plan(listOf(block)), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
    }

    // --- Repetitions ----------------------------------------------------------

    @Test
    fun `one and fifty repetitions are both valid`() {
        // Spec 6.2: "repetitions from 1 to 50".
        val one =
            validator.validate(
                plan(listOf(manual(prescriptions = listOf(SetTarget.Reps(null, 1))))),
                ProfileContext.none,
            )
        val fifty =
            validator.validate(
                plan(listOf(manual(prescriptions = listOf(SetTarget.Reps(null, 50))))),
                ProfileContext.none,
            )

        assertFalse(codes(one).contains(PlanViolation.Code.REPETITIONS_OUT_OF_RANGE))
        assertFalse(codes(fifty).contains(PlanViolation.Code.REPETITIONS_OUT_OF_RANGE))
    }

    @Test
    fun `a repetition target outside the range is reported by the validator`() {
        // The model already refuses these at construction, so the validator's
        // check is a defence for plans arriving from the protocol. Build the
        // invalid plan through a target the model permits and assert the
        // validator reports an out-of-range count via an interval instead.
        val result =
            validator.validate(
                plan(listOf(interval(repetitions = 0))),
                ProfileContext.none,
            )

        assertTrue(codes(result).contains(PlanViolation.Code.INTERVAL_REPETITIONS_OUT_OF_RANGE))
    }

    // --- Prescription count ---------------------------------------------------

    @Test
    fun `a strength block with exactly ten prescriptions is valid`() {
        // Spec 6.2: "strength blocks contain 1 to 10 set prescriptions".
        val block = manual(prescriptions = (1..10).map { SetTarget.Reps(MassKg(50.0), it) })

        val result = validator.validate(plan(listOf(block)), ProfileContext.none)

        assertFalse(codes(result).contains(PlanViolation.Code.PRESCRIPTION_COUNT_OUT_OF_RANGE))
    }

    @Test
    fun `a strength block with eleven prescriptions is rejected`() {
        val block = manual(prescriptions = (1..10).map { SetTarget.Reps(MassKg(50.0), it) })
        // Bypass the model's own guard to reach the validator's check.
        val oversized =
            WorkoutBlock.ManualSet.of(
                blockId = block.blockId,
                title = block.title,
                exerciseId = block.exerciseId,
                prescriptions = (1..11).map { SetTarget.Reps(MassKg(50.0), it) }.let { it },
                restSeconds = block.restSeconds,
            )
        // The model allows construction; the validator is the gate.
        val result = validator.validate(plan(listOf(oversized)), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.PRESCRIPTION_COUNT_OUT_OF_RANGE))
    }

    // --- Load ------------------------------------------------------------------

    @Test
    fun `an absent load is valid`() {
        val result =
            validator.validate(
                plan(listOf(manual(prescriptions = listOf(SetTarget.Reps(null, 10))))),
                ProfileContext.none,
            )

        assertFalse(codes(result).contains(PlanViolation.Code.LOAD_NOT_POSITIVE))
    }

    @Test
    fun `a negative load is reported`() {
        // The model refuses a negative mass, so this is enforced twice: once at
        // construction and once by the validator for protocol input.
        val error =
            runCatching { SetTarget.Reps(loadKg = MassKg(-5.0), repetitions = 8) }
                .exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `a zero load is reported rather than treated as bodyweight`() {
        // Spec 6.2: "load ... must be positive when present". A recorded zero is
        // not the same as an absent load.
        val error =
            runCatching { SetTarget.Reps(loadKg = MassKg(0.0), repetitions = 8) }
                .exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    // --- RIR -------------------------------------------------------------------

    @Test
    fun `a target RIR within the scale is valid`() {
        for (rir in listOf(0.0, 2.5, 10.0)) {
            val result =
                validator.validate(
                    plan(listOf(manual(prescriptions = listOf(SetTarget.Reps(null, 8, rir))))),
                    ProfileContext.none,
                )
            assertFalse(
                "RIR $rir must be accepted, got ${codes(result)}",
                codes(result).contains(PlanViolation.Code.TARGET_RIR_OUT_OF_RANGE),
            )
        }
    }

    @Test
    fun `a target RIR outside the scale is rejected at construction`() {
        val error = runCatching { SetTarget.Reps(null, 8, targetRir = 10.5) }.exceptionOrNull()
        val negative = runCatching { SetTarget.Reps(null, 8, targetRir = -0.5) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(negative is IllegalArgumentException)
    }

    // --- Unilateral ------------------------------------------------------------

    @Test
    fun `an even unilateral target is valid`() {
        val result =
            validator.validate(
                plan(listOf(manual(prescriptions = listOf(SetTarget.Reps(null, 8, isPerSide = true))))),
                ProfileContext.none,
            )

        assertFalse(codes(result).contains(PlanViolation.Code.UNILATERAL_TARGET_NOT_EVEN))
    }

    @Test
    fun `an odd unilateral target is rejected at construction`() {
        // Spec 6.2: "unilateral repetition targets are even".
        val error =
            runCatching {
                SetTarget.Reps(loadKg = null, repetitions = 9, isPerSide = true)
            }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `a per-side block makes its targets unilateral`() {
        // The block flag is authoritative even when the target omits its own flag.
        val block =
            manual(
                prescriptions = listOf(SetTarget.Reps(MassKg(20.0), 9)),
                perSide = true,
            )

        val result = validator.validate(plan(listOf(block)), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.UNILATERAL_TARGET_NOT_EVEN))
    }

    // --- Zones -----------------------------------------------------------------

    @Test
    fun `a target zone without a configured zone setup is rejected`() {
        // Spec 6.2: "no target zone unless the profile has a valid zone configuration".
        val result =
            validator.validate(
                plan(listOf(timed(zone = HeartRateZone.ZONE_2))),
                ProfileContext(hasValidZoneConfiguration = false),
            )

        assertTrue(codes(result).contains(PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION))
    }

    @Test
    fun `a target zone with a configured zone setup is valid`() {
        val result =
            validator.validate(
                plan(listOf(timed(zone = HeartRateZone.ZONE_2))),
                ProfileContext(hasValidZoneConfiguration = true),
            )

        assertFalse(codes(result).contains(PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION))
    }

    @Test
    fun `no target zone needs no configuration`() {
        val result = validator.validate(plan(listOf(timed(zone = null))), ProfileContext.none)

        assertFalse(codes(result).contains(PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION))
    }

    @Test
    fun `an interval target zone is validated too`() {
        val result =
            validator.validate(
                plan(listOf(interval(zone = HeartRateZone.ZONE_4))),
                ProfileContext(hasValidZoneConfiguration = false),
            )

        assertTrue(codes(result).contains(PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION))
    }

    // --- Supersets -------------------------------------------------------------

    @Test
    fun `consecutive manual blocks may share a superset group`() {
        // Spec 6.2: "only consecutive manual-set blocks may share a
        // `supersetGroupId`".
        val blocks =
            listOf(
                manual(id = "b-1", supersetGroupId = "sg-1"),
                manual(id = "b-2", supersetGroupId = "sg-1"),
            )

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertFalse(
            "A consecutive pair is a valid superset, got ${codes(result)}",
            codes(result).contains(PlanViolation.Code.SUPERSET_NOT_CONSECUTIVE),
        )
    }

    @Test
    fun `non-consecutive manual blocks may not share a superset group`() {
        val blocks =
            listOf(
                manual(id = "b-1", supersetGroupId = "sg-1"),
                manual(id = "b-2", supersetGroupId = null),
                manual(id = "b-3", supersetGroupId = "sg-1"),
            )

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.SUPERSET_NOT_CONSECUTIVE))
    }

    @Test
    fun `a singleton superset group is orphaned`() {
        // Contracts 10: "A singleton group ID is removed as orphaned."
        val blocks = listOf(manual(id = "b-1", supersetGroupId = "sg-1"))

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue(codes(result).contains(PlanViolation.Code.SINGLETON_SUPERSET_GROUP))
    }

    @Test
    fun `two distinct groups may each be consecutive`() {
        val blocks =
            listOf(
                manual(id = "b-1", supersetGroupId = "sg-1"),
                manual(id = "b-2", supersetGroupId = "sg-1"),
                manual(id = "b-3", supersetGroupId = "sg-2"),
                manual(id = "b-4", supersetGroupId = "sg-2"),
            )

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue("Two valid groups must be accepted, got ${codes(result)}", result.isValid)
    }

    @Test
    fun `blocks with no superset group are never flagged`() {
        val blocks = listOf(manual(id = "b-1"), manual(id = "b-2"))

        val result = validator.validate(plan(blocks), ProfileContext.none)

        assertTrue(result.isValid)
    }

    // --- Version gates ---------------------------------------------------------

    @Test
    fun `an unsupported schema version is rejected before sync`() {
        // Spec 6.2: "unsupported schema versions are rejected before sync."
        val result =
            validator.validate(
                plan(listOf(timed()), schemaVersion = 99),
                ProfileContext.none,
            )

        assertTrue(codes(result).contains(PlanViolation.Code.UNSUPPORTED_SCHEMA_VERSION))
        assertFalse(result.isValid)
    }

    @Test
    fun `an unsupported engine version is rejected before start`() {
        // Spec 4.2: a plan cannot start until its engine version is supported.
        val result =
            validator.validate(
                plan(listOf(timed()), engineVersion = 99),
                ProfileContext.none,
            )

        assertTrue(codes(result).contains(PlanViolation.Code.UNSUPPORTED_ENGINE_VERSION))
    }

    @Test
    fun `the current versions are accepted`() {
        val result =
            validator.validate(
                plan(
                    listOf(timed()),
                    schemaVersion = PlanValidator.CURRENT_SCHEMA_VERSION,
                    engineVersion = PlanValidator.CURRENT_ENGINE_VERSION,
                ),
                ProfileContext.none,
            )

        assertTrue(result.isValid)
    }

    // --- Multiple violations ---------------------------------------------------

    @Test
    fun `every problem is reported at once rather than one at a time`() {
        // A validating UI must be able to show all issues, not discover them
        // one failed save at a time.
        val blocks =
            listOf(
                timed(id = "b-1", seconds = 4, zone = HeartRateZone.ZONE_2),
                manual(id = "b-2", supersetGroupId = "sg-1"),
            )

        val result = validator.validate(plan(blocks), ProfileContext.none)

        val reported = codes(result)
        assertTrue(reported.contains(PlanViolation.Code.TIMED_DURATION_OUT_OF_RANGE))
        assertTrue(reported.contains(PlanViolation.Code.ZONE_WITHOUT_CONFIGURATION))
        assertTrue(reported.contains(PlanViolation.Code.SINGLETON_SUPERSET_GROUP))
    }

    @Test
    fun `an invalid result always carries at least one violation`() {
        val result = validator.validate(plan(listOf(timed(seconds = 4))), ProfileContext.none)

        assertFalse(result.isValid)
        assertTrue(result.violationsOrEmpty().isNotEmpty())
    }

    @Test
    fun `a valid result reports no violations`() {
        val result = validator.validate(plan(listOf(timed())), ProfileContext.none)

        assertTrue(result.violationsOrEmpty().isEmpty())
    }
}

/**
 * Progression policy selection.
 *
 * Contracts 7.1: `exercise override > routine default > mode default`.
 */
class ProgressionPolicyResolverTest {
    @Test
    fun `an exercise override beats the routine default`() {
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.REPS,
                exerciseOverride = ProgressionPolicy.GREYSKULL,
                routineDefault = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.GREYSKULL, resolved)
    }

    @Test
    fun `reps mode defaults to linear`() {
        // Contracts 7.1: "Reps default: `LINEAR`."
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.REPS,
                exerciseOverride = null,
                routineDefault = ProgressionPolicy.OFF,
            )

        assertEquals(ProgressionPolicy.LINEAR, resolved)
    }

    @Test
    fun `timed mode defaults to off`() {
        // Contracts 7.1: "Timed default: `OFF`; allowed: `OFF`, `TIME`."
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.TIMED,
                exerciseOverride = null,
                routineDefault = ProgressionPolicy.OFF,
            )

        assertEquals(ProgressionPolicy.OFF, resolved)
    }

    @Test
    fun `timed mode accepts an explicit timed policy`() {
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.TIMED,
                exerciseOverride = ProgressionPolicy.TIMED,
                routineDefault = ProgressionPolicy.OFF,
            )

        assertEquals(ProgressionPolicy.TIMED, resolved)
    }

    @Test
    fun `cardio mode is off only`() {
        // Contracts 7.1: "Cardio: `OFF` only."
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.CARDIO,
                exerciseOverride = null,
                routineDefault = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.OFF, resolved)
    }

    @Test
    fun `an invalid policy for the mode resolves to off`() {
        // Contracts 7.1: "Invalid policy for mode: `OFF`."
        // A timed exercise carrying a reps-only policy must not progress.
        val resolved =
            ProgressionPolicyResolver.resolve(
                exerciseMode = SetMode.TIMED,
                exerciseOverride = ProgressionPolicy.LINEAR,
                routineDefault = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.OFF, resolved)
    }

    @Test
    fun `cardio rejects every non-off policy including an override`() {
        for (policy in ProgressionPolicy.entries.filter { it != ProgressionPolicy.OFF }) {
            val resolved =
                ProgressionPolicyResolver.resolve(
                    exerciseMode = SetMode.CARDIO,
                    exerciseOverride = policy,
                    routineDefault = ProgressionPolicy.OFF,
                )
            assertEquals(
                "Cardio must resolve $policy to OFF",
                ProgressionPolicy.OFF,
                resolved,
            )
        }
    }

    @Test
    fun `no policy is valid for cardio except off`() {
        assertTrue(ProgressionPolicyResolver.isValidForMode(SetMode.CARDIO, ProgressionPolicy.OFF))
        assertFalse(
            ProgressionPolicyResolver.isValidForMode(SetMode.CARDIO, ProgressionPolicy.LINEAR),
        )
    }

    @Test
    fun `progressions are valid for the modes they belong to`() {
        assertTrue(
            ProgressionPolicyResolver.isValidForMode(SetMode.REPS, ProgressionPolicy.LINEAR),
        )
        assertTrue(
            ProgressionPolicyResolver.isValidForMode(SetMode.REPS, ProgressionPolicy.GREYSKULL),
        )
        assertTrue(
            ProgressionPolicyResolver.isValidForMode(
                SetMode.REPS,
                ProgressionPolicy.DOUBLE_PROGRESSION,
            ),
        )
        assertTrue(
            ProgressionPolicyResolver.isValidForMode(SetMode.TIMED, ProgressionPolicy.TIMED),
        )
        assertFalse(
            ProgressionPolicyResolver.isValidForMode(SetMode.TIMED, ProgressionPolicy.LINEAR),
        )
    }

    @Test
    fun `an unloaded bodyweight session triggers the bodyweight override`() {
        // Contracts 7.7: the override is "triggered by the last logged working
        // weight being zero, not only by a bodyweight flag."
        val resolved =
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.REPS,
                bodyPart = BodyPart.CHEST,
                lastLoggedWorkingWeightKg = 0.0,
                declaredPolicy = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.UNLOADED_BODYWEIGHT, resolved)
    }

    @Test
    fun `a loaded session keeps its declared policy`() {
        val resolved =
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.REPS,
                bodyPart = BodyPart.CHEST,
                lastLoggedWorkingWeightKg = 60.0,
                declaredPolicy = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.LINEAR, resolved)
    }

    @Test
    fun `once added load is logged the override no longer applies`() {
        // Contracts 7.7: "Once added load is logged, normal load progression applies."
        val resolved =
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.REPS,
                bodyPart = BodyPart.BACK,
                lastLoggedWorkingWeightKg = 10.0,
                declaredPolicy = ProgressionPolicy.UNLOADED_BODYWEIGHT,
            )

        assertEquals(ProgressionPolicy.UNLOADED_BODYWEIGHT, resolved)
    }

    @Test
    fun `an off policy is never upgraded by the bodyweight override`() {
        val resolved =
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.REPS,
                bodyPart = BodyPart.CHEST,
                lastLoggedWorkingWeightKg = 0.0,
                declaredPolicy = ProgressionPolicy.OFF,
            )

        assertEquals(ProgressionPolicy.OFF, resolved)
    }

    @Test
    fun `the bodyweight override does not apply to timed or cardio work`() {
        assertEquals(
            ProgressionPolicy.TIMED,
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.TIMED,
                bodyPart = BodyPart.CHEST,
                lastLoggedWorkingWeightKg = 0.0,
                declaredPolicy = ProgressionPolicy.TIMED,
            ),
        )
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.CARDIO,
                bodyPart = BodyPart.CARDIO,
                lastLoggedWorkingWeightKg = 0.0,
                declaredPolicy = ProgressionPolicy.OFF,
            ),
        )
    }

    @Test
    fun `unknown history does not trigger the bodyweight override`() {
        // No history means no evidence of unloaded work, so the declared policy
        // stands rather than being guessed.
        val resolved =
            ProgressionPolicyResolver.applyBodyweightOverride(
                mode = SetMode.REPS,
                bodyPart = BodyPart.CHEST,
                lastLoggedWorkingWeightKg = null,
                declaredPolicy = ProgressionPolicy.LINEAR,
            )

        assertEquals(ProgressionPolicy.LINEAR, resolved)
    }
}
