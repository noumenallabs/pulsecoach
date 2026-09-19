package com.example.pulsecoach.coreengine.progression

import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.IncrementUnit
import com.example.pulsecoach.coremodel.ProgressionKind
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.ProgressionReasonCode
import com.example.pulsecoach.coremodel.SetMode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contracts 7: deterministic strength progression.
 *
 * The contract names a set of scenarios explicitly ("Tests to preserve") and
 * those appear here with their stated numbers: 60 -> 62.5, 60 -> 55, Greyskull
 * 60 -> 65, double progression 40 -> 42.5 with reps reset to 8, timed 45 -> 50
 * and 45 -> 40, per-side 16 -> 18, and the bodyweight six-set cap.
 *
 * The remaining cases encode the written rules one sentence at a time.
 */
class ProgressionPolicyEngineTest {
    private val engine = ProgressionPolicyEngine()
    private val base: Instant = Instant.parse("2026-09-15T10:00:00Z")

    /**
     * One logged session for a single exercise.
     *
     * [targetReps] is the *historical* prescription snapshot the contract
     * requires the decision to be evaluated against.
     */
    private fun record(
        completedReps: List<Int>,
        targetReps: Int = 8,
        targetLoadKg: Double? = 60.0,
        prescribedSetCount: Int = completedReps.size.coerceAtLeast(1),
        targetSeconds: Int? = null,
        mode: SetMode = SetMode.REPS,
        bodyPart: BodyPart = BodyPart.CHEST,
        sessionIndex: Int = 0,
        confirmedWorkingWeightKg: Double? = null,
    ) = ExerciseSessionRecord(
        sessionId = "session-$sessionIndex",
        at = base.plusSeconds(sessionIndex * 86_400L),
        mode = mode,
        bodyPart = bodyPart,
        prescribedSetCount = prescribedSetCount,
        targetReps = targetReps,
        targetSeconds = targetSeconds,
        targetLoadKg = targetLoadKg,
        completedReps = completedReps,
        completedSetCount = completedReps.size,
        confirmedWorkingWeightKg = confirmedWorkingWeightKg,
    )

    /** A request describing what is being prescribed next. */
    private fun request(
        policy: ProgressionPolicy = ProgressionPolicy.LINEAR,
        targetReps: Int = 8,
        targetLoadKg: Double? = 60.0,
        prescribedSetCount: Int = 3,
        targetSeconds: Int? = null,
        mode: SetMode = SetMode.REPS,
        bodyPart: BodyPart = BodyPart.CHEST,
        incrementUnit: IncrementUnit = IncrementUnit.KILOGRAMS,
        exerciseIncrementOverrideKg: Double? = null,
        isPerSide: Boolean = false,
        minimumReps: Int? = null,
        maximumBodyweightReps: Int? = null,
    ) = ProgressionRequest(
        policy = policy,
        mode = mode,
        bodyPart = bodyPart,
        prescribedSetCount = prescribedSetCount,
        targetReps = targetReps,
        targetSeconds = targetSeconds,
        targetLoadKg = targetLoadKg,
        incrementUnit = incrementUnit,
        exerciseIncrementOverrideKg = exerciseIncrementOverrideKg,
        isPerSide = isPerSide,
        minimumReps = minimumReps,
        maximumBodyweightReps = maximumBodyweightReps,
    )

    // =================================================================
    // 7.1 Policy selection
    // =================================================================

