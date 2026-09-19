package com.example.pulsecoach.coreengine.demo

import com.example.pulsecoach.coreengine.analytics.MuscleSetEntry
import com.example.pulsecoach.coreengine.progression.ExerciseSessionRecord
import com.example.pulsecoach.coreengine.progression.OneRepMaxEstimator
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.DeloadCalculator
import com.example.pulsecoach.coremodel.EffortRating
import com.example.pulsecoach.coremodel.EffortScalePreference
import com.example.pulsecoach.coremodel.Equipment
import com.example.pulsecoach.coremodel.ExerciseDefinition
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.ExerciseSource
import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.Muscle
import com.example.pulsecoach.coremodel.SessionId
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.SetId
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetResult
import com.example.pulsecoach.coremodel.SetTarget
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.Random

/**
 * Contracts 18: "Demo and deterministic fixtures".
 *
 * The fixture is generated from a fixed seed rather than checked in as mutable
 * production records, so every run — on any machine, on any day — produces the
 * identical history. Nothing here reads a clock: the calendar grid is anchored
 * to [ANCHOR_MONDAY] and the monotonic values come from [Random] seeded with the
 * caller's seed, which is a specified, portable generator.
 *
 * The fixture lives in the `test` source set. That placement is what
 * structurally guarantees contracts 18's closing clause — "demo fixtures never
 * ship into production persistence or diagnostics" — and
 * `DemoFixtureTest` asserts it rather than assuming it.
 *
 * ## Shape (contracts 18)
 *
 * - 12 calendar weeks, Mon/Wed/Fri Push/Pull/Legs;
 * - twice-weekly bodyweight trending 82.4 to 78.3 kg toward a target of 77;
 * - deterministic missed sessions, progressive loads, one visible deload week;
 * - mixed early RPE and later RIR, partial effort coverage, exactly one
 *   never-rated exercise, hard and easy muscle groups, and one date override
 *   onto a rest day;
 * - the empty, partial, normal, PR, deload, imported/mixed-scale, and
 *   historical-analytics states are all represented.
 *
 * ## What the seed does and does not control
 *
 * The seed drives *values* — the bodyweight series. Every structural invariant
 * that contracts 18 lists (week count, rotation, set volume, effort coverage,
 * hard-set proportion, the deload, the unrated exercise) holds for **any** seed,
 * which is strictly stronger than holding for one chosen seed and lets the
 * determinism tests prove the seed is genuinely wired up without weakening the
 * property tests.
 */
object DemoFixtures {
    /** The seed that produces the canonical demo history. */
    const val DEFAULT_SEED: Long = 20260916L

    /**
     * The Monday the twelve-week block starts on. A fixed date is what makes the
     * fixture reproducible "within a test clock" (contracts 18) without reading
     * the real one. Verified to be a Monday.
     */
    val ANCHOR_MONDAY: LocalDate = LocalDate.of(2026, 6, 1)

    /** The lifter's optional target weight. Presentation-only (contracts 12.2). */
    const val TARGET_WEIGHT_KG: Double = 77.0

    const val START_WEIGHT_KG: Double = 82.4
    const val END_WEIGHT_KG: Double = 78.3

    /** Exercises the tests refer to by name. */
    val BENCH_PRESS: ExerciseId = ExerciseId("demo-bench-press")
    val FACE_PULL: ExerciseId = ExerciseId("demo-face-pull")

    // -----------------------------------------------------------------
    // Routine rotation (contracts 18: Mon/Wed/Fri Push/Pull/Legs)
    // -----------------------------------------------------------------

    /**
     * One scheduled slot of the weekly rotation.
     *
     * [dayOfWeek] is the *scheduled* weekday. A date override moves the
     * performed session off it while leaving the rotation intact, which is why
     * [DemoSession] carries both a scheduled and an actual weekday.
     */
    data class RotationSlot(
        val dayOfWeek: DayOfWeek,
        val routineName: String,
        internal val exercises: List<ExerciseSpec>,
    )

