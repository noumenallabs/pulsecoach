package com.example.pulsecoach.phone.health

/**
 * Spec 16: what a workout can still do when the heart-rate path is unavailable.
 *
 * Modelled as a value rather than a set of flags on the session, because the
 * requirement is that the app *degrades* — the timer and manual entry must keep
 * working, and the user must be told what is missing rather than left wondering
 * why no heart rate appears.
 */
data class WorkoutCapabilities(
    val timer: Boolean,
    val manualSets: Boolean,
    val heartRateCoaching: Boolean,
    /** Spec 16: the explanation to show, or `null` when nothing is missing. */
    val message: DegradedModeMessage?,
)

/** Spec 16: why the app is running degraded. */
enum class DegradedModeMessage {
    /** "Health permission denied → explain missing HR." */
    EXPLAIN_MISSING_HEART_RATE,

    /** "Health Services unavailable → timer/manual mode with explicit status." */
    HEALTH_SERVICES_UNAVAILABLE,
}

/**
 * Spec 16, spec 18.4: permission denial and revocation.
 *
 * Denial is not an error state to recover from, it is a mode to run in. The two
 * functions below therefore only ever remove heart-rate coaching: the timer and
 * manual sets are unconditional, so no permission change can end a workout the
 * user has already started.
 */
object DegradedModePolicy {
    fun forPermissions(healthPermissionGranted: Boolean): WorkoutCapabilities =
        if (healthPermissionGranted) {
            WorkoutCapabilities(
                timer = true,
                manualSets = true,
                heartRateCoaching = true,
                message = null,
            )
        } else {
            WorkoutCapabilities(
                timer = true,
                manualSets = true,
                heartRateCoaching = false,
                message = DegradedModeMessage.EXPLAIN_MISSING_HEART_RATE,
            )
        }

    /**
     * Spec 18.4: "Revoked permission mid-session degrades rather than crashes."
     *
     * Applied to a running workout, this returns the new capabilities without
     * touching anything the user is relying on. Re-granting permission restores
     * coaching, so a user who fixes the setting mid-workout does not have to
     * restart the session.
     */
    fun degrade(
        current: WorkoutCapabilities,
        healthPermissionGranted: Boolean,
    ): WorkoutCapabilities =
        current.copy(
            // The timer and manual entry are never withdrawn by a permission change.
            timer = true,
            manualSets = true,
            heartRateCoaching = healthPermissionGranted,
            message = if (healthPermissionGranted) null else DegradedModeMessage.EXPLAIN_MISSING_HEART_RATE,
        )
}

/**
 * Spec 3.1: "Health Services capability is queried at runtime, never assumed from
 * device model."
 *
 * The resolver takes capabilities and nothing else. There is deliberately no
 * device-model parameter, because a check against a model string is exactly the
 * bug the spec forbids.
 */
enum class WatchCapability {
    HEART_RATE,
    EXERCISE_TYPE,
    CALORIES,
}

/** Spec 16: how much of a workout the watch can actually run. */
enum class WatchWorkoutMode(
    val heartRateCoaching: Boolean,
    val hasExplicitStatus: Boolean,
) {
    /** The watch reports every capability the workout needs. */
    FULL(heartRateCoaching = true, hasExplicitStatus = false),

    /** Spec 16: "Timer/manual mode with explicit status." */
    TIMER_ONLY(heartRateCoaching = false, hasExplicitStatus = true),
    ;

    companion object {
        /** Spec 13.1: the data types a workout needs before it can coach. */
        val REQUIRED: Set<WatchCapability> = setOf(WatchCapability.HEART_RATE, WatchCapability.EXERCISE_TYPE)

        fun resolve(available: Set<WatchCapability>): WatchWorkoutMode =
            if (available.containsAll(REQUIRED)) FULL else TIMER_ONLY
    }
}

/** Spec 16: the conditions that decide whether a workout can start. */
data class StartRequest(
    /** Another app already owns the exercise, so this one must not take it. */
    val exerciseAlreadyOwned: Boolean,
    val healthServicesAvailable: Boolean,
) {
    fun resolve(): StartOutcome =
        when {
            exerciseAlreadyOwned -> {
                StartOutcome.ActionableFailure(
                    code = StartFailureCode.EXERCISE_ALREADY_OWNED,
                    action = RecoveryAction.OPEN_HEALTH_SERVICES_SETTINGS,
                )
            }

            !healthServicesAvailable -> {
                StartOutcome.ActionableFailure(
                    code = StartFailureCode.HEALTH_SERVICES_UNAVAILABLE,
                    action = RecoveryAction.CONTINUE_WITHOUT_HEART_RATE,
                )
            }

            else -> {
                StartOutcome.Started
            }
        }
}

/** Spec 16: the result of asking to start a workout. */
sealed interface StartOutcome {
    data object Started : StartOutcome

    /**
     * Spec 16: "Do not steal it; show actionable start failure." A failure that
     * carries no recovery action is the thing being avoided here, so [action] is
     * not optional.
     */
    data class ActionableFailure(
        val code: StartFailureCode,
        val action: RecoveryAction,
    ) : StartOutcome {
        val isActionable: Boolean get() = action != RecoveryAction.NONE
    }
}

/** Spec 16: why a workout could not start. */
enum class StartFailureCode {
    EXERCISE_ALREADY_OWNED,
    HEALTH_SERVICES_UNAVAILABLE,
}

/** Spec 16: what the user can do about it. */
enum class RecoveryAction {
    OPEN_HEALTH_SERVICES_SETTINGS,
    CONTINUE_WITHOUT_HEART_RATE,

    /** Present only so [StartOutcome.ActionableFailure.isActionable] has a negative case. */
    NONE,
}
