package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.example.pulsecoach.phone.ui.theme.PulseTextStyles
import com.example.pulsecoach.phone.ui.theme.PulseTheme
import kotlin.math.roundToInt

/**
 * A labelled horizontal meter: what is being measured, how much of it, and how
 * far along.
 *
 * UX AD-21 and AD-19 in one component. AD-19 makes data visualisation the app's
 * visual identity, so a meter is a primary asset rather than a decoration; AD-21
 * then requires that it not communicate by colour and length alone, which is why
 * the numeric [value] is a required parameter rather than an optional flourish.
 * A bar with no number is unreadable for anyone who cannot judge a proportion by
 * eye, and unreadable for everyone on a screen in daylight.
 *
 * The semantics are set once, on the whole meter, with [clearAndSetSemantics].
 * The default would announce the label, then the value, then the progress bar's
 * own percentage — the same fact three times, and the first two twice over
 * because they are separate text nodes. One description carrying all three is
 * shorter and complete.
 *
 * The scope of that call is the load-bearing detail, and it was wrong at first:
 * it was applied to the [LinearProgressIndicator] alone, which left the two
 * `Text` siblings in the tree, so a screen reader heard "Volume", "1,200 kg",
 * and then "Volume: 1,200 kg" — the duplicate it was written to prevent, plus
 * the number twice. A component whose comment describes behaviour its code does
 * not implement is worse than one with no comment, because the comment is what
 * stops the next reader from checking. `PulseMeterTest` asserts the description
 * *and* the absence of the duplicates.
 */
@Composable
fun PulseMeter(
    label: String,
    value: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val percent = (clamped * 100).roundToInt()

    Column(
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = "$label: $value, $percent%"
            },
        verticalArrangement = Arrangement.spacedBy(PulseTheme.spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = PulseTextStyles.metricMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        LinearProgressIndicator(
            progress = { clamped },
            modifier = Modifier.fillMaxWidth(),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}
