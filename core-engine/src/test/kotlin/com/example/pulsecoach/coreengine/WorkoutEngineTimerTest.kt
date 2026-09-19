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
 * Spec 7 "block transitions are driven by elapsed monotonic time", spec 8.1
 * countdown cues, and contracts 11 "cue scheduling is an engine result".
 *
 * Every test drives the clock by hand: no test sleeps.
 */
class WorkoutEngineTimerTest {
    private fun engine() = WorkoutEngine(idGenerator = SequentialIds("id")::next)

    // -----------------------------------------------------------------
    // Remaining time
    // -----------------------------------------------------------------

    /** S 7: remaining time is `now - phaseStart`. */
    @Test
    fun `remainingInPhase subtracts the phase start from now`() {
        val engine = engine()
        val session = assertNotNull(engine.start(intervalPlan(), ms(0), session("s-1")).session)

        // The warmup started at 0, so at 0 there is the full 300s left.
        assertEquals(sec(300), engine.remainingInPhase(session, ms(0)))
        // 60s later, 240s remain.
        assertEquals(sec(240), engine.remainingInPhase(session, ms(60_000)))
    }

    /** S 7: a session started in the past reports the shortened remainder. */
    @Test
    fun `remainingInPhase accounts for an already running phase`() {
        val engine = engine()
        // Simulates a restored session whose warmup began 100s before "now".
        val session = assertNotNull(engine.start(intervalPlan(), ms(0), session("s-1")).session)
        assertEquals(sec(200), engine.remainingInPhase(session, ms(100_000)))
    }

    /** S 8.1: "Remaining rest may not become negative." */
    @Test
    fun `remainingInPhase never goes negative`() {
        val engine = engine()
        val session = assertNotNull(engine.start(intervalPlan(), ms(0), session("s-1")).session)
        // Observe a full minute past the 300s warmup: it cannot report negative.
        assertEquals(ms(0), engine.remainingInPhase(session, ms(360_000)))
    }

    /** S 7: remaining time excludes time spent paused. */
    @Test
    fun `remainingInPhase excludes paused duration`() {
        val engine = engine()
        val session = assertNotNull(engine.start(intervalPlan(), ms(0), session("s-1")).session)
        // 100s elapsed, of which 40s were spent paused: 300 - 60 = 240s remain.
        val paused =
            session.copy(
                status = SessionStatus.PAUSED,
                pausedDurationMs = sec(40),
            )
        assertEquals(sec(240), engine.remainingInPhase(paused, ms(100_000)))
    }

    /** Spec 6.2: a timed block's phase duration is its configured seconds. */
    @Test
    fun `phaseDuration reports a timed block duration`() {
        val engine = engine()
        val session = assertNotNull(engine.start(intervalPlan(), ms(0), session("s-1")).session)
        assertEquals(sec(300), engine.phaseDuration(session))
    }

    // -----------------------------------------------------------------
    // Tick and phase progression
    // -----------------------------------------------------------------

