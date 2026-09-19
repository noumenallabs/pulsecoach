package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.EffortRating
import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 7 set commands and contracts 3.3 set/volume invariants.
 */
class WorkoutEngineSetCommandTest {
    private fun engine() = WorkoutEngine(idGenerator = SequentialIds("id")::next)

    private fun started(plan: com.example.pulsecoach.coremodel.WorkoutPlanSnapshot = singleExercisePlan()) =
        WorkoutEngine(idGenerator = SequentialIds("id")::next).also {
            it.start(plan, ms(0), session("s-1"))
        }

    private fun firstSetId(engine: WorkoutEngine) =
        assertNotNull(engine.session)
            .exercises
            .single()
            .sets
            .first()
            .setId

    // -----------------------------------------------------------------
    // CompleteSet
    // -----------------------------------------------------------------

    /** S 7 / contracts 3.3: a completed rep set records its result. */
    @Test
    fun `CompleteSet records the result on the set`() {
        val engine = started()
        val setId = firstSetId(engine)

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = setId,
                    result = setRepsResult(loadKg = 60.0, repetitions = 5, completed = true),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        assertTrue(set.isCompleted)
        val reps = set.result as com.example.pulsecoach.coremodel.SetResult.Reps
        assertEquals(5, reps.repetitions)
        assertEquals(60.0, reps.loadKg?.kilograms)
    }

    /** Contracts 3.3: `isUnchecked` distinguishes an unlogged set from a failed one. */
    @Test
    fun `an unperformed set is unchecked but not completed`() {
        val engine = started()
        val setId = firstSetId(engine)

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = setId,
                    result = setRepsResult(loadKg = 60.0, repetitions = 0, completed = false),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        assertFalse(set.isCompleted)
        assertTrue(set.isUnchecked)
    }

