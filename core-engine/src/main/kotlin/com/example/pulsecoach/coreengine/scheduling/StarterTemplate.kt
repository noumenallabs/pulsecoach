package com.example.pulsecoach.coreengine.scheduling

import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.ExercisePrescription
import com.example.pulsecoach.coremodel.IdGenerator
import com.example.pulsecoach.coremodel.PrescriptionId
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.RoutineId
import com.example.pulsecoach.coremodel.RoutineTemplate
import com.example.pulsecoach.coremodel.ScheduledDay
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.Weekday
import com.example.pulsecoach.coremodel.WeeklySchedule

/*
 * Contracts 13: the bundled Push/Pull/Legs starter template.
 *
 * The contract gives the exact openGym starter content and the loading rules:
 *
 * - "Loading the starter template creates fresh routine IDs and assigns Push
 *   Monday, Pull Wednesday, Legs Friday."
 * - "Importing/loading a template adds routines; it does not overwrite existing
 *   routines unless the user explicitly chooses schedule replacement."
 * - "These are product defaults, not individualized safety recommendations.
 *   PulseCoach must run them through template review, experience-level
 *   constraints, readiness rules, and the user's available equipment before
 *   offering them."
 *
 * That last clause shapes the design. The starter is **data plus a loader** that
 * takes the caller's catalogue resolution, rather than a function that writes
 * routines directly. An exercise the user's equipment cannot perform is skipped
 * and reported instead of being silently offered, which is the part of the
 * review the loader can actually enforce.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/**
 * One row of the starter content.
 *
 * [catalogRef] is the openGym catalogue identifier the contract quotes. It is
 * kept as provenance rather than used as an [ExerciseId]: PulseCoach has its own
 * catalogue, and the contract requires the content to be resolved against what
 * the user can actually do.
 */
data class StarterExercise(
    val catalogRef: String,
    val name: String,
    val setCount: Int,
    val reps: Int,
)

/** One starter routine and the weekday the contract assigns it to. */
data class StarterRoutine(
    val name: String,
    val weekday: Weekday,
    val exercises: List<StarterExercise>,
)

/** The result of loading the starter, before the caller decides to persist it. */
data class StarterTemplateLoad(
    val routines: List<RoutineTemplate>,
    val schedule: WeeklySchedule,
    val skippedExercises: List<StarterExercise>,
) {
    /**
     * Contracts 13: loading "adds routines; it does not overwrite existing
     * routines unless the user explicitly chooses schedule replacement".
     *
     * Without replacement the existing assignments win and the starter fills in
     * the weekdays the existing schedule left unassigned — additive, never
     * destructive.
     */
    fun mergedInto(
        existing: WeeklySchedule,
        replaceSchedule: Boolean,
    ): WeeklySchedule =
        if (replaceSchedule) {
            schedule
        } else {
            WeeklySchedule(schedule.entries + existing.entries)
        }
}

object StarterTemplate {
    /** Contracts 16: the inherited default rest period. */
    const val REST_SECONDS: Int = 90

    /** Contracts 13: the exact starter content, in the contract's order. */
    val routines: List<StarterRoutine> =
        listOf(
            StarterRoutine(
                name = "Push",
                weekday = Weekday.MONDAY,
                exercises =
                    listOf(
                        StarterExercise("0025", "Barbell Bench Press", setCount = 4, reps = 8),
                        StarterExercise("0047", "Barbell Incline Bench Press", setCount = 3, reps = 10),
                        StarterExercise("0426", "Dumbbell Standing Overhead Press", setCount = 3, reps = 10),
                        StarterExercise("0334", "Dumbbell Lateral Raise", setCount = 3, reps = 12),
                        StarterExercise("0241", "Cable Triceps Pushdown", setCount = 3, reps = 12),
                        StarterExercise("0251", "Chest Dip", setCount = 3, reps = 10),
                    ),
            ),
            StarterRoutine(
                name = "Pull",
                weekday = Weekday.WEDNESDAY,
                exercises =
                    listOf(
                        StarterExercise("2330", "Cable Lat Pulldown", setCount = 4, reps = 10),
                        StarterExercise("0027", "Barbell Bent-Over Row", setCount = 4, reps = 8),
                        StarterExercise("1323", "Cable Rope Seated Row", setCount = 3, reps = 10),
                        StarterExercise("0031", "Barbell Curl", setCount = 3, reps = 10),
                        StarterExercise("0313", "Dumbbell Hammer Curl", setCount = 3, reps = 12),
                    ),
            ),
            StarterRoutine(
                name = "Legs",
                weekday = Weekday.FRIDAY,
                exercises =
                    listOf(
                        StarterExercise("0043", "Barbell Full Squat", setCount = 4, reps = 8),
                        StarterExercise("0085", "Barbell Romanian Deadlift", setCount = 3, reps = 10),
                        StarterExercise("0739", "Sled 45-Degree Leg Press", setCount = 3, reps = 12),
                        StarterExercise("0585", "Lever Leg Extension", setCount = 3, reps = 12),
                        StarterExercise("0586", "Lever Lying Leg Curl", setCount = 3, reps = 12),
                        StarterExercise("0605", "Lever Standing Calf Raise", setCount = 4, reps = 15),
                    ),
            ),
        )

