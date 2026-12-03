package com.crowleysimon.rss.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AndroidArticleSpeakerTest {
    private class Spoken(val text: String, val utteranceId: String)

    private class FakeSpeechEngine : SpeechEngine {
        val spoken = mutableListOf<Spoken>()
        var stopCalls = 0
        var shutdownCalls = 0

        override fun speak(text: String, utteranceId: String) {
            spoken += Spoken(text, utteranceId)
        }

        override fun stop() {
            stopCalls++
        }

        override fun shutdown() {
            shutdownCalls++
        }
    }

    private class FakeSpeechEngineFactory : SpeechEngineFactory {
        val engine = FakeSpeechEngine()
        lateinit var listener: SpeechEngineListener

        override fun create(listener: SpeechEngineListener): SpeechEngine {
            this.listener = listener
            return engine
        }
    }

    private fun speaker(maxLength: Int = 3_000): Pair<AndroidArticleSpeaker, FakeSpeechEngineFactory> {
        val factory = FakeSpeechEngineFactory()
        return AndroidArticleSpeaker(factory, maxLength) to factory
    }

    @Test
    fun `initialization accepts only the selected offline voice`() {
        val (speaker, factory) = speaker()
        assertEquals(SpeechState.Initializing, speaker.state.value)

        factory.listener.onInitialized(networkRequired = false)

        assertEquals(SpeechState.Ready, speaker.state.value)
    }

    @Test
    fun `engine initialization failure reports unavailable`() {
        val (speaker, factory) = speaker()

        factory.listener.onInitializationFailed()
        speaker.play("article body")

        assertEquals(
            SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED),
            speaker.state.value,
        )
        assertTrue(factory.engine.spoken.isEmpty())
    }

    @Test
    fun `play requested while initializing starts after the offline voice is ready`() {
        val source = "Article body"
        val (speaker, factory) = speaker()

        speaker.play(source)
        assertTrue(factory.engine.spoken.isEmpty())
        factory.listener.onInitialized(networkRequired = false)

        assertEquals(source, factory.engine.spoken.single().text)
        assertEquals(SpeechState.Playing, speaker.state.value)
    }

    @Test
    fun `network required selected voice disables speech without fallback`() {
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = true)

        assertEquals(
            SpeechState.Unavailable(SpeechUnavailableReason.NETWORK_REQUIRED_VOICE),
            speaker.state.value,
        )
        speaker.play("article body")

        assertTrue(factory.engine.spoken.isEmpty())
    }

    @Test
    fun `speech emits chunks in order after each utterance completes`() {
        val (speaker, factory) = speaker(maxLength = 10)
        factory.listener.onInitialized(networkRequired = false)

        speaker.play("First. Second.")
        val first = factory.engine.spoken.single()
        factory.listener.onDone(first.utteranceId)

        assertEquals("First. ", first.text)
        assertEquals("Second.", factory.engine.spoken[1].text)
        factory.listener.onDone(factory.engine.spoken[1].utteranceId)
        assertEquals(SpeechState.Ready, speaker.state.value)
    }

    @Test
    fun `pause and resume continue from the latest reported range`() {
        val source = "Start of the story continues."
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)
        speaker.play(source)
        val first = factory.engine.spoken.single()
        factory.listener.onRange(first.utteranceId, start = 6, end = 11)

        speaker.pause()
        assertEquals(SpeechState.Paused, speaker.state.value)
        speaker.resume()

        assertEquals(source.substring(6), factory.engine.spoken.last().text)
        assertEquals(SpeechState.Playing, speaker.state.value)
    }

    @Test
    fun `pause without range callbacks resumes at the current paragraph boundary`() {
        val source = "First paragraph.\n\nSecond paragraph."
        val (speaker, factory) = speaker(maxLength = 20)
        factory.listener.onInitialized(networkRequired = false)
        speaker.play(source)
        factory.listener.onDone(factory.engine.spoken[0].utteranceId)

        speaker.pause()
        speaker.resume()

        assertEquals("Second paragraph.", factory.engine.spoken.last().text)
    }

    @Test
    fun `stop resets the resume position and releases the engine`() {
        val source = "The article text."
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)
        speaker.play(source)
        speaker.pause()
        speaker.stop()
        speaker.play(source)

        assertEquals(source, factory.engine.spoken.last().text)
        speaker.release()
        assertTrue(factory.engine.stopCalls >= 2)
        assertEquals(1, factory.engine.shutdownCalls)
    }

    @Test
    fun `stale completion and error callbacks are ignored`() {
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)
        speaker.play("First. Second.")
        val oldId = factory.engine.spoken.single().utteranceId
        speaker.pause()
        speaker.resume()
        val currentId = factory.engine.spoken.last().utteranceId

        factory.listener.onDone(oldId)
        factory.listener.onError(oldId)

        assertEquals(SpeechState.Playing, speaker.state.value)
        assertFalse(currentId == oldId)
        factory.listener.onError(currentId)
        assertEquals(
            SpeechState.Unavailable(SpeechUnavailableReason.SPEECH_FAILED),
            speaker.state.value,
        )
    }
}
