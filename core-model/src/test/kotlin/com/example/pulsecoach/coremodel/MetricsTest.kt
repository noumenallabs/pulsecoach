package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Metric samples, downsampling, retention, and stale-sensor policy.
 *
 * Spec 6.5 storage rules and spec 4.5 sensor-loss behaviour.
 */
class MetricsTest {
    private fun hr(
        atSecond: Int,
        bpm: Double = 150.0,
        available: Boolean = true,
        valid: Boolean = true,
    ): MetricSample {
        val t = Instant.parse("2026-09-15T06:00:00Z").plusSeconds(atSecond.toLong())
        return MetricSample(
            kind = MetricKind.HEART_RATE,
            sourceTimestamp = t,
            arrivalTimestamp = t,
            value = bpm,
            unit = "bpm",
            isAvailable = available,
            isPhysiologicallyValid = valid,
        )
    }

    // --- Usability ------------------------------------------------------------

    @Test
    fun `a sample carries source and arrival timestamps and a unit`() {
        // Spec 6.5: "Metric values include their source timestamp, arrival
        // timestamp, availability, and unit."
        val sample = hr(atSecond = 0)

        assertEquals("bpm", sample.unit)
        assertEquals(Instant.parse("2026-09-15T06:00:00Z"), sample.sourceTimestamp)
        assertEquals(Instant.parse("2026-09-15T06:00:00Z"), sample.arrivalTimestamp)
    }

    @Test
    fun `only available and valid samples are usable`() {
        // Spec 6.5: "Heart-rate rules use only samples marked available and
        // physiologically valid by Health Services."
        assertTrue(hr(0).isUsable)
        assertFalse(hr(0, available = false).isUsable)
        assertFalse(hr(0, valid = false).isUsable)
        assertFalse(hr(0, available = false, valid = false).isUsable)
    }