    /**
     * Builds the starter routines and their schedule.
     *
     * @param existingRoutines the user's current routines. Read but never
     *   written: contracts 13 forbids loading from overwriting them.
     * @param idGenerator supplies the fresh identifiers the contract requires.
     * @param resolveExercise maps a starter row onto a catalogue exercise, or
     *   returns null when the user's catalogue cannot offer it. Unresolvable rows
     *   are collected in [StarterTemplateLoad.skippedExercises].
     */
    fun load(
        existingRoutines: List<RoutineTemplate> = emptyList(),
        idGenerator: IdGenerator,
        resolveExercise: (StarterExercise) -> ExerciseId?,
    ): StarterTemplateLoad {
        val skipped = mutableListOf<StarterExercise>()
        val loaded = mutableListOf<RoutineTemplate>()
        val assignments = linkedMapOf<Weekday, ScheduledDay>()

        routines.forEach { starter ->
            // Contracts 13: fresh IDs, so a second load cannot collide with the
            // first and cannot reuse an ID the user already owns.
            val routineId = RoutineId(idGenerator.next())

            val prescriptions =
                starter.exercises.mapNotNull { exercise ->
                    val exerciseId = resolveExercise(exercise)
                    if (exerciseId == null) {
                        skipped += exercise
                        return@mapNotNull null
                    }
                    ExercisePrescription.of(
                        prescriptionId = PrescriptionId(idGenerator.next()),
                        exerciseId = exerciseId,
                        mode = SetMode.REPS,
                        // Contracts 13 gives set counts and repetitions only. No load
                        // is prescribed, because a starting weight would be a safety
                        // recommendation rather than a product default.
                        targets =
                            List(exercise.setCount) {
                                SetTarget.Reps(loadKg = null, repetitions = exercise.reps)
                            },
                        restAfterRoundSeconds = Seconds(REST_SECONDS),
                        isBodyweight = false,
                        isPerSide = false,
                        progressionOverride = ProgressionPolicy.LINEAR,
                    )
                }

            // A routine the catalogue cannot support at all is omitted rather
            // than offered empty, and its weekday stays unassigned.
            if (prescriptions.isEmpty()) return@forEach

            loaded +=
                RoutineTemplate.of(
                    routineId = routineId,
                    name = starter.name,
                    exercises = prescriptions,
                    defaultProgressionPolicy = ProgressionPolicy.LINEAR,
                    version = 1,
                )
            assignments[starter.weekday] = ScheduledDay.Routine(routineId)
        }

        return StarterTemplateLoad(
            routines = loaded,
            schedule = WeeklySchedule(assignments),
            skippedExercises = skipped,
        )
    }

    /**
     * Contracts 13: loading "adds routines", so the routines the user already
     * had must still be present afterwards. This is a convenience for the caller
     * that makes the additive rule explicit rather than implied.
     */
    fun mergedRoutines(
        existing: List<RoutineTemplate>,
        load: StarterTemplateLoad,
    ): List<RoutineTemplate> = existing + load.routines
}
