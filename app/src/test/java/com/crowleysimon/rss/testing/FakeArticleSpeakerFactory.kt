package com.crowleysimon.rss.testing

import com.crowleysimon.rss.reader.ArticleSpeaker
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.SpeechState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeArticleSpeakerFactory : ArticleSpeakerFactory {
    val speakers = mutableListOf<FakeArticleSpeaker>()

    override fun create(): ArticleSpeaker = FakeArticleSpeaker().also(speakers::add)
}

class FakeArticleSpeaker : ArticleSpeaker {
    private val mutableState = MutableStateFlow<SpeechState>(SpeechState.Ready)
    override val state: StateFlow<SpeechState> = mutableState

    val playedTexts = mutableListOf<String>()
    var pauseCalls = 0
    var resumeCalls = 0
    var stopCalls = 0
    var releaseCalls = 0

    fun setState(state: SpeechState) {
        mutableState.value = state
    }

    override fun play(text: String) {
        playedTexts += text
        mutableState.value = SpeechState.Playing
    }

    override fun pause() {
        pauseCalls++
        mutableState.value = SpeechState.Paused
    }

    override fun resume() {
        resumeCalls++
        mutableState.value = SpeechState.Playing
    }

    override fun stop() {
        stopCalls++
        mutableState.value = SpeechState.Ready
    }

    override fun release() {
        stop()
        releaseCalls++
    }
}
