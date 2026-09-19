package com.example.pulsecoach.coreengine.cue

import com.example.pulsecoach.coremodel.CueEvent
import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.CuePlaybackLedger
import com.example.pulsecoach.coremodel.CuePriority
import com.example.pulsecoach.coremodel.CuePriorityRules
import com.example.pulsecoach.coremodel.HapticPattern
import com.example.pulsecoach.coremodel.SessionId
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 6.6 cue emission, priority, deduplication and expiry.
 * Contract 11: "Cue scheduling is an engine result, not a UI interval callback."
 */
class CueRulesTest {
    private val now: Instant = Instant.parse("2026-09-15T10:00:00Z")

    private fun cue(
        id: String,
        priority: CuePriority = CuePriority.SAFETY,
        kind: CueKind = CueKind.HEART_RATE_SIGNAL_LOST,
        expiresAt: Instant = now.plusSeconds(120),
        sequence: Long = 1,
    ) = CueEvent(
        cueId = id,
        sessionId = SessionId("s-1"),
        sequence = sequence,
        createdAt = now,
        expiresAt = expiresAt,
        priority = priority,
        kind = kind,
        localizedTextKey = "cue.${kind.name.lowercase()}",
        hapticPattern = HapticPattern.NONE,
    )

    // -----------------------------------------------------------------
    // Priority order (spec 6.6)
    // -----------------------------------------------------------------

    /** S 6.6: acknowledgement outranks everything. */
    @Test
    fun `user acknowledgement is the highest priority`() {
        val ranks = CuePriority.entries.map { it.rank }
        assertEquals(CuePriority.USER_ACKNOWLEDGEMENT.rank, ranks.min())
    }

    /** S 6.6: the full declared order, highest to lowest. */
    @Test
    fun `priority ranks follow the specified order`() {
        assertTrue(CuePriority.USER_ACKNOWLEDGEMENT.rank < CuePriority.SAFETY.rank)
        assertTrue(CuePriority.SAFETY.rank < CuePriority.PHASE_TRANSITION.rank)
        assertTrue(CuePriority.PHASE_TRANSITION.rank < CuePriority.COUNTDOWN.rank)
        assertTrue(CuePriority.COUNTDOWN.rank < CuePriority.MOTIVATIONAL.rank)
    }

    /** S 6.6: a safety cue outranks a countdown, and the reverse is false. */
    @Test
    fun `safety outranks countdown`() {
        val safety = cue("safety", CuePriority.SAFETY)
        val countdown = cue("cd", CuePriority.COUNTDOWN)

        assertTrue(safety.outranks(countdown))
        assertFalse(countdown.outranks(safety))
    }

    /** S 6.6: cues of equal priority do not outrank each other. */
    @Test
    fun `equal priority cues do not outrank one another`() {
        val a = cue("a", CuePriority.COUNTDOWN)
        val b = cue("b", CuePriority.COUNTDOWN)
        assertFalse(a.outranks(b))
        assertFalse(b.outranks(a))
    }

    // -----------------------------------------------------------------
    // Suppression of overlapping countdowns (spec 6.6)
    // -----------------------------------------------------------------

    /** S 6.6: a countdown is suppressed when a safety cue coincides. */
    @Test
    fun `a countdown is suppressed by a coincident safety cue`() {
        val selected =
            CuePriorityRules.selectForEmission(
                listOf(
                    cue("cd", CuePriority.COUNTDOWN, CueKind.COUNTDOWN_THREE),
                    cue("safety", CuePriority.SAFETY, CueKind.CEILING_PAUSE_AND_RECOVER),
                ),
            )
        assertEquals(listOf("safety"), selected.map { it.cueId })
    }

    /** S 6.6: a countdown survives when nothing outranks it. */
    @Test
    fun `a countdown survives when nothing outranks it`() {
        val selected =
            CuePriorityRules.selectForEmission(
                listOf(
                    cue("cd", CuePriority.COUNTDOWN, CueKind.COUNTDOWN_THREE),
                    cue("mot", CuePriority.MOTIVATIONAL, CueKind.ZONE_MAINTAIN),
                ),
            )
        assertEquals(listOf("cd"), selected.map { it.cueId })
    }

    /** S 6.6: a phase transition suppresses a coincident countdown. */
    @Test
    fun `a transition suppresses a coincident countdown`() {
        val selected =
            CuePriorityRules.selectForEmission(
                listOf(
                    cue("cd", CuePriority.COUNTDOWN, CueKind.COUNTDOWN_ONE),
                    cue("tr", CuePriority.PHASE_TRANSITION, CueKind.BLOCK_STARTED),
                ),
            )
        assertEquals(listOf("tr"), selected.map { it.cueId })
    }

