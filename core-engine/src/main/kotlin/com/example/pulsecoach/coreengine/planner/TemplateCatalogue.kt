package com.example.pulsecoach.coreengine.planner

import com.example.pulsecoach.coremodel.ExperienceLevel
import com.example.pulsecoach.coremodel.TrainingGoal

/**
 * Spec 11.2: "The initial template catalog is reviewed content bundled with the
 * app. It is not generated dynamically."
 *
 * The catalogue is deterministic content, versioned so a plan can be traced
 * back to the exact revision that produced it (spec 20.9).
 */
class TemplateCatalogue(
    val version: String,
    private val templates: Map<Pair<TrainingGoal, ExperienceLevel>, List<PlannedTemplate>>,
) {
    /** Spec 11.2.4: selection is by goal and experience level. */
    fun forGoal(
        goal: TrainingGoal,
        level: ExperienceLevel,
    ): List<PlannedTemplate> =
        templates[goal to level]
            ?: templates[goal to ExperienceLevel.BEGINNER]
            ?: emptyList()

    companion object {
        /**
         * The bundled revision. Bumping this is a review event, not a code
         * change, so it is a real version string rather than an integer.
         */
        const val VERSION: String = "2026.09.1"

        /** Spec 11.1: the default session length the catalogue is written for. */
        private const val REFERENCE_MINUTES = 45

        fun bundled(): TemplateCatalogue {
            val all = mutableMapOf<Pair<TrainingGoal, ExperienceLevel>, List<PlannedTemplate>>()

            TrainingGoal.entries.forEach { goal ->
                ExperienceLevel.entries.forEach { level ->
                    all[goal to level] = baselineFor(goal, level)
                }
            }

            return TemplateCatalogue(version = VERSION, templates = all)
        }

        /**
         * Spec 11.2.4: "If no workout history exists, use the beginner baseline
         * for the chosen goal."
         *
         * The shape differs per goal, which is what makes the baseline
         * goal-specific rather than a single generic session.
         */
        private fun baselineFor(
            goal: TrainingGoal,
            level: ExperienceLevel,
        ): List<PlannedTemplate> {
            val sets =
                when (level) {
                    ExperienceLevel.BEGINNER -> 3
                    ExperienceLevel.INTERMEDIATE -> 4
                    ExperienceLevel.ADVANCED -> 5
                }

            return when (goal) {
                TrainingGoal.MUSCLE_GAIN -> {
                    listOf(
                        PlannedTemplate(
                            templateId = "hypertrophy-base-a",
                            category = TemplateCategory.STRENGTH,
                            isHighIntensity = false,
                            estimatedMinutes = 45,
                            prescribedSetCount = sets,
                            prescribedReps = 10,
                            intensityUnits = 7,
                        ),
                        PlannedTemplate(
                            templateId = "hypertrophy-volume-b",
                            category = TemplateCategory.STRENGTH,
                            isHighIntensity = false,
                            estimatedMinutes = 45,
                            prescribedSetCount = sets + 1,
                            prescribedReps = 12,
                            intensityUnits = 6,
                        ),
                    )
                }

                TrainingGoal.ENDURANCE -> {
                    listOf(
                        PlannedTemplate(
                            templateId = "endurance-base-a",
                            category = TemplateCategory.CARDIO,
                            isHighIntensity = false,
                            estimatedMinutes = 45,
                            prescribedSetCount = 1,
                            prescribedReps = 1,
                            intensityUnits = 5,
                        ),
                        PlannedTemplate(
                            templateId = "endurance-intervals-b",
                            category = TemplateCategory.INTERVALS,
                            isHighIntensity = true,
                            estimatedMinutes = 40,
                            prescribedSetCount = 6,
                            prescribedReps = 1,
                            intensityUnits = 9,
                        ),
                    )
                }

                TrainingGoal.MOBILITY -> {
                    listOf(
                        PlannedTemplate(
                            templateId = "mobility-flow-a",
                            category = TemplateCategory.MOBILITY,
                            isHighIntensity = false,
                            estimatedMinutes = 30,
                            prescribedSetCount = 2,
                            prescribedReps = 8,
                            intensityUnits = 2,
                        ),
                    )
                }

                TrainingGoal.FAT_LOSS -> {
                    listOf(
                        PlannedTemplate(
                            templateId = "fatloss-circuit-a",
                            category = TemplateCategory.MIXED,
                            isHighIntensity = false,
                            estimatedMinutes = 40,
                            prescribedSetCount = 3,
                            prescribedReps = 12,
                            intensityUnits = 6,
                        ),
                        PlannedTemplate(
                            templateId = "fatloss-intervals-b",
                            category = TemplateCategory.INTERVALS,
                            isHighIntensity = true,
                            estimatedMinutes = 35,
                            prescribedSetCount = 8,
                            prescribedReps = 1,
                            intensityUnits = 8,
                        ),
                    )
                }

                TrainingGoal.GENERAL_FITNESS -> {
                    listOf(
                        PlannedTemplate(
                            templateId = "fitness-base-a",
                            category = TemplateCategory.MIXED,
                            isHighIntensity = false,
                            estimatedMinutes = 45,
                            prescribedSetCount = sets,
                            prescribedReps = 10,
                            intensityUnits = 6,
                        ),
                        PlannedTemplate(
                            templateId = "fitness-conditioning-b",
                            category = TemplateCategory.CARDIO,
                            isHighIntensity = true,
                            estimatedMinutes = 40,
                            prescribedSetCount = 4,
                            prescribedReps = 1,
                            intensityUnits = 8,
                        ),
                    )
                }
            }
        }

        /** Spec 11.1: the reference session length. */
        val referenceMinutes: Int get() = REFERENCE_MINUTES
    }
}

/**
 * Spec 11.1: "preferred days and duration" is a required input, so a template
 * that does not fit must be trimmed rather than silently overrunning.
 */
internal fun PlannedTemplate.fitTo(sessionMinutes: Int): PlannedTemplate {
    if (sessionMinutes <= 0) return this
    if (estimatedMinutes <= sessionMinutes) return this
    return copy(estimatedMinutes = sessionMinutes)
}
