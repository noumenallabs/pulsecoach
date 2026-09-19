package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.ActivityType
import com.example.pulsecoach.coremodel.BlockId
import com.example.pulsecoach.coremodel.ElapsedMillis
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.PhaseKind
import com.example.pulsecoach.coremodel.PlanId
import com.example.pulsecoach.coremodel.SafetyConfiguration
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SessionId
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutPlanSnapshot
import java.time.Instant

/**
 * Shared builders for the Phase 3 engine tests.
 *
 * The engine takes an injected id generator so tests get readable, stable
 * identifiers instead of ULIDs; a monotonically increasing counter also makes
 * "a new set got a new id" assertions trivial.
 */
internal class SequentialIds(
    private val prefix: String = "id",
) {
    private var counter = 0

    fun next(): String = "$prefix-${++counter}"
}

/** A deterministic plan builder: three straight sets of one exercise. */
internal fun singleExercisePlan(
    setCount: Int = 3,
    reps: Int = 5,
    loadKg: Double = 60.0,
    restSeconds: Int = 90,
    planId: String = "plan-1",
): WorkoutPlanSnapshot =
    plan(
        planId = planId,
        blocks =
            listOf(
                manualSetBlock(
                    blockId = "block-1",
                    exerciseId = "ex-bench",
                    title = "Bench Press",
                    prescriptions = List(setCount) { repsTarget(loadKg, reps) },
                    restSeconds = restSeconds,
                ),
            ),
    )

/** Two sequential (non-superset) manual-set blocks. */
internal fun twoBlockPlan(restSeconds: Int = 60): WorkoutPlanSnapshot =
    plan(
        planId = "plan-2",
        blocks =
            listOf(
                manualSetBlock(
                    blockId = "block-1",
                    exerciseId = "ex-bench",
                    title = "Bench Press",
                    prescriptions = listOf(repsTarget(60.0, 5)),
                    restSeconds = restSeconds,
                ),
                manualSetBlock(
                    blockId = "block-2",
                    exerciseId = "ex-row",
                    title = "Barbell Row",
                    prescriptions = listOf(repsTarget(50.0, 8)),
                    restSeconds = restSeconds,
                ),
            ),
    )

/** Two adjacent blocks sharing a superset group id (contracts 10). */
internal fun supersetPlan(restAfterRoundSeconds: Int = 90): WorkoutPlanSnapshot =
    plan(
        planId = "plan-superset",
        blocks =
            listOf(
                manualSetBlock(
                    blockId = "block-1",
                    exerciseId = "ex-bench",
                    title = "Bench Press",
                    prescriptions = listOf(repsTarget(60.0, 5)),
                    restSeconds = 90,
                    supersetGroupId = "ss-1",
                    restAfterRoundSeconds = restAfterRoundSeconds,
                ),
                manualSetBlock(
                    blockId = "block-2",
                    exerciseId = "ex-row",
                    title = "Barbell Row",
                    prescriptions = listOf(repsTarget(50.0, 8)),
                    restSeconds = 90,
                    supersetGroupId = "ss-1",
                    restAfterRoundSeconds = restAfterRoundSeconds,
                ),
            ),
    )

/** A timed warmup, an interval block, and a timed cooldown. */
internal fun intervalPlan(): WorkoutPlanSnapshot =
    plan(
        planId = "plan-interval",
        blocks =
            listOf(
                WorkoutBlock.Timed(
                    blockId = BlockId("block-warmup"),
                    title = "Warmup",
                    phase = PhaseKind.WARMUP,
                    durationSeconds = Seconds(300),
                ),
                WorkoutBlock.RepeatedInterval(
                    blockId = BlockId("block-intervals"),
                    title = "Intervals",
                    repetitions = 3,
                    workSeconds = Seconds(30),
                    restSeconds = Seconds(60),
                ),
                WorkoutBlock.Timed(
                    blockId = BlockId("block-cooldown"),
                    title = "Cooldown",
                    phase = PhaseKind.COOLDOWN,
                    durationSeconds = Seconds(180),
                ),
            ),
    )

/** A timed-set plan used for the timed-set command tests. */
internal fun timedSetPlan(
    seconds: Int = 45,
    setCount: Int = 2,
): WorkoutPlanSnapshot =
    plan(
        planId = "plan-timed",
        blocks =
            listOf(
                manualSetBlock(
                    blockId = "block-plank",
                    exerciseId = "ex-plank",
                    title = "Plank",
                    prescriptions = List(setCount) { SetTarget.Timed(loadKg = null, seconds = Seconds(seconds)) },
                    restSeconds = 60,
                ),
            ),
    )

/** An empty plan, used to prove `start` rejects a blockless snapshot. */
internal fun emptyPlan(): WorkoutPlanSnapshot = plan(planId = "plan-empty", blocks = emptyList())

internal fun plan(
    planId: String,
    blocks: List<WorkoutBlock>,
): WorkoutPlanSnapshot =
    WorkoutPlanSnapshot.of(
        planId = PlanId(planId),
        schemaVersion = 1,
        engineVersion = 1,
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        title = "Test Plan",
        activityType = ActivityType.STRENGTH,
        blocks = blocks,
        safety = SafetyConfiguration.none,
    )

internal fun manualSetBlock(
    blockId: String,
    exerciseId: String,
    title: String,
    prescriptions: List<SetTarget>,
    restSeconds: Int,
    isPerSide: Boolean = false,
    supersetGroupId: String? = null,
    restAfterRoundSeconds: Int? = null,
): WorkoutBlock.ManualSet =
    WorkoutBlock.ManualSet.of(
        blockId = BlockId(blockId),
        title = title,
        exerciseId = ExerciseId(exerciseId),
        prescriptions = prescriptions,
        restSeconds = Seconds(restSeconds),
        isPerSide = isPerSide,
        supersetGroupId = supersetGroupId,
        restAfterRoundSeconds = restAfterRoundSeconds?.let { Seconds(it) },
    )

internal fun repsTarget(
    loadKg: Double?,
    reps: Int,
): SetTarget.Reps = SetTarget.Reps(loadKg = loadKg?.let { MassKg(it) }, repetitions = reps)

internal fun ms(value: Long): ElapsedMillis = ElapsedMillis(value)

internal fun sec(value: Int): ElapsedMillis = ElapsedMillis(value.toLong() * 1000L)

internal fun session(id: String): SessionId = SessionId(id)
