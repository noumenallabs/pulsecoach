package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/**
 * A filter pill.
 *
 * UX AD-21: colour is never the only state indicator. The selected chip is
 * tinted *and* carries a check mark, because the tint alone is invisible to a
 * user who cannot distinguish the two container colours — which, at these
 * luminance steps, is a larger group than it sounds.
 *
 * The state is exposed with [selectable] and `Role.Checkbox` rather than with
 * `clickable`, so assistive technology announces it as a toggle with a state
 * rather than as a button that does something unspecified. A chip that says
 * "Chest" and is silently selected is a chip a screen-reader user cannot
 * evaluate before activating it.
 *
 * The 48 dp touch target comes from [minimumInteractiveComponentSize] rather than
 * from a minimum height: a pill drawn 48 dp tall looks like a button, and the
 * requirement is about the area a finger can hit, not about the area the colour
 * covers.
 */
@Composable
fun PulseChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container: Color =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val content: Color =
        if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    // Hoisted out of the chain below so every element of that chain stays a
    // single-line call. A multi-line call in the middle of a chain forces the
    // next element onto the closing parenthesis, which is legal and reads like a
    // typo.
    val selectableModifier =
        Modifier.selectable(
            selected = selected,
            role = Role.Checkbox,
            onClick = onClick,
        )

    Row(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clip(PulseTheme.shapes.pill)
                .background(container)
                .then(selectableModifier)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(PulseTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                // The label already names the chip; the tick repeats the state
                // visually, so it is decorative to a screen reader.
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
        )
    }
}
