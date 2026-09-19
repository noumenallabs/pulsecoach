package com.example.pulsecoach.phone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * UX AD-17: tonal surfaces instead of borders, three elevation levels maximum.
 *
 * A border around every card costs contrast, and contrast is a fixed budget that
 * the screen's hero needs more. So separation is expressed as a step in surface
 * luminance: an element sits on the background, on a raised container, or on the
 * highest container. Three levels, because a fourth is indistinguishable at
 * these luminance steps on a phone in daylight, and an indistinguishable level
 * is a level that gets used arbitrarily.
 *
 * Shadows are deliberately zero. A shadow and a tonal step are two ways to say
 * the same thing, and using both makes an element look like it is floating at a
 * height nobody chose. The tonal step is the one that survives a dark theme,
 * where a shadow on a near-black background is invisible anyway.
 */
enum class PulseSurfaceLevel {
    /** The screen background. Content that is not a container. */
    Base,

    /** The default card. */
    Raised,

    /** A card nested inside a card, or the one element the screen is about. */
    Highest,
}

object PulseElevation {
    /** AD-17's ceiling. Exposed so a test can assert the design has not drifted past it. */
    const val LEVELS: Int = 3

    @Composable
    fun colorFor(level: PulseSurfaceLevel): Color =
        when (level) {
            PulseSurfaceLevel.Base -> MaterialTheme.colorScheme.surface
            PulseSurfaceLevel.Raised -> MaterialTheme.colorScheme.surfaceContainer
            PulseSurfaceLevel.Highest -> MaterialTheme.colorScheme.surfaceContainerHighest
        }
}
