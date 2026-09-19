package com.example.pulsecoach.phone.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * The palette. Two decisions here are load-bearing rather than decorative.
 *
 * First, dark is the default rather than the variant. A training app is used in
 * a gym, often one-handed, and the active workout holds the screen awake for an
 * hour. Spec 20.14 caps that hour at 10 percentage points of phone battery, so a
 * dark default is a performance choice before it is an aesthetic one.
 *
 * Second, the accent is a warm ember on near-black ink, not the Material
 * baseline purple and not a purple-to-blue gradient. Those two are the most
 * recognisable defaults in generated UI, and a palette that arrives by default is
 * a palette nobody chose. The ember is also functional: it is the only highly
 * saturated hue in the scheme, so it reads as "this is the thing to touch" the
 * moment it appears.
 */

// Dark scheme. Surfaces step in luminance only; nothing here is separated by a
// border, because a border spends contrast that the hero needs (UX AD-17).
private val Ink = Color(0xFF0E1114)
private val InkRaised = Color(0xFF161A1F)
private val InkHighest = Color(0xFF1F252B)
private val Chalk = Color(0xFFE8EAED)
private val ChalkMuted = Color(0xFFA8B0B8)

private val Ember = Color(0xFFFF6A2B)
private val EmberOnDark = Color(0xFF2A1000)
private val EmberContained = Color(0xFF4A1D06)
private val EmberOnContained = Color(0xFFFFD9C2)

// Light scheme. The background is a warm off-white rather than #FFFFFF: pure
// white beside an ember accent reads as a warning banner.
private val Paper = Color(0xFFFBFAF8)
private val PaperRaised = Color(0xFFF2F0EC)
private val PaperHighest = Color(0xFFE7E4DE)
private val Graphite = Color(0xFF16181A)
private val GraphiteMuted = Color(0xFF5A6167)

private val EmberDeep = Color(0xFFB3420A)
private val EmberContainerLight = Color(0xFFFFDBC8)

private val ErrorRed = Color(0xFFFF5449)
private val ErrorRedDeep = Color(0xFFB3261E)

/** Spec 14.2 / UX AD-17: the three tonal elevation levels, and nothing above them. */
internal val PulseDarkColorScheme =
    darkColorScheme(
        primary = Ember,
        onPrimary = EmberOnDark,
        primaryContainer = EmberContained,
        onPrimaryContainer = EmberOnContained,
        secondary = Color(0xFF8FA3B0),
        onSecondary = Color(0xFF10161A),
        secondaryContainer = Color(0xFF232B32),
        onSecondaryContainer = Color(0xFFC7D3DB),
        tertiary = Color(0xFFFFC24B),
        onTertiary = Color(0xFF2A1B00),
        tertiaryContainer = Color(0xFF402D00),
        onTertiaryContainer = Color(0xFFFFE3AC),
        background = Ink,
        onBackground = Chalk,
        surface = Ink,
        onSurface = Chalk,
        surfaceVariant = InkRaised,
        onSurfaceVariant = ChalkMuted,
        surfaceContainer = InkRaised,
        surfaceContainerHigh = Color(0xFF1B2126),
        surfaceContainerHighest = InkHighest,
        error = ErrorRed,
        onError = Color(0xFF2B0906),
        errorContainer = Color(0xFF5C1710),
        onErrorContainer = Color(0xFFFFDAD5),
        outline = Color(0xFF3A4249),
        outlineVariant = Color(0xFF262D33),
    )

internal val PulseLightColorScheme =
    lightColorScheme(
        primary = EmberDeep,
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = EmberContainerLight,
        onPrimaryContainer = Color(0xFF3A1200),
        secondary = Color(0xFF4C5A63),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD9E2E9),
        onSecondaryContainer = Color(0xFF111A20),
        tertiary = Color(0xFF8A6100),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFE0A3),
        onTertiaryContainer = Color(0xFF2A1B00),
        background = Paper,
        onBackground = Graphite,
        surface = Paper,
        onSurface = Graphite,
        surfaceVariant = PaperRaised,
        onSurfaceVariant = GraphiteMuted,
        surfaceContainer = PaperRaised,
        surfaceContainerHigh = Color(0xFFEDEBE6),
        surfaceContainerHighest = PaperHighest,
        error = ErrorRedDeep,
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD5),
        onErrorContainer = Color(0xFF410E0B),
        outline = Color(0xFFA8AEB4),
        outlineVariant = Color(0xFFD5D2CC),
    )

/**
 * Colour roles the Material scheme does not name.
 *
 * These exist because UX AD-19 makes data visualisation the app's visual
 * identity: the app has no photography (section 2 refuses it on licensing
 * grounds), so charts, meters, and the consistency strip carry the brand
 * instead. They need their own roles, and a chart series needs an order that is
 * distinguishable at small sizes without relying on hue alone.
 *
 * [targetMet] and [record] are deliberately not named "success" and "warning".
 * They are the reward ladder's rungs two and three (AD-29), and naming them for
 * what they mean keeps a future reader from reusing them as generic status
 * colours, which is how a reward vocabulary turns into decoration.
 */
@Immutable
data class PulseAccentColors(
    val targetMet: Color,
    val onTargetMet: Color,
    val record: Color,
    val onRecord: Color,
    val chartSeries: List<Color>,
    val heatStripEmpty: Color,
)

internal val PulseDarkAccents =
    PulseAccentColors(
        targetMet = Color(0xFF4CC38A),
        onTargetMet = Color(0xFF06251A),
        record = Color(0xFFFFC24B),
        onRecord = Color(0xFF2A1B00),
        chartSeries =
            listOf(
                Ember,
                Color(0xFF2FBFA8),
                Color(0xFFFFC24B),
                Color(0xFF7C8B99),
                Color(0xFFC2603A),
            ),
        heatStripEmpty = Color(0xFF1F252B),
    )

internal val PulseLightAccents =
    PulseAccentColors(
        targetMet = Color(0xFF1B7A4E),
        onTargetMet = Color(0xFFFFFFFF),
        record = Color(0xFF8A6100),
        onRecord = Color(0xFFFFFFFF),
        chartSeries =
            listOf(
                EmberDeep,
                Color(0xFF0F7A6B),
                Color(0xFF8A6100),
                Color(0xFF4C5A63),
                Color(0xFF9B4522),
            ),
        heatStripEmpty = Color(0xFFE7E4DE),
    )

/** The accent roles, read as `PulseTheme.accents`. */
val LocalPulseAccents = staticCompositionLocalOf { PulseLightAccents }
