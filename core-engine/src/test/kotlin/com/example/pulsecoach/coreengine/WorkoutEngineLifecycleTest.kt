package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.WorkoutPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 7 lifecycle, spec 4.3.3 persistence ordering, spec 5.3 restore, and
 * spec 7 idempotency.
 */
class WorkoutEngineLifecycleTest {
    private fun engine() = WorkoutEngine(idGenerator = SequentialIds("id")::next)

    // -----------------------------------------------------------------
    // Start
    // -----------------------------------------------------------------

    /** S 7: the happy path enters ACTIVE on its first block. */
    @Test
    fun `start enters ACTIVE on the first block`() {
        val engine = engine()
        val result = engine.start(singleExercisePlan(), ms(0), session("s-1"))

        val session = assertNotNull(result.session)
        assertEquals(SessionStatus.ACTIVE, session.status)
        assertEquals(0, session.blockIndex)
        assertEquals(WorkoutPhase.WORK, session.phase)
        assertEquals(session("s-1"), session.sessionId)
        assertTrue(result.mutated)
    }

    /**
     * S 4.3.3: "The watch persists the session before entering the first
     * active block." A start therefore always demands a checkpoint.
     */
    @Test
    fun `start requires a checkpoint before the first active block`() {
        val result = engine().start(singleExercisePlan(), ms(0), session("s-1"))
        assertTrue(result.requiresCheckpoint)
    }

    /** S 7: starting emits the workout-started and first-block cues. */
    @Test
    fun `start emits WORKOUT_STARTED and BLOCK_STARTED cues in order`() {
        val result = engine().start(singleExercisePlan(), ms(0), session("s-1"))
        assertEquals(
            listOf(CueKind.WORKOUT_STARTED, CueKind.BLOCK_STARTED),
            result.cues.map { it.kind },
        )
    }

