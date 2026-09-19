package com.example.pulsecoach.phone.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * UX AD-40: reduced motion is honoured, and it is honoured by collapse rather
 * than by a shorter duration.
 *
 * The platform expresses "remove animations" as an animator duration scale of
 * zero. That is a system setting a user sets for a reason — vestibular disorder,
 * motion sensitivity, or a preference — and it is not a hint to animate more
 * subtly. So the check is for exactly zero, not for a small number, and the
 * result feeds [PulseMotionTokens], which collapses spatial motion to instant.
 *
 * The decision is a pure function so that it can be asserted directly, without
 * a device and without writing a system setting to prove a boolean.
 */
internal fun isReducedMotion(animatorDurationScale: Float): Boolean = animatorDurationScale == 0f

/**
 * Reads the animator duration scale and re-reads it when it changes.
 *
 * The observer matters more than it looks. A user can toggle "remove animations"
 * while the app is running, and a value read once at composition would leave the
 * app animating until it was next restarted — which is the failure mode the
 * setting exists to prevent. Registering the observer and then re-reading
 * closes the window between the first read and the registration, where a change
 * would otherwise be missed.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember(context) { mutableStateOf(readReducedMotion(context)) }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    reduced = readReducedMotion(context)
                }
            }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        reduced = readReducedMotion(context)
        onDispose { resolver.unregisterContentObserver(observer) }
    }

    return reduced
}

private fun readReducedMotion(context: Context): Boolean =
    isReducedMotion(
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            DEFAULT_ANIMATOR_DURATION_SCALE,
        ),
    )

/** The platform default when the setting has never been written: animations on. */
private const val DEFAULT_ANIMATOR_DURATION_SCALE = 1f
