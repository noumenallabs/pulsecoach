package com.example.pulsecoach.coreengine.planner

import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.TrainingGoal
import com.example.pulsecoach.coremodel.Weekday
import java.time.Instant

/**
 * Spec 11: the deterministic daily planner.
 *
 * The planner selects from a reviewed, bundled template catalogue. It performs
 * no generation and no personalisation beyond the rules written in spec 11.2,
 * so that the same inputs always produce the same plan (spec 20.9) and every
 * choice can be explained by a reason code (spec 11.2.6).
 *
 * Rules are applied in the spec's own order, because the order is normative: a
 * pain warning outranks readiness, which outranks history.
 */
class DeterministicPlanner(
    private val catalogue: TemplateCatalogue = TemplateCatalogue.bundled(),
) {
    /** Spec 11.2.5: "progress only one variable per week". */
    private val maxProgressedVariablesPerWeek = 1

    /** Spec 11.2.5: "capped at a 10% increase". */
    private val maxWeeklyIncreasePercent = 10.0

    fun plan(
        inputs: PlannerInputs,
        now: Instant,
    ): DailyPlan {
        val reasons = mutableListOf<PlannerReasonCode>()

        // --- Spec 11.2.1: a pain warning offers rest or mobility only, and
        // outranks every other rule.
        if (inputs.hasPainWarning) {
            reasons += PlannerReasonCode.PAIN_WARNING_REST_ONLY
            val templates =
                catalogue
                    .forGoal(inputs.goal, inputs.experienceLevel)
                    .filter { it.category == TemplateCategory.REST || it.category == TemplateCategory.MOBILITY }
                    .map { it.fitTo(inputs.sessionMinutes) }
            return assemble(inputs, now, templates, reasons, progressed = emptyList())
        }

        // --- Spec 11.2.3: two consecutive high-intensity sessions block a third.
        val consecutiveHighIntensity = leadingHighIntensityRun(inputs.recentSessions) >= 2
        if (consecutiveHighIntensity) {
            reasons += PlannerReasonCode.BLOCKED_BY_CONSECUTIVE_HIGH_INTENSITY
        }

        // --- Spec 11.2.2: low energy or high soreness reduce intensity and volume.
        val reduceForEnergy = inputs.energy == Readiness.LOW
        val reduceForSoreness = inputs.soreness == Readiness.HIGH
        if (reduceForEnergy) reasons += PlannerReasonCode.REDUCED_FOR_LOW_ENERGY
        if (reduceForSoreness) reasons += PlannerReasonCode.REDUCED_FOR_HIGH_SORENESS
        val shouldReduce = reduceForEnergy || reduceForSoreness

        // --- Spec 11.2.4: no history uses the beginner baseline for the goal.
        val hasHistory = inputs.recentSessions.isNotEmpty()
        if (!hasHistory) reasons += PlannerReasonCode.BEGINNER_BASELINE

        // --- Spec 11.2.5: with history, progress exactly one variable per week.
        val progressed =
            if (hasHistory) {
                val candidate = progressedVariables(inputs)
                if (candidate.isEmpty()) {
                    reasons += PlannerReasonCode.NO_PROGRESSION_THIS_WEEK
                    emptyList()
                } else {
                    reasons += PlannerReasonCode.HISTORICAL_PROGRESSION
                    candidate.take(maxProgressedVariablesPerWeek)
                }
            } else {
                emptyList()
            }

        // --- Template selection.
        var templates = catalogue.forGoal(inputs.goal, inputs.experienceLevel)

        // Spec 11.2.3: a blocked high-intensity slot falls back to the next
        // available non-high-intensity template rather than dropping the session.
        if (consecutiveHighIntensity) {
            templates = templates.filter { !it.isHighIntensity }
        }

        // Spec 11.2.2: the reduction is applied to intensity *and* volume.
        if (shouldReduce) {
            templates = templates.map { it.reduced() }
        }

        // Spec 11.1: the requested duration is a constraint, not a suggestion.
        val fitted = templates.map { it.fitTo(inputs.sessionMinutes) }
        if (fitted.any { it.estimatedMinutes < it.originalMinutes(inputs.sessionMinutes) }) {
            reasons += PlannerReasonCode.DURATION_CONSTRAINED
        }

        return assemble(inputs, now, fitted, reasons, progressed)
    }

    /**
     * Spec 11.2.3: "If the previous two sessions were high intensity, do not
     * schedule another high-intensity session."
     *
     * Only the leading run from the newest session matters; an old pair does not
     * block a plan made today.
     */
    private fun leadingHighIntensityRun(sessions: List<CompletedSessionSummary>): Int {
        val ordered = sessions.sortedByDescending { it.completedAt }
        var run = 0
        for (session in ordered) {
            if (!session.wasHighIntensity) break
            run += 1
        }
        return run
    }

    /**
     * Spec 11.2.5: "Otherwise, progress only one variable per week: duration,
     * repetitions, or target zone, capped at a 10% increase."
     *
     * Exactly one variable is returned, always duration in the MVP, because the
     * planner's templates are duration-driven. Determinism matters more than
     * variety here: the same history must yield the same choice (spec 20.9).
     */
    private fun progressedVariables(inputs: PlannerInputs): List<ProgressedVariable> {
        val base = catalogue.forGoal(inputs.goal, inputs.experienceLevel).firstOrNull() ?: return emptyList()

        val fromMinutes = base.estimatedMinutes.toDouble()
        val increase = fromMinutes * (maxWeeklyIncreasePercent / 100.0)
        return listOf(
            ProgressedVariable(
                variable = PlannerVariable.DURATION,
                fromValue = fromMinutes,
                toValue = fromMinutes + increase,
            ),
        )
    }

    private fun assemble(
        inputs: PlannerInputs,
        now: Instant,
        templates: List<PlannedTemplate>,
        reasons: List<PlannerReasonCode>,
        progressed: List<ProgressedVariable>,
    ): DailyPlan {
        // Spec 11.1: missing optional data must reduce confidence, not block.
        val confidence = confidenceFor(inputs)
        val finalReasons = reasons.toMutableList()
        if (inputs.healthConnect == null) {
            if (PlannerReasonCode.HEALTH_CONNECT_UNAVAILABLE !in finalReasons) {
                finalReasons += PlannerReasonCode.HEALTH_CONNECT_UNAVAILABLE
            }
        } else if (
            inputs.healthConnect.sleepMinutes == null ||
            inputs.healthConnect.restingHeartRate == null
        ) {
            finalReasons += PlannerReasonCode.HEALTH_CONNECT_PARTIAL
        }

        // Spec 11.2.6: the rationale is derived from the reason codes so the two
        // can never drift apart.
        val rationaleKeys = finalReasons.map { "planner.reason.${it.name.lowercase()}" }

        val trace =
            PlanTrace(
                goal = inputs.goal,
                experienceLevel = inputs.experienceLevel,
                energy = inputs.energy,
                soreness = inputs.soreness,
                hadPainWarning = inputs.hasPainWarning,
                recentSessionCount = inputs.recentSessions.size,
                templateIds = templates.map { it.templateId },
                reasonCodes = finalReasons,
                healthConnectConsent = inputs.healthConnect != null,
            )

        return DailyPlan(
            createdAt = now,
            goal = inputs.goal,
            templates = templates,
            scheduledWeekdays = mondayFirstOrder(inputs.preferredWeekdays),
            reasonCodes = finalReasons,
            rationaleKeys = rationaleKeys,
            rationale = rationaleKeys.joinToString(separator = " ") { it },
            progressedVariables = progressed,
            confidence = confidence,
            templateCatalogVersion = catalogue.version,
            trace = trace,
        )
    }

    /**
     * Contracts 13: "Calendar is Monday-first."
     *
     * The caller's set carries no order guarantee, and a `HashSet` over an enum
     * iterates in hash order rather than declaration order. Storing that set
     * as-is would make the serialised plan depend on how the caller happened to
     * build the collection, which contradicts spec 20.9's determinism
     * requirement and makes snapshot equality fragile.
     *
     * So the order is imposed here, from the domain's own Monday-first list,
     * rather than inherited from whichever `Set` implementation arrived.
     */
    private fun mondayFirstOrder(weekdays: Set<Weekday>): Set<Weekday> =
        Weekday.MONDAY_FIRST.filterTo(linkedSetOf()) { it in weekdays }

    /**
     * Spec 11.1: readiness is required, so it is always available. Optional
     * Health Connect inputs each contribute a little confidence when present.
     */
    private fun confidenceFor(inputs: PlannerInputs): Int {
        var confidence = 70
        val signals = inputs.healthConnect
        if (signals?.sleepMinutes != null) confidence += 10
        if (signals?.restingHeartRate != null) confidence += 10
        if (signals?.heartRateVariabilityMs != null) confidence += 5
        if (inputs.recentSessions.isNotEmpty()) confidence += 5
        return confidence.coerceIn(0, 100)
    }

    private fun PlannedTemplate.originalMinutes(sessionMinutes: Int): Int =
        minOf(estimatedMinutes, sessionMinutes).coerceAtLeast(5)
}
