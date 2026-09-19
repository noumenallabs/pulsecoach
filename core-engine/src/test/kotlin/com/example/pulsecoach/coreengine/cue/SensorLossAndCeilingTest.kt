package com.example.pulsecoach.coreengine.cue

import com.example.pulsecoach.coreengine.SequentialIds
import com.example.pulsecoach.coreengine.WorkoutEngine
import com.example.pulsecoach.coreengine.intervalPlan
import com.example.pulsecoach.coreengine.ms
import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.HeartRateZone
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 4.5 sensor loss and spec 8.3 safety ceiling.
 */
class SensorLossAndCeilingTest {
    private val t0: Instant = Instant.parse("2026-09-15T10:00:00Z")

    private fun zones() =
        ZoneConfiguration(
            zones =
                mapOf(
                    HeartRateZone.ZONE_1 to 100..119,
                    HeartRateZone.ZONE_2 to 120..139,
                    HeartRateZone.ZONE_3 to 140..159,
                    HeartRateZone.ZONE_4 to 160..175,
                    HeartRateZone.ZONE_5 to 176..200,
                ),
        )

    private fun coach(
        optIn: Boolean = true,
        ceilingBpm: Int? = null,
    ) = ZoneCoach(
        configuration = zones(),
        isOptedIn = optIn,
        ceilingBpm = ceilingBpm,
    ).also { it.targetZone = HeartRateZone.ZONE_3 }

    /**
     * Feeds `count` samples of `bpm` **ending** at `at`, 1s apart, so the
     * reading as of `at` is the one evaluated.
     */
    private fun ZoneCoach.feed(
        bpm: Int,
        at: Instant,
        count: Int = 3,
    ) {
        for (i in count - 1 downTo 0) {
            onHeartRateSample(
                bpm = bpm.toDouble(),
                sourceTimestamp = at.minusSeconds(i.toLong()),
                isAvailable = true,
                isPhysiologicallyValid = true,
            )
        }
    }

    // -----------------------------------------------------------------
    // Sensor loss (spec 4.5)
    // -----------------------------------------------------------------

    /** S 4.5: a sample is stale after 15 seconds. */
    @Test
    fun `a sample is stale after fifteen seconds`() {
        val coach = coach()
        coach.feed(150, t0)
        assertTrue(coach.isHeartRateStale(t0.plusSeconds(16)))
    }

    /** S 4.5: a sample is not stale at or before 15 seconds. */
    @Test
    fun `a sample is not stale within fifteen seconds`() {
        val coach = coach()
        coach.feed(150, t0)
        assertFalse(coach.isHeartRateStale(t0.plusSeconds(15)))
    }

    /** S 4.5: at 30 seconds exactly one signal-lost cue is emitted. */
    @Test
    fun `thirty seconds without a sample emits one signal lost cue`() {
        val coach = coach()
        coach.feed(150, t0)

        val cues = coach.evaluate(t0.plusSeconds(31), isWorkPhase = true)
        assertEquals(listOf(CueKind.HEART_RATE_SIGNAL_LOST), cues.map { it.kind })
    }

    /** S 4.5: the signal-lost cue is emitted only once. */
    @Test
    fun `the signal lost cue is emitted only once`() {
        val coach = coach()
        coach.feed(150, t0)

        assertEquals(1, coach.evaluate(t0.plusSeconds(31), isWorkPhase = true).size)
        assertTrue(coach.evaluate(t0.plusSeconds(40), isWorkPhase = true).isEmpty())
        assertTrue(coach.evaluate(t0.plusSeconds(90), isWorkPhase = true).isEmpty())
    }

    /** S 4.5: no signal-lost cue before 30 seconds. */
    @Test
    fun `no signal lost cue before thirty seconds`() {
        val coach = coach()
        coach.feed(150, t0)

        assertTrue(coach.evaluate(t0.plusSeconds(20), isWorkPhase = true).isEmpty())
        assertTrue(coach.evaluate(t0.plusSeconds(29), isWorkPhase = true).isEmpty())
    }

