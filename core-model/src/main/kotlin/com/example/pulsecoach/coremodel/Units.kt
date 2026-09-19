package com.example.pulsecoach.coremodel

import kotlin.math.abs
import kotlin.math.round

/*
 * Units and numeric semantics.
 *
 * Spec 10.1: "Distances and durations are stored in SI base units."
 * Spec 14.1: "changing display units converts values from canonical SI storage;
 * it never relabels an unchanged number."
 * Contracts 6: storage is always SI; display conversion is a separate step;
 * unrecorded values stay null and never become zero.
 *
 * Every type here is a value class over the canonical SI scalar so that
 * arithmetic uses typed units and never loses the quantity being measured.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/** Canonical mass storage. Spec 10.1 (SI base units) and contracts 6. */
@JvmInline
value class MassKg(
    val kilograms: Double,
) {
    init {
        require(kilograms.isFinite()) { "Mass must be finite, was $kilograms" }
    }

    val isPositive: Boolean get() = kilograms > 0.0

    operator fun plus(other: MassKg) = MassKg(kilograms + other.kilograms)

    operator fun minus(other: MassKg) = MassKg(kilograms - other.kilograms)

    /** kg/lb round-tripping must not drift materially (spec 20.22). */
    fun toPounds(): Pounds = Pounds(kilograms / KILOGRAMS_PER_POUND)

    fun toDisplay(unit: DisplayUnit): Double =
        when (unit) {
            DisplayUnit.KILOGRAMS -> kilograms
            DisplayUnit.POUNDS -> toPounds().pounds
        }

    companion object {
        /** Exact by definition: contracts 6 states `1 lb = 0.45359237 kg`. */
        const val KILOGRAMS_PER_POUND = 0.45359237

        fun fromPounds(pounds: Double): MassKg = MassKg(pounds * KILOGRAMS_PER_POUND)

        fun fromDisplay(
            value: Double,
            unit: DisplayUnit,
        ): MassKg =
            when (unit) {
                DisplayUnit.KILOGRAMS -> MassKg(value)
                DisplayUnit.POUNDS -> fromPounds(value)
            }
    }
}

/** Presentation-only pound quantity. Never stored. Contracts 6. */
@JvmInline
value class Pounds(
    val pounds: Double,
)

/** Canonical distance storage. Spec 10.1. */
@JvmInline
value class DistanceMeters(
    val meters: Double,
) {
    init {
        require(meters.isFinite()) { "Distance must be finite, was $meters" }
    }

    fun toKilometers(): Double = meters / 1000.0

    fun toMiles(): Double = meters / METERS_PER_MILE

    /** Contracts 6: m, km, cm, in, ft, yd, mi are all supported. */
    fun toDisplay(unit: DistanceUnit): Double =
        when (unit) {
            DistanceUnit.METERS -> meters
            DistanceUnit.KILOMETERS -> meters / 1000.0
            DistanceUnit.CENTIMETERS -> meters * 100.0
            DistanceUnit.INCHES -> meters / METERS_PER_INCH
            DistanceUnit.FEET -> meters / METERS_PER_FOOT
            DistanceUnit.YARDS -> meters / METERS_PER_YARD
            DistanceUnit.MILES -> meters / METERS_PER_MILE
        }

    companion object {
        const val METERS_PER_MILE = 1609.344
        const val METERS_PER_INCH = 0.0254
        const val METERS_PER_FOOT = 0.3048
        const val METERS_PER_YARD = 0.9144

        fun fromDisplay(
            value: Double,
            unit: DistanceUnit,
        ): DistanceMeters =
            when (unit) {
                DistanceUnit.METERS -> DistanceMeters(value)
                DistanceUnit.KILOMETERS -> DistanceMeters(value * 1000.0)
                DistanceUnit.CENTIMETERS -> DistanceMeters(value / 100.0)
                DistanceUnit.INCHES -> DistanceMeters(value * METERS_PER_INCH)
                DistanceUnit.FEET -> DistanceMeters(value * METERS_PER_FOOT)
                DistanceUnit.YARDS -> DistanceMeters(value * METERS_PER_YARD)
                DistanceUnit.MILES -> DistanceMeters(value * METERS_PER_MILE)
            }
    }
}

/** Canonical speed storage in km/h, the unit the catalogue is authored in. */
@JvmInline
value class SpeedKph(
    val kph: Double,
) {
    init {
        require(kph.isFinite()) { "Speed must be finite, was $kph" }
        require(kph >= 0.0) { "Speed must not be negative, was $kph" }
    }

    fun toMetersPerSecond(): Double = kph / 3.6

    /** Contracts 15.1: imported speed is `distanceKm / hours` rounded to 1 dp. */
    companion object {
        fun fromDistanceAndDuration(
            distance: DistanceMeters,
            duration: Seconds,
        ): SpeedKph? {
            if (duration.value <= 0) return null
            val hours = duration.value / 3600.0
            val kph = distance.toKilometers() / hours
            return SpeedKph(roundToOneDecimal(kph))
        }
    }
}

enum class DisplayUnit { KILOGRAMS, POUNDS }

enum class DistanceUnit { METERS, KILOMETERS, CENTIMETERS, INCHES, FEET, YARDS, MILES }

/**
 * Contracts 6: "Display rounds ordinary weights/estimates to one decimal.
 * Engine arithmetic uses typed units and does not round until a rule
 * explicitly snaps to an increment."
 */
fun roundToOneDecimal(value: Double): Double = if (!value.isFinite()) value else round(value * 10.0) / 10.0

/** Half-away-from-zero rounding to an arbitrary increment. */
fun roundToIncrement(
    value: Double,
    increment: Double,
): Double {
    require(increment > 0.0) { "Increment must be positive, was $increment" }
    if (!value.isFinite()) return value
    return round(value / increment) * increment
}

/**
 * Locale-resilient numeric text handling.
 *
 * Spec 14.1 and contracts 6: "User-entered decimals accept both comma and
 * period. Partial input is retained while editing."
 */
object DecimalInput {
    /**
     * Parses user text into a number, or `null` when the field is blank.
     *
     * Throws only on genuinely malformed input so the UI can distinguish
     * "no value entered" from "value entered badly".
     */
    fun parseOrNull(raw: String?): Double? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val normalised = trimmed.replace(',', '.')
        // Reject doubled separators like "1.2.3" which a typo produces.
        if (normalised.count { it == '.' } > 1) {
            throw IllegalArgumentException("Malformed decimal input: $raw")
        }
        return normalised.toDoubleOrNull()
            ?: throw IllegalArgumentException("Malformed decimal input: $raw")
    }

    /**
     * Contracts 6: blank stays null; an explicit `0` is a recorded value.
     * The two are never conflated.
     */
    fun isBlank(raw: String?): Boolean = raw == null || raw.trim().isEmpty()

    /**
     * Contracts 8: "A typed value is capped at the maximum but not auto-floored
     * while typing." Stepping below the scale minimum clears the value.
     */
    fun cap(
        value: Double,
        max: Double,
    ): Double = minOf(value, max)

    fun step(
        value: Double?,
        delta: Double,
        min: Double,
        max: Double,
    ): Double? {
        if (value == null) return if (delta > 0) min else null
        val next = value + delta
        return when {
            next < min -> null
            next > max -> max
            else -> next
        }
    }
}

/** True when two floating-point quantities agree within a display-safe epsilon. */
fun nearlyEqual(
    a: Double,
    b: Double,
    epsilon: Double = 1e-9,
): Boolean = abs(a - b) <= epsilon
