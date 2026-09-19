package com.example.pulsecoach.coreengine.progression

import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.SetResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 11.3, spec 13, and contracts 9: estimated one-repetition maximum.
 *
 * Every expectation here is derived from the contracts text, not from the
 * implementation. Where the contract gives a worked value it is used verbatim;
 * otherwise the arithmetic is done by hand in the assertion comment.
 */
class OneRepMaxEstimatorTest {
    private val day: Instant = Instant.parse("2026-09-15T10:00:00Z")

    private fun reps(
        loadKg: Double,
        repetitions: Int,
        completed: Boolean = true,
    ) = SetResult.Reps(
        loadKg = MassKg(loadKg),
        repetitions = repetitions,
        completed = completed,
    )

    // -----------------------------------------------------------------
    // The formula itself (contracts 9)
    // -----------------------------------------------------------------

    /** Contracts 9: Epley is `weight * (1 + reps / 30)`. */
    @Test
    fun `epley formula produces the exact expected values`() {
        // 100 * (1 + 5/30) = 100 * 1.16666... = 116.666... -> 116.7
        assertEquals(116.7, OneRepMaxEstimator.estimate(100.0, 5)!!, 1e-9)
        // 60 * (1 + 10/30) = 60 * 1.33333... = 80.0
        assertEquals(80.0, OneRepMaxEstimator.estimate(60.0, 10)!!, 1e-9)
        // 100 * (1 + 3/30) = 110.0
        assertEquals(110.0, OneRepMaxEstimator.estimate(100.0, 3)!!, 1e-9)
    }

    /** Contracts 9: "One rep returns the actual load unchanged." */
    @Test
    fun `a one rep set returns the observed load unchanged`() {
        assertEquals(102.5, OneRepMaxEstimator.estimate(102.5, 1)!!, 1e-9)
    }

    /** Contracts 9: "Result rounds to one decimal." */
    @Test
    fun `results round to one decimal`() {
        // 12 is not a multiple of 30, so the division never terminates.
        // 80 * (1 + 7/30) = 80 * 1.23333... = 98.66666... -> 98.7
        assertEquals(98.7, OneRepMaxEstimator.estimate(80.0, 7)!!, 1e-9)
        // 95 * (1 + 11/30) = 95 * 1.366666... = 129.8333... -> 129.8
        assertEquals(129.8, OneRepMaxEstimator.estimate(95.0, 11)!!, 1e-9)
    }

    // -----------------------------------------------------------------
    // Rejection (contracts 9, spec 11.3)
    // -----------------------------------------------------------------

    /** Spec 11.3 / contracts 9: "returns no estimate above 12 repetitions". */
    @Test
    fun `reps above twelve return no estimate`() {
        assertNull(OneRepMaxEstimator.estimate(60.0, 13))
        assertNull(OneRepMaxEstimator.estimate(60.0, 20))
        assertNull(OneRepMaxEstimator.estimate(60.0, 100))
    }

    /** Contracts 9: reps 12 is the last accepted value. */
    @Test
    fun `twelve reps is accepted`() {
        // 100 * (1 + 12/30) = 140.0
        assertEquals(140.0, OneRepMaxEstimator.estimate(100.0, 12)!!, 1e-9)
    }

    /** Contracts 9: "Input must be finite, weight > 0, and reps 1..12." */
    @Test
    fun `invalid inputs are rejected`() {
        assertNull(OneRepMaxEstimator.estimate(0.0, 5), "zero load")
        assertNull(OneRepMaxEstimator.estimate(-10.0, 5), "negative load")
        assertNull(OneRepMaxEstimator.estimate(60.0, 0), "zero reps")
        assertNull(OneRepMaxEstimator.estimate(60.0, -3), "negative reps")
        assertNull(OneRepMaxEstimator.estimate(Double.NaN, 5), "NaN load")
        assertNull(OneRepMaxEstimator.estimate(Double.POSITIVE_INFINITY, 5), "infinite load")
        assertNull(OneRepMaxEstimator.estimate(Double.NEGATIVE_INFINITY, 5), "negative infinite load")
    }

    // -----------------------------------------------------------------
    // Best set (contracts 9)
    // -----------------------------------------------------------------

    /** Contracts 9: "Best set maximizes estimated 1RM, not raw weight." */
    @Test
    fun `the best set maximises estimated one rep max not raw weight`() {
        val sets =
            listOf(
                reps(loadKg = 150.0, repetitions = 1), // 150.0
                reps(loadKg = 100.0, repetitions = 10), // 133.3
                reps(loadKg = 80.0, repetitions = 12), // 112.0
            )
        val best = OneRepMaxEstimator.bestSet(sets)
        assertEquals(150.0, best!!.estimateKg, 1e-9)
        assertEquals(1, best.repetitions)
    }

