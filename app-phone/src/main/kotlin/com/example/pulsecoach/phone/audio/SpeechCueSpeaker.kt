package com.example.pulsecoach.phone.audio

/**
 * Spec 12.1: phone speech.
 *
 * The speaker owns two decisions: whether speech is possible at all, and what to
 * do when it is not. Both are answered here rather than inside the platform
 * adapter, so "TTS is unavailable" is a state the app can reason about instead
 * of an exception it has to catch.
 */
class SpeechCueSpeaker(
    private val engine: SpeechEngine?,
    /** Spec 12.1: the focus behaviour is configurable; the default is transient duck. */
    var audioFocusPolicy: AudioFocusPolicy = AudioFocusPolicy.DEFAULT,
) {
    var initialization: SpeechInitialization = SpeechInitialization.NotInitialized
        private set

    val isReady: Boolean get() = initialization == SpeechInitialization.Ready

    /**
     * Spec 12.1: "Initialize TTS before workout start and expose
     * unavailable-language errors."
     *
     * Every failure mode returns a value rather than throwing, because a workout
     * must not fail to start over a missing voice.
     */
    fun initialize(languageTag: String): SpeechInitialization {
        initialization =
            when {
                engine == null -> SpeechInitialization.EngineUnavailable("no speech engine on this device")
                !engine.isLanguageAvailable(languageTag) -> SpeechInitialization.LanguageUnavailable(languageTag)
                else -> SpeechInitialization.Ready
            }
        return initialization
    }

    /**
     * Speaks [text] if the speaker is ready. A cue that cannot be spoken is
     * reported, not dropped: [CueDeliveryRouter] uses the reason to fall back to
     * the watch haptic.
     */
    fun speak(text: String): SpeechOutcome {
        val current = engine
        if (!isReady || current == null) return SpeechOutcome.NotSpoken(initialization)
        current.speak(text)
        return SpeechOutcome.Spoken
    }

    fun shutdown() {
        engine?.shutdown()
        initialization = SpeechInitialization.NotInitialized
    }
}

/** Spec 12.1: what happened to a cue on its way to the user. */
data class CueDelivery(
    /** The cue is always shown; speech is an addition, never a replacement. */
    val visual: Boolean,
    /** Spec 12.1: the watch haptic stands in when speech is unavailable. */
    val watchHaptic: Boolean,
    val speech: SpeechOutcome,
)

/**
 * Spec 12.1: "If TTS is unavailable, show the cue and rely on watch haptics."
 *
 * The cue is shown either way — losing the voice must not lose the instruction —
 * and the watch is asked to buzz only when the phone could not speak, so a
 * working speaker does not double up.
 */
object CueDeliveryRouter {
    fun route(
        text: String,
        speaker: SpeechCueSpeaker,
    ): CueDelivery {
        val outcome = speaker.speak(text)
        val spoken = outcome is SpeechOutcome.Spoken
        return CueDelivery(
            visual = true,
            watchHaptic = !spoken,
            speech = outcome,
        )
    }
}
