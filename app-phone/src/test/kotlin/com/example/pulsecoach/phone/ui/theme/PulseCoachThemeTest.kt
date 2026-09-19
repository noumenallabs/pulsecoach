package com.example.pulsecoach.phone.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * UX AD-40, tested through the theme rather than around it.
 *
 * [com.example.pulsecoach.phone.motion.PulseMotionTest] proves that the tokens
 * collapse when they are told to. This proves that the *theme* tells them to,
 * from the platform setting, when the app is actually running — which is the part
 * that a user's "remove animations" toggle depends on. Testing only the token
 * class would leave the wiring between the setting and the tokens unverified,
 * and that wiring is where the feature can silently not work.
 *
 * The setting is written through `Settings.Global` rather than mocked, because
 * that is what the implementation reads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulseCoachThemeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the theme collapses motion when the platform animator scale is zero`() {
        setAnimatorDurationScale(0f)

        assertTrue(
            reduceMotionSeenByTheTheme(),
            "A zero animator scale must reach the motion tokens as reduced motion",
        )
    }

    @Test
    fun `the theme leaves motion alone at the default animator scale`() {
        setAnimatorDurationScale(1f)

        assertFalse(
            reduceMotionSeenByTheTheme(),
            "Motion must not be collapsed when the user has not asked for it",
        )
    }

    @Test
    fun `the theme does not collapse motion for a merely shortened animator scale`() {
        // A halved scale is a user asking for less animation. Collapsing it to
        // instant would be a bigger change than they asked for.
        setAnimatorDurationScale(0.5f)

        assertFalse(reduceMotionSeenByTheTheme())
    }

    private fun setAnimatorDurationScale(scale: Float) {
        Settings.Global.putFloat(
            ApplicationProvider.getApplicationContext<Context>().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            scale,
        )
    }

    /** Reads the token through the real theme, as a screen would. */
    private fun reduceMotionSeenByTheTheme(): Boolean {
        var reduced = false
        compose.setContent {
            PulseCoachTheme {
                reduced = PulseTheme.motion.reduceMotion
            }
        }
        compose.waitForIdle()
        return reduced
    }
}
