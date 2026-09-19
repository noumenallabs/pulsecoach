package com.example.pulsecoach.phone.platform

/**
 * Spec 13.2: the work the phone schedules while a workout is running.
 *
 * The distinction that matters is whether the work has a deadline the user can
 * perceive. A rest timer that fires late is a broken workout; a Health Connect
 * import that happens in ten minutes is not.
 */
enum class ScheduledWork {
    /** Spec 13.2: importing recorded sessions from Health Connect. */
    HEALTH_CONNECT_IMPORT,

    /** Spec 13.2: writing completed sessions back to Health Connect. */
    HEALTH_CONNECT_EXPORT,

    /** Spec 6.5: dropping raw samples past the retention window. */
    DATA_CLEANUP,

    /** Spec 4.3.3: the rest countdown the user is watching. */
    REST_TIMER,

    /** Spec 6.6: speaking or buzzing a cue at the instant it is due. */
    CUE_DELIVERY,
}

/**
 * Spec 13.2: "Use WorkManager for deferrable Health Connect import/export and
 * cleanup, not for active timers."
 *
 * WorkManager is allowed to run its work late, batched, or after a reboot. That
 * is exactly right for synchronisation and exactly wrong for a timer, so the
 * choice of backend is derived from the work rather than configured per call
 * site — a call site that gets it wrong is a call site that drops a cue.
 */
enum class SchedulingBackend(
    val isDeferrable: Boolean,
) {
    /** May run late, batched, or after a reboot. */
    WORK_MANAGER(true),

    /** Must run at the instant it is due, so it lives with the service. */
    FOREGROUND_SERVICE(false),
    ;

    companion object {
        fun of(work: ScheduledWork): SchedulingBackend =
            when (work) {
                ScheduledWork.HEALTH_CONNECT_IMPORT,
                ScheduledWork.HEALTH_CONNECT_EXPORT,
                ScheduledWork.DATA_CLEANUP,
                -> WORK_MANAGER

                ScheduledWork.REST_TIMER,
                ScheduledWork.CUE_DELIVERY,
                -> FOREGROUND_SERVICE
            }
    }
}
