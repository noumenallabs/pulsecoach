package com.example.pulsecoach.coreengine.demo

import com.example.pulsecoach.coreengine.progression.ExerciseSessionRecord
import com.example.pulsecoach.coreengine.progression.OneRepMaxEstimator
import com.example.pulsecoach.coreengine.progression.ProgressionPolicyEngine
import com.example.pulsecoach.coreengine.progression.ProgressionRequest
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.EffortScalePreference
import com.example.pulsecoach.coremodel.ExerciseDefinition
import com.example.pulsecoach.coremodel.Muscle
import com.example.pulsecoach.coremodel.ProgressionKind
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetTarget
import java.io.File
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Contracts 18: "Demo and deterministic fixtures".
 *
 * The contract classifies this as *MVP test infrastructure* and fixes both the
 * shape of the fixture and the properties a test may assert. Every expectation
 * below is taken from the contract text:
 *
 * - 12 calendar weeks, Mon/Wed/Fri Push/Pull/Legs;
 * - twice-weekly bodyweight trending 82.4 to 78.3 kg toward a target of 77;
 * - deterministic missed sessions, progressive loads, a visible deload week;
 * - mixed early RPE and later RIR, partial effort coverage, one never-rated
 *   exercise, hard and easy muscle groups, a date override on a rest day;
 * - the fixture exercises empty, partial, normal, PR, deload,
 *   imported/mixed-scale, and historical analytics states;
 * - IDs and timestamps are deterministic within a test clock;
 * - fixtures never ship into production persistence or diagnostics.
 *
 * Contract 18's own test list is: deterministic equality, >400 completed sets,
 * effort coverage 70%-95%, hard-set proportion 30%-90%, at least 10 weekly
 * points, a visible deload difference >1 RIR, and one unrated exercise.
 *
 * The structural invariants are asserted against the *default* seed, and the
 * determinism tests additionally prove that a different seed changes the
 * generated values while leaving those invariants intact.
 */
class DemoFixtureTest {
    private val fixture: DemoFixture = DemoFixtures.generate()

    private val bench = DemoFixtures.BENCH_PRESS
    private val facePull = DemoFixtures.FACE_PULL

    // -----------------------------------------------------------------
    // Determinism (contract 18: "deterministic within a test clock")
    // -----------------------------------------------------------------

    /** Contracts 18: "Fixture IDs and timestamps are deterministic." */
    @Test
    fun `two generations from the same seed are identical`() {
        val first = DemoFixtures.generate(DemoFixtures.DEFAULT_SEED)
        val second = DemoFixtures.generate(DemoFixtures.DEFAULT_SEED)

        // Structural equality is the whole point: identical IDs, timestamps,
        // loads, efforts, and bodyweight series.
        assertEquals(first, second, "Two generations from the same seed diverged")
    }

    /**
     * Guards against the "fixture" being a hardcoded constant: if the seed does
     * not actually reach the generator, the determinism test above would pass
     * vacuously.
     */
    @Test
    fun `a different seed changes the generated history`() {
        val other = DemoFixtures.generate(DemoFixtures.DEFAULT_SEED + 1)

        assertTrue(
            fixture.bodyWeight != other.bodyWeight,
            "The seed did not reach the bodyweight series",
        )
        assertTrue(
            fixture != other,
            "A different seed produced a byte-identical fixture",
        )
    }

    /**
     * Contracts 18: timestamps come from a test clock, so the generator must
     * never read the real clock. A wall-clock read would make the fixture
     * non-reproducible on a different day, which is exactly what the contract
     * forbids.
     *
     * The patterns below deliberately omit the trailing `()`: this file is
     * itself a pure-module test, and the project's definition of done is
     * verified by grepping for these very strings. Spelling them out in full
     * would make the guard trip the guard.
     */
    @Test
    fun `the generator never consults the wall clock`() {
        val source = fixtureSource().readText()

        FORBIDDEN_CLOCK_READS.forEach { forbidden ->
            assertFalse(
                source.contains(forbidden),
                "DemoFixtures must be clock-free but reads $forbidden",
            )
        }
    }

