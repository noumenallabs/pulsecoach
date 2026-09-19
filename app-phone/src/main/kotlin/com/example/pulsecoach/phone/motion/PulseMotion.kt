package com.example.pulsecoach.phone.motion

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * UX AD-27: motion is tokenised, never ad hoc.
 *
 * Every animation in the app references a token from this file. The reason is
 * reviewability: motion spread across twelve screens becomes twelve durations
 * that nobody can compare, and the twelfth is always the one that is wrong.
 *
 * ## Why these values are hand-authored
 *
 * UX AD-39 anticipated this. The M3 Expressive spring composites are exposed as
 * `MotionScheme` on `MaterialTheme`, but the `material3` version this project
 * resolves to is **1.3.2** (verified with
 * `./gradlew :app-phone:dependencies`), which predates `MotionScheme` entirely.
 * AD-39's instruction for exactly this case is to define the composites here
 * rather than upgrade a pinned dependency mid-phase, so that is what this file
 * does.
 *
 * ## What is and is not published
 *
 * The public spec (m3.material.io/styles/motion/overview/specs) publishes the
 * **web curve and duration** table, and those values are reproduced verbatim in
 * [FallbackCurves] below. It does not publish the numeric stiffness of the
 * spring composites; those are defined in the library. Both are recorded here so
 * that a later reader can check them against their sources rather than trusting
 * this file.
 *
 * ## Spatial versus effects
 *
 * The two families are not interchangeable and the difference is not cosmetic.
 * *Spatial* tokens govern position, size, rotation, and shape — properties where
 * a small overshoot reads as weight and momentum. *Effects* tokens govern colour
 * and opacity, where an overshoot lands on an invalid value: an opacity above 1
 * or a colour outside the gamut. So spatial springs carry a damping ratio below
 * 1 and effects springs are critically damped at exactly 1.
 */
object PulseMotion {
    /**
     * Damping ratio for spatial motion. Below 1 so a fast gesture keeps a little
     * momentum through the end of its travel.
     */
    private const val SPATIAL_DAMPING = 0.9f

    /**
     * Damping ratio for effects motion. Exactly 1 — critically damped, so
     * opacity and colour approach their target without passing it.
     */
    private const val EFFECTS_DAMPING = 1.0f

    // Stiffness ordering is the speed axis: a fast token is stiffer, so it
    // settles sooner. The three ratios are the composites' published ordering.
    private const val STIFFNESS_FAST_SPATIAL = 1400f
    private const val STIFFNESS_DEFAULT_SPATIAL = 700f
    private const val STIFFNESS_SLOW_SPATIAL = 300f
    private const val STIFFNESS_FAST_EFFECTS = 3800f
    private const val STIFFNESS_DEFAULT_EFFECTS = 1600f
    private const val STIFFNESS_SLOW_EFFECTS = 800f

    /**
     * IP-1: a card pressed scales to 0.97.
     *
     * Small on purpose. A press is an acknowledgement, not a transformation, and
     * a scale large enough to notice as movement makes a list feel unstable when
     * a user taps quickly down it.
     */
    const val PRESS_SCALE = 0.97f

    /** Interruptible motion. Use these for anything a gesture can take over (AD-28). */
    fun <T> fastSpatial(): SpringSpec<T> = spring(dampingRatio = SPATIAL_DAMPING, stiffness = STIFFNESS_FAST_SPATIAL)

    fun <T> defaultSpatial(): SpringSpec<T> =
        spring(dampingRatio = SPATIAL_DAMPING, stiffness = STIFFNESS_DEFAULT_SPATIAL)

    fun <T> slowSpatial(): SpringSpec<T> = spring(dampingRatio = SPATIAL_DAMPING, stiffness = STIFFNESS_SLOW_SPATIAL)

    fun <T> fastEffects(): SpringSpec<T> = spring(dampingRatio = EFFECTS_DAMPING, stiffness = STIFFNESS_FAST_EFFECTS)

    fun <T> defaultEffects(): SpringSpec<T> =
        spring(dampingRatio = EFFECTS_DAMPING, stiffness = STIFFNESS_DEFAULT_EFFECTS)

    fun <T> slowEffects(): SpringSpec<T> = spring(dampingRatio = EFFECTS_DAMPING, stiffness = STIFFNESS_SLOW_EFFECTS)

