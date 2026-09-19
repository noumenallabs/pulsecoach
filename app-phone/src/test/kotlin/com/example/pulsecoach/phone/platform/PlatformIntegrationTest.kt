package com.example.pulsecoach.phone.platform

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.phone.notification.WorkoutNotification
import com.example.pulsecoach.phone.service.CompanionCueService
import com.example.pulsecoach.phone.service.CompanionServicePolicy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 13.2: phone platform integration.
 */
@RunWith(RobolectricTestRunner::class)
class PlatformIntegrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // =================================================================
    // 13.2 Companion service lifecycle
    // =================================================================

    /** S 13.2: "A foreground companion service runs only while a workout is active." */
    @Test
    fun `the companion service runs only while a workout is active`() {
        assertEquals(
            setOf(SessionStatus.ACTIVE, SessionStatus.PAUSED),
            SessionStatus.entries.filter { CompanionServicePolicy.shouldRun(it) }.toSet(),
            "The companion service would run outside an active workout",
        )
    }

    /** S 13.2: a session that has not started yet does not need the service. */
    @Test
    fun `the companion service does not run before a workout starts`() {
        assertFalse(CompanionServicePolicy.shouldRun(SessionStatus.CREATED))
    }

    /** S 13.2: the service stops as soon as the workout ends, however it ends. */
    @Test
    fun `the companion service stops when the workout ends`() {
        assertFalse(CompanionServicePolicy.shouldRun(SessionStatus.COMPLETED))
        assertFalse(CompanionServicePolicy.shouldRun(SessionStatus.ABORTED))
        assertFalse(CompanionServicePolicy.shouldRun(SessionStatus.COMPLETING))
    }

    // =================================================================
    // 13.2 Persistent notification
    // =================================================================

    /** S 13.2: "The persistent notification exposes Pause/Resume and End." */
    @Test
    fun `the running notification offers Pause and End`() {
        val notification = WorkoutNotification.build(context, sessionId = "s1", isPaused = false)

        val actions = notification.actions.orEmpty()
        assertEquals(2, actions.size, "Expected exactly Pause and End")
        assertEquals(WorkoutNotification.TITLE_PAUSE, actions[0].title.toString())
        assertEquals(WorkoutNotification.TITLE_END, actions[1].title.toString())
        assertNotNull(actions[0].actionIntent, "The Pause action does nothing")
        assertNotNull(actions[1].actionIntent, "The End action does nothing")

        // The action each button raises, asserted on the intent itself.
        assertEquals(WorkoutNotification.ACTION_PAUSE, WorkoutNotification.pauseIntent(context, "s1").action)
        assertEquals(WorkoutNotification.ACTION_END, WorkoutNotification.endIntent(context, "s1").action)
    }

    /** S 13.2: a paused workout offers Resume rather than a second Pause. */
    @Test
    fun `the paused notification offers Resume and End`() {
        val notification = WorkoutNotification.build(context, sessionId = "s1", isPaused = true)

        val actions = notification.actions.orEmpty()
        assertEquals(2, actions.size)
        assertEquals(WorkoutNotification.TITLE_RESUME, actions[0].title.toString())
        assertEquals(WorkoutNotification.TITLE_END, actions[1].title.toString())
        assertEquals(WorkoutNotification.ACTION_RESUME, WorkoutNotification.resumeIntent(context, "s1").action)
    }

    /** S 13.2: the actions address the companion service, so they work while backgrounded. */
    @Test
    fun `the notification actions target the companion service`() {
        val intent = WorkoutNotification.pauseIntent(context, "s1")

        assertEquals(CompanionCueService::class.java.name, intent.component?.className)
        assertEquals("s1", intent.getStringExtra(WorkoutNotification.EXTRA_SESSION_ID))
    }

    /** S 13.2: the notification carries no health values (spec 15). */
    @Test
    fun `the workout notification carries no health values`() {
        val notification = WorkoutNotification.build(context, sessionId = "s1", isPaused = false)

        val text =
            listOfNotNull(
                notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            ).joinToString(" ")

        assertFalse(
            Regex("\\d+\\s*bpm", RegexOption.IGNORE_CASE).containsMatchIn(text),
            "The notification leaked a heart-rate value: $text",
        )
    }

    /** S 13.2: the notification is persistent, so it cannot be swiped away mid-workout. */
    @Test
    fun `the workout notification is ongoing`() {
        val notification = WorkoutNotification.build(context, sessionId = "s1", isPaused = false)

        assertTrue(
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            "The notification could be dismissed while a workout is running",
        )
    }

    // =================================================================
    // 13.2 Scheduling
    // =================================================================

    /** S 13.2: "Use WorkManager for deferrable Health Connect import/export and cleanup." */
    @Test
    fun `deferrable health connect and cleanup work runs on WorkManager`() {
        assertEquals(SchedulingBackend.WORK_MANAGER, SchedulingBackend.of(ScheduledWork.HEALTH_CONNECT_IMPORT))
        assertEquals(SchedulingBackend.WORK_MANAGER, SchedulingBackend.of(ScheduledWork.HEALTH_CONNECT_EXPORT))
        assertEquals(SchedulingBackend.WORK_MANAGER, SchedulingBackend.of(ScheduledWork.DATA_CLEANUP))
    }

    /** S 13.2: "not for active timers" — a rest timer must not be deferred. */
    @Test
    fun `active timers and cues never run on WorkManager`() {
        assertEquals(SchedulingBackend.FOREGROUND_SERVICE, SchedulingBackend.of(ScheduledWork.REST_TIMER))
        assertEquals(SchedulingBackend.FOREGROUND_SERVICE, SchedulingBackend.of(ScheduledWork.CUE_DELIVERY))

        assertFalse(SchedulingBackend.of(ScheduledWork.REST_TIMER).isDeferrable)
        assertFalse(SchedulingBackend.of(ScheduledWork.CUE_DELIVERY).isDeferrable)
    }
}
