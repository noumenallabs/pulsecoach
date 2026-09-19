package com.example.pulsecoach.phone.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Spec 12.1: the real `TextToSpeech` binding behind [SpeechEngine].
 *
 * Everything interesting about speech — when it is allowed, what happens when it
 * is not — lives in [SpeechCueSpeaker]. This class only translates between that
 * and the platform, which is why it holds no branching worth testing.
 */
class AndroidSpeechEngine(
    context: Context,
) : SpeechEngine {
    private val initialized = CountDownLatch(1)
    private val succeeded = AtomicBoolean(false)
    private var locale: Locale = Locale.US

    private val tts: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            succeeded.set(status == TextToSpeech.SUCCESS)
            initialized.countDown()
        }

    init {
        // Spec 12.1: speech uses the navigation-guidance usage and speech
        // content type, so the platform mixes it against media rather than
        // treating it as media.
        tts.setAudioAttributes(SpeechParams.audioAttributes())
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) = Unit

                @Deprecated("Superseded by onError(String, Int)", ReplaceWith(""))
                override fun onError(utteranceId: String?) = Unit
            },
        )
    }

    override fun isLanguageAvailable(languageTag: String): Boolean {
        // The engine reports readiness asynchronously; wait briefly rather than
        // declaring a working device mute.
        initialized.await(INITIALIZATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!succeeded.get()) return false
        val candidate = Locale.forLanguageTag(languageTag)
        if (candidate.language.isEmpty()) return false
        return tts.isLanguageAvailable(candidate) >= TextToSpeech.LANG_AVAILABLE
    }

    override fun speak(text: String) {
        tts.setLanguage(locale)
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, text.hashCode().toString())
    }

    override fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    private companion object {
        const val INITIALIZATION_TIMEOUT_SECONDS = 5L
    }
}
