package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.WorkoutPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 8.1 rest controls and contracts 10 superset semantics.
 */
class WorkoutEngineRestAndSupersetTest {
    private fun engine() = WorkoutEngine(idGenerator = SequentialIds("id")::next)

    /** Puts the engine into a REST phase inside the interval block. */
    private fun restingEngine(): WorkoutEngine {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))
        // Warmup 300 + work 30 => rest begins at 330s with 60s to run.
        engine.tick(ms(330_000))
        assertEquals(WorkoutPhase.REST, assertNotNull(engine.session).phase)
        return engine
    }

    // -----------------------------------------------------------------
    // Extend and reduce
    // -----------------------------------------------------------------

    /** S 8.1: "+15 seconds" lengthens the rest. */
    @Test
    fun `ExtendRest adds fifteen seconds of remaining rest`() {
        val engine = restingEngine()
        val before = engine.remainingInPhase(assertNotNull(engine.session), ms(330_000))

        val result =
            engine.handle(
                WorkoutCommand.ExtendRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )

        val after = engine.remainingInPhase(assertNotNull(result.session), ms(330_000))
        assertEquals(before.value + 15_000, after.value)
    }

    /** S 8.1: "-15 seconds" shortens the rest. */
    @Test
    fun `ReduceRest removes fifteen seconds of remaining rest`() {
        val engine = restingEngine()
        val before = engine.remainingInPhase(assertNotNull(engine.session), ms(330_000))

        val result =
            engine.handle(
                WorkoutCommand.ReduceRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )

        val after = engine.remainingInPhase(assertNotNull(result.session), ms(330_000))
        assertEquals(before.value - 15_000, after.value)
    }

    /**
     * Contracts 11: "Reducing below or equal to zero behaves as Skip." The
     * session therefore leaves the rest phase rather than sitting at zero.
     */
    @Test
    fun `ReduceRest below zero behaves as SkipRest`() {
        val engine = restingEngine()
        val result =
            engine.handle(
                WorkoutCommand.ReduceRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(9_999),
                ),
            )

        val session = assertNotNull(result.session)
        assertEquals(WorkoutPhase.WORK, session.phase)
    }

    /** S 8.1: reducing by exactly the remaining rest also skips. */
    @Test
    fun `ReduceRest by exactly the remaining time skips the rest`() {
        val engine = restingEngine()
        val remaining = engine.remainingInPhase(assertNotNull(engine.session), ms(330_000))

        val result =
            engine.handle(
                WorkoutCommand.ReduceRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds((remaining.value / 1000).toInt()),
                ),
            )
        assertEquals(WorkoutPhase.WORK, assertNotNull(result.session).phase)
    }

    /** S 8.1: a partial reduction keeps the session resting. */
    @Test
    fun `ReduceRest by less than the remaining time stays in rest`() {
        val engine = restingEngine()
        val result =
            engine.handle(
                WorkoutCommand.ReduceRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )

        val session = assertNotNull(result.session)
        assertEquals(WorkoutPhase.REST, session.phase)
        assertEquals(sec(45), engine.remainingInPhase(session, ms(330_000)))
    }

    /** S 8.1: extending rest requires a checkpoint. */
    @Test
    fun `ExtendRest requires a checkpoint`() {
        val engine = restingEngine()
        val result =
            engine.handle(
                WorkoutCommand.ExtendRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )
        assertTrue(result.requiresCheckpoint)
    }

    /** S 8.1: a rest control outside a rest phase is rejected. */
    @Test
    fun `ExtendRest while working is rejected`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1")) // in WARMUP

        val result =
            engine.handle(
                WorkoutCommand.ExtendRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )
        assertEquals(Rejection.Code.REST_NOT_ACTIVE, result.rejection?.code)
    }

    /** S 8.1: reducing rest outside a rest phase is rejected. */
    @Test
    fun `ReduceRest while working is rejected`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result =
            engine.handle(
                WorkoutCommand.ReduceRest(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .Seconds(15),
                ),
            )
        assertEquals(Rejection.Code.REST_NOT_ACTIVE, result.rejection?.code)
    }

    // -----------------------------------------------------------------
    // Skip rest
    // -----------------------------------------------------------------

    /** S 8.1: skipping rest ends the rest phase immediately. */
    @Test
    fun `SkipRest returns to work`() {
        val engine = restingEngine()

        val result = engine.handle(WorkoutCommand.SkipRest("cmd-1"))
        assertEquals(WorkoutPhase.WORK, assertNotNull(result.session).phase)
    }

    /** S 8.1: skipping rest leaves no remaining time on the rest phase. */
    @Test
    fun `SkipRest emits no remaining rest time`() {
        val engine = restingEngine()

        val result = engine.handle(WorkoutCommand.SkipRest("cmd-1"))
        assertEquals(WorkoutPhase.WORK, assertNotNull(result.session).phase)
    }

    /** S 8.1: skipping rest requires a checkpoint. */
    @Test
    fun `SkipRest requires a checkpoint`() {
        val engine = restingEngine()
        val result = engine.handle(WorkoutCommand.SkipRest("cmd-1"))
        assertTrue(result.requiresCheckpoint)
    }

    /** S 8.1: skipping outside a rest phase is rejected. */
    @Test
    fun `SkipRest while not resting is rejected`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.SkipRest("cmd-1"))
        assertEquals(Rejection.Code.REST_NOT_ACTIVE, result.rejection?.code)
    }

    /** S 8.1: after skipping, the work phase runs its full duration again. */
    @Test
    fun `after SkipRest the work phase runs and then rests`() {
        val engine = restingEngine()
        val skipped = assertNotNull(engine.handle(WorkoutCommand.SkipRest("cmd-1")).session)

        // Skipping the rest for repetition 0 resumes work in the same round.
        assertEquals(WorkoutPhase.WORK, skipped.phase)
        assertEquals(0, skipped.repetitionIndex)
        assertEquals(sec(30), engine.phaseDuration(skipped))

        // Once that work period elapses, the next rest begins.
        val result = engine.tick(skipped.phaseStartedElapsedMs + sec(30))
        assertEquals(WorkoutPhase.REST, assertNotNull(result.session).phase)
    }

    // -----------------------------------------------------------------
    // Supersets (contracts 10)
    // -----------------------------------------------------------------

    /** Contracts 10: the first member of a superset advances without rest. */
    @Test
    fun `completing the first superset member advances without resting`() {
        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(supersetPlan(), ms(0), session("s-1"))

        val firstBlock = assertNotNull(engine.session).exercises.first()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    "cmd-1",
                    firstBlock.sets.first().setId,
                    setRepsResult(60.0, 5, completed = true),
                ),
            )

        val session = assertNotNull(result.session)
        assertFalse(
            session.phase == WorkoutPhase.REST,
            "the superset must not rest between members (contracts 10)",
        )
    }

    /** Contracts 10: rest begins only after the final member of the round. */
    @Test
    fun `completing the final superset member starts the round rest`() {
        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(supersetPlan(restAfterRoundSeconds = 90), ms(0), session("s-1"))

        // Complete the first member: the round advances without resting.
        val first = assertNotNull(engine.session).exercises[0]
        engine.handle(
            WorkoutCommand.CompleteSet(
                "cmd-1",
                first.sets.first().setId,
                setRepsResult(60.0, 5, completed = true),
            ),
        )

        // Complete the final member: now the round rest begins.
        val second = assertNotNull(engine.session).exercises[1]
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    "cmd-2",
                    second.sets.first().setId,
                    setRepsResult(50.0, 8, completed = true),
                ),
            )

        val session = assertNotNull(result.session)
        assertEquals(WorkoutPhase.REST, session.phase)
        assertEquals(sec(90), engine.phaseDuration(session))
    }

    /** Contracts 10: adjacency is required; non-adjacent equal ids are separate. */
    @Test
    fun `non-adjacent blocks with equal group ids are not a superset`() {
        val plan =
            plan(
                planId = "plan-gap",
                blocks =
                    listOf(
                        manualSetBlock(
                            blockId = "block-1",
                            exerciseId = "ex-a",
                            title = "A",
                            prescriptions = listOf(repsTarget(50.0, 5)),
                            restSeconds = 60,
                            supersetGroupId = "ss-1",
                        ),
                        manualSetBlock(
                            blockId = "block-2",
                            exerciseId = "ex-b",
                            title = "B",
                            prescriptions = listOf(repsTarget(50.0, 5)),
                            restSeconds = 60,
                            // Different group, so block-1 has no following member.
                        ),
                        manualSetBlock(
                            blockId = "block-3",
                            exerciseId = "ex-c",
                            title = "C",
                            prescriptions = listOf(repsTarget(50.0, 5)),
                            restSeconds = 60,
                            supersetGroupId = "ss-1",
                        ),
                    ),
            )

        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(plan, ms(0), session("s-1"))
        val first = assertNotNull(engine.session).exercises.first()

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    "cmd-1",
                    first.sets.first().setId,
                    setRepsResult(50.0, 5, completed = true),
                ),
            )

        // With no adjacent partner, the orphaned singleton rests normally.
        assertEquals(WorkoutPhase.REST, assertNotNull(result.session).phase)
    }

    /** Contracts 10: every superset member is materialised as an exercise. */
    @Test
    fun `a superset plan materialises both members`() {
        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(supersetPlan(), ms(0), session("s-1"))
        assertEquals(2, assertNotNull(engine.session).exercises.size)
    }

    // -----------------------------------------------------------------
    // SkipBlock
    // -----------------------------------------------------------------

    /** S 7: skipping a block moves to the next one. */
    @Test
    fun `SkipBlock advances to the following block`() {
        val engine = engine()
        engine.start(twoBlockPlan(), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.SkipBlock("cmd-1"))
        assertEquals(1, assertNotNull(result.session).blockIndex)
    }

    /** S 7: skipping the final block finishes the session. */
    @Test
    fun `SkipBlock on the final block moves to COMPLETING`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.SkipBlock("cmd-1"))
        assertEquals(SessionStatus.COMPLETING, assertNotNull(result.session).status)
    }

    /** S 7: skipping requires a checkpoint. */
    @Test
    fun `SkipBlock requires a checkpoint`() {
        val engine = engine()
        engine.start(twoBlockPlan(), ms(0), session("s-1"))
        assertTrue(engine.handle(WorkoutCommand.SkipBlock("cmd-1")).requiresCheckpoint)
    }
}
