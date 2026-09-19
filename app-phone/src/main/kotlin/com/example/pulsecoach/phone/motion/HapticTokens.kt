package com.example.pulsecoach.phone.motion

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * UX AD-30: haptics are a token set with a test double.
 *
 * The vocabulary is deliberately small and its rungs are distinguished by *count*
 * rather than by intensity. AD-29's reward ladder is confirm → target met →
 * record, and mapping those to one, two, and three pulses gives a user a ladder
 * they can learn from the phone in their pocket, without looking. Intensity-only
 * distinctions cannot be learned that way, because two strengths feel like the
 * same thing on a bad day.
 *
 * ## Why there is no `VIBRATE` permission
 *
 * Every method here goes through [View.performHapticFeedback], which is the
 * platform's own feedback channel and needs no permission. That is not an
 * accident of implementation: `:app-phone`'s manifest is deliberately narrow
 * (spec 12.1, spec 13.2) and `ManifestTest` fails if the permission list grows
 * without a feature that justifies it. A vibration pattern strong enough to need
 * `VIBRATE` is also stronger than a set-logged confirmation should be.
 *
 * ## The test double
 *
 * [NoOp] exists for tests and for devices with no actuator. Tests assert the
 * *sequence* of tokens a screen emits, which is the part that can be wrong; they
 * cannot assert a vibration, and a token set that only worked on hardware would
 * make every screen that touches it untestable.
 */
interface HapticTokens {
    /** Rung 1 of the reward ladder: a set was logged. One pulse. */
    fun confirm()

    /** Rung 2: every prescribed set is at or above target. Two pulses. */
    fun targetMet()

    /** Rung 3: a load or e1RM record. Three pulses. */
    fun record()

    /** IP-2 and IP-6: a long-press or a tab re-tap was acknowledged. One pulse. */
    fun selection()

    companion object {
        /** The double for tests and for hardware without an actuator. */
        val NoOp: HapticTokens = NoOpHapticTokens
    }
}

private object NoOpHapticTokens : HapticTokens {
    override fun confirm() = Unit

    override fun targetMet() = Unit

    override fun record() = Unit

    override fun selection() = Unit
}

/**
 * The production implementation, backed by the view the gesture happened on.
 *
 * Pulses are spaced rather than sent together. Two haptic events in the same
 * frame arrive as one, so a "double tick" issued as two immediate calls is
 * indistinguishable from a single tick — the spacing is what makes the count
 * perceivable, and therefore what makes the ladder work at all.
 *
 * The spacing runs on a main-looper [Handler] rather than on `View.postDelayed`.
 * That is not a style preference: `postDelayed` on a view that is not attached
 * to a window enqueues the runnable into the view's own run queue, which only
 * drains when the view attaches. A pulse issued while the window is being
 * replaced would be queued and then either run late or never, so the second and
 * third pulses of a record could silently not happen. The view is still what
 * performs the feedback — that is the platform's permission-free channel — but
 * it is not what schedules it.
 */
class ViewHapticTokens(
    private val view: View,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : HapticTokens {
    override fun confirm() {
        // CONFIRM is a firmer acknowledgement than a clock tick and is available
        // from API 30. The rung is the same either way; this only decides how
        // solid it feels on hardware new enough to have an opinion.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun targetMet() = pulse(times = 2)

    override fun record() = pulse(times = 3)

    override fun selection() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun pulse(times: Int) {
        repeat(times) { index ->
            handler.postDelayed(
                { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                index * PULSE_SPACING_MILLIS,
            )
        }
    }

    private companion object {
        /**
         * Long enough to be perceived as separate pulses, short enough to read as
         * one pattern. Below roughly 50 ms the platform merges them; above about
         * 100 ms they read as unrelated taps.
         */
        const val PULSE_SPACING_MILLIS = 70L
    }
}

/** The haptic tokens in scope. */
val LocalHaptics = staticCompositionLocalOf<HapticTokens> { HapticTokens.NoOp }
