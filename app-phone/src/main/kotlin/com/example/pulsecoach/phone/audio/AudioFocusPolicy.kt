package com.example.pulsecoach.phone.audio

import android.media.AudioAttributes

/**
 * Spec 12.1: the audio attributes speech is spoken with.
 *
 * `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` tells the platform this is a transient
 * spoken instruction, so it is mixed against the user's music the way a
 * navigation prompt is, rather than being treated as media in its own right.
 */
object SpeechParams {
    /** Spec 12.1: "Use `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` and speech content type." */
    fun audioAttributes(): AudioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
}

/**
 * Spec 12.1: how the app asks for audio focus.
 *
 * `requestedGain` is `null` for [MIX_WITHOUT_DUCKING] because *not* requesting a
 * gain is what "mix without ducking" means: the app plays alongside whatever is
 * already running instead of asking it to duck. Neither policy can stop another
 * app permanently, because neither ever requests `AUDIOFOCUS_GAIN`.
 */
enum class AudioFocusPolicy(
    val requestedGain: Int?,
) {
    /** Spec 12.1 default: "transient duck". */
    TRANSIENT_DUCK(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK),

    /** Spec 12.1 optional: "mix without ducking". */
    MIX_WITHOUT_DUCKING(null),
    ;

    companion object {
        val DEFAULT: AudioFocusPolicy = TRANSIENT_DUCK
    }
}
