package com.example.pulsecoach.phone.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * The corner scale, and the one rule that keeps it from looking generated.
 *
 * The tell this avoids is a single radius applied to everything. A card, a chip,
 * a full-bleed hero, and a numeric key are different objects; giving them one
 * radius flattens them into the same object. Here the radius grows with the
 * size of the surface, which is what makes a large container look like a
 * container rather than a scaled-up card.
 *
 * The values are not evenly spaced on purpose. Evenly spaced scales read as
 * "defaults with a multiplier", and the eye reads the differences as noise
 * rather than as meaning.
 */
internal val PulseShapes =
    Shapes(
        // Inputs, small tags, the set-entry keypad's keys.
        extraSmall = RoundedCornerShape(10.dp),
        // Compact containers: a stat tile, an inline notice.
        small = RoundedCornerShape(14.dp),
        // The default card.
        medium = RoundedCornerShape(18.dp),
        // A sheet, or the hero container.
        large = RoundedCornerShape(26.dp),
        // A full-bleed surface that meets the screen edge on three sides.
        extraLarge = RoundedCornerShape(34.dp),
    )

/** Shapes that are not on the Material scale. */
object PulseShapeExtras {
    /**
     * Chips and filter pills.
     *
     * A percentage rather than a fixed radius: a pill must stay a pill when the
     * label wraps to two lines, and a fixed radius stops doing that at exactly
     * the point where the component is hardest to read.
     */
    val pill = RoundedCornerShape(percent = 50)
}