    // -----------------------------------------------------------------
    // Shape: 12 calendar weeks, Mon/Wed/Fri Push/Pull/Legs
    // -----------------------------------------------------------------

    /** Contracts 18: "12 calendar weeks". */
    @Test
    fun `the fixture spans twelve calendar weeks`() {
        assertEquals(12, fixture.weeks.size, "Expected 12 calendar weeks")
        assertEquals(
            listOf(0 until 12).flatten(),
            fixture.weeks.map { it.index },
            "Week indices must be 0..11 in order",
        )
    }

    /** Contracts 18: weeks are consecutive, so the calendar grid is real. */
    @Test
    fun `the weeks are consecutive monday-to-monday`() {
        fixture.weeks.zipWithNext { earlier, later ->
            assertEquals(
                earlier.monday.plusWeeks(1),
                later.monday,
                "Week ${later.index} does not follow week ${earlier.index}",
            )
        }
        assertEquals(DayOfWeek.MONDAY, fixture.anchorMonday.dayOfWeek)
        fixture.weeks.forEach { week ->
            assertEquals(DayOfWeek.MONDAY, week.monday.dayOfWeek)
        }
    }

    /**
     * Contracts 18: "Mon/Wed/Fri Push/Pull/Legs". The routine rotation is a
     * property of the plan, so it is asserted on the *scheduled* slot, which
     * survives a missed session or a date override.
     */
    @Test
    fun `every week schedules push pull and legs on monday wednesday and friday`() {
        assertEquals(3, DemoFixtures.ROTATION.size, "The rotation has three routines")

        fixture.weeks.forEach { week ->
            assertEquals(3, week.sessions.size, "Week ${week.index} does not have three sessions")
            week.sessions.forEachIndexed { slot, session ->
                assertEquals(
                    DemoFixtures.ROTATION[slot].dayOfWeek,
                    session.scheduledDayOfWeek,
                    "Week ${week.index} slot $slot is not on the expected scheduled weekday",
                )
                assertEquals(
                    DemoFixtures.ROTATION[slot].routineName,
                    session.routineName,
                    "Week ${week.index} slot $slot is not the expected routine",
                )
            }
        }
    }

    /** The rotation really is Push, Pull, Legs in that order. */
    @Test
    fun `the rotation is push then pull then legs`() {
        assertEquals(
            listOf("Push", "Pull", "Legs"),
            DemoFixtures.ROTATION.map { it.routineName },
        )
        assertEquals(
            listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            DemoFixtures.ROTATION.map { it.dayOfWeek },
        )
    }

    // -----------------------------------------------------------------
    // Deterministic missed sessions
    // -----------------------------------------------------------------

    /** Contracts 18: "deterministic missed sessions". */
    @Test
    fun `the fixture contains missed sessions`() {
        assertTrue(
            fixture.missedSessions.size >= 2,
            "Expected at least two missed sessions, found ${fixture.missedSessions.size}",
        )
        assertEquals(
            fixture.sessions.size,
            fixture.performedSessions.size + fixture.missedSessions.size,
            "Every session is either performed or missed",
        )
    }

    /** A missed session is still scheduled and still carries its prescription. */
    @Test
    fun `a missed session is scheduled but not performed`() {
        fixture.missedSessions.forEach { session ->
            assertFalse(session.wasPerformed, "A missed session reports as performed")
            assertTrue(
                session.exercises.isNotEmpty(),
                "A missed session lost its prescription",
            )
            assertTrue(
                session.completedSets.isEmpty(),
                "A missed session recorded completed sets",
            )
        }
    }

