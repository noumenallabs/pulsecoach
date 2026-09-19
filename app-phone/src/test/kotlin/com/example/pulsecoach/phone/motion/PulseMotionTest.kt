package com.example.pulsecoach.phone.motion

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.unit.dp
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * UX AD-40, AD-27 and AD-39: the motion tokens, and what reduced motion does to
 * them.
 *
 * These assertions are about the *properties* the tokens must have, not about
 * the numbers themselves. A test that restated each stiffness constant would
 * pass after any edit, including the edit that broke the token; a test that the
 * speed axis is ordered and that effects cannot overshoot fails when someone
 * reorders the composites or gives an effects token a bouncy damping ratio.
 */
class PulseMotionTest {
    // =================================================================
    // AD-40: what counts as reduced motion
    // =================================================================

    @Test
    fun `only a zero animator scale means reduced motion`() {
        // The platform's "remove animations" setting is a duration scale of
        // zero. A small non-zero scale is a user asking for less animation, not
        // for none, and treating it as none would override a choice they did not
        // make.
        assertTrue(isReducedMotion(0f), "A zero animator scale is the reduced-motion setting")
        assertFalse(isReducedMotion(0.5f), "A halved animator scale is not reduced motion")
        assertFalse(isReducedMotion(1f), "The default animator scale is not reduced motion")
    }

    @Test
    fun `reduced motion collapses spatial movement to instant`() {
        val reduced = PulseMotionTokens(reduceMotion = true)

        // Spatial motion has no information beyond the movement itself, so there
        // is nothing to preserve by shortening it. Instant is the honest
        // collapse: the end state arrives and the travel does not.
        assertIs<SnapSpec<Float>>(reduced.fastSpatial<Float>())
        assertIs<SnapSpec<Float>>(reduced.defaultSpatial<Float>())
        assertIs<SnapSpec<Float>>(reduced.slowSpatial<Float>())
    }

    @Test
    fun `reduced motion keeps a short fade for effects`() {
        val reduced = PulseMotionTokens(reduceMotion = true)

        // An effects animation carries information — a value changed — so it is
        // shortened rather than removed. Zeroing it would lose the change.
        val spec = reduced.defaultEffects<Float>()
        assertIs<TweenSpec<Float>>(spec)
        assertEquals(
            PulseMotion.REDUCED_EFFECTS_MILLIS,
            spec.durationMillis,
            "The reduced-motion effects substitute is a short fade, not an instant cut",
        )
    }

    @Test
    fun `the press scale is removed under reduced motion`() {
        // AD-31: the press is still conveyed by the click and the ripple, so
        // removing the scale loses nothing. That is what makes it safe to drop.
        assertEquals(1f, PulseMotionTokens(reduceMotion = true).pressScale)
        assertEquals(PulseMotion.PRESS_SCALE, PulseMotionTokens(reduceMotion = false).pressScale)
    }

    @Test
    fun `unreduced motion uses springs`() {
        val full = PulseMotionTokens(reduceMotion = false)

        assertIs<SpringSpec<Float>>(full.fastSpatial<Float>())
    }

    // =================================================================
    // AD-27 / AD-39: the composites themselves
    // =================================================================

    @Test
    fun `spatial composites may overshoot and effects composites may not`() {
        // Not a cosmetic distinction. An overshoot on opacity lands above 1 and
        // an overshoot on colour leaves the gamut, so effects must be critically
        // damped. Spatial properties have no such ceiling, and the small
        // momentum is what makes a fast gesture read as weight rather than as a
        // snap.
        val spatial =
            listOf(
                PulseMotion.fastSpatial<Float>(),
                PulseMotion.defaultSpatial<Float>(),
                PulseMotion.slowSpatial<Float>(),
            )
        val effects =
            listOf(
                PulseMotion.fastEffects<Float>(),
                PulseMotion.defaultEffects<Float>(),
                PulseMotion.slowEffects<Float>(),
            )

        spatial.forEach {
            assertTrue(it.dampingRatio < 1f, "A spatial composite must be able to overshoot")
        }
        effects.forEach {
            assertEquals(1f, it.dampingRatio, 1e-6f, "An effects composite must not overshoot")
        }
    }

