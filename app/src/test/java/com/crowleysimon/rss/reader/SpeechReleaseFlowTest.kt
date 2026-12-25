package com.crowleysimon.rss.reader

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.FakeArticleSpeakerFactory
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The other half of the service tier: speech, and the lifecycle that is easy to leak.
 *
 * `ReaderSpeechFlowTest` covers the controls and the engine-failure states. What it cannot
 * see is what happens to the engine when the *user* navigates: the speaker is a
 * per-article resource that has to be released when the reader goes away, and it has to be
 * a different speaker for the next article, or the second article would read the first
 * one's text. Those are the two failures a service harness exists to catch, so they are
 * asserted here on the fake's own call counters rather than inferred from the screen.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SpeechReleaseFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var speakerFactory: ArticleSpeakerFactory

    @Inject
    lateinit var clock: Clock

    private val fakeSpeakers: FakeArticleSpeakerFactory
        get() = speakerFactory as FakeArticleSpeakerFactory

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Speech Feed",
                feedUrl = "https://speech.example/feed",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            // Newest first, so the Right key moves from the first article to the second.
            repository.upsertArticle(
                article("speech-second", feedId, "Second speech article", now - 3_600_000L),
            )
            repository.upsertArticle(
                article("speech-first", feedId, "First speech article", now),
            )
        }
    }

    @Test
    fun eachArticleGetsItsOwnSpeakerReadingItsOwnText() {
        // All filter, not Unread. Neighbour lookup uses the same filter, and opening an
        // article marks it read, so under Unread the article just visited leaves the set
        // and there is nothing to walk to.
        openAllFilter()
        openArticle("First speech article")
        startSpeaking()

        val first = fakeSpeakers.speakers.single()
        assertTrue(
            "the first article's narration must start with its own title",
            first.playedTexts.single().startsWith("First speech article\n"),
        )

        // Down hands focus back to the body: on the speech row Right would move the
        // control selection, not the article. Only the body handles directions as navigation.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        // "First speech article" is the newer of the two, so the older one is to the Left.
        // If the speaker were shared, the first one's text would be replayed here; the
        // factory has to hand out a fresh one.
        robot.await(textMatcher("Previous") and enabledMatcher(), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.awaitNone(textMatcher("Speaking…"), timeoutMillis = 5_000)
        robot.await(textMatcher("Second speech article"), timeoutMillis = 5_000)
        robot.await(textMatcher("Read aloud") and enabledMatcher(), timeoutMillis = 5_000)
        startSpeaking()

        assertEquals(
            "one speaker per article, not one shared engine",
            2,
            fakeSpeakers.speakers.size,
        )
        val second = fakeSpeakers.speakers[1]
        assertTrue(
            "the second article must be narrated from its own text",
            second.playedTexts.single().startsWith("Second speech article\n"),
        )
        assertTrue(
            "the first speaker's text must not have been replayed for the second article",
            second.playedTexts.none { it.contains("First speech article") },
        )
    }

    @Test
    fun walkingAwayMidNarrationReleasesTheEngineAndStopsIt() {
        openAllFilter()
        openArticle("First speech article")
        startSpeaking()
        val speaker = fakeSpeakers.speakers.single()
        assertEquals(0, speaker.releaseCalls)

        goBack()
        // All, not Unread: this test opened the All filter, and the timeline comes back on
        // the filter it was left on.
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)

        // Releasing has to stop the engine too: a released Android TextToSpeech left
        // speaking is the resource leak this assertion exists for.
        assertEquals("the engine must be released when the reader closes", 1, speaker.releaseCalls)
        assertTrue("the engine must be stopped, not just released", speaker.stopCalls >= 1)
    }

    @Test
    fun theStopButtonStopsNarrationAndPutsTheControlsBackToReadAloud() {
        openAllFilter()
        openArticle("First speech article")
        startSpeaking()

        // Right moves the speech row's selection from Read aloud to Stop, and OK presses it.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        val speaker = fakeSpeakers.speakers.single()
        // Stopping clamps the selection back to the Read aloud chip.
        robot.await(textMatcher("Read aloud") and selectedMatcher(), timeoutMillis = 5_000)
        robot.text("Read aloud").requireSelected()
        assertEquals("Stop must reach the engine exactly once", 1, speaker.stopCalls)
        assertEquals(0, speaker.releaseCalls)
        // Stopped, not released: the reader is still open, so the engine is reusable.
        robot.select(textMatcher("Stop") and disabledMatcher()).requireDisabled()

        // And it can start again on the same engine. Left returns the selection to
        // Read aloud; Up is a no-op here because the speech row already has focus.
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
        assertEquals("restarting must reuse the engine, not build a new one", 1, fakeSpeakers.speakers.size)
        assertEquals(2, speaker.playedTexts.size)
    }

    @Test
    fun speechIsUnavailableForAnArticleWithNoReadableText() {
        runBlocking {
            repository.upsertArticle(
                repository.getArticle("speech-first")!!.copy(
                    feedHtml = "<div></div>${" ".repeat(600)}",
                    // No link, so there is nothing to extract and the body stays empty.
                    link = null,
                ),
            )
        }
        openAllFilter()
        openArticle("First speech article")

        // Up from the body reaches the speech row.
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.select(textMatcher("Read aloud") and disabledMatcher()).requireDisabled()
        robot.text("No readable text").requireDisplayed()
        assertTrue("no engine may be created for an unreadable article", fakeSpeakers.speakers.isEmpty())
    }

    // --- helpers -------------------------------------------------------------------

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    /**
     * The timeline's first filter field starts on Unread and cycles to All; the field has
     * focus on arrival, so OK is the whole interaction.
     */
    private fun openAllFilter() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
    }

    private fun openArticle(title: String) {
        val filterBar = textMatcher("State: All", substring = true)
        robot.await(filterBar, timeoutMillis = 5_000)
        robot.await(textMatcher(title), timeoutMillis = 5_000)
        // The timeline autofocuses the filter bar; Down enters the list.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        // The filter bar is gone the moment the reader is up, so its absence is the change.
        robot.awaitNone(filterBar, timeoutMillis = 5_000)
        robot.await(textMatcher(title), timeoutMillis = 5_000)
    }

    /** Focuses the speech row and presses its first control, which is Read aloud. */
    private fun startSpeaking() {
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
    }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = "https://speech.example/$id",
        publishedAt = publishedAt,
        // Long enough that the reader never tries a full-text extraction, which would
        // reach the network and make the speech assertions depend on a fetch.
        feedHtml = "<p>${"Narratable body text. ".repeat(80)}</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )
}