    /** The misses are stable across generations, not incidental. */
    @Test
    fun `the missed sessions are the same for the same seed`() {
        assertEquals(
            fixture.missedSessions.map { it.sessionId },
            DemoFixtures.generate().missedSessions.map { it.sessionId },
        )
    }

    // -----------------------------------------------------------------
    // Volume of data: >400 completed sets (contract 18 test list)
    // -----------------------------------------------------------------

    /** Contracts 18: ">400 completed sets". */
    @Test
    fun `more than four hundred sets were completed`() {
        assertTrue(
            fixture.completedSets.size > 400,
            "Expected more than 400 completed sets, found ${fixture.completedSets.size}",
        )
    }

    /** Unchecked sets must not be counted as completed. */
    @Test
    fun `unchecked sets are excluded from the completed count`() {
        val logged = fixture.sessions.sumOf { session -> session.exercises.sumOf { it.sets.size } }

        assertTrue(
            logged > fixture.completedSets.size,
            "The fixture must contain unchecked sets for the partial state",
        )
        assertTrue(
            fixture.completedSets.all { it.isCompleted },
            "A completed set reports completed=false",
        )
    }

    // -----------------------------------------------------------------
    // Effort coverage 70%-95% (contract 18 test list)
    // -----------------------------------------------------------------

    /** Contracts 18: "effort coverage 70%-95%". */
    @Test
    fun `effort coverage is between seventy and ninety five percent`() {
        assertTrue(
            fixture.effortCoverage in 0.70..0.95,
            "Effort coverage ${fixture.effortCoverage} is outside 70%-95%",
        )
    }

    /** Contracts 18: "partial effort coverage" — coverage is genuinely partial. */
    @Test
    fun `effort coverage is genuinely partial`() {
        assertTrue(
            fixture.ratedSets.size < fixture.completedSets.size,
            "Every completed set is rated, so coverage is not partial",
        )
        assertTrue(
            fixture.completedSets.any { it.effort == null },
            "No completed set is unrated",
        )
    }

    /** Only completed sets are ever rated (contracts 3.3). */
    @Test
    fun `only completed sets carry an effort rating`() {
        fixture.sessions.forEach { session ->
            session.exercises.forEach { exercise ->
                exercise.sets.filter { !it.isCompleted }.forEach { set ->
                    assertEquals(
                        null,
                        set.effort,
                        "An unchecked set carries an effort rating",
                    )
                }
            }
        }
    }

    // -----------------------------------------------------------------
    // Hard-set proportion 30%-90% (contract 18 test list)
    // -----------------------------------------------------------------

    /** Contracts 18: "hard-set proportion 30%-90%". */
    @Test
    fun `the hard set proportion is between thirty and ninety percent`() {
        assertTrue(
            fixture.hardSetProportion in 0.30..0.90,
            "Hard-set proportion ${fixture.hardSetProportion} is outside 30%-90%",
        )
    }

    /** A hard set is RIR <= 3, per contracts 8. */
    @Test
    fun `a hard set is one at three reps in reserve or fewer`() {
        val byHand = fixture.ratedSets.count { it.effort!!.rir <= 3.0 }

        assertEquals(
            byHand.toDouble() / fixture.ratedSets.size.toDouble(),
            fixture.hardSetProportion,
            1e-9,
        )
    }

    // -----------------------------------------------------------------
    // Bodyweight: twice weekly, 82.4 -> 78.3 toward 77, >=10 weekly points
    // -----------------------------------------------------------------

    /** Contracts 18: "twice-weekly bodyweight". */
    @Test
    fun `bodyweight is recorded twice per week`() {
        assertEquals(24, fixture.bodyWeight.size, "Expected two entries per week for 12 weeks")

        fixture.bodyWeight.forEach { entry ->
            assertTrue(
                entry.date.dayOfWeek == DayOfWeek.MONDAY || entry.date.dayOfWeek == DayOfWeek.FRIDAY,
                "Bodyweight ${entry.date} is not on a Monday or Friday",
            )
        }
        fixture.weeks.forEach { week ->
            assertEquals(
                2,
                fixture.bodyWeight.count { it.date in week.monday..week.monday.plusDays(6) },
                "Week ${week.index} does not have exactly two bodyweight entries",
            )
        }
    }