    /** S 6.6: equal-ranked cues in one batch are all kept. */
    @Test
    fun `equally ranked cues are all emitted`() {
        val selected =
            CuePriorityRules.selectForEmission(
                listOf(
                    cue("cd", CuePriority.COUNTDOWN, CueKind.COUNTDOWN_TWO),
                    cue("zone", CuePriority.COUNTDOWN, CueKind.ZONE_REDUCE),
                ),
            )
        assertEquals(2, selected.size)
    }

    /** S 6.6: an empty batch selects nothing. */
    @Test
    fun `an empty candidate batch selects nothing`() {
        assertTrue(CuePriorityRules.selectForEmission(emptyList()).isEmpty())
    }

    // -----------------------------------------------------------------
    // Interruption of current speech (spec 6.6)
    // -----------------------------------------------------------------

    /** S 6.6: a higher-priority cue interrupts current speech. */
    @Test
    fun `a higher priority cue interrupts`() {
        val current = cue("current", CuePriority.COUNTDOWN)
        val incoming = cue("incoming", CuePriority.SAFETY)
        assertTrue(CuePriorityRules.shouldInterrupt(current, incoming))
    }

    /** S 6.6: a lower-priority cue does not interrupt. */
    @Test
    fun `a lower priority cue does not interrupt`() {
        val current = cue("current", CuePriority.SAFETY)
        val incoming = cue("incoming", CuePriority.MOTIVATIONAL)
        assertFalse(CuePriorityRules.shouldInterrupt(current, incoming))
    }

    /** S 6.6: with nothing playing, any cue may speak. */
    @Test
    fun `nothing playing means no interruption is needed`() {
        assertTrue(CuePriorityRules.shouldInterrupt(null, cue("incoming")))
    }

    // -----------------------------------------------------------------
    // Expiry (spec 6.6, spec 4.4.6)
    // -----------------------------------------------------------------

    /** S 6.6: a cue is expired once the clock reaches `expiresAt`. */
    @Test
    fun `a cue is expired at its expiry instant`() {
        val c = cue("c", expiresAt = now.plusSeconds(10))
        assertTrue(c.isExpiredAt(now.plusSeconds(10)))
        assertTrue(c.isExpiredAt(now.plusSeconds(11)))
    }

    /** S 6.6: a cue is live strictly before its expiry instant. */
    @Test
    fun `a cue is live before its expiry instant`() {
        val c = cue("c", expiresAt = now.plusSeconds(10))
        assertFalse(c.isExpiredAt(now))
        assertFalse(c.isExpiredAt(now.plusSeconds(9)))
    }

    // -----------------------------------------------------------------
    // Phone-side deduplication (spec 6.6, spec 20.4)
    // -----------------------------------------------------------------

    /** S 20.4: a cue is spoken at most once. */
    @Test
    fun `a cue is spoken only once`() {
        val ledger = CuePlaybackLedger()
        val c = cue("c")

        assertTrue(ledger.shouldSpeak(c, now))
        ledger.markSpoken(c)
        assertFalse(ledger.shouldSpeak(c, now))
    }

    /** S 4.4.6: an expired cue is never spoken late. */
    @Test
    fun `an expired cue is never spoken`() {
        val ledger = CuePlaybackLedger()
        val c = cue("c", expiresAt = now.plusSeconds(5))

        assertFalse(ledger.shouldSpeak(c, now.plusSeconds(5)))
    }

    /**
     * S 6.6 / S 20.4: a cue already spoken stays suppressed even after the
     * expiry window has passed, so a reconnect cannot replay it.
     */
    @Test
    fun `deduplication survives across a reconnect`() {
        val ledger = CuePlaybackLedger()
        val c = cue("c", expiresAt = now.plusSeconds(120))

        ledger.markSpoken(c)
        assertFalse(ledger.shouldSpeak(c, now.plusSeconds(200)))
    }

    /** S 6.6: distinct cues are tracked independently. */
    @Test
    fun `distinct cues are tracked independently`() {
        val ledger = CuePlaybackLedger()
        val a = cue("a")
        val b = cue("b")

        ledger.markSpoken(a)
        assertFalse(ledger.shouldSpeak(a, now))
        assertTrue(ledger.shouldSpeak(b, now))
    }

    /** S 6.6: the ledger counts what it has spoken. */
    @Test
    fun `the ledger reports its spoken count`() {
        val ledger = CuePlaybackLedger()
        assertEquals(0, ledger.spokenCount)

        ledger.markSpoken(cue("a"))
        ledger.markSpoken(cue("b"))
        assertEquals(2, ledger.spokenCount)
    }

    /** S 6.6: marking the same cue twice does not double-count it. */
    @Test
    fun `marking the same cue twice does not double count`() {
        val ledger = CuePlaybackLedger()
        val c = cue("a")
        ledger.markSpoken(c)
        ledger.markSpoken(c)
        assertEquals(1, ledger.spokenCount)
    }
}
