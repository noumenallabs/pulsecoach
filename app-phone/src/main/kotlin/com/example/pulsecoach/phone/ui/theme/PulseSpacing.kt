package com.example.pulsecoach.phone.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The spacing scale.
 *
 * The tell this avoids is uniform spacing: the same gap between everything, so a
 * screen has no groups and the eye has to read it linearly. Proximity is how a
 * layout says "these belong together", and that only works if the gap inside a
 * group is visibly smaller than the gap between groups. So the rule at every
 * call site is not "pick a number from the scale" but "use a small step inside a
 * group and a large step between groups".
 *
 * [MIN_TARGET_GAP] is not a style choice. UX AD-9 requires at least 8 dp between
 * adjacent interactive targets on top of the 48 dp minimum size, because two
 * correctly sized buttons placed flush are still two buttons a user will hit
 * wrongly. It is named here so the accessibility tests can assert the number
 * rather than repeat it.
 */
object PulseSpacing {
    /** Inside a single control: a chip's icon and its label. */
    val xxs: Dp = 2.dp

    /** Tight pairing: a value and its unit. */
    val xs: Dp = 4.dp

    /** The minimum gap between adjacent interactive targets (AD-9). */
    val sm: Dp = 8.dp

    /** Between lines inside one group. */
    val md: Dp = 12.dp

    /** The default padding inside a card, and the gap between sibling cards. */
    val lg: Dp = 16.dp

    /** Between groups within a screen. */
    val xl: Dp = 24.dp

    /** Between a screen's major sections. */
    val xxl: Dp = 32.dp

    /** Above a hero, so it is not crowded by the top bar. */
    val hero: Dp = 40.dp

    /** The horizontal inset of screen content. */
    val screenInset: Dp = 20.dp

    /** AD-9. The accessibility floor for the gap between two targets. */
    val MIN_TARGET_GAP: Dp = sm
}
