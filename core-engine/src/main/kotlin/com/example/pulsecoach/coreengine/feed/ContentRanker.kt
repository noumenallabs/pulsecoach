package com.example.pulsecoach.coreengine.feed

import com.example.pulsecoach.coreengine.analytics.MuscleBalance
import com.example.pulsecoach.coreengine.analytics.MuscleTaxonomy
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.Muscle
import com.example.pulsecoach.coremodel.TrainingGoal
import kotlin.math.abs

/**
 * Why an item was ranked where it was.
 *
 * UX AD-35: "every personalised surface is explainable." A reason code is not
 * decoration — it is the contract the planner already honours, and it is what
 * lets the UI say "recommended because you have not trained back this week"
 * instead of presenting an unexplained order.
 *
 * The codes name the *dominant* contribution to an item's score, so the
 * explanation is causal rather than a plausible-sounding label chosen after the
 * fact. If a ranking says an item is here because of record proximity, it is
 * here because record proximity outweighed everything else.
 */
enum class FeedReasonCode {
    /** The muscle has little or no recent load. */
    UNDERTRAINED_MUSCLE,

    /** The estimated best is at or near the recorded best. */
    RECORD_PROXIMITY,

    /** The exercise has never been trained. */
    NEW_TO_YOU,

    /** Trained within the last couple of days, so it is not the next thing to do. */
    RECENTLY_TRAINED,

    /** Already scheduled today, so recommending it again would be redundant. */
    IN_TODAYS_PLAN,

    /**
     * No signal pointed either way.
     *
     * This code exists because the alternative was a lie. An exercise whose
     * muscle is fully trained, which was not trained in the last two days, has no
     * record to chase, and is not scheduled today has a score of zero — and
     * reporting the strongest *possible* reason for a score of zero would be an
     * explanation that contradicts the ranking it describes. AD-35 asks for
     * explainable personalisation, and "nothing in particular stood out" is the
     * honest explanation.
     */
    NEUTRAL,
}

/**
 * One exercise the feed could show.
 *
 * Everything the ranker needs is an input. There is no clock and no lookup, so
 * the same inputs always produce the same order — which is what AD-3 requires
 * ("ranking frozen per session") and what makes the ranker testable without a
 * device.
 */
data class FeedCandidate(
    val exerciseId: String,
    val primaryMuscle: Muscle?,
    val bodyPart: BodyPart?,
    /** Null when the exercise has never been trained. */
    val daysSinceLastTrained: Int?,
    /** The recorded best estimated one-rep max, if there is one. */
    val bestE1rmKg: Double?,
    /** Today's estimated one-rep max for this exercise, if it can be estimated. */
    val estimatedE1rmKg: Double?,
    val inTodaysPlan: Boolean,
)

/** The ranker's inputs, assembled by the caller from data that already exists. */
data class FeedInputs(
    val candidates: List<FeedCandidate>,
    val balance: MuscleBalance,
    val goal: TrainingGoal,
    val experience: ExperienceLevel,
)

/** One ranked item: the exercise, its score, and the reason for it. */
data class RankedFeedItem(
    val exerciseId: String,
    val score: Double,
    val reason: FeedReasonCode,
)

/**
 * UX AD-34: personalisation is a pure Kotlin function in `:core-engine`.
 *
 * ## Why it lives here
 *
 * Spec 5.2 requires this module to be pure, so the ranking is unit-testable
 * without a device, without a database, and without a clock. Every input in
 * [FeedInputs] already exists elsewhere in the system — the muscle balance is
 * computed by [com.example.pulsecoach.coreengine.analytics.MuscleBalanceCalculator],
 * the goal and experience come from the local profile, and the record figures
 * come from history. The ranker adds no new data source and no new mechanism,
 * which is the single most important property of the design.
 *
 * ## Why a weighted sum, and why the weights are here
 *
 * A weighted sum is the least clever thing that can work, and that is the point:
 * it is inspectable. Every weight is a named constant with a stated reason, so a
 * reviewer can disagree with a specific number rather than with "the algorithm".
 * The alternative — a learned or opaque ranking — would fail AD-35 outright,
 * because a score that cannot be decomposed cannot be explained.
 *
 * ## What the weights are not
 *
 * They are not tuned against engagement. AD-33 makes adherence the objective and
 * requires time-to-first-rep to fall, and a ranker tuned to maximise time-on-app
 * would be optimising the metric the plan explicitly refuses to optimise. The
 * weights encode training logic — what a person should do next — and nothing
 * else.
 */
