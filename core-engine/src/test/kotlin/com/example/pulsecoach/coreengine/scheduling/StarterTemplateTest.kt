package com.example.pulsecoach.coreengine.scheduling

import com.example.pulsecoach.coreengine.validation.PlanLimits
import com.example.pulsecoach.coreengine.validation.PlanValidator
import com.example.pulsecoach.coreengine.validation.ProfileContext
import com.example.pulsecoach.coremodel.ActivityType
import com.example.pulsecoach.coremodel.BlockId
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.IdGenerator
import com.example.pulsecoach.coremodel.PlanId
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.RoutineId
import com.example.pulsecoach.coremodel.RoutineTemplate
import com.example.pulsecoach.coremodel.ScheduledDay
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.Weekday
import com.example.pulsecoach.coremodel.WeeklySchedule
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutPlanSnapshot
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contracts 13: the bundled Push/Pull/Legs starter template.
 *
 * The contract specifies the exact content, the weekday assignment, and the
 * loading semantics:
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
 * That last clause is why the starter is *data plus a loader* rather than a
 * function that writes routines directly: the caller supplies the catalogue
 * resolution, so an exercise the user's equipment cannot perform is skipped
 * instead of silently offered.
 */
class StarterTemplateTest {
    private class CountingIdGenerator(
        private val prefix: String,
    ) : IdGenerator {
        private var counter = 0

        override fun next(): String = "$prefix-${counter++}"
    }

    /** Resolves every catalogue reference, so nothing is skipped. */
    private val resolveEverything: (StarterExercise) -> ExerciseId? =
        { ExerciseId("catalogue-${it.catalogRef}") }

    private fun load(
        existing: List<RoutineTemplate> = emptyList(),
        resolve: (StarterExercise) -> ExerciseId? = resolveEverything,
    ) = StarterTemplate.load(existing, CountingIdGenerator("starter"), resolve)

    // -----------------------------------------------------------------
    // Content (contracts 13)
    // -----------------------------------------------------------------

    /** Contracts 13: three routines, Push / Pull / Legs. */
    @Test
    fun `the starter defines the three push pull legs routines`() {
        assertEquals(
            listOf("Push", "Pull", "Legs"),
            StarterTemplate.routines.map { it.name },
        )
    }

    /**
     * Contracts 13 gives the exact openGym starter content. The `catalogRef` is
     * the provenance of each row; the name, set count, and repetitions are the
     * contract's content.
     */
    @Test
    fun `the starter content matches the contract exactly`() {
        val expected =
            mapOf(
                "Push" to
                    listOf(
                        Triple("0025", "Barbell Bench Press", 4 to 8),
                        Triple("0047", "Barbell Incline Bench Press", 3 to 10),
                        Triple("0426", "Dumbbell Standing Overhead Press", 3 to 10),
                        Triple("0334", "Dumbbell Lateral Raise", 3 to 12),
                        Triple("0241", "Cable Triceps Pushdown", 3 to 12),
                        Triple("0251", "Chest Dip", 3 to 10),
                    ),
                "Pull" to
                    listOf(
                        Triple("2330", "Cable Lat Pulldown", 4 to 10),
                        Triple("0027", "Barbell Bent-Over Row", 4 to 8),
                        Triple("1323", "Cable Rope Seated Row", 3 to 10),
                        Triple("0031", "Barbell Curl", 3 to 10),
                        Triple("0313", "Dumbbell Hammer Curl", 3 to 12),
                    ),
                "Legs" to
                    listOf(
                        Triple("0043", "Barbell Full Squat", 4 to 8),
                        Triple("0085", "Barbell Romanian Deadlift", 3 to 10),
                        Triple("0739", "Sled 45-Degree Leg Press", 3 to 12),
                        Triple("0585", "Lever Leg Extension", 3 to 12),
                        Triple("0586", "Lever Lying Leg Curl", 3 to 12),
                        Triple("0605", "Lever Standing Calf Raise", 4 to 15),
                    ),
            )

        expected.forEach { (routineName, rows) ->
            val routine = StarterTemplate.routines.first { it.name == routineName }
            assertEquals(rows.size, routine.exercises.size, "$routineName exercise count")
            rows.forEachIndexed { index, (ref, name, prescription) ->
                val exercise = routine.exercises[index]
                assertEquals(ref, exercise.catalogRef, "$routineName[$index] catalogue ref")
                assertEquals(name, exercise.name, "$routineName[$index] name")
                assertEquals(prescription.first, exercise.setCount, "$routineName[$index] sets")
                assertEquals(prescription.second, exercise.reps, "$routineName[$index] reps")
            }
        }
    }

