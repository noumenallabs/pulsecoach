package com.example.pulsecoach.phone.motion

import android.content.Context
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals

/**
 * UX AD-30 and AD-29: the haptic vocabulary, and the fact that its rungs are
 * distinguishable.
 *
 * The distinction between a single tick and a double tick is entirely in the
 * *spacing*. Two haptic events posted in the same frame arrive as one, so a
 * "double tick" that is issued as two immediate calls is indistinguishable from
 * a single tick and the reward ladder collapses to one rung. That is the failure
 * these tests exist to catch, and it is why they assert the pulse count at two
 * points in time rather than only the total.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HapticTokensTest {
    /** Rung 1 of AD-29: a set was logged. */
    @Test
    fun `rung one is a single pulse`() {
        val view = RecordingView()

        ViewHapticTokens(view).confirm()
        idle(millis = 300)

        assertEquals(1, view.feedback.size, "Confirming a set is one pulse")
    }

    /** Rung 2: every prescribed set is at or above target. */
    @Test
    fun `rung two is two pulses`() {
        val view = RecordingView()

        ViewHapticTokens(view).targetMet()
        idle(millis = 300)

        assertEquals(2, view.feedback.size, "Target met is two pulses")
    }

    /** Rung 3: a load or e1RM record. */
    @Test
    fun `rung three is three pulses`() {
        val view = RecordingView()

        ViewHapticTokens(view).record()
        idle(millis = 300)

        assertEquals(3, view.feedback.size, "A record is three pulses")
    }

    /**
     * The rungs are distinguished by count, which only works if the pulses are
     * actually separated in time. Asserting the count at an early point and
     * again at a late one proves the separation; asserting only the total would
     * pass for three simultaneous calls, which is the bug.
     */
    @Test
    fun `the pulses of a record are spread over time rather than sent together`() {
        val view = RecordingView()

        ViewHapticTokens(view).record()

        idle(millis = 10)
        assertEquals(1, view.feedback.size, "The first pulse fires immediately")

        idle(millis = 300)
        assertEquals(3, view.feedback.size, "The remaining pulses arrive spaced, not together")
    }

    /** Rung 1 uses the firmest acknowledgement the platform offers at this API level. */
    @Test
    fun `confirming uses the confirm constant on API thirty and above`() {
        val view = RecordingView()

        ViewHapticTokens(view).confirm()
        idle(millis = 300)

        assertEquals(
            HapticFeedbackConstants.CONFIRM,
            view.feedback.single(),
            "Confirming a set should be a firmer acknowledgement than a plain tick",
        )
    }

    /** A long-press or tab re-tap is a lighter acknowledgement than a logged set. */
    @Test
    fun `selection uses the clock tick`() {
        val view = RecordingView()

        ViewHapticTokens(view).selection()
        idle(millis = 300)

        assertEquals(HapticFeedbackConstants.CLOCK_TICK, view.feedback.single())
    }

    /** The no-op double must be substitutable, which is the whole point of AD-30. */
    @Test
    fun `the no-op double accepts every token without doing anything`() {
        HapticTokens.NoOp.confirm()
        HapticTokens.NoOp.targetMet()
        HapticTokens.NoOp.record()
        HapticTokens.NoOp.selection()
    }

    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    /**
     * A view that records what it was asked to do.
     *
     * Subclassing [View] rather than mocking it, because the class under test
     * calls a real `View` method and the assertion is about how many times it was
     * called — a recording subclass states that directly, without a mocking
     * framework the project does not otherwise use.
     */
    private class RecordingView : View(ApplicationProvider.getApplicationContext<Context>()) {
        val feedback = mutableListOf<Int>()

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedback += feedbackConstant
            return true
        }
    }
}
