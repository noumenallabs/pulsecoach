package com.example.pulsecoach.phone.platform

import com.example.pulsecoach.phone.health.DegradedModeMessage
import com.example.pulsecoach.phone.health.DegradedModePolicy
import com.example.pulsecoach.phone.health.HealthConnectGate
import com.example.pulsecoach.phone.health.StartFailureCode
import com.example.pulsecoach.phone.health.StartOutcome
import com.example.pulsecoach.phone.health.StartRequest
import com.example.pulsecoach.phone.health.WatchCapability
import com.example.pulsecoach.phone.health.WatchWorkoutMode
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Spec 16 and spec 18.4: permissions and degraded modes.
 *
 * Every one of these is a "what happens when the happy path is unavailable"
 * rule, which is exactly where an app either degrades gracefully or crashes.
 */
class PermissionsTest {
    // =================================================================
    // 16 Health permission denied / revoked
    // =================================================================

    /** S 16: "Health permission denied → continue timer/manual workout; explain missing HR." */
    @Test
    fun `denied health permission continues a timer and manual workout`() {
        val capabilities = DegradedModePolicy.forPermissions(healthPermissionGranted = false)

        assertTrue(capabilities.timer, "The timer must keep running without heart rate")
        assertTrue(capabilities.manualSets, "Manual sets must keep working without heart rate")
        assertFalse(capabilities.heartRateCoaching, "HR coaching cannot run without a heart rate")
        assertEquals(DegradedModeMessage.EXPLAIN_MISSING_HEART_RATE, capabilities.message)
    }

    /** S 16: a granted permission keeps full capability and needs no explanation. */
    @Test
    fun `granted health permission enables heart rate coaching`() {
        val capabilities = DegradedModePolicy.forPermissions(healthPermissionGranted = true)

        assertTrue(capabilities.heartRateCoaching)
        assertEquals(null, capabilities.message)
    }

    /** S 18.4: "Revoked permission mid-session degrades rather than crashes." */
    @Test
    fun `revoking permission mid session degrades without ending the workout`() {
        val running = DegradedModePolicy.forPermissions(healthPermissionGranted = true)

        val degraded = DegradedModePolicy.degrade(running, healthPermissionGranted = false)

        assertTrue(degraded.timer, "The running timer was stopped by a permission change")
        assertTrue(degraded.manualSets, "Manual sets were disabled by a permission change")
        assertFalse(degraded.heartRateCoaching)
        assertEquals(DegradedModeMessage.EXPLAIN_MISSING_HEART_RATE, degraded.message)
    }

    /** S 18.4: re-granting permission restores coaching rather than requiring a restart. */
    @Test
    fun `regranting permission restores coaching`() {
        val degraded = DegradedModePolicy.forPermissions(healthPermissionGranted = false)

        val restored = DegradedModePolicy.degrade(degraded, healthPermissionGranted = true)

        assertTrue(restored.heartRateCoaching)
        assertEquals(null, restored.message)
    }

    // =================================================================
    // 3.1 / 13.1 Runtime capability checks
    // =================================================================

    /** S 3.1: capability is queried at runtime, "never assumed from device model". */
    @Test
    fun `watch capability is decided from reported capabilities not the device model`() {
        assertEquals(
            WatchWorkoutMode.FULL,
            WatchWorkoutMode.resolve(setOf(WatchCapability.HEART_RATE, WatchCapability.EXERCISE_TYPE)),
        )
    }

    /** S 13.1: a watch that cannot report heart rate runs a timer-only workout. */
    @Test
    fun `a watch without heart rate capability falls back to timer only`() {
        assertEquals(
            WatchWorkoutMode.TIMER_ONLY,
            WatchWorkoutMode.resolve(setOf(WatchCapability.EXERCISE_TYPE)),
        )
    }

    /** S 16: "Health Services unavailable → timer/manual mode with explicit status." */
    @Test
    fun `a watch reporting no capabilities runs a timer only workout`() {
        assertEquals(WatchWorkoutMode.TIMER_ONLY, WatchWorkoutMode.resolve(emptySet()))
        assertFalse(WatchWorkoutMode.TIMER_ONLY.heartRateCoaching)
        assertTrue(WatchWorkoutMode.TIMER_ONLY.hasExplicitStatus)
    }

    // =================================================================
    // 16 Start failures
    // =================================================================

    /** S 16: "Exercise already owned → do not steal it; show actionable start failure." */
    @Test
    fun `an exercise owned by another app produces an actionable failure`() {
        val outcome = StartRequest(exerciseAlreadyOwned = true, healthServicesAvailable = true).resolve()

        val failure = assertIs<StartOutcome.ActionableFailure>(outcome)
        assertEquals(StartFailureCode.EXERCISE_ALREADY_OWNED, failure.code)
        assertTrue(failure.isActionable, "The failure gave the user nothing to do")
    }

    /** S 16: Health Services being unavailable is reported, not hidden. */
    @Test
    fun `missing health services produce an explicit status rather than a silent failure`() {
        val outcome = StartRequest(exerciseAlreadyOwned = false, healthServicesAvailable = false).resolve()

        val failure = assertIs<StartOutcome.ActionableFailure>(outcome)
        assertEquals(StartFailureCode.HEALTH_SERVICES_UNAVAILABLE, failure.code)
    }

    /** S 16: a startable request simply starts. */
    @Test
    fun `a startable request starts`() {
        assertEquals(
            StartOutcome.Started,
            StartRequest(exerciseAlreadyOwned = false, healthServicesAvailable = true).resolve(),
        )
    }

    // =================================================================
    // 4.1.5 / 18.4 Health Connect opt-in and partial grants
    // =================================================================

    /** S 4.1.5: "Health Connect stays off until explicitly enabled." */
    @Test
    fun `health connect is off until it is explicitly enabled`() {
        val gate = HealthConnectGate(requestedScopes = setOf("HeartRate", "Exercise"))

        assertFalse(gate.isEnabled, "Health Connect was on before the user enabled it")
        assertTrue(
            gate.grantedScopes(setOf("HeartRate", "Exercise")).isEmpty(),
            "Scopes were reported as granted while Health Connect was off",
        )

        gate.enable()
        assertTrue(gate.isEnabled)
        assertEquals(setOf("HeartRate", "Exercise"), gate.grantedScopes(setOf("HeartRate", "Exercise")))
    }

    /** S 18.4: "Partial Health Connect permission grants only the granted scopes." */
    @Test
    fun `a partial grant exposes only the granted scopes`() {
        val gate = HealthConnectGate(requestedScopes = setOf("HeartRate", "Exercise", "Sleep")).also { it.enable() }

        assertEquals(setOf("HeartRate"), gate.grantedScopes(setOf("HeartRate")))
    }

    /** S 15: a scope that was never requested is never used, even if it is granted. */
    @Test
    fun `a scope that was never requested is never used`() {
        val gate = HealthConnectGate(requestedScopes = setOf("HeartRate")).also { it.enable() }

        assertTrue(gate.grantedScopes(setOf("HeartRate", "Sleep")).none { it == "Sleep" })
    }

    /** S 4.1.5: the user can turn Health Connect off again. */
    @Test
    fun `disabling health connect withdraws every scope`() {
        val gate = HealthConnectGate(requestedScopes = setOf("HeartRate")).also { it.enable() }

        gate.disable()

        assertFalse(gate.isEnabled)
        assertTrue(gate.grantedScopes(setOf("HeartRate")).isEmpty())
    }
}