    private val PUSH =
        listOf(
            ExerciseSpec(
                BENCH_PRESS,
                "Barbell Bench Press",
                BodyPart.CHEST,
                Muscle.PECTORALIS_MAJOR,
                setOf(Muscle.DELTOID_ANTERIOR, Muscle.TRICEPS_BRACHII),
                4,
                60.0,
                2.5,
                5,
            ),
            ExerciseSpec(
                ExerciseId("demo-overhead-press"),
                "Overhead Press",
                BodyPart.SHOULDERS,
                Muscle.DELTOID_ANTERIOR,
                setOf(Muscle.TRICEPS_BRACHII),
                3,
                35.0,
                2.5,
                6,
            ),
            ExerciseSpec(
                ExerciseId("demo-triceps-pushdown"),
                "Cable Triceps Pushdown",
                BodyPart.UPPER_ARMS,
                Muscle.TRICEPS_BRACHII,
                emptySet(),
                3,
                25.0,
                2.5,
                10,
            ),
            ExerciseSpec(
                ExerciseId("demo-lateral-raise"),
                "Dumbbell Lateral Raise",
                BodyPart.SHOULDERS,
                Muscle.DELTOID_LATERAL,
                emptySet(),
                3,
                10.0,
                2.5,
                12,
            ),
        )

    private val PULL =
        listOf(
            ExerciseSpec(
                ExerciseId("demo-barbell-row"),
                "Barbell Row",
                BodyPart.BACK,
                Muscle.LATISSIMUS_DORSI,
                setOf(Muscle.RHOMBOIDS, Muscle.BICEPS_BRACHII),
                4,
                60.0,
                5.0,
                6,
            ),
            ExerciseSpec(
                ExerciseId("demo-lat-pulldown"),
                "Lat Pulldown",
                BodyPart.BACK,
                Muscle.LATISSIMUS_DORSI,
                emptySet(),
                3,
                55.0,
                5.0,
                8,
            ),
            ExerciseSpec(
                ExerciseId("demo-barbell-curl"),
                "Barbell Curl",
                BodyPart.UPPER_ARMS,
                Muscle.BICEPS_BRACHII,
                emptySet(),
                3,
                25.0,
                2.5,
                10,
            ),
            // Contracts 18: "one never-rated exercise". Face Pull is the accessory a
            // lifter realistically stops rating first.
            ExerciseSpec(
                FACE_PULL,
                "Face Pull",
                BodyPart.SHOULDERS,
                Muscle.DELTOID_POSTERIOR,
                emptySet(),
                3,
                20.0,
                2.5,
                15,
                neverRated = true,
            ),
        )

    private val LEGS =
        listOf(
            ExerciseSpec(
                ExerciseId("demo-back-squat"),
                "Back Squat",
                BodyPart.UPPER_LEGS,
                Muscle.QUADRICEPS,
                setOf(Muscle.GLUTEUS_MAXIMUS, Muscle.ERECTOR_SPINAE),
                4,
                80.0,
                5.0,
                5,
            ),
            ExerciseSpec(
                ExerciseId("demo-romanian-deadlift"),
                "Romanian Deadlift",
                BodyPart.UPPER_LEGS,
                Muscle.HAMSTRINGS,
                setOf(Muscle.GLUTEUS_MAXIMUS),
                3,
                70.0,
                5.0,
                8,
            ),
            ExerciseSpec(
                ExerciseId("demo-leg-press"),
                "Leg Press",
                BodyPart.UPPER_LEGS,
                Muscle.QUADRICEPS,
                emptySet(),
                3,
                120.0,
                5.0,
                10,
            ),
            ExerciseSpec(
                ExerciseId("demo-calf-raise"),
                "Standing Calf Raise",
                BodyPart.LOWER_LEGS,
                Muscle.CALVES,
                emptySet(),
                3,
                60.0,
                5.0,
                12,
            ),
        )

    /** Contracts 18: "Mon/Wed/Fri Push/Pull/Legs". */
    val ROTATION: List<RotationSlot> =
        listOf(
            RotationSlot(DayOfWeek.MONDAY, "Push", PUSH),
            RotationSlot(DayOfWeek.WEDNESDAY, "Pull", PULL),
            RotationSlot(DayOfWeek.FRIDAY, "Legs", LEGS),
        )

    // -----------------------------------------------------------------
    // The deterministic shape of the block
    // -----------------------------------------------------------------

    private const val WEEKS = 12

    /** Contracts 18: "a visible deload week". Week 7 of 12. */
    private const val DELOAD_WEEK_INDEX = 6

    /**
     * Contracts 18: "deterministic missed sessions". (weekIndex, slot) pairs.
     * Slot 1 is the Wednesday Pull; slot 2 is the Friday Legs.
     */
    private val MISSED: Set<Pair<Int, Int>> = setOf(3 to 1, 7 to 2, 10 to 1)

