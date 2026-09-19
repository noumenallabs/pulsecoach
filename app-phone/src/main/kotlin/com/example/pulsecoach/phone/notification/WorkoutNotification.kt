package com.example.pulsecoach.phone.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.pulsecoach.phone.service.CompanionCueService

/**
 * Spec 13.2: the persistent workout notification.
 *
 * The notification is the phone's only always-available control surface during a
 * workout, so it carries exactly the two actions a user reaches for mid-set —
 * Pause/Resume and End — and nothing else. It is ongoing, because dismissing it
 * would strand a running workout.
 *
 * Spec 15: it carries no health values. The title and text are static strings,
 * so nothing derived from the heart-rate stream can reach the shade.
 */
object WorkoutNotification {
    const val CHANNEL_ID = "pulsecoach.workout"
    const val NOTIFICATION_ID = 1001

    const val ACTION_PAUSE = "com.example.pulsecoach.action.PAUSE_WORKOUT"
    const val ACTION_RESUME = "com.example.pulsecoach.action.RESUME_WORKOUT"
    const val ACTION_END = "com.example.pulsecoach.action.END_WORKOUT"

    const val TITLE_PAUSE = "Pause"
    const val TITLE_RESUME = "Resume"
    const val TITLE_END = "End"

    const val EXTRA_SESSION_ID = "sessionId"

    private const val TITLE = "Workout in progress"
    private const val TEXT_RUNNING = "Tap Pause to take a break"
    private const val TEXT_PAUSED = "Paused — tap Resume to continue"

    private const val REQUEST_PAUSE = 1
    private const val REQUEST_RESUME = 2
    private const val REQUEST_END = 3

    fun build(
        context: Context,
        sessionId: String,
        isPaused: Boolean,
    ): Notification {
        val toggle =
            if (isPaused) {
                NotificationCompat.Action(
                    // icon =
                    0,
                    // title =
                    TITLE_RESUME,
                    resumePendingIntent(context, sessionId),
                )
            } else {
                NotificationCompat.Action(
                    // icon =
                    0,
                    // title =
                    TITLE_PAUSE,
                    pausePendingIntent(context, sessionId),
                )
            }

        return NotificationCompat
            .Builder(context, CHANNEL_ID)
            .setContentTitle(TITLE)
            .setContentText(if (isPaused) TEXT_PAUSED else TEXT_RUNNING)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .addAction(toggle)
            .addAction(
                NotificationCompat.Action(
                    // icon =
                    0,
                    // title =
                    TITLE_END,
                    endPendingIntent(context, sessionId),
                ),
            ).build()
    }

    /**
     * Spec 13.2: the actions address the companion service rather than an
     * activity, so they work while the app is backgrounded.
     */
    fun pauseIntent(
        context: Context,
        sessionId: String,
    ): Intent = serviceIntent(context, ACTION_PAUSE, sessionId)

    fun resumeIntent(
        context: Context,
        sessionId: String,
    ): Intent = serviceIntent(context, ACTION_RESUME, sessionId)

    fun endIntent(
        context: Context,
        sessionId: String,
    ): Intent = serviceIntent(context, ACTION_END, sessionId)

    private fun serviceIntent(
        context: Context,
        action: String,
        sessionId: String,
    ): Intent =
        Intent(context, CompanionCueService::class.java)
            .setAction(action)
            .putExtra(EXTRA_SESSION_ID, sessionId)

    private fun pausePendingIntent(
        context: Context,
        sessionId: String,
    ) = broadcast(context, pauseIntent(context, sessionId), REQUEST_PAUSE)

    private fun resumePendingIntent(
        context: Context,
        sessionId: String,
    ) = broadcast(context, resumeIntent(context, sessionId), REQUEST_RESUME)

    private fun endPendingIntent(
        context: Context,
        sessionId: String,
    ) = broadcast(context, endIntent(context, sessionId), REQUEST_END)

    private fun broadcast(
        context: Context,
        intent: Intent,
        requestCode: Int,
    ): PendingIntent =
        PendingIntent.getForegroundService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
