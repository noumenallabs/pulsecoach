package com.example.pulsecoach.phone.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.pulsecoach.coremodel.SessionStatus

/**
 * Spec 13.2: the phone-side companion that participates in cues and the live
 * display while a workout is running.
 *
 * The service is a thin host: it holds the process priority and the ongoing
 * notification, while cue decisions come from `:core-engine`. The lifecycle rule
 * worth stating is [CompanionServicePolicy], which the tests pin down.
 */
class CompanionCueService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int = START_STICKY
}

/**
 * Spec 13.2: "A foreground companion service runs only while a workout is active
 * and the phone is participating in cues/live display."
 *
 * A session that is `COMPLETING` is deliberately excluded: the user has already
 * ended it, and holding the process alive would keep the notification on screen
 * after the workout is over.
 */
object CompanionServicePolicy {
    fun shouldRun(status: SessionStatus): Boolean = status == SessionStatus.ACTIVE || status == SessionStatus.PAUSED
}