    /**
     * Contracts 18: "a date override on a rest day when needed". Week 3's
     * Wednesday Pull is performed on the Saturday instead — moved, not added, so
     * the week still holds exactly three sessions.
     */
    private val DATE_OVERRIDES: Set<Pair<Int, Int>> = setOf(2 to 1)

    /**
     * Contracts 18: the "imported/mixed-scale" state. Two sessions arrived from
     * another app and keep the RPE scale they were entered on, even though they
     * fall in weeks that are otherwise on RIR.
     */
    private val IMPORTED: Set<Pair<Int, Int>> = setOf(5 to 1, 8 to 0)

    /** Contracts 18: the "partial" state — a session abandoned part-way. */
    private val ABORTED: Pair<Int, Int> = 5 to 0
    private const val ABORTED_COMPLETED_SETS = 6

    /** Contracts 18: "mixed early RPE and later RIR". */
    private const val RPE_THROUGH_WEEK = 3

    /** The deliberate lighter, higher-rep set that produces an e1RM record on its own. */
    private const val BACK_OFF_WEEK_INDEX = 7
    private const val BACK_OFF_DROP_KG = 5.0
    private const val BACK_OFF_REPS = 9

    /**
     * Contracts 18: "partial effort coverage". Applied on top of the never-rated
     * exercise so that coverage lands comfortably inside the required 70%-95%
     * band rather than at its ceiling.
     */
    private const val UNRATED_SPRINKLE = 22

    /**
     * Working-set effort on a normal week, cycled by position within the session.
     * Nine of the thirteen values are at or below [EffortRating.HARD_RIR], which
     * puts the hard-set proportion inside contracts 18's 30%-90% band.
     */
    private val NORMAL_RIR: List<Double> =
        listOf(1.0, 2.0, 3.0, 4.0, 1.5, 2.5, 3.0, 4.5, 2.0, 3.0, 5.0, 2.5, 3.5)

    /** Contracts 18: the deload must be visibly easier by more than one RIR. */
    private const val DELOAD_RIR = 5.5

    private const val SESSION_MINUTES = 55L
    private const val ABORTED_SESSION_MINUTES = 20L
    private const val SESSION_HOUR = 18

    // -----------------------------------------------------------------
    // Generation
    // -----------------------------------------------------------------

    /**
     * Generates the fixture. Calling this twice with the same seed returns equal
     * values; calling it with a different seed changes the generated values while
     * leaving every structural invariant intact.
     */
    fun generate(seed: Long = DEFAULT_SEED): DemoFixture {
        val raw = (0 until WEEKS).map { buildWeek(it) }
        val dropped = sprinkleUnratedSetIds(raw)
        val rated =
            raw.map { week ->
                // The effort lives on the result, so dropping a rating means copying
                // the result rather than the set.
                week.mapSets { set ->
                    if (set.setId in dropped) set.copy(result = set.result.copy(effort = null)) else set
                }
            }
        val withRecords = applyPersonalRecords(rated)

        return DemoFixture(
            seed = seed,
            anchorMonday = ANCHOR_MONDAY,
            weeks = withRecords,
            bodyWeight = buildBodyWeight(seed),
            targetWeightKg = TARGET_WEIGHT_KG,
            exercises = buildCatalogue(),
        )
    }

    /** Contracts 18: the fixture is built from the real domain definitions. */
    private fun buildCatalogue(): List<ExerciseDefinition> =
        ROTATION.flatMap { it.exercises }.map { spec ->
            ExerciseDefinition(
                exerciseId = spec.id,
                name = spec.name,
                bodyPart = spec.bodyPart,
                equipment = Equipment.BARBELL,
                targetMuscle = spec.targetMuscle,
                secondaryMuscles = spec.secondaryMuscles,
                source = ExerciseSource.BUILT_IN,
                defaultMode = SetMode.REPS,
                defaultBodyweight = false,
            )
        }

    private fun buildWeek(weekIndex: Int): DemoWeek {
        val monday = ANCHOR_MONDAY.plusWeeks(weekIndex.toLong())
        val isDeload = weekIndex == DELOAD_WEEK_INDEX
        return DemoWeek(
            index = weekIndex,
            monday = monday,
            isDeload = isDeload,
            sessions =
                ROTATION.mapIndexed { slot, rotation ->
                    buildSession(weekIndex, slot, rotation, monday, isDeload)
                },
        )
    }

