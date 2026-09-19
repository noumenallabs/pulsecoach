package com.example.pulsecoach.coreengine.progression

import com.example.pulsecoach.coremodel.SetResult
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Spec 11.3, spec 13, and contracts 9: estimated one-repetition maximum.
 *
 * "Estimated one-repetition maximum is an optional history statistic, not a
 * prescription or safety limit." Nothing in this file may be used to prescribe
 * or to cap a load; it exists to show the user a trend.
 *
 * The estimator is pure. It reads completed sets, applies one formula, and
 * returns numbers with no side effects, so the whole surface is testable
 * against hand-computed values.
 */
object OneRepMaxEstimator {
    /**
     * Contracts 9: the version of the algorithm, persisted with every estimate
     * so a future formula change can be told apart from the old one.
     */
    const val FORMULA_VERSION: Int = 1

    /** The single formula the MVP supports. */
    const val EPLEY: String = "EPLEY"

    /** Contracts 9: "returns no estimate above 12 repetitions". */
    const val MAX_REPETITIONS: Int = 12

    /** Spec 11.3: "The MVP uses the Epley formula `loadKg * (1 + repetitions / 30)`." */
    private const val EPLEY_REPS_DIVISOR = 30.0

    /**
     * The estimated one-rep max for a single set, or null when the input cannot
     * produce a meaningful estimate.
     *
     * Null rather than an exception, because a history table is expected to
     * contain rows that predate this feature and rows with missing loads.
     *
     * @param loadKg the load actually lifted.
     * @param repetitions the repetitions actually performed, 1..12.
     * @param formula a formula name; contracts 9: "Unknown formula name falls
     *   back to Epley."
     */
    fun estimate(
        loadKg: Double,
        repetitions: Int,
        formula: String = EPLEY,
    ): Double? {
        if (!loadKg.isFinite() || loadKg <= 0.0) return null
        if (repetitions < 1 || repetitions > MAX_REPETITIONS) return null

        // Contracts 9: "One rep returns the actual load unchanged." Stated as a
        // rule, so it is enforced as one — Epley's own rounding would otherwise
        // return 105.9 for a 102.5 kg single.
        if (repetitions == 1) return roundToOneDecimal(loadKg)

        val raw =
            when (formula.uppercase()) {
                // Only Epley is implemented in the MVP; contracts 9 defers Brzycki
                // and Lombardi. An unknown name is therefore Epley, not an error.
                else -> loadKg * (1.0 + repetitions / EPLEY_REPS_DIVISOR)
            }
        return roundToOneDecimal(raw)
    }

    /** Contracts 9: "Result rounds to one decimal." */
    private fun roundToOneDecimal(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    /**
     * Contracts 9: "Best set maximizes estimated 1RM, not raw weight."
     *
     * Returns null when nothing is eligible, so the caller can distinguish
     * "no history" from "history that yields a low number".
     */
    fun bestSet(sets: List<SetResult>): BestSet? {
        var best: BestSet? = null
        sets.forEach { set ->
            val candidate = eligibleEstimate(set) ?: return@forEach
            if (best == null || candidate.estimateKg > best!!.estimateKg) {
                best = candidate
            }
        }
        return best
    }

    /**
     * Contracts 9: "Only completed reps sets participate. `confirmedWorkingWeight`,
     * timed, cardio, zero/negative, and >12-rep sets are excluded."
     *
     * `confirmedWorkingWeight` never reaches this function: it is stored on the
     * session snapshot rather than as a logged set result, so a reps set with a
     * null load is already excluded by the load check.
     */
    private fun eligibleEstimate(set: SetResult): BestSet? {
        val reps = set as? SetResult.Reps ?: return null
        if (!reps.completed) return null
        val load = reps.loadKg?.kilograms ?: return null
        val value = estimate(load, reps.repetitions) ?: return null
        return BestSet(
            estimateKg = value,
            sourceLoadKg = load,
            repetitions = reps.repetitions,
        )
    }

    /** Contracts 9: the winning set and the numbers behind it. */
    data class BestSet(
        val estimateKg: Double,
        val sourceLoadKg: Double,
        val repetitions: Int,
    )

    /** One historical input to [series]. */
    data class Entry(
        val loadKg: Double,
        val repetitions: Int,
        val at: Instant,
    )

    /**
     * Contracts 9: "Every historical point retains source load, reps, date, and
     * formula version."
     *
     * Ordered oldest first, skipping entries that cannot produce an estimate.
     */
    fun series(entries: List<Entry>): List<Point> =
        entries
            .mapNotNull { entry ->
                val value = estimate(entry.loadKg, entry.repetitions) ?: return@mapNotNull null
                Point(
                    estimateKg = value,
                    sourceLoadKg = entry.loadKg,
                    repetitions = entry.repetitions,
                    at = entry.at,
                    formulaVersion = FORMULA_VERSION,
                )
            }.sortedBy { it.at }

    /** Contracts 9: one retained history point. */
    data class Point(
        val estimateKg: Double,
        val sourceLoadKg: Double,
        val repetitions: Int,
        val at: Instant,
        val formulaVersion: Int,
    )

    /**
     * Contracts 9: "First valid estimate is an e1RM record" and "equal/lower
     * estimate is not".
     */
    fun isNewRecord(
        previousBestKg: Double?,
        estimateKg: Double,
    ): Boolean {
        if (!estimateKg.isFinite()) return false
        val previous = previousBestKg ?: return true
        return estimateKg > previous
    }

    /**
     * Contracts 9: "A load PR and e1RM PR are independent; do not duplicate the
     * e1RM badge when the same exercise already has a new absolute-load PR in
     * the completion summary."
     */
    fun shouldBadge(
        hasNewLoadRecord: Boolean,
        hasNewEstimateRecord: Boolean,
    ): Boolean = hasNewEstimateRecord && !hasNewLoadRecord
}
