package com.example.pulsecoach.coreengine.cue

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.HeartRateZone
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 8.2 heart-rate zone cues.
 *
 * A zone rule fires only when: availability is valid; samples are not stale;
 * the median of the latest three samples confirms the condition; the condition
 * persists for the rule's dwell time; and the rule is outside its cooldown.
 *
 * These are training cues, not medical conclusions (spec 8.2).
 */
class ZoneCoachingTest {
    private val t0: Instant = Instant.parse("2026-09-15T10:00:00Z")

    /**
     * A five-zone configuration with explicit bounds. Spec 8.3 forbids the app
     * inventing a universal maximum heart rate, so every bound is user data.
     */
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

    private fun coach(optIn: Boolean = true) =
        ZoneCoach(
            configuration = zones(),
            isOptedIn = optIn,
        ).also { it.targetZone = HeartRateZone.ZONE_3 }

    /**
     * Feeds `count` samples of `bpm` starting at `at`, 1s apart.
     *
     * Strictly forward-accumulating so the zone-run anchor lands exactly on the
     * first fed sample.
     */
    private fun ZoneCoach.feed(
        bpm: Int,
        at: Instant,
        count: Int = 3,
    ) {
        for (i in 0 until count) {
            onHeartRateSample(
                bpm = bpm.toDouble(),
                sourceTimestamp = at.plusSeconds(i.toLong()),
                isAvailable = true,
                isPhysiologicallyValid = true,
            )
        }
    }

    // -----------------------------------------------------------------
    // Opt-in gate (spec 8.2)
    // -----------------------------------------------------------------

    /** S 8.2: "The user must opt in to heart-rate coaching." */
    @Test
    fun `no zone rule fires without opt in`() {
        val coach = coach(optIn = false)
        coach.feed(105, t0)
        coach.feed(105, t0.plusSeconds(31))

        val cues = coach.evaluate(t0.plusSeconds(31), isWorkPhase = true)
        assertTrue(cues.isEmpty())
    }

    /** S 8.2: with opt-in, a sustained deviation does produce a cue. */
    @Test
    fun `an opted in coach can produce a zone cue`() {
        val coach = coach()
        // Target is ZONE_3; 105 bpm is ZONE_1, which is below target.
        for (s in 0..32) coach.feed(105, t0.plusSeconds(s.toLong()))

        val cues = coach.evaluate(t0.plusSeconds(32), isWorkPhase = true)
        assertTrue(cues.any { it.kind == CueKind.ZONE_INCREASE })
    }

    // -----------------------------------------------------------------
    // Availability and staleness (spec 8.2, spec 4.5)
    // -----------------------------------------------------------------

    /** S 8.2: an unavailable sample cannot drive a rule. */
    @Test
    fun `an unavailable sample does not drive a rule`() {
        val coach = coach()
        repeat(40) { s ->
            coach.onHeartRateSample(
                bpm = 105.0,
                sourceTimestamp = t0.plusSeconds(s.toLong()),
                isAvailable = false,
                isPhysiologicallyValid = true,
            )
        }

        assertTrue(coach.evaluate(t0.plusSeconds(40), isWorkPhase = true).isEmpty())
    }

    /** S 8.2: a physiologically invalid sample cannot drive a rule. */
    @Test
    fun `an invalid sample does not drive a rule`() {
        val coach = coach()
        repeat(40) { s ->
            coach.onHeartRateSample(
                bpm = 105.0,
                sourceTimestamp = t0.plusSeconds(s.toLong()),
                isAvailable = true,
                isPhysiologicallyValid = false,
            )
        }

        assertTrue(coach.evaluate(t0.plusSeconds(40), isWorkPhase = true).isEmpty())
    }

    /** S 4.5: stale samples suspend zone coaching. */
    @Test
    fun `stale samples suspend zone coaching`() {
        val coach = coach()
        coach.feed(105, t0)
        // 20s later the last sample is stale (>15s), so no rule may fire.
        assertTrue(coach.evaluate(t0.plusSeconds(20), isWorkPhase = true).isEmpty())
    }

    /** S 4.5: samples right at the 15s boundary are still usable. */
    @Test
    fun `samples within the freshness window are usable`() {
        val coach = coach()
        coach.feed(105, t0)
        // Exactly 15s later: not yet "after" 15s, so still usable.
        coach.evaluate(t0.plusSeconds(15), isWorkPhase = true)
        assertTrue(coach.lastEvaluationWasUsable)
    }

    // -----------------------------------------------------------------
    // Median-of-three rule (spec 8.2)
    // -----------------------------------------------------------------

