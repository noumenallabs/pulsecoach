package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.BlockId
import com.example.pulsecoach.coremodel.EffortRating
import com.example.pulsecoach.coremodel.ElapsedMillis
import com.example.pulsecoach.coremodel.MassKg
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetId
import com.example.pulsecoach.coremodel.SetResult
import com.example.pulsecoach.coremodel.SetTarget

/**
 * Workout commands.
 *
 * Spec 7 lists the native workout events. Every event carries a command ID so
 * that duplicates are idempotent (spec 7: "duplicate commands are idempotent
 * by command ID").
 *
 * Commands are a sealed hierarchy so the reducer must handle every one and a
 * new command cannot be added without the compiler flagging the reducer.
 */
sealed interface WorkoutCommand {
    /** Every command is identified so a redelivery can be recognised. */
    val commandId: String

    /** Spec 7: begin a session from an accepted plan. */
    data class StartSession(
        override val commandId: String,
    ) : WorkoutCommand

    /** Spec 7 / spec 8.1: pause the running session; timers stop counting. */
    data class PauseSession(
        override val commandId: String,
    ) : WorkoutCommand

    data class ResumeSession(
        override val commandId: String,
    ) : WorkoutCommand

    /** Spec 7 / contracts 4: record a manual set result. */
    data class CompleteSet(
        override val commandId: String,
        val setId: SetId,
        val result: SetResult,
    ) : WorkoutCommand

    /** Spec 7: overwrite an existing set result without changing its identity. */
    data class EditSetResult(
        override val commandId: String,
        val setId: SetId,
        val result: SetResult,
    ) : WorkoutCommand

    /** Contracts 3.3: "Adding a set copies the most recent set target." */
    data class AddSet(
        override val commandId: String,
        val blockId: BlockId,
    ) : WorkoutCommand

    /** Spec 7: removal may not reduce an exercise below one set. */
    data class RemoveSet(
        override val commandId: String,
        val setId: SetId,
    ) : WorkoutCommand

    /** Spec 8.1 / contracts 5.2: record the actual held time, minimum 1 second. */
    data class CompleteTimedSetEarly(
        override val commandId: String,
        val setId: SetId,
        val secondsHeld: Seconds,
    ) : WorkoutCommand

    /** Spec 8.1: cancelling a timed set leaves it incomplete. */
    data class CancelTimedSet(
        override val commandId: String,
        val setId: SetId,
    ) : WorkoutCommand

    /** Spec 8.1: rest controls allow +15 seconds. */
    data class ExtendRest(
        override val commandId: String,
        val seconds: Seconds = Seconds(15),
    ) : WorkoutCommand

    /** Spec 8.1: rest controls allow -15 seconds. */
    data class ReduceRest(
        override val commandId: String,
        val seconds: Seconds = Seconds(15),
    ) : WorkoutCommand

    /** Spec 8.1: skip the remainder of the rest block. */
    data class SkipRest(
        override val commandId: String,
    ) : WorkoutCommand

    /** Spec 7: advance exactly one block. */
    data class SkipBlock(
        override val commandId: String,
    ) : WorkoutCommand

    /** Contracts 4.2: freestyle sessions allow adding exercises while active. */
    data class AddExercise(
        override val commandId: String,
        val block: com.example.pulsecoach.coremodel.WorkoutBlock.ManualSet,
    ) : WorkoutCommand

    /**
     * Spec 7: "EndWorkout wins over pending timer and metric events."
     * `confirmedIncomplete` records the user's acknowledgement of the
     * unchecked-set confirmation required by spec 7 and spec 20.20.
     */
    data class EndWorkout(
        override val commandId: String,
        val confirmedIncomplete: Boolean = false,
    ) : WorkoutCommand

    /** Spec 7: "aborting preserves the partial session instead of deleting it." */
    data class AbortWorkout(
        override val commandId: String,
        val confirmed: Boolean = true,
    ) : WorkoutCommand
}

/** Convenience constructors used by the UI layer. */
fun pauseSession(commandId: String): WorkoutCommand = WorkoutCommand.PauseSession(commandId)

fun setRepsResult(
    loadKg: Double?,
    repetitions: Int,
    completed: Boolean,
    effort: EffortRating? = null,
): SetResult =
    SetResult.Reps(
        loadKg = loadKg?.let { MassKg(it) },
        repetitions = repetitions,
        effort = effort,
        completed = completed,
    )

fun setTimedResult(
    loadKg: Double?,
    secondsHeld: Int,
    completed: Boolean,
): SetResult =
    SetResult.Timed(
        loadKg = loadKg?.let { MassKg(it) },
        secondsHeld = Seconds(secondsHeld),
        completed = completed,
    )

fun setCardioResult(
    minutes: Double,
    speedKph: Double?,
    completed: Boolean,
): SetResult =
    SetResult.Cardio(
        minutes = minutes,
        speedKph =
            speedKph?.let {
                com.example.pulsecoach.coremodel
                    .SpeedKph(it)
            },
        completed = completed,
    )
