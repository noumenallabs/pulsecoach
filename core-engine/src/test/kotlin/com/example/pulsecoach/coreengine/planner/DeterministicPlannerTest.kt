package com.example.pulsecoach.coreengine.planner

import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.TrainingGoal
import com.example.pulsecoach.coremodel.Weekday
import java.time.DayOfWeek
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 11.2 (deterministic planner policy), spec 11.1 (inputs), spec 20.9
 * (traceability and determinism).
 */
class DeterministicPlannerTest {
    private val planner = DeterministicPlanner()
    private val day: Instant = Instant.parse("2026-09-15T10:00:00Z")

    private fun inputs(
        goal: TrainingGoal = TrainingGoal.GENERAL_FITNESS,
        level: ExperienceLevel = ExperienceLevel.BEGINNER,
        preferredDays: Set<Weekday> = setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
        sessionMinutes: Int = 45,
        energy: Readiness = Readiness.NORMAL,
        soreness: Readiness = Readiness.NORMAL,
        hasPainWarning: Boolean = false,
        recentSessions: List<CompletedSessionSummary> = emptyList(),
        healthConnect: HealthConnectSignals? = null,
    ) = PlannerInputs(
        goal = goal,
        experienceLevel = level,
        preferredWeekdays = preferredDays,
        sessionMinutes = sessionMinutes,
        energy = energy,
        soreness = soreness,
        hasPainWarning = hasPainWarning,
        recentSessions = recentSessions,
        healthConnect = healthConnect,
    )

    private fun highIntensity(
        daysAgo: Int,
        index: Int = daysAgo,
    ) = CompletedSessionSummary(
        sessionId = "s$index",
        completedAt = day.minusSeconds(daysAgo * 86_400L),
        wasHighIntensity = true,
        templateId = "hiit-strength-a",
    )

    private fun lowIntensity(
        daysAgo: Int,
        index: Int = daysAgo,
    ) = CompletedSessionSummary(
        sessionId = "s$index",
        completedAt = day.minusSeconds(daysAgo * 86_400L),
        wasHighIntensity = false,
        templateId = "strength-base-a",
    )

    // =================================================================
    // 11.2.1 Pain warning
    // =================================================================

    /** S 11.2.1 / S 20.9: a pain warning offers rest or mobility only. */
    @Test
    fun `a pain warning offers rest or mobility only`() {
        val plan = planner.plan(inputs(hasPainWarning = true), day)
        assertTrue(
            plan.templates.all { it.category == TemplateCategory.REST || it.category == TemplateCategory.MOBILITY },
            "Offered: ${plan.templates.map { it.category }}",
        )
        assertEquals(PlannerReasonCode.PAIN_WARNING_REST_ONLY, plan.reasonCodes.first())
    }

    /** S 11.2.1: a pain warning never schedules high intensity. */
    @Test
    fun `a pain warning never schedules high intensity`() {
        val plan = planner.plan(inputs(hasPainWarning = true, recentSessions = listOf(lowIntensity(1))), day)
        assertTrue(plan.templates.none { it.isHighIntensity })
        assertTrue(!plan.containsHighIntensity)
    }

    /** S 11.2.1: the pain warning outranks everything else. */
    @Test
    fun `the pain warning outranks low readiness and history`() {
        val plan =
            planner.plan(
                inputs(
                    hasPainWarning = true,
                    energy = Readiness.LOW,
                    soreness = Readiness.HIGH,
                    recentSessions = listOf(highIntensity(1), highIntensity(2)),
                ),
                day,
            )
        assertTrue(plan.templates.all { it.category in setOf(TemplateCategory.REST, TemplateCategory.MOBILITY) })
    }

    // =================================================================
    // 11.2.2 Readiness
    // =================================================================

    /** S 11.2.2: low energy or high soreness reduces planned intensity and volume. */
    @Test
    fun `low energy reduces planned intensity and volume`() {
        val normal = planner.plan(inputs(energy = Readiness.NORMAL), day)
        val reduced = planner.plan(inputs(energy = Readiness.LOW), day)

        assertTrue(
            reduced.totalPrescribedVolume <= normal.totalPrescribedVolume,
            "Reduced volume ${reduced.totalPrescribedVolume} should not exceed normal ${normal.totalPrescribedVolume}",
        )
        assertTrue(
            reduced.maxIntensityUnits <= normal.maxIntensityUnits,
            "Reduced intensity ${reduced.maxIntensityUnits} should not exceed normal ${normal.maxIntensityUnits}",
        )
        assertTrue(PlannerReasonCode.REDUCED_FOR_LOW_ENERGY in reduced.reasonCodes)
    }

