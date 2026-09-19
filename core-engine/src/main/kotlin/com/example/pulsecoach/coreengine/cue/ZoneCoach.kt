package com.example.pulsecoach.coreengine.cue

import com.example.pulsecoach.coremodel.CueEvent
import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.CuePriority
import com.example.pulsecoach.coremodel.HapticPattern
import com.example.pulsecoach.coremodel.HeartRateStaleness
import com.example.pulsecoach.coremodel.HeartRateZone
import com.example.pulsecoach.coremodel.SessionId
import java.time.Instant

/**
 * Spec 8.2 heart-rate zone coaching and spec 8.3 safety ceiling.
 *
 * This is a pure state machine over heart-rate samples. It holds no Android
 * dependency and consults no clock of its own: every method that needs "now"
 * takes it as an argument, so the whole thing is testable against synthetic
 * timelines.
 *
 * The coach is deliberately conservative. A rule fires only when every
 * precondition holds: the user opted in, the reading is fresh, the median of
 * the latest three samples agrees, the condition has persisted for the rule's
 * dwell time, and the rule is outside its cooldown. Any doubt resolves to
 * silence, because a wrong training cue is worse than no cue.
 */
class ZoneCoach(
    private val configuration: ZoneConfiguration,
    private val isOptedIn: Boolean,
    private val ceilingBpm: Int? = null,
    private val sessionId: SessionId = SessionId("session"),
) {
    /** Spec 8.2 defaults, expressed as named constants so the tests cite them. */
    object DwellSeconds {
        const val BELOW_ZONE = 30L
        const val ABOVE_ZONE = 15L
        const val IN_ZONE = 20L
        const val CEILING = 10L
    }

    /** Spec 8.2: "each non-safety rule has a 60-second cooldown". */
    object CooldownSeconds {
        const val ZONE_RULE = 60L
    }

    /** The target zone for the current block, set by the caller per block. */
    var targetZone: HeartRateZone? = null

    /** The latest usable samples, oldest first, capped at three. */
    private val recent = ArrayDeque<Sample>()

    private data class Sample(
        val bpm: Double,
        val at: Instant,
    )

    /**
     * When the current unbroken run of samples sharing one zone relation began.
     *
     * Tracked incrementally as samples arrive rather than derived from the
     * three-sample window: a 30-second dwell cannot be measured from a window
     * that the spec 6.5 downsampling rate refills every 15 seconds.
     */
    private var zoneRunStart: Instant? = null
    private var zoneRunRelation: ZoneRelation? = null

    /** When the last usable sample arrived, or null if none ever has. */
    private var lastSampleAt: Instant? = null

    /** Transition timestamps for each rule's dwell timer. */
    private var belowSince: Instant? = null
    private var aboveSince: Instant? = null
    private var inZoneSince: Instant? = null
    private var ceilingSince: Instant? = null

    /** When each rule last fired, for cooldown enforcement. */
    private val lastFiredAt = mutableMapOf<CueKind, Instant>()

    /** Spec 4.5: recovery needs two valid samples inside a 10s window. */
    private var lastResumeSampleAt: Instant? = null
    private var pendingResumeSamples = 0

    /** Spec 4.5: the signal-lost cue is emitted exactly once per loss episode. */
    private var signalLostEmitted = false

    /**
     * Spec 4.5: true while the sensor is unusable, from the moment the last
     * sample went stale until two valid samples have arrived inside the
     * 10-second resume window.
     *
     * This latches the episode. Resetting it on any single usable sample would
     * let one isolated reading resume coaching, defeating the two-sample rule.
     */
    private var isLossEpisode = false

    /** Spec 8.2: coaching is only active when the sensor is healthy. */
    var isCoachingActive: Boolean = false
        private set

    /** Spec 8.3: true once a configured ceiling has been exceeded for 10s. */
    var isCeilingExceeded: Boolean = false
        private set

    /** Spec 8.3: zone coaching waits for acknowledgement after a ceiling event. */
    var isAwaitingCeilingAcknowledgement: Boolean = false
        private set

    /** True when the last [evaluate] call had fresh, usable data. */
    var lastEvaluationWasUsable: Boolean = false
        private set

    private var cueSequence = 0L

    // -----------------------------------------------------------------
    // Input
    // -----------------------------------------------------------------

    /**
     * Spec 6.5: only available and physiologically valid samples may drive
     * rules. Anything else is recorded as "no reading" rather than as a value.
     */
    fun onHeartRateSample(
        bpm: Double,
        sourceTimestamp: Instant,
        isAvailable: Boolean,
        isPhysiologicallyValid: Boolean,
    ) {
        if (!isAvailable || !isPhysiologicallyValid || !bpm.isFinite()) return

        recent.addLast(Sample(bpm, sourceTimestamp))
        while (recent.size > 3) recent.removeFirst()

        // Track how long the current zone relation has held. Done here, on
        // arrival, so a coalesced catch-up tick still sees the true dwell.
        noteZoneRelation(bpm, sourceTimestamp)
        noteCeilingRelation(bpm, sourceTimestamp)

        // A fresh usable sample is what recovery is built from.
        val previous = lastSampleAt
        if (previous == null || sourceTimestamp.isAfter(previous)) {
            noteRecoverySample(sourceTimestamp)
        }

        lastSampleAt =
            if (lastSampleAt == null || sourceTimestamp.isAfter(lastSampleAt!!)) {
                sourceTimestamp
            } else {
                lastSampleAt
            }
    }

    /**
     * Spec 4.5: coaching resumes only after two valid samples within 10
     * seconds. A single stray reading is not enough.
     */
    private fun noteRecoverySample(at: Instant) {
        val previous = lastResumeSampleAt
        if (previous == null || at.minusSeconds(HeartRateStaleness.RESUME_WINDOW_SECONDS).isAfter(previous)) {
            // Outside the window (or the first sample after a gap): restart.
            pendingResumeSamples = 1
        } else {
            pendingResumeSamples += 1
        }
        lastResumeSampleAt = at
    }

    /** Spec 8.3: the user acknowledges a ceiling event, restoring coaching. */
    fun acknowledgeCeilingEvent() {
        isAwaitingCeilingAcknowledgement = false
        isCeilingExceeded = false
        ceilingSince = null
    }

    // -----------------------------------------------------------------
    // Queries
    // -----------------------------------------------------------------

    /** Spec 4.5: "A heart-rate sample is considered stale after 15 seconds." */
    fun isHeartRateStale(now: Instant): Boolean {
        val last = lastSampleAt ?: return true
        return now.isAfter(last.plusSeconds(HeartRateStaleness.STALE_AFTER_SECONDS))
    }

    /**
     * Spec 8.2: "the median of the latest three samples confirms the
     * condition". Returns null until three samples exist.
     */
    fun medianOfLatestThree(): Double? {
        if (recent.size < 3) return null
        val sorted = recent.map { it.bpm }.sorted()
        return sorted[1]
    }

    // -----------------------------------------------------------------
    // Evaluation
    // -----------------------------------------------------------------

    /**
     * Advances the coaching state and returns any cues due at [now].
     *
     * Spec 8.2: zone rules are scoped to a work block, so a rest phase
     * evaluates nothing and resets the dwell timers rather than banking them.
     */
    fun evaluate(
        now: Instant,
        isWorkPhase: Boolean,
    ): List<CueEvent> {
        // --- Sensor availability gates everything (spec 4.5).
        val stale = isHeartRateStale(now)
        lastEvaluationWasUsable = !stale

        if (stale) {
            isCoachingActive = false
            // The excerpt is now unusable, so a loss episode has begun. Any
            // pending resume progress is discarded: samples from before the
            // gap must not count towards recovering from it.
            isLossEpisode = true
            pendingResumeSamples = 0
            lastResumeSampleAt = null
            resetDwells()
            return handleSignalLoss(now)
        }

        // Spec 4.5: after a loss, coaching resumes only once two valid samples
        // have arrived inside the 10-second window. Before any loss has been
        // observed, a single fresh sample is enough to be coaching — there is
        // nothing to recover from.
        val recovered = pendingResumeSamples >= 2
        if (recovered) isLossEpisode = false
        isCoachingActive = !isLossEpisode

        // A usable reading ends the loss episode's cue obligation, but only a
        // completed recovery clears the episode itself.
        if (recovered) signalLostEmitted = false

        if (!isOptedIn) return emptyList()

        // Spec 4.5: with an unresolved loss episode the sensor is not trusted,
        // so no zone instruction may be given until recovery completes.
        if (!isCoachingActive) return emptyList()

        // Spec 8.3: ceiling evaluation happens before zone coaching, and it
        // runs during any phase because it is a safety concern.
        val ceilingCues = mutableListOf<CueEvent>()
        ceilingCues += evaluateCeiling(now)

        // Spec 8.3: after a ceiling event, coaching waits for acknowledgement.
        if (isAwaitingCeilingAcknowledgement) return ceilingCues

        if (!isWorkPhase) {
            resetDwells()
            return ceilingCues
        }

        return ceilingCues + evaluateZone(now)
    }

    /** Spec 4.5: exactly one "signal lost" cue, 30s after the last sample. */
    private fun handleSignalLoss(now: Instant): List<CueEvent> {
        val last = lastSampleAt ?: return emptyList()
        val lost = now.isAfter(last.plusSeconds(HeartRateStaleness.SIGNAL_LOST_AFTER_SECONDS))
        if (!lost || signalLostEmitted) return emptyList()

        signalLostEmitted = true
        return listOf(
            cue(
                now = now,
                kind = CueKind.HEART_RATE_SIGNAL_LOST,
                priority = CuePriority.SAFETY,
                haptic = HapticPattern.PAUSE_SAFETY,
            ),
        )
    }

    /**
     * Spec 8.3: the ceiling requires a 10s dwell and reports a safety cue.
     *
     * The dwell is anchored to the first sample above the ceiling, tracked on
     * arrival, so a coalesced catch-up tick still sees the true dwell.
     */
    private fun evaluateCeiling(now: Instant): List<CueEvent> {
        val ceiling = ceilingBpm
        if (ceiling == null) {
            // Spec 8.3 / spec 22: never invent a ceiling.
            ceilingSince = null
            isCeilingExceeded = false
            return emptyList()
        }

        val median = medianOfLatestThree() ?: return emptyList()
        val at = recent.lastOrNull()?.at ?: now

        // `ceilingSince` is maintained by `noteCeilingRelation` on arrival.
        if (median <= ceiling) return emptyList()

        val since = ceilingSince ?: return emptyList()
        val held = at.epochSecond - since.epochSecond
        if (held < DwellSeconds.CEILING) return emptyList()
        if (isCeilingExceeded) return emptyList()

        isCeilingExceeded = true
        isAwaitingCeilingAcknowledgement = true

        return listOf(
            cue(
                now = now,
                kind = CueKind.CEILING_PAUSE_AND_RECOVER,
                priority = CuePriority.SAFETY,
                haptic = HapticPattern.PAUSE_SAFETY,
                // Spec 8.3: "do not claim that an emergency exists". The text
                // key resolves to a neutral pause-and-recover instruction.
                arguments = mapOf("ceilingBpm" to ceiling.toString()),
            ),
        )
    }

    /** Spec 8.2: the below/above/in-zone rules with dwell and cooldown. */
    private fun evaluateZone(now: Instant): List<CueEvent> {
        val median = medianOfLatestThree() ?: return emptyList()
        val at = recent.lastOrNull()?.at ?: now
        val relation = resolveRelation(configuration, targetZone, median)

        // Dwell timers only run for the relation that currently holds. They are
        // anchored to the moment the condition began, which is the earliest
        // sample in the current run — not the moment of this evaluation, or a
        // coalesced catch-up tick could never accumulate any dwell at all.
        val runStart = earliestSampleOfCurrentRelation(relation)

        belowSince = if (relation == ZoneRelation.BELOW) runStart else null
        aboveSince = if (relation == ZoneRelation.ABOVE) runStart else null
        inZoneSince = if (relation == ZoneRelation.IN) runStart else null

        val rule =
            when (relation) {
                ZoneRelation.BELOW -> Rule(CueKind.ZONE_INCREASE, DwellSeconds.BELOW_ZONE, belowSince)
                ZoneRelation.ABOVE -> Rule(CueKind.ZONE_REDUCE, DwellSeconds.ABOVE_ZONE, aboveSince)
                ZoneRelation.IN -> Rule(CueKind.ZONE_MAINTAIN, DwellSeconds.IN_ZONE, inZoneSince)
                ZoneRelation.UNKNOWN -> return emptyList()
            }

        val since = rule.since ?: return emptyList()
        val held = at.epochSecond - since.epochSecond
        if (held < rule.dwellSeconds) return emptyList()
        if (isOnCooldown(rule.kind, at)) return emptyList()

        lastFiredAt[rule.kind] = at
        return listOf(
            cue(
                now = now,
                kind = rule.kind,
                priority = CuePriority.MOTIVATIONAL,
                haptic = HapticPattern.NONE,
                arguments = mapOf("medianBpm" to median.toInt().toString()),
            ),
        )
    }

    /**
     * The timestamp of the oldest sample in the current, unbroken run of
     * samples that share [relation].
     *
     * [zoneRunStart] is maintained as samples arrive, so this is a lookup
     * rather than a scan of the retained window.
     */
    private fun earliestSampleOfCurrentRelation(relation: ZoneRelation): Instant? =
        if (zoneRunRelation == relation) zoneRunStart else null

    /** Records the relation of the latest sample, extending or restarting the run. */
    private fun noteZoneRelation(
        bpm: Double,
        at: Instant,
    ) {
        val relation = resolveRelation(configuration, targetZone, bpm)
        if (relation != zoneRunRelation) {
            zoneRunRelation = relation
            zoneRunStart = at
        }
    }

    /**
     * Spec 8.3: records when the latest sample began exceeding the configured
     * ceiling, so the 10-second dwell is measured from the first breach rather
     * than from the first evaluation.
     */
    private fun noteCeilingRelation(
        bpm: Double,
        at: Instant,
    ) {
        val ceiling = ceilingBpm
        if (ceiling == null || bpm <= ceiling) {
            ceilingSince = null
            return
        }
        if (ceilingSince == null) ceilingSince = at
    }

    private data class Rule(
        val kind: CueKind,
        val dwellSeconds: Long,
        val since: Instant?,
    )

    /** Spec 8.2: "each non-safety rule has a 60-second cooldown". */
    private fun isOnCooldown(
        kind: CueKind,
        at: Instant,
    ): Boolean {
        val last = lastFiredAt[kind] ?: return false
        return at.epochSecond - last.epochSecond < CooldownSeconds.ZONE_RULE
    }

    private fun resetDwells() {
        belowSince = null
        aboveSince = null
        inZoneSince = null
        // A rest phase or sensor loss breaks the run, so the next work phase
        // starts counting from scratch (spec 8.2 scopes rules to work blocks).
        zoneRunStart = null
        zoneRunRelation = null
    }

    private fun cue(
        now: Instant,
        kind: CueKind,
        priority: CuePriority,
        haptic: HapticPattern,
        arguments: Map<String, String> = emptyMap(),
    ): CueEvent {
        cueSequence += 1
        return CueEvent(
            cueId = "zone-${sessionId.value}-$cueSequence",
            sessionId = sessionId,
            sequence = cueSequence,
            createdAt = now,
            // Spec 6.6 / spec 4.4.6: a zone cue is short-lived, so a reconnect
            // does not speak an obsolete instruction.
            expiresAt = now.plusSeconds(30),
            priority = priority,
            kind = kind,
            localizedTextKey = "cue.${kind.name.lowercase()}",
            arguments = arguments,
            hapticPattern = haptic,
        )
    }
}
