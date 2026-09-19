package com.example.pulsecoach.phone.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.pulsecoach.phone.ui.TouchTargets
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The design tokens, asserted as properties rather than as values.
 *
 * Every check here is a claim the design makes that a future edit could silently
 * break. Contrast in particular: the palette was chosen by hand, and a hand-picked
 * colour is exactly the kind of thing that looks fine on the machine it was
 * chosen on and fails on a cheap panel in daylight. Nothing else in the suite
 * would notice.
 */
class DesignTokenTest {
    // =================================================================
    // C 17 / AD-9: the interaction floors
    // =================================================================

    /** C 17: "Minimum interactive touch target is 48 dp in native PulseCoach." */
    @Test
    fun `the touch target floor is at least forty eight dp`() {
        assertTrue(
            TouchTargets.MINIMUM >= 48.dp,
            "The touch target floor is ${TouchTargets.MINIMUM}, below the 48 dp contract",
        )
    }

    /** AD-9: two correctly sized targets placed flush are still two targets users miss. */
    @Test
    fun `adjacent targets are separated by at least eight dp`() {
        assertTrue(
            PulseSpacing.MIN_TARGET_GAP >= 8.dp,
            "The minimum gap is ${PulseSpacing.MIN_TARGET_GAP}, below the 8 dp AD-9 floor",
        )
    }

    // =================================================================
    // AD-17: three elevation levels, and no fourth
    // =================================================================

    /** AD-17: "three elevation levels maximum." */
    @Test
    fun `elevation stops at three levels`() {
        assertEquals(
            PulseElevation.LEVELS,
            PulseSurfaceLevel.entries.size,
            "The surface levels and the declared ceiling disagree",
        )
    }

    // =================================================================
    // AD-18: the type scale carries hierarchy
    // =================================================================

    /**
     * AD-18 makes the type scale the substitute for imagery, so a flat scale is
     * not a style regression — it is the loss of the app's only hierarchy
     * mechanism. The assertion walks the scale from display to label and
     * requires it to descend strictly.
     */
    @Test
    fun `the type scale descends from display to label`() {
        val sizes =
            listOf(
                "displaySmall" to PulseTypography.displaySmall.fontSize.value,
                "headlineSmall" to PulseTypography.headlineSmall.fontSize.value,
                "titleLarge" to PulseTypography.titleLarge.fontSize.value,
                "bodyMedium" to PulseTypography.bodyMedium.fontSize.value,
                "labelSmall" to PulseTypography.labelSmall.fontSize.value,
            )

        sizes.zipWithNext { (largerName, larger), (smallerName, smaller) ->
            assertTrue(
                larger > smaller,
                "$largerName (${larger}sp) must be larger than $smallerName (${smaller}sp)",
            )
        }
    }

    // =================================================================
    // WCAG contrast
    // =================================================================

    /** Body text must reach WCAG AA: 4.5:1 against the surface it sits on. */
    @Test
    fun `body text reaches AA contrast in both schemes`() {
        assertBodyContrast("dark onSurface on surface", PulseDarkColorScheme.onSurface, PulseDarkColorScheme.surface)
        assertBodyContrast(
            "dark onSurfaceVariant on surfaceContainer",
            PulseDarkColorScheme.onSurfaceVariant,
            PulseDarkColorScheme.surfaceContainer,
        )
        assertBodyContrast("light onSurface on surface", PulseLightColorScheme.onSurface, PulseLightColorScheme.surface)
        assertBodyContrast(
            "light onSurfaceVariant on surfaceContainer",
            PulseLightColorScheme.onSurfaceVariant,
            PulseLightColorScheme.surfaceContainer,
        )
    }

    /** A filled button's label must be readable on the button. */
    @Test
    fun `primary action labels reach AA contrast in both schemes`() {
        assertBodyContrast("dark onPrimary on primary", PulseDarkColorScheme.onPrimary, PulseDarkColorScheme.primary)
        assertBodyContrast("light onPrimary on primary", PulseLightColorScheme.onPrimary, PulseLightColorScheme.primary)
    }

    /**
     * The accent is used for large numbers and for non-text UI, where WCAG asks
     * for 3:1 rather than 4.5:1. The lower threshold is not a concession: a
     * display-size numeral is not body text, and holding it to the text ratio
     * would push the accent toward black and cost the palette its point.
     */
    @Test
    fun `the accent reaches the non-text contrast floor in both schemes`() {
        assertNonTextContrast("dark primary on surface", PulseDarkColorScheme.primary, PulseDarkColorScheme.surface)
        assertNonTextContrast("light primary on surface", PulseLightColorScheme.primary, PulseLightColorScheme.surface)
    }

    private fun assertBodyContrast(
        what: String,
        foreground: Color,
        background: Color,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(ratio >= 4.5, "$what has a contrast ratio of ${round(ratio)}, below the 4.5:1 AA floor")
    }

    private fun assertNonTextContrast(
        what: String,
        foreground: Color,
        background: Color,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(ratio >= 3.0, "$what has a contrast ratio of ${round(ratio)}, below the 3:1 floor")
    }

    private fun round(value: Double): Double = kotlin.math.round(value * 100) / 100.0
}

/**
 * The WCAG 2.1 relative luminance of a colour.
 *
 * The sRGB transfer function is applied per channel before weighting, because
 * luminance is linear in light and the encoded channel values are not. Skipping
 * that step is the usual way a contrast check ends up reporting a ratio that
 * looks plausible and is wrong.
 */
private fun relativeLuminance(color: Color): Double {
    fun linear(channel: Float): Double {
        val encoded = channel.toDouble()
        return if (encoded <= 0.03928) {
            encoded / 12.92
        } else {
            ((encoded + 0.055) / 1.055).pow(2.4)
        }
    }

    return (0.2126 * linear(color.red)) + (0.7152 * linear(color.green)) + (0.0722 * linear(color.blue))
}

/** The WCAG contrast ratio, from 1:1 to 21:1. */
private fun contrastRatio(
    first: Color,
    second: Color,
): Double {
    val a = relativeLuminance(first)
    val b = relativeLuminance(second)
    return (max(a, b) + 0.05) / (min(a, b) + 0.05)
}