    /** S 11.2.2: high soreness reduces planned intensity and volume. */
    @Test
    fun `high soreness reduces planned intensity and volume`() {
        val normal = planner.plan(inputs(soreness = Readiness.NORMAL), day)
        val reduced = planner.plan(inputs(soreness = Readiness.HIGH), day)

        assertTrue(reduced.totalPrescribedVolume <= normal.totalPrescribedVolume)
        assertTrue(reduced.maxIntensityUnits <= normal.maxIntensityUnits)
        assertTrue(PlannerReasonCode.REDUCED_FOR_HIGH_SORENESS in reduced.reasonCodes)
    }

    /** S 11.2.2: normal readiness is not treated as a reduction. */
    @Test
    fun `normal readiness does not record a reduction`() {
        val plan = planner.plan(inputs(energy = Readiness.NORMAL, soreness = Readiness.NORMAL), day)
        assertTrue(PlannerReasonCode.REDUCED_FOR_LOW_ENERGY !in plan.reasonCodes)
        assertTrue(PlannerReasonCode.REDUCED_FOR_HIGH_SORENESS !in plan.reasonCodes)
    }

    // =================================================================
    // 11.2.3 Consecutive high intensity
    // =================================================================

    /** S 11.2.3 / S 20.9: two consecutive high-intensity sessions block a third. */
    @Test
    fun `two consecutive high intensity sessions block a third`() {
        val plan =
            planner.plan(
                inputs(recentSessions = listOf(highIntensity(daysAgo = 1), highIntensity(daysAgo = 3))),
                day,
            )
        assertTrue(plan.templates.none { it.isHighIntensity })
        assertTrue(PlannerReasonCode.BLOCKED_BY_CONSECUTIVE_HIGH_INTENSITY in plan.reasonCodes)
    }

    /** S 11.2.3: a single high-intensity session does not block. */
    @Test
    fun `one high intensity session does not block the next`() {
        val plan = planner.plan(inputs(recentSessions = listOf(highIntensity(daysAgo = 1))), day)
        assertTrue(PlannerReasonCode.BLOCKED_BY_CONSECUTIVE_HIGH_INTENSITY !in plan.reasonCodes)
    }

    /** S 11.2.3: a non-high-intensity session breaks the run. */
    @Test
    fun `a low intensity session breaks the consecutive run`() {
        val plan =
            planner.plan(
                inputs(
                    recentSessions =
                        listOf(
                            highIntensity(daysAgo = 1, index = 1),
                            lowIntensity(daysAgo = 3, index = 2),
                            highIntensity(daysAgo = 5, index = 3),
                        ),
                ),
                day,
            )
        assertTrue(PlannerReasonCode.BLOCKED_BY_CONSECUTIVE_HIGH_INTENSITY !in plan.reasonCodes)
    }

    // =================================================================
    // 11.2.4 Beginner baseline
    // =================================================================

    /** S 11.2.4: no history uses the beginner baseline for the chosen goal. */
    @Test
    fun `no history uses the beginner baseline for the chosen goal`() {
        val plan = planner.plan(inputs(level = ExperienceLevel.BEGINNER, recentSessions = emptyList()), day)
        assertTrue(PlannerReasonCode.BEGINNER_BASELINE in plan.reasonCodes)
        assertEquals(TrainingGoal.GENERAL_FITNESS, plan.goal)
        assertTrue(plan.templates.isNotEmpty())
    }

    /** S 11.2.4: the baseline is specific to the goal. */
    @Test
    fun `the beginner baseline differs by goal`() {
        val strength = planner.plan(inputs(goal = TrainingGoal.MUSCLE_GAIN), day)
        val endurance = planner.plan(inputs(goal = TrainingGoal.ENDURANCE), day)
        assertEquals(TrainingGoal.MUSCLE_GAIN, strength.goal)
        assertEquals(TrainingGoal.ENDURANCE, endurance.goal)
        assertTrue(
            strength.templates != endurance.templates,
            "A strength baseline should not be identical to an endurance baseline",
        )
    }

    // =================================================================
    // 11.2.5 One variable per week, capped at 10%
    // =================================================================

    /** S 11.2.5: with history, exactly one variable progresses per week. */
    @Test
    fun `exactly one variable progresses per week`() {
        val history =
            listOf(
                lowIntensity(daysAgo = 2, index = 1),
                lowIntensity(daysAgo = 4, index = 2),
                lowIntensity(daysAgo = 6, index = 3),
            )
        val plan = planner.plan(inputs(recentSessions = history), day)
        assertEquals(1, plan.progressedVariables.size, "Progressed: ${plan.progressedVariables}")
    }

    /** S 11.2.5: the progression is capped at 10%. */
    @Test
    fun `the weekly progression is capped at ten percent`() {
        val history =
            listOf(
                lowIntensity(daysAgo = 2, index = 1),
                lowIntensity(daysAgo = 4, index = 2),
                lowIntensity(daysAgo = 6, index = 3),
            )
        val plan = planner.plan(inputs(recentSessions = history), day)
        plan.progressedVariables.forEach { variable ->
            assertTrue(
                variable.percentIncrease <= 10.0 + 1e-9,
                "$variable increased by more than 10%",
            )
            assertTrue(variable.percentIncrease > 0.0, "$variable was reported as progressed but did not increase")
        }
    }

