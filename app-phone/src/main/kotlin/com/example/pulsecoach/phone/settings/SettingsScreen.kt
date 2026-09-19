package com.example.pulsecoach.phone.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import com.example.pulsecoach.phone.ui.component.PulseCard
import com.example.pulsecoach.phone.ui.component.PulseChip
import com.example.pulsecoach.phone.ui.component.PulseFieldLabel
import com.example.pulsecoach.phone.ui.component.PulseScreen
import com.example.pulsecoach.phone.ui.component.PulseSection
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/** Test handles for settings. */
object SettingsTags {
    const val SPOKEN_CUES = "settings-spoken-cues"
    const val HEALTH_CONNECT = "settings-health-connect"
    const val LANGUAGE = "settings-language"

    fun unit(unit: DisplayUnit): String = "settings-unit-${unit.name.lowercase()}"
}

/**
 * Spec 14.1.7: "Settings reflects spoken cues, units, language, and Health
 * Connect state."
 *
 * State is hoisted rather than owned here, so the screen is a pure function of
 * [state] and a test can assert a change without a ViewModel. That also keeps the
 * screen honest about what it does not yet do: it does not persist anything,
 * because the settings table is a later phase. The comment on
 * [PulseCoachApp] records where persistence attaches.
 *
 * The unit selector is a pair of chips rather than a switch, and that is not
 * decoration. A switch implies a binary whose two ends are "off" and "on"; a
 * unit is a choice between two named things, and the label of each option has to
 * be visible for a user to know which way round the toggle is. AD-21 then applies
 * for free: the selected chip carries a check mark as well as a tint.
 */
@Composable
fun SettingsScreen(
    state: SettingsState,
    onChange: (SettingsState) -> Unit,
    modifier: Modifier = Modifier,
) {
    PulseScreen(modifier = modifier) {
        PulseSection(title = "Coaching") {
            PulseCard {
                SettingsToggle(
                    modifier = Modifier.testTag(SettingsTags.SPOKEN_CUES),
                    title = "Spoken cues",
                    description = "Announce the end of a rest period and the start of the next set.",
                    checked = state.spokenCuesEnabled,
                    onCheckedChange = { onChange(state.copy(spokenCuesEnabled = it)) },
                )
            }
        }

        PulseSection(title = "Units") {
            PulseCard {
                PulseFieldLabel(text = "Weight")
                Text(
                    text = "Values are stored in kilograms and converted for display.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = PulseTheme.spacing.xs, bottom = PulseTheme.spacing.md),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(PulseTheme.spacing.sm)) {
                    DisplayUnit.entries.forEach { unit ->
                        PulseChip(
                            label = unit.label,
                            selected = state.displayUnit == unit,
                            onClick = { onChange(state.copy(displayUnit = unit)) },
                            modifier = Modifier.testTag(SettingsTags.unit(unit)),
                        )
                    }
                }
            }
        }

        PulseSection(title = "Health data") {
            PulseCard {
                SettingsToggle(
                    modifier = Modifier.testTag(SettingsTags.HEALTH_CONNECT),
                    title = "Health Connect",
                    description =
                        "Read heart rate and write finished workouts. " +
                            "PulseCoach reads nothing else.",
                    checked = state.healthConnectEnabled,
                    onCheckedChange = { onChange(state.copy(healthConnectEnabled = it)) },
                )
            }
        }

        PulseSection(title = "Language") {
            PulseCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cue language",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = state.languageTag,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(SettingsTags.LANGUAGE),
                    )
                }
            }
        }
    }
}

/**
 * A labelled switch row.
 *
 * [description] is required rather than optional. Every switch here changes
 * something a user cannot see from the switch itself — whether the phone speaks,
 * what data leaves the device — and a settings screen whose rows are one word
 * each is a settings screen where people guess.
 *
 * The whole row is the control, via `toggleable` with `Role.Switch`, and the
 * [Switch] itself is given no callback. That combination is deliberate: it makes
 * the row one target instead of a label plus a small switch, so the tap area is
 * the full width, and it stops the state from being announced twice. Giving the
 * switch its own callback as well would leave two overlapping controls with the
 * same value.
 */
@Composable
private fun SettingsToggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                ),
        horizontalArrangement = Arrangement.spacedBy(PulseTheme.spacing.lg),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PulseTheme.spacing.xs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            // The row above owns the interaction and the semantics.
            onCheckedChange = null,
        )
    }
}
