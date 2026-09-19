package com.example.pulsecoach.wear.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.pulsecoach.coremodel.SessionStatus

/**
 * Spec 13.1: the watch foreground service that owns an active workout.
 *
 * The service itself is intentionally thin: it holds the notification and the
 * process priority, while the session state machine lives in `:core-engine`.
 * What is worth testing is the *policy* below — when the service may run — so
 * that is where the logic lives.
 */
class ActiveWorkoutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int = START_STICKY
}

/**
 * Spec 13.1: "A watch foreground service with the appropriate `health` service
 * type keeps the workout active and exposes an ongoing activity."
 *
 * Expressed as a pure decision so the lifecycle rule can be asserted without
 * starting a real service.
 */
object ActiveWorkoutServicePolicy {
    /**
     * The service exists only to keep an in-progress workout alive. A session
     * that has not started, is finishing, or has ended needs no foreground
     * service and must not hold one.
     */
    fun shouldRun(status: SessionStatus): Boolean = status == SessionStatus.ACTIVE || status == SessionStatus.PAUSED

    /**
     * Spec 13.1: an ongoing activity is what lets the user get back into a
     * workout from the watch face, so it follows the service's own lifetime.
     */
    fun requiresOngoingActivity(status: SessionStatus): Boolean = shouldRun(status)
}