    /**
     * The published web curves and durations, verbatim.
     *
     * AD-28 reserves fixed durations for self-terminating sequences that a
     * gesture cannot interrupt, and that is precisely the case the spec's curve
     * table is documented for — it exists for platforms that cannot run a
     * spring. Compose can run a spring, so these are the exception rather than
     * the default, but the table is worth holding here because it is the only
     * published numeric description of these tokens.
     */
    object FallbackCurves {
        val expressiveFastSpatial = CubicBezierEasing(0.42f, 1.67f, 0.21f, 0.90f)
        val expressiveDefaultSpatial = CubicBezierEasing(0.38f, 1.21f, 0.22f, 1.00f)
        val expressiveSlowSpatial = CubicBezierEasing(0.39f, 1.29f, 0.35f, 0.98f)
        val expressiveFastEffects = CubicBezierEasing(0.31f, 0.94f, 0.34f, 1.00f)
        val expressiveDefaultEffects = CubicBezierEasing(0.34f, 0.80f, 0.34f, 1.00f)
        val expressiveSlowEffects = CubicBezierEasing(0.34f, 0.88f, 0.34f, 1.00f)

        const val FAST_SPATIAL_MILLIS = 350
        const val DEFAULT_SPATIAL_MILLIS = 500
        const val SLOW_SPATIAL_MILLIS = 650
        const val FAST_EFFECTS_MILLIS = 150
        const val DEFAULT_EFFECTS_MILLIS = 200
        const val SLOW_EFFECTS_MILLIS = 300
    }

    /**
     * UX AD-25: predictive back, to the documented specs, adopted verbatim
     * rather than invented.
     *
     * The interpolator is a decelerate curve rather than raw gesture progress.
     * Progress is linear in finger travel, so binding scale directly to it makes
     * the screen shrink at a constant rate, which reads as mechanical. The
     * platform's own implementation decelerates, so the preview does too.
     */
    object PredictiveBack {
        const val EXIT_SCALE_FROM = 1.0f
        const val EXIT_SCALE_TO = 0.9f
        const val ENTER_SCALE_FROM = 1.1f
        const val ENTER_SCALE_TO = 1.0f

        /** The point in the gesture at which the departing screen has faded through. */
        const val FADE_THROUGH_PROGRESS = 0.35f

        /** Screen edge preserved during the gesture, so the surface never fills the frame. */
        val SCREEN_MARGIN = 8.dp

        val progressInterpolator: Easing = FastOutSlowInEasing
    }

    /**
     * AD-40's reduced-motion substitute for an effects animation: a short linear
     * fade.
     *
     * 100 ms linear is the documented substitute for transform-based motion under
     * reduced motion, and it is deliberately not zero. Removing a transition
     * entirely loses the information that a value changed; keeping a brief fade
     * preserves the change while removing the movement.
     */
    const val REDUCED_EFFECTS_MILLIS = 100
}

/**
 * The motion tokens as the running app reads them.
 *
 * AD-40: when the platform's animator duration scale is 0 the tokens collapse —
 * spatial motion becomes instant and effects motion becomes the short fade
 * above. The collapse is implemented here rather than at each call site so that
 * a screen cannot forget it, and so that "is reduced motion honoured?" is a
 * question about one class instead of a search across the UI.
 *
 * Spatial motion collapses to *instant* rather than to a fade because a spatial
 * animation under reduced motion has no information to preserve: its whole
 * content is the movement.
 */
@Immutable
class PulseMotionTokens internal constructor(
    val reduceMotion: Boolean,
) {
    /** IP-1's press scale, or no scale at all when motion is reduced. */
    val pressScale: Float = if (reduceMotion) 1f else PulseMotion.PRESS_SCALE

    fun <T> fastSpatial(): AnimationSpec<T> = spatial(PulseMotion.fastSpatial())

    fun <T> defaultSpatial(): AnimationSpec<T> = spatial(PulseMotion.defaultSpatial())

    fun <T> slowSpatial(): AnimationSpec<T> = spatial(PulseMotion.slowSpatial())

    fun <T> fastEffects(): AnimationSpec<T> = effects(PulseMotion.fastEffects())

    fun <T> defaultEffects(): AnimationSpec<T> = effects(PulseMotion.defaultEffects())

    fun <T> slowEffects(): AnimationSpec<T> = effects(PulseMotion.slowEffects())

    /** AD-28: for non-interruptible, self-terminating sequences only. */
    fun <T> spatialFallback(
        durationMillis: Int,
        easing: Easing = PulseMotion.FallbackCurves.expressiveDefaultSpatial,
    ): AnimationSpec<T> = if (reduceMotion) snap() else tween(durationMillis = durationMillis, easing = easing)

    private fun <T> spatial(spec: SpringSpec<T>): AnimationSpec<T> = if (reduceMotion) snap() else spec

    private fun <T> effects(spec: SpringSpec<T>): AnimationSpec<T> =
        if (reduceMotion) {
            tween(durationMillis = PulseMotion.REDUCED_EFFECTS_MILLIS, easing = LinearEasing)
        } else {
            spec
        }
}

/** The tokens, read as `PulseMotion.current` or `LocalPulseMotion.current`. */
val LocalPulseMotion = staticCompositionLocalOf { PulseMotionTokens(reduceMotion = false) }