    /** C 7.1: "exercise override > routine default > mode default". */
    @Test
    fun `exercise override beats routine default beats mode default`() {
        assertEquals(
            ProgressionPolicy.GREYSKULL,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = ProgressionPolicy.GREYSKULL,
                routineDefault = ProgressionPolicy.LINEAR,
                mode = SetMode.REPS,
            ),
        )
        assertEquals(
            ProgressionPolicy.LINEAR,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = null,
                routineDefault = ProgressionPolicy.LINEAR,
                mode = SetMode.REPS,
            ),
        )
        assertEquals(
            ProgressionPolicy.LINEAR,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = null,
                routineDefault = null,
                mode = SetMode.REPS,
            ),
        )
    }

    /** C 7.1: "Reps default: LINEAR." */
    @Test
    fun `the reps mode default is linear`() {
        assertEquals(
            ProgressionPolicy.LINEAR,
            ProgressionPolicyResolver.modeDefault(SetMode.REPS),
        )
    }

    /** C 7.1: "Timed default: OFF." */
    @Test
    fun `the timed mode default is off`() {
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.modeDefault(SetMode.TIMED),
        )
    }

    /** C 7.1: "Cardio: OFF only." */
    @Test
    fun `cardio accepts only off`() {
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.modeDefault(SetMode.CARDIO),
        )
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = ProgressionPolicy.LINEAR,
                routineDefault = null,
                mode = SetMode.CARDIO,
            ),
        )
    }

    /** C 7.1: "Invalid policy for mode: OFF." */
    @Test
    fun `an invalid policy for the mode resolves to off`() {
        // LINEAR is meaningless for a timed hold.
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = ProgressionPolicy.LINEAR,
                routineDefault = null,
                mode = SetMode.TIMED,
            ),
        )
        // GREYSKULL is a load policy, not a timed one.
        assertEquals(
            ProgressionPolicy.OFF,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = ProgressionPolicy.GREYSKULL,
                routineDefault = null,
                mode = SetMode.TIMED,
            ),
        )
    }

    /** C 7.1: TIMED is a legal policy for the timed mode. */
    @Test
    fun `the timed policy is legal for the timed mode`() {
        assertEquals(
            ProgressionPolicy.TIMED,
            ProgressionPolicyResolver.resolve(
                exerciseOverride = ProgressionPolicy.TIMED,
                routineDefault = null,
                mode = SetMode.TIMED,
            ),
        )
    }

    // =================================================================
    // 7.2 Session evaluation
    // =================================================================

    /** C 7.2: a reps session succeeds when every set is completed at or above target. */
    @Test
    fun `a reps session succeeds when every set meets target`() {
        val sessions = listOf(record(completedReps = listOf(8, 8, 8), targetReps = 8))
        assertTrue(engine.evaluateSession(sessions.first()))
    }

    /** C 7.2: "A checked short set ... is a miss." */
    @Test
    fun `a checked short set is a miss`() {
        val session = record(completedReps = listOf(8, 8, 6), targetReps = 8)
        assertTrue(!engine.evaluateSession(session))
    }

    /** C 7.2: "unchecked set ... is a miss." */
    @Test
    fun `a session with fewer completed sets than prescribed is a miss`() {
        // Three prescribed, but only two logged as completed.
        val session =
            record(
                completedReps = listOf(8, 8),
                targetReps = 8,
                prescribedSetCount = 3,
                // Completed count is what the record reports; two of three.
            ).copy(completedSetCount = 2)
        assertTrue(!engine.evaluateSession(session))
    }

    /** C 7.2: "too few sets is a miss." */
    @Test
    fun `success requires the prescribed set count`() {
        val twoOfThree =
            record(
                completedReps = listOf(8, 8),
                targetReps = 8,
                prescribedSetCount = 3,
            )
        assertTrue(!engine.evaluateSession(twoOfThree))

        val threeOfThree =
            record(
                completedReps = listOf(8, 8, 8),
                targetReps = 8,
                prescribedSetCount = 3,
            )
        assertTrue(engine.evaluateSession(threeOfThree))
    }

    /** C 7.2: "A reps session is successful only when target reps are positive." */
    @Test
    fun `a non-positive target rep count cannot succeed`() {
        val session = record(completedReps = listOf(8, 8, 8), targetReps = 0)
        assertTrue(!engine.evaluateSession(session))
    }

    /** C 7.2: "History from another mode is ignored." */
    @Test
    fun `history from another mode is ignored`() {
        val mixed =
            listOf(
                record(completedReps = listOf(8, 8, 8), sessionIndex = 0),
                record(completedReps = listOf(10, 10, 10), mode = SetMode.TIMED, sessionIndex = 1),
            )
        assertEquals(1, engine.sessionsForMode(mixed, SetMode.REPS).size)
        assertEquals(1, engine.sessionsForMode(mixed, SetMode.TIMED).size)
    }

    /** C 7.2: "Evaluate only sessions containing at least one completed set." */
    @Test
    fun `sessions with no completed set are not evaluated`() {
        val empty = record(completedReps = emptyList(), prescribedSetCount = 3)
        assertTrue(!engine.evaluateSession(empty))
    }

    /** C 7.2: "Stall count is consecutive misses walking backward from the newest session." */
    @Test
    fun `the stall count walks backward from the newest session`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), sessionIndex = 0), // success
                record(completedReps = listOf(8, 8, 5), sessionIndex = 1), // miss
                record(completedReps = listOf(8, 8, 6), sessionIndex = 2), // miss
            )
        assertEquals(2, engine.consecutiveMisses(sessions))
    }

    /** C 7.2: "a success resets it." */
    @Test
    fun `a success resets the stall count`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), sessionIndex = 0), // miss
                record(completedReps = listOf(8, 8, 5), sessionIndex = 1), // miss
                record(completedReps = listOf(8, 8, 8), sessionIndex = 2), // success -> reset
                record(completedReps = listOf(8, 8, 5), sessionIndex = 3), // miss
            )
        assertEquals(1, engine.consecutiveMisses(sessions))
    }

    /** C 7.2: an empty history has no stall. */
    @Test
    fun `an empty history has no stall`() {
        assertEquals(0, engine.consecutiveMisses(emptyList()))
    }

    // =================================================================
    // 7.4 Linear
    // =================================================================

    /** C 7.4: "First session: no target override; establish baseline." */
    @Test
    fun `linear with no history establishes a baseline`() {
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), emptyList())
        assertEquals(ProgressionKind.FIRST, decision.kind)
        assertEquals(ProgressionReasonCode.FIRST_SESSION_BASELINE, decision.reasonCode)
        assertNull(decision.targetLoadKg, "FIRST must not override the base target")
    }

    /** C 7.4 / C 7 "Tests to preserve": 60 -> 62.5 on success. */
    @Test
    fun `linear success adds one increment sixty to sixty two point five`() {
        val sessions = listOf(record(completedReps = listOf(8, 8, 8), targetLoadKg = 60.0))
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(62.5, decision.targetLoadKg!!, 1e-9)
        assertEquals(ProgressionReasonCode.SUCCESS_ADD_INCREMENT, decision.reasonCode)
    }

    /** C 7.4: "Miss: hold current working weight." */
    @Test
    fun `linear miss holds the current working weight`() {
        val sessions = listOf(record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0))
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertEquals(ProgressionKind.HOLD, decision.kind)
        assertEquals(60.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(ProgressionReasonCode.MISS_HOLD, decision.reasonCode)
    }

    /** C 7.4 / C 7 "Tests to preserve": three misses deload, 60 -> 55. */
    @Test
    fun `linear three consecutive misses deload sixty to fifty five`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 0),
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 1),
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 2),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertEquals(ProgressionKind.DELOAD, decision.kind)
        // 60 * 0.9 = 54; snapped to 2.5 -> 55.0, which is below 60, so no extra step.
        assertEquals(55.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(ProgressionReasonCode.MISSES_DELOAD, decision.reasonCode)
    }

    /** C 7.4: two misses is not yet a deload. */
    @Test
    fun `linear two consecutive misses only hold`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 0),
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 1),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertEquals(ProgressionKind.HOLD, decision.kind)
    }

    /** C 7 / spec 25.2: heavy lower-body groups use a 5 kg increment. */
    @Test
    fun `heavy body parts use the larger increment`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetLoadKg = 60.0, bodyPart = BodyPart.UPPER_LEGS),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.LINEAR, bodyPart = BodyPart.UPPER_LEGS),
                sessions,
            )
        assertEquals(65.0, decision.targetLoadKg!!, 1e-9)
    }

    /** C 7.3 / C 7 "Tests to preserve": "Unknown exercise uses the non-heavy increment." */
    @Test
    fun `an unknown body part uses the non-heavy increment`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetLoadKg = 60.0, bodyPart = BodyPart.OTHER),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.LINEAR, bodyPart = BodyPart.OTHER),
                sessions,
            )
        assertEquals(62.5, decision.targetLoadKg!!, 1e-9)
    }

    /** C 7.3 / spec 25.2: an exercise-specific increment overrides the default. */
    @Test
    fun `an exercise specific increment overrides the profile default`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetLoadKg = 60.0, bodyPart = BodyPart.UPPER_LEGS),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.LINEAR,
                    bodyPart = BodyPart.UPPER_LEGS,
                    exerciseIncrementOverrideKg = 1.0,
                ),
                sessions,
            )
        assertEquals(61.0, decision.targetLoadKg!!, 1e-9)
    }

    /** C 7.3: pound increments use their own table. */
    @Test
    fun `pound increments use the pound table`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetLoadKg = 100.0, bodyPart = BodyPart.CHEST),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.LINEAR,
                    targetLoadKg = 100.0,
                    bodyPart = BodyPart.CHEST,
                    incrementUnit = IncrementUnit.POUNDS,
                ),
                sessions,
            )
        // Non-heavy pounds increment is 5 lb.
        assertEquals(105.0, decision.targetLoadKg!!, 1e-9)
    }

    // =================================================================
    // 7.5 Greyskull
    // =================================================================

    /** C 7 "Tests to preserve": Greyskull 60 -> 65 double jump. */
    @Test
    fun `greyskull double jump sixty to sixty five`() {
        // Target 8, final set 16 = 2x target, and every set met target.
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 16), targetReps = 8, targetLoadKg = 60.0),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.GREYSKULL), sessions)
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(65.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(ProgressionReasonCode.SUCCESS_DOUBLE_INCREMENT, decision.reasonCode)
    }

    /** C 7.5: a normal Greyskull success adds a single increment. */
    @Test
    fun `greyskull normal success adds one increment`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 9), targetReps = 8, targetLoadKg = 60.0),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.GREYSKULL), sessions)
        assertEquals(62.5, decision.targetLoadKg!!, 1e-9)
    }

    /** C 7.5: "First miss: 10% deload using the snap rule." */
    @Test
    fun `greyskull first miss deloads ten percent`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), targetReps = 8, targetLoadKg = 60.0),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.GREYSKULL), sessions)
        assertEquals(ProgressionKind.DELOAD, decision.kind)
        assertEquals(55.0, decision.targetLoadKg!!, 1e-9)
    }

    /** C 7.5: "Repeated failures deload from the newly reduced load." */
    @Test
    fun `greyskull repeated failures deload from the reduced load`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0, sessionIndex = 0),
                // The working weight is now the reduced 55.0.
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 55.0, sessionIndex = 1),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.GREYSKULL), sessions)
        assertEquals(ProgressionKind.DELOAD, decision.kind)
        // 55 * 0.9 = 49.5; snapped to 2.5 -> 50.0, below 55, so no extra step.
        assertEquals(50.0, decision.targetLoadKg!!, 1e-9)
    }

    // =================================================================
    // 7.6 Double progression
    // =================================================================

    /** C 7 "Tests to preserve": double progression 40 -> 42.5 with reps reset to 8. */
    @Test
    fun `double progression success at the top adds load and resets reps`() {
        // Top of range is 10; success at 10 with a 2.5 kg increment.
        val sessions =
            listOf(
                record(completedReps = listOf(10, 10, 10), targetReps = 10, targetLoadKg = 40.0),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.DOUBLE_PROGRESSION,
                    targetReps = 10,
                    targetLoadKg = 40.0,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(42.5, decision.targetLoadKg!!, 1e-9)
        // Bottom defaults to max(1, top - 2) = 8.
        assertEquals(8, decision.targetReps)
        assertEquals(ProgressionReasonCode.SUCCESS_AT_TOP_RESET_REPS, decision.reasonCode)
    }

    /** C 7.6: "Bottom defaults to max(1, top - 2)." */
    @Test
    fun `the double progression bottom defaults to top minus two`() {
        assertEquals(8, DoubleProgression.bottom(top = 10, minimumReps = null))
        assertEquals(4, DoubleProgression.bottom(top = 6, minimumReps = null))
        // max(1, 2 - 2) = 1, never zero.
        assertEquals(1, DoubleProgression.bottom(top = 2, minimumReps = null))
        assertEquals(1, DoubleProgression.bottom(top = 1, minimumReps = null))
    }

    /** C 7.6: an explicit minimum is honoured, capped at the top. */
    @Test
    fun `an explicit double progression minimum is capped at the top`() {
        assertEquals(6, DoubleProgression.bottom(top = 10, minimumReps = 6))
        // An absurd minimum must not exceed the top.
        assertEquals(10, DoubleProgression.bottom(top = 10, minimumReps = 15))
    }

    /** C 7.6: a pre-stall miss holds load and picks a bounded next rep target. */
    @Test
    fun `a pre-stall double progression miss holds load and raises reps`() {
        // Top 10, bottom 8. Completed 10, 10, 8 -> lowest is 8, so next target is 9.
        val sessions =
            listOf(
                record(completedReps = listOf(10, 10, 8), targetReps = 10, targetLoadKg = 40.0),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.DOUBLE_PROGRESSION,
                    targetReps = 10,
                    targetLoadKg = 40.0,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.HOLD, decision.kind)
        assertEquals(40.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(9, decision.targetReps)
        assertEquals(ProgressionReasonCode.MISS_HOLD_REDUCE_REPS, decision.reasonCode)
    }

    /** C 7.6: the next rep target is bounded by the top of the range. */
    @Test
    fun `the double progression next rep target never exceeds the top`() {
        // Lowest completed is already the top, so it cannot rise further.
        val sessions =
            listOf(
                record(completedReps = listOf(10, 10, 8), targetReps = 10, targetLoadKg = 40.0),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.DOUBLE_PROGRESSION,
                    targetReps = 9,
                    targetLoadKg = 40.0,
                ),
                sessions,
            )
        assertTrue(decision.targetReps!! <= 9)
    }

    /** C 7.6: "Three consecutive misses: deload and reset reps to bottom." */
    @Test
    fun `double progression three misses deload and reset reps to the bottom`() {
        val sessions =
            listOf(
                record(completedReps = listOf(10, 10, 8), targetReps = 10, targetLoadKg = 40.0, sessionIndex = 0),
                record(completedReps = listOf(10, 10, 8), targetReps = 10, targetLoadKg = 40.0, sessionIndex = 1),
                record(completedReps = listOf(10, 10, 8), targetReps = 10, targetLoadKg = 40.0, sessionIndex = 2),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.DOUBLE_PROGRESSION,
                    targetReps = 10,
                    targetLoadKg = 40.0,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.DELOAD, decision.kind)
        // 40 * 0.9 = 36; 36 / 2.5 = 14.4 -> 14 increments -> 35.0, below 40.
        assertEquals(35.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(8, decision.targetReps)
    }

    // =================================================================
    // 7.7 Unloaded bodyweight
    // =================================================================

    /** C 7.7: "Miss: hold zero load and same reps." */
    @Test
    fun `unloaded bodyweight miss holds zero load and reps`() {
        val sessions =
            listOf(
                record(completedReps = listOf(12, 12, 10), targetReps = 12, targetLoadKg = 0.0),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.UNLOADED_BODYWEIGHT, targetReps = 12, targetLoadKg = 0.0),
                sessions,
            )
        assertEquals(ProgressionKind.HOLD, decision.kind)
        assertEquals(0.0, decision.targetLoadKg!!, 1e-9)
        assertEquals(12, decision.targetReps)
    }

    /** C 7.7: "Success without maximum: add one rep." */
    @Test
    fun `unloaded bodyweight success adds one rep`() {
        val sessions =
            listOf(
                record(completedReps = listOf(12, 12, 12), targetReps = 12, targetLoadKg = 0.0),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.UNLOADED_BODYWEIGHT, targetReps = 12, targetLoadKg = 0.0),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(13, decision.targetReps)
    }

    /** C 7 "Tests to preserve" / C 10: per-side work adds two total reps (16 -> 18). */
    @Test
    fun `unloaded bodyweight per side success adds two total reps sixteen to eighteen`() {
        val sessions =
            listOf(
                record(completedReps = listOf(16, 16, 16), targetReps = 16, targetLoadKg = 0.0),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.UNLOADED_BODYWEIGHT,
                    targetReps = 16,
                    targetLoadKg = 0.0,
                    isPerSide = true,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(18, decision.targetReps)
        assertTrue(decision.targetReps!! % 2 == 0, "Per-side targets stay even")
    }

    /** C 7.7: "Success at maximumBodyweightReps: add one set and reset reps." */
    @Test
    fun `unloaded bodyweight at maximum reps adds a set and resets reps`() {
        val sessions =
            listOf(
                record(completedReps = listOf(20, 20, 20), targetReps = 20, targetLoadKg = 0.0),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.UNLOADED_BODYWEIGHT,
                    targetReps = 20,
                    targetLoadKg = 0.0,
                    prescribedSetCount = 3,
                    maximumBodyweightReps = 20,
                    minimumReps = 10,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(4, decision.targetSetCount)
        assertEquals(10, decision.targetReps)
        assertEquals(ProgressionReasonCode.SUCCESS_AT_MAX_REPS_ADD_SET, decision.reasonCode)
    }

    /** C 7 "Tests to preserve": bodyweight set cap 6. */
    @Test
    fun `unloaded bodyweight never exceeds six sets`() {
        val sessions =
            listOf(
                record(
                    completedReps = listOf(20, 20, 20, 20, 20, 20),
                    targetReps = 20,
                    targetLoadKg = 0.0,
                    prescribedSetCount = 6,
                ),
            )
        val decision =
            engine.decide(
                request(
                    policy = ProgressionPolicy.UNLOADED_BODYWEIGHT,
                    targetReps = 20,
                    targetLoadKg = 0.0,
                    prescribedSetCount = 6,
                    maximumBodyweightReps = 20,
                    minimumReps = 10,
                ),
                sessions,
            )
        assertEquals(ProgressionKind.HOLD, decision.kind)
        assertEquals(6, decision.targetSetCount)
        assertEquals(ProgressionReasonCode.AT_SET_CAP_HOLD, decision.reasonCode)
    }

    /** C 7.7: "Once added load is logged, normal load progression applies." */
    @Test
    fun `once added load is logged normal load progression applies`() {
        // The last logged working weight is 10 kg, so the unloaded override is
        // not triggered and LINEAR takes over.
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetReps = 8, targetLoadKg = 10.0),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.UNLOADED_BODYWEIGHT, targetReps = 8, targetLoadKg = 10.0),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(12.5, decision.targetLoadKg!!, 1e-9)
        assertEquals(ProgressionReasonCode.ADDED_LOAD_DETECTED, decision.reasonCode)
    }

    /** C 7.7: the override is triggered by a zero working weight, not only a flag. */
    @Test
    fun `the unloaded override is triggered by a zero working weight`() {
        val sessions =
            listOf(
                record(completedReps = listOf(12, 12, 12), targetReps = 12, targetLoadKg = 0.0),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.LINEAR, targetReps = 12, targetLoadKg = 0.0),
                sessions,
            )
        // Even under LINEAR, a zero load routes through the unloaded rules.
        assertEquals(13, decision.targetReps)
        assertEquals(0.0, decision.targetLoadKg!!, 1e-9)
    }

    // =================================================================
    // 7.8 Timed
    // =================================================================

    /** C 7 "Tests to preserve": timed 45 -> 50 on success. */
    @Test
    fun `timed success adds five seconds forty five to fifty`() {
        val sessions =
            listOf(
                record(
                    completedReps = emptyList(),
                    targetSeconds = 45,
                    targetLoadKg = null,
                    mode = SetMode.TIMED,
                    prescribedSetCount = 3,
                    // Three holds of 45s each.
                ).copy(completedHoldSeconds = listOf(45, 45, 45), completedSetCount = 3),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.TIMED, mode = SetMode.TIMED, targetSeconds = 45),
                sessions,
            )
        assertEquals(ProgressionKind.UP, decision.kind)
        assertEquals(50, decision.targetSeconds)
    }

    /** C 7.8: "Miss: hold target." */
    @Test
    fun `timed miss holds the target`() {
        val sessions =
            listOf(
                record(
                    completedReps = emptyList(),
                    targetSeconds = 45,
                    targetLoadKg = null,
                    mode = SetMode.TIMED,
                    prescribedSetCount = 3,
                ).copy(completedHoldSeconds = listOf(45, 45, 30), completedSetCount = 3),
            )
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.TIMED, mode = SetMode.TIMED, targetSeconds = 45),
                sessions,
            )
        assertEquals(ProgressionKind.HOLD, decision.kind)
        assertEquals(45, decision.targetSeconds)
    }

    /** C 7 "Tests to preserve": timed 45 -> 40 after three misses. */
    @Test
    fun `timed three misses reduce the target forty five to forty`() {
        val miss = { i: Int ->
            record(
                completedReps = emptyList(),
                targetSeconds = 45,
                targetLoadKg = null,
                mode = SetMode.TIMED,
                prescribedSetCount = 3,
                sessionIndex = i,
            ).copy(completedHoldSeconds = listOf(45, 45, 30), completedSetCount = 3)
        }
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.TIMED, mode = SetMode.TIMED, targetSeconds = 45),
                listOf(miss(0), miss(1), miss(2)),
            )
        assertEquals(ProgressionKind.DELOAD, decision.kind)
        assertEquals(40, decision.targetSeconds)
    }

    // =================================================================
    // 7.9 Application and auditability
    // =================================================================

    /** C 7.9: "OFF and FIRST return base targets unchanged." */
    @Test
    fun `off returns the base targets unchanged`() {
        val decision =
            engine.decide(
                request(policy = ProgressionPolicy.OFF),
                listOf(record(completedReps = listOf(8, 8, 8))),
            )
        assertEquals(ProgressionKind.OFF, decision.kind)
        assertNull(decision.targetLoadKg)
        assertNull(decision.targetReps)
        assertEquals(ProgressionReasonCode.PROGRESSION_OFF, decision.reasonCode)
    }

    /** Spec 20.23 / C 7.1: every proposal is auditable. */
    @Test
    fun `every proposal exposes policy version reason code and source session`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetLoadKg = 60.0, sessionIndex = 0),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertEquals(1, decision.policyVersion)
        assertEquals("session-0", decision.sourceSessionId)
        assertEquals(60.0, decision.previousTargetLoadKg!!, 1e-9)
        assertEquals(62.5, decision.targetLoadKg!!, 1e-9)
        assertTrue(decision.isAuditable)
    }

    /** Spec 20.18: "A missed or incomplete session never advances the next load." */
    @Test
    fun `a missed session never advances the load`() {
        val sessions =
            listOf(
                record(completedReps = listOf(8, 8, 5), targetLoadKg = 60.0),
            )
        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), sessions)
        assertNotNull(decision.targetLoadKg)
        assertTrue(decision.targetLoadKg!! <= 60.0, "A miss must not increase the load")
    }

    /** C 7 "Tests to preserve": "Legacy targetless history never manufactures a stall." */
    @Test
    fun `legacy targetless history never manufactures a stall`() {
        // Historical sessions with no recorded target cannot be judged, so they
        // are skipped rather than counted as misses.
        val legacy =
            listOf(
                record(completedReps = listOf(8, 8, 8), targetReps = 8, prescribedSetCount = 3, sessionIndex = 0)
                    .copy(targetReps = null),
                record(completedReps = listOf(8, 8, 8), targetReps = 8, prescribedSetCount = 3, sessionIndex = 1)
                    .copy(targetReps = null),
                record(completedReps = listOf(8, 8, 8), targetReps = 8, prescribedSetCount = 3, sessionIndex = 2)
                    .copy(targetReps = null),
            )
        assertEquals(0, engine.consecutiveMisses(legacy))

        val decision = engine.decide(request(policy = ProgressionPolicy.LINEAR), legacy)
        assertEquals(ProgressionReasonCode.LEGACY_NO_TARGET, decision.reasonCode)
        assertNull(decision.targetLoadKg)
    }

    /** C 7.9: a set-count increase clones the last uncompleted target, never shrinks. */
    @Test
    fun `progression never shrinks an already created session`() {
        val existing =
            listOf(
                TargetSnapshot(loadKg = 60.0, reps = 8, seconds = null, setCount = 3),
            )
        val proposed = TargetSnapshot(loadKg = 55.0, reps = 6, seconds = null, setCount = 2)
        val applied =
            engine.apply(
                existing = existing,
                proposal = proposed,
                controlledFields = ProgressionFields.ALL,
            )
        assertEquals(60.0, applied.first().loadKg!!, 1e-9)
        assertEquals(8, applied.first().reps)
        assertEquals(3, applied.first().setCount)
    }

    /** C 7.9: "Apply only fields the decision controls." */
    @Test
    fun `only controlled fields are applied`() {
        val existing = listOf(TargetSnapshot(loadKg = 60.0, reps = 8, seconds = null, setCount = 3))
        val proposed = TargetSnapshot(loadKg = 62.5, reps = 10, seconds = null, setCount = 5)
        val applied =
            engine.apply(
                existing = existing,
                proposal = proposed,
                controlledFields = ProgressionFields.LOAD_ONLY,
            )
        assertEquals(62.5, applied.first().loadKg!!, 1e-9)
        assertEquals(8, applied.first().reps, "reps is not policy-controlled here")
        assertEquals(3, applied.first().setCount, "set count is not policy-controlled here")
    }
}