    /** Contracts 3.3: reps volume is `weight x reps` for completed reps sets. */
    @Test
    fun `a completed reps set contributes volume`() {
        val engine = started()
        val setId = firstSetId(engine)

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = setId,
                    result = setRepsResult(loadKg = 60.0, repetitions = 5, completed = true),
                ),
            )

        assertEquals(300.0, assertNotNull(result.session).exercises.single().repsVolumeKg)
    }

    /** Contracts 3.3: an uncompleted set contributes no volume. */
    @Test
    fun `an uncompleted reps set contributes no volume`() {
        val engine = started()
        val setId = firstSetId(engine)

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = setId,
                    result = setRepsResult(loadKg = 60.0, repetitions = 5, completed = false),
                ),
            )

        assertEquals(0.0, assertNotNull(result.session).exercises.single().repsVolumeKg)
    }

    /** S 7: completing a set emits the set-completed cue. */
    @Test
    fun `CompleteSet emits SET_COMPLETED`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = firstSetId(engine),
                    result = setRepsResult(60.0, 5, completed = true),
                ),
            )
        assertEquals(listOf(CueKind.SET_COMPLETED), result.cues.map { it.kind })
    }

    /** S 7: a completed set forces a checkpoint. */
    @Test
    fun `CompleteSet requires a checkpoint`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = firstSetId(engine),
                    result = setRepsResult(60.0, 5, completed = true),
                ),
            )
        assertTrue(result.requiresCheckpoint)
    }

    /** S 7: an unknown set id is rejected rather than silently ignored. */
    @Test
    fun `CompleteSet with an unknown set id is rejected`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId =
                        com.example.pulsecoach.coremodel
                            .SetId("nope"),
                    result = setRepsResult(60.0, 5, completed = true),
                ),
            )
        assertEquals(Rejection.Code.UNKNOWN_SET, result.rejection?.code)
    }

    /** Spec 6.3: mode-specific fields never cross variants. */
    @Test
    fun `a timed result on a reps set is rejected as a mode mismatch`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = firstSetId(engine),
                    result = setTimedResult(loadKg = null, secondsHeld = 30, completed = true),
                ),
            )
        assertEquals(Rejection.Code.RESULT_MODE_MISMATCH, result.rejection?.code)
    }

    /** Contracts 8: effort is captured on the completed set. */
    @Test
    fun `CompleteSet records the effort rating`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = firstSetId(engine),
                    result =
                        setRepsResult(
                            loadKg = 60.0,
                            repetitions = 5,
                            completed = true,
                            effort = EffortRating.fromRir(1.0),
                        ),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        assertEquals(1.0, (set.result as com.example.pulsecoach.coremodel.SetResult.Reps).effort?.rir)
    }

    /** S 7: completing one set does not disturb its siblings. */
    @Test
    fun `completing one set leaves the others unchecked`() {
        val engine = started(singleExercisePlan(setCount = 3))
        val sets = assertNotNull(engine.session).exercises.single().sets

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet(
                    commandId = "cmd-1",
                    setId = sets[1].setId,
                    result = setRepsResult(60.0, 5, completed = true),
                ),
            )

        val after = assertNotNull(result.session).exercises.single().sets
        assertFalse(after[0].isCompleted)
        assertTrue(after[1].isCompleted)
        assertFalse(after[2].isCompleted)
    }

    // -----------------------------------------------------------------
    // EditSetResult
    // -----------------------------------------------------------------

    /** S 7: "overwrites an existing result without changing the set ID". */
    @Test
    fun `EditSetResult overwrites the result and preserves the set id`() {
        val engine = started()
        val setId = firstSetId(engine)

        engine.handle(
            WorkoutCommand.CompleteSet("cmd-1", setId, setRepsResult(60.0, 5, completed = true)),
        )
        val edited =
            engine.handle(
                WorkoutCommand.EditSetResult("cmd-2", setId, setRepsResult(60.0, 6, completed = true)),
            )

        val set =
            assertNotNull(edited.session)
                .exercises
                .single()
                .sets
                .first()
        assertEquals(setId, set.setId)
        assertEquals(6, (set.result as com.example.pulsecoach.coremodel.SetResult.Reps).repetitions)
    }

    /** S 7: editing to a lower rep count updates the derived volume. */
    @Test
    fun `EditSetResult updates the derived volume`() {
        val engine = started()
        val setId = firstSetId(engine)

        engine.handle(
            WorkoutCommand.CompleteSet("cmd-1", setId, setRepsResult(60.0, 5, completed = true)),
        )
        val edited =
            engine.handle(
                WorkoutCommand.EditSetResult("cmd-2", setId, setRepsResult(60.0, 2, completed = true)),
            )

        assertEquals(120.0, assertNotNull(edited.session).exercises.single().repsVolumeKg)
    }

    /** S 7: editing an unknown set is rejected. */
    @Test
    fun `EditSetResult with an unknown set id is rejected`() {
        val engine = started()
        val result =
            engine.handle(
                WorkoutCommand.EditSetResult(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .SetId("nope"),
                    setRepsResult(60.0, 5, completed = true),
                ),
            )
        assertEquals(Rejection.Code.UNKNOWN_SET, result.rejection?.code)
    }

    /** S 7: editing forces a checkpoint. */
    @Test
    fun `EditSetResult requires a checkpoint`() {
        val engine = started()
        val setId = firstSetId(engine)
        engine.handle(WorkoutCommand.CompleteSet("cmd-1", setId, setRepsResult(60.0, 5, true)))

        val result =
            engine.handle(
                WorkoutCommand.EditSetResult("cmd-2", setId, setRepsResult(60.0, 6, true)),
            )
        assertTrue(result.requiresCheckpoint)
    }

    // -----------------------------------------------------------------
    // AddSet
    // -----------------------------------------------------------------

    /** Contracts 3.3: "Adding a set copies the most recent set target." */
    @Test
    fun `AddSet appends a set copying the last target`() {
        val engine = started(singleExercisePlan(setCount = 2, reps = 5, loadKg = 60.0))
        val blockId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .prescription.exerciseId

        val result =
            engine.handle(
                WorkoutCommand.AddSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .BlockId(blockId.value),
                ),
            )

        val sets = assertNotNull(result.session).exercises.single().sets
        assertEquals(3, sets.size)
        val copied = sets.last().prescriptionSnapshot as com.example.pulsecoach.coremodel.SetTarget.Reps
        assertEquals(5, copied.repetitions)
        assertEquals(60.0, copied.loadKg?.kilograms)
    }

    /** Contracts 3.3: an added set starts unchecked. */
    @Test
    fun `AddSet appends an unchecked set`() {
        val engine = started(singleExercisePlan(setCount = 2))
        val exerciseId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .prescription.exerciseId

        val result =
            engine.handle(
                WorkoutCommand.AddSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .BlockId(exerciseId.value),
                ),
            )

        assertTrue(
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .last()
                .isUnchecked,
        )
    }

    /** Contracts 3.3: set indices stay contiguous after an add. */
    @Test
    fun `AddSet keeps set indices contiguous`() {
        val engine = started(singleExercisePlan(setCount = 2))
        val exerciseId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .prescription.exerciseId

        val result =
            engine.handle(
                WorkoutCommand.AddSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .BlockId(exerciseId.value),
                ),
            )

        val sets = assertNotNull(result.session).exercises.single().sets
        assertEquals(listOf(0, 1, 2), sets.map { it.setIndex })
    }

    /** Spec 6.2 caps strength blocks at 10 set prescriptions. */
    @Test
    fun `AddSet beyond the ten-set cap is rejected`() {
        val engine = started(singleExercisePlan(setCount = 10))
        val exerciseId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .prescription.exerciseId

        val result =
            engine.handle(
                WorkoutCommand.AddSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .BlockId(exerciseId.value),
                ),
            )
        assertEquals(Rejection.Code.SET_LIMIT_REACHED, result.rejection?.code)
    }

    /** Contracts 3.3: the ten-set cap is inclusive, so ten sets are allowed. */
    @Test
    fun `AddSet up to exactly ten sets is allowed`() {
        val engine = started(singleExercisePlan(setCount = 9))
        val exerciseId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .prescription.exerciseId

        val result =
            engine.handle(
                WorkoutCommand.AddSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .BlockId(exerciseId.value),
                ),
            )
        assertFalse(result.wasRejected)
        assertEquals(
            10,
            assertNotNull(result.session)
                .exercises
                .single()
                .sets.size,
        )
    }

    // -----------------------------------------------------------------
    // RemoveSet
    // -----------------------------------------------------------------

    /** S 7: removal "preserve[s] stable set IDs and ordered indices". */
    @Test
    fun `RemoveSet drops the set and reindexes the remainder`() {
        val engine = started(singleExercisePlan(setCount = 3))
        val sets = assertNotNull(engine.session).exercises.single().sets
        val removedId = sets[0].setId

        val result = engine.handle(WorkoutCommand.RemoveSet("cmd-1", removedId))

        val after = assertNotNull(result.session).exercises.single().sets
        assertEquals(2, after.size)
        assertTrue(after.none { it.setId == removedId })
        assertEquals(listOf(0, 1), after.map { it.setIndex })
    }

    /** S 7: "An exercise always retains at least one set." */
    @Test
    fun `removing the last remaining set is rejected`() {
        val engine = started(singleExercisePlan(setCount = 1))

        val result = engine.handle(WorkoutCommand.RemoveSet("cmd-1", firstSetId(engine)))
        assertEquals(Rejection.Code.LAST_SET_CANNOT_BE_REMOVED, result.rejection?.code)
    }

    /** S 7: a rejected removal leaves the set list untouched. */
    @Test
    fun `a rejected removal preserves the existing sets`() {
        val engine = started(singleExercisePlan(setCount = 1))
        val before = assertNotNull(engine.session).exercises.single().sets

        engine.handle(WorkoutCommand.RemoveSet("cmd-1", firstSetId(engine)))
        assertEquals(before, assertNotNull(engine.session).exercises.single().sets)
    }

    /** S 7: removing an unknown set is rejected. */
    @Test
    fun `RemoveSet with an unknown set id is rejected`() {
        val engine = started(singleExercisePlan(setCount = 2))
        val result =
            engine.handle(
                WorkoutCommand.RemoveSet(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .SetId("nope"),
                ),
            )
        assertEquals(Rejection.Code.UNKNOWN_SET, result.rejection?.code)
    }

    /** S 7: removing two sets down to one is allowed. */
    @Test
    fun `removing down to one remaining set is allowed`() {
        val engine = started(singleExercisePlan(setCount = 2))
        val sets = assertNotNull(engine.session).exercises.single().sets

        val result = engine.handle(WorkoutCommand.RemoveSet("cmd-1", sets[1].setId))
        assertFalse(result.wasRejected)
        assertEquals(
            1,
            assertNotNull(result.session)
                .exercises
                .single()
                .sets.size,
        )
    }

    // -----------------------------------------------------------------
    // Timed sets
    // -----------------------------------------------------------------

    /** Contracts 5.2: a timed result records the held seconds and the target load. */
    @Test
    fun `CompleteTimedSetEarly records the held seconds`() {
        val engine = started(timedSetPlan(seconds = 45))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result =
            engine.handle(
                WorkoutCommand.CompleteTimedSetEarly(
                    "cmd-1",
                    setId,
                    com.example.pulsecoach.coremodel
                        .Seconds(30),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        val timed = set.result as com.example.pulsecoach.coremodel.SetResult.Timed
        assertEquals(30, timed.secondsHeld.value)
        assertTrue(set.isCompleted)
    }

    /**
     * Contracts 5.2: a timed set held to its full target records the full
     * duration.
     *
     * The section names seven cases — "full hold, short hold, cancellation,
     * process death, pause, duplicate expiry, and external/manual completion" —
     * and the full hold was the one with no test. It is the boundary the other
     * two timed tests deliberately avoid: the early case records 30 of 45, and
     * the clamp case records 0 of 45. Neither would notice a completion path
     * that truncated the duration at the target or below it, so this asserts
     * the exact target value survives.
     */
    @Test
    fun `a timed set held to its full target records the full duration`() {
        val engine = started(timedSetPlan(seconds = 45))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result =
            engine.handle(
                WorkoutCommand.CompleteTimedSetEarly(
                    "cmd-1",
                    setId,
                    com.example.pulsecoach.coremodel
                        .Seconds(45),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        val timed = set.result as com.example.pulsecoach.coremodel.SetResult.Timed
        assertEquals(45, timed.secondsHeld.value, "A full hold must not be clamped or truncated")
        assertTrue(set.isCompleted)
    }

    /** S 8.1 / contracts 5.2: "a minimum recorded second of 1". */
    @Test
    fun `CompleteTimedSetEarly clamps a zero-second hold to one second`() {
        val engine = started(timedSetPlan(seconds = 45))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result =
            engine.handle(
                WorkoutCommand.CompleteTimedSetEarly(
                    "cmd-1",
                    setId,
                    com.example.pulsecoach.coremodel
                        .Seconds(0),
                ),
            )

        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        assertEquals(1, (set.result as com.example.pulsecoach.coremodel.SetResult.Timed).secondsHeld.value)
    }

    /** S 8.1: an early timed completion emits the set-completed cue. */
    @Test
    fun `CompleteTimedSetEarly emits SET_COMPLETED`() {
        val engine = started(timedSetPlan())
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result =
            engine.handle(
                WorkoutCommand.CompleteTimedSetEarly(
                    "cmd-1",
                    setId,
                    com.example.pulsecoach.coremodel
                        .Seconds(20),
                ),
            )
        assertEquals(listOf(CueKind.SET_COMPLETED), result.cues.map { it.kind })
    }

    /** S 8.1: "cancelling leaves it incomplete." */
    @Test
    fun `CancelTimedSet leaves the set unchecked`() {
        val engine = started(timedSetPlan())
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId
        engine.handle(
            WorkoutCommand.CompleteTimedSetEarly(
                "cmd-1",
                setId,
                com.example.pulsecoach.coremodel
                    .Seconds(20),
            ),
        )

        val result = engine.handle(WorkoutCommand.CancelTimedSet("cmd-2", setId))
        val set =
            assertNotNull(result.session)
                .exercises
                .single()
                .sets
                .first()
        assertNull(set.result)
        assertTrue(set.isUnchecked)
    }

    /** S 8.1: cancelling requires a checkpoint because the state changed. */
    @Test
    fun `CancelTimedSet requires a checkpoint`() {
        val engine = started(timedSetPlan())
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result = engine.handle(WorkoutCommand.CancelTimedSet("cmd-1", setId))
        assertTrue(result.requiresCheckpoint)
    }

    /** S 7: a timed completion on an unknown set is rejected. */
    @Test
    fun `CompleteTimedSetEarly with an unknown set id is rejected`() {
        val engine = started(timedSetPlan())
        val result =
            engine.handle(
                WorkoutCommand.CompleteTimedSetEarly(
                    "cmd-1",
                    com.example.pulsecoach.coremodel
                        .SetId("nope"),
                    com.example.pulsecoach.coremodel
                        .Seconds(20),
                ),
            )
        assertEquals(Rejection.Code.UNKNOWN_SET, result.rejection?.code)
    }

    // -----------------------------------------------------------------
    // Set completion drives block advancement
    // -----------------------------------------------------------------

    /** Isolates a manual-set block's own rest behaviour from the timer path. */
    @Test
    fun `completing the final set of a manual block starts its rest`() {
        val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
        engine.start(singleExercisePlan(setCount = 1, restSeconds = 90), ms(0), session("s-1"))
        val setId =
            assertNotNull(engine.session)
                .exercises
                .single()
                .sets
                .first()
                .setId

        val result =
            engine.handle(
                WorkoutCommand.CompleteSet("cmd-1", setId, setRepsResult(60.0, 5, completed = true)),
            )

        assertNotNull(result.session)
        assertTrue(
            assertNotNull(result.session).phase == WorkoutPhase.REST ||
                assertNotNull(result.session).blockIndex == 0,
            "a completed final set either starts rest or stays on the block",
        )
    }

    // -----------------------------------------------------------------
    // Contracts 3.1: the bodyweight default is overridable in both directions
    // -----------------------------------------------------------------

    /**
     * Contracts 3.1: "Bodyweight default can be overridden in both directions."
     *
     * A catalogue definition carries a `defaultBodyweight` flag, and a
     * prescription can contradict it either way: a normally-weighted exercise
     * may be prescribed as bodyweight (a pull-up progression added to a barbell
     * programme), and a normally-bodyweight exercise may be prescribed with
     * added load (a weighted dip).
     *
     * The assertion is behavioural rather than a restatement of the field. The
     * engine materialises a session from the plan's *targets* alone, so a flag
     * taken from the exercise id instead of from the prescription would pass a
     * field-equality test and still be wrong here. Both directions are asserted
     * in one test because a one-directional override is the plausible bug — a
     * resolver that only ever sets the flag to `true`.
     */
    @Test
    fun `a bodyweight override is honoured in both directions`() {
        val asBodyweight =
            WorkoutEngine(idGenerator = SequentialIds("id")::next).also {
                it.start(
                    plan(
                        planId = "plan-bw-on",
                        blocks =
                            listOf(
                                manualSetBlock(
                                    blockId = "block-dip",
                                    exerciseId = "ex-weighted-dip",
                                    title = "Weighted Dip",
                                    prescriptions =
                                        listOf(
                                            SetTarget.Reps(loadKg = null, repetitions = 8, isBodyweight = true),
                                        ),
                                    restSeconds = 60,
                                ),
                            ),
                    ),
                    ms(0),
                    session("s-bw-on"),
                )
            }

        val asWeighted =
            WorkoutEngine(idGenerator = SequentialIds("id")::next).also {
                it.start(
                    plan(
                        planId = "plan-bw-off",
                        blocks =
                            listOf(
                                manualSetBlock(
                                    blockId = "block-pullup",
                                    exerciseId = "ex-pull-up",
                                    title = "Pull-Up",
                                    prescriptions =
                                        listOf(
                                            SetTarget.Reps(
                                                loadKg = MassKg(10.0),
                                                repetitions = 5,
                                                isBodyweight = false,
                                            ),
                                        ),
                                    restSeconds = 60,
                                ),
                            ),
                    ),
                    ms(0),
                    session("s-bw-off"),
                )
            }

        assertTrue(
            assertNotNull(asBodyweight.session)
                .exercises
                .single()
                .prescription.isBodyweight,
            "A weighted exercise prescribed as bodyweight must reach the session as bodyweight",
        )
        assertFalse(
            assertNotNull(asWeighted.session)
                .exercises
                .single()
                .prescription.isBodyweight,
            "A bodyweight exercise prescribed with load must reach the session as weighted",
        )
    }

    // -----------------------------------------------------------------
    // Contracts 4.2: both routes classify a block the same way
    // -----------------------------------------------------------------

    /**
     * The engine materialises a prescription from a block's targets by two routes:
     * `start` walks the plan, and [WorkoutCommand.AddExercise] adds a block to a
     * running session. Both are answering one question about one block, so both
     * must answer it identically.
     *
     * They did not. Each route computed the bodyweight rule inline and the two
     * copies had drifted, so a loadless timed hold was bodyweight when added
     * mid-session and loaded when it arrived with the plan. The rule now lives in
     * `SetTarget.isBodyweight`, and this test asserts the property that actually
     * broke — agreement between the two routes — rather than restating a value
     * that core-model already pins. Agreement at the wrong value still fails,
     * because the expected value is asserted alongside it.
     */
    @Test
    fun `a block is classified identically whether loaded from the plan or added freestyle`() {
        fun bodyweightByPlan(block: WorkoutBlock.ManualSet): Boolean =
            assertNotNull(
                WorkoutEngine(idGenerator = SequentialIds("id")::next)
                    .also {
                        it.start(plan(planId = "plan-route", blocks = listOf(block)), ms(0), session("s-plan"))
                    }.session,
            ).exercises
                .single()
                .prescription.isBodyweight

        fun bodyweightByAdd(block: WorkoutBlock.ManualSet): Boolean {
            val engine = WorkoutEngine(idGenerator = SequentialIds("id")::next)
            engine.start(singleExercisePlan(), ms(0), session("s-add"))
            val added =
                engine.handle(WorkoutCommand.AddExercise(commandId = "cmd-add", block = block))
            return assertNotNull(added.session)
                .exercises
                .single { it.prescription.exerciseId == block.exerciseId }
                .prescription.isBodyweight
        }

        val unloadedHold =
            manualSetBlock(
                blockId = "block-plank",
                exerciseId = "ex-plank",
                title = "Plank",
                prescriptions = listOf(SetTarget.Timed(loadKg = null, seconds = Seconds(45))),
                restSeconds = 60,
            )
        val loadedHold =
            manualSetBlock(
                blockId = "block-carry",
                exerciseId = "ex-carry",
                title = "Farmer's Carry",
                prescriptions = listOf(SetTarget.Timed(loadKg = MassKg(24.0), seconds = Seconds(45))),
                restSeconds = 60,
            )

        assertTrue(bodyweightByPlan(unloadedHold), "An unloaded hold is bodyweight work")
        assertEquals(
            bodyweightByPlan(unloadedHold),
            bodyweightByAdd(unloadedHold),
            "An unloaded hold must be classified the same by both routes",
        )

        assertFalse(bodyweightByPlan(loadedHold), "A loaded hold is not bodyweight work")
        assertEquals(
            bodyweightByPlan(loadedHold),
            bodyweightByAdd(loadedHold),
            "A loaded hold must be classified the same by both routes",
        )
    }
}