    /** S 11.2.5: the progressed variable is one of duration, reps, or target zone. */
    @Test
    fun `the progressed variable is duration repetitions or target zone`() {
        val history =
            listOf(
                lowIntensity(daysAgo = 2, index = 1),
                lowIntensity(daysAgo = 4, index = 2),
            )
        val plan = planner.plan(inputs(recentSessions = history), day)
        plan.progressedVariables.forEach {
            assertTrue(it.variable in PlannerVariable.entries)
        }
    }

    /** S 11.2.5: a week that already progressed does not progress again. */
    @Test
    fun `a session inside the same week does not progress a second variable`() {
        // Two sessions a day apart are in the same week, so the second must not
        // add another progressed variable.
        val history =
            listOf(
                lowIntensity(daysAgo = 1, index = 1),
                lowIntensity(daysAgo = 2, index = 2),
            )
        val plan = planner.plan(inputs(recentSessions = history), day)
        assertTrue(plan.progressedVariables.size <= 1)
    }

    // =================================================================
    // 11.2.6 Reason codes and rationale
    // =================================================================

    /** S 11.2.6: every plan carries machine-readable codes and a rationale. */
    @Test
    fun `every plan carries reason codes and a human readable rationale`() {
        val plan = planner.plan(inputs(), day)
        assertTrue(plan.reasonCodes.isNotEmpty(), "No reason codes")
        assertTrue(plan.rationale.isNotBlank(), "No rationale")
        assertTrue(plan.rationaleKeys.isNotEmpty(), "No localisable rationale keys")
    }

    /** S 11.2.6: the rationale is built from the reason codes, not hand-written. */
    @Test
    fun `the rationale keys correspond one to one with the reason codes`() {
        val plan = planner.plan(inputs(hasPainWarning = true), day)
        assertEquals(plan.reasonCodes.size, plan.rationaleKeys.size)
    }

    // =================================================================
    // 20.9 Determinism and traceability
    // =================================================================

    /** S 20.9: "The same inputs produce the identical plan twice." */
    @Test
    fun `the same inputs produce an identical plan twice`() {
        val given =
            inputs(
                recentSessions = listOf(highIntensity(1, 1), lowIntensity(3, 2)),
                healthConnect = HealthConnectSignals(sleepMinutes = 300, restingHeartRate = 62),
            )
        assertEquals(planner.plan(given, day), planner.plan(given, day))
    }

    /** S 20.9: the plan is traceable to template version, inputs, and reason codes. */
    @Test
    fun `a plan is traceable to template version inputs and reason codes`() {
        val plan = planner.plan(inputs(), day)
        assertNotNull(plan.templateCatalogVersion)
        assertTrue(plan.templateCatalogVersion.isNotBlank())
        assertEquals(plan.reasonCodes, plan.trace.reasonCodes)
        assertEquals(plan.goal, plan.trace.goal)
        assertEquals(plan.templates.map { it.templateId }, plan.trace.templateIds)
    }

    /** S 20.9: the plan records the instant it was produced. */
    @Test
    fun `a plan records the instant it was produced`() {
        val plan = planner.plan(inputs(), day)
        assertEquals(day, plan.createdAt)
    }

    // =================================================================
    // 11.1 Optional Health Connect data
    // =================================================================

    /** S 11.1: missing optional data reduces confidence, never blocks plan creation. */
    @Test
    fun `missing Health Connect data reduces confidence but never blocks the plan`() {
        val without = planner.plan(inputs(healthConnect = null), day)
        val with =
            planner.plan(
                inputs(healthConnect = HealthConnectSignals(sleepMinutes = 480, restingHeartRate = 55)),
                day,
            )
        assertTrue(without.templates.isNotEmpty(), "A plan must still be produced without optional data")
        assertTrue(
            without.confidence <= with.confidence,
            "Missing optional data should not raise confidence",
        )
        assertTrue(PlannerReasonCode.HEALTH_CONNECT_UNAVAILABLE in without.reasonCodes)
    }

    /** S 11.1: a partial Health Connect payload is handled without crashing. */
    @Test
    fun `a partially populated Health Connect payload is handled`() {
        val plan =
            planner.plan(
                inputs(healthConnect = HealthConnectSignals(sleepMinutes = 300, restingHeartRate = null)),
                day,
            )
        assertTrue(plan.templates.isNotEmpty())
    }

    /** S 11.1: readiness is a required input, so it is always present. */
    @Test
    fun `the plan records the readiness that produced it`() {
        val plan = planner.plan(inputs(energy = Readiness.LOW), day)
        assertEquals(Readiness.LOW, plan.trace.energy)
    }