    @Test
    fun `a non finite metric value is rejected`() {
        val error =
            runCatching {
                MetricSample(
                    kind = MetricKind.HEART_RATE,
                    sourceTimestamp = Instant.parse("2026-09-15T06:00:00Z"),
                    arrivalTimestamp = Instant.parse("2026-09-15T06:00:00Z"),
                    value = Double.NaN,
                    unit = "bpm",
                )
            }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    // --- Downsampling ---------------------------------------------------------

    @Test
    fun `heart rate keeps at most one sample every five seconds`() {
        // Spec 6.5: "heart rate: at most one sample every 5 seconds."
        val samples = (0..9).map { hr(atSecond = it) }

        val downsampled = MetricDownsampler.downsample(samples, MetricKind.HEART_RATE)

        assertEquals("10 one-second samples span two 5-second windows", 2, downsampled.size)
    }

    @Test
    fun `downsampling keeps the first sample of each window`() {
        val samples =
            listOf(
                hr(atSecond = 0, bpm = 100.0),
                hr(atSecond = 1, bpm = 101.0),
                hr(atSecond = 5, bpm = 110.0),
                hr(atSecond = 9, bpm = 119.0),
                hr(atSecond = 10, bpm = 120.0),
            )

        val downsampled = MetricDownsampler.downsample(samples, MetricKind.HEART_RATE)

        assertEquals(listOf(100.0, 110.0, 120.0), downsampled.map { it.value })
    }

    @Test
    fun `downsampling is anchored on the source timestamp so late arrivals cannot flood storage`() {
        // A burst of samples all measured inside one window is reduced to one
        // entry even though they arrived at different times.
        val samples = (0..4).map { hr(atSecond = 2) }

        val downsampled = MetricDownsampler.downsample(samples, MetricKind.HEART_RATE)

        assertEquals(1, downsampled.size)
    }

    @Test
    fun `downsampling ignores other metric kinds`() {
        val mixed =
            listOf(
                hr(atSecond = 0),
                MetricSample(
                    kind = MetricKind.SPEED,
                    sourceTimestamp = Instant.parse("2026-09-15T06:00:00Z"),
                    arrivalTimestamp = Instant.parse("2026-09-15T06:00:00Z"),
                    value = 8.5,
                    unit = "km/h",
                ),
            )

        val downsampled = MetricDownsampler.downsample(mixed, MetricKind.HEART_RATE)

        assertEquals(1, downsampled.size)
        assertEquals(MetricKind.HEART_RATE, downsampled[0].kind)
    }

    @Test
    fun `the live UI shows the latest usable value rather than every sample`() {
        // Spec 6.5: "active-session live UI: latest available value, not every
        // stored sample."
        val samples =
            listOf(
                hr(atSecond = 0, bpm = 120.0),
                hr(atSecond = 5, bpm = 140.0),
                hr(atSecond = 10, bpm = 160.0, valid = false),
            )

        val latest = MetricDownsampler.latestUsable(samples, MetricKind.HEART_RATE)

        assertEquals(
            "The invalid newest sample must be skipped in favour of the last usable one",
            140.0,
            latest!!.value,
            1e-9,
        )
    }

    @Test
    fun `the live UI has no value when every sample is unusable`() {
        val samples = listOf(hr(atSecond = 0, available = false))

        assertNull(MetricDownsampler.latestUsable(samples, MetricKind.HEART_RATE))
    }

    // --- Retention ------------------------------------------------------------

    @Test
    fun `raw samples older than thirty days expire`() {
        // Spec 6.5: "retention: raw samples for 30 days."
        val now = Instant.parse("2026-09-15T06:00:00Z")
        val samples =
            listOf(
                hr(0), // today
                MetricSample(
                    kind = MetricKind.HEART_RATE,
                    sourceTimestamp = now.minusSeconds(31 * 24 * 60 * 60),
                    arrivalTimestamp = now.minusSeconds(31 * 24 * 60 * 60),
                    value = 130.0,
                    unit = "bpm",
                ),
            )

        val expired = MetricRetention.expiredSamples(samples, now)

        assertEquals(1, expired.size)
        assertEquals(130.0, expired[0].value, 1e-9)
    }

    @Test
    fun `a sample inside the retention window is kept`() {
        val now = Instant.parse("2026-09-15T06:00:00Z")
        val samples =
            listOf(
                MetricSample(
                    kind = MetricKind.HEART_RATE,
                    sourceTimestamp = now.minusSeconds(29 * 24 * 60 * 60),
                    arrivalTimestamp = now,
                    value = 130.0,
                    unit = "bpm",
                ),
            )

        assertTrue(MetricRetention.expiredSamples(samples, now).isEmpty())
    }

    // --- Stale-sensor policy --------------------------------------------------

    @Test
    fun `heart rate is not stale before fifteen seconds`() {
        // Spec 4.5: "A heart-rate sample is considered stale after 15 seconds."
        val last = Instant.parse("2026-09-15T06:00:00Z")

        assertFalse(HeartRateStaleness.isStale(last, last.plusSeconds(14)))
        assertTrue(HeartRateStaleness.isStale(last, last.plusSeconds(16)))
    }

    @Test
    fun `signal loss is reported after thirty seconds`() {
        // Spec 4.5: "At 30 seconds, the user receives one 'Heart-rate signal
        // lost' cue."
        val last = Instant.parse("2026-09-15T06:00:00Z")

        assertFalse(HeartRateStaleness.isSignalLost(last, last.plusSeconds(29)))
        assertTrue(HeartRateStaleness.isSignalLost(last, last.plusSeconds(31)))
    }

    @Test
    fun `the staleness and signal-loss thresholds are the documented values`() {
        assertEquals(15L, HeartRateStaleness.STALE_AFTER_SECONDS)
        assertEquals(30L, HeartRateStaleness.SIGNAL_LOST_AFTER_SECONDS)
        assertEquals(10L, HeartRateStaleness.RESUME_WINDOW_SECONDS)
    }
}
