package com.example.pulsecoach.phone.nav

import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * The four-destination bottom bar (AD-11).
 *
 * A plain [NavigationBar] rather than `NavigationSuiteScaffold`. The UX plan
 * lists the adaptive navigation suite as a dependency, and this is a deliberate
 * deviation: the suite's purpose is to switch the navigation surface by window
 * size class, and this module is phone-only — the watch is a separate module
 * that the plan explicitly excludes from this work. Adding a form-factor
 * adaptation layer for a single form factor would be a dependency that earns
 * nothing, and the plan's own dependency policy is to pin as little as possible.
 *
 * Selection is conveyed by Material's own indicator *and* by the always-visible
 * label, which is AD-21 satisfied without extra work: a user who cannot see the
 * indicator pill still reads the label under the icon.
 *
 * The icon is `contentDescription = null` on purpose. [NavigationBarItem] already
 * exposes the label as the item's semantics text, so describing the icon too
 * would make a screen reader say "Today, Today".
 */
@Composable
fun PulseNavBar(
    current: PulseDestination,
    onSelect: (PulseDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier = modifier) {
        PulseDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = destination == current,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = null,
                    )
                },
                label = { Text(destination.label) },
                modifier = Modifier.testTag(destination.testTag),
            )
        }
    }
}