object ContentRanker {
    /**
     * The window in which training a muscle again is premature.
     *
     * Two days, not one. A muscle trained yesterday is still recovering; one
     * trained two days ago is usually ready. This is the only place the ranker
     * needs a notion of time, and it arrives as an input rather than being read
     * from a clock.
     */
    const val RECENT_TRAINING_DAYS = 2

    // --- Base weights -------------------------------------------------
    //
    // Balance dominates because an untrained muscle is the strongest signal the
    // system has: it is derived from the user's own history rather than from a
    // preference, and acting on it is what makes the app a coach instead of a
    // catalogue.
    private const val WEIGHT_BALANCE = 1.0
    private const val WEIGHT_NOVELTY = 0.6
    private const val WEIGHT_RECORD = 0.8
    private const val PENALTY_RECENT = 0.7
    private const val PENALTY_PLANNED = 0.5

    /**
     * Ranks the candidates, best first.
     *
     * Deterministic: identical inputs produce an identical list, including the
     * order of items that score the same. Ties are broken by exercise id rather
     * than by input order, because input order is a property of the query that
     * produced it and would make the result depend on something the caller
     * cannot see.
     */
    fun rank(inputs: FeedInputs): List<RankedFeedItem> {
        val weights = weightsFor(inputs.goal, inputs.experience)

        return inputs.candidates
            .map { candidate -> score(candidate, inputs.balance, weights) }
            .sortedWith(compareByDescending<RankedFeedItem> { it.score }.thenBy { it.exerciseId })
    }

    private fun score(
        candidate: FeedCandidate,
        balance: MuscleBalance,
        weights: Weights,
    ): RankedFeedItem {
        val contributions =
            listOf(
                Contribution(FeedReasonCode.UNDERTRAINED_MUSCLE, weights.balance * balanceDeficit(candidate, balance)),
                Contribution(
                    FeedReasonCode.NEW_TO_YOU,
                    weights.novelty * if (candidate.daysSinceLastTrained == null) 1.0 else 0.0,
                ),
                Contribution(FeedReasonCode.RECORD_PROXIMITY, weights.record * recordProximity(candidate)),
                Contribution(
                    FeedReasonCode.RECENTLY_TRAINED,
                    -weights.recent * if (isRecentlyTrained(candidate)) 1.0 else 0.0,
                ),
                Contribution(
                    FeedReasonCode.IN_TODAYS_PLAN,
                    -weights.planned * if (candidate.inTodaysPlan) 1.0 else 0.0,
                ),
            )

        return RankedFeedItem(
            exerciseId = candidate.exerciseId,
            score = contributions.sumOf { it.amount },
            reason = dominantReason(contributions),
        )
    }

    /**
     * The contribution with the largest magnitude.
     *
     * Magnitude rather than value, because an item ranked *down* is explained by
     * the penalty that pushed it there, not by the largest thing that pushed it
     * up. Ties fall to the earliest code in [FeedReasonCode], which is a fixed
     * order rather than an accident of the list above.
     *
     * When every contribution is zero the answer is [FeedReasonCode.NEUTRAL]. It
     * is tempting to name a plausible signal here, and it would be wrong: the
     * reason has to describe the score that was actually computed.
     */
    private fun dominantReason(contributions: List<Contribution>): FeedReasonCode =
        contributions
            .filter { it.amount != 0.0 }
            .minWithOrNull(compareByDescending<Contribution> { abs(it.amount) }.thenBy { it.reason.ordinal })
            ?.reason
            ?: FeedReasonCode.NEUTRAL

