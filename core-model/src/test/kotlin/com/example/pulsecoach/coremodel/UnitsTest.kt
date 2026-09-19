package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Units, conversion, and numeric input.
 *
 * Spec 10.1: SI base units for storage.
 * Spec 14.1: display conversion never relabels an unchanged number.
 * Spec 20.22: SI values round-trip through kg/lb and km/mi without drift.
 * Contracts 6: conversion constants and null-vs-zero semantics.
 */
class UnitsTest {
    // --- Mass -----------------------------------------------------------------

    @Test
    fun `a pound is exactly 0 point 45359237 kilograms`() {
        // Contracts 6 states the constant explicitly.
        assertEquals(
            "1 lb must equal 0.45359237 kg by definition",
            0.45359237,
            MassKg.fromPounds(1.0).kilograms,
            1e-12,
        )
    }

    @Test
    fun `kg and lb round-trip without material drift`() {
        // Spec 20.22: "Canonical SI values round-trip through kilogram/pound and
        // kilometer/mile display changes without material drift."
        val samples = listOf(0.5, 1.0, 2.5, 20.0, 47.63, 100.0, 140.5, 227.0, 999.9)

        for (kg in samples) {
            val roundTripped = MassKg.fromPounds(MassKg(kg).toPounds().pounds).kilograms
            assertEquals(
                "Mass $kg kg must survive a kg -> lb -> kg round trip",
                kg,
                roundTripped,
                1e-9,
            )
        }
    }

    @Test
    fun `km and mi round-trip without material drift`() {
        val samples = listOf(0.4, 1.0, 5.0, 10.0, 21.0975, 42.195)

        for (km in samples) {
            val roundTripped =
                DistanceMeters
                    .fromDisplay(DistanceMeters(km * 1000.0).toDisplay(DistanceUnit.MILES), DistanceUnit.MILES)
                    .toKilometers()
            assertEquals(
                "Distance $km km must survive a km -> mi -> km round trip",
                km,
                roundTripped,
                1e-9,
            )
        }
    }

    @Test
    fun `distance conversion supports every documented unit`() {
        // Contracts 6: m, km, cm, in, ft, yd, mi.
        val distance = DistanceMeters(1000.0)

        assertEquals(1000.0, distance.toDisplay(DistanceUnit.METERS), 1e-9)
        assertEquals(1.0, distance.toDisplay(DistanceUnit.KILOMETERS), 1e-9)
        assertEquals(100_000.0, distance.toDisplay(DistanceUnit.CENTIMETERS), 1e-6)
        assertEquals(39_370.0787, distance.toDisplay(DistanceUnit.INCHES), 1e-4)
        assertEquals(3280.8399, distance.toDisplay(DistanceUnit.FEET), 1e-4)
        assertEquals(1093.6133, distance.toDisplay(DistanceUnit.YARDS), 1e-4)
        assertEquals(0.62137119, distance.toDisplay(DistanceUnit.MILES), 1e-7)
    }

    @Test
    fun `changing display unit leaves the stored value unchanged`() {
        // Spec 14.1: "changing display units converts values from canonical SI
        // storage; it never relabels an unchanged number."
        val stored = MassKg(60.0)

        val asKg = stored.toDisplay(DisplayUnit.KILOGRAMS)
        val asLb = stored.toDisplay(DisplayUnit.POUNDS)

        assertEquals(60.0, asKg, 1e-9)
        assertEquals(132.277, asLb, 1e-3)
        assertEquals(
            "Reading the value in pounds must not mutate the stored kilograms",
            60.0,
            stored.kilograms,
            1e-9,
        )
    }

