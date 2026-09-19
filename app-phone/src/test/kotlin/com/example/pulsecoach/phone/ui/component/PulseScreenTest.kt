package com.example.pulsecoach.phone.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme
import com.example.pulsecoach.phone.ui.theme.PulseSpacing
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val CONTENT_TAG = "screen-content"

/** Sub-pixel slack: bounds come back through a density round trip. */
private const val TOLERANCE = 0.5f

/**
 * The screen frame, and the one property it exists to guarantee.
 *
 * The inset is asserted by measuring the laid-out content rather than by
 * inspecting the modifier chain, because the modifier chain is exactly what was
 * wrong before: three screens agreed and one did not, and every one of them
 * *looked* correct in source. Only a measurement tells them apart.
 *
 * `screenInset` has a single consumer after this — the frame — which is the
 * point of the extraction. A second consumer is what a drift needs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulseScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val inset = PulseSpacing.screenInset

    private fun showScreen(scrollable: Boolean = true) {
        compose.setContent {
            PulseCoachTheme {
                PulseScreen(scrollable = scrollable) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag(CONTENT_TAG),
                    )
                }
            }
        }
    }

    /**
     * Bounds are read unclipped.
     *
     * A clipped read reports the intersection with the parent's clip rectangle,
     * and a node with no height intersects to nothing — which reads as "not
     * inset" for a frame that is insetting correctly. The horizontal position is
     * what is under test, so the vertical dimension must not be able to zero it
     * out.
     */
    private fun assertInsetFromBothEdges() {
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val content = compose.onNodeWithTag(CONTENT_TAG).getUnclippedBoundsInRoot()

        assertEquals("Content must be inset from the left edge", inset.value, content.left.value, TOLERANCE)
        assertEquals(
            "Content must be inset from the right edge",
            inset.value,
            (root.width - content.right).value,
            TOLERANCE,
        )
    }

    @Test
    fun `content is inset from both edges by the screen inset`() {
        showScreen()

        assertInsetFromBothEdges()
    }

    /**
     * The `scrollable = false` path is the one a lazy list will take, so the inset
     * must not be a side effect of the scroll modifier being present.
     */
    @Test
    fun `a non-scrolling screen still insets its content`() {
        showScreen(scrollable = false)

        assertInsetFromBothEdges()
    }

    /**
     * A section is a heading plus its content, and the heading is a *semantic*
     * heading.
     *
     * `titleLarge` is a size; it does not tell a screen reader that the text
     * begins a section, and a user navigating by heading is the one who needs to
     * know. That is the reason [PulseSectionHeader] is a component rather than a
     * `Text` with a style, so it is the thing worth asserting.
     */
    @Test
    fun `a section marks its title as a heading and renders its content`() {
        compose.setContent {
            PulseCoachTheme {
                PulseSection(title = "Sessions") {
                    Text("Nothing recorded yet")
                }
            }
        }

        compose
            .onNodeWithText("Sessions")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Nothing recorded yet").assertExists()
    }
}
