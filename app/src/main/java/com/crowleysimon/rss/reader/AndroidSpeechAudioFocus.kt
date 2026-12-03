package com.crowleysimon.rss.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [SpeechAudioFocus] over the platform [AudioManager].
 *
 * `TRANSIENT_MAY_DUCK` rather than a permanent or plain transient request: the user is
 * reading an article while something else plays, and read-aloud should be audible over it
 * without stopping it. A permanent request would silence their music for the length of
 * the article, and a plain transient one asks for the same silence for a shorter time
 * without saying whether the other app may keep playing quietly.
 *
 * `AudioFocusRequest` is the API 26+ form; the deprecated `requestAudioFocus` call is the
 * fallback below that, because the app supports older keycap phones.
 */
class AndroidSpeechAudioFocusFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) : SpeechAudioFocusFactory {
    override fun create(): SpeechAudioFocus = AndroidSpeechAudioFocus(context)
}

private class AndroidSpeechAudioFocus(context: Context) : SpeechAudioFocus {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var request: AudioFocusRequest? = null
    private var onLost: (Boolean) -> Unit = {}

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            // Something else is speaking. The article is worth resuming afterwards.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> onLost(true)

            // Focus is gone for good -- headphones unplugged, another app took it. Anything
            // already being read is not resumed, because the user has moved on.
            AudioManager.AUDIOFOCUS_LOSS -> onLost(false)
        }
    }

    override fun request(): Boolean {
        if (request == null) {
            val built = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener(listener)
                .build()
            request = built
            return audioManager.requestAudioFocus(built) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        // Already held: re-requesting would restart the duck ramp on whatever is playing.
        return true
    }

    override fun abandon() {
        request?.let { audioManager.abandonAudioFocusRequest(it) }
        request = null
    }

    override fun setOnLost(onLost: (canResume: Boolean) -> Unit) {
        this.onLost = onLost
    }
}