    /**
     * How far behind the muscle is, from 0 (the heaviest muscle in the period)
     * to 1 (untrained).
     *
     * Derived from [MuscleBalance.displayLevel] rather than from the raw load, so
     * the ranking and the balance chart agree by construction: a muscle the chart
     * shows at level 0 is a muscle the feed will recommend, and neither can drift
     * from the other.
     */
    private fun balanceDeficit(
        candidate: FeedCandidate,
        balance: MuscleBalance,
    ): Double {
        val muscle = MuscleTaxonomy.resolve(candidate.primaryMuscle, candidate.bodyPart) ?: return 0.0
        return 1.0 - (balance.displayLevel(muscle).toDouble() / MuscleBalance.MAX_LEVEL)
    }

    /**
     * How close the current estimate is to the recorded best.
     *
     * At or above the record the value is 1.0, because a record about to fall is
     * the strongest reason to do the exercise today. Well below it, the value
     * falls away, because an exercise that is months from a record is not
     * interesting for that reason.
     */
    private fun recordProximity(candidate: FeedCandidate): Double {
        val best = candidate.bestE1rmKg ?: return 0.0
        val estimated = candidate.estimatedE1rmKg ?: return 0.0
        if (best <= 0.0) return 0.0
        return (estimated / best).coerceIn(0.0, 1.0)
    }

    private fun isRecentlyTrained(candidate: FeedCandidate): Boolean {
        val days = candidate.daysSinceLastTrained ?: return false
        return days <= RECENT_TRAINING_DAYS
    }

    /**
     * The goal and experience shift the weights rather than adding terms.
     *
     * That is a deliberate constraint. A goal-specific bonus would be a second
     * scoring mechanism, and two mechanisms is how a ranking stops being
     * explainable: no single contribution would account for an item's position,
     * so the reason code would have to be guessed. Shifting weights keeps the
     * decomposition exact — the reason is still the largest single term.
     */
    private fun weightsFor(
        goal: TrainingGoal,
        experience: ExperienceLevel,
    ): Weights {
        val base =
            when (goal) {
                // Hypertrophy is where volume in the missing places pays most.
                TrainingGoal.MUSCLE_GAIN -> {
                    Weights(balance = 1.4, novelty = 0.6, record = 1.0)
                }

                // Endurance and fat loss live or die on adherence, and variety is
                // what keeps a session from becoming a chore.
                TrainingGoal.ENDURANCE -> {
                    Weights(balance = 0.7, novelty = 1.4, record = 0.6)
                }

                TrainingGoal.FAT_LOSS -> {
                    Weights(balance = 0.8, novelty = 1.3, record = 0.7)
                }

                // A mobility goal is not chasing a load record, so a record
                // signal should barely move the order.
                TrainingGoal.MOBILITY -> {
                    Weights(balance = 1.0, novelty = 1.4, record = 0.3)
                }

                TrainingGoal.GENERAL_FITNESS -> {
                    Weights(
                        balance = WEIGHT_BALANCE,
                        novelty = WEIGHT_NOVELTY,
                        record = WEIGHT_RECORD,
                    )
                }
            }

        // A beginner benefits from meeting movements they have not met; an
        // advanced lifter benefits from repeating the ones they are progressing.
        val noveltyMultiplier =
            when (experience) {
                ExperienceLevel.BEGINNER -> 1.3
                ExperienceLevel.INTERMEDIATE -> 1.0
                ExperienceLevel.ADVANCED -> 0.7
            }

        return base.copy(novelty = base.novelty * noveltyMultiplier)
    }

    private data class Weights(
        val balance: Double,
        val novelty: Double,
        val record: Double,
        val recent: Double = PENALTY_RECENT,
        val planned: Double = PENALTY_PLANNED,
    )

    private data class Contribution(
        val reason: FeedReasonCode,
        val amount: Double,
    )
}