    /** S 7: a tick before the boundary changes nothing. */
    @Test
    fun `a tick before the boundary leaves the session on its block`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(100_000))
        val session = assertNotNull(result.session)
        assertEquals(0, session.blockIndex)
        assertEquals(WorkoutPhase.WARMUP, session.phase)
    }

    /** S 7: crossing a timed boundary advances to the next block. */
    @Test
    fun `tick past the warmup boundary advances to the interval block`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(300_000))
        val session = assertNotNull(result.session)
        assertEquals(1, session.blockIndex)
        assertEquals(WorkoutPhase.WORK, session.phase)
        assertEquals(0, session.repetitionIndex)
        assertTrue(result.mutated)
    }

    /**
     * S 20.17: transitions align to the scheduled monotonic boundary, not to
     * the tick that observed it. A late tick must not drift the schedule.
     */
    @Test
    fun `an overdue tick anchors the next phase at the nominal boundary`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // The boundary is at 300s but we only observe it at 305s.
        val result = engine.tick(ms(305_000))
        val session = assertNotNull(result.session)
        assertEquals(sec(300), session.phaseStartedElapsedMs)
    }

    /** Contracts 11: a boundary transition emits a block-started cue. */
    @Test
    fun `advancing to the next block emits a cue`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(300_000))
        assertTrue(result.cues.isNotEmpty())
    }

    /** S 8.1: a 10-second warning fires once, at ten seconds remaining. */
    @Test
    fun `tick at ten seconds remaining emits TEN_SECONDS_REMAINING`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(290_000))
        assertEquals(
            listOf(CueKind.TEN_SECONDS_REMAINING),
            result.cues.map { it.kind },
        )
    }

    /** S 8.1: the 3/2/1 countdown fires on successive seconds. */
    @Test
    fun `tick emits the three two one countdown`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        assertEquals(listOf(CueKind.COUNTDOWN_THREE), engine.tick(sec(297)).cues.map { it.kind })
        assertEquals(listOf(CueKind.COUNTDOWN_TWO), engine.tick(sec(298)).cues.map { it.kind })
        assertEquals(listOf(CueKind.COUNTDOWN_ONE), engine.tick(sec(299)).cues.map { it.kind })
    }

    /** S 8.1: an interim second with no milestone produces no countdown cue. */
    @Test
    fun `tick on an interim second emits no countdown cue`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(sec(250))
        assertTrue(result.cues.none { it.kind.name.startsWith("COUNTDOWN") })
        assertTrue(result.cues.none { it.kind == CueKind.TEN_SECONDS_REMAINING })
    }

    /**
     * S 7: a single overdue tick must cross every boundary it passed, so a
     * backgrounded watch catches up without replaying the whole session.
     */
    @Test
    fun `one tick crosses multiple elapsed boundaries`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // Warmup ends at 300s; the interval block then runs work 30 / rest 60
        // three times: 300..570. A tick at 570s lands on the cooldown block.
        val result = engine.tick(ms(600_000))
        val session = assertNotNull(result.session)
        assertEquals(2, session.blockIndex)
        assertEquals(WorkoutPhase.COOLDOWN, session.phase)
    }

    /** S 7: the catch-up loop is bounded so a pathological plan cannot spin. */
    @Test
    fun `a very late tick terminates and reaches the final block`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(80_000_000))
        val session = assertNotNull(result.session)
        assertTrue(session.status == SessionStatus.COMPLETING || session.blockIndex == 2)
    }

    /** S 7: a paused session does not advance on a tick. */
    @Test
    fun `tick on a paused session is inert`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))
        engine.handle(WorkoutCommand.PauseSession("cmd-pause"))

        val result = engine.tick(ms(500_000))
        val session = assertNotNull(result.session)
        assertEquals(0, session.blockIndex)
        assertEquals(SessionStatus.PAUSED, session.status)
        assertFalse(result.mutated)
    }

    /** S 7: a tick with no session is rejected. */
    @Test
    fun `tick with no session is rejected`() {
        assertEquals(Rejection.Code.NO_ACTIVE_SESSION, engine().tick(ms(0)).rejection?.code)
    }

    /** S 7: running off the last block moves to COMPLETING/FINISHED. */
    @Test
    fun `tick past the final block moves to COMPLETING`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // Warmup 300 + 3 * (30 + 60) = 570 + cooldown 180 = 750s.
        val result = engine.tick(ms(750_000))
        val session = assertNotNull(result.session)
        assertEquals(SessionStatus.COMPLETING, session.status)
        assertEquals(WorkoutPhase.FINISHED, session.phase)
    }

    /** S 7: reaching the end emits the completion cue. */
    @Test
    fun `arriving at the finish emits a completion cue`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        val result = engine.tick(ms(750_000))
        assertTrue(
            result.cues.any { it.kind == CueKind.COOLDOWN_STARTED || it.kind == CueKind.WORKOUT_COMPLETED },
        )
    }

    /** S 7: an already finished session does not advance further. */
    @Test
    fun `a tick after the finish does not re-advance`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))
        val first = engine.tick(ms(750_000))

        val second = engine.tick(ms(900_000))
        assertEquals(
            assertNotNull(first.session).status,
            assertNotNull(second.session).status,
        )
        assertFalse(second.mutated)
    }

    // -----------------------------------------------------------------
    // Repeated intervals
    // -----------------------------------------------------------------

    /** S 6.2: an interval block alternates WORK and REST for its repetitions. */
    @Test
    fun `interval block alternates work and rest`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // Enter the interval block's first WORK repetition.
        val work1 = assertNotNull(engine.tick(ms(300_000)).session)
        assertEquals(WorkoutPhase.WORK, work1.phase)
        assertEquals(0, work1.repetitionIndex)

        // Work runs 30s, so at 330s we should be resting repetition 0.
        val rest1 = assertNotNull(engine.tick(ms(330_000)).session)
        assertEquals(WorkoutPhase.REST, rest1.phase)
        assertEquals(0, rest1.repetitionIndex)

        // Rest runs 60s, so at 390s the second work repetition begins.
        val work2 = assertNotNull(engine.tick(ms(390_000)).session)
        assertEquals(WorkoutPhase.WORK, work2.phase)
        assertEquals(1, work2.repetitionIndex)
    }

    /** S 6.2: the final repetition does not add a trailing rest before advancing. */
    @Test
    fun `the last interval repetition advances to the next block`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // 300 (warmup) + work/rest x3 = 570s ends the interval block.
        val result = engine.tick(ms(570_000))
        val session = assertNotNull(result.session)
        assertEquals(2, session.blockIndex)
        assertEquals(WorkoutPhase.COOLDOWN, session.phase)
    }

    /** S 6.2: repetition progress is retained so restore reproduces it. */
    @Test
    fun `repetitionIndex is persisted on the session`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))
        val session = assertNotNull(engine.tick(ms(420_000)).session)
        assertNotNull(session.repetitionIndex)
        assertTrue(session.repetitionIndex!! >= 1)
    }

    // -----------------------------------------------------------------
    // Pause and resume accounting
    // -----------------------------------------------------------------

    /** S 7: resuming preserves the remaining time exactly. */
    @Test
    fun `pause then resume preserves the remaining time`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))

        // 100s in, 200s remain. Pause.
        engine.tick(ms(100_000))
        engine.handle(WorkoutCommand.PauseSession("cmd-pause"))

        // Resume 40s later: the wall clock moved 40s but no phase time passed.
        engine.noteBoundary(ms(140_000))
        engine.handle(WorkoutCommand.ResumeSession("cmd-resume"))

        val session = assertNotNull(engine.session)
        assertEquals(SessionStatus.ACTIVE, session.status)
        assertEquals(sec(200), engine.remainingInPhase(session, ms(140_000)))
    }

    /** S 7: a resumed session continues to advance on ticks. */
    @Test
    fun `a resumed session advances again`() {
        val engine = engine()
        engine.start(intervalPlan(), ms(0), session("s-1"))
        engine.handle(WorkoutCommand.PauseSession("cmd-pause"))
        engine.handle(WorkoutCommand.ResumeSession("cmd-resume"))

        // The pause consumed no phase time, so 300s of ticks still ends warmup.
        val result = engine.tick(ms(300_000))
        assertEquals(1, assertNotNull(result.session).blockIndex)
    }

    /** S 7: pausing twice is not a valid transition. */
    @Test
    fun `pausing an already paused session is rejected`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))
        engine.handle(WorkoutCommand.PauseSession("cmd-1"))

        val result = engine.handle(WorkoutCommand.PauseSession("cmd-2"))
        assertEquals(Rejection.Code.INVALID_TRANSITION, result.rejection?.code)
    }

    /** S 7: resuming an active session is not a valid transition. */
    @Test
    fun `resuming an active session is rejected`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.ResumeSession("cmd-1"))
        assertEquals(Rejection.Code.INVALID_TRANSITION, result.rejection?.code)
    }

    /** S 7: pause demands a checkpoint because the timer state changed. */
    @Test
    fun `pause requires a checkpoint`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))

        val result = engine.handle(WorkoutCommand.PauseSession("cmd-pause"))
        assertTrue(result.requiresCheckpoint)
    }

    /** S 7: resume demands a checkpoint because the timer state changed. */
    @Test
    fun `resume requires a checkpoint`() {
        val engine = engine()
        engine.start(singleExercisePlan(), ms(0), session("s-1"))
        engine.handle(WorkoutCommand.PauseSession("cmd-pause"))

        val result = engine.handle(WorkoutCommand.ResumeSession("cmd-resume"))
        assertTrue(result.requiresCheckpoint)
    }
}
