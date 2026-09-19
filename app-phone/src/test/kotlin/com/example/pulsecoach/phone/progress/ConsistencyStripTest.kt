package com.example.pulsecoach.phone.progress

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme
import kotlinx.collections.immutable.toPersistentList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/**
 * UX AD-36 and AD-21: the consistency strip as a record, and its states as more
 * than a colour.
 *
 * The strip is the surface where the plan's refusals are most at risk. A
 * "consistency" component is one edit away from becoming a streak counter, and a
 * streak counter is the mechanism AD-36 exists to refuse. These tests hold the
 * line where it can actually be held: the component has no streak concept to
 * render, and each day states its own condition rather than encoding it in a
 * tint.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConsistencyStripTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showStrip(days: List<Boolean>) {
        compose.setContent {
            PulseCoachTheme {
                ConsistencyStrip(days = days.toPersistentList())
            }
        }
    }

    /** AD-21: the state survives greyscale, so it is stated rather than tinted. */
    @Test
    fun `each day states whether it was trained`() {
        showStrip(listOf(true, false, true))

        compose.onNodeWithTag(ConsistencyStripTags.day(0)).assertContentDescriptionEquals("Trained")
        compose.onNodeWithTag(ConsistencyStripTags.day(1)).assertContentDescriptionEquals("No session")
        compose.onNodeWithTag(ConsistencyStripTags.day(2)).assertContentDescriptionEquals("Trained")
    }

    /** One cell per day, and no cell for a day that is not in the range. */
    @Test
    fun `the strip renders exactly one cell per day`() {
        showStrip(listOf(true, false, true))

        compose.onNodeWithTag(ConsistencyStripTags.day(2)).assertExists()
        compose.onNodeWithTag(ConsistencyStripTags.day(3)).assertDoesNotExist()
    }

    /**
     * AD-36: a missed day is a neutral, empty cell.
     *
     * The assertion is that a strip of entirely missed days still renders every
     * cell. A component that hid untrained days, or collapsed them, would be
     * turning a record into a score — and the temptation to do that is exactly
     * what the decision refuses.
     */
    @Test
    fun `a week with no sessions still renders every day`() {
        showStrip(listOf(false, false, false, false, false, false, false))

        (0..6).forEach { index ->
            compose.onNodeWithTag(ConsistencyStripTags.day(index)).assertIsDisplayed()
        }
    }

    /**
     * The strip fits the width it is given.
     *
     * This is the gate for a defect the screenshot harness caught and no
     * assertion did. The strip is a fixed *count* of days — four weeks, 28 — so
     * with a fixed cell size its natural width is a constant, and that constant
     * (668 dp) is nearly twice what Progress gives it (339 dp). The last eight
     * days were laid out past the edge of the card and clipped, and every test
     * here passed, because none of them measured a width.
     *
     * The container is deliberately narrower than the strip's natural width, and
     * the assertion is on the *last* cell rather than the first: a strip that
     * overflows still starts in the right place, so only the far end can tell the
     * difference.
     *
     * Measuring *unclipped* bounds is load-bearing. `getBoundsInRoot()` is
     * clipped to the parent, so it reports a correctly-placed last cell no matter
     * how far past the edge it really sits — the assertion would pass on the
     * broken code, which is the failure mode this test exists to avoid.
     */
    @Test
    fun `the strip fits the width it is given`() {
        val days = List(CONSISTENCY_DAYS) { it % 3 != 2 }

        compose.setContent {
            PulseCoachTheme {
                Box(
                    modifier =
                        Modifier
                            .width(CONTAINER_WIDTH)
                            .testTag(CONTAINER),
                ) {
                    ConsistencyStrip(days = days.toPersistentList())
                }
            }
        }

        val containerRight = compose.onNodeWithTag(CONTAINER).getUnclippedBoundsInRoot().right
        val lastDayRight =
            compose
                .onNodeWithTag(ConsistencyStripTags.day(CONSISTENCY_DAYS - 1))
                .getUnclippedBoundsInRoot()
                .right

        assertTrue(
            lastDayRight <= containerRight + TOLERANCE,
            "the last day must sit inside the container, not past its edge",
        )
    }
}

private const val CONTAINER = "strip-container"

/** Four weeks, as `ProgressScreen` renders them. */
private const val CONSISTENCY_DAYS = 28

/** What Progress leaves the strip: 411 dp less the screen inset and card padding. */
private val CONTAINER_WIDTH = 339.dp

/** Float rounding only. A cell is roughly 10 dp, so this cannot hide an overflow. */
private val TOLERANCE = 0.5.dp