    /** S 4.5: sensor loss never creates a medical alert. */
    @Test
    fun `sensor loss never raises a safety cue`() {
        val coach = coach()
        coach.feed(150, t0)

        val cues = coach.evaluate(t0.plusSeconds(60), isWorkPhase = true)
        assertTrue(cues.none { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER })
        assertEquals(1, cues.size)
    }

    /** S 4.5: zone coaching is suspended from the moment samples go stale. */
    @Test
    fun `zone coaching is suspended while samples are stale`() {
        val coach = coach()
        // An out-of-zone history long enough to have fired, then silence.
        for (s in 0..16) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        coach.evaluate(t0.plusSeconds(16), isWorkPhase = true)

        // Long past the dwell, but the data is stale so no zone cue may fire.
        val cues = coach.evaluate(t0.plusSeconds(80), isWorkPhase = true)
        assertTrue(cues.none { it.kind == CueKind.ZONE_INCREASE })
    }

    /** S 4.5: coaching resumes after two valid samples within 10 seconds. */
    @Test
    fun `zone coaching resumes after two valid samples`() {
        val coach = coach()
        coach.feed(150, t0)
        coach.evaluate(t0.plusSeconds(40), isWorkPhase = true) // signal lost

        // Two fresh valid samples 5s apart, within the 10s resume window.
        coach.feed(150, t0.plusSeconds(41))
        coach.feed(150, t0.plusSeconds(46))
        coach.evaluate(t0.plusSeconds(46), isWorkPhase = true)

        assertTrue(coach.isCoachingActive)
    }

    /** S 4.5: a single late sample does not resume coaching. */
    @Test
    fun `one sample does not resume coaching`() {
        val coach = coach()
        coach.feed(150, t0)
        coach.evaluate(t0.plusSeconds(40), isWorkPhase = true)

        // Exactly one sample, so the two-sample resume condition cannot hold.
        coach.feed(150, t0.plusSeconds(41), count = 1)
        coach.evaluate(t0.plusSeconds(41), isWorkPhase = true)

        assertFalse(coach.isCoachingActive)
    }

    /** S 4.5: two samples too far apart do not satisfy the resume window. */
    @Test
    fun `two samples more than ten seconds apart do not resume coaching`() {
        val coach = coach()
        coach.feed(150, t0)
        coach.evaluate(t0.plusSeconds(40), isWorkPhase = true)

        // Two isolated samples 19s apart, so neither is inside a 10s window of
        // the other.
        coach.feed(150, t0.plusSeconds(41), count = 1)
        coach.evaluate(t0.plusSeconds(41), isWorkPhase = true)
        coach.feed(150, t0.plusSeconds(60), count = 1)
        coach.evaluate(t0.plusSeconds(60), isWorkPhase = true)

        assertFalse(coach.isCoachingActive)
    }

    /** S 4.5: timers keep running during sensor loss (the coach is independent). */
    @Test
    fun `sensor loss does not affect the engine clock`() {
        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(
            intervalPlan(),
            ms(0),
            com.example.pulsecoach.coremodel
                .SessionId("s-1"),
        )

        // No heart-rate samples at all, yet the timer still advances blocks.
        val result = engine.tick(ms(300_000))
        assertEquals(1, result.session?.blockIndex)
    }

    // -----------------------------------------------------------------
    // Safety ceiling (spec 8.3)
    // -----------------------------------------------------------------

    /** S 8.3: no ceiling configured means no ceiling cue can ever fire. */
    @Test
    fun `no ceiling cue fires when no ceiling is configured`() {
        val coach = coach(ceilingBpm = null)
        for (s in 0..60) coach.feed(220, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(60), isWorkPhase = true)
        assertTrue(cues.none { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER })
    }