    /** S 8.2: a single outlying sample must not trigger a rule. */
    @Test
    fun `a single outlier does not trigger a rule`() {
        val coach = coach()
        // Two in-zone samples and one absurd outlier. The median stays in zone.
        coach.onHeartRateSample(150.0, t0, isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(150.0, t0.plusSeconds(1), isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(40.0, t0.plusSeconds(2), isAvailable = true, isPhysiologicallyValid = true)

        // Dwell is 30s for the increase rule, so a 30s hold with a bad median
        // history must not have produced an increase cue.
        coach.onHeartRateSample(150.0, t0.plusSeconds(31), isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(150.0, t0.plusSeconds(32), isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(150.0, t0.plusSeconds(33), isAvailable = true, isPhysiologicallyValid = true)

        assertEquals(150.0, assertNotNull(coach.medianOfLatestThree()))
        assertTrue(
            coach.evaluate(t0.plusSeconds(33), isWorkPhase = true).none {
                it.kind == CueKind.ZONE_INCREASE
            },
        )
    }

    /** S 8.2: the median is the middle of the latest three samples. */
    @Test
    fun `medianOfLatestThree returns the middle value`() {
        val coach = coach()
        coach.onHeartRateSample(100.0, t0, isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(180.0, t0.plusSeconds(1), isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(140.0, t0.plusSeconds(2), isAvailable = true, isPhysiologicallyValid = true)

        assertEquals(140.0, assertNotNull(coach.medianOfLatestThree()))
    }

    /** S 8.2: fewer than three samples cannot confirm a condition. */
    @Test
    fun `fewer than three samples cannot confirm a condition`() {
        val coach = coach()
        coach.onHeartRateSample(105.0, t0, isAvailable = true, isPhysiologicallyValid = true)
        coach.onHeartRateSample(105.0, t0.plusSeconds(1), isAvailable = true, isPhysiologicallyValid = true)

        assertNull(coach.medianOfLatestThree())
    }

    // -----------------------------------------------------------------
    // Dwell times (spec 8.2)
    // -----------------------------------------------------------------

    /** S 8.2: below zone during work for 30s -> one gentle increase cue. */
    @Test
    fun `below zone for thirty seconds emits an increase cue`() {
        val coach = coach()
        for (s in 0..30) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(30), isWorkPhase = true)
        assertEquals(listOf(CueKind.ZONE_INCREASE), cues.map { it.kind })
    }

    /** S 8.2: the increase cue must not fire before the dwell time elapses. */
    @Test
    fun `below zone for less than thirty seconds emits nothing`() {
        val coach = coach()
        for (s in 0..29) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)

        assertTrue(coach.evaluate(t0.plusSeconds(29), isWorkPhase = true).isEmpty())
    }

    /** S 8.2: above zone during work for 15s -> one reduce cue. */
    @Test
    fun `above zone for fifteen seconds emits a reduce cue`() {
        val coach = coach()
        for (s in 0..15) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(15), isWorkPhase = true)
        assertEquals(listOf(CueKind.ZONE_REDUCE), cues.map { it.kind })
    }

    /** S 8.2: the reduce cue must not fire before its 15s dwell. */
    @Test
    fun `above zone for less than fifteen seconds emits nothing`() {
        val coach = coach()
        for (s in 0..14) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)

        assertTrue(coach.evaluate(t0.plusSeconds(14), isWorkPhase = true).isEmpty())
    }

    /** S 8.2: in zone for 20s -> one maintain cue. */
    @Test
    fun `in zone for twenty seconds emits a maintain cue`() {
        val coach = coach()
        for (s in 0..20) coach.feed(150, t0.plusSeconds(s.toLong()), count = 1)

        val cues = coach.evaluate(t0.plusSeconds(20), isWorkPhase = true)
        assertEquals(listOf(CueKind.ZONE_MAINTAIN), cues.map { it.kind })
    }

    /** S 8.2: the maintain cue must not fire before its 20s dwell. */
    @Test
    fun `in zone for less than twenty seconds emits nothing`() {
        val coach = coach()
        for (s in 0..19) coach.feed(150, t0.plusSeconds(s.toLong()), count = 1)

        assertTrue(coach.evaluate(t0.plusSeconds(19), isWorkPhase = true).isEmpty())
    }

    /** S 8.2: the rules are scoped to a work block. */
    @Test
    fun `no zone cue fires outside a work phase`() {
        val coach = coach()
        for (s in 0..40) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)

        assertTrue(coach.evaluate(t0.plusSeconds(40), isWorkPhase = false).isEmpty())
    }

    /** S 8.2: a rest-phase deviation does not accumulate toward the dwell. */
    @Test
    fun `dwell accumulated during rest does not fire on entering work`() {
        val coach = coach()
        for (s in 0..40) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        // Evaluate during rest: nothing fires and the dwell resets.
        coach.evaluate(t0.plusSeconds(40), isWorkPhase = false)

        assertTrue(coach.evaluate(t0.plusSeconds(41), isWorkPhase = true).isEmpty())
    }

    // -----------------------------------------------------------------
    // Cooldown (spec 8.2)
    // -----------------------------------------------------------------

    /** S 8.2: each non-safety rule has a 60-second cooldown. */
    @Test
    fun `a rule inside its cooldown does not fire again`() {
        val coach = coach()
        for (s in 0..30) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        assertEquals(1, coach.evaluate(t0.plusSeconds(30), isWorkPhase = true).size)

        // 20s later the condition still holds but the 60s cooldown has not
        // elapsed, so nothing more is emitted.
        for (s in 31..50) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        assertTrue(coach.evaluate(t0.plusSeconds(50), isWorkPhase = true).isEmpty())
    }

    /** S 8.2: a rule fires again once its cooldown has elapsed. */
    @Test
    fun `a rule fires again after its cooldown elapses`() {
        val coach = coach()
        for (s in 0..30) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        assertEquals(1, coach.evaluate(t0.plusSeconds(30), isWorkPhase = true).size)

        // 65s after the first cue the cooldown has passed.
        for (s in 31..95) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        assertEquals(1, coach.evaluate(t0.plusSeconds(95), isWorkPhase = true).size)
    }

    /** S 8.2: the cooldown is per rule, not global. */
    @Test
    fun `cooldowns are tracked per rule`() {
        val coach = coach()
        // Fire the increase rule.
        for (s in 0..30) coach.feed(105, t0.plusSeconds(s.toLong()), count = 1)
        assertEquals(
            listOf(CueKind.ZONE_INCREASE),
            coach.evaluate(t0.plusSeconds(30), isWorkPhase = true).map { it.kind },
        )

        // Now go high: the reduce rule has its own cooldown and may fire.
        for (s in 31..46) coach.feed(180, t0.plusSeconds(s.toLong()), count = 1)
        assertEquals(
            listOf(CueKind.ZONE_REDUCE),
            coach.evaluate(t0.plusSeconds(46), isWorkPhase = true).map { it.kind },
        )
    }
}
