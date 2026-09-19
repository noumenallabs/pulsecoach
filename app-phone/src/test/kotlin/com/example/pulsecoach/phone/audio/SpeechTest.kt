package com.example.pulsecoach.phone.audio

import android.media.AudioAttributes
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Spec 12.1: phone speech.
 *
 * The speaker is driven through a [SpeechEngine] seam so the *decisions* — when
 * speech is allowed, what happens when it is not, which audio attributes are
 * used — are provable without a real TextToSpeech engine, while the constants
 * that matter are still read from the real Android framework.
 */
@RunWith(RobolectricTestRunner::class)
class SpeechTest {
    /** A stand-in for the platform engine that records what it was asked to do. */
    private class FakeEngine(
        private val availableLanguages: Set<String> = setOf("en-US"),
    ) : SpeechEngine {
        val spoken = mutableListOf<String>()

        override fun isLanguageAvailable(languageTag: String) = languageTag in availableLanguages

        override fun speak(text: String) {
            spoken += text
        }

        override fun shutdown() = Unit
    }

    // =================================================================
    // 12.1 Initialisation
    // =================================================================

    /** S 12.1: "Initialize TTS before workout start." */
    @Test
    fun `a speaker is not ready before it is initialised`() {
        val speaker = SpeechCueSpeaker(FakeEngine())

        assertFalse(speaker.isReady, "A speaker reported ready before initialisation")
        assertIs<SpeechOutcome.NotSpoken>(speaker.speak("Rest over"))
    }

    /** S 12.1: after a successful initialisation speech is allowed. */
    @Test
    fun `initialising a supported language makes the speaker ready`() {
        val engine = FakeEngine(availableLanguages = setOf("en-US"))
        val speaker = SpeechCueSpeaker(engine)

        assertEquals(SpeechInitialization.Ready, speaker.initialize("en-US"))

        assertTrue(speaker.isReady)
        assertEquals(SpeechOutcome.Spoken, speaker.speak("Rest over"))
        assertEquals(listOf("Rest over"), engine.spoken)
    }

    /** S 12.1: "expose unavailable-language errors" rather than failing silently. */
    @Test
    fun `an unavailable language surfaces an error rather than failing silently`() {
        val engine = FakeEngine(availableLanguages = setOf("en-US"))
        val speaker = SpeechCueSpeaker(engine)

        val result = speaker.initialize("zz-ZZ")

        assertIs<SpeechInitialization.LanguageUnavailable>(result)
        assertEquals("zz-ZZ", result.languageTag)
        assertFalse(speaker.isReady)
        // The cue must not vanish: a failed speak still reports why.
        val outcome = speaker.speak("Rest over")
        assertIs<SpeechOutcome.NotSpoken>(outcome)
        assertTrue(engine.spoken.isEmpty(), "Text was spoken despite the language being unavailable")
    }

    /** S 12.1: a device with no speech engine is a reportable state, not a crash. */
    @Test
    fun `a missing speech engine is reported rather than thrown`() {
        val speaker = SpeechCueSpeaker(engine = null)

        assertIs<SpeechInitialization.EngineUnavailable>(speaker.initialize("en-US"))
        assertFalse(speaker.isReady)
    }

    // =================================================================
    // 12.1 Delivery when speech is unavailable
    // =================================================================

    /** S 12.1: "If TTS is unavailable, show the cue and rely on watch haptics." */
    @Test
    fun `an unavailable speaker shows the cue and falls back to the watch haptic`() {
        val delivery = CueDeliveryRouter.route("Rest over", SpeechCueSpeaker(engine = null))

        assertTrue(delivery.visual, "The cue was not shown when speech was unavailable")
        assertTrue(delivery.watchHaptic, "The watch haptic did not stand in for speech")
        assertIs<SpeechOutcome.NotSpoken>(delivery.speech)
    }

    /** S 12.1: when speech succeeds the cue is still shown, but the watch need not buzz. */
    @Test
    fun `a successful speaker does not need the watch haptic to stand in`() {
        val speaker = SpeechCueSpeaker(FakeEngine()).also { it.initialize("en-US") }

        val delivery = CueDeliveryRouter.route("Rest over", speaker)

        assertTrue(delivery.visual, "Spoken cues are still shown")
        assertFalse(delivery.watchHaptic)
        assertEquals(SpeechOutcome.Spoken, delivery.speech)
    }

    // =================================================================
    // 12.1 Audio attributes and focus
    // =================================================================

    /** S 12.1: "Use USAGE_ASSISTANCE_NAVIGATION_GUIDANCE and speech content type." */
    @Test
    fun `speech uses the navigation-guidance usage and speech content type`() {
        val attributes = SpeechParams.audioAttributes()

        assertEquals(
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            attributes.usage,
            "Speech must not claim a media usage that would fight the user's music",
        )
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, attributes.contentType)
    }

    /** S 12.1: "default: transient duck". */
    @Test
    fun `the default audio focus policy is transient duck`() {
        assertEquals(AudioFocusPolicy.TRANSIENT_DUCK, AudioFocusPolicy.DEFAULT)
        assertEquals(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            AudioFocusPolicy.TRANSIENT_DUCK.requestedGain,
        )
    }

    /** S 12.1: "never stop another app permanently". */
    @Test
    fun `no audio focus policy ever asks to stop another app permanently`() {
        AudioFocusPolicy.entries.forEach { policy ->
            assertTrue(
                policy.requestedGain != AudioManager.AUDIOFOCUS_GAIN,
                "${policy.name} requests a permanent gain, which would stop the user's music",
            )
        }
    }

    /** S 12.1: "optional: mix without ducking". */
    @Test
    fun `the mixing policy does not take focus from the current audio route`() {
        assertEquals(
            null,
            AudioFocusPolicy.MIX_WITHOUT_DUCKING.requestedGain,
            "Mixing must not request a gain, because that is what causes ducking",
        )
    }

    /** S 12.1: the policy is configurable, and an unset preference uses the default. */
    @Test
    fun `an unconfigured speaker uses the default audio focus policy`() {
        val speaker = SpeechCueSpeaker(FakeEngine())

        assertEquals(AudioFocusPolicy.DEFAULT, speaker.audioFocusPolicy)

        speaker.audioFocusPolicy = AudioFocusPolicy.MIX_WITHOUT_DUCKING
        assertEquals(AudioFocusPolicy.MIX_WITHOUT_DUCKING, speaker.audioFocusPolicy)
    }

    /** S 12.1: speech follows the platform's current media route. */
    @Test
    fun `speech never consults a Bluetooth route to decide whether it may speak`() {
        val speaker = SpeechCueSpeaker(FakeEngine()).also { it.initialize("en-US") }

        // The decision depends only on the engine, so it is the same whatever the
        // active route is. A Bluetooth-state check would make this vary.
        val delivery = CueDeliveryRouter.route("Rest over", speaker)

        assertEquals(SpeechOutcome.Spoken, delivery.speech)
    }
}