    private fun buildSession(
        weekIndex: Int,
        slot: Int,
        rotation: RotationSlot,
        monday: LocalDate,
        isDeload: Boolean,
    ): DemoSession {
        val key = weekIndex to slot
        val isMissed = key in MISSED
        val isOverridden = key in DATE_OVERRIDES
        val isImported = key in IMPORTED
        val isAborted = key == ABORTED

        val scheduledDay = rotation.dayOfWeek
        val actualDay = if (isOverridden) DayOfWeek.SATURDAY else scheduledDay
        val date = monday.plusDays((actualDay.value - DayOfWeek.MONDAY.value).toLong())

        val startedAt =
            if (isMissed) {
                null
            } else {
                date.atTime(SESSION_HOUR, 0).toInstant(ZoneOffset.UTC)
            }
        val finishedAt =
            startedAt?.plusSeconds(
                if (isAborted) ABORTED_SESSION_MINUTES * 60L else SESSION_MINUTES * 60L,
            )

        // Contracts 18: "mixed early RPE and later RIR". An imported session keeps
        // whatever scale it arrived in, which is what makes the scale state mixed.
        val loggedScale =
            if (isImported || weekIndex <= RPE_THROUGH_WEEK) {
                EffortScalePreference.RPE
            } else {
                EffortScalePreference.RIR
            }

        val status =
            when {
                isMissed -> SessionStatus.CREATED
                isAborted -> SessionStatus.ABORTED
                else -> SessionStatus.COMPLETED
            }

        val completionLimit = if (isAborted) ABORTED_COMPLETED_SETS else Int.MAX_VALUE
        var completedSoFar = 0

        // The effort pattern is indexed by position within the *session*, not
        // within the exercise. Indexing per exercise would restart the pattern
        // for every exercise, so a three-set exercise would only ever see the
        // pattern's first three (all-hard) values and the fixture would report a
        // hard-set proportion near 92%. Session position also matches how a real
        // session feels: later sets drift further from failure.
        var positionInSession = 0

        val exercises =
            rotation.exercises.map { spec ->
                val targetLoad = workingLoad(spec, weekIndex)
                val sets =
                    (0 until spec.setCount).map { setIndex ->
                        val position = positionInSession++
                        val isCompleted = !isMissed && completedSoFar < completionLimit
                        if (isCompleted) completedSoFar++

                        val isBackOff =
                            weekIndex == BACK_OFF_WEEK_INDEX &&
                                spec.id == BENCH_PRESS &&
                                setIndex == spec.setCount - 1

                        val target =
                            SetTarget.Reps(
                                loadKg = MassKg(targetLoad),
                                repetitions = spec.workingReps,
                                targetRir = if (isDeload) DELOAD_RIR else 2.0,
                            )

                        val result =
                            if (isCompleted) {
                                SetResult.Reps(
                                    loadKg = MassKg(if (isBackOff) targetLoad - BACK_OFF_DROP_KG else targetLoad),
                                    repetitions = if (isBackOff) BACK_OFF_REPS else spec.workingReps,
                                    effort = effortFor(spec, position, isDeload),
                                    completed = true,
                                )
                            } else {
                                // Contracts 3.3: an unchecked set is distinct from a completed
                                // set with zero results, and it carries no effort rating.
                                SetResult.Reps(loadKg = null, repetitions = 0, effort = null, completed = false)
                            }

                        DemoLoggedSet(
                            setId = SetId("set-w$weekIndex-s$slot-${spec.id.value}-$setIndex"),
                            setIndex = setIndex,
                            target = target,
                            result = result,
                            completedAt = if (isCompleted) startedAt?.plusSeconds(setIndex * 240L) else null,
                            loggedScale = loggedScale,
                            isLoadPr = false,
                            isEstimatedOneRepMaxPr = false,
                        )
                    }

                DemoSessionExercise(
                    exerciseId = spec.id,
                    historicalName = spec.name,
                    bodyPart = spec.bodyPart,
                    targetMuscle = spec.targetMuscle,
                    secondaryMuscles = spec.secondaryMuscles,
                    sets = sets,
                )
            }

        return DemoSession(
            sessionId = SessionId("session-w$weekIndex-s$slot"),
            weekIndex = weekIndex,
            slot = slot,
            routineName = rotation.routineName,
            scheduledDayOfWeek = scheduledDay,
            dayOfWeek = actualDay,
            scheduledDate = monday.plusDays((scheduledDay.value - DayOfWeek.MONDAY.value).toLong()),
            startedAt = startedAt,
            finishedAt = finishedAt,
            status = status,
            wasPerformed = !isMissed,
            isDeload = isDeload,
            isDateOverride = isOverridden,
            origin = if (isImported) FixtureOrigin.IMPORTED else FixtureOrigin.NATIVE,
            loggedScale = loggedScale,
            exercises = exercises,
        )
    }

