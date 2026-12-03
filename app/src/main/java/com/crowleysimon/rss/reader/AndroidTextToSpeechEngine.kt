package com.crowleysimon.rss.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AndroidTextToSpeechEngineFactory @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFocusFactory: SpeechAudioFocusFactory,
) : SpeechEngineFactory {
    override fun create(listener: SpeechEngineListener): SpeechEngine =
        AndroidTextToSpeechEngine(context, listener, audioFocusFactory.create())
}

/**
 * Internal rather than private so the focus behaviour can be tested without an audio
 * stack: the platform's [TextToSpeech] init callback is not something a test can drive,
 * but the focus calls around it are.
 */
internal class AndroidTextToSpeechEngine(
    context: Context,
    private val listener: SpeechEngineListener,
    private val audioFocus: SpeechAudioFocus,
) : SpeechEngine {
    private val textToSpeech: TextToSpeech
    private var shutdown = false

    init {
        // Registered before the engine exists, so a focus loss during initialisation is
        // not dropped on the floor.
        audioFocus.setOnLost { canResume -> listener.onFocusLost(canResume) }
        textToSpeech = TextToSpeech(context) { status ->
            if (shutdown) return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                listener.onInitializationFailed()
                return@TextToSpeech
            }
            textToSpeech.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) = Unit

                    override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
                        listener.onRange(utteranceId, start, end)
                    }


                    override fun onDone(utteranceId: String) {
                        // Focus goes back as soon as this utterance ends, so whatever the
                        // user was listening to is audible again for the gap between
                        // chunks. The speaker re-takes it for the next one.
                        audioFocus.abandon()
                        listener.onDone(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String) {
                        audioFocus.abandon()
                        listener.onError(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String, errorCode: Int) {
                        audioFocus.abandon()
                        listener.onError(utteranceId)
                    }
                },
            )
            val networkRequired = runCatching {
                textToSpeech.voice?.isNetworkConnectionRequired != false
            }.getOrDefault(true)
            listener.onInitialized(networkRequired)
        }
    }

    override fun speak(text: String, utteranceId: String) {
        if (shutdown) return
        // Without focus the article would be spoken over the user's music at full volume,
        // which is the defect this exists to fix. Refused rather than queued, because
        // speech the user cannot hear is worse than a clear failure.
        if (!audioFocus.request()) {
            listener.onError(utteranceId)
            return
        }
        if (textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) {
            // The engine refused, so nothing is playing and focus must not be held.
            audioFocus.abandon()
            listener.onError(utteranceId)
        }
    }

    override fun stop() {
        if (shutdown) return
        textToSpeech.stop()
        audioFocus.abandon()
    }

    override fun shutdown() {
        if (shutdown) return
        shutdown = true
        textToSpeech.stop()
        textToSpeech.shutdown()
        audioFocus.abandon()
    }
}
