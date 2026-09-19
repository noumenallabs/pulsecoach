package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.WorkoutPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 7 termination, spec 20.20 incomplete-finish confirmation, and
 * spec 20.21 "aborting preserves the partial session".
 */
class WorkoutEngineTerminationTest {
    private fun engine() = WorkoutEngine(idGenerator = SequentialIds("id")::next)

    /** Starts, then completes one set so the session has real history. */
    private fun engineWithOneCompletedSet(): WorkoutEngine {
        val engine = engine()
        engine.start(singleExercisePlan(setCount = 3), ms(0), session("s-1"))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId
        engine.handle(
            WorkoutCommand.CompleteSet("cmd-set", setId, setRepsResult(60.0, 5, completed = true)),
        )
        return engine
    }

    // -----------------------------------------------------------------
    // EndWorkout
    // -----------------------------------------------------------------

    /** S 7: ending with all sets done finishes immediately. */
    @Test
    fun `EndWorkout with every set completed finishes without confirmation`() {
        val engine = engine()
        engine.start(singleExercisePlan(setCount = 1), ms(0), session("s-1"))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId
        engine.handle(
            WorkoutCommand.CompleteSet("cmd-set", setId, setRepsResult(60.0, 5, completed = true)),
        )

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end"))
        assertFalse(result.isAwaitingConfirmation)
        assertEquals(SessionStatus.COMPLETING, assertNotNull(result.session).status)
    }

    /** S 20.20: ending with no completed sets asks for confirmation. */
    @Test
    fun `EndWorkout with no completed sets asks for confirmation`() {
        val engine = engine()
        engine.start(singleExercisePlan(setCount = 3), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end"))
        assertEquals(
            PendingConfirmation.Code.NO_COMPLETED_SETS,
            result.pendingConfirmation?.code,
        )
        assertEquals(SessionStatus.ACTIVE, assertNotNull(result.session).status)
    }

    /** S 20.20: the confirmation reports how many sets are still unchecked. */
    @Test
    fun `EndWorkout with no completed sets reports the unchecked count`() {
        val engine = engine()
        engine.start(singleExercisePlan(setCount = 3), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end"))
        assertEquals(3, result.pendingConfirmation?.uncheckedSetCount)
    }

    /** S 20.20: ending with some sets done but others not also asks first. */
    @Test
    fun `EndWorkout with some completed sets asks for confirmation`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end"))
        assertEquals(PendingConfirmation.Code.INCOMPLETE_SETS, result.pendingConfirmation?.code)
        assertEquals(2, result.pendingConfirmation?.uncheckedSetCount)
    }

    /** S 20.20: a confirmed incomplete finish proceeds. */
    @Test
    fun `EndWorkout confirmed proceeds with unchecked sets remaining`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
        assertFalse(result.isAwaitingConfirmation)
        assertEquals(SessionStatus.COMPLETING, assertNotNull(result.session).status)
    }

    /** S 20.20: the confirmation itself changes nothing. */
    @Test
    fun `an unconfirmed EndWorkout does not mutate the session`() {
        val engine = engineWithOneCompletedSet()
        val before = assertNotNull(engine.session)

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end"))
        assertFalse(result.mutated)
        assertEquals(before, assertNotNull(result.session))
    }

    /** Contracts 4.8: finalisation drops exercises with no completed set. */
    @Test
    fun `finalisation filters out exercises with no completed set`() {
        val engine = engine()
        engine.start(twoBlockPlan(), ms(0), session("s-1"))

        // Complete a set in the first exercise only; the second stays untouched.
        val first = assertNotNull(engine.session).exercises.first()
        engine.handle(
            WorkoutCommand.CompleteSet(
                "cmd-set",
                first.sets.first().setId,
                setRepsResult(60.0, 5, completed = true),
            ),
        )

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
        val session = assertNotNull(result.session)
        assertEquals(1, session.exercises.size)
        assertEquals(first.exerciseId, session.exercises.single().exerciseId)
    }