    private fun effortFor(
        spec: ExerciseSpec,
        positionInSession: Int,
        isDeload: Boolean,
    ): EffortRating? {
        if (spec.neverRated) return null
        val rir = if (isDeload) DELOAD_RIR else NORMAL_RIR[positionInSession % NORMAL_RIR.size]
        return EffortRating.fromRir(rir)
    }

    /**
     * Progressive loads: one increment per completed normal week, with the deload
     * week scaling the accumulated load back by the contract-7.3 factor.
     */
    private fun workingLoad(
        spec: ExerciseSpec,
        weekIndex: Int,
    ): Double {
        val normalWeeksBefore = (0 until weekIndex).count { it != DELOAD_WEEK_INDEX }
        val raw = spec.baseLoadKg + spec.incrementKg * normalWeeksBefore
        return if (weekIndex == DELOAD_WEEK_INDEX) {
            DeloadCalculator.deload(raw, spec.incrementKg)
        } else {
            raw
        }
    }

    // -----------------------------------------------------------------
    // Effort coverage: drop a deterministic sprinkle of ratings
    // -----------------------------------------------------------------

    /**
     * Picks the sets whose rating is dropped, evenly spaced across the candidate
     * list so the resulting coverage is a stable fraction of the history rather
     * than a value that drifts with the data.
     */
    private fun sprinkleUnratedSetIds(weeks: List<DemoWeek>): Set<SetId> {
        val candidates =
            weeks
                .flatMap { week -> week.sessions.flatMap { it.exercises }.flatMap { it.sets } }
                .filter { it.isCompleted && it.effort != null }
                .sortedBy { it.setId.value }

        if (candidates.isEmpty()) return emptySet()

        val dropCount = minOf(UNRATED_SPRINKLE, candidates.size)
        return (0 until dropCount)
            .map { candidates[it * candidates.size / dropCount].setId }
            .toSet()
    }

    // -----------------------------------------------------------------
    // Personal records, computed chronologically over the real history
    // -----------------------------------------------------------------

    /**
     * Contracts 9: absolute-load and estimated-1RM records are independent, so
     * each is tracked against its own running best. Because the estimate is
     * compared separately, a lighter set with more repetitions can earn an e1RM
     * record without earning a load record — the case
     * [BACK_OFF_WEEK_INDEX]'s back-off set is there to guarantee.
     */
    private fun applyPersonalRecords(weeks: List<DemoWeek>): List<DemoWeek> {
        val bestLoad = mutableMapOf<ExerciseId, Double?>()
        val bestEstimate = mutableMapOf<ExerciseId, Double?>()
        val updated = mutableMapOf<SessionId, DemoSession>()

        weeks
            .flatMap { it.sessions }
            .sortedBy { it.startedAt ?: Instant.MAX }
            .forEach { session ->
                updated[session.sessionId] =
                    session.copy(
                        exercises =
                            session.exercises.map { exercise ->
                                var load = bestLoad[exercise.exerciseId]
                                var estimate = bestEstimate[exercise.exerciseId]

                                val sets =
                                    exercise.sets.map { set ->
                                        if (!set.isCompleted) return@map set

                                        val setLoad = set.result.loadKg?.kilograms
                                        val setEstimate =
                                            setLoad?.let {
                                                OneRepMaxEstimator.estimate(it, set.result.repetitions)
                                            }

                                        val isLoadPr = setLoad != null && (load == null || setLoad > load)
                                        val isEstimatePr =
                                            setEstimate != null && (estimate == null || setEstimate > estimate)

                                        if (isLoadPr) load = setLoad
                                        if (isEstimatePr) estimate = setEstimate

                                        set.copy(
                                            isLoadPr = isLoadPr,
                                            isEstimatedOneRepMaxPr = isEstimatePr,
                                        )
                                    }

                                bestLoad[exercise.exerciseId] = load
                                bestEstimate[exercise.exerciseId] = estimate
                                exercise.copy(sets = sets)
                            },
                    )
            }

        return weeks.map { week ->
            week.copy(sessions = week.sessions.map { updated.getValue(it.sessionId) })
        }
    }

    // -----------------------------------------------------------------
    // Bodyweight
    // -----------------------------------------------------------------

