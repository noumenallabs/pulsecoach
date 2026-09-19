package com.example.pulsecoach.phone.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import com.example.pulsecoach.phone.motion.HapticTokens
import com.example.pulsecoach.phone.motion.LocalHaptics
import com.example.pulsecoach.phone.motion.LocalPulseMotion
import com.example.pulsecoach.phone.motion.PulseMotionTokens
import com.example.pulsecoach.phone.motion.rememberReducedMotion

/**
 * The app's theme.
 *
 * ## Dynamic colour is available but off by default
 *
 * The UX plan's composition tree notes "dynamic colour ≥ 31, static fallback",
 * and that is implemented and reachable via [dynamicColor]. It is off by default
 * for a reason worth stating, because it is a deliberate departure from the
 * sketch rather than an oversight.
 *
 * Dynamic colour replaces the palette with the user's wallpaper. That is a real
 * feature and the right default for an app with no visual identity of its own.
 * This app has one: section 2 refuses photography on licensing grounds and
 * UX AD-19 replaces it with data visualisation, which means the palette *is* the
 * identity, and the ember accent is the only saturated hue on the screen. Turned
 * on, a user with a green wallpaper gets a green ember, and the chart series,
 * the record colour, and the primary action stop agreeing with each other. The
 * parameter is here so the choice is a flag rather than a fork.
 *
 * ## What is provided here, and what is not
 *
 * Colour, type, shape, the accent roles, and the motion tokens. Haptics are
 * *not* provided here: they need the window's view, which is the app shell's
 * business, so `PulseCoachApp` provides them. A component previewed in isolation
 * therefore gets the no-op haptic double, which is the correct default.
 */
@Composable
fun PulseCoachTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reduceMotion = rememberReducedMotion()

    val colorScheme =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) {
                    dynamicDarkColorScheme(context)
                } else {
                    dynamicLightColorScheme(context)
                }
            }

            darkTheme -> {
                PulseDarkColorScheme
            }

            else -> {
                PulseLightColorScheme
            }
        }

    CompositionLocalProvider(
        LocalPulseAccents provides if (darkTheme) PulseDarkAccents else PulseLightAccents,
        LocalPulseMotion provides PulseMotionTokens(reduceMotion),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PulseTypography,
            shapes = PulseShapes,
            content = content,
        )
    }
}

/**
 * The tokens, read as `PulseTheme.accents` and friends.
 *
 * Material's scheme covers colour, type, and shape, so those are read from
 * [MaterialTheme] and this object does not wrap them — a second accessor for the
 * same value is how two sources of truth start. What it adds is the tokens
 * Material has no slot for: the accent roles, motion, haptics, and the spacing
 * and radius scales.
 */
object PulseTheme {
    val accents: PulseAccentColors
        @Composable get() = LocalPulseAccents.current

    val motion: PulseMotionTokens
        @Composable get() = LocalPulseMotion.current

    val haptics: HapticTokens
        @Composable get() = LocalHaptics.current

    /** Spacing is not a colour and does not vary by theme, so it is read directly. */
    val spacing = PulseSpacing

    val shapes = PulseShapeExtras
}
