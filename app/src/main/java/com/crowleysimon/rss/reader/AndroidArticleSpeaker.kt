package com.crowleysimon.rss.reader

import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidArticleSpeakerFactory @Inject constructor(
    private val engineFactory: SpeechEngineFactory,
) : ArticleSpeakerFactory {
    override fun create(): ArticleSpeaker = AndroidArticleSpeaker(engineFactory)
}

internal class AndroidArticleSpeaker(
    engineFactory: SpeechEngineFactory,
    private val maxUtteranceLength: Int = MAX_UTTERANCE_LENGTH,
) : ArticleSpeaker {
    init {
        require(maxUtteranceLength > 0) { "maxUtteranceLength must be positive" }
    }

    private val mutableState = MutableStateFlow<SpeechState>(SpeechState.Initializing)
    override val state: StateFlow<SpeechState> = mutableState.asStateFlow()

    private var released = false
    private var sourceText = ""
    private var chunks: List<SpeechChunk> = emptyList()
    private var pendingPlay = false
    private var currentChunkIndex = 0
    private var activeUtteranceId: String? = null
    private var activeStartOffset = 0
    private var reportedOffset: Int? = null
    private var resumeOffset = 0
    private var nextUtteranceId = 0L
    private val engine: SpeechEngine

    init {
        engine = engineFactory.create(
            object : SpeechEngineListener {
                override fun onInitialized(networkRequired: Boolean) {
                    if (released) return
                    if (networkRequired) {
                        pendingPlay = false
                        clearPlayback()
                        mutableState.value =
                            SpeechState.Unavailable(SpeechUnavailableReason.NETWORK_REQUIRED_VOICE)
                        return
                    }
                    mutableState.value = SpeechState.Ready
                    if (pendingPlay) {
                        pendingPlay = false
                        speakChunk(0, 0)
                    }
                }

                override fun onInitializationFailed() {
                    if (!released) {
                        pendingPlay = false
                        clearPlayback()
                        mutableState.value = SpeechState.Unavailable(
                            SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED,
                        )
                    }
                }

                override fun onRange(utteranceId: String, start: Int, end: Int) {
                    if (released || utteranceId != activeUtteranceId) return
                    reportedOffset = (activeStartOffset + start).coerceIn(0, sourceText.length)
                }

                override fun onDone(utteranceId: String) {
                    if (released || utteranceId != activeUtteranceId) return
                    activeUtteranceId = null
                    val nextIndex = currentChunkIndex + 1
                    if (nextIndex < chunks.size) {
                        speakChunk(nextIndex, chunks[nextIndex].startOffset)
                    } else {
                        clearPlayback()
                        mutableState.value = SpeechState.Ready
                    }
                }

                override fun onError(utteranceId: String) {
                    if (released || utteranceId != activeUtteranceId) return
                    activeUtteranceId = null
                    engine.stop()
                    clearPlayback()
                    mutableState.value = SpeechState.Unavailable(SpeechUnavailableReason.SPEECH_FAILED)
                }

                /**
                 * Another app took the audio. The chunk and the offset are already
                 * recorded, so a transient loss is just [pause] -- the article resumes
                 * from the word it was on once focus comes back. A permanent loss is
                 * [stop]: the user has moved on, and resuming into their ear unbidden
                 * is the same defect as talking over them in the first place.
                 */
                override fun onFocusLost(canResume: Boolean) {
                    if (released) return
                    if (canResume) pause() else stop()
                }
            },
        )
    }

    override fun play(text: String) {
        if (released || text.isBlank()) return
        if (mutableState.value != SpeechState.Ready && mutableState.value != SpeechState.Initializing) return
        sourceText = text
        chunks = speechChunks(text, maxUtteranceLength)
        resumeOffset = 0
        if (chunks.isEmpty()) return
        if (mutableState.value == SpeechState.Initializing) {
            pendingPlay = true
            return
        }
        speakChunk(0, 0)
    }

    override fun pause() {
        if (released || mutableState.value != SpeechState.Playing) return
        val currentChunk = chunks.getOrNull(currentChunkIndex) ?: return
        resumeOffset = reportedOffset ?: paragraphStartAt(sourceText, currentChunk.startOffset)
        activeUtteranceId = null
        engine.stop()
        mutableState.value = SpeechState.Paused
    }

    override fun resume() {
        if (released || mutableState.value != SpeechState.Paused) return
        if (resumeOffset >= sourceText.length) {
            clearPlayback()
            mutableState.value = SpeechState.Ready
            return
        }
        val chunkIndex = chunks.indexOfLast { it.startOffset <= resumeOffset }.coerceAtLeast(0)
        speakChunk(chunkIndex, resumeOffset)
    }

    override fun stop() {
        if (released) return
        val previousState = mutableState.value
        activeUtteranceId = null
        engine.stop()
        clearPlayback()
        if (previousState !is SpeechState.Unavailable && previousState != SpeechState.Initializing) {
            mutableState.value = SpeechState.Ready
        }
    }

    override fun release() {
        if (released) return
        released = true
        activeUtteranceId = null
        engine.stop()
        engine.shutdown()
        clearPlayback()
    }

    private fun speakChunk(index: Int, offset: Int) {
        val chunk = chunks.getOrNull(index) ?: run {
            clearPlayback()
            mutableState.value = SpeechState.Ready
            return
        }
        val chunkEnd = chunk.startOffset + chunk.text.length
        val start = offset.coerceIn(chunk.startOffset, chunkEnd)
        if (start >= sourceText.length) {
            clearPlayback()
            mutableState.value = SpeechState.Ready
            return
        }

        currentChunkIndex = index
        activeStartOffset = start
        reportedOffset = null
        resumeOffset = start
        val utteranceId = "article-speech-${nextUtteranceId++}"
        activeUtteranceId = utteranceId
        mutableState.value = SpeechState.Playing
        engine.speak(sourceText.substring(start, chunkEnd), utteranceId)
    }

    private fun paragraphStartAt(text: String, offset: Int): Int {
        val boundary = text.lastIndexOf("\n\n", offset.coerceIn(0, text.length))
        return if (boundary < 0) 0 else boundary + 2
    }

    private fun clearPlayback() {
        sourceText = ""
        chunks = emptyList()
        currentChunkIndex = 0
        activeStartOffset = 0
        reportedOffset = null
        resumeOffset = 0
        pendingPlay = false
    }

    private companion object {
        const val MAX_UTTERANCE_LENGTH = 3_000
    }
}
