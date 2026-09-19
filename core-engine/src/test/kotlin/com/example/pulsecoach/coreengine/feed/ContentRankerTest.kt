package com.example.pulsecoach.coreengine.feed

import com.example.pulsecoach.coreengine.analytics.MuscleBalance
import com.example.pulsecoach.coreengine.analytics.MuscleBalanceCalculator
import com.example.pulsecoach.coreengine.analytics.MuscleSetEntry
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.Muscle
import com.example.pulsecoach.coremodel.TrainingGoal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * UX AD-34 and AD-35: the content ranker is pure, deterministic, and every
 * ordering it produces has a stated cause.
 *
 * The tests fall into two groups. The first pins the properties the plan
 * requires — determinism, stability, and a reason code on every item. The second
 * checks that the reason code is *true*: that the code an item carries really is
 * the largest term in its score. A ranker that produced a correct order with an
 * invented explanation would satisfy AD-34 and violate AD-35, and only the
 * second group would notice.
 */
class ContentRankerTest {
    // =================================================================
    // AD-34: pure and deterministic
    // =================================================================

    @Test
    fun `identical inputs produce an identical order`() {
        val inputs = inputsFor(trainedChest(), untrainedBack())

        val first = ContentRanker.rank(inputs)
        val second = ContentRanker.rank(inputs)

        assertEquals(first, second, "The ranker must be a function of its inputs")
    }

    @Test
    fun `the order does not depend on the order the candidates arrive in`() {
        // The caller's query order is invisible to the ranker, so a result that
        // changed with it would be a result nobody could reproduce from the
        // inputs alone.
        val forwards = inputsFor(trainedChest(), untrainedBack())
        val backwards = forwards.copy(candidates = forwards.candidates.reversed())

        assertEquals(
            ContentRanker.rank(forwards).map { it.exerciseId },
            ContentRanker.rank(backwards).map { it.exerciseId },
        )
    }

    @Test
    fun `equal scores are broken by exercise id rather than by input position`() {
        val tied =
            listOf(
                candidate(id = "zulu", muscle = Muscle.PECTORALIS_MAJOR),
                candidate(id = "alpha", muscle = Muscle.PECTORALIS_MAJOR),
                candidate(id = "mike", muscle = Muscle.PECTORALIS_MAJOR),
            )

        val ranked = ContentRanker.rank(inputsFor(tied))

        assertEquals(listOf("alpha", "mike", "zulu"), ranked.map { it.exerciseId })
    }

    @Test
    fun `every ranked item carries a reason`() {
        val ranked = ContentRanker.rank(inputsFor(trainedChest(), untrainedBack(), brandNew()))

        assertEquals(3, ranked.size)
        ranked.forEach { item ->
            assertTrue(
                item.reason in FeedReasonCode.entries,
                "${item.exerciseId} was ranked without a reason code",
            )
        }
    }

    // =================================================================
    // What the order should say
    // =================================================================

    @Test
    fun `an untrained muscle outranks a fully trained one`() {
        val ranked = ContentRanker.rank(inputsFor(trainedChest(), untrainedBack()))

        assertEquals("back-row", ranked.first().exerciseId, "The neglected muscle should come first")
        assertEquals(FeedReasonCode.UNDERTRAINED_MUSCLE, ranked.first().reason)
    }

    @Test
    fun `an exercise already scheduled today is pushed down`() {
        val today = candidate(id = "chest-today", muscle = Muscle.PECTORALIS_MAJOR, inTodaysPlan = true)
        val other = candidate(id = "chest-other", muscle = Muscle.PECTORALIS_MAJOR)

        val ranked = ContentRanker.rank(inputsFor(today, other))

        assertEquals("chest-other", ranked.first().exerciseId)
        assertEquals(
            FeedReasonCode.IN_TODAYS_PLAN,
            ranked.last().reason,
            "Being in today's plan is the reason it was pushed down, and the code should say so",
        )
    }

    @Test
    fun `an exercise trained yesterday is pushed down`() {
        val trainedYesterday = candidate(id = "recent", muscle = Muscle.PECTORALIS_MAJOR, daysSinceLastTrained = 1)
        val rested = candidate(id = "rested", muscle = Muscle.PECTORALIS_MAJOR, daysSinceLastTrained = 9)

        val ranked = ContentRanker.rank(inputsFor(trainedYesterday, rested))

        assertEquals("rested", ranked.first().exerciseId)
        assertEquals(FeedReasonCode.RECENTLY_TRAINED, ranked.last().reason)
    }

    @Test
    fun `an exercise at its record outranks one far below it`() {
        val atRecord =
            candidate(
                id = "at-record",
                muscle = Muscle.PECTORALIS_MAJOR,
                bestE1rmKg = 100.0,
                estimatedE1rmKg = 100.0,
            )
        val farBelow =
            candidate(
                id = "far-below",
                muscle = Muscle.PECTORALIS_MAJOR,
                bestE1rmKg = 100.0,
                estimatedE1rmKg = 40.0,
            )

        val ranked = ContentRanker.rank(inputsFor(atRecord, farBelow))

        assertEquals("at-record", ranked.first().exerciseId)
        assertEquals(FeedReasonCode.RECORD_PROXIMITY, ranked.first().reason)
    }

    @Test
    fun `an exercise that has never been trained is flagged as new`() {
        val ranked = ContentRanker.rank(inputsFor(trainedChest(), brandNew()))

        val fresh = ranked.single { it.exerciseId == "brand-new" }
        assertEquals(FeedReasonCode.NEW_TO_YOU, fresh.reason)
    }