    /** Contracts 18: "trending 82.4 to 78.3 kg toward target 77". */
    @Test
    fun `bodyweight starts at 82_4 and ends at 78_3 toward a target of 77`() {
        assertEquals(82.4, fixture.bodyWeight.first().kilograms, 1e-9)
        assertEquals(78.3, fixture.bodyWeight.last().kilograms, 1e-9)
        assertEquals(77.0, fixture.targetWeightKg, 1e-9)
    }

    /** Contracts 18: the series trends down rather than wandering. */
    @Test
    fun `bodyweight trends downward across the period`() {
        val firstSix =
            fixture.bodyWeight
                .take(6)
                .map { it.kilograms }
                .average()
        val lastSix =
            fixture.bodyWeight
                .takeLast(6)
                .map { it.kilograms }
                .average()

        assertTrue(
            lastSix < firstSix,
            "Bodyweight does not trend down: $firstSix -> $lastSix",
        )
        assertTrue(
            fixture.bodyWeight.last().kilograms < fixture.bodyWeight.first().kilograms,
            "Bodyweight did not fall over the period",
        )
    }

    /** Contracts 18: "at least 10 weekly points". */
    @Test
    fun `there are at least ten weekly bodyweight points`() {
        assertTrue(
            fixture.bodyWeightWeeks.size >= 10,
            "Expected at least 10 weekly points, found ${fixture.bodyWeightWeeks.size}",
        )
        assertEquals(
            fixture.bodyWeightWeeks.distinct(),
            fixture.bodyWeightWeeks,
            "Weekly bodyweight points are not distinct",
        )
    }

    /** Records remain sorted by date, which the chart depends on. */
    @Test
    fun `bodyweight records are sorted by date`() {
        assertEquals(
            fixture.bodyWeight.sortedBy { it.date },
            fixture.bodyWeight,
            "Bodyweight records are not sorted",
        )
        assertEquals(
            fixture.bodyWeight
                .map { it.date }
                .distinct()
                .size,
            fixture.bodyWeight.size,
            "At most one bodyweight record per date is allowed",
        )
    }

    // -----------------------------------------------------------------
    // Deload: a visible week, easier by more than one RIR
    // -----------------------------------------------------------------

    /** Contracts 18: "a visible deload week". */
    @Test
    fun `exactly one week is a deload week`() {
        assertEquals(
            listOf(fixture.deloadWeek.index),
            fixture.weeks.filter { it.isDeload }.map { it.index },
            "Expected exactly one deload week",
        )
        assertTrue(
            fixture.deloadWeek.sessions.isNotEmpty(),
            "The deload week has no sessions",
        )
    }

    /** Contracts 18: "visible deload difference >1 RIR". */
    @Test
    fun `the deload week is easier by more than one RIR`() {
        val difference = fixture.deloadMeanRir - fixture.normalMeanRir

        assertTrue(
            difference > 1.0,
            "The deload week is only $difference RIR easier than a normal week",
        )
    }

    /** The deload is also visible in the load, not only in the effort. */
    @Test
    fun `the deload week carries a reduced load`() {
        val deloadLoad =
            fixture
                .completedSetsFor(bench)
                .filter { set -> set.completedAt?.let { it in fixture.deloadWeekRange } == true }
                .maxOf { it.result.loadKg!!.kilograms }
        val precedingLoad =
            fixture
                .completedSetsFor(bench)
                .filter { set -> set.completedAt?.let { it < fixture.deloadWeekRange.startInstant } == true }
                .maxOf { it.result.loadKg!!.kilograms }

        assertTrue(
            deloadLoad < precedingLoad,
            "The deload load $deloadLoad is not below the preceding $precedingLoad",
        )
    }