    /** Contracts 13: "assigns Push Monday, Pull Wednesday, Legs Friday". */
    @Test
    fun `the starter assigns push monday pull wednesday and legs friday`() {
        assertEquals(
            listOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            StarterTemplate.routines.map { it.weekday },
        )

        val loaded = load()

        assertEquals(
            loaded.routines.first { it.name == "Push" }.routineId,
            loaded.schedule.on(Weekday.MONDAY).let { (it as ScheduledDay.Routine).routineId },
        )
        assertEquals(
            loaded.routines.first { it.name == "Pull" }.routineId,
            loaded.schedule.on(Weekday.WEDNESDAY).let { (it as ScheduledDay.Routine).routineId },
        )
        assertEquals(
            loaded.routines.first { it.name == "Legs" }.routineId,
            loaded.schedule.on(Weekday.FRIDAY).let { (it as ScheduledDay.Routine).routineId },
        )
        assertEquals(
            setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            loaded.schedule.assignedDays,
        )
    }

    /** Contracts 13: the starter is product content, not a load prescription. */
    @Test
    fun `the starter prescribes no load`() {
        load().routines.forEach { routine ->
            routine.exercises.forEach { prescription ->
                prescription.targets.forEach { target ->
                    val reps = target as SetTarget.Reps
                    assertNull(
                        reps.loadKg,
                        "${routine.name} prescribed a load, which would be a safety recommendation",
                    )
                }
            }
        }
    }

    /** Contracts 13: the content must be reviewable, so it must be well formed. */
    @Test
    fun `every starter prescription is within the plan validation bounds`() {
        load().routines.forEach { routine ->
            assertTrue(
                routine.exercises.isNotEmpty(),
                "${routine.name} has no exercises",
            )
            routine.exercises.forEach { prescription ->
                // Spec 6.2: a strength block holds 1..10 set prescriptions.
                assertTrue(
                    prescription.setCount in 1..10,
                    "${routine.name} has ${prescription.setCount} sets",
                )
                // Spec 6.2: repetitions are 1..50.
                prescription.targets.forEach { target ->
                    val reps = target as SetTarget.Reps
                    assertTrue(
                        reps.repetitions in 1..50,
                        "${routine.name} has ${reps.repetitions} reps",
                    )
                }
            }
        }
    }

    /** The starter is a reps programme, so it uses the reps default policy. */
    @Test
    fun `the starter uses the linear reps progression policy`() {
        load().routines.forEach { routine ->
            assertEquals(ProgressionPolicy.LINEAR, routine.defaultProgressionPolicy)
            routine.exercises.forEach { prescription ->
                assertEquals(1, prescription.progressionVersion)
            }
        }
    }

    // -----------------------------------------------------------------
    // Loading semantics (contracts 13)
    // -----------------------------------------------------------------

    /** Contracts 13: "creates fresh routine IDs". */
    @Test
    fun `loading the starter creates fresh routine ids`() {
        // One shared generator, as production would use: the loader must *ask*
        // for a new ID on every load rather than deriving one from the routine
        // name. Two separate counting generators would both start at zero and
        // collide for reasons that have nothing to do with the loader.
        val generator = CountingIdGenerator("starter")
        val first = StarterTemplate.load(emptyList(), generator, resolveEverything)
        val second = StarterTemplate.load(emptyList(), generator, resolveEverything)

        assertEquals(
            3,
            first.routines
                .map { it.routineId }
                .distinct()
                .size,
        )
        assertTrue(
            first.routines
                .map { it.routineId }
                .intersect(second.routines.map { it.routineId }.toSet())
                .isEmpty(),
            "Two loads produced the same routine IDs",
        )
        assertEquals(
            17,
            first.routines
                .flatMap { it.exercises }
                .map { it.prescriptionId }
                .distinct()
                .size,
            "Push 6 + Pull 5 + Legs 6 prescriptions",
        )
    }

