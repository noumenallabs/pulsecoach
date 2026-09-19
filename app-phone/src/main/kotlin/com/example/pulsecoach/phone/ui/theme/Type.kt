package com.example.pulsecoach.phone.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * UX AD-18: hierarchy is carried by type, and type by a scale. This is the
 * substitute for photography, so it is load-bearing rather than styling — if the
 * scale is flat, the screens have no hierarchy at all.
 *
 * The ratio is 1.25 from `bodyLarge` down and up. Two deliberate departures from
 * the Material defaults, both at the top of the scale: weights step up to 700
 * and 800, and tracking tightens as size grows. Size alone does not create
 * hierarchy — a 52sp regular-weight number looks like a mistake, and a 34sp
 * bold one looks like a headline.
 *
 * The family is the platform sans. That is a decision, not an omission: this is
 * a native app, and a native app that ships its own display face reads as a web
 * page in a wrapper. The identity comes from the scale, the weight contrast, and
 * the tabular numerals below, not from importing a font.
 */
internal val PulseTypography =
    Typography(
        displayLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W800,
                fontSize = 52.sp,
                lineHeight = 56.sp,
                letterSpacing = (-1.6).sp,
            ),
        displayMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W800,
                fontSize = 42.sp,
                lineHeight = 46.sp,
                letterSpacing = (-1.2).sp,
            ),
        displaySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W800,
                fontSize = 34.sp,
                lineHeight = 38.sp,
                letterSpacing = (-0.8).sp,
            ),
        headlineLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W700,
                fontSize = 29.sp,
                lineHeight = 34.sp,
                letterSpacing = (-0.6).sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W700,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                letterSpacing = (-0.4).sp,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W700,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = (-0.2).sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                letterSpacing = (-0.1).sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                letterSpacing = 0.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.1.sp,
            ),
        bodyLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W400,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.1.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W400,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                letterSpacing = 0.15.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W400,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                letterSpacing = 0.2.sp,
            ),
        labelLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.3.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.5.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.W600,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                letterSpacing = 0.6.sp,
            ),
    )

/**
 * Text styles for numbers that change while the user is looking at them.
 *
 * Separate from [Typography] because Material has no slot for them and because
 * they solve a different problem. A proportional digit is a different width from
 * a `1`, so a counter rolling from 9 to 10 shifts every character after it, and a
 * rest timer ticks sideways once a second. Tabular figures give every digit the
 * same advance width, so a number changes without the layout moving — which is
 * the difference between a value that reads as instrumentation and one that
 * reads as a jitter.
 *
 * Only the role that a component actually renders is defined here. The rest-ring
 * timer and the set line belong to the active-workout surface, and they arrive
 * with it rather than ahead of it: a style nothing renders is a style whose
 * tracking nobody has looked at. The timer will additionally use a monospace
 * face, since it is the one number in the app that updates every second for
 * minutes at a time and is read from a distance.
 */
object PulseTextStyles {
    /** A metric inside a row or card, where a 40sp number would dominate. */
    val metricMedium: TextStyle =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.W700,
            fontSize = 22.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.4).sp,
            fontFeatureSettings = TABULAR_FIGURES,
        )

    private const val TABULAR_FIGURES = "tnum"
}
