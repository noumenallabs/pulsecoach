package com.example.pulsecoach.phone.screenshot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.example.pulsecoach.phone.PulseCoachApp
import com.example.pulsecoach.phone.nav.PulseDestination
import com.example.pulsecoach.phone.progress.ConsistencyStrip
import com.example.pulsecoach.phone.ui.component.PulseMeter
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme
import com.example.pulsecoach.phone.ui.theme.PulseTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.collections.immutable.toPersistentList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The screenshot harness Phase 1 of the UX plan names as content and as its gate.
 *
 * ## What this covers
 *
 * The gate reads "screenshot baseline committed", so this class exists to make
 * the app's appearance a thing that can regress loudly rather than silently. It
 * renders the *real* shell — `PulseCoachApp`, the real navigation graph, the real
 * screens — and reaches each destination by clicking the real navigation bar.
 * A harness that assembled a look-alike shell, or that composed each screen on
 * its own, would pass while the shipped shell was wired differently; the click is
 * what makes these captures statements about the app rather than about a
 * component.
 *
 * ## Why the captures are settled frames
 *
 * The Compose test rule advances its clock to idle before the capture, so an
 * animation is always complete by the time the frame is read. That is what makes
 * the baselines stable rather than timing-dependent — and it is also why the
 * harness cannot see a spring mid-flight. "Does the press animation feel right"
 * stays outside what any JVM test can answer.
 *
 * ## Why this class is a no-op under `./gradlew test`
 *
 * Roborazzi's capture returns immediately unless one of its own tasks set a
 * `roborazzi.test.*` system property: `RoborazziTaskType.None.isEnabled()` is
 * false, and that is the state a plain `test` run is in. So this class adds
 * nothing to the ordinary test count and passes trivially there. The gate is the
 * **`verifyRoborazziDebug` task**, not `test` — a CI configuration that runs only
 * `test` has not run this harness at all. That is a sharp edge, and it is stated
 * here rather than discovered later.
 *
 * ## Why there is no reduced-motion baseline
 *
 * The plan's Phase 1 gate also asks that "reduced-motion collapse (AD-40)" be
 * tested, and it is — but not here, and not with a screenshot. Under reduced
 * motion `PulseMotionTokens` changes durations and springs, and a settled frame
 * has no duration: the pixels are identical either way. This was not assumed, it
 * was measured — a reduced-motion capture of Today was recorded and came back
 * byte-identical to the unreduced one (`today-reduced-motion.png` and
 * `today-dark.png`, same MD5). A baseline that provably cannot differ from its
 * neighbour can never fail for the reason its name claims, which is the
 * hollow-test pattern this project already treats as a defect, so it was removed
 * rather than kept as decoration.
 *
 * AD-40's collapse is asserted where it is observable — on the specs themselves,
 * in `PulseMotionTest`, which checks that a zero animator scale is the only thing
 * that counts as reduced motion and that spatial tokens collapse to instant while
 * effects keep a short fade.
 *
 * ## Why the size and the colour scheme come from `@Config`
 *
 * Both are Robolectric qualifiers rather than parameters passed to the theme or
 * to a wrapper. That is deliberate: the theme reads `isSystemInDarkTheme()`, and
 * driving the colour scheme through the *configuration* exercises that default
 * parameter instead of bypassing it by handing the theme a `true`. A theme that
 * stopped reading the system setting would fail here; it would not if the test
 * passed the value in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulseScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE_LIGHT)
    fun `every destination renders in the light scheme`() {
        captureEveryDestination(scheme = "light")
    }

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun `every destination renders in the dark scheme`() {
        captureEveryDestination(scheme = "dark")
    }

    @Test
    @Config(qualifiers = PHONE_LIGHT)
    fun `the components with no other rendering path are captured in the light scheme`() {
        captureBareComponents(scheme = "light")
    }

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun `the components with no other rendering path are captured in the dark scheme`() {
        captureBareComponents(scheme = "dark")
    }

    /**
     * Walks the navigation bar and captures each destination.
     *
     * The loop runs over `PulseDestination.entries` rather than a list written
     * out here, so a fifth destination is captured the moment it is added to the
     * enumeration instead of being silently missing from the baselines.
     *
     * Today is clicked too, even though it is the start destination. The click is
     * a no-op for it, and skipping it would mean the loop had a special case that
     * only exists because of the order of the enumeration.
     */
    private fun captureEveryDestination(scheme: String) {
        compose.setContent {
            PulseCoachTheme {
                PulseCoachApp()
            }
        }

        PulseDestination.entries.forEach { destination ->
            compose.onNodeWithTag(destination.testTag).performClick()
            compose.onRoot().captureRoboImage("${destination.name.lowercase()}-$scheme.png")
        }
    }

    /**
     * The two components that carry risk a screen capture would not reach.
     *
     * `PulseMeter` has no consumer in the app yet, so this is the only place its
     * appearance is ever looked at — and it is the component whose comment
     * claimed a screen-reader deduplication its code did not perform, which is
     * the kind of defect that survives any number of readings of the file and
     * only shows up when something renders it.
     *
     * `ConsistencyStrip` is AD-36 and AD-21 in one component: a filled cell
     * against an outlined one, a distinction that has to survive greyscale
     * because colour is not allowed to be the only indicator. Whether the two
     * states are actually distinguishable is a question only a screenshot can
     * answer.
     *
     * Both are captured from one composition, switched by state, because the
     * test rule allows `setContent` once per test. Switching is also the honest
     * model: these are two states of one preview surface, not two screens.
     */
    private fun captureBareComponents(scheme: String) {
        val shown = mutableIntStateOf(0)

        compose.setContent {
            PulseCoachTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    // The components are composed outside the shell, so they get
                    // the no-op haptic double, which is the documented default for
                    // a component previewed on its own. The shell provides its own.
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(PulseTheme.spacing.lg),
                    ) {
                        when (shown.intValue) {
                            0 -> {
                                // Two thirds, so the capture shows a partly-filled
                                // bar rather than a state where the fill and the
                                // track are indistinguishable from either end.
                                PulseMeter(
                                    label = "Weekly volume",
                                    value = "8,400 kg",
                                    fraction = 0.66f,
                                )
                            }

                            else -> {
                                // Alternating rather than all-false: an empty
                                // strip and a full strip are both uniform, so
                                // neither would show whether the two states are
                                // distinguishable at all.
                                ConsistencyStrip(days = trainedDays())
                            }
                        }
                    }
                }
            }
        }

        compose.onRoot().captureRoboImage("pulse-meter-$scheme.png")

        compose.runOnIdle { shown.intValue = 1 }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("consistency-strip-$scheme.png")
    }
}

/** A mid-range phone in dp. Not a tablet, so the captures show a phone layout. */
private const val PHONE_LIGHT = "w411dp-h891dp-port-notnight"
private const val PHONE_DARK = "w411dp-h891dp-port-night"

/** The strip shows four weeks; see `ProgressScreen`. */
private const val CONSISTENCY_DAYS = 28

/** Every third day missed, so the strip shows both of its states. */
private fun trainedDays() = List(CONSISTENCY_DAYS) { it % 3 != 2 }.toPersistentList()
