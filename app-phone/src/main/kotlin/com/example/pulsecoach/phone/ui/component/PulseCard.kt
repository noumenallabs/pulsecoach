package com.example.pulsecoach.phone.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import com.example.pulsecoach.phone.ui.TouchTargets
import com.example.pulsecoach.phone.ui.theme.PulseElevation
import com.example.pulsecoach.phone.ui.theme.PulseSurfaceLevel
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/**
 * The app's one container.
 *
 * There is a single card component rather than one per screen because the
 * alternative — four cards that each look almost the same — is the most
 * reliable way to end up with four slightly different paddings and radii. The
 * variation a screen needs is expressed through [level], not by copying the
 * component.
 *
 * The press behaviour is UX IP-1: a press scales to 0.97 on the fast spatial
 * token, and the scale is applied on `graphicsLayer` so it is a draw-time
 * transform rather than a layout pass. Under reduced motion
 * [PulseTheme.motion]'s `pressScale` is 1, so the card does not move at all —
 * and nothing is lost, because the press is also conveyed by the ripple and by
 * the click itself. That is AD-31's test for whether an animation was decoration.
 *
 * [onClickLabel] is a separate parameter rather than a defaulted string because a
 * screen reader announcing "Button" on a card that opens a specific plan is a
 * failure of the same rule the existing workout controls already follow: a
 * control says what it does.
 */
@Composable
fun PulseCard(
    modifier: Modifier = Modifier,
    level: PulseSurfaceLevel = PulseSurfaceLevel.Raised,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = PulseTheme.motion
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) motion.pressScale else 1f,
        animationSpec = motion.fastSpatial(),
        label = "pulse-card-press",
    )

    val shape = MaterialTheme.shapes.medium
    val clickModifier =
        if (onClick == null) {
            Modifier
        } else {
            Modifier.clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
        }

    Column(
        modifier =
            modifier
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .clip(shape)
                .background(PulseElevation.colorFor(level))
                .then(clickModifier)
                .defaultMinSize(minHeight = TouchTargets.MINIMUM)
                .padding(PulseTheme.spacing.lg),
        content = content,
    )
}
