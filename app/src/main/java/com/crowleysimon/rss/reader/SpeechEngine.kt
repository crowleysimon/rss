package com.crowleysimon.rss.reader

interface SpeechEngine {
    fun speak(text: String, utteranceId: String)
    fun stop()
    fun shutdown()
}

interface SpeechEngineListener {
    fun onInitialized(networkRequired: Boolean)
    fun onInitializationFailed()
    fun onRange(utteranceId: String, start: Int, end: Int)
    fun onDone(utteranceId: String)
    fun onError(utteranceId: String)

    /**
     * Another app took the audio: focus is gone while it speaks or plays.
     *
     * Reported to the speaker rather than handled inside the engine, because pausing and
     * resuming is the speaker's state machine's job -- it knows which chunk it was on and
     * how far into it, and the engine knows neither.
     */
    fun onFocusLost(canResume: Boolean)
}

fun interface SpeechEngineFactory {
    fun create(listener: SpeechEngineListener): SpeechEngine
}

/**
 * Audio focus, behind an interface so the speech path can be tested without an audio
 * stack.
 *
 * Read-aloud is a short, transient use of the speaker: the user is listening to something
 * else, and the article should be audible without silencing what they chose to play.
 * That is `TRANSIENT_MAY_DUCK` -- take focus, let the other app keep going quietly, give
 * it back when finished. Holding permanent focus instead would stop the user's music for
 * the length of an article.
 */
interface SpeechAudioFocus {
    /** True when focus was granted, so speech may start. */
    fun request(): Boolean

    /** Gives focus back. Safe to call when focus was never taken. */
    fun abandon()

    /**
     * [onLost] is called when another app takes focus away, with whether playback may
     * resume afterwards: a transient loss (a navigation prompt) is worth resuming, a
     * permanent one is not.
     */
    fun setOnLost(onLost: (canResume: Boolean) -> Unit)
}

fun interface SpeechAudioFocusFactory {
    fun create(): SpeechAudioFocus
}
