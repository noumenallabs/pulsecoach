package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/**
 * A titled group of content: the heading, and what belongs to it.
 *
 * AD-16 gives a screen one hero and then sections, so "a section" is a concept
 * this design already has rather than a grouping invented to remove a duplicate.
 * The settings screen was the case that forced it — four sections, each opening
 * with the same three lines of `Column` and a header — but the reason to name it
 * is not the line count. It is that the gap between a heading and its content is
 * the same gap everywhere, and a section whose heading sits further from its
 * content than the next section's heading does reads as belonging to the wrong
 * group.
 *
 * [trailing] is passed straight through to [PulseSectionHeader] so that a section
 * with a text action or a count does not need a second entry point.
 */
@Composable
fun PulseSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(PulseTheme.spacing.md),
    ) {
        PulseSectionHeader(title = title, trailing = trailing)
        content()
    }
}
