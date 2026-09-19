package com.example.pulsecoach.phone

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.pulsecoach.phone.service.CompanionCueService
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 12.1, spec 13.2, spec 22: the phone app's declared platform surface.
 *
 * These assertions are about the *manifest*, because that is where an app
 * over-asks for permissions and where a missing service declaration turns a
 * foreground workout into a process the system kills. Reading the merged
 * manifest through the package manager tests what the platform will actually
 * see, not what a source file happens to say.
 */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun requestedPermissions(): Set<String> =
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            ?.toSet()
            .orEmpty()

    /** S 12.1: "TTS playback alone does not justify requesting [Bluetooth]." */
    @Test
    fun `the phone app requests no Bluetooth permission`() {
        val bluetooth =
            setOf(
                "android.permission.BLUETOOTH",
                "android.permission.BLUETOOTH_ADMIN",
                "android.permission.BLUETOOTH_SCAN",
                "android.permission.BLUETOOTH_CONNECT",
                "android.permission.BLUETOOTH_ADVERTISE",
            )

        val requested = requestedPermissions() intersect bluetooth

        assertTrue(
            requested.isEmpty(),
            "The phone app asks for Bluetooth permission it does not need: $requested",
        )
    }

    /** S 13.2: "Do not request unrestricted battery-optimization exemption during onboarding." */
    @Test
    fun `the phone app does not request a battery optimisation exemption`() {
        assertFalse(
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in requestedPermissions(),
            "The app asks to be exempted from battery optimisation",
        )
    }

    /** S 13.2: the companion service is declared, so it can be started in the foreground. */
    @Test
    fun `the phone app declares the companion cue service`() {
        val services =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_SERVICES)
                .services
                ?.map { it.name }
                .orEmpty()

        assertTrue(
            CompanionCueService::class.java.name in services,
            "The companion service is not declared, so it cannot run in the foreground. Declared: $services",
        )
    }

    /** S 13.2: a foreground service needs the matching permission for its type. */
    @Test
    fun `the phone app requests the foreground service permissions it declares`() {
        val requested = requestedPermissions()

        assertTrue("android.permission.FOREGROUND_SERVICE" in requested)
        assertTrue("android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" in requested)
    }

    /** S 15: an ongoing workout notification is the only reason notifications are requested. */
    @Test
    fun `the phone app requests notification permission for the ongoing notification`() {
        assertTrue("android.permission.POST_NOTIFICATIONS" in requestedPermissions())
    }

    /** S 13.1 / S 22: location is requested only for features that collect route data. */
    @Test
    fun `the phone app requests no location permission`() {
        val location =
            setOf(
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_BACKGROUND_LOCATION",
            )

        assertTrue(
            (requestedPermissions() intersect location).isEmpty(),
            "The app asks for location it has no feature for",
        )
    }
}
