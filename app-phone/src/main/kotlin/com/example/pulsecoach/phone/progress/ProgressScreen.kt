package com.example.pulsecoach.phone.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.pulsecoach.phone.ui.component.PulseCard
import com.example.pulsecoach.phone.ui.component.PulseEmptyState
import com.example.pulsecoach.phone.ui.component.PulseFieldLabel
import com.example.pulsecoach.phone.ui.component.PulseScreen
import com.example.pulsecoach.phone.ui.component.PulseSection
import com.example.pulsecoach.phone.ui.theme.PulseTheme
import kotlinx.collections.immutable.toPersistentList

/** Test handles for Progress. */
object ProgressTags {
    const val CONSISTENCY_CARD = "progress-consistency-card"
    const val EMPTY_STATE = "progress-empty"
}

/** The strip shows four weeks. Long enough to show a pattern, short enough to read. */
private const val CONSISTENCY_DAYS = 28

/**
 * The progress surface.
 *
 * AD-36 governs the consistency card and the copy around it: the strip is a
 * record of what happened, and the caption states what the cells mean without
 * asking the user to maintain anything. There is deliberately no streak number,
 * because a streak number is a threat with a date on it.
 *
 * The strip is rendered with no trained days, which is the truthful state before
 * the history query exists. It is worth rendering anyway rather than hiding
 * behind a spinner: an empty strip is what every new user sees, and a design
 * that only looks right once there is data is a design that has never been
 * looked at.
 */
@Composable
fun ProgressScreen(modifier: Modifier = Modifier) {
    val days = remember { List(CONSISTENCY_DAYS) { false }.toPersistentList() }

    PulseScreen(modifier = modifier) {
        PulseCard(
            modifier = Modifier.testTag(ProgressTags.CONSISTENCY_CARD),
        ) {
            PulseFieldLabel(text = "Last 4 weeks")
            Column(
                modifier = Modifier.padding(top = PulseTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(PulseTheme.spacing.sm),
            ) {
                ConsistencyStrip(days = days)
            }
        }

        PulseSection(title = "Sessions") {
            PulseEmptyState(
                modifier = Modifier.testTag(ProgressTags.EMPTY_STATE),
                icon = Icons.Filled.Insights,
                title = "No sessions recorded",
                body =
                    "Finished workouts appear here with their volume, their effort, " +
                        "and any records you set.",
            )
        }
    }
}
