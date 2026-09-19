package com.example.pulsecoach.coreengine.planner

import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.TrainingGoal
import com.example.pulsecoach.coremodel.Weekday
import java.time.Instant

/** Spec 11.1: "user-reported readiness: energy, soreness, and pain warning." */
enum class Readiness { LOW, NORMAL, HIGH }

/** Spec 11.2: the category of a reviewed template. */
enum class TemplateCategory { STRENGTH, CARDIO, INTERVALS, MOBILITY, REST, MIXED }

/** Spec 11.2.5: the variables the planner may progress, one per week. */
enum class PlannerVariable { DURATION, REPETITIONS, TARGET_ZONE }

/**
 * Spec 11.2.6: "Every plan stores machine-readable reason codes."
 *
 * These are the codes, never prose. The phone localises them, so the engine
 * stays language-free and the tests can assert on stable identifiers.
 */
enum class PlannerReasonCode {
    PAIN_WARNING_REST_ONLY,
    REDUCED_FOR_LOW_ENERGY,
    REDUCED_FOR_HIGH_SORENESS,
    BLOCKED_BY_CONSECUTIVE_HIGH_INTENSITY,
    BEGINNER_BASELINE,
    HISTORICAL_PROGRESSION,
    NO_PROGRESSION_THIS_WEEK,
    HEALTH_CONNECT_UNAVAILABLE,
    HEALTH_CONNECT_PARTIAL,
    DURATION_CONSTRAINED,
}

/** Spec 11.1: a prior session summarised for planning. */
data class CompletedSessionSummary(
    val sessionId: String,
    val completedAt: Instant,
    val wasHighIntensity: Boolean,
    val templateId: String,
)

/**
 * Spec 11.1: "Optional with separate Health Connect consent."
 *
 * Every field is nullable because partial consent is expected; a missing field
 * lowers confidence and never blocks the plan.
 */
data class HealthConnectSignals(
    val sleepMinutes: Int? = null,
    val restingHeartRate: Int? = null,
    val heartRateVariabilityMs: Double? = null,
)

/** Spec 11.1: the required and optional planner inputs. */
data class PlannerInputs(
    val goal: TrainingGoal,
    val experienceLevel: ExperienceLevel,
    /**
     * Contracts 13: an explicit enum, never a platform integer.
     *
     * "stored weekday values must use an explicit enum rather than platform
     * integer conventions." A raw `Int` here would be ambiguous at the boundary
     * and would have to be decoded by every reader.
     */
    val preferredWeekdays: Set<Weekday>,
    val sessionMinutes: Int,
    val energy: Readiness,
    val soreness: Readiness,
    val hasPainWarning: Boolean,
    val recentSessions: List<CompletedSessionSummary> = emptyList(),
    val healthConnect: HealthConnectSignals? = null,
)

/** Spec 11.2: one reviewed template offered by the planner. */
data class PlannedTemplate(
    val templateId: String,
    val category: TemplateCategory,
    val isHighIntensity: Boolean,
    val estimatedMinutes: Int,
    val prescribedSetCount: Int,
    val prescribedReps: Int,
    val intensityUnits: Int,
    val templateVersion: Int = 1,
) {
    /** Spec 11.2.2: a reduction trims one set and one intensity step. */
    fun reduced(): PlannedTemplate =
        copy(
            prescribedSetCount = (prescribedSetCount - 1).coerceAtLeast(1),
            prescribedReps = (prescribedReps - 2).coerceAtLeast(1),
            intensityUnits = (intensityUnits - 1).coerceAtLeast(1),
            estimatedMinutes = (estimatedMinutes - 5).coerceAtLeast(5),
        )
}

/** Spec 11.2.5: a single variable that moved this week, and by how much. */
data class ProgressedVariable(
    val variable: PlannerVariable,
    val fromValue: Double,
    val toValue: Double,
) {
    /** Spec 11.2.5: "capped at a 10% increase". */
    val percentIncrease: Double get() = if (fromValue <= 0.0) 0.0 else (toValue - fromValue) / fromValue * 100.0
}

/** Spec 20.9: the traceability record persisted with every plan. */
data class PlanTrace(
    val goal: TrainingGoal,
    val experienceLevel: ExperienceLevel,
    val energy: Readiness,
    val soreness: Readiness,
    val hadPainWarning: Boolean,
    val recentSessionCount: Int,
    val templateIds: List<String>,
    val reasonCodes: List<PlannerReasonCode>,
    val healthConnectConsent: Boolean,
)

/**
 * Spec 11.2 / spec 20.9: a daily plan.
 *
 * `confidence` is 0..100 and is reduced when optional data is missing; it never
 * prevents a plan from being produced.
 */
data class DailyPlan(
    val createdAt: Instant,
    val goal: TrainingGoal,
    val templates: List<PlannedTemplate>,
    /**
     * Contracts 13: the weekdays the plan is scheduled on.
     *
     * Held as the domain enum so the persisted value is self-describing and
     * locale-independent. The calendar renders Monday first; [Weekday] declares
     * its constants in that order, so display order and stored order agree by
     * construction.
     */
    val scheduledWeekdays: Set<Weekday>,
    val reasonCodes: List<PlannerReasonCode>,
    val rationaleKeys: List<String>,
    val rationale: String,
    val progressedVariables: List<ProgressedVariable>,
    val confidence: Int,
    val templateCatalogVersion: String,
    val trace: PlanTrace,
) {
    val containsHighIntensity: Boolean get() = templates.any { it.isHighIntensity }

    /** Spec 11.2.2: used by the readiness tests as the volume measure. */
    val totalPrescribedVolume: Int get() = templates.sumOf { it.prescribedSetCount * it.prescribedReps }

    /** Spec 11.2.2: used by the readiness tests as the intensity measure. */
    val maxIntensityUnits: Int get() = templates.maxOfOrNull { it.intensityUnits } ?: 0
}
