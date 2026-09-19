package com.example.pulsecoach.phone.ui

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/**
 * Spec 14.1, spec 14.2 and contracts 17: accessibility and input ergonomics.
 *
 * These render the real composables and measure the real semantics tree, because
 * a 48 dp target and a content description are properties of the rendered node,
 * not of a constant somebody remembered to use.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutControlsAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showControls(
        phase: WorkoutPhaseUi = WorkoutPhaseUi.WORK,
        isPaused: Boolean = false,
    ) {
        compose.setContent {
            WorkoutControls(
                phase = phase,
                isPaused = isPaused,
                onTogglePause = {},
                onEnd = {},
            )
        }
    }

    // =================================================================
    // C 17 "Minimum interactive touch target is 48 dp"
    // =================================================================

    /** C 17 / S 14.1: "at least 48 dp touch targets". */
    @Test
    fun `the pause control is at least forty eight dp in both directions`() {
        showControls()

        compose
            .onNodeWithTag(WorkoutControlTags.PAUSE_TOGGLE)
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    /** C 17: the destructive End control is just as reachable as the safe one. */
    @Test
    fun `the end control is at least forty eight dp in both directions`() {
        showControls()

        compose
            .onNodeWithTag(WorkoutControlTags.END)
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    // =================================================================
    // C 17 "Icon-only actions have content descriptions"
    // =================================================================

    /** C 17: an icon-only control must be describable by a screen reader. */
    @Test
    fun `the icon-only pause control has a content description`() {
        showControls(isPaused = false)

        compose
            .onNodeWithTag(WorkoutControlTags.PAUSE_TOGGLE)
            .assertContentDescriptionEquals(WorkoutControlDescriptions.PAUSE)
    }

    /** C 17: the description tracks the action the control will perform. */
    @Test
    fun `the pause control describes resuming when the workout is paused`() {
        showControls(isPaused = true)

        compose
            .onNodeWithTag(WorkoutControlTags.PAUSE_TOGGLE)
            .assertContentDescriptionEquals(WorkoutControlDescriptions.RESUME)
    }

    /** C 17: the icon-only End control has a content description. */
    @Test
    fun `the icon-only end control has a content description`() {
        showControls()

        compose
            .onNodeWithTag(WorkoutControlTags.END)
            .assertContentDescriptionEquals(WorkoutControlDescriptions.END)
    }

    // =================================================================
    // C 17 / S 14.2 "Colour is never the only state indicator"
    // =================================================================

    /** S 14.2: every phase carries a readable label, so colour is never load-bearing. */
    @Test
    fun `every workout phase has a non-blank label`() {
        WorkoutPhaseUi.entries.forEach { phase ->
            assertTrue(phase.label.isNotBlank(), "${phase.name} relies on colour alone")
            assertTrue(phase.contentDescription.isNotBlank(), "${phase.name} has no description")
        }
    }

    /** S 14.2: the current phase is announced as text, not only as a tint. */
    @Test
    fun `the current phase is rendered as text`() {
        showControls(phase = WorkoutPhaseUi.REST)

        compose
            .onNodeWithTag(WorkoutControlTags.PHASE_LABEL)
            .assertIsDisplayed()
        compose.onNodeWithText(WorkoutPhaseUi.REST.label).assertIsDisplayed()
    }

    /** S 14.2: the paused state is distinguishable without seeing the colour. */
    @Test
    fun `the paused state is rendered as text`() {
        showControls(phase = WorkoutPhaseUi.PAUSED, isPaused = true)

        compose.onNodeWithText(WorkoutPhaseUi.PAUSED.label).assertIsDisplayed()
    }
}
