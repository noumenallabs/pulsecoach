package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.ActiveSession
import com.example.pulsecoach.coremodel.BlockId
import com.example.pulsecoach.coremodel.ElapsedMillis
import com.example.pulsecoach.coremodel.ExerciseId
import com.example.pulsecoach.coremodel.ExercisePrescription
import com.example.pulsecoach.coremodel.LoggedSet
import com.example.pulsecoach.coremodel.PhaseKind
import com.example.pulsecoach.coremodel.PrescriptionId
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SessionExerciseSnapshot
import com.example.pulsecoach.coremodel.SessionId
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.coremodel.SetId
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.SetResult
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.WorkoutBlock
import com.example.pulsecoach.coremodel.WorkoutClock
import com.example.pulsecoach.coremodel.WorkoutPhase
import com.example.pulsecoach.coremodel.WorkoutPlanSnapshot

/**
 * The pure workout state machine.
 *
 * Spec 5.2 requires `core-engine` to have "no Android, database, network,
 * clock, or Text-to-Speech dependency", so every rule here is expressed over
 * the injected [WorkoutClock] and immutable model types.
 *
 * Spec 7 rules honoured throughout:
 * - events are processed serially;
 * - each accepted event increments `lastEventSequence`;
 * - duplicate commands are idempotent by command ID;
 * - `EndWorkout` wins over pending timer and metric events;
 * - a completed or aborted session cannot return to active.
 */