    @Test
    fun `the speed axis runs fast then default then slow`() {
        // Stiffness is the speed axis: a stiffer spring settles sooner. If the
        // ordering inverts, "fast" is slower than "slow" and every call site that
        // reached for the right token gets the wrong feel with no compile error.
        val fastSpatial = PulseMotion.fastSpatial<Float>().stiffness
        val defaultSpatial = PulseMotion.defaultSpatial<Float>().stiffness
        val slowSpatial = PulseMotion.slowSpatial<Float>().stiffness

        val fastEffects = PulseMotion.fastEffects<Float>().stiffness
        val defaultEffects = PulseMotion.defaultEffects<Float>().stiffness
        val slowEffects = PulseMotion.slowEffects<Float>().stiffness

        assertTrue(fastSpatial > defaultSpatial, "fast spatial must be stiffer than default")
        assertTrue(defaultSpatial > slowSpatial, "default spatial must be stiffer than slow")
        assertTrue(fastEffects > defaultEffects, "fast effects must be stiffer than default")
        assertTrue(defaultEffects > slowEffects, "default effects must be stiffer than slow")
    }

    @Test
    fun `the fallback curves are the published ones`() {
        // AD-28 reserves fixed durations for self-terminating sequences, and the
        // spec's curve table is the only published numeric description of these
        // tokens. Pinning the durations here means a careless edit to the curve
        // table is caught, since nothing else in the app depends on them yet.
        assertEquals(350, PulseMotion.FallbackCurves.FAST_SPATIAL_MILLIS)
        assertEquals(500, PulseMotion.FallbackCurves.DEFAULT_SPATIAL_MILLIS)
        assertEquals(650, PulseMotion.FallbackCurves.SLOW_SPATIAL_MILLIS)
        assertEquals(150, PulseMotion.FallbackCurves.FAST_EFFECTS_MILLIS)
        assertEquals(200, PulseMotion.FallbackCurves.DEFAULT_EFFECTS_MILLIS)
        assertEquals(300, PulseMotion.FallbackCurves.SLOW_EFFECTS_MILLIS)
    }

    @Test
    fun `the predictive-back specs are the published ones`() {
        // AD-25, and the plan's section 4.1 puts these specs in the motion module.
        // Nothing implements predictive back yet, which is exactly the condition
        // that makes pinning them worth a test: the values were adopted verbatim
        // from the published spec rather than invented, and an unpinned table with
        // no consumer can drift back to a plausible-looking set of numbers
        // without anything failing. Same reasoning as the fallback curves above.
        assertEquals(1.0f, PulseMotion.PredictiveBack.EXIT_SCALE_FROM)
        assertEquals(0.9f, PulseMotion.PredictiveBack.EXIT_SCALE_TO)
        assertEquals(1.1f, PulseMotion.PredictiveBack.ENTER_SCALE_FROM)
        assertEquals(1.0f, PulseMotion.PredictiveBack.ENTER_SCALE_TO)
        assertEquals(0.35f, PulseMotion.PredictiveBack.FADE_THROUGH_PROGRESS)
        assertEquals(8.dp, PulseMotion.PredictiveBack.SCREEN_MARGIN)
    }

    @Test
    fun `the fallback duration is ignored when motion is reduced`() {
        // A fixed-duration fallback is still motion, so AD-40 applies to it too.
        // Forgetting this one path would leave a single animating element on an
        // otherwise still screen, which is worse than either extreme.
        val reduced = PulseMotionTokens(reduceMotion = true)
        assertIs<SnapSpec<Float>>(reduced.spatialFallback<Float>(durationMillis = 500))
    }
}
