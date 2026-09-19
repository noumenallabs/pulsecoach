package com.example.pulsecoach.phone.nav

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * The screen title bar.
 *
 * The bar is pinned, and IP-9's collapsing behaviour is deliberately not here
 * yet. `TopAppBarScrollBehavior` is itself an experimental Material API, so
 * accepting one as a parameter would push the opt-in onto every caller — for a
 * feature with nothing to attach to, because the scroll state arrives with the
 * paged surfaces. It is a small change to make then, and it is not a change to
 * make now against state that does not exist.
 *
 * The title uses `headlineSmall` rather than the Material default `titleLarge`,
 * so a screen title sits above the section headers (`titleLarge`) in the type
 * scale. Two levels at the same size is a hierarchy that does not exist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseTopBar(
    title: String,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag(PulseTopBarTags.TITLE),
            )
        },
        modifier = modifier,
        colors =
            TopAppBarDefaults.topAppBarColors(
                // No tonal step between the bar and the background: the bar is
                // chrome, not a container, and giving it a surface colour would
                // compete with the card that the screen is actually about.
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
    )
}

/** Test handles for the bar. */
object PulseTopBarTags {
    const val TITLE = "top-bar-title"
}