    /** S 8.3: exceeding the ceiling for 10s issues pause-and-recover. */
    @Test
    fun `exceeding the ceiling for ten seconds issues pause and recover`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(10), isWorkPhase = true)
        assertTrue(cues.any { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER })
    }

    /** S 8.3: the ceiling cue requires a 10s dwell. */
    @Test
    fun `exceeding the ceiling for less than ten seconds issues nothing`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..9) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(9), isWorkPhase = true)
        assertTrue(cues.none { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER })
    }

    /** S 8.3: the ceiling cue is a safety cue, not a motivational one. */
    @Test
    fun `the ceiling cue carries safety priority`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        val cue =
            coach
                .evaluate(t0.plusSeconds(10), isWorkPhase = true)
                .first { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER }
        assertEquals(com.example.pulsecoach.coremodel.CuePriority.SAFETY, cue.priority)
    }

    /** S 8.3: the ceiling event is surfaced on the coach for the UI. */
    @Test
    fun `exceeding the ceiling records a ceiling event`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)
        coach.evaluate(t0.plusSeconds(10), isWorkPhase = true)

        assertTrue(coach.isCeilingExceeded)
    }

    /** S 8.3: intensity-increase cues are suspended while the ceiling is exceeded. */
    @Test
    fun `intensity increase cues are suspended when the ceiling is exceeded`() {
        val coach = coach(ceilingBpm = 170)
        // High samples breach the ceiling; low samples would otherwise ask for
        // more intensity, which the ceiling event must override.
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)
        coach.evaluate(t0.plusSeconds(10), isWorkPhase = true)

        for (s in 11..60) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        val cues = coach.evaluate(t0.plusSeconds(60), isWorkPhase = true)
        assertTrue(cues.none { it.kind == CueKind.ZONE_INCREASE })
    }

    /** S 8.3: zone coaching needs acknowledgement after a ceiling event. */
    @Test
    fun `zone coaching stays suspended until the user acknowledges`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)
        coach.evaluate(t0.plusSeconds(10), isWorkPhase = true)

        for (s in 11..80) coach.feed(150, t0.plusSeconds(s.toLong()), count = 1)
        assertTrue(coach.evaluate(t0.plusSeconds(80), isWorkPhase = true).isEmpty())
        assertTrue(coach.isAwaitingCeilingAcknowledgement)
    }

    /** S 8.3: acknowledgement restores zone coaching. */
    @Test
    fun `acknowledgement restores zone coaching`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)
        coach.evaluate(t0.plusSeconds(10), isWorkPhase = true)

        coach.acknowledgeCeilingEvent()
        assertFalse(coach.isAwaitingCeilingAcknowledgement)

        // In-zone for 20s now produces a maintain cue again.
        for (s in 11..31) coach.feed(150, t0.plusSeconds(s.toLong()), count = 1)
        val cues = coach.evaluate(t0.plusSeconds(31), isWorkPhase = true)
        assertTrue(cues.any { it.kind == CueKind.ZONE_MAINTAIN })
    }

    /** S 8.3: the ceiling cue never claims that an emergency exists. */
    @Test
    fun `the ceiling cue claims no emergency`() {
        val coach = coach(ceilingBpm = 170)
        for (s in 0..10) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        val cue =
            coach
                .evaluate(t0.plusSeconds(10), isWorkPhase = true)
                .first { it.kind == CueKind.CEILING_PAUSE_AND_RECOVER }
        val rendered = cue.localizedTextKey + cue.arguments.values.joinToString(" ")
        val lowered = rendered.lowercase()
        for (forbidden in listOf("emergency", "call 911", "heart attack", "medical")) {
            assertFalse(lowered.contains(forbidden), "cue text must not claim $forbidden")
        }
    }

    /** S 8.3: a clinician ceiling takes precedence over an estimate. */
    @Test
    fun `the effective ceiling prefers the clinician value`() {
        val safety =
            com.example.pulsecoach.coremodel.SafetyConfiguration(
                clinicianCeilingBpm = 160,
                estimatedCeilingBpm = 180,
            )
        assertEquals(160, safety.effectiveCeilingBpm)
    }

    /** S 8.3 / S 22: no universal maximum is invented when nothing is configured. */
    @Test
    fun `no ceiling is invented without configuration`() {
        val safety =
            com.example.pulsecoach.coremodel
                .SafetyConfiguration()
        assertEquals(null, safety.effectiveCeilingBpm)
    }
}
