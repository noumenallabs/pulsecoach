package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Effort scale normalisation.
 *
 * Spec 2.14: RIR is internal, RPE is a display/input preference converted at
 * the domain boundary.
 * Contracts 8: ranges, conversion, blank-vs-zero, precedence.
 */
class EffortTest {
    @Test
    fun `RPE 8 converts to RIR 2`() {
        // Contracts 8: "RPE 8 equals RIR 2; round-trip has no floating-point dust."
        val rating = EffortRating.fromRpe(8.0)

        assertEquals(2.0, rating.rir, 1e-9)
    }

    @Test
    fun `RIR and RPE conversion round-trips without floating point dust`() {
        // RPE only spans 6..10 (contracts 8), which corresponds to RIR 0..4,
        // so the overlap of both scales is exercised across its full width.
        val cases =
            listOf(
                10.0 to 0.0,
                9.5 to 0.5,
                8.0 to 2.0,
                7.5 to 2.5,
                6.0 to 4.0,
            )

        for ((rpe, expectedRir) in cases) {
            val fromRpe = EffortRating.fromRpe(rpe)
            assertEquals("RPE $rpe must map to RIR $expectedRir", expectedRir, fromRpe.rir, 1e-9)
            assertEquals("RIR $expectedRir must map back to RPE $rpe", rpe, fromRpe.toRpe(), 1e-9)
        }
    }

    @Test
    fun `RIR 0 is a valid failure rating`() {
        // Contracts 8: "RIR 0 is a valid 'failure' rating."
        val rating = EffortRating.fromRir(0.0)

        assertEquals(0.0, rating.rir, 1e-9)
        assertTrue("RIR 0 means no reps in reserve", rating.isFailure)
        assertEquals(10.0, rating.toRpe(), 1e-9)
    }

    @Test
    fun `RIR 0 is distinct from blank`() {
        // Contracts 8: "Blank is null, not zero."
        val rated = EffortRating.fromRir(0.0)
        val unrated = EffortRating.from(rir = null, rpe = null)

        assertEquals(0.0, rated.rir, 1e-9)
        assertNull("An unrated set carries no effort value at all", unrated)
    }

    @Test
    fun `RIR accepts its full range in half steps`() {
        for (value in 0..20) {
            val rir = value / 2.0
            assertEquals("RIR $rir must be valid", rir, EffortRating.fromRir(rir).rir, 1e-9)
        }
    }

    @Test
    fun `RIR outside 0 to 10 is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { EffortRating.fromRir(-0.5) }
        assertThrows(IllegalArgumentException::class.java) { EffortRating.fromRir(10.5) }
    }

    @Test
    fun `RPE accepts 6 to 10 and rejects outside`() {
        assertEquals(6.0, EffortRating.fromRpe(6.0).toRpe(), 1e-9)
        assertEquals(10.0, EffortRating.fromRpe(10.0).toRpe(), 1e-9)

        assertThrows(IllegalArgumentException::class.java) { EffortRating.fromRpe(5.5) }
        assertThrows(IllegalArgumentException::class.java) { EffortRating.fromRpe(10.5) }
    }

    @Test
    fun `malformed input containing both scales prefers RIR`() {
        // Contracts 8: "If malformed input contains both, RIR wins."
        val rating = EffortRating.from(rir = 3.0, rpe = 9.0)

        assertEquals(3.0, rating!!.rir, 1e-9)
    }

    @Test
    fun `hard RIR threshold is 3`() {
        // Contracts 8: "`HARD_RIR = 3`."
        assertEquals(3.0, EffortRating.HARD_RIR, 1e-9)
        assertTrue(EffortRating.fromRir(3.0).isHard)
        assertTrue(EffortRating.fromRir(0.0).isHard)
        assertFalse(EffortRating.fromRir(3.5).isHard)
        assertFalse(EffortRating.fromRir(4.0).isHard)
    }

    @Test
    fun `display follows the explicit profile preference`() {
        // Contracts 8: "Display scale follows explicit profile preference."
        val rating = EffortRating.fromRir(2.0)

        assertEquals(2.0, rating.display(EffortScalePreference.RIR), 1e-9)
        assertEquals(8.0, rating.display(EffortScalePreference.RPE), 1e-9)
    }

    @Test
    fun `effort off with imported history uses the more populated scale`() {
        // Contracts 8: "If effort logging is off and imported history exists,
        // use whichever scale has more stored records."
        assertEquals(
            EffortScalePreference.RPE,
            resolveDisplayScale(EffortScalePreference.OFF, storedRirCount = 3, storedRpeCount = 40),
        )
        assertEquals(
            EffortScalePreference.RIR,
            resolveDisplayScale(EffortScalePreference.OFF, storedRirCount = 40, storedRpeCount = 3),
        )
        assertEquals(
            EffortScalePreference.RIR,
            resolveDisplayScale(EffortScalePreference.OFF, storedRirCount = 0, storedRpeCount = 0),
        )
    }

    @Test
    fun `an explicit preference is never overridden by history counts`() {
        // The stored preference wins outright, so an explicit RIR user who has
        // mostly imported RPE rows still enters RIR.
        assertEquals(
            EffortScalePreference.RIR,
            resolveDisplayScale(EffortScalePreference.RIR, storedRirCount = 0, storedRpeCount = 99),
        )
    }

    @Test
    fun `a value is snapped onto the half step grid`() {
        assertEquals(2.5, EffortRating.fromRir(2.4).rir, 1e-9)
        assertEquals(2.5, EffortRating.fromRir(2.3).rir, 1e-9)
    }
}