class WorkoutEngine(
    private val idGenerator: () -> String,
    private val schemaVersion: Int = 1,
    private val engineVersion: Int = 1,
) {
    /** Command identifiers already applied, for idempotency (spec 7). */
    private val appliedCommandIds = LinkedHashSet<String>()

    /** The current session, or null before a start. */
    var session: ActiveSession? = null
        private set

    /**
     * The most recent monotonic observation.
     *
     * Pause and resume need the current instant to account for the paused
     * span, but they arrive as commands with no timestamp. The caller supplies
     * it through [tick] or [noteBoundary]; until then the phase anchor is the
     * best available estimate.
     */
    private var lastKnownElapsed: ElapsedMillis = ElapsedMillis(0)

    /** A pool of pre-created cue identifiers so tests are deterministic. */
    private var cueSequence: Long = 0

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    /**
     * Spec 4.3.3: "The watch persists the session before entering the first
     * active block." The returned result therefore has
     * `requiresCheckpoint = true`.
     */
    fun start(
        plan: WorkoutPlanSnapshot,
        nowElapsedMs: ElapsedMillis,
        sessionId: SessionId = SessionId(idGenerator()),
    ): EngineResult {
        if (session != null) {
            return rejected(Rejection.Code.SESSION_ALREADY_STARTED, "a session is already running")
        }

        val firstBlock =
            plan.blocks.firstOrNull()
                ?: return rejected(Rejection.Code.UNKNOWN_BLOCK, "the plan has no blocks")

        val exercises = buildInitialExercises(plan, sessionId)

        val started =
            ActiveSession(
                sessionId = sessionId,
                plan = plan,
                status = SessionStatus.ACTIVE,
                blockIndex = 0,
                repetitionIndex = if (firstBlock is WorkoutBlock.RepeatedInterval) 0 else null,
                phase = phaseFor(firstBlock),
                phaseStartedElapsedMs = nowElapsedMs,
                pausedDurationMs = ElapsedMillis(0),
                lastEventSequence = 1,
                exercises = exercises,
            )

        session = started
        lastKnownElapsed = nowElapsedMs

        return EngineResult(
            session = started,
            cues =
                listOf(
                    cueFor(started, com.example.pulsecoach.coremodel.CueKind.WORKOUT_STARTED),
                    cueFor(started, com.example.pulsecoach.coremodel.CueKind.BLOCK_STARTED),
                ),
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /**
     * Spec 5.3: `restore(snapshot)` must reproduce the identical in-flight
     * state.
     *
     * Spec 7: restoring "recomputes remaining time from the persisted
     * monotonic checkpoint where valid and otherwise pauses for user
     * confirmation."
     */
    fun restore(
        snapshot: ActiveSession,
        nowElapsedMs: ElapsedMillis,
    ): EngineResult {
        // A snapshot from the future relative to the supplied clock cannot be
        // reconciled, so the session is presented paused for confirmation
        // rather than silently resuming with invented remaining time.
        val invalidCheckpoint = snapshot.phaseStartedElapsedMs.value > nowElapsedMs.value
        lastKnownElapsed = nowElapsedMs

        if (invalidCheckpoint) {
            val paused =
                snapshot.copy(
                    status = SessionStatus.PAUSED,
                    pausedAtElapsedMs = nowElapsedMs,
                    lastEventSequence = snapshot.lastEventSequence + 1,
                )
            session = paused
            return EngineResult(
                session = paused,
                mutated = true,
                requiresCheckpoint = true,
                pendingConfirmation =
                    PendingConfirmation(
                        code = PendingConfirmation.Code.RESTORE_NEEDS_CONFIRMATION,
                        uncheckedSetCount = countUncheckedSets(paused),
                        message =
                            "The saved checkpoint is not usable on the current clock. " +
                                "Resume manually to continue.",
                    ),
            )
        }

        session = snapshot
        return EngineResult(session = snapshot, mutated = false)
    }

    /** Spec 7: a completed or aborted session cannot return to active. */
    fun isTerminal(): Boolean = session?.let { TransitionRules.isTerminal(it.status) } == true

    // ---------------------------------------------------------------------
    // Command dispatch
    // ---------------------------------------------------------------------

    fun handle(command: WorkoutCommand): EngineResult {
        val current = session ?: return rejected(Rejection.Code.NO_ACTIVE_SESSION)

        // Spec 7: "duplicate commands are idempotent by command ID". A repeat
        // of an already applied command is a no-op rather than an error.
        if (command.commandId in appliedCommandIds) {
            return EngineResult(session = current, mutated = false)
        }

        val result = dispatch(command, current)

        if (result.mutated && result.session != null) {
            appliedCommandIds += command.commandId
            val sequence = session!!.lastEventSequence + 1
            session = result.session.copy(lastEventSequence = sequence)
            return result.copy(session = session)
        }
        return result
    }

    private fun dispatch(
        command: WorkoutCommand,
        current: ActiveSession,
    ): EngineResult =
        when (command) {
            is WorkoutCommand.StartSession -> {
                EngineResult(
                    session = current,
                    rejection = null,
                    mutated = false,
                )
            }

            is WorkoutCommand.PauseSession -> {
                pause(current, lastKnownElapsed)
            }

            is WorkoutCommand.ResumeSession -> {
                resume(current, lastKnownElapsed)
            }

            is WorkoutCommand.CompleteSet -> {
                completeSet(command, current)
            }

            is WorkoutCommand.EditSetResult -> {
                editSetResult(command, current)
            }

            is WorkoutCommand.AddSet -> {
                addSet(command, current)
            }

            is WorkoutCommand.RemoveSet -> {
                removeSet(command, current)
            }

            is WorkoutCommand.CompleteTimedSetEarly -> {
                completeTimedEarly(command, current)
            }

            is WorkoutCommand.CancelTimedSet -> {
                cancelTimedSet(command, current)
            }

            is WorkoutCommand.ExtendRest -> {
                extendRest(command, current)
            }

            is WorkoutCommand.ReduceRest -> {
                reduceRest(command, current)
            }

            is WorkoutCommand.SkipRest -> {
                skipRest(command, current)
            }

            is WorkoutCommand.SkipBlock -> {
                advanceBlock(current, reason = "skip")
            }

            is WorkoutCommand.AddExercise -> {
                addExercise(command, current)
            }

            is WorkoutCommand.EndWorkout -> {
                endWorkout(command, current)
            }

            is WorkoutCommand.AbortWorkout -> {
                abort(command, current)
            }
        }

    // ---------------------------------------------------------------------
    // Pause and resume
    // ---------------------------------------------------------------------

    private fun pause(
        current: ActiveSession,
        nowElapsedMs: ElapsedMillis,
    ): EngineResult {
        if (!TransitionRules.isAllowed(current.status, SessionStatus.PAUSED)) {
            return rejectedFor(current, Rejection.Code.INVALID_TRANSITION, "cannot pause from ${current.status}")
        }
        // Record when the pause began so resume can account for the span.
        val paused =
            current.copy(
                status = SessionStatus.PAUSED,
                pausedAtElapsedMs = nowElapsedMs,
            )
        return EngineResult(
            session = paused,
            mutated = true,
            // Spec 7: checkpoint after pause.
            requiresCheckpoint = true,
        )
    }

    /**
     * Spec 7: "pause/resume elapsed-time accounting" must be exact.
     *
     * The paused span is folded into `pausedDurationMs`, which the remaining
     * time formula subtracts, so the remaining time after resuming equals the
     * remaining time at the moment of pausing.
     */
    private fun resume(
        current: ActiveSession,
        nowElapsedMs: ElapsedMillis,
    ): EngineResult {
        if (!TransitionRules.isAllowed(current.status, SessionStatus.ACTIVE)) {
            return rejectedFor(current, Rejection.Code.INVALID_TRANSITION, "cannot resume from ${current.status}")
        }
        val pausedAt = current.pausedAtElapsedMs
        val pausedFor =
            pausedAt
                ?.let { (nowElapsedMs - it).coerceAtLeastZero() }
                ?: ElapsedMillis(0)

        val resumed =
            current.copy(
                status = SessionStatus.ACTIVE,
                pausedDurationMs = current.pausedDurationMs + pausedFor,
                pausedAtElapsedMs = null,
            )

        return EngineResult(
            session = resumed,
            cues = listOf(cueFor(resumed, com.example.pulsecoach.coremodel.CueKind.WORKOUT_RESUMED)),
            mutated = true,
            // Spec 7: checkpoint after resume.
            requiresCheckpoint = true,
        )
    }

    // ---------------------------------------------------------------------
    // Timer evaluation
    // ---------------------------------------------------------------------

    /**
     * Advances the session so that every elapsed boundary has been crossed.
     *
     * Contract 11: "Cue scheduling is an engine result, not a UI interval
     * callback." The caller supplies the current time and receives the state
     * plus every cue that fell due.
     *
     * Spec 7: "block transitions are driven by elapsed monotonic time".
     */
    fun tick(nowElapsedMs: ElapsedMillis): EngineResult {
        val current = session ?: return rejected(Rejection.Code.NO_ACTIVE_SESSION)
        lastKnownElapsed = nowElapsedMs

        // A paused session does not advance (spec 7).
        if (current.status != SessionStatus.ACTIVE) {
            return EngineResult(session = current, mutated = false)
        }

        var working = current
        val cues = mutableListOf<com.example.pulsecoach.coremodel.CueEvent>()
        var mutated = false

        // Bound the loop so a pathological plan cannot spin forever.
        var guard = 0
        while (guard++ < 512) {
            val block = working.currentBlock ?: break
            val remaining = remainingInPhase(working, nowElapsedMs)

            if (remaining.value > 0L) {
                cues += countdownCuesFor(working, remaining)
                break
            }

            // Spec 9.4/7: a FREE or timed block that reached its end advances.
            val advanced = advanceBlock(working, reason = "timer")
            if (advanced.session == null || !advanced.mutated) break

            working = advanced.session
            cues += advanced.cues
            mutated = true

            if (working.phase == WorkoutPhase.FINISHED) break
        }

        if (!mutated && cues.isEmpty()) {
            return EngineResult(session = current, mutated = false)
        }

        if (mutated) {
            session = working.copy(lastEventSequence = working.lastEventSequence + 1)
            working = session!!
        }

        return EngineResult(
            session = working,
            cues = cues,
            mutated = mutated,
            requiresCheckpoint = true,
        )
    }

    /**
     * Spec 7: remaining time is `phaseDuration - (now - phaseStart - paused)`.
     *
     * Spec 8.1: "Remaining rest may not become negative."
     *
     * A manual-set work phase has no intrinsic duration (it ends on user
     * action), so its remaining time is reported as zero and the engine
     * advances only in response to commands.
     */
    fun remainingInPhase(
        session: ActiveSession,
        nowElapsedMs: ElapsedMillis,
    ): ElapsedMillis {
        // A manual-set work phase has no intrinsic duration, so it has no
        // remaining time and advances only on an explicit command.
        if (phaseDuration(session).value == 0L) return ElapsedMillis(0)

        val total = phaseDuration(session) + session.restExtensionMs
        val elapsed = (nowElapsedMs - session.phaseStartedElapsedMs - session.pausedDurationMs)
        return (total - elapsed).coerceAtLeastZero()
    }

    /** The total duration of the session's current phase, for progress display. */
    fun phaseDuration(session: ActiveSession): ElapsedMillis {
        val block = session.currentBlock ?: return ElapsedMillis(0)
        return when (block) {
            is WorkoutBlock.Timed -> {
                block.durationSeconds.toElapsed()
            }

            is WorkoutBlock.RepeatedInterval -> {
                when (session.phase) {
                    WorkoutPhase.WORK -> block.workSeconds.toElapsed()
                    WorkoutPhase.REST -> block.restSeconds.toElapsed()
                    else -> ElapsedMillis(0)
                }
            }

            is WorkoutBlock.ManualSet -> {
                when (session.phase) {
                    // A manual set has no intrinsic duration; it ends on user action.
                    WorkoutPhase.WORK -> ElapsedMillis(0)

                    WorkoutPhase.REST -> block.effectiveRestAfterRoundSeconds.toElapsed()

                    else -> ElapsedMillis(0)
                }
            }
        }
    }

    /** Spec 8.1: a 10-second warning plus the 3/2/1 countdown. */
    private fun countdownCuesFor(
        session: ActiveSession,
        remaining: ElapsedMillis,
    ): List<com.example.pulsecoach.coremodel.CueEvent> {
        val seconds = (remaining.value + 999L) / 1000L
        val kind =
            when (seconds) {
                10L -> com.example.pulsecoach.coremodel.CueKind.TEN_SECONDS_REMAINING
                3L -> com.example.pulsecoach.coremodel.CueKind.COUNTDOWN_THREE
                2L -> com.example.pulsecoach.coremodel.CueKind.COUNTDOWN_TWO
                1L -> com.example.pulsecoach.coremodel.CueKind.COUNTDOWN_ONE
                else -> return emptyList()
            }
        return listOf(cueFor(session, kind))
    }

    // ---------------------------------------------------------------------
    // Block advancement
    // ---------------------------------------------------------------------

    /**
     * Advances exactly one block, honouring superset grouping.
     *
     * Spec 6.2: "the engine advances directly to the next exercise in the group
     * and starts the rest period only after the final exercise in that round."
     */
    private fun advanceBlock(
        current: ActiveSession,
        reason: String,
    ): EngineResult {
        val blocks = current.plan.blocks
        val index = current.blockIndex

        val currentBlock =
            blocks.getOrNull(index)
                ?: return rejectedFor(current, Rejection.Code.UNKNOWN_BLOCK, "block index $index")

        // --- Repeated interval: cycle through its repetitions first.
        if (currentBlock is WorkoutBlock.RepeatedInterval) {
            val repetition = current.repetitionIndex ?: 0
            val isWorkRepetition = current.phase == WorkoutPhase.WORK

            if (isWorkRepetition && repetition < currentBlock.repetitions - 1) {
                // Return to work for the next round after resting.
                val next =
                    current.copy(
                        phase = WorkoutPhase.REST,
                        repetitionIndex = repetition,
                        phaseStartedElapsedMs = clockAnchorFor(current, current.phase),
                        // A new phase starts with no rest adjustment (spec 8.1).
                        restExtensionMs = ElapsedMillis(0),
                    )
                return EngineResult(
                    session = next,
                    cues = listOf(cueFor(next, com.example.pulsecoach.coremodel.CueKind.BLOCK_STARTED)),
                    mutated = true,
                    requiresCheckpoint = true,
                )
            }
            if (!isWorkRepetition && repetition < currentBlock.repetitions - 1) {
                val next =
                    current.copy(
                        phase = WorkoutPhase.WORK,
                        repetitionIndex = repetition + 1,
                        phaseStartedElapsedMs = clockAnchorFor(current, current.phase),
                        // A new phase starts with no rest adjustment (spec 8.1).
                        restExtensionMs = ElapsedMillis(0),
                    )
                return EngineResult(
                    session = next,
                    cues = listOf(cueFor(next, com.example.pulsecoach.coremodel.CueKind.BLOCK_STARTED)),
                    mutated = true,
                    requiresCheckpoint = true,
                )
            }
            // Otherwise the interval block is complete: fall through to the
            // next block.
        }

        // --- Superset: rest only after the final member of the round.
        if (currentBlock is WorkoutBlock.ManualSet && reason == "set-complete") {
            val inSuperset = currentBlock.supersetGroupId != null
            if (inSuperset && hasFollowingMember(current, index)) {
                // Move straight to the next member without a rest phase.
                return enterBlock(current, index + 1, cuesKind = null)
            }
            if (inSuperset) {
                // Final member: start the round rest.
                val next =
                    current.copy(
                        phase = WorkoutPhase.REST,
                        phaseStartedElapsedMs = clockAnchorFor(current, current.phase),
                        // A new phase starts with no rest adjustment (spec 8.1).
                        restExtensionMs = ElapsedMillis(0),
                    )
                return EngineResult(
                    session = next,
                    mutated = true,
                    requiresCheckpoint = true,
                )
            }
        }

        // --- Ordinary advance.
        if (index + 1 >= blocks.size) {
            return finishBlocks(current)
        }
        return enterBlock(current, index + 1, cuesKind = com.example.pulsecoach.coremodel.CueKind.BLOCK_STARTED)
    }

    private fun enterBlock(
        current: ActiveSession,
        index: Int,
        cuesKind: com.example.pulsecoach.coremodel.CueKind?,
    ): EngineResult {
        val block = current.plan.blocks[index]
        val next =
            current.copy(
                blockIndex = index,
                repetitionIndex = if (block is WorkoutBlock.RepeatedInterval) 0 else null,
                phase = phaseFor(block),
                phaseStartedElapsedMs = clockAnchorFor(current, current.phase),
                // A new phase starts with no rest adjustment (spec 8.1).
                restExtensionMs = ElapsedMillis(0),
            )
        val cues =
            when {
                cuesKind == null -> {
                    emptyList()
                }

                next.phase == WorkoutPhase.COOLDOWN -> {
                    listOf(cueFor(next, com.example.pulsecoach.coremodel.CueKind.COOLDOWN_STARTED))
                }

                else -> {
                    listOf(cueFor(next, cuesKind))
                }
            }
        return EngineResult(
            session = next,
            cues = cues,
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /**
     * Contracts 10: "Only adjacent equal IDs form a unit."
     * A following member must be the immediately next block with the same group.
     */
    private fun hasFollowingMember(
        current: ActiveSession,
        index: Int,
    ): Boolean {
        val block = current.plan.blocks.getOrNull(index) as? WorkoutBlock.ManualSet ?: return false
        val next = current.plan.blocks.getOrNull(index + 1) as? WorkoutBlock.ManualSet ?: return false
        return block.supersetGroupId != null && block.supersetGroupId == next.supersetGroupId
    }

    /** Spec 7: `FINISHED -> COMPLETING`, awaiting durable finalization. */
    private fun finishBlocks(current: ActiveSession): EngineResult {
        val finishing =
            current.copy(
                phase = WorkoutPhase.FINISHED,
                status = SessionStatus.COMPLETING,
                phaseStartedElapsedMs = clockAnchorFor(current, current.phase),
                // A new phase starts with no rest adjustment (spec 8.1).
                restExtensionMs = ElapsedMillis(0),
            )
        return EngineResult(
            session = finishing,
            cues = listOf(cueFor(finishing, com.example.pulsecoach.coremodel.CueKind.COOLDOWN_STARTED)),
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /**
     * The moment the next phase should be considered to have started.
     *
     * The caller passes the time at which the boundary was observed, so the
     * anchor is the previous boundary plus the previous phase's nominal
     * duration. That keeps transitions aligned to the scheduled monotonic
     * boundary rather than to tick jitter (spec 20.17).
     */
    private var pendingAnchor: ElapsedMillis? = null

    /** Records the observation time of the boundary being crossed. */
    fun noteBoundary(nowElapsedMs: ElapsedMillis) {
        pendingAnchor = nowElapsedMs
        lastKnownElapsed = nowElapsedMs
    }

    private fun clockAnchorFor(
        current: ActiveSession,
        previousPhase: WorkoutPhase,
    ): ElapsedMillis {
        val observed = pendingAnchor
        pendingAnchor = null
        if (observed != null) return observed

        // Derive the boundary from the phase start plus its nominal duration so
        // a late tick does not drift the schedule.
        val block = current.currentBlock
        val nominal =
            when {
                block is WorkoutBlock.Timed -> {
                    block.durationSeconds.toElapsed()
                }

                block is WorkoutBlock.RepeatedInterval && previousPhase == WorkoutPhase.WORK -> {
                    block.workSeconds.toElapsed()
                }

                block is WorkoutBlock.RepeatedInterval && previousPhase == WorkoutPhase.REST -> {
                    block.restSeconds.toElapsed()
                }

                block is WorkoutBlock.ManualSet && previousPhase == WorkoutPhase.REST -> {
                    block.effectiveRestAfterRoundSeconds.toElapsed()
                }

                else -> {
                    ElapsedMillis(0)
                }
            }
        return current.phaseStartedElapsedMs + nominal
    }

    // ---------------------------------------------------------------------
    // Rest controls
    // ---------------------------------------------------------------------

    private fun extendRest(
        command: WorkoutCommand.ExtendRest,
        current: ActiveSession,
    ): EngineResult {
        if (current.phase != WorkoutPhase.REST) {
            return rejectedFor(current, Rejection.Code.REST_NOT_ACTIVE, "not resting")
        }
        val next =
            current.copy(
                restExtensionMs = current.restExtensionMs + command.seconds.toElapsed(),
            )
        return EngineResult(session = next, mutated = true, requiresCheckpoint = true)
    }

    /**
     * Spec 8.1: rest controls allow `-15 seconds`.
     * Contracts 11: "Reducing below or equal to zero behaves as Skip."
     */
    private fun reduceRest(
        command: WorkoutCommand.ReduceRest,
        current: ActiveSession,
    ): EngineResult {
        if (current.phase != WorkoutPhase.REST) {
            return rejectedFor(current, Rejection.Code.REST_NOT_ACTIVE, "not resting")
        }
        val remaining = remainingInPhase(current, lastKnownElapsed)
        if (command.seconds.toElapsed().value >= remaining.value) {
            // Reducing at or below zero is equivalent to skipping the rest.
            return enterWorkAfterRest(current)
        }
        val next =
            current.copy(
                restExtensionMs = current.restExtensionMs - command.seconds.toElapsed(),
            )
        return EngineResult(session = next, mutated = true, requiresCheckpoint = true)
    }

    /** Spec 8.1: skip the remainder of the rest block. */
    private fun skipRest(
        command: WorkoutCommand.SkipRest,
        current: ActiveSession,
    ): EngineResult {
        if (current.phase != WorkoutPhase.REST) {
            return rejectedFor(current, Rejection.Code.REST_NOT_ACTIVE, "not resting")
        }
        return enterWorkAfterRest(current)
    }

    /** Rest ends and the current block resumes as work. */
    private fun enterWorkAfterRest(current: ActiveSession): EngineResult {
        val block = current.currentBlock
        val nextPhase =
            when {
                block is WorkoutBlock.RepeatedInterval -> WorkoutPhase.WORK
                block is WorkoutBlock.ManualSet -> WorkoutPhase.WORK
                else -> WorkoutPhase.WORK
            }
        val next =
            current.copy(
                phase = nextPhase,
                phaseStartedElapsedMs = clockAnchorFor(current, WorkoutPhase.REST),
                // Work carries no rest adjustment.
                restExtensionMs = ElapsedMillis(0),
            )
        return EngineResult(
            session = next,
            cues = listOf(cueFor(next, com.example.pulsecoach.coremodel.CueKind.BLOCK_STARTED)),
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    // ---------------------------------------------------------------------
    // Set commands
    // ---------------------------------------------------------------------

    private fun completeSet(
        command: WorkoutCommand.CompleteSet,
        current: ActiveSession,
    ): EngineResult {
        val located =
            locateSet(current, command.setId)
                ?: return rejectedFor(current, Rejection.Code.UNKNOWN_SET, command.setId.value)

        val expectedMode = modeOf(located.exercise)
        val actualMode = modeOf(command.result)
        if (expectedMode != actualMode) {
            return rejectedFor(
                current,
                Rejection.Code.RESULT_MODE_MISMATCH,
                "expected $expectedMode result but received $actualMode",
            )
        }

        val updated = withSetResult(current, command.setId, command.result, clockNow())
        val cue = cueFor(updated, com.example.pulsecoach.coremodel.CueKind.SET_COMPLETED)

        // Spec 6.2 / contracts 10: a manual-set block has no intrinsic duration,
        // so completing its final set is what moves the session on. A superset
        // advances to its next member without resting; otherwise the block's
        // rest begins.
        val block = updated.currentBlock
        val shouldAdvance =
            block is WorkoutBlock.ManualSet &&
                updated.exercises
                    .firstOrNull { it.prescription.exerciseId == block.exerciseId }
                    ?.sets
                    ?.all { it.isCompleted } == true

        if (!shouldAdvance) {
            return EngineResult(
                session = updated,
                cues = listOf(cue),
                mutated = true,
                requiresCheckpoint = true,
            )
        }

        val advanced = advanceBlock(updated, reason = "set-complete")
        return EngineResult(
            session = advanced.session,
            cues = listOf(cue) + advanced.cues,
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /** Spec 7: "EditSetResult ... overwrites an existing result without changing the set ID". */
    private fun editSetResult(
        command: WorkoutCommand.EditSetResult,
        current: ActiveSession,
    ): EngineResult {
        locateSet(current, command.setId)
            ?: return rejectedFor(current, Rejection.Code.UNKNOWN_SET, command.setId.value)

        val updated = withSetResult(current, command.setId, command.result, clockNow())
        return EngineResult(session = updated, mutated = true, requiresCheckpoint = true)
    }

    /**
     * Contracts 3.3: "Adding a set copies the most recent set target for the
     * same exercise."
     */
    private fun addSet(
        command: WorkoutCommand.AddSet,
        current: ActiveSession,
    ): EngineResult {
        val exercise =
            current.exercises.firstOrNull { it.prescription.exerciseId.value == command.blockId.value }
                ?: current.exercises.firstOrNull()
                ?: return rejectedFor(current, Rejection.Code.UNKNOWN_BLOCK, command.blockId.value)

        // Spec 6.2 caps strength blocks at 10 set prescriptions.
        if (exercise.sets.size >= 10) {
            return rejectedFor(current, Rejection.Code.SET_LIMIT_REACHED, "${exercise.sets.size}")
        }

        val template =
            exercise.sets.lastOrNull()?.prescriptionSnapshot
                ?: exercise.prescription.targets.last()
        val newSet =
            LoggedSet(
                setId = SetId(idGenerator()),
                sessionId = current.sessionId,
                blockId = exercise.prescription.exerciseId.let { BlockId(it.value) },
                setIndex = exercise.sets.size,
                prescriptionSnapshot = template,
            )

        val updated =
            current.copy(
                exercises =
                    current.exercises.map { snapshot ->
                        if (snapshot.prescription.prescriptionId == exercise.prescription.prescriptionId) {
                            snapshot.copy(sets = snapshot.sets + newSet).frozen()
                        } else {
                            snapshot
                        }
                    },
            )
        return EngineResult(session = updated, mutated = true, requiresCheckpoint = true)
    }

    /**
     * Spec 7: "An exercise always retains at least one set" and removal
     * "preserve[s] stable set IDs and ordered indices".
     */
    private fun removeSet(
        command: WorkoutCommand.RemoveSet,
        current: ActiveSession,
    ): EngineResult {
        val located =
            locateSet(current, command.setId)
                ?: return rejectedFor(current, Rejection.Code.UNKNOWN_SET, command.setId.value)

        if (located.exercise.sets.size <= 1) {
            return rejectedFor(
                current,
                Rejection.Code.LAST_SET_CANNOT_BE_REMOVED,
                "an exercise must retain at least one set",
            )
        }

        val updated =
            current.copy(
                exercises =
                    current.exercises.map { snapshot ->
                        if (snapshot.prescription.prescriptionId == located.exercise.prescription.prescriptionId) {
                            val remaining =
                                snapshot.sets
                                    .filterNot { it.setId == command.setId }
                                    .mapIndexed { index, set -> set.copy(setIndex = index) }
                            snapshot.copy(sets = remaining).frozen()
                        } else {
                            snapshot
                        }
                    },
            )
        return EngineResult(session = updated, mutated = true, requiresCheckpoint = true)
    }

    /**
     * Spec 8.1 and contracts 5.2: early completion "records actual held time,
     * with a minimum recorded second of 1".
     */
    private fun completeTimedEarly(
        command: WorkoutCommand.CompleteTimedSetEarly,
        current: ActiveSession,
    ): EngineResult {
        val located =
            locateSet(current, command.setId)
                ?: return rejectedFor(current, Rejection.Code.UNKNOWN_SET, command.setId.value)

        val held = Seconds(command.secondsHeld.value.coerceAtLeast(1))
        val target = located.set.prescriptionSnapshot as? SetTarget.Timed
        val result =
            SetResult.Timed(
                loadKg = target?.loadKg,
                secondsHeld = held,
                completed = true,
            )

        val updated = withSetResult(current, command.setId, result, clockNow())
        return EngineResult(
            session = updated,
            cues = listOf(cueFor(updated, com.example.pulsecoach.coremodel.CueKind.SET_COMPLETED)),
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /** Spec 8.1: "cancelling leaves it incomplete." */
    private fun cancelTimedSet(
        command: WorkoutCommand.CancelTimedSet,
        current: ActiveSession,
    ): EngineResult {
        locateSet(current, command.setId)
            ?: return rejectedFor(current, Rejection.Code.UNKNOWN_SET, command.setId.value)

        // Clearing the result leaves the set unchecked, which is exactly the
        // required outcome.
        val updated = withSetResult(current, command.setId, result = null, at = null)
        return EngineResult(session = updated, mutated = true, requiresCheckpoint = true)
    }

    // ---------------------------------------------------------------------
    // Freestyle exercise addition
    // ---------------------------------------------------------------------

    /** Contracts 4.2: a freestyle session permits adding exercises while active. */
    private fun addExercise(
        command: WorkoutCommand.AddExercise,
        current: ActiveSession,
    ): EngineResult {
        val exerciseId: ExerciseId = command.block.exerciseId
        if (current.exercises.any { it.prescription.exerciseId == exerciseId }) {
            return rejectedFor(current, Rejection.Code.EXERCISE_ALREADY_PRESENT, exerciseId.value)
        }

        val prescription =
            ExercisePrescription.of(
                prescriptionId = PrescriptionId(idGenerator()),
                exerciseId = exerciseId,
                mode = modeOfTargets(command.block.prescriptions),
                targets = command.block.prescriptions,
                restAfterRoundSeconds = command.block.restSeconds,
                isBodyweight = command.block.prescriptions.all { it.isBodyweight },
                isPerSide = command.block.isPerSide,
                supersetGroupId = command.block.supersetGroupId,
            )

        val snapshot =
            SessionExerciseSnapshot.of(
                exerciseId = exerciseId,
                historicalName = command.block.title,
                prescription = prescription,
                sets =
                    command.block.prescriptions.mapIndexed { index, target ->
                        LoggedSet(
                            setId = SetId(idGenerator()),
                            sessionId = current.sessionId,
                            blockId = command.block.blockId,
                            setIndex = index,
                            prescriptionSnapshot = target,
                        )
                    },
            )

        val updated = current.copy(exercises = current.exercises + snapshot)
        return EngineResult(session = updated, mutated = true, requiresCheckpoint = true)
    }

    // ---------------------------------------------------------------------
    // End and abort
    // ---------------------------------------------------------------------

    /**
     * Spec 7: "`EndWorkout` wins over pending timer and metric events."
     *
     * Spec 20.20: "Finishing with unchecked sets requires confirmation and
     * preserves the incomplete results."
     */
    private fun endWorkout(
        command: WorkoutCommand.EndWorkout,
        current: ActiveSession,
    ): EngineResult {
        // Spec 7: only an ACTIVE or PAUSED session can be ended. A session that
        // is already COMPLETING, COMPLETED, or ABORTED cannot be ended again.
        if (current.status != SessionStatus.ACTIVE && current.status != SessionStatus.PAUSED) {
            return rejectedFor(current, Rejection.Code.SESSION_TERMINAL, "${current.status}")
        }

        val unchecked = countUncheckedSets(current)
        val completed = countCompletedSets(current)

        if (!command.confirmedIncomplete && unchecked > 0) {
            val code =
                if (completed == 0) {
                    PendingConfirmation.Code.NO_COMPLETED_SETS
                } else {
                    PendingConfirmation.Code.INCOMPLETE_SETS
                }
            return EngineResult(
                session = current,
                mutated = false,
                pendingConfirmation =
                    PendingConfirmation(
                        code = code,
                        uncheckedSetCount = unchecked,
                        message =
                            if (completed == 0) {
                                "No sets have been completed. End this workout anyway?"
                            } else {
                                "$unchecked set(s) are still unchecked. End this workout anyway?"
                            },
                    ),
            )
        }

        // Contracts 4.8: finalization filters out exercises with no completed set.
        val retained = current.exercises.filter { it.hasAnyCompletedSet }

        val finishing =
            current.copy(
                status = SessionStatus.COMPLETING,
                phase = WorkoutPhase.FINISHED,
                exercises = retained,
                completedAt = clockNow(),
            )

        return EngineResult(
            session = finishing,
            cues = listOf(cueFor(finishing, com.example.pulsecoach.coremodel.CueKind.WORKOUT_COMPLETED)),
            mutated = true,
            requiresCheckpoint = true,
        )
    }

    /**
     * Spec 7: "aborting preserves the partial session instead of deleting it."
     * Contracts 4.7: "Discard requires destructive confirmation and results in
     * `ABORTED`, not silent deletion."
     */
    private fun abort(
        command: WorkoutCommand.AbortWorkout,
        current: ActiveSession,
    ): EngineResult {
        if (TransitionRules.isTerminal(current.status)) {
            return rejectedFor(current, Rejection.Code.SESSION_TERMINAL, "${current.status}")
        }
        if (!command.confirmed) {
            return EngineResult(
                session = current,
                mutated = false,
                pendingConfirmation =
                    PendingConfirmation(
                        code = PendingConfirmation.Code.INCOMPLETE_SETS,
                        uncheckedSetCount = countUncheckedSets(current),
                        message = "Discard this workout? The partial session is kept as history.",
                    ),
            )
        }

        val aborted =
            current.copy(
                status = SessionStatus.ABORTED,
                completedAt = clockNow(),
            )
        return EngineResult(session = aborted, mutated = true, requiresCheckpoint = true)
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun rejected(
        code: Rejection.Code,
        detail: String = "",
    ): EngineResult = EngineResult(session = session, rejection = Rejection(code, detail))

    private fun rejectedFor(
        current: ActiveSession,
        code: Rejection.Code,
        detail: String,
    ): EngineResult = EngineResult(session = current, rejection = Rejection(code, detail))

    private fun phaseFor(block: WorkoutBlock): WorkoutPhase =
        when (block) {
            is WorkoutBlock.Timed -> {
                when (block.phase) {
                    PhaseKind.WARMUP -> WorkoutPhase.WARMUP
                    PhaseKind.WORK -> WorkoutPhase.WORK
                    PhaseKind.REST -> WorkoutPhase.REST
                    PhaseKind.COOLDOWN -> WorkoutPhase.COOLDOWN
                    PhaseKind.FREE -> WorkoutPhase.FREE
                }
            }

            is WorkoutBlock.RepeatedInterval -> {
                WorkoutPhase.WORK
            }

            is WorkoutBlock.ManualSet -> {
                WorkoutPhase.WORK
            }
        }

    private fun modeOf(exercise: SessionExerciseSnapshot): SetMode = exercise.mode

    private fun modeOf(result: SetResult): SetMode =
        when (result) {
            is SetResult.Reps -> SetMode.REPS
            is SetResult.Timed -> SetMode.TIMED
            is SetResult.Cardio -> SetMode.CARDIO
        }

    private fun modeOfTargets(targets: List<SetTarget>): SetMode =
        when (targets.firstOrNull()) {
            is SetTarget.Reps -> SetMode.REPS
            is SetTarget.Timed -> SetMode.TIMED
            is SetTarget.Cardio -> SetMode.CARDIO
            null -> SetMode.REPS
        }

    private data class LocatedSet(
        val exercise: SessionExerciseSnapshot,
        val set: LoggedSet,
    )

    private fun locateSet(
        session: ActiveSession,
        setId: SetId,
    ): LocatedSet? {
        for (exercise in session.exercises) {
            val match = exercise.sets.firstOrNull { it.setId == setId }
            if (match != null) return LocatedSet(exercise, match)
        }
        return null
    }

    private fun withSetResult(
        session: ActiveSession,
        setId: SetId,
        result: SetResult?,
        at: java.time.Instant?,
    ): ActiveSession =
        session.copy(
            exercises =
                session.exercises.map { exercise ->
                    if (exercise.sets.none { it.setId == setId }) {
                        exercise
                    } else {
                        exercise
                            .copy(
                                sets =
                                    exercise.sets.map { set ->
                                        if (set.setId == setId) {
                                            set.copy(
                                                result = result,
                                                completedAt = if (result?.completed == true) at else null,
                                            )
                                        } else {
                                            set
                                        }
                                    },
                            ).frozen()
                    }
                },
        )

    private fun countUncheckedSets(session: ActiveSession): Int =
        session.exercises.sumOf { exercise -> exercise.sets.count { it.isUnchecked } }

    private fun countCompletedSets(session: ActiveSession): Int = session.exercises.sumOf { it.completedSetCount }

    /** Builds the initial per-exercise set list from the plan (contracts 4.1). */
    private fun buildInitialExercises(
        plan: WorkoutPlanSnapshot,
        sessionId: SessionId,
    ): List<SessionExerciseSnapshot> =
        plan.blocks.mapNotNull { it as? WorkoutBlock.ManualSet }.map { block ->
            val mode = modeOfTargets(block.prescriptions)
            val prescription =
                ExercisePrescription.of(
                    prescriptionId = PrescriptionId(idGenerator()),
                    exerciseId = block.exerciseId,
                    mode = mode,
                    targets = block.prescriptions,
                    restAfterRoundSeconds = block.restSeconds,
                    isBodyweight = block.prescriptions.all { it.isBodyweight },
                    isPerSide = block.isPerSide,
                    supersetGroupId = block.supersetGroupId,
                )
            SessionExerciseSnapshot.of(
                exerciseId = block.exerciseId,
                historicalName = block.title,
                prescription = prescription,
                sets =
                    block.prescriptions.mapIndexed { index, target ->
                        LoggedSet(
                            setId = SetId(idGenerator()),
                            sessionId = sessionId,
                            blockId = block.blockId,
                            setIndex = index,
                            prescriptionSnapshot = target,
                        )
                    },
            )
        }

    private var clock: java.time.Instant = java.time.Instant.EPOCH

    /** The wall-clock instant the engine stamps on history entries. */
    fun setClockInstant(instant: java.time.Instant) {
        clock = instant
    }

    private fun clockNow(): java.time.Instant = clock

    private fun cueFor(
        session: ActiveSession,
        kind: com.example.pulsecoach.coremodel.CueKind,
    ): com.example.pulsecoach.coremodel.CueEvent {
        cueSequence += 1
        val priority = com.example.pulsecoach.coremodel.CuePriority.PHASE_TRANSITION
        return com.example.pulsecoach.coremodel.CueEvent(
            cueId = "cue-${session.sessionId.value}-$cueSequence",
            sessionId = session.sessionId,
            sequence = cueSequence,
            createdAt = clock,
            expiresAt = clock.plusSeconds(120),
            priority = priority,
            kind = kind,
            localizedTextKey = "cue.${kind.name.lowercase()}",
        )
    }
}