    /**
     * Contracts 18: twice-weekly bodyweight trending 82.4 to 78.3 kg toward a
     * target of 77, with 24 points across 12 weeks — comfortably above the
     * contract's "at least 10 weekly points".
     *
     * The seed supplies the measurement noise, which is why two different seeds
     * produce different series. The endpoints are exact so the trend is
     * assertable, and the noise is small relative to the downward drift so the
     * series still trends down rather than wandering.
     */
    private fun buildBodyWeight(seed: Long): List<DemoBodyWeightEntry> {
        val random = Random(seed)
        val count = WEEKS * 2
        return (0 until count).map { index ->
            val weekIndex = index / 2
            val onMonday = index % 2 == 0
            val date =
                ANCHOR_MONDAY
                    .plusWeeks(weekIndex.toLong())
                    .plusDays(if (onMonday) 0L else 4L)

            val drift = (END_WEIGHT_KG - START_WEIGHT_KG) * index.toDouble() / (count - 1).toDouble()
            val isEndpoint = index == 0 || index == count - 1
            val noise = if (isEndpoint) 0.0 else (random.nextDouble() - 0.5) * 0.20

            DemoBodyWeightEntry(date = date, kilograms = roundToTwoDecimals(START_WEIGHT_KG + drift + noise))
        }
    }

    private fun roundToTwoDecimals(value: Double): Double = Math.round(value * 100.0) / 100.0
}

// ---------------------------------------------------------------------------
// Fixture-local types
// ---------------------------------------------------------------------------

/** A catalogue entry the generator knows how to train. */
data class ExerciseSpec(
    val id: ExerciseId,
    val name: String,
    val bodyPart: BodyPart,
    val targetMuscle: Muscle,
    val secondaryMuscles: Set<Muscle>,
    val setCount: Int,
    val baseLoadKg: Double,
    val incrementKg: Double,
    val workingReps: Int,
    /** Contracts 18: "one never-rated exercise". */
    val neverRated: Boolean = false,
)

/**
 * Contracts 18: how a session reached the device.
 *
 * An imported session keeps the effort scale it arrived in, which is what makes
 * the "imported/mixed-scale" analytics state representable.
 */
enum class FixtureOrigin { NATIVE, IMPORTED }

/** Contracts 18 / 12.2: one bodyweight measurement. */
data class DemoBodyWeightEntry(
    val date: LocalDate,
    val kilograms: Double,
)

/** One logged set with its provenance and record flags. */
data class DemoLoggedSet(
    val setId: SetId,
    val setIndex: Int,
    val target: SetTarget.Reps,
    val result: SetResult.Reps,
    val completedAt: Instant?,
    val loggedScale: EffortScalePreference,
    val isLoadPr: Boolean,
    val isEstimatedOneRepMaxPr: Boolean,
) {
    val isCompleted: Boolean get() = result.completed
    val effort: EffortRating? get() = result.effort

    /** Contracts 8: a hard set is RIR <= 3. */
    val isHard: Boolean get() = result.effort?.isHard == true
}

/** One exercise within a session, with its prescription and its logged sets. */
data class DemoSessionExercise(
    val exerciseId: ExerciseId,
    val historicalName: String,
    val bodyPart: BodyPart,
    val targetMuscle: Muscle,
    val secondaryMuscles: Set<Muscle>,
    val sets: List<DemoLoggedSet>,
) {
    /** Contracts 18: the "empty" state — prescribed but never performed. */
    val hasPrescriptionButNoCompletedSet: Boolean
        get() = sets.isNotEmpty() && sets.none { it.isCompleted }
}

/** One scheduled or performed session. */
data class DemoSession(
    val sessionId: SessionId,
    val weekIndex: Int,
    val slot: Int,
    val routineName: String,
    /** Contracts 18: the Mon/Wed/Fri slot the routine belongs to. */
    val scheduledDayOfWeek: DayOfWeek,
    /** The weekday it was actually performed on, which a date override changes. */
    val dayOfWeek: DayOfWeek,
    val scheduledDate: LocalDate,
    val startedAt: Instant?,
    val finishedAt: Instant?,
    val status: SessionStatus,
    val wasPerformed: Boolean,
    val isDeload: Boolean,
    val isDateOverride: Boolean,
    val origin: FixtureOrigin,
    val loggedScale: EffortScalePreference,
    val exercises: List<DemoSessionExercise>,
) {
    val completedSets: List<DemoLoggedSet>
        get() = exercises.flatMap { it.sets }.filter { it.isCompleted }

    /**
     * The instant this session sorts by. A missed session was never started, so
     * it sorts by the day it was scheduled for rather than jumping to the end of
     * the history.
     */
    val sortInstant: Instant
        get() = startedAt ?: scheduledDate.atStartOfDay(ZoneOffset.UTC).toInstant()
}