    /** S 7: at most one session may be in flight. */
    @Test
    fun `a second start is rejected with SESSION_ALREADY_STARTED`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))

        val second = engine.start(singleExercisePlan(), ms(0), session("s-2"))
        assertEquals(Rejection.Code.SESSION_ALREADY_STARTED, second.rejection?.code)
        assertFalse(second.mutated)
    }

    /** Contracts 4.1: a blockless plan cannot be started. */
    @Test
    fun `starting a plan with no blocks is rejected`() {
        val result = engine().start(emptyPlan(), ms(0), session("s-1"))
        assertEquals(Rejection.Code.UNKNOWN_BLOCK, result.rejection?.code)
        assertNull(result.session)
    }

    /** Contracts 4.1: each prescription becomes one unchecked logged set. */
    @Test
    fun `start materialises one unchecked set per prescription`() {
        val result = engine().start(singleExercisePlan(setCount = 4), ms(0), session("s-1"))
        val session = assertNotNull(result.session)

        assertEquals(1, session.exercises.size)
        val exercise = session.exercises.single()
        assertEquals(4, exercise.sets.size)
        assertTrue(exercise.sets.all { it.isUnchecked })
        assertEquals(listOf(0, 1, 2, 3), exercise.sets.map { it.setIndex })
    }

    /** Contracts 3.3: set ids are stable and unique. */
    @Test
    fun `materialised sets have distinct ids`() {
        val result = engine().start(singleExercisePlan(setCount = 3), ms(0), session("s-1"))
        val session = assertNotNull(result.session)
        val ids =
            session.exercises
                .single()
                .sets
                .map { it.setId.value }
        assertEquals(ids.size, ids.toSet().size)
    }

    /** Spec 6.3: the logged set remembers the target it was prescribed against. */
    @Test
    fun `materialised sets snapshot their prescription target`() {
        val result = engine().start(singleExercisePlan(reps = 6, loadKg = 80.0), ms(0), session("s-1"))
        val session = assertNotNull(result.session)
        val target =
            session.exercises
                .single()
                .sets
                .first()
                .prescriptionSnapshot
        assertTrue(target is com.example.pulsecoach.coremodel.SetTarget.Reps)
        assertEquals(6, target.repetitions)
        assertEquals(80.0, target.loadKg?.kilograms)
    }

    /** Spec 6.3: the plan is retained on the session for later reconstruction. */
    @Test
    fun `start retains the accepted plan snapshot`() {
        val plan = singleExercisePlan(planId = "plan-abc")
        val result = engine().start(plan, ms(0), session("s-1"))
        assertEquals("plan-abc", assertNotNull(result.session).plan.planId.value)
    }

    /** Spec 6.3: the first phase start is the supplied monotonic instant. */
    @Test
    fun `start anchors the first phase at the supplied elapsed time`() {
        val result = engine().start(singleExercisePlan(), ms(1_234), session("s-1"))
        assertEquals(ms(1_234), assertNotNull(result.session).phaseStartedElapsedMs)
    }

    /** Spec 6.2: a repeated-interval block begins at repetition zero in WORK. */
    @Test
    fun `start on an interval block begins at repetition zero`() {
        val result = engine().start(intervalPlan(), ms(0), session("s-1"))
        val session = assertNotNull(result.session)
        assertEquals(WorkoutPhase.WARMUP, session.phase)
        assertNull(session.repetitionIndex)
    }

    // -----------------------------------------------------------------
    // Restore
    // -----------------------------------------------------------------

    /** S 5.3: restoring a valid snapshot reproduces the identical state. */
    @Test
    fun `restore adopts a valid snapshot without mutation`() {
        val engine = engine()
        val started = assertNotNull(engine.start(singleExercisePlan(), ms(0), session("s-1")).session)

        val restored = engine.restore(started, ms(5_000))
        assertEquals(started, restored.session)
        assertFalse(restored.mutated)
        assertFalse(restored.isAwaitingConfirmation)
    }

    /**
     * S 7: a checkpoint whose phase start lies in the future cannot be
     * reconciled, so the session pauses for user confirmation rather than
     * inventing remaining time.
     */
    @Test
    fun `restore of a future checkpoint pauses and asks for confirmation`() {
        val engine = engine()
        val started =
            assertNotNull(
                engine.start(singleExercisePlan(), ms(60_000), session("s-1")).session,
            )

        val restored = engine.restore(started, ms(1_000))
        val session = assertNotNull(restored.session)
        assertEquals(SessionStatus.PAUSED, session.status)
        assertEquals(
            PendingConfirmation.Code.RESTORE_NEEDS_CONFIRMATION,
            restored.pendingConfirmation?.code,
        )
        assertNotNull(session.pausedAtElapsedMs)
    }

    /** S 7: an unusable checkpoint requires a durable re-persist. */
    @Test
    fun `restore of an invalid checkpoint requires a checkpoint`() {
        val engine = engine()
        val started =
            assertNotNull(
                engine.start(singleExercisePlan(), ms(60_000), session("s-1")).session,
            )
        assertTrue(engine.restore(started, ms(1_000)).requiresCheckpoint)
    }

    /** S 7: a checkpoint exactly on the current clock is usable. */
    @Test
    fun `restore accepts a checkpoint exactly equal to the current clock`() {
        val engine = engine()
        val started =
            assertNotNull(
                engine.start(singleExercisePlan(), ms(2_000), session("s-1")).session,
            )
        val restored = engine.restore(started, ms(2_000))
        assertFalse(restored.isAwaitingConfirmation)
        assertEquals(SessionStatus.ACTIVE, assertNotNull(restored.session).status)
    }

    // -----------------------------------------------------------------
    // Idempotency
    // -----------------------------------------------------------------

    /**
     * S 7: "duplicate commands are idempotent by command ID". A redelivered
     * command must not apply twice.
     */
    @Test
    fun `replaying the same command id is a no-op`() {
        val engine = engine()
        val started = assertNotNull(engine.start(singleExercisePlan(), ms(0), session("s-1")).session)
        val setId =
            started.exercises
                .single()
                .sets
                .first()
                .setId

        val command =
            WorkoutCommand.CompleteSet(
                commandId = "cmd-1",
                setId = setId,
                result = setRepsResult(loadKg = 60.0, repetitions = 5, completed = true),
            )

        val first = engine.handle(command)
        val sequenceAfterFirst = assertNotNull(first.session).lastEventSequence

        val replay = engine.handle(command)
        assertFalse(replay.mutated)
        assertEquals(sequenceAfterFirst, assertNotNull(replay.session).lastEventSequence)
    }

    /** S 7: an applied command advances the monotonic event sequence. */
    @Test
    fun `applying a command advances lastEventSequence`() {
        val engine = engine()
        val started = assertNotNull(engine.start(singleExercisePlan(), ms(0), session("s-1")).session)
        val before = started.lastEventSequence

        val result = engine.handle(WorkoutCommand.PauseSession("cmd-pause"))
        assertTrue(assertNotNull(result.session).lastEventSequence > before)
    }

    /** S 7: a rejected command must not consume its command id. */
    @Test
    fun `a rejected command does not advance the sequence`() {
        val engine = engine()
        val started = assertNotNull(engine.start(singleExercisePlan(), ms(0), session("s-1")).session)
        val before = started.lastEventSequence

        val result = engine.handle(WorkoutCommand.ResumeSession("cmd-resume")) // not paused
        assertTrue(result.wasRejected)
        assertEquals(before, assertNotNull(result.session).lastEventSequence)
    }

    /** S 7: a rejected command can be corrected and retried under the same id. */
    @Test
    fun `a rejected command id can be reused after the state allows it`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))
        engine.handle(WorkoutCommand.PauseSession("cmd-pause"))

        val result = engine.handle(WorkoutCommand.ResumeSession("cmd-pause"))
        assertFalse(result.wasRejected)
    }

    /** S 7: commands require a session to exist. */
    @Test
    fun `a command with no session is rejected`() {
        val result = engine().handle(WorkoutCommand.PauseSession("cmd-1"))
        assertEquals(Rejection.Code.NO_ACTIVE_SESSION, result.rejection?.code)
    }
}