    // =================================================================
    // Structural sanity
    // =================================================================

    /** S 11.1: the plan honours preferred days and duration. */
    @Test
    fun `the plan schedules only on preferred weekdays`() {
        val plan =
            planner.plan(
                inputs(preferredDays = setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY)),
                day,
            )
        assertTrue(plan.scheduledWeekdays.isNotEmpty())
        assertEquals(
            setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            plan.scheduledWeekdays,
        )
    }

    /**
     * Contracts 13: "stored weekday values must use an explicit enum rather than
     * platform integer conventions."
     *
     * The failure mode this guards is subtle enough to be worth stating. A raw
     * `Int` weekday looks harmless — `1` is Monday under `java.time` — but the
     * two platform conventions disagree (`java.time` starts the week at Monday
     * with value 1; `Calendar` starts it at Sunday with value 1), and the JVM's
     * default locale decides which day a calendar week begins on. So an integer
     * `1` can silently mean either Monday or Sunday depending on the layer that
     * wrote it. An enum cannot be misread that way.
     *
     * The assertion that matters is the last one: the domain index and the
     * platform value are deliberately *different numbers*, so a boundary
     * conversion that forgets to translate is caught rather than tolerated.
     */
    @Test
    fun `scheduled weekdays are the domain enum, not platform integers`() {
        val plan =
            planner.plan(
                inputs(preferredDays = setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY)),
                day,
            )

        // The stored value carries its own meaning, so no comment is needed to
        // decode it.
        assertEquals(
            listOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            plan.scheduledWeekdays.toList().sortedBy { it.mondayFirstIndex },
        )

        // Monday-first ordering is a domain fact.
        assertEquals(0, Weekday.MONDAY.mondayFirstIndex)
        assertEquals(6, Weekday.SUNDAY.mondayFirstIndex)
        assertEquals(
            listOf(
                Weekday.MONDAY,
                Weekday.TUESDAY,
                Weekday.WEDNESDAY,
                Weekday.THURSDAY,
                Weekday.FRIDAY,
                Weekday.SATURDAY,
                Weekday.SUNDAY,
            ),
            Weekday.MONDAY_FIRST,
        )

        // The boundary conversion is explicit and non-identity, so the two
        // conventions cannot be confused for one another.
        assertEquals(DayOfWeek.MONDAY, Weekday.MONDAY.toJavaDayOfWeek())
        assertEquals(1, Weekday.MONDAY.toJavaDayOfWeek().value)
        assertEquals(0, Weekday.MONDAY.mondayFirstIndex)
        assertEquals(Weekday.SUNDAY, Weekday.from(DayOfWeek.SUNDAY))
        assertEquals(7, DayOfWeek.SUNDAY.value)
    }

    /**
     * Contracts 13: "Calendar is Monday-first."
     *
     * The caller's set carries no order guarantee — a `HashSet` iterates in
     * hash order, which for an enum is not declaration order. If the plan stored
     * that set as-is, the same logical plan would serialise differently
     * depending on how the caller happened to build the collection, which
     * breaks the determinism spec 20.9 requires and makes snapshot equality
     * unreliable.
     *
     * So the plan normalises to Monday-first order on the way out, and this
     * test feeds the days in reverse to prove the order is imposed rather than
     * inherited.
     */
    @Test
    fun `scheduled weekdays are normalised to Monday-first order`() {
        val reversed = linkedSetOf(Weekday.FRIDAY, Weekday.WEDNESDAY, Weekday.MONDAY)
        val plan = planner.plan(inputs(preferredDays = reversed), day)

        assertEquals(
            listOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            plan.scheduledWeekdays.toList(),
        )
    }

    /**
     * Spec 20.9: the same inputs produce the same plan.
     *
     * Two callers who build the same set differently must not be able to
     * observe a difference in the plan.
     */
    @Test
    fun `the plan does not depend on how the caller ordered the weekdays`() {
        val ascending = linkedSetOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY)
        val descending = linkedSetOf(Weekday.FRIDAY, Weekday.WEDNESDAY, Weekday.MONDAY)

        val first = planner.plan(inputs(preferredDays = ascending), day)
        val second = planner.plan(inputs(preferredDays = descending), day)

        assertEquals(first.scheduledWeekdays.toList(), second.scheduledWeekdays.toList())
        assertEquals(first, second)
    }

    /** S 11.1: the session duration is respected. */
    @Test
    fun `the planned session duration does not exceed the request`() {
        val plan = planner.plan(inputs(sessionMinutes = 30), day)
        plan.templates.forEach {
            assertTrue(it.estimatedMinutes <= 30, "${it.templateId} is ${it.estimatedMinutes} minutes")
        }
    }
}
