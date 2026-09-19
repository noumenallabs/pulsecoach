package com.example.pulsecoach.wear

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.example.pulsecoach.coremodel.SessionStatus
import com.example.pulsecoach.wear.service.ActiveWorkoutService
import com.example.pulsecoach.wear.service.ActiveWorkoutServicePolicy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 13.1: Wear OS platform integration.
 *
 * A watch workout that is not backed by a correctly declared foreground service
 * is killed by the system mid-session, so these are manifest assertions rather
 * than style preferences.
 */
@RunWith(RobolectricTestRunner::class)
class WearManifestTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun requestedPermissions(): Set<String> =
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            ?.toSet()
            .orEmpty()

    private fun services(): List<ServiceInfo> =
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_SERVICES)
            .services
            ?.toList()
            .orEmpty()

    /** S 13.1: "A watch foreground service with the appropriate `health` service type." */
    @Test
    fun `the watch foreground service declares the health service type`() {
        val service = services().firstOrNull { it.name == ActiveWorkoutService::class.java.name }

        assertTrue(
            service != null,
            "The active-workout service is not declared. Declared: ${services().map { it.name }}",
        )
        assertTrue(
            service.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH != 0,
            "The service does not declare the health type, so a workout would be stopped mid-session",
        )
    }

    /** S 13.1: the declared type must be backed by the matching permission. */
    @Test
    fun `the watch app requests the health foreground service permission`() {
        val requested = requestedPermissions()

        assertTrue("android.permission.FOREGROUND_SERVICE" in requested)
        assertTrue("android.permission.FOREGROUND_SERVICE_HEALTH" in requested)
    }

    /** S 13.1: Wear OS 5.1 and lower compatibility requires BODY_SENSORS. */
    @Test
    fun `the watch app requests the legacy body sensors permission`() {
        assertTrue("android.permission.BODY_SENSORS" in requestedPermissions())
    }

    /** S 13.1: the modern health permission is declared for target API 36+. */
    @Test
    fun `the watch app declares the health read permission`() {
        assertTrue("android.permission.health.READ_HEART_RATE" in requestedPermissions())
    }

    /** S 13.1: "Request location only for workouts that actually collect route data." */
    @Test
    fun `the watch app requests no location permission`() {
        val location =
            setOf(
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_COARSE_LOCATION",
            )

        assertTrue(
            (requestedPermissions() intersect location).isEmpty(),
            "The watch app asks for location it has no feature for",
        )
    }

    // =================================================================
    // 13.1 Service lifecycle
    // =================================================================

    /** S 13.1: the service exists to keep an active workout alive. */
    @Test
    fun `the active workout service runs only while a workout is active`() {
        assertEquals(
            setOf(SessionStatus.ACTIVE, SessionStatus.PAUSED),
            SessionStatus.entries.filter { ActiveWorkoutServicePolicy.shouldRun(it) }.toSet(),
        )
    }

    /** S 13.1: the service stops once the workout is over. */
    @Test
    fun `the active workout service stops when the workout ends`() {
        assertFalse(ActiveWorkoutServicePolicy.shouldRun(SessionStatus.COMPLETED))
        assertFalse(ActiveWorkoutServicePolicy.shouldRun(SessionStatus.ABORTED))
    }

    /** S 13.1: the service "exposes an ongoing activity" while running. */
    @Test
    fun `the service exposes an ongoing activity while running`() {
        assertTrue(ActiveWorkoutServicePolicy.requiresOngoingActivity(SessionStatus.ACTIVE))
        assertFalse(ActiveWorkoutServicePolicy.requiresOngoingActivity(SessionStatus.COMPLETED))
    }

    /** S 13.1: a partial wake lock keeps the timer honest with the screen off. */
    @Test
    fun `the watch app requests a wake lock so timers survive the screen going off`() {
        assertTrue("android.permission.WAKE_LOCK" in requestedPermissions())
    }
}
