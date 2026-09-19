package com.example.pulsecoach.coremodel

import java.time.Instant

/*
 * Cue events and their delivery rules.
 *
 * Spec 6.6 defines `CueEvent`, the priority order, and the phone's
 * deduplication/expiry contract.
 * Spec 12.2 requires four distinct watch haptic patterns.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/**
 * Spec 6.6 priority order, highest first:
 * 1. user stop/pause acknowledgement;
 * 2. safety and sensor-loss cue;
 * 3. phase transition;
 * 4. countdown;
 * 5. motivational or zone-maintenance cue.
 *
 * `rank` is ascending so that a lower rank is more important, which makes
 * `minBy(rank)` the "most important cue" selection.
 */
enum class CuePriority(
    val rank: Int,
) {
    USER_ACKNOWLEDGEMENT(1),
    SAFETY(2),
    PHASE_TRANSITION(3),
    COUNTDOWN(4),
    MOTIVATIONAL(5),
}

/**
 * Spec 6.6: cue text is selected from a local allowlist, and the protocol sends
 * "keys and arguments, not arbitrary generated speech".
 */
enum class CueKind {
    WORKOUT_STARTED,
    BLOCK_STARTED,
    TEN_SECONDS_REMAINING,
    COUNTDOWN_THREE,
    COUNTDOWN_TWO,
    COUNTDOWN_ONE,
    SET_COMPLETED,
    WORKOUT_PAUSED,
    WORKOUT_RESUMED,
    COOLDOWN_STARTED,
    WORKOUT_COMPLETED,
    ZONE_INCREASE,
    ZONE_REDUCE,
    ZONE_MAINTAIN,
    HEART_RATE_SIGNAL_LOST,
    CEILING_PAUSE_AND_RECOVER,
    WORKOUT_RECONNECTED,
}

/**
 * Spec 12.2: "Distinct haptic patterns are required for work start, rest start,
 * pause/safety, completion."
 */
enum class HapticPattern { WORK_START, REST_START, PAUSE_SAFETY, COMPLETION, NONE }

/**
 * Spec 6.6: a cue event.
 *
 * `expiresAt` is what lets the phone drop a stale cue after a reconnect rather
 * than speaking an obsolete instruction (spec 4.4.6).
 */
data class CueEvent(
    val cueId: String,
    val sessionId: SessionId,
    val sequence: Long,
    val createdAt: Instant,
    val expiresAt: Instant,
    val priority: CuePriority,
    val kind: CueKind,
    val localizedTextKey: String,
    val arguments: Map<String, String> = emptyMap(),
    val hapticPattern: HapticPattern = HapticPattern.NONE,
) {
    init {
        require(cueId.isNotBlank()) { "A cue requires an identifier" }
        require(sequence >= 0) { "Cue sequence must not be negative, was $sequence" }
        require(localizedTextKey.isNotBlank()) { "A cue requires a localisation key" }
    }

    /**
     * Spec 6.6: "The phone deduplicates by `cueId`, drops expired cues, and
     * interrupts current speech only for a higher-priority cue."
     */
    fun isExpiredAt(now: Instant): Boolean = !now.isBefore(expiresAt)

    /** Lower rank means higher priority. */
    fun outranks(other: CueEvent): Boolean = priority.rank < other.priority.rank
}

/**
 * Spec 6.6: "Countdown cues may be suppressed when they would overlap a
 * higher-priority cue."
 */
object CuePriorityRules {
    /**
     * Selects the cues worth emitting from a candidate batch of equal-time
     * cues.
     *
     * Spec 6.6: a candidate is dropped when a strictly higher-priority cue in
     * the same batch already covers it, which is what suppresses a countdown
     * that would overlap a phase transition or a safety cue. Equally ranked
     * cues are all kept: they carry different information (for example a
     * countdown and a distinct safety notice at the same rank).
     */
    fun selectForEmission(candidates: List<CueEvent>): List<CueEvent> {
        if (candidates.isEmpty()) return emptyList()
        val bestRank = candidates.minOf { it.priority.rank }
        return candidates.filter { it.priority.rank == bestRank }
    }

    /**
     * Spec 6.6: only a higher-priority cue interrupts current speech.
     */
    fun shouldInterrupt(
        current: CueEvent?,
        incoming: CueEvent,
    ): Boolean = current == null || incoming.outranks(current)
}

/**
 * The phone-side playback bookkeeping. Spec 6.6 and spec 20.4 require that a
 * cue is spoken at most once even across a reconnect.
 */
class CuePlaybackLedger {
    private val spoken = LinkedHashSet<String>()

    fun shouldSpeak(
        cue: CueEvent,
        now: Instant,
    ): Boolean {
        if (spoken.contains(cue.cueId)) return false
        if (cue.isExpiredAt(now)) return false
        return true
    }

    fun markSpoken(cue: CueEvent) {
        spoken += cue.cueId
    }

    val spokenCount: Int get() = spoken.size
}
