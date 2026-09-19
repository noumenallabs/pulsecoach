package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Cue priority, expiry, and duplicate suppression.
 *
 * Spec 6.6 and spec 12.2.
 */
class CueTest {
    private val sessionId = SessionId("s-1")
    private val createdAt: Instant = Instant.parse("2026-09-15T06:00:00Z")

    private fun cue(
        id: String = "cue-1",
        sequence: Long = 1,
        priority: CuePriority = CuePriority.SAFETY,
        kind: CueKind = CueKind.BLOCK_STARTED,
        expiresInSeconds: Long = 30,
        haptic: HapticPattern = HapticPattern.NONE,
    ) = CueEvent(
        cueId = id,
        sessionId = sessionId,
        sequence = sequence,
        createdAt = createdAt,
        expiresAt = createdAt.plusSeconds(expiresInSeconds),
        priority = priority,
        kind = kind,
        localizedTextKey = "cue.${kind.name.lowercase()}",
        hapticPattern = haptic,
    )

    // --- Priority ordering ----------------------------------------------------

    @Test
    fun `priority order matches the specification`() {
        // Spec 6.6: stop/pause ack > safety > transition > countdown > motivational.
        val order = CuePriority.entries.sortedBy { it.rank }

        assertEquals(
            listOf(
                CuePriority.USER_ACKNOWLEDGEMENT,
                CuePriority.SAFETY,
                CuePriority.PHASE_TRANSITION,
                CuePriority.COUNTDOWN,
                CuePriority.MOTIVATIONAL,
            ),
            order,
        )
    }

    @Test
    fun `a lower rank outranks a higher one`() {
        val safety = cue(priority = CuePriority.SAFETY)
        val countdown = cue(priority = CuePriority.COUNTDOWN)

        assertTrue(safety.outranks(countdown))
        assertFalse(countdown.outranks(safety))
    }

    // --- Selection and suppression --------------------------------------------

    @Test
    fun `a countdown is suppressed when a higher-priority cue overlaps`() {
        // Spec 8.1: "Countdown cues may be suppressed when they would overlap a
        // higher-priority cue."
        val candidates =
            listOf(
                cue(id = "countdown-3", priority = CuePriority.COUNTDOWN, kind = CueKind.COUNTDOWN_THREE),
                cue(id = "transition", priority = CuePriority.PHASE_TRANSITION, kind = CueKind.BLOCK_STARTED),
            )

        val selected = CuePriorityRules.selectForEmission(candidates)

        assertEquals(1, selected.size)
        assertEquals("transition", selected[0].cueId)
    }

    @Test
    fun `a safety cue suppresses an overlapping countdown`() {
        val candidates =
            listOf(
                cue(id = "countdown-1", priority = CuePriority.COUNTDOWN, kind = CueKind.COUNTDOWN_ONE),
                cue(id = "lost", priority = CuePriority.SAFETY, kind = CueKind.HEART_RATE_SIGNAL_LOST),
            )

        val selected = CuePriorityRules.selectForEmission(candidates)

        assertEquals(1, selected.size)
        assertEquals("lost", selected[0].cueId)
    }

    @Test
    fun `a countdown survives when nothing outranks it`() {
        val candidates =
            listOf(
                cue(id = "countdown-3", priority = CuePriority.COUNTDOWN, kind = CueKind.COUNTDOWN_THREE),
                cue(id = "maintain", priority = CuePriority.MOTIVATIONAL, kind = CueKind.ZONE_MAINTAIN),
            )

        val selected = CuePriorityRules.selectForEmission(candidates)

        assertEquals(1, selected.size)
        assertEquals("countdown-3", selected[0].cueId)
    }

    @Test
    fun `an empty candidate batch selects nothing`() {
        assertTrue(CuePriorityRules.selectForEmission(emptyList()).isEmpty())
    }

    @Test
    fun `only a higher priority cue interrupts current speech`() {
        // Spec 6.6: "interrupts current speech only for a higher-priority cue."
        val current = cue(id = "transition", priority = CuePriority.PHASE_TRANSITION)

        assertTrue(
            CuePriorityRules.shouldInterrupt(
                current,
                cue(id = "safety", priority = CuePriority.SAFETY),
            ),
        )
        assertFalse(
            CuePriorityRules.shouldInterrupt(
                current,
                cue(id = "motivational", priority = CuePriority.MOTIVATIONAL),
            ),
        )
        assertFalse(
            "An equal-priority cue must not interrupt",
            CuePriorityRules.shouldInterrupt(
                current,
                cue(id = "transition-2", priority = CuePriority.PHASE_TRANSITION),
            ),
        )
    }

    @Test
    fun `nothing is playing means any cue may speak`() {
        assertTrue(
            CuePriorityRules.shouldInterrupt(null, cue(priority = CuePriority.MOTIVATIONAL)),
        )
    }

    // --- Expiry ---------------------------------------------------------------

    @Test
    fun `a cue expires at its expiry instant`() {
        val c = cue(expiresInSeconds = 10)

        assertFalse(c.isExpiredAt(createdAt.plusSeconds(9)))
        assertTrue(c.isExpiredAt(createdAt.plusSeconds(10)))
        assertTrue(c.isExpiredAt(createdAt.plusSeconds(11)))
    }

    // --- Playback ledger ------------------------------------------------------

    @Test
    fun `a cue is spoken at most once`() {
        // Spec 20.4: "Reconnection does not duplicate spoken cues or history."
        val ledger = CuePlaybackLedger()
        val c = cue()

        assertTrue(ledger.shouldSpeak(c, createdAt))
        ledger.markSpoken(c)

        assertFalse("A duplicate delivery must not speak twice", ledger.shouldSpeak(c, createdAt))
        assertEquals(1, ledger.spokenCount)
    }

    @Test
    fun `an expired cue is never spoken late`() {
        // Spec 4.4.6: "The phone does not replay stale spoken cues."
        val ledger = CuePlaybackLedger()
        val c = cue(expiresInSeconds = 10)

        assertFalse(ledger.shouldSpeak(c, createdAt.plusSeconds(60)))
    }

    @Test
    fun `an expired cue does not consume the ledger`() {
        val ledger = CuePlaybackLedger()
        val c = cue(expiresInSeconds = 10)

        assertFalse(ledger.shouldSpeak(c, createdAt.plusSeconds(60)))
        assertEquals(0, ledger.spokenCount)
    }

    // --- Haptics --------------------------------------------------------------

    @Test
    fun `the four required haptic patterns exist`() {
        // Spec 12.2: distinct haptics for work start, rest start, pause/safety,
        // completion.
        val required =
            setOf(
                HapticPattern.WORK_START,
                HapticPattern.REST_START,
                HapticPattern.PAUSE_SAFETY,
                HapticPattern.COMPLETION,
            )

        assertTrue(HapticPattern.entries.containsAll(required))
    }

    @Test
    fun `a cue carries a localisation key rather than generated speech`() {
        // Spec 6.6: "The protocol sends keys and arguments, not arbitrary
        // generated speech."
        val c = cue(kind = CueKind.WORKOUT_STARTED)

        assertEquals("cue.workout_started", c.localizedTextKey)
    }

    @Test
    fun `a blank localisation key is rejected`() {
        val error =
            runCatching {
                CueEvent(
                    cueId = "cue-1",
                    sessionId = sessionId,
                    sequence = 1,
                    createdAt = createdAt,
                    expiresAt = createdAt.plusSeconds(10),
                    priority = CuePriority.SAFETY,
                    kind = CueKind.HEART_RATE_SIGNAL_LOST,
                    localizedTextKey = "  ",
                )
            }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }
}