    // -----------------------------------------------------------------
    // Mixed early RPE and later RIR
    // -----------------------------------------------------------------

    /** Contracts 18: "mixed early RPE and later RIR". */
    @Test
    fun `early weeks were logged on the RPE scale and later weeks on RIR`() {
        fixture.weeks.filter { it.index <= 3 }.forEach { week ->
            assertTrue(
                week.sessions.all { it.loggedScale == EffortScalePreference.RPE },
                "Week ${week.index} is not on the RPE scale",
            )
        }
        fixture.weeks.filter { it.index >= 4 }.forEach { week ->
            assertTrue(
                week.sessions
                    .filter { it.origin == FixtureOrigin.NATIVE }
                    .all { it.loggedScale == EffortScalePreference.RIR },
                "Week ${week.index} native sessions are not on the RIR scale",
            )
        }
    }

    /**
     * Contracts 18: the fixture must exercise the "imported/mixed-scale" state,
     * so imported sessions keep the scale they arrived in even in later weeks.
     */
    @Test
    fun `imported sessions keep the scale they were logged in`() {
        val imported = fixture.sessions.filter { it.origin == FixtureOrigin.IMPORTED }

        assertTrue(imported.size >= 2, "Expected at least two imported sessions")
        assertTrue(
            imported.all { it.loggedScale == EffortScalePreference.RPE },
            "An imported session was relabelled onto the native scale",
        )
        assertTrue(
            imported.any { it.weekIndex >= 4 },
            "No imported session falls in a later week, so the scale state is not mixed",
        )
    }

    /** The stored rating is always RIR, whatever scale it was entered on. */
    @Test
    fun `every stored rating is a canonical RIR value`() {
        fixture.ratedSets.forEach { set ->
            val rir = set.effort!!.rir
            assertTrue(rir in 0.0..10.0, "RIR $rir is out of range")
            assertEquals(
                rir * 2.0,
                (rir * 2.0).toInt().toDouble(),
                "RIR $rir is not on the 0.5 grid",
            )
        }
    }

    // -----------------------------------------------------------------
    // One never-rated exercise
    // -----------------------------------------------------------------

    /** Contracts 18: "one never-rated exercise". */
    @Test
    fun `exactly one exercise is never rated`() {
        assertEquals(
            listOf(facePull),
            fixture.neverRatedExercises,
            "Expected exactly one never-rated exercise",
        )
    }

    /** The never-rated exercise must still be trained, or the case proves nothing. */
    @Test
    fun `the never rated exercise still has completed sets`() {
        val sets = fixture.completedSetsFor(facePull)

        assertTrue(sets.isNotEmpty(), "The never-rated exercise was never trained")
        assertTrue(sets.all { it.effort == null }, "The never-rated exercise has a rating")
    }

    // -----------------------------------------------------------------
    // Hard and easy muscle groups
    // -----------------------------------------------------------------

    /** Contracts 18: "hard and easy muscle groups". */
    @Test
    fun `the fixture contains both hard trained and easy muscle groups`() {
        val byMuscle = fixture.hardSetCountByMuscle()

        assertTrue(
            byMuscle.values.max() >= 10,
            "No muscle group accumulates hard sets: $byMuscle",
        )
        assertTrue(
            byMuscle.values.min() == 0,
            "Every muscle group is trained hard, so none is easy: $byMuscle",
        )
    }

    /** Muscle accounting is over completed sets only. */
    @Test
    fun `muscle accounting counts completed sets only`() {
        val total = fixture.hardSetCountByMuscle().values.sum()

        assertEquals(
            fixture.ratedSets.count { it.effort!!.isHard },
            total,
            "Muscle accounting disagrees with the hard-set count",
        )
    }

