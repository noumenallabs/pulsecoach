package com.example.pulsecoach.phone.audio

/**
 * Spec 12.1: the platform speech engine, behind a seam.
 *
 * `TextToSpeech` needs a device to do anything, and its readiness is
 * asynchronous. Narrowing it to three operations is what makes "speech is
 * unavailable" a testable state rather than something only a device can reach.
 */
interface SpeechEngine {
    /** Whether the engine can speak [languageTag], e.g. `en-US`. */
    fun isLanguageAvailable(languageTag: String): Boolean

    fun speak(text: String)

    fun shutdown()
}

/** Spec 12.1: why speech is or is not available. */
sealed interface SpeechInitialization {
    /** Speech is available in the requested language. */
    data object Ready : SpeechInitialization

    /** Spec 12.1: an unavailable language is reported, never swallowed. */
    data class LanguageUnavailable(
        val languageTag: String,
    ) : SpeechInitialization

    /** The device has no usable speech engine. */
    data class EngineUnavailable(
        val reason: String,
    ) : SpeechInitialization

    /** [SpeechCueSpeaker.initialize] has not been called yet. */
    data object NotInitialized : SpeechInitialization
}

/** Spec 12.1: the outcome of asking the speaker to say something. */
sealed interface SpeechOutcome {
    data object Spoken : SpeechOutcome

    /**
     * The cue was not spoken. [reason] is carried so the caller can explain the
     * failure instead of the cue simply never arriving.
     */
    data class NotSpoken(
        val reason: SpeechInitialization,
    ) : SpeechOutcome
}