    @Test
    fun `mass rejects non-finite values`() {
        assertThrows(IllegalArgumentException::class.java) { MassKg(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { MassKg(Double.POSITIVE_INFINITY) }
    }

    @Test
    fun `a negative speed is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { SpeedKph(-0.1) }
    }

    @Test
    fun `speed derives from distance and duration rounded to one decimal`() {
        // Contracts 15.1: "Imported distance plus duration derives speed as
        // distanceKm / hours, rounded to one decimal."
        val speed =
            SpeedKph.fromDistanceAndDuration(
                distance = DistanceMeters(5000.0),
                duration = Seconds(1500), // 25 minutes -> 12.0 km/h
            )

        assertEquals(12.0, speed!!.kph, 1e-9)
    }

    @Test
    fun `speed cannot derive from a zero duration`() {
        assertNull(
            SpeedKph.fromDistanceAndDuration(DistanceMeters(5000.0), Seconds(0)),
        )
    }

    @Test
    fun `ordinary weights round to one decimal for display`() {
        // Contracts 6: "Display rounds ordinary weights/estimates to one decimal."
        assertEquals(62.5, roundToOneDecimal(62.46), 1e-9)
        assertEquals(62.5, roundToOneDecimal(62.45001), 1e-9)
        assertEquals(62.4, roundToOneDecimal(62.44), 1e-9)
    }

    // --- Locale-resilient numeric input --------------------------------------

    @Test
    fun `numeric input accepts a comma as a decimal separator`() {
        // Spec 14.1: "numeric fields accept either comma or period as the
        // decimal separator".
        assertEquals(62.5, DecimalInput.parseOrNull("62,5")!!.toDouble(), 1e-9)
    }

    @Test
    fun `numeric input accepts a period as a decimal separator`() {
        assertEquals(62.5, DecimalInput.parseOrNull("62.5")!!.toDouble(), 1e-9)
    }

    @Test
    fun `numeric input preserves partial input while editing`() {
        // Contracts 6: "Partial input is retained while editing."
        // "62," is a valid intermediate state, not an error.
        assertEquals(62.0, DecimalInput.parseOrNull("62,")!!.toDouble(), 1e-9)
        assertEquals(0.5, DecimalInput.parseOrNull(".5")!!.toDouble(), 1e-9)
    }

    @Test
    fun `blank input is null rather than zero`() {
        // Spec 14.1: numeric fields "distinguish blank from zero".
        // Contracts 6: "Unrecorded nullable values remain null; they must not
        // become zero."
        assertNull(DecimalInput.parseOrNull(null))
        assertNull(DecimalInput.parseOrNull(""))
        assertNull(DecimalInput.parseOrNull("   "))
    }

    @Test
    fun `an explicit zero is a recorded value, not blank`() {
        assertEquals(0.0, DecimalInput.parseOrNull("0")!!.toDouble(), 1e-9)
        assertFalse(DecimalInput.isBlank("0"))
        assertTrue(DecimalInput.isBlank(""))
    }

    @Test
    fun `repeated decimal separators are rejected`() {
        // A repeated separator is a typo, not a partial edit.
        assertThrows(IllegalArgumentException::class.java) {
            DecimalInput.parseOrNull("1.2.3")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DecimalInput.parseOrNull("1,2,3")
        }
    }

    @Test
    fun `non numeric text is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { DecimalInput.parseOrNull("abc") }
    }

    @Test
    fun `a typed value is capped at the maximum but not auto-floored`() {
        // Contracts 8: "A typed value is capped at the maximum but not
        // auto-floored while typing."
        assertEquals(10.0, DecimalInput.cap(12.0, 10.0), 1e-9)
        assertEquals(7.0, DecimalInput.cap(7.0, 10.0), 1e-9)
        // Six is below the RPE minimum of 6 but must not be auto-floored to 6.
        assertEquals(5.0, DecimalInput.cap(5.0, 10.0), 1e-9)
    }

    @Test
    fun `stepping down from blank leaves it blank`() {
        // Contracts 8: "Step-down on blank leaves blank."
        assertNull(DecimalInput.step(value = null, delta = -0.5, min = 0.0, max = 10.0))
    }

    @Test
    fun `stepping up from blank starts at the minimum`() {
        assertEquals(0.0, DecimalInput.step(value = null, delta = 0.5, min = 0.0, max = 10.0)!!, 1e-9)
    }

    @Test
    fun `stepping below the scale minimum clears the value`() {
        // Contracts 8: "Stepping below the scale minimum clears the value."
        assertNull(DecimalInput.step(value = 0.0, delta = -0.5, min = 0.0, max = 10.0))
    }

    @Test
    fun `stepping above the scale maximum clamps`() {
        assertEquals(10.0, DecimalInput.step(value = 10.0, delta = 0.5, min = 0.0, max = 10.0)!!, 1e-9)
    }

    @Test
    fun `increment rounding snaps to the nearest multiple`() {
        assertEquals(62.5, roundToIncrement(62.4, 2.5), 1e-9)
        assertEquals(5.0, roundToIncrement(6.0, 5.0), 1e-9)
        // 7.4 / 5 = 1.48, which rounds down to 1 increment.
        assertEquals(5.0, roundToIncrement(7.4, 5.0), 1e-9)
        // 7.5 / 5 = 1.5, which rounds up to 2 increments.
        assertEquals(10.0, roundToIncrement(7.5, 5.0), 1e-9)
        assertEquals(10.0, roundToIncrement(11.0, 5.0), 1e-9)
    }

    @Test
    fun `increment rounding rejects a non positive increment`() {
        assertThrows(IllegalArgumentException::class.java) { roundToIncrement(10.0, 0.0) }
    }
}