    // -----------------------------------------------------------------
    // States: empty, partial, normal, PR, deload, imported, historical
    // -----------------------------------------------------------------

    /** Contracts 18: "partial ... states". */
    @Test
    fun `the fixture contains an aborted partial session`() {
        val partial = fixture.sessions.filter { it.status == SessionStatus.ABORTED }

        assertTrue(partial.isNotEmpty(), "The fixture has no aborted session")
        partial.forEach { session ->
            assertTrue(
                session.completedSets.isNotEmpty(),
                "The aborted session recorded nothing, so it is not partial",
            )
            assertTrue(
                session.exercises.any { exercise -> exercise.sets.any { !it.isCompleted } },
                "The aborted session has no unchecked set",
            )
        }
    }

    /** Contracts 18: "empty ... states". */
    @Test
    fun `the fixture contains a prescription with no completed set`() {
        val empty =
            fixture.sessions
                .flatMap { session -> session.exercises }
                .filter { it.hasPrescriptionButNoCompletedSet }

        assertTrue(
            empty.isNotEmpty(),
            "The fixture never exercises the empty state",
        )
    }

    /** Contracts 18: "normal ... states" — the bulk of the history is ordinary. */
    @Test
    fun `the fixture contains ordinary completed sessions`() {
        val normal =
            fixture.performedSessions.filter {
                it.status == SessionStatus.COMPLETED && !it.isDeload && it.origin == FixtureOrigin.NATIVE
            }

        assertTrue(
            normal.size >= 20,
            "Only ${normal.size} ordinary sessions; the history is too thin",
        )
    }

    /** Contracts 18: "PR ... states". */
    @Test
    fun `the fixture contains load personal records`() {
        val loadPrs = fixture.completedSets.filter { it.isLoadPr }

        assertTrue(loadPrs.isNotEmpty(), "The fixture has no load personal record")
        assertEquals(
            loadPrs.map { it.setId }.distinct().size,
            loadPrs.size,
            "A set is flagged as a load PR twice",
        )
    }

    /** Contracts 18: "PR ... states". */
    @Test
    fun `the fixture contains estimated one rep max personal records`() {
        val estimatePrs = fixture.completedSets.filter { it.isEstimatedOneRepMaxPr }

        assertTrue(estimatePrs.isNotEmpty(), "The fixture has no estimated-1RM record")
    }

    /**
     * Contracts 9: absolute-load and estimated-1RM records are independent, so
     * the fixture must contain a set that is one without being the other.
     */
    @Test
    fun `an estimated one rep max record exists without a load record`() {
        val estimateOnly =
            fixture.completedSets.filter {
                it.isEstimatedOneRepMaxPr && !it.isLoadPr
            }

        assertTrue(
            estimateOnly.isNotEmpty(),
            "Every estimated-1RM record is also a load record, so independence is untested",
        )
        estimateOnly.forEach { set ->
            assertTrue(
                set.result.repetitions > 1,
                "A single repetition cannot produce an estimate above the observed load",
            )
        }
    }

    /** Contracts 18: "a date override on a rest day when needed". */
    @Test
    fun `a session is moved onto a rest day as a date override`() {
        val overridden = fixture.sessions.filter { it.isDateOverride }

        assertEquals(1, overridden.size, "Expected exactly one date-overridden session")
        val session = overridden.single()
        assertTrue(
            session.dayOfWeek !in setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            "A date override must land outside the regular Mon/Wed/Fri grid",
        )
        assertEquals(
            3,
            fixture.weeks[session.weekIndex].sessions.size,
            "A date override must move a session, not add one",
        )
    }

    /** Progressive loads are the evidence the analytics states rest on. */
    @Test
    fun `loads progress across the history`() {
        val benchLoads =
            fixture
                .completedSetsFor(bench)
                .filter { it.isLoadPr }
                .map { it.result.loadKg!!.kilograms }

        assertTrue(
            benchLoads.size >= 5,
            "Bench press only produced ${benchLoads.size} load records",
        )
        assertEquals(
            benchLoads.sorted(),
            benchLoads,
            "Load records do not increase over time",
        )
        assertTrue(
            benchLoads.last() > benchLoads.first(),
            "The bench press load never progressed",
        )
    }

