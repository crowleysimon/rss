package com.crowleysimon.rss.reader

import kotlinx.coroutines.flow.StateFlow

enum class SpeechUnavailableReason {
    NETWORK_REQUIRED_VOICE,
    ENGINE_INITIALIZATION_FAILED,
    SPEECH_FAILED,
}

sealed interface SpeechState {
    data object Initializing : SpeechState
    data object Ready : SpeechState
    data object Playing : SpeechState
    data object Paused : SpeechState
    data class Unavailable(val reason: SpeechUnavailableReason) : SpeechState
}

interface ArticleSpeaker {
    val state: StateFlow<SpeechState>

    fun play(text: String)
    fun pause()
    fun resume()
    fun stop()
    fun release()
}

fun interface ArticleSpeakerFactory {
    fun create(): ArticleSpeaker
}
