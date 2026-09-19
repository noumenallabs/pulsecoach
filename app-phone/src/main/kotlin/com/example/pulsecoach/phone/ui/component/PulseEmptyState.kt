package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/**
 * The screen a list shows before it has anything to show.
 *
 * UX AD-5 requires every list to have a terminal state, and this is the other end
 * of the same requirement: a list that can end must also be able to say it has
 * not begun. Without it, an empty Library is a blank screen, which reads as a
 * failure rather than as a state.
 *
 * Two deliberate layout choices. The content is left-aligned rather than centred,
 * because centred text of more than one line has a ragged left edge that makes
 * it slower to read, and this component exists to be read. The icon is drawn
 * bare rather than inside a tinted rounded square — a container around a single
 * glyph is decoration that adds a shape without adding meaning, and it is one of
 * the most reliable signals that a screen was assembled from a template.
 *
 * [action] is a slot so the component does not need to know whether the way out
 * of the empty state is a button, a link, or nothing at all.
 */
@Composable
fun PulseEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(PulseTheme.spacing.md),
    ) {
        Icon(
            imageVector = icon,
            // The title below carries the meaning; a description here would make
            // a screen reader announce the state twice.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            action()
        }
    }
}
