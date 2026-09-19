package com.example.pulsecoach.database

import java.time.Duration
import java.time.Instant

/**
 * Spec 6.5 and spec 10.2: retention.
 *
 * The policy is a pure decision function. It says what *must* be deleted and
 * what must never be; the caller performs the deletion. Keeping the decision
 * separate is what makes "cleanup never deletes an active session" a testable
 * property rather than an implementation detail.
 */
object RetentionPolicy {
    /** Spec 6.5: "raw samples for 30 days". */
    val RAW_SAMPLE_RETENTION: Duration = Duration.ofDays(30)

    /** Spec 10.2: "acknowledged completed sessions: delete from watch after 24 hours". */
    val WATCH_ACKNOWLEDGED_RETENTION: Duration = Duration.ofHours(24)

    /** Spec 10.2: "unacknowledged completed sessions: retain for 14 days". */
    val WATCH_UNACKNOWLEDGED_RETENTION: Duration = Duration.ofDays(14)

    /**
     * Spec 6.5: "per-session summaries [are retained] indefinitely until
     * [explicit] deletion", so there is deliberately no cutoff for sessions.
     */
    fun rawSampleCutoff(now: Instant): Instant = now.minus(RAW_SAMPLE_RETENTION)

    /**
     * Spec 10.2: the watch may drop a session once the phone has acknowledged
     * it and 24 hours have passed.
     */
    fun deletableFromWatch(
        session: WorkoutSessionEntity,
        now: Instant,
    ): Boolean {
        val acknowledgedAt = session.watchAcknowledgedAtEpochMillis ?: return false
        if (session.isActive) return false
        return !Instant.ofEpochMilli(acknowledgedAt).plus(WATCH_ACKNOWLEDGED_RETENTION).isAfter(now)
    }

    /**
     * Spec 10.2: "never delete an active session during cleanup."
     *
     * Expressed as a guard the cleanup path must consult, so a session that is
     * still running is excluded even if it somehow looks expired.
     */
    fun mayDelete(session: WorkoutSessionEntity): Boolean = !session.isActive

    /**
     * Spec 10.2: an unacknowledged completed session is retained for 14 days,
     * after which the watch may give up on it.
     */
    fun isRetainedOnWatch(
        session: WorkoutSessionEntity,
        now: Instant,
    ): Boolean {
        if (session.isActive) return true
        val acknowledgedAt = session.watchAcknowledgedAtEpochMillis
        if (acknowledgedAt != null) {
            return Instant
                .ofEpochMilli(acknowledgedAt)
                .plus(WATCH_ACKNOWLEDGED_RETENTION)
                .isAfter(now)
        }
        // Never acknowledged: retained until the longer window expires.
        val startedAt = Instant.ofEpochMilli(session.completedAtEpochMillis ?: session.startedAtEpochMillis)
        return startedAt.plus(WATCH_UNACKNOWLEDGED_RETENTION).isAfter(now)
    }
}

/**
 * Spec 10.2 / spec 8.2: a session is active while the watch is still running it.
 * Kept as an extension so the entity stays a plain data holder.
 */
val WorkoutSessionEntity.isActive: Boolean
    get() = status == SessionStatusNames.ACTIVE || status == SessionStatusNames.PAUSED

/** Spec 6.2: the persisted status vocabulary. */
object SessionStatusNames {
    const val CREATED = "CREATED"
    const val ACTIVE = "ACTIVE"
    const val PAUSED = "PAUSED"
    const val COMPLETING = "COMPLETING"
    const val COMPLETED = "COMPLETED"
    const val ABORTED = "ABORTED"
}
