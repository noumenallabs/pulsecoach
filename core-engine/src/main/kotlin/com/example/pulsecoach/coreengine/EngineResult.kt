package com.example.pulsecoach.coreengine

import com.example.pulsecoach.coremodel.ActiveSession
import com.example.pulsecoach.coremodel.CueEvent
import com.example.pulsecoach.coremodel.ElapsedMillis
import com.example.pulsecoach.coremodel.SessionStatus

/**
 * The result of applying one command to the engine.
 *
 * Spec 5.3 fixes the `EngineResult` shape: the engine returns new state plus
 * the cues that state change produced. Cue scheduling is therefore an engine
 * output rather than a UI timer callback (contracts 11).
 */
data class EngineResult(
    /** The state after the command. Null only when no session exists. */
    val session: ActiveSession?,
    /** Cues produced by this transition, in emission order. */
    val cues: List<CueEvent> = emptyList(),
    /** True when this command changed state and must be checkpointed. */
    val mutated: Boolean = false,
    /** True when the caller must persist a checkpoint immediately (spec 7). */
    val requiresCheckpoint: Boolean = false,
    /** Set when the command was rejected; the session is unchanged. */
    val rejection: Rejection? = null,
    /**
     * Spec 7 / spec 20.20: ending with unchecked sets requires confirmation.
     * When set, no state change occurred and the caller must ask the user.
     */
    val pendingConfirmation: PendingConfirmation? = null,
) {
    val wasRejected: Boolean get() = rejection != null
    val isAwaitingConfirmation: Boolean get() = pendingConfirmation != null
}

/** Why a command was refused. Stable codes for logging (spec 17). */
data class Rejection(
    val code: Code,
    val detail: String = "",
) {
    enum class Code {
        NO_ACTIVE_SESSION,
        SESSION_ALREADY_STARTED,
        INVALID_TRANSITION,
        SESSION_TERMINAL,
        UNKNOWN_SET,
        UNKNOWN_BLOCK,
        SET_LIMIT_REACHED,
        LAST_SET_CANNOT_BE_REMOVED,
        RESULT_MODE_MISMATCH,
        REST_NOT_ACTIVE,
        BLOCK_NOT_MANUAL,
        EXERCISE_ALREADY_PRESENT,
        UNSUPPORTED_SET_MODE,
    }
}

/** Spec 7 / spec 20.20: the confirmation the user must give before finishing. */
data class PendingConfirmation(
    val code: Code,
    val uncheckedSetCount: Int,
    val message: String,
) {
    enum class Code {
        /** Contracts 4.5: "Finishing with no completed sets requires confirmation." */
        NO_COMPLETED_SETS,

        /** Contracts 4.6: finish with incomplete sets reports the remaining count. */
        INCOMPLETE_SETS,

        /** Spec 7: an invalid checkpoint requires the user to confirm resuming. */
        RESTORE_NEEDS_CONFIRMATION,
    }
}

/** The four valid status transitions in spec 7. */
internal object TransitionRules {
    private val allowed: Map<SessionStatus, Set<SessionStatus>> =
        mapOf(
            SessionStatus.CREATED to setOf(SessionStatus.ACTIVE),
            SessionStatus.ACTIVE to
                setOf(
                    SessionStatus.PAUSED,
                    SessionStatus.COMPLETING,
                    SessionStatus.ABORTED,
                ),
            SessionStatus.PAUSED to setOf(SessionStatus.ACTIVE, SessionStatus.ABORTED),
            SessionStatus.COMPLETING to setOf(SessionStatus.COMPLETED),
            SessionStatus.COMPLETED to emptySet(),
            SessionStatus.ABORTED to emptySet(),
        )

    fun isAllowed(
        from: SessionStatus,
        to: SessionStatus,
    ): Boolean = allowed[from]?.contains(to) == true

    /** Spec 7: "a completed or aborted session cannot return to active." */
    fun isTerminal(status: SessionStatus): Boolean =
        status == SessionStatus.COMPLETED || status == SessionStatus.ABORTED
}

/**
 * The engine's checkpoint frequency rule.
 *
 * Spec 7: "the service checkpoints after every phase transition, pause/resume,
 * manual set completion, and at least every 30 seconds while active."
 */
internal object CheckpointPolicy {
    const val MAX_INTERVAL_MILLIS = 30_000L

    fun isDue(
        lastCheckpointAt: ElapsedMillis,
        now: ElapsedMillis,
    ): Boolean = (now - lastCheckpointAt).value >= MAX_INTERVAL_MILLIS
}