    /** IDs come from the generator, so a load never invents one of its own. */
    @Test
    fun `every id is requested from the generator`() {
        val generator = CountingIdGenerator("starter")
        val loaded = StarterTemplate.load(emptyList(), generator, resolveEverything)

        val routineIds = loaded.routines.map { it.routineId.value }
        val prescriptionIds = loaded.routines.flatMap { it.exercises }.map { it.prescriptionId.value }

        assertTrue(
            (routineIds + prescriptionIds).all { it.startsWith("starter-") },
            "An ID did not come from the generator: ${routineIds + prescriptionIds}",
        )
        assertEquals(
            (routineIds + prescriptionIds).size,
            (routineIds + prescriptionIds).distinct().size,
            "The generator's IDs were reused",
        )
    }

    /** Every prescription ID is distinct, including across routines. */
    @Test
    fun `every prescription id is distinct`() {
        val ids = load().routines.flatMap { it.exercises }.map { it.prescriptionId }

        assertEquals(17, ids.size, "Push 6 + Pull 5 + Legs 6")
        assertEquals(ids.distinct().size, ids.size, "A prescription ID was reused")
    }

    /** Contracts 13: loading "does not overwrite existing routines". */
    @Test
    fun `loading the starter does not mutate an existing routine`() {
        // Two independently constructed but structurally equal routines. The
        // comparison is against a second instance rather than `existing.copy()`
        // because `RoutineTemplate`'s primary constructor is internal, so its
        // generated `copy()` exposes it — a call the compiler already warns
        // about and will reject outright in language version 2.3. Building the
        // expected value through the public factory keeps the test honest
        // without relying on a member that is on its way out.
        val existing =
            RoutineTemplate.of(
                routineId = RoutineId("existing-push"),
                name = "My Push",
                exercises = emptyList(),
                defaultProgressionPolicy = ProgressionPolicy.LINEAR,
                version = 1,
            )
        val before =
            RoutineTemplate.of(
                routineId = RoutineId("existing-push"),
                name = "My Push",
                exercises = emptyList(),
                defaultProgressionPolicy = ProgressionPolicy.LINEAR,
                version = 1,
            )

        val loaded = load(existing = listOf(existing))

        assertEquals(before, existing, "Loading mutated the caller's routine")
        assertTrue(
            loaded.routines.none { it.routineId == existing.routineId },
            "The starter reused an existing routine ID",
        )
        assertTrue(loaded.routines.none { it.name == existing.name })
    }

    /** Contracts 13: loading "adds routines". */
    @Test
    fun `loading the starter adds routines alongside existing ones`() {
        val existing =
            RoutineTemplate.of(
                routineId = RoutineId("existing-push"),
                name = "My Push",
                exercises = emptyList(),
                defaultProgressionPolicy = ProgressionPolicy.LINEAR,
                version = 1,
            )

        val loaded = load(existing = listOf(existing))

        assertEquals(3, loaded.routines.size, "The starter should add three routines")
        assertEquals(
            3,
            loaded.routines
                .map { it.routineId }
                .distinct()
                .size,
        )
    }

    /**
     * Contracts 13: "it does not overwrite existing routines unless the user
     * explicitly chooses schedule replacement."
     */
    @Test
    fun `an existing schedule is preserved unless replacement is chosen`() {
        val loaded = load()
        val existingRoutine = RoutineId("existing-saturday")
        val existing =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(existingRoutine),
                Weekday.SATURDAY to ScheduledDay.Routine(existingRoutine),
            )

        val merged = loaded.mergedInto(existing, replaceSchedule = false)

