package com.example.pulsecoach.phone

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.pulsecoach.phone.nav.PulseDestination
import com.example.pulsecoach.phone.nav.PulseTopBarTags
import com.example.pulsecoach.phone.today.TodayTags
import com.example.pulsecoach.phone.ui.component.PulseScreenTags
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The UX plan's Phase 0 gate: "App launches to Today; nav round-trip works."
 *
 * These render the real shell — the real scaffold, the real navigation graph, the
 * real destinations — because the gate is about the app, not about a component.
 * A test that assembled the shell itself would pass while the shipped shell was
 * wired differently, which is the failure mode a launch test exists to prevent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulseCoachAppTest {
    @get:Rule
    val compose = createComposeRule()

    private fun launch() {
        compose.setContent {
            PulseCoachTheme {
                PulseCoachApp()
            }
        }
    }

    /** The Phase 0 gate, first half: the app opens on Today. */
    @Test
    fun `the app opens on Today`() {
        launch()

        compose
            .onNodeWithTag(PulseTopBarTags.TITLE)
            .assertTextEquals(PulseDestination.Today.label)
    }

    /** Every destination in the bar is reachable, and the title follows it. */
    @Test
    fun `every destination is reachable from the navigation bar`() {
        launch()

        PulseDestination.entries.forEach { destination ->
            compose.onNodeWithTag(destination.testTag).performClick()
            compose
                .onNodeWithTag(PulseTopBarTags.TITLE)
                .assertTextEquals(destination.label)
        }
    }

    /** The Phase 0 gate, second half: the round trip returns where it started. */
    @Test
    fun `the navigation round trip returns to Today`() {
        launch()

        compose.onNodeWithTag(PulseDestination.Library.testTag).performClick()
        compose
            .onNodeWithTag(PulseTopBarTags.TITLE)
            .assertTextEquals(PulseDestination.Library.label)

        compose.onNodeWithTag(PulseDestination.Today.testTag).performClick()
        compose
            .onNodeWithTag(PulseTopBarTags.TITLE)
            .assertTextEquals(PulseDestination.Today.label)
    }

    /**
     * AD-14: re-tapping the active destination must not push a second copy of it.
     *
     * The assertion is that the destination is still the current one. A shell
     * that pushed on every tap would still pass a naive "is it showing" check on
     * the first tap and would only reveal itself as a growing back stack, which
     * is why the second tap is the one that matters.
     */
    @Test
    fun `re-tapping the active destination keeps it selected`() {
        launch()

        compose.onNodeWithTag(PulseDestination.Progress.testTag).performClick()
        compose.onNodeWithTag(PulseDestination.Progress.testTag).performClick()

        compose
            .onNodeWithTag(PulseTopBarTags.TITLE)
            .assertTextEquals(PulseDestination.Progress.label)
    }

    /**
     * Every destination's screen sits on the shared frame.
     *
     * The frame owns the horizontal inset and the rhythm between sections, so a
     * screen that is not on it is a screen whose content sits a different
     * distance from the edge than every other screen's — which is not
     * hypothetical. The four screens were first written with three different gaps
     * between sections and two different scroll behaviours, none of them chosen
     * against the others. This walks the real graph rather than a list kept by
     * hand, so a fifth destination is covered the moment it is added to
     * `PulseDestination`, and fails here if its screen hand-rolls its own column.
     *
     * The count is the stronger half of the assertion. Exactly one frame is also
     * the statement that navigation is not leaving the previous destination
     * composed underneath the current one.
     */
    @Test
    fun `every destination's screen sits on the shared frame`() {
        launch()

        PulseDestination.entries.forEach { destination ->
            compose.onNodeWithTag(destination.testTag).performClick()
            compose.onAllNodesWithTag(PulseScreenTags.FRAME).assertCountEquals(1)
        }
    }

    /**
     * Today's primary action does something.
     *
     * A filled button is a promise, so the shell does not ship one that is not
     * wired. Until the active-workout overlay exists, the first step of starting
     * a workout is choosing one, and that is where the button goes.
     */
    @Test
    fun `the primary action on Today opens the library`() {
        launch()

        compose
            .onNodeWithTag(TodayTags.PRIMARY_ACTION)
            .performScrollTo()
            .performClick()

        compose
            .onNodeWithTag(PulseTopBarTags.TITLE)
            .assertTextEquals(PulseDestination.Library.label)
    }
}