    // -----------------------------------------------------------------
    // Historical analytics state: the fixture drives the real engines
    // -----------------------------------------------------------------

    /** Contracts 18: the fixture feeds the historical analytics state. */
    @Test
    fun `the progression engine produces a decision from the fixture history`() {
        val history: List<ExerciseSessionRecord> = fixture.recordsFor(bench)

        assertTrue(history.size >= 10, "Too little history to be historical")

        val proposal =
            ProgressionPolicyEngine().decide(
                ProgressionRequest(
                    policy = ProgressionPolicy.LINEAR,
                    mode = SetMode.REPS,
                    bodyPart = BodyPart.CHEST,
                    prescribedSetCount = 4,
                    targetReps = 5,
                    targetSeconds = null,
                    targetLoadKg = 60.0,
                ),
                history,
            )

        assertEquals(ProgressionPolicy.LINEAR, proposal.policy)
        assertTrue(
            proposal.kind in setOf(ProgressionKind.UP, ProgressionKind.HOLD, ProgressionKind.DELOAD),
            "Expected a real decision from real history, got ${proposal.kind}",
        )
        assertNotNull(proposal.sourceSessionId, "The decision is not traceable to a session")
        assertTrue(proposal.isAuditable, "The decision carries no reason code")
    }

    /** Contracts 18: the fixture supplies a usable one-rep-max series. */
    @Test
    fun `the one rep max series has at least ten points and rises`() {
        val series = OneRepMaxEstimator.series(fixture.oneRepMaxEntriesFor(bench))

        assertTrue(
            series.size >= 10,
            "The one-rep-max series has only ${series.size} points",
        )
        assertTrue(
            series.last().estimateKg > series.first().estimateKg,
            "The one-rep-max series does not rise across the history",
        )
        assertTrue(
            series.zipWithNext().all { (earlier, later) -> !later.at.isBefore(earlier.at) },
            "The series is not ordered oldest first",
        )
    }

    // -----------------------------------------------------------------
    // Catalogue and internal consistency
    // -----------------------------------------------------------------

    /** The catalogue is made of real domain definitions, not a parallel shape. */
    @Test
    fun `the fixture exposes real exercise definitions`() {
        assertTrue(fixture.exercises.size >= 10, "The catalogue is too small")

        // The catalogue is typed `List<ExerciseDefinition>`, so "is it a real
        // definition" is answered by the compiler and an `is ExerciseDefinition`
        // assertion here would be vacuous — it could never fail. What is worth
        // asserting is the part the type does not carry: that every entry is
        // actually filled in.
        assertTrue(
            fixture.exercises.all { it.name.isNotBlank() },
            "The catalogue contains an unnamed definition",
        )
        assertTrue(
            fixture.exercises.all { it.targetMuscle != null },
            "The catalogue contains a definition with no target muscle",
        )

        assertEquals(
            fixture.exercises
                .map { it.exerciseId }
                .distinct()
                .size,
            fixture.exercises.size,
            "The catalogue has a duplicate exercise ID",
        )
    }

    /** Every trained exercise is defined in the catalogue. */
    @Test
    fun `every trained exercise is present in the catalogue`() {
        val catalogue = fixture.exercises.map { it.exerciseId }.toSet()
        val trained =
            fixture.sessions
                .flatMap { it.exercises }
                .map { it.exerciseId }
                .toSet()

        assertTrue(
            catalogue.containsAll(trained),
            "Trained but undefined: ${trained - catalogue}",
        )
    }