        assertEquals(
            ScheduledDay.Routine(existingRoutine),
            merged.on(Weekday.MONDAY),
            "An existing assignment was overwritten without consent",
        )
        assertEquals(ScheduledDay.Routine(existingRoutine), merged.on(Weekday.SATURDAY))
        // Weekdays the existing schedule left unassigned are filled from the starter.
        assertEquals(
            loaded.routines.first { it.name == "Pull" }.routineId,
            (merged.on(Weekday.WEDNESDAY) as ScheduledDay.Routine).routineId,
        )
        assertEquals(
            loaded.routines.first { it.name == "Legs" }.routineId,
            (merged.on(Weekday.FRIDAY) as ScheduledDay.Routine).routineId,
        )
    }

    /** An explicit replacement applies the starter schedule wholesale. */
    @Test
    fun `an explicitly requested replacement applies the starter schedule`() {
        val loaded = load()
        val existing =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(RoutineId("existing-monday")),
                Weekday.SATURDAY to ScheduledDay.Routine(RoutineId("existing-saturday")),
            )

        val replaced = loaded.mergedInto(existing, replaceSchedule = true)

        assertEquals(loaded.schedule, replaced)
        assertEquals(
            setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY),
            replaced.assignedDays,
        )
    }

    /** Merging into an empty schedule is just the starter schedule. */
    @Test
    fun `merging into an empty schedule yields the starter schedule`() {
        val loaded = load()

        assertEquals(loaded.schedule, loaded.mergedInto(WeeklySchedule.empty, replaceSchedule = false))
    }

    // -----------------------------------------------------------------
    // Equipment / catalogue review (contracts 13)
    // -----------------------------------------------------------------

    /**
     * Contracts 13: the starter "must be run through ... the user's available
     * equipment before offering them". An exercise the catalogue cannot resolve
     * must be skipped and reported, not silently dropped or offered anyway.
     */
    @Test
    fun `an exercise the catalogue cannot resolve is skipped and reported`() {
        val unsupported = setOf("0739", "0586")
        val loaded = load(resolve = { if (it.catalogRef in unsupported) null else ExerciseId(it.catalogRef) })

        assertEquals(
            unsupported,
            loaded.skippedExercises.map { it.catalogRef }.toSet(),
            "The skipped exercises were not reported",
        )
        loaded.routines.forEach { routine ->
            routine.exercises.forEach { prescription ->
                assertTrue(
                    prescription.exerciseId.value !in unsupported,
                    "An unresolvable exercise reached a routine",
                )
            }
        }
    }

    /** A routine with no resolvable exercises is omitted rather than left empty. */
    @Test
    fun `a routine with no resolvable exercise is omitted`() {
        val legsRefs =
            StarterTemplate.routines
                .first { it.name == "Legs" }
                .exercises
                .map { it.catalogRef }
                .toSet()

        val loaded = load(resolve = { if (it.catalogRef in legsRefs) null else ExerciseId(it.catalogRef) })

        assertEquals(listOf("Push", "Pull"), loaded.routines.map { it.name })
        assertEquals(
            setOf(Weekday.MONDAY, Weekday.WEDNESDAY),
            loaded.schedule.assignedDays,
        )

        // Omitting one routine must not cascade: Friday is left unassigned
        // rather than being handed to another routine.
        assertNull(loaded.schedule.entries[Weekday.FRIDAY], "Friday should stay unassigned")

        // Every skipped row is reported, so the UI can explain what was left
        // out instead of silently dropping content.
        assertEquals(legsRefs, loaded.skippedExercises.map { it.catalogRef }.toSet())
    }

    /** Resolved exercises keep the contract's ordering within a routine. */
    @Test
    fun `resolved exercises keep their order`() {
        val loaded = load()
        val push = loaded.routines.first { it.name == "Push" }

        assertEquals(
            listOf("0025", "0047", "0426", "0334", "0241", "0251"),
            push.exercises.map { it.exerciseId.value.removePrefix("catalogue-") },
        )
    }

    /** Loading is deterministic given the same ID generator behaviour. */
    @Test
    fun `loading is deterministic`() {
        assertEquals(load().routines.map { it.name }, load().routines.map { it.name })
        assertEquals(
            load().routines.map { it.exercises.map { e -> e.setCount } },
            load().routines.map { it.exercises.map { e -> e.setCount } },
        )
    }

    // =================================================================
    // Contracts 13: "must run them through template review"
    // =================================================================

    /**
     * Contracts 13: "These are product defaults, not individualized safety
     * recommendations. PulseCoach must run them through template review,
     * experience-level constraints, readiness rules, and the user's available
     * equipment before offering them."
     *
     * The loading tests above prove the loader *skips* what the catalogue cannot
     * offer. That is only half the clause: it says nothing about whether what
     * survives is itself a legal plan. A starter whose content was transcribed
     * correctly but whose set counts exceeded the spec 6.2 ceiling would pass
     * every content assertion and still be offered to the user as a broken
     * routine.
     *
     * So this test pushes the loaded starter through the real validator — the
     * same `PlanValidator` the rest of the app uses, not a re-implementation of
     * its rules. It is the check that closes the clause, and it is deliberately
     * written against the production validator so the starter cannot drift out
     * of compliance when the limits change.
     */
    @Test
    fun `loaded starter routines pass plan validation`() {
        val validator = PlanValidator()
        val loaded = load()

        assertEquals(3, loaded.routines.size, "All three starter routines should load")

        loaded.routines.forEach { routine ->
            val result = validator.validate(routine.toSnapshot(), ProfileContext.none)
            assertTrue(
                result.isValid,
                "${routine.name} failed validation: ${result.violationsOrEmpty()}",
            )
        }
    }

    /**
     * Contracts 13 / spec 6.2: the starter must not exceed the set-prescription
     * ceiling.
     *
     * Stated separately from the validator test above so the reason is visible
     * when it fails. A silent transcription error — `4x8` becoming `14x8` — is
     * exactly the kind of defect that survives a content-only assertion.
     */
    @Test
    fun `no starter routine exceeds the set-prescription ceiling`() {
        load().routines.forEach { routine ->
            routine.exercises.forEach { exercise ->
                assertTrue(
                    exercise.setCount in PlanLimits.MIN_SET_PRESCRIPTIONS..PlanLimits.MAX_SET_PRESCRIPTIONS,
                    "${routine.name}/${exercise.exerciseId} has ${exercise.setCount} sets",
                )
            }
        }
    }

    /**
     * Contracts 13 / spec 6.2: repetitions stay inside the legal range.
     *
     * The starter's `4x15` calf raise is the value closest to the ceiling, so a
     * transcription that turned `15` into `150` would be caught here rather than
     * at runtime.
     */
    @Test
    fun `no starter prescription exceeds the repetition ceiling`() {
        load().routines.forEach { routine ->
            routine.exercises.forEach { exercise ->
                exercise.targets.forEach { target ->
                    val reps = (target as SetTarget.Reps).repetitions
                    assertTrue(
                        reps in PlanLimits.MIN_REPETITIONS..PlanLimits.MAX_REPETITIONS,
                        "${routine.name}/${exercise.exerciseId} prescribes $reps reps",
                    )
                }
            }
        }
    }

    /**
     * Contracts 13: the starter prescribes no load.
     *
     * "These are product defaults, not individualized safety recommendations."
     * A starting weight *would* be such a recommendation, so the loader must
     * leave load unset and let the user choose. This is asserted rather than
     * assumed because a future edit could add a plausible-looking default.
     */
    @Test
    fun `no starter prescription prescribes a load`() {
        load().routines.forEach { routine ->
            routine.exercises.forEach { exercise ->
                exercise.targets.forEach { target ->
                    assertNull(
                        (target as SetTarget.Reps).loadKg,
                        "${routine.name}/${exercise.exerciseId} prescribes a starting load",
                    )
                }
            }
        }
    }

    // --- helpers ---------------------------------------------------------

    /**
     * Turns a loaded routine into a plan the validator accepts.
     *
     * One `ManualSet` block per prescription, which is the shape spec 6.2 uses
     * for strength work. The mapping is intentionally minimal: the point is to
     * exercise the starter's *content* against the production limits, not to
     * test a converter.
     */
    private fun RoutineTemplate.toSnapshot(): WorkoutPlanSnapshot =
        WorkoutPlanSnapshot.of(
            planId = PlanId("plan-${routineId.value}"),
            schemaVersion = 1,
            engineVersion = 1,
            createdAt = Instant.parse("2026-09-15T06:00:00Z"),
            title = name,
            activityType = ActivityType.STRENGTH,
            blocks =
                exercises.map { prescription ->
                    WorkoutBlock.ManualSet.of(
                        blockId = BlockId("block-${prescription.prescriptionId.value}"),
                        title = name,
                        exerciseId = prescription.exerciseId,
                        prescriptions = prescription.targets,
                        restSeconds = prescription.restAfterRoundSeconds,
                        isPerSide = prescription.isPerSide,
                    )
                },
        )
}
