package com.example.pulsecoach.wear.haptics

import com.example.pulsecoach.coremodel.HapticPattern
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spec 12.2: "Distinct haptic patterns are required for: work start; rest start;
 * pause/safety; completion."
 *
 * The engine already classifies each cue into a [HapticPattern]; the watch's job
 * is to turn that classification into a waveform. A haptic cue is only useful if
 * it is distinguishable, so the properties that matter are that the four
 * waveforms differ, that each is non-empty, and that each is short enough to be
 * felt as a cue rather than an alarm.
 */
class HapticPatternsTest {
    /** S 12.2: every required cue has a waveform. */
    @Test
    fun `every required haptic pattern has a waveform`() {
        requiredPatterns().forEach { pattern ->
            val waveform = HapticPatterns.waveformFor(pattern)
            assertTrue(waveform.timings.isNotEmpty(), "$pattern has no waveform")
        }
    }

    /** S 12.2: the four waveforms are mutually distinct. */
    @Test
    fun `the waveforms are mutually distinct`() {
        val bySignature = requiredPatterns().groupBy { HapticPatterns.waveformFor(it).timings }

        val collisions = bySignature.filterValues { it.size > 1 }.values

        assertTrue(
            collisions.isEmpty(),
            "These patterns share a waveform: $collisions",
        )
    }

    /** S 12.2: the pause/safety cue must not be mistaken for a completion. */
    @Test
    fun `the safety waveform differs from the completion waveform`() {
        assertTrue(
            HapticPatterns.waveformFor(HapticPattern.PAUSE_SAFETY).timings !=
                HapticPatterns.waveformFor(HapticPattern.COMPLETION).timings,
        )
    }

    /** S 12.2: a cue is felt, so its amplitudes must be within the platform range. */
    @Test
    fun `every amplitude is within the platform range`() {
        requiredPatterns().forEach { pattern ->
            HapticPatterns.waveformFor(pattern).amplitudes.forEach { amplitude ->
                assertTrue(
                    amplitude in HapticWaveform.MIN_AMPLITUDE..HapticWaveform.MAX_AMPLITUDE,
                    "$pattern uses an out-of-range amplitude of $amplitude",
                )
            }
        }
    }

    /**
     * S 12.2: a pattern must actually vibrate. A waveform of silent segments is
     * syntactically valid and completely useless as a cue.
     */
    @Test
    fun `every required pattern has at least one felt pulse`() {
        requiredPatterns().forEach { pattern ->
            val amplitudes = HapticPatterns.waveformFor(pattern).amplitudes
            assertTrue(
                amplitudes.any { it >= HapticWaveform.MIN_VIBRATION_AMPLITUDE },
                "$pattern is silent",
            )
        }
    }

    /** S 12.2: a cue is a signal, not an alarm. */
    @Test
    fun `no waveform outlasts a short cue`() {
        requiredPatterns().forEach { pattern ->
            val total = HapticPatterns.waveformFor(pattern).totalMillis
            assertTrue(total in 1..HapticWaveform.MAX_CUE_MILLIS, "$pattern buzzes for ${total}ms")
        }
    }

    /** S 12.2: timings and amplitudes describe the same waveform. */
    @Test
    fun `a waveform has one amplitude per timing`() {
        requiredPatterns().forEach { pattern ->
            val waveform = HapticPatterns.waveformFor(pattern)
            assertEquals(
                waveform.timings.size,
                waveform.amplitudes.size,
                "$pattern has mismatched timings and amplitudes",
            )
        }
    }

    /** S 12.2: a cue the engine did not classify as haptic must not buzz at all. */
    @Test
    fun `an unclassified cue produces no vibration`() {
        val waveform = HapticPatterns.waveformFor(HapticPattern.NONE)

        assertTrue(waveform.timings.isEmpty(), "A cue with no haptic pattern would buzz")
        assertEquals(0, waveform.totalMillis)
    }

    private fun requiredPatterns() = HapticPattern.entries.filter { it != HapticPattern.NONE }
}
