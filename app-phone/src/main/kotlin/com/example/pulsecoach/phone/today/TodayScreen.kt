package com.example.pulsecoach.phone.today

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.pulsecoach.phone.ui.component.PulseCard
import com.example.pulsecoach.phone.ui.component.PulseEmptyState
import com.example.pulsecoach.phone.ui.component.PulseFieldLabel
import com.example.pulsecoach.phone.ui.component.PulseScreen
import com.example.pulsecoach.phone.ui.component.PulseSection
import com.example.pulsecoach.phone.ui.theme.PulseSurfaceLevel
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/** Test handles for Today. */
object TodayTags {
    const val READINESS_HERO = "today-readiness-hero"
    const val PRIMARY_ACTION = "today-primary-action"
    const val PLAN_SECTION = "today-plan-section"
}

/**
 * The screen the app opens on.
 *
 * UX AD-16 governs the layout: one hero, one primary action. The hero is the
 * readiness card at [PulseSurfaceLevel.Highest] — it is both the largest and the
 * most contrasted element on the viewport, and it is the only card at that
 * elevation. Everything below it is a section, not a second hero.
 *
 * The screen is deliberately honest about having no data. It does not show a
 * readiness score, because a readiness score is a number the user would act on
 * and there is nothing behind it yet — spec 8.3 forbids inventing a threshold,
 * and inventing the *input* to one would be worse. "Not measured" with an
 * explanation of what it needs is the truthful state, and it is a state the
 * design has to handle anyway: every new user sees it.
 */
@Composable
fun TodayScreen(
    onChooseWorkout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PulseScreen(modifier = modifier) {
        Spacer(Modifier.height(PulseTheme.spacing.sm))

        ReadinessHero()

        Button(
            onClick = onChooseWorkout,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(TodayTags.PRIMARY_ACTION),
        ) {
            Text("Choose a workout")
        }

        PulseSection(
            title = "Today's plan",
            modifier = Modifier.testTag(TodayTags.PLAN_SECTION),
        ) {
            PulseEmptyState(
                icon = Icons.Filled.CalendarMonth,
                title = "Nothing planned yet",
                body =
                    "Pick a workout and PulseCoach will schedule it. " +
                        "Plans are generated on the device, from your own history.",
            )
        }

        Spacer(Modifier.height(PulseTheme.spacing.xxl))
    }
}

/**
 * The hero.
 *
 * The label is above the value and the explanation below it, which is the
 * opposite of a stat tile. A stat tile leads with the number; this leads with
 * what the number *is*, because a user who reads only the first line should still
 * learn something true.
 */
@Composable
private fun ReadinessHero(modifier: Modifier = Modifier) {
    PulseCard(
        modifier = modifier.testTag(TodayTags.READINESS_HERO),
        level = PulseSurfaceLevel.Highest,
    ) {
        PulseFieldLabel(text = "Readiness")
        Spacer(Modifier.height(PulseTheme.spacing.sm))
        Text(
            text = "Not measured",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(PulseTheme.spacing.sm))
        Text(
            text =
                "Readiness compares today's resting heart rate with your own recent " +
                    "baseline. It needs a few days of history before it can say anything.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