    @Test
    fun `a body part is enough to carry the balance signal`() {
        // A candidate with no muscle but a body part still gets a balance
        // reading, because the taxonomy resolves the two through the same path
        // the balance calculator uses. Without that, an exercise described only
        // by body part would be invisible to the strongest signal in the ranker.
        val byBodyPart = candidate(id = "by-body-part", muscle = null, bodyPart = BodyPart.BACK)

        val ranked = ContentRanker.rank(inputsFor(trainedChest(), byBodyPart))

        assertEquals("by-body-part", ranked.first().exerciseId)
        assertEquals(FeedReasonCode.UNDERTRAINED_MUSCLE, ranked.first().reason)
    }

    // =================================================================
    // AD-35: the reason is the cause, not a label
    // =================================================================

    @Test
    fun `the reason names the term that actually dominated`() {
        // The chest is fully trained, so the balance term is zero. The only
        // signal left is record proximity, and that is what the code must name.
        // A ranker that reported UNDERTRAINED_MUSCLE here would produce exactly
        // the same order with a false explanation, which is the failure AD-35
        // exists to prevent and which no order-based assertion would catch.
        val atRecord =
            candidate(
                id = "at-record",
                muscle = Muscle.PECTORALIS_MAJOR,
                bestE1rmKg = 100.0,
                estimatedE1rmKg = 100.0,
            )

        assertEquals(FeedReasonCode.RECORD_PROXIMITY, ContentRanker.rank(inputsFor(atRecord)).single().reason)
    }

    @Test
    fun `an item with no signal is reported as neutral rather than as a strong reason`() {
        // Fully trained, not recently trained, no record, not scheduled today:
        // every contribution is zero. Naming a signal here would be an
        // explanation that contradicts the score, so the honest answer is that
        // nothing stood out.
        val unremarkable = candidate(id = "unremarkable", muscle = Muscle.PECTORALIS_MAJOR)

        val ranked = ContentRanker.rank(inputsFor(unremarkable)).single()

        assertEquals(0.0, ranked.score)
        assertEquals(FeedReasonCode.NEUTRAL, ranked.reason)
    }

    @Test
    fun `a goal that weights balance more separates the neglected muscle further`() {
        val inputs = inputsFor(trainedChest(), untrainedBack())

        val forMuscleGain = ContentRanker.rank(inputs.copy(goal = TrainingGoal.MUSCLE_GAIN))
        val forEndurance = ContentRanker.rank(inputs.copy(goal = TrainingGoal.ENDURANCE))

        val muscleGainGap = forMuscleGain.first().score - forMuscleGain.last().score
        val enduranceGap = forEndurance.first().score - forEndurance.last().score

        assertTrue(
            muscleGainGap > enduranceGap,
            "A hypertrophy goal should separate the undertrained muscle more than an endurance goal does",
        )
    }

    @Test
    fun `experience shifts the weight given to novelty`() {
        val fresh = inputsFor(trainedChest(), brandNew())

        val beginner = ContentRanker.rank(fresh.copy(experience = ExperienceLevel.BEGINNER))
        val advanced = ContentRanker.rank(fresh.copy(experience = ExperienceLevel.ADVANCED))

        val beginnerScore = beginner.single { it.exerciseId == "brand-new" }.score
        val advancedScore = advanced.single { it.exerciseId == "brand-new" }.score

        assertTrue(
            beginnerScore > advancedScore,
            "A beginner should be pulled toward new movements more than an advanced lifter",
        )
    }

    // =================================================================
    // Fixtures
    // =================================================================

    /**
     * A balance where the chest is fully loaded and every other muscle is
     * untouched.
     *
     * Built through the real calculator rather than constructed by hand, so the
     * tests cannot assert against a balance the production code could never
     * produce — which is the trap in hand-building a fixture for the very type
     * the code under test consumes.
     */
    private fun chestOnlyBalance(): MuscleBalance =
        MuscleBalanceCalculator.compute(
            listOf(MuscleSetEntry(targetMuscle = Muscle.PECTORALIS_MAJOR, setCount = 12)),
        )

    /** A chest exercise whose muscle is fully trained, so it carries no balance signal. */
    private fun trainedChest(): FeedCandidate = candidate(id = "chest-press", muscle = Muscle.PECTORALIS_MAJOR)

    /** A back exercise whose muscle has no recent load at all. */
    private fun untrainedBack(): FeedCandidate =
        candidate(id = "back-row", muscle = Muscle.LATISSIMUS_DORSI, daysSinceLastTrained = 20)

    /** A chest exercise that has never been trained. */
    private fun brandNew(): FeedCandidate =
        candidate(id = "brand-new", muscle = Muscle.PECTORALIS_MAJOR, daysSinceLastTrained = null)

    private fun inputsFor(vararg candidates: FeedCandidate): FeedInputs = inputsFor(candidates.toList())

    private fun inputsFor(candidates: List<FeedCandidate>): FeedInputs =
        FeedInputs(
            candidates = candidates,
            balance = chestOnlyBalance(),
            goal = TrainingGoal.GENERAL_FITNESS,
            experience = ExperienceLevel.INTERMEDIATE,
        )

    private fun candidate(
        id: String,
        muscle: Muscle?,
        bodyPart: BodyPart? = null,
        daysSinceLastTrained: Int? = 10,
        bestE1rmKg: Double? = null,
        estimatedE1rmKg: Double? = null,
        inTodaysPlan: Boolean = false,
    ): FeedCandidate =
        FeedCandidate(
            exerciseId = id,
            primaryMuscle = muscle,
            bodyPart = bodyPart,
            daysSinceLastTrained = daysSinceLastTrained,
            bestE1rmKg = bestE1rmKg,
            estimatedE1rmKg = estimatedE1rmKg,
            inTodaysPlan = inTodaysPlan,
        )
}
