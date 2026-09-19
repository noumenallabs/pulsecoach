package com.example.pulsecoach.coremodel

import java.time.Instant

/**
 * Metric samples and their storage rules.
 *
 * Spec 6.5: "Metric values include their source timestamp, arrival timestamp,
 * availability, and unit. Heart-rate rules use only samples marked available
 * and physiologically valid by Health Services."
 *
 * Downsampling and retention are also fixed there, so they are implemented as
 * pure functions here rather than left to the Android layer.
 */

enum class MetricKind { HEART_RATE, SPEED, PACE, DISTANCE, ACTIVE_CALORIES }

/**
 * Spec 6.5: a sample is only usable when it is available and physiologically
 * valid. Both flags come from Health Services; the engine never infers
 * validity from a plausible-looking number (spec 22: "Do not infer safety from
 * missing sensor data").
 */
data class MetricSample(
    val kind: MetricKind,
    val sourceTimestamp: Instant,
    val arrivalTimestamp: Instant,
    val value: Double,
    val unit: String,
    val isAvailable: Boolean = true,
    val isPhysiologicallyValid: Boolean = true,
) {
    init {
        require(value.isFinite()) { "Metric value must be finite, was $value" }
        require(unit.isNotBlank()) { "A metric sample requires a unit" }
    }

    /** Spec 6.5: only available and valid samples may drive rules. */
    val isUsable: Boolean get() = isAvailable && isPhysiologicallyValid
}

/**
 * Spec 6.5 downsampling rules:
 * - heart rate: at most one sample every 5 seconds;
 * - pace/speed/distance: at most one aggregate every 5 seconds.
 *
 * The window is anchored on the source timestamp so a burst of late-arriving
 * samples cannot defeat the budget.
 */
object MetricDownsampler {
    const val WINDOW_SECONDS = 5L

    fun downsample(
        samples: List<MetricSample>,
        kind: MetricKind,
    ): List<MetricSample> {
        val window =
            when (kind) {
                MetricKind.HEART_RATE, MetricKind.SPEED, MetricKind.PACE, MetricKind.DISTANCE -> {
                    WINDOW_SECONDS
                }

                MetricKind.ACTIVE_CALORIES -> {
                    WINDOW_SECONDS
                }
            }

        val ordered =
            samples
                .filter { it.kind == kind }
                .sortedBy { it.sourceTimestamp }

        val kept = ArrayList<MetricSample>(ordered.size)
        var lastKeptEpochSecond: Long? = null

        for (sample in ordered) {
            val bucket = sample.sourceTimestamp.epochSecond / window
            if (lastKeptEpochSecond == null || bucket != lastKeptEpochSecond) {
                kept += sample
                lastKeptEpochSecond = bucket
            }
        }
        return kept
    }

    /**
     * Spec 6.5: "active-session live UI: latest available value, not every
     * stored sample".
     */
    fun latestUsable(
        samples: List<MetricSample>,
        kind: MetricKind,
    ): MetricSample? =
        samples
            .filter { it.kind == kind && it.isUsable }
            .maxByOrNull { it.sourceTimestamp }
}

/**
 * Spec 6.5 retention:
 * - raw samples for 30 days;
 * - per-session summaries indefinitely until the user deletes them.
 */
object MetricRetention {
    const val RAW_RETENTION_DAYS = 30L

    fun expiredSamples(
        samples: List<MetricSample>,
        now: Instant,
    ): List<MetricSample> =
        samples.filter { sample ->
            sample.sourceTimestamp.isBefore(now.minusSeconds(RAW_RETENTION_DAYS * 24 * 60 * 60))
        }
}

/**
 * Spec 4.5 stale-sensor policy. This is a pure predicate so it can be tested
 * against the fake clock rather than a real sensor.
 */
object HeartRateStaleness {
    /** Spec 4.5: "A heart-rate sample is considered stale after 15 seconds." */
    const val STALE_AFTER_SECONDS = 15L

    /** Spec 4.5: "At 30 seconds, the user receives one HR signal lost cue." */
    const val SIGNAL_LOST_AFTER_SECONDS = 30L

    /** Spec 4.5: recovery needs two valid samples within 10 seconds. */
    const val RESUME_WINDOW_SECONDS = 10L

    fun isStale(
        lastSampleAt: Instant,
        now: Instant,
    ): Boolean = now.isAfter(lastSampleAt.plusSeconds(STALE_AFTER_SECONDS))

    fun isSignalLost(
        lastSampleAt: Instant,
        now: Instant,
    ): Boolean = now.isAfter(lastSampleAt.plusSeconds(SIGNAL_LOST_AFTER_SECONDS))
}
