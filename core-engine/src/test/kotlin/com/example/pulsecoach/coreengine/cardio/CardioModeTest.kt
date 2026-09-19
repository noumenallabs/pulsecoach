package com.example.pulsecoach.coreengine.cardio

import com.example.pulsecoach.coreengine.setCardioResult
import com.example.pulsecoach.coreengine.setRepsResult
import com.example.pulsecoach.coremodel.DistanceMeters
import com.example.pulsecoach.coremodel.DistanceUnit
import com.example.pulsecoach.coremodel.EffortRating
import com.example.pulsecoach.coremodel.Seconds
import com.example.pulsecoach.coremodel.SetResult
import com.example.pulsecoach.coremodel.SetTarget
import com.example.pulsecoach.coremodel.SpeedKph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contracts 5.3, cardio mode.
 *
 * The section's contract is:
 *
 * > Inputs are interval count, duration minutes, and speed in km/h. Cardio
 * > receives no strength progression and no RIR/RPE in openGym. Imported
 * > distance plus duration derives speed as `distanceKm / hours`, rounded to one
 * > decimal.
 * >
 * > PulseCoach extension: live Health Services pace/speed/distance may populate
 * > actual metrics, but the planned target and actual sensor result remain
 * > separate.
 *
 * and it names four tests:
 *
 * > zero duration, distance without duration, unit conversion, sensor-unavailable
 * > fallback.
 *
 * All four appear below. The zero-duration case is also asserted at the
 * `core-model` level in `UnitsTest`; this test asserts the part that one does
 * not — that the failure is a clean `null` rather than an infinity or a `NaN`
 * escaping into persisted data.
 */
class CardioModeTest {
    // -----------------------------------------------------------------
    // 1. Zero duration
    // -----------------------------------------------------------------

    /**
     * Contracts 5.3: "zero duration".
     *
     * A zero duration would make `distanceKm / hours` a division by zero. The
     * contract requires the derived speed to be absent rather than infinite, so
     * the assertion is not merely "not equal to something" — it is that nothing
     * non-finite can reach storage, where it would corrupt a later aggregate.
     */
    @Test
    fun `a zero duration yields no derived speed`() {
        val speed =
            SpeedKph.fromDistanceAndDuration(
                distance = DistanceMeters(5000.0),
                duration = Seconds(0),
            )

        assertNull(speed, "A zero duration must not derive a speed")
    }

    /**
     * Contracts 5.3: a negative duration cannot reach the derivation at all.
     *
     * This test began as an assertion that a negative duration returns `null`.
     * It failed — not because the code was wrong, but because the premise was:
     * `Seconds` rejects a negative value in its own initialiser, so
     * `Seconds(-60)` throws before the helper is ever called. That is a
     * *stronger* guarantee than the helper's guard, and worth pinning down,
     * because it means `distanceKm / hours` can never divide by a negative.
     *
     * The helper's `duration.value <= 0` check is therefore defence in depth
     * rather than the only guard, and the reachable case is exactly zero.
     */
    @Test
    fun `a negative duration is rejected before it can reach the derivation`() {
        assertFailsWith<IllegalArgumentException>("A negative duration is unrepresentable") {
            Seconds(-60)
        }

        // The reachable case is zero, which the helper converts to an absent
        // speed rather than an infinity.
        assertNull(SpeedKph.fromDistanceAndDuration(DistanceMeters(5000.0), Seconds(0)))
    }

    // -----------------------------------------------------------------
    // 2. Distance without duration
    // -----------------------------------------------------------------

    /**
     * Contracts 5.3: "distance without duration".
     *
     * An imported row may carry a distance and no duration at all. Speed is
     * *underivable* in that case, and the correct outcome is an absent speed —
     * not a zero, which would assert the user moved at 0 km/h and would be
     * indistinguishable from a genuine standstill.
     *
     * This is why the helper returns `SpeedKph?` rather than a non-nullable
     * value: the absence has to be representable.
     */
    @Test
    fun `a distance without a duration yields no derived speed`() {
        // No duration column in the imported row, so there is nothing to divide
        // by. Modelled as an absent duration rather than a zero-length one.
        val duration: Seconds? = null

        val speed =
            duration?.let {
                SpeedKph.fromDistanceAndDuration(DistanceMeters(5000.0), it)
            }

        assertNull(speed, "Speed must stay absent when the row has no duration")

        // The distinction that matters: absent is not zero.
        assertNotNull(
            SpeedKph.fromDistanceAndDuration(DistanceMeters(5000.0), Seconds(1)),
            "A one-second duration is present, so a speed is derivable",
        )
    }

    // -----------------------------------------------------------------
    // 3. Unit conversion
    // -----------------------------------------------------------------

    /**
     * Contracts 5.3: "Imported distance plus duration derives speed as
     * `distanceKm / hours`, rounded to one decimal."
     *
     * The formula is expressed in kilometres, so a distance recorded in miles
     * must be converted before the division. Skipping the conversion is a
     * plausible-looking bug: it still produces a finite, positive, one-decimal
     * speed — just the wrong one. So the test uses a value where the converted
     * and unconverted results differ visibly rather than by a rounding hair.
     */
    @Test
    fun `a distance in miles converts to kilometres before deriving speed`() {
        // One mile in one hour is 1.609344 km/h, so 1.6 after rounding.
        val oneMile = DistanceMeters.fromDisplay(1.0, DistanceUnit.MILES)
        val speed = SpeedKph.fromDistanceAndDuration(oneMile, Seconds(3600))

        assertEquals(1.6, speed!!.kph, 1e-9)
        assertTrue(
            speed.kph < 2.0,
            "A mile must not be treated as a kilometre, which would give 1.0",
        )
    }