    /** Contracts 9: "A lighter, higher-rep set can produce the highest estimate." */
    @Test
    fun `a lighter higher rep set can produce the highest estimate`() {
        val sets =
            listOf(
                reps(loadKg = 120.0, repetitions = 2), // 128.0
                reps(loadKg = 100.0, repetitions = 10), // 133.3  <- wins
            )
        val best = OneRepMaxEstimator.bestSet(sets)!!
        assertEquals(10, best.repetitions)
        assertEquals(133.3, best.estimateKg, 1e-9)
    }

    /** Contracts 9: only completed reps sets participate. */
    @Test
    fun `unchecked sets are excluded from the best set`() {
        val sets =
            listOf(
                reps(loadKg = 200.0, repetitions = 5, completed = false), // would win at 233.3
                reps(loadKg = 100.0, repetitions = 5), // 116.7
            )
        val best = OneRepMaxEstimator.bestSet(sets)!!
        assertEquals(116.7, best.estimateKg, 1e-9)
    }

    /** Contracts 9: sets over the 12-rep cap are excluded, not clamped. */
    @Test
    fun `sets above twelve reps are excluded from the best set`() {
        val sets =
            listOf(
                reps(loadKg = 60.0, repetitions = 30),
                reps(loadKg = 100.0, repetitions = 5),
            )
        val best = OneRepMaxEstimator.bestSet(sets)!!
        assertEquals(116.7, best.estimateKg, 1e-9)
    }

    /** Contracts 9: zero/negative and missing loads are excluded. */
    @Test
    fun `sets without a positive load are excluded`() {
        val sets =
            listOf(
                SetResult.Reps(loadKg = MassKg(0.0), repetitions = 10, completed = true),
                SetResult.Reps(loadKg = null, repetitions = 10, completed = true),
                reps(loadKg = 100.0, repetitions = 5),
            )
        val best = OneRepMaxEstimator.bestSet(sets)!!
        assertEquals(116.7, best.estimateKg, 1e-9)
    }

    /** Contracts 9: an empty or wholly ineligible history has no best set. */
    @Test
    fun `no eligible set yields no best set`() {
        assertNull(OneRepMaxEstimator.bestSet(emptyList()))
        assertNull(OneRepMaxEstimator.bestSet(listOf(reps(loadKg = 0.0, repetitions = 5))))
    }

    // -----------------------------------------------------------------
    // History series and records (contracts 9)
    // -----------------------------------------------------------------

    /** Contracts 9: "Every historical point retains source load, reps, date, and formula version." */
    @Test
    fun `each history point retains source load reps date and formula version`() {
        val series =
            OneRepMaxEstimator.series(
                entries = listOf(OneRepMaxEstimator.Entry(loadKg = 100.0, repetitions = 5, at = day)),
            )
        assertEquals(1, series.size)
        val point = series.first()
        assertEquals(100.0, point.sourceLoadKg, 1e-9)
        assertEquals(5, point.repetitions)
        assertEquals(day, point.at)
        assertEquals(OneRepMaxEstimator.FORMULA_VERSION, point.formulaVersion)
    }

    /** Contracts 9: the series is ordered oldest first. */
    @Test
    fun `the history series is ordered oldest first`() {
        val series =
            OneRepMaxEstimator.series(
                entries =
                    listOf(
                        OneRepMaxEstimator.Entry(loadKg = 100.0, repetitions = 5, at = day.plusSeconds(86_400)),
                        OneRepMaxEstimator.Entry(loadKg = 90.0, repetitions = 5, at = day),
                    ),
            )
        assertEquals(day, series[0].at)
        assertEquals(day.plusSeconds(86_400), series[1].at)
    }

    /** Contracts 9: "First valid estimate is an e1RM record." */
    @Test
    fun `the first valid estimate is a record`() {
        val record = OneRepMaxEstimator.isNewRecord(previousBestKg = null, estimateKg = 110.0)
        assertTrue(record)
    }

    /** Contracts 9: "equal/lower estimate is not" a record. */
    @Test
    fun `an equal or lower estimate is not a record`() {
        assertTrue(!OneRepMaxEstimator.isNewRecord(previousBestKg = 110.0, estimateKg = 110.0))
        assertTrue(!OneRepMaxEstimator.isNewRecord(previousBestKg = 110.0, estimateKg = 100.0))
        assertTrue(OneRepMaxEstimator.isNewRecord(previousBestKg = 110.0, estimateKg = 110.1))
    }

    /** Contracts 9: unknown formula names fall back to Epley. */
    @Test
    fun `an unknown formula name falls back to epley`() {
        assertEquals(
            OneRepMaxEstimator.estimate(100.0, 5)!!,
            OneRepMaxEstimator.estimate(100.0, 5, formula = "NOT_A_FORMULA")!!,
            1e-9,
        )
    }
}
