package com.example.pulsecoach.phone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Contracts 17: "Minimum interactive touch target is 48 dp in native PulseCoach."
 *
 * Kept as a single constant so a new control has one place to get it right, and
 * so the accessibility tests can name the number they are asserting.
 */
object TouchTargets {
    val MINIMUM: Dp = 48.dp
}

/**
 * Spec 14.2: the states the active-workout screen can be in.
 *
 * Every phase carries a label, because "Colour is never the only indicator of
 * state" — a user who cannot distinguish the tints must still be able to read
 * which phase they are in.
 */
enum class WorkoutPhaseUi(
    val label: String,
    val contentDescription: String,
) {
    WORK("Work", "Work phase"),
    REST("Rest", "Rest phase"),
    PAUSED("Paused", "Workout paused"),
    COMPLETE("Complete", "Workout complete"),
}

/** Test handles for the controls, so assertions do not depend on display text. */
object WorkoutControlTags {
    const val PAUSE_TOGGLE = "workout-pause-toggle"
    const val END = "workout-end"
    const val PHASE_LABEL = "workout-phase-label"
}

/**
 * Contracts 17: "Icon-only actions have content descriptions."
 *
 * The pause control's description is not a static string: it names the action
 * the control will perform, so a screen-reader user is not told "Pause" by a
 * button that resumes.
 */
object WorkoutControlDescriptions {
    const val PAUSE = "Pause"
    const val RESUME = "Resume"
    const val END = "End workout"
}

/**
 * Spec 14.1 item 4: the active workout mirror's controls.
 *
 * Only the two controls a user reaches for mid-set are present. Everything else
 * would have to be aimed at while breathing hard.
 */
@Composable
fun WorkoutControls(
    phase: WorkoutPhaseUi,
    isPaused: Boolean,
    onTogglePause: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = phase.label,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.testTag(WorkoutControlTags.PHASE_LABEL),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconOnlyAction(
                icon = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                description =
                    if (isPaused) {
                        WorkoutControlDescriptions.RESUME
                    } else {
                        WorkoutControlDescriptions.PAUSE
                    },
                tag = WorkoutControlTags.PAUSE_TOGGLE,
                onClick = onTogglePause,
            )
            IconOnlyAction(
                icon = Icons.Filled.Close,
                description = WorkoutControlDescriptions.END,
                tag = WorkoutControlTags.END,
                onClick = onEnd,
            )
        }
    }
}

/**
 * Contracts 17: a 48 dp target that also carries a description on the *same*
 * node as its click action, so a screen reader announces the control rather than
 * a decorative glyph inside it.
 */
@Composable
private fun IconOnlyAction(
    icon: ImageVector,
    description: String,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .testTag(tag)
                .sizeIn(minWidth = TouchTargets.MINIMUM, minHeight = TouchTargets.MINIMUM)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            // The description lives on the parent, so the glyph itself is decorative.
            contentDescription = null,
            modifier = Modifier.size(24.dp),
        )
    }
}