    /** S 7: ending emits the workout-completed cue. */
    @Test
    fun `EndWorkout emits WORKOUT_COMPLETED`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
        assertTrue(result.cues.any { it.kind == CueKind.WORKOUT_COMPLETED })
    }

    /** S 7: ending moves the phase to FINISHED. */
    @Test
    fun `EndWorkout moves the phase to FINISHED`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
        assertEquals(WorkoutPhase.FINISHED, assertNotNull(result.session).phase)
    }

    /** S 7: ending requires a checkpoint. */
    @Test
    fun `EndWorkout requires a checkpoint`() {
        val engine = engineWithOneCompletedSet()
        assertTrue(
            engine
                .handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
                .requiresCheckpoint,
        )
    }

    /** S 7: a completed session cannot be ended again. */
    @Test
    fun `ending an already completing session is rejected`() {
        val engine = engineWithOneCompletedSet()
        engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end-2", confirmedIncomplete = true))
        assertEquals(Rejection.Code.SESSION_TERMINAL, result.rejection?.code)
    }

    // -----------------------------------------------------------------
    // Abort
    // -----------------------------------------------------------------

    /** S 20.21 / contracts 4.7: abort preserves the partial session. */
    @Test
    fun `Abort moves the session to ABORTED and keeps its sets`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true))
        val session = assertNotNull(result.session)
        assertEquals(SessionStatus.ABORTED, session.status)
        assertEquals(1, session.exercises.single().completedSetCount)
    }

    /** Contracts 4.7: discarding requires destructive confirmation. */
    @Test
    fun `an unconfirmed Abort asks for confirmation`() {
        val engine = engineWithOneCompletedSet()

        val result = engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = false))
        assertTrue(result.isAwaitingConfirmation)
        assertEquals(SessionStatus.ACTIVE, assertNotNull(result.session).status)
    }

    /** Contracts 4.7: an unconfirmed abort deletes nothing. */
    @Test
    fun `an unconfirmed Abort does not mutate the session`() {
        val engine = engineWithOneCompletedSet()
        val before = assertNotNull(engine.session)

        val result = engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = false))
        assertFalse(result.mutated)
        assertEquals(before, assertNotNull(result.session))
    }

    /** S 7: an aborted session cannot be ended. */
    @Test
    fun `EndWorkout after Abort is rejected`() {
        val engine = engineWithOneCompletedSet()
        engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true))

        val result = engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))
        assertEquals(Rejection.Code.SESSION_TERMINAL, result.rejection?.code)
    }

    /** S 7: aborting requires a checkpoint. */
    @Test
    fun `Abort requires a checkpoint`() {
        val engine = engineWithOneCompletedSet()
        assertTrue(
            engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true)).requiresCheckpoint,
        )
    }

    // -----------------------------------------------------------------
    // Terminal state
    // -----------------------------------------------------------------

    /** S 7: a completed or aborted session cannot return to active. */
    @Test
    fun `an aborted session cannot resume`() {
        val engine = engineWithOneCompletedSet()
        engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true))

        val result = engine.handle(WorkoutCommand.ResumeSession("cmd-resume"))
        assertTrue(result.wasRejected)
        assertEquals(SessionStatus.ABORTED, assertNotNull(result.session).status)
    }

    /** S 7: a completing session cannot be paused. */
    @Test
    fun `a completing session cannot be paused`() {
        val engine = engineWithOneCompletedSet()
        engine.handle(WorkoutCommand.EndWorkout("cmd-end", confirmedIncomplete = true))

        val result = engine.handle(WorkoutCommand.PauseSession("cmd-pause"))
        assertEquals(Rejection.Code.INVALID_TRANSITION, result.rejection?.code)
    }

    /** S 7: terminal detection is exposed for the service layer. */
    @Test
    fun `isTerminal reports true only after abort or completion`() {
        val engine = engineWithOneCompletedSet()
        assertFalse(engine.isTerminal())

        engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true))
        assertTrue(engine.isTerminal())
    }

    /** S 7: a fresh engine reports no terminal session. */
    @Test
    fun `isTerminal is false before a session starts`() {
        assertFalse(engine().isTerminal())
    }

    /** S 7: an aborted session still accepts read-only inspection. */
    @Test
    fun `an aborted session retains its exercise history`() {
        val engine = engineWithOneCompletedSet()
        val result = engine.handle(WorkoutCommand.AbortWorkout("cmd-abort", confirmed = true))
        assertTrue(assertNotNull(result.session).exercises.isNotEmpty())
    }
}