    /**
     * Contracts 5.3: the same derivation from a kilometre input.
     *
     * Paired with the mile case above so the two units are pinned against each
     * other: a conversion that was applied in the wrong direction, or applied
     * twice, cannot satisfy both.
     */
    @Test
    fun `a distance in kilometres derives speed directly`() {
        val tenKm = DistanceMeters.fromDisplay(10.0, DistanceUnit.KILOMETERS)
        val speed = SpeedKph.fromDistanceAndDuration(tenKm, Seconds(3600))

        assertEquals(10.0, speed!!.kph, 1e-9)
    }

    /**
     * Contracts 5.3: "rounded to one decimal".
     *
     * A value whose exact result has more than one decimal, so the rounding is
     * actually exercised rather than being satisfied by an already-round input.
     */
    @Test
    fun `a derived speed is rounded to one decimal`() {
        // 5 km in 23 minutes is 13.0434... km/h, so 13.0.
        val speed =
            SpeedKph.fromDistanceAndDuration(
                distance = DistanceMeters(5000.0),
                duration = Seconds(23 * 60),
            )

        assertEquals(13.0, speed!!.kph, 1e-9)
    }

    // -----------------------------------------------------------------
    // 4. Sensor-unavailable fallback
    // -----------------------------------------------------------------

    /**
     * Contracts 5.3: "live Health Services pace/speed/distance may populate
     * actual metrics, but the planned target and actual sensor result remain
     * separate."
     *
     * When the sensor is unavailable, the *planned* target must survive intact
     * and the *actual* result must simply carry no speed. The failure mode this
     * guards against is a fallback that writes the planned speed into the actual
     * field, which would make a session the user never measured look measured —
     * and would silently defeat every later comparison between plan and reality.
     */
    @Test
    fun `an unavailable sensor leaves the planned target intact and records no actual speed`() {
        val planned: SetTarget = SetTarget.Cardio(minutes = 20.0, speedKph = SpeedKph(8.0))

        // The sensor is unavailable, so the UI passes no speed reading.
        val actual = setCardioResult(minutes = 20.0, speedKph = null, completed = true)

        assertTrue(planned is SetTarget.Cardio)
        assertEquals(
            8.0,
            planned.speedKph!!.kph,
            1e-9,
            "The planned target must not be altered by a missing sensor",
        )

        assertTrue(actual is SetResult.Cardio)
        assertNull(
            actual.speedKph,
            "An unmeasured session must not inherit the planned speed",
        )
        assertEquals(20.0, actual.minutes, 1e-9, "The completed duration is still recorded")
        assertTrue(actual.completed)
    }

    /**
     * Contracts 5.3: the two values are *separate*, not merely both present.
     *
     * With a sensor reading available, the actual speed is recorded and may
     * legitimately differ from the plan — a user who walked instead of running.
     * The plan is not overwritten by the measurement, and the measurement is not
     * overwritten by the plan.
     */
    @Test
    fun `a sensor reading records the actual speed without overwriting the plan`() {
        val planned: SetTarget = SetTarget.Cardio(minutes = 20.0, speedKph = SpeedKph(10.0))
        val actual = setCardioResult(minutes = 21.5, speedKph = 8.2, completed = true)

        assertTrue(planned is SetTarget.Cardio)
        assertTrue(actual is SetResult.Cardio)

        assertEquals(10.0, planned.speedKph!!.kph, 1e-9, "The plan still says 10 km/h")
        assertEquals(8.2, actual.speedKph!!.kph, 1e-9, "The measurement says 8.2 km/h")
        assertEquals(20.0, planned.minutes, 1e-9)
        assertEquals(21.5, actual.minutes, 1e-9)
    }

    /**
     * Contracts 7.1: "Cardio: `OFF` only."
     *
     * Cardio receives no strength progression and no effort rating, so a cardio
     * result cannot carry one. The type expresses this structurally:
     * `SetResult.effort` defaults to `null` on the interface and is overridden
     * only by `Reps`, so `Cardio` has no field in which an effort could be
     * stored. A caller cannot set one even by mistake.
     *
     * The reps half of the assertion is what gives the cardio half meaning: if
     * `effort` were simply always `null`, the first assertion would pass for a
     * reason that had nothing to do with cardio.
     */
    @Test
    fun `a cardio result cannot carry an effort rating`() {
        val cardio = setCardioResult(minutes = 20.0, speedKph = null, completed = true)
        val reps =
            setRepsResult(
                loadKg = 60.0,
                repetitions = 8,
                completed = true,
                effort = EffortRating.fromRir(2.0),
            )

        assertTrue(cardio is SetResult.Cardio)
        assertNull(cardio.effort, "Cardio must carry no effort")

        assertNotNull(reps.effort, "A reps set does carry effort, so the field is not inert")
        assertEquals(2.0, reps.effort!!.rir, 1e-9)
    }
}
