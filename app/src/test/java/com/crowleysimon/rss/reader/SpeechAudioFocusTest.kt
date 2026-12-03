package com.crowleysimon.rss.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Audio focus around read-aloud.
 *
 * The reader speaks a whole article, which can be minutes, while the user is very likely
 * already listening to something. Without a focus request the article is spoken over the
 * top of it at full volume -- the user hears two things at once and has no way to stop
 * the article, because the hardware keys are read-aloud's own. That is the defect.
 *
 * The engine owns the focus because it knows when an utterance starts and ends. The
 * *speaker* owns what a loss means, because it knows which chunk it was on and how far
 * into it -- so a transient loss is a pause that resumes where it left off, and a
 * permanent one is a stop.
 *
 * The focus object is faked rather than driven through the platform, so both halves are
 * testable without an audio stack; `AndroidSpeechAudioFocus` is a thin translation of
 * these calls to `AudioManager`.
 */
@RunWith(RobolectricTestRunner::class)
class SpeechAudioFocusTest {
    private class RecordingListener : SpeechEngineListener {
        val spoken = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val focusLosses = mutableListOf<Boolean>()
        var initialized: Boolean? = null
        override fun onInitialized(networkRequired: Boolean) {
            initialized = networkRequired
        }

        override fun onInitializationFailed() = Unit

        override fun onRange(utteranceId: String, start: Int, end: Int) = Unit

        override fun onDone(utteranceId: String) = Unit

        override fun onError(utteranceId: String) {
            errors += utteranceId
        }

        override fun onFocusLost(canResume: Boolean) {
            focusLosses += canResume
        }
    }

    private class FakeFocus : SpeechAudioFocus {
        var requests = 0
        var abandons = 0
        var granted = true
        private var onLost: (Boolean) -> Unit = {}

        override fun request(): Boolean {
            requests++
            return granted
        }

        override fun abandon() {
            abandons++
        }

        override fun setOnLost(onLost: (canResume: Boolean) -> Unit) {
            this.onLost = onLost
        }

        fun lose(canResume: Boolean) = onLost(canResume)
    }

    private fun engine(focus: FakeFocus = FakeFocus()): Pair<AndroidTextToSpeechEngine, RecordingListener> {
        val listener = RecordingListener()
        val engine = AndroidTextToSpeechEngine(
            context = ApplicationProvider.getApplicationContext<Context>(),
            listener = listener,
            audioFocus = focus,
        )
        return engine to listener
    }

    @Test
    fun `speaking takes focus so the article does not talk over what is playing`() {
        val focus = FakeFocus()
        val (engine, _) = engine(focus)

        engine.speak("article body", "u1")

        assertEquals(
            "speech must take audio focus before it starts, or it plays over the user's audio",
            1,
            focus.requests,
        )
    }

    @Test
    fun `speech that cannot take focus fails rather than playing unheard`() {
        val focus = FakeFocus().apply { granted = false }
        val (engine, listener) = engine(focus)

        engine.speak("article body", "u1")

        // Speech the user cannot hear is worse than a clear failure, so the utterance is
        // refused and the speaker is told, rather than queued silently.
        assertEquals(listOf("u1"), listener.errors)
    }

    @Test
    fun `focus is given back when speech stops`() {
        val focus = FakeFocus()
        val (engine, _) = engine(focus)

        engine.speak("article body", "u1")
        engine.stop()

        assertEquals("stopping must hand focus back so the user's audio resumes", 1, focus.abandons)
    }

    @Test
    fun `focus is given back on shutdown so it is not held after the screen closes`() {
        val focus = FakeFocus()
        val (engine, _) = engine(focus)

        engine.speak("article body", "u1")
        engine.shutdown()

        assertEquals(1, focus.abandons)
    }

    @Test
    fun `a loss of focus reaches the speaker with whether it may resume`() {
        val focus = FakeFocus()
        val (engine, listener) = engine(focus)

        focus.lose(canResume = true)
        focus.lose(canResume = false)

        // The engine does not decide what a loss means: the speaker holds the chunk and
        // the offset, so the distinction has to survive the hop.
        assertEquals(listOf(true, false), listener.focusLosses)
    }

    @Test
    fun `the speaker pauses on a transient focus loss and resumes where it stopped`() {
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)
        val source = "Start of the story continues."
        speaker.play(source)
        val first = factory.engine.spoken.single()
        factory.listener.onRange(first.second, start = 6, end = 11)

        factory.listener.onFocusLost(canResume = true)
        assertEquals("a transient loss is a pause, not a stop", SpeechState.Paused, speaker.state.value)

        speaker.resume()
        assertEquals(source.substring(6), factory.engine.spoken.last().first)
    }

    @Test
    fun `the speaker stops on a permanent focus loss rather than talking over the user`() {
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)
        speaker.play("Article body")

        factory.listener.onFocusLost(canResume = false)

        // Resuming into a user's ear unbidden is the same defect as talking over them in
        // the first place, so a permanent loss ends playback outright.
        assertEquals(SpeechState.Ready, speaker.state.value)
    }

    @Test
    fun `a focus loss while nothing is playing does not start anything`() {
        val (speaker, factory) = speaker()
        factory.listener.onInitialized(networkRequired = false)

        factory.listener.onFocusLost(canResume = true)
        factory.listener.onFocusLost(canResume = false)

        assertTrue(factory.engine.spoken.isEmpty())
        assertFalse(speaker.state.value is SpeechState.Playing)
    }

    // --- helpers -------------------------------------------------------------------

    /** A named type, not an anonymous object: the tests reach its members directly. */
    private class FakeEngine : SpeechEngine {
        val spoken = mutableListOf<Pair<String, String>>()
        var stopCalls = 0

        override fun speak(text: String, utteranceId: String) {
            spoken += text to utteranceId
        }

        override fun stop() {
            stopCalls++
        }

        override fun shutdown() = Unit
    }

    private class FakeFactory : SpeechEngineFactory {
        val engine = FakeEngine()
        lateinit var listener: SpeechEngineListener

        override fun create(listener: SpeechEngineListener): SpeechEngine {
            this.listener = listener
            return engine
        }
    }

    private fun speaker(maxLength: Int = 3_000): Pair<AndroidArticleSpeaker, FakeFactory> {
        val factory = FakeFactory()
        return AndroidArticleSpeaker(factory, maxLength) to factory
    }
}
