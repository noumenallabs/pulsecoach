package com.example.pulsecoach.database

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 6.5 and spec 10.2: retention decisions.
 *
 * These are pure-function tests, so they run without a database. Retention is
 * the one area where a bug loses user data, so the boundary conditions are
 * stated explicitly rather than approximated.
 */
class RetentionPolicyTest {
    private val now: Instant = Instant.parse("2026-09-15T12:00:00Z")

    private fun session(
        status: String = SessionStatusNames.COMPLETED,
        completedAt: Instant? = now.minusSeconds(86_400),
        acknowledgedAt: Instant? = null,
    ) = WorkoutSessionEntity(
        sessionId = "s1",
        routineId = null,
        planId = null,
        status = status,
        startedAtEpochMillis = (completedAt ?: now).minusSeconds(1_800).toEpochMilli(),
        completedAtEpochMillis = completedAt?.toEpochMilli(),
        durationSeconds = 1_800,
        volumeKg = 0.0,
        totalReps = 0,
        isHighIntensity = false,
        watchAcknowledgedAtEpochMillis = acknowledgedAt?.toEpochMilli(),
    )

    /** S 6.5: "raw samples for 30 days." */
    @Test
    fun `the raw sample cutoff is thirty days before now`() {
        val cutoff = RetentionPolicy.rawSampleCutoff(now)
        assertTrue(cutoff.isBefore(now.minusSeconds(29 * 86_400L)), "Cutoff too early")
        assertTrue(cutoff.isAfter(now.minusSeconds(31 * 86_400L)), "Cutoff too late")
    }

    /** S 10.2: "acknowledged completed sessions: delete from watch after 24 hours." */
    @Test
    fun `an acknowledged session becomes deletable after twenty four hours`() {
        val justAcknowledged = session(acknowledgedAt = now.minusSeconds(23 * 3_600L))
        assertFalse(RetentionPolicy.deletableFromWatch(justAcknowledged, now), "Deleted too early")

        val dayOld = session(acknowledgedAt = now.minusSeconds(24 * 3_600L + 1))
        assertTrue(RetentionPolicy.deletableFromWatch(dayOld, now), "Should be deletable")
    }

    /** S 10.2: at exactly 24 hours the session is deletable. */
    @Test
    fun `the twenty four hour boundary is inclusive`() {
        val exactly = session(acknowledgedAt = now.minusSeconds(24 * 3_600L))
        assertTrue(RetentionPolicy.deletableFromWatch(exactly, now))
    }

    /** S 10.2: an unacknowledged session is never deletable on that basis. */
    @Test
    fun `an unacknowledged session is not deletable from the watch`() {
        assertFalse(RetentionPolicy.deletableFromWatch(session(acknowledgedAt = null), now))
    }

    /** S 10.2: "never delete an active session during cleanup." */
    @Test
    fun `an active session is never deletable`() {
        val active = session(status = SessionStatusNames.ACTIVE, acknowledgedAt = now.minusSeconds(30 * 86_400L))
        assertFalse(RetentionPolicy.deletableFromWatch(active, now), "An active session was deletable")
        assertFalse(RetentionPolicy.mayDelete(active))
    }

    /** S 10.2: a paused session is still active for cleanup purposes. */
    @Test
    fun `a paused session is never deletable`() {
        val paused = session(status = SessionStatusNames.PAUSED, acknowledgedAt = now.minusSeconds(30 * 86_400L))
        assertFalse(RetentionPolicy.deletableFromWatch(paused, now))
    }

    /** S 10.2: an active session is retained regardless of age. */
    @Test
    fun `an active session is retained`() {
        val active = session(status = SessionStatusNames.ACTIVE, completedAt = now.minusSeconds(60 * 86_400L))
        assertTrue(RetentionPolicy.isRetainedOnWatch(active, now))
    }

    /** S 10.2: "unacknowledged completed sessions: retain for 14 days." */
    @Test
    fun `an unacknowledged session is retained for fourteen days`() {
        val thirteenDays = session(completedAt = now.minusSeconds(13 * 86_400L), acknowledgedAt = null)
        assertTrue(RetentionPolicy.isRetainedOnWatch(thirteenDays, now), "Within the window")

        val fifteenDays = session(completedAt = now.minusSeconds(15 * 86_400L), acknowledgedAt = null)
        assertFalse(RetentionPolicy.isRetainedOnWatch(fifteenDays, now), "Past the window")
    }

    /** S 10.2: an acknowledged session follows the shorter window. */
    @Test
    fun `an acknowledged session follows the shorter retention window`() {
        val oldButAcknowledged =
            session(
                completedAt = now.minusSeconds(10 * 86_400L),
                acknowledgedAt = now.minusSeconds(10 * 86_400L),
            )
        assertFalse(
            RetentionPolicy.isRetainedOnWatch(oldButAcknowledged, now),
            "An acknowledged session is not kept for the unacknowledged window",
        )
    }

    /** S 10.2: a fresh unacknowledged session is retained. */
    @Test
    fun `a fresh unacknowledged session is retained`() {
        assertTrue(RetentionPolicy.isRetainedOnWatch(session(completedAt = now), now))
    }
}
