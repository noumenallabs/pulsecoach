package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * A section title with an optional trailing action.
 *
 * The heading semantics are the point of having this component at all. A screen
 * reader user navigating by heading needs the section titles to be marked as
 * headings, and `MaterialTheme.typography.titleLarge` does not do that — size is
 * a visual property and heading-ness is a semantic one. Without this, the only
 * way to navigate a long screen is to read it linearly.
 *
 * [trailing] is a slot rather than a string-plus-callback so that a section can
 * carry a text action, an icon action, or a count, without this component
 * growing a variant per case.
 */
@Composable
fun PulseSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * A small label above a value, used inside cards.
 *
 * Exists so the "muted small label" pattern has one definition. It is the most
 * copied two-line pattern in any UI, and a second copy is where the tracking and
 * the muted colour drift apart.
 */
@Composable
fun PulseFieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
