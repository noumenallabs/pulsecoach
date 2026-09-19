package com.example.pulsecoach.phone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.pulsecoach.phone.ui.theme.PulseCoachTheme

/**
 * The app's single activity.
 *
 * One activity, hosting Compose, and nothing else. UX AD-22's shared-element
 * transitions run inside one `SharedTransitionLayout`, which is only possible
 * within a single activity, so a second activity would cost the transition work
 * its foundation. This is also why the app has no fragments: every screen is a
 * composable destination.
 *
 * `enableEdgeToEdge()` is called before `setContent` because the window must be
 * laid out edge to edge before the first composition, or the first frame is
 * drawn inside the system bars and then jumps. AD-10 requires edge-to-edge, and
 * the scaffold consumes the insets; the call order here is what makes the first
 * frame correct rather than the second.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulseCoachTheme {
                PulseCoachApp()
            }
        }
    }
}
