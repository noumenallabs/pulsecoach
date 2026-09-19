package com.example.pulsecoach.wear.haptics

/**
 * Spec 12.2: a haptic cue as a waveform.
 *
 * A waveform is a list of alternating off/on segments: `timings[i]` is how long
 * segment `i` lasts and `amplitudes[i]` is its strength, where `0` means "off".
 * This is the shape `VibrationEffect.createWaveform` expects, kept as a plain
 * data class so the patterns can be asserted without a device.
 */
data class HapticWaveform(
    val timings: List<Long>,
    val amplitudes: List<Int>,
) {
    /** Total on-and-off duration, in milliseconds. */
    val totalMillis: Long get() = timings.sum()

    companion object {
        /**
         * `VibrationEffect` amplitudes run from 0 to 255. Zero is a *silent*
         * segment, which is how a waveform expresses a pause between pulses, so
         * it is part of the valid range rather than an error.
         */
        const val MIN_AMPLITUDE: Int = 0
        const val MAX_AMPLITUDE: Int = 255

        /** The weakest amplitude that is actually felt. */
        const val MIN_VIBRATION_AMPLITUDE: Int = 1

        /**
         * Spec 12.2: a cue is a signal, not an alarm. Anything longer than this
         * would be felt as a nuisance rather than an instruction.
         */
        const val MAX_CUE_MILLIS: Long = 2_000

        /** A pattern that does not vibrate. */
        val NONE = HapticWaveform(emptyList(), emptyList())
    }
}

/**
 * Spec 12.2: the waveforms for the four required cues.
 *
 * The engine already classifies a cue into a [com.example.pulsecoach.coremodel.HapticPattern];
 * this turns that classification into something the watch can play. The patterns
 * are deliberately different in *rhythm*, not only in length, because a user
 * mid-set is distinguishing them by feel.
 */
object HapticPatterns {
    fun waveformFor(pattern: com.example.pulsecoach.coremodel.HapticPattern): HapticWaveform =
        when (pattern) {
            // Two firm taps: "go".
            com.example.pulsecoach.coremodel.HapticPattern.WORK_START -> {
                HapticWaveform(
                    timings = listOf(0L, 60L, 80L, 60L),
                    amplitudes = listOf(0, 200, 0, 200),
                )
            }

            // One longer, softer pulse: "rest".
            com.example.pulsecoach.coremodel.HapticPattern.REST_START -> {
                HapticWaveform(
                    timings = listOf(0L, 300L),
                    amplitudes = listOf(0, 160),
                )
            }

            // Three urgent taps: unmistakable, because it interrupts a set.
            com.example.pulsecoach.coremodel.HapticPattern.PAUSE_SAFETY -> {
                HapticWaveform(
                    timings = listOf(0L, 80L, 60L, 80L, 60L, 80L),
                    amplitudes = listOf(0, 255, 0, 255, 0, 255),
                )
            }

            // A rising-then-settling pair: "finished".
            com.example.pulsecoach.coremodel.HapticPattern.COMPLETION -> {
                HapticWaveform(
                    timings = listOf(0L, 120L, 90L, 120L, 90L, 300L),
                    amplitudes = listOf(0, 220, 0, 220, 0, 220),
                )
            }

            // The engine did not ask for haptics.
            com.example.pulsecoach.coremodel.HapticPattern.NONE -> {
                HapticWaveform.NONE
            }
        }
}