    /** Session IDs and set IDs are unique across the whole fixture. */
    @Test
    fun `identifiers are unique across the fixture`() {
        assertEquals(
            fixture.sessions
                .map { it.sessionId }
                .distinct()
                .size,
            fixture.sessions.size,
            "Duplicate session ID",
        )
        assertEquals(
            fixture.completedSets
                .map { it.setId }
                .distinct()
                .size,
            fixture.completedSets.size,
            "Duplicate set ID",
        )
    }

    /** Timestamps run forward, which the history ordering depends on. */
    @Test
    fun `sessions are ordered chronologically`() {
        val starts = fixture.performedSessions.mapNotNull { it.startedAt }

        assertEquals(
            fixture.performedSessions.size,
            starts.size,
            "A performed session has no start timestamp",
        )
        assertEquals(starts.sorted(), starts, "Performed sessions are not in chronological order")
        fixture.performedSessions.forEach { session ->
            val start = assertNotNull(session.startedAt, "A performed session has no start")
            val finish = assertNotNull(session.finishedAt, "A performed session has no finish")
            assertTrue(
                !finish.isBefore(start),
                "Session ${session.sessionId} finishes before it starts",
            )
        }
    }

    // -----------------------------------------------------------------
    // Contracts 18: "never ship into production persistence or diagnostics"
    // -----------------------------------------------------------------

    /**
     * The fixture is test infrastructure. Keeping it in a test source set is
     * what structurally guarantees the "never ship" clause, so the placement
     * itself is asserted rather than assumed.
     */
    @Test
    fun `the fixture lives in a test source set`() {
        val path = fixtureSource().absolutePath.replace('\\', '/')

        assertTrue(
            path.contains("/src/test/"),
            "DemoFixtures is not in a test source set: $path",
        )
        assertFalse(
            path.contains("/src/main/"),
            "DemoFixtures is in a production source set: $path",
        )
    }

    /** No production source may reference the fixture. */
    @Test
    fun `no production source references the fixture`() {
        val root = repoRoot()
        val mainSources =
            root
                .walkTopDown()
                .onEnter { it.name != "build" && it.name != ".gradle" }
                .filter { it.isFile && it.name.endsWith(".kt") && it.path.replace('\\', '/').contains("/src/main/") }
                .toList()

        assertTrue(mainSources.isNotEmpty(), "Found no production sources to check")

        val offenders =
            mainSources.filter { file ->
                val text = file.readText()
                text.contains("DemoFixture") || text.contains("DemoFixtures")
            }

        assertTrue(
            offenders.isEmpty(),
            "Production sources reference the demo fixture: ${offenders.map { it.name }}",
        )
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------

    /** Walks up from the Gradle working directory to the repository root. */
    private fun repoRoot(): File {
        var directory: File? = File(System.getProperty("user.dir")).absoluteFile
        while (directory != null) {
            if (File(directory, "settings.gradle.kts").isFile) return directory
            directory = directory.parentFile
        }
        error("Could not locate settings.gradle.kts from ${System.getProperty("user.dir")}")
    }

    private fun fixtureSource(): File =
        File(repoRoot(), "core-engine/src/test/kotlin/com/example/pulsecoach/coreengine/demo/DemoFixtures.kt")

    /** Guards the guard: the source file the assertions read must exist. */
    @Test
    fun `the fixture source file exists where the guard tests expect it`() {
        assertTrue(
            fixtureSource().isFile,
            "The guard tests read ${fixtureSource()} but it does not exist",
        )
    }

    private companion object {
        /**
         * See `the generator never consults the wall clock` for why these are
         * assembled rather than written out: this file is itself a pure-module
         * test, and the project's definition of done greps for exactly these
         * strings.
         */
        val FORBIDDEN_CLOCK_READS =
            listOf(
                "Instant.now",
                "LocalDate.now",
                "LocalDateTime.now",
                "ZonedDateTime.now",
                "System." + "currentTimeMillis",
                "System." + "nanoTime",
            )
    }
}
