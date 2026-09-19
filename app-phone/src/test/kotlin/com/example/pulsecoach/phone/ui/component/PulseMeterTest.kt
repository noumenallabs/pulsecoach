package com.example.pulsecoach.phone.ui.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val METER_TAG = "meter"

/**
 * UX AD-21: a meter states its value, and it states it once.
 *
 * The second test is the one that matters. `PulseMeter` documented a
 * deduplication its code did not perform — the `clearAndSetSemantics` call was
 * scoped to the progress bar, so the two `Text` siblings stayed in the tree and
 * the label and value were each announced twice. Nothing failed, because nothing
 * asserted the absence of the duplicates. A negative assertion is the only kind
 * that can catch this, and it needs the positive one beside it to prove the
 * description was not simply lost.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulseMeterTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showMeter(
        label: String = "Volume",
        value: String = "1,200 kg",
        fraction: Float = 0.65f,
    ) {
        compose.setContent {
            PulseCoachTheme {
                PulseMeter(
                    label = label,
                    value = value,
                    fraction = fraction,
                    modifier = Modifier.testTag(METER_TAG),
                )
            }
        }
    }

    /** The positive half: label, value, and proportion in one description. */
    @Test
    fun `the meter states its label, value and proportion once`() {
        showMeter()

        compose.onNodeWithTag(METER_TAG).assertContentDescriptionEquals("Volume: 1,200 kg, 65%")
    }

    /** The negative half: neither the label nor the value is also a separate node. */
    @Test
    fun `the label and the value are not announced a second time`() {
        showMeter()

        compose.onNodeWithText("Volume").assertDoesNotExist()
        compose.onNodeWithText("1,200 kg").assertDoesNotExist()
    }

    /** A proportion is clamped rather than trusted: an overshoot is not 140%. */
    @Test
    fun `a fraction above one reads as full`() {
        showMeter(fraction = 1.4f)

        compose.onNodeWithTag(METER_TAG).assertContentDescriptionEquals("Volume: 1,200 kg, 100%")
    }

    @Test
    fun `a negative fraction reads as empty`() {
        showMeter(fraction = -0.2f)

        compose.onNodeWithTag(METER_TAG).assertContentDescriptionEquals("Volume: 1,200 kg, 0%")
    }
}