/** One calendar week of the block. */
data class DemoWeek(
    val index: Int,
    val monday: LocalDate,
    val isDeload: Boolean,
    val sessions: List<DemoSession>,
)

/** A half-open instant window, so the deload week can be filtered by timestamp. */
data class DemoInstantRange(
    val startInstant: Instant,
    val endInstantExclusive: Instant,
) {
    operator fun contains(instant: Instant): Boolean = instant >= startInstant && instant < endInstantExclusive
}

/**
 * The generated demo history.
 *
 * The derived members are the analytics surface the fixture exists to feed: the
 * contract-18 property tests read them directly, and [recordsFor] /
 * [oneRepMaxEntriesFor] project the same history into the shapes the progression
 * and one-rep-max engines consume, so the fixture drives the real engines rather
 * than a parallel copy of them.
 */
data class DemoFixture(
    val seed: Long,
    val anchorMonday: LocalDate,
    val weeks: List<DemoWeek>,
    val bodyWeight: List<DemoBodyWeightEntry>,
    val targetWeightKg: Double,
    val exercises: List<ExerciseDefinition>,
) {
    /**
     * Every session in the block, oldest first.
     *
     * Ordered by the instant the session actually happened rather than by its
     * scheduled slot: a date-overridden session is performed on a rest day, so
     * slot order and chronological order genuinely differ. History is
     * chronological (contracts 12.1), so this is the ordering the rest of the
     * fixture derives from.
     */
    val sessions: List<DemoSession> get() = weeks.flatMap { it.sessions }.sortedBy { it.sortInstant }

    val performedSessions: List<DemoSession> get() = sessions.filter { it.wasPerformed }

    val missedSessions: List<DemoSession> get() = sessions.filter { !it.wasPerformed }

    val completedSets: List<DemoLoggedSet>
        get() = sessions.flatMap { it.exercises }.flatMap { it.sets }.filter { it.isCompleted }

    val ratedSets: List<DemoLoggedSet> get() = completedSets.filter { it.effort != null }

    /** Contracts 18: "effort coverage 70%-95%". */
    val effortCoverage: Double
        get() = if (completedSets.isEmpty()) 0.0 else ratedSets.size.toDouble() / completedSets.size

    /** Contracts 18: "hard-set proportion 30%-90%". */
    val hardSetProportion: Double
        get() = if (ratedSets.isEmpty()) 0.0 else ratedSets.count { it.isHard }.toDouble() / ratedSets.size

    /** Contracts 18: the single visible deload week. */
    val deloadWeek: DemoWeek get() = weeks.first { it.isDeload }

    val deloadWeekRange: DemoInstantRange
        get() {
            val start = deloadWeek.monday.atStartOfDay(ZoneOffset.UTC).toInstant()
            return DemoInstantRange(start, start.plusSeconds(7L * 24L * 60L * 60L))
        }

    /**
     * Contracts 18: "one never-rated exercise" — a *reps* exercise that was
     * trained but never rated.
     *
     * Scoped to reps work deliberately: contracts 3.3 permits an effort rating
     * only on a reps set, so a timed or cardio exercise can never carry one and
     * counting those would make the property meaningless.
     *
     * That scoping is enforced by the *type* rather than by a filter here:
     * [DemoLoggedSet.target] is a `SetTarget.Reps`, so a timed or cardio target
     * cannot be constructed into the fixture in the first place. An earlier
     * version filtered on `set.target is SetTarget.Reps`, which the compiler
     * correctly flagged as always true — the check was dead code, and the
     * guarantee it appeared to provide came from the type all along.
     */
    val neverRatedExercises: List<ExerciseId>
        get() =
            sessions
                .flatMap { it.exercises }
                .groupBy { it.exerciseId }
                .filter { (_, exercises) ->
                    val completed = exercises.flatMap { it.sets }.filter { it.isCompleted }
                    completed.isNotEmpty() && completed.none { it.effort != null }
                }.keys
                .sortedBy { it.value }

    /** Mean RIR across the deload week's rated sets. */
    val deloadMeanRir: Double get() = meanRir { it.isDeload }

    /** Mean RIR across every other week's rated sets. */
    val normalMeanRir: Double get() = meanRir { !it.isDeload }

    /** Contracts 18: "at least 10 weekly points". */
    val bodyWeightWeeks: List<LocalDate>
        get() =
            bodyWeight
                .map { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                .distinct()

    fun completedSetsFor(exerciseId: ExerciseId): List<DemoLoggedSet> =
        sessions
            .flatMap { it.exercises }
            .filter { it.exerciseId == exerciseId }
            .flatMap { it.sets }
            .filter { it.isCompleted }

    /**
     * Contracts 18: "hard and easy muscle groups". Every trained muscle appears,
     * including those with zero hard sets, so the easy end of the range is
     * observable rather than absent from the map.
     */
    fun hardSetCountByMuscle(): Map<Muscle, Int> {
        val counts = linkedMapOf<Muscle, Int>()
        sessions.forEach { session ->
            session.exercises.forEach { exercise ->
                if (exercise.sets.none { it.isCompleted }) return@forEach
                val hard = exercise.sets.count { it.isCompleted && it.isHard }
                counts[exercise.targetMuscle] = (counts[exercise.targetMuscle] ?: 0) + hard
            }
        }
        return counts
    }

    /**
     * Contracts 7.2: projects this history into the flat, storage-agnostic shape
     * the progression engine consumes, so the fixture exercises the real engine.
     */
    fun recordsFor(exerciseId: ExerciseId): List<ExerciseSessionRecord> =
        performedSessions
            .mapNotNull { session ->
                val exercise =
                    session.exercises.firstOrNull { it.exerciseId == exerciseId }
                        ?: return@mapNotNull null
                val completed = exercise.sets.filter { it.isCompleted }
                if (completed.isEmpty()) return@mapNotNull null

                ExerciseSessionRecord(
                    sessionId = session.sessionId.value,
                    at = session.startedAt ?: return@mapNotNull null,
                    mode = SetMode.REPS,
                    bodyPart = exercise.bodyPart,
                    prescribedSetCount = exercise.sets.size,
                    targetReps =
                        exercise.sets
                            .first()
                            .target.repetitions,
                    targetSeconds = null,
                    targetLoadKg =
                        exercise.sets
                            .first()
                            .target.loadKg
                            ?.kilograms,
                    completedReps = completed.map { it.result.repetitions },
                )
            }.sortedBy { it.at }

    /** Contracts 9: projects this history into one-rep-max estimation entries. */
    fun oneRepMaxEntriesFor(exerciseId: ExerciseId): List<OneRepMaxEstimator.Entry> =
        completedSetsFor(exerciseId).mapNotNull { set ->
            val load = set.result.loadKg?.kilograms ?: return@mapNotNull null
            val at = set.completedAt ?: return@mapNotNull null
            OneRepMaxEstimator.Entry(loadKg = load, repetitions = set.result.repetitions, at = at)
        }

    /**
     * Contracts 12.3: projects this history into the shape the muscle-balance
     * calculator consumes, so the fixture's "hard and easy muscle groups"
     * (contracts 18) are observable through the real analytics rather than
     * through a fixture-only count.
     */
    fun muscleSetEntries(): List<MuscleSetEntry> =
        sessions
            .flatMap { it.exercises }
            .filter { exercise -> exercise.sets.any { it.isCompleted } }
            .map { exercise ->
                MuscleSetEntry(
                    targetMuscle = exercise.targetMuscle,
                    secondaryMuscles = exercise.secondaryMuscles,
                    bodyPart = exercise.bodyPart,
                    setCount = exercise.sets.count { it.isCompleted },
                    hardSetCount = exercise.sets.count { it.isCompleted && it.isHard },
                )
            }

    private fun meanRir(inWeek: (DemoWeek) -> Boolean): Double {
        val ratings =
            weeks
                .filter(inWeek)
                .flatMap { week -> week.sessions.flatMap { it.exercises }.flatMap { it.sets } }
                .filter { it.isCompleted }
                .mapNotNull { it.effort }

        return if (ratings.isEmpty()) 0.0 else ratings.map { it.rir }.average()
    }
}

private fun DemoWeek.mapSets(transform: (DemoLoggedSet) -> DemoLoggedSet): DemoWeek =
    copy(
        sessions =
            sessions.map { session ->
                session.copy(
                    exercises =
                        session.exercises.map { exercise ->
                            exercise.copy(sets = exercise.sets.map(transform))
                        },
                )
            },
    )
