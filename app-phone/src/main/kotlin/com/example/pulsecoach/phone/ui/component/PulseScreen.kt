package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/**
 * Test handles for the frame.
 *
 * [FRAME] exists so that "every screen sits on the frame" can be asserted
 * against the real navigation graph rather than against a list of screens kept
 * by hand. `PulseCoachAppTest` walks `PulseDestination.entries` and checks the
 * frame is present on each, so a destination added without the frame fails the
 * suite without anyone having to remember to extend it.
 */
object PulseScreenTags {
    const val FRAME = "pulse-screen-frame"
}

/**
 * The frame every screen shares: full size, inset from the edges, scrolling, with
 * its direct children spaced on one rhythm.
 *
 * This exists because the alternative is four copies of the same modifier chain,
 * and four copies is how the tab bar starts looking like a lie. The horizontal
 * inset in particular has to be identical on every screen or the content visibly
 * jumps sideways as the user moves between tabs, and nothing about a
 * `padding(horizontal = 20.dp)` at a call site says "this is shared". When the
 * screens were first written they had already drifted: two used `xl` between
 * sections, one used `lg`, and two scrolled while two did not. None of those
 * differences was a decision. Naming the frame is what makes it one.
 *
 * [scrollable] is not a styling switch, it is a structural constraint. A screen
 * that hosts a `LazyColumn` must not also be wrapped in `verticalScroll`: the two
 * scrolls contend for the same gesture, and the lazy list loses its recycling
 * because the parent asks it to measure every item. The library will become such
 * a screen when the paged catalogue lands, and it will pass `scrollable = false`
 * then. Everything else leaves it on, because a column of sections is exactly
 * what scrolling is for.
 *
 * [spacing] has a default rather than being required, because a screen that
 * wants a different rhythm from every other screen is the exception and should
 * have to say so.
 */
@Composable
fun PulseScreen(
    modifier: Modifier = Modifier,
    spacing: Dp = PulseTheme.spacing.xl,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Remembered unconditionally: a conditional `remember` would change the
    // composition's structure if `scrollable` ever varied, which is the kind of
    // bug that only shows up on a rotation.
    val scrollState = rememberScrollState()

    Column(
        modifier =
            modifier
                .testTag(PulseScreenTags.FRAME)
                .fillMaxSize()
                .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(horizontal = PulseTheme.spacing.screenInset),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}
