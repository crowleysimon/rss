package com.crowleysimon.rss.reader

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        // "First speech article" is the newer of the two, so the older one is to the Left.
        // If the speaker were shared, the first one's text would be replayed here; the
        // factory has to hand out a fresh one.
        composeRule.waitUntilExactlyOneExists(hasText("Previous") and isEnabled(), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilDoesNotExist(hasText("Speaking…"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Second speech article"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud") and isEnabled(), timeoutMillis = 5_000)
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
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)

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
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        val speaker = fakeSpeakers.speakers.single()
        // Stopping clamps the selection back to the Read aloud chip.
        composeRule.waitUntilExactlyOneExists(
            hasText("Read aloud") and isSelected(),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("Read aloud").assertIsSelected()
        assertEquals("Stop must reach the engine exactly once", 1, speaker.stopCalls)
        assertEquals(0, speaker.releaseCalls)
        // Stopped, not released: the reader is still open, so the engine is reusable.
        composeRule.onNode(hasText("Stop") and isNotEnabled()).assertIsNotEnabled()

        // And it can start again on the same engine. Left returns the selection to
        // Read aloud; Up is a no-op here because the speech row already has focus.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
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
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
        composeRule.onNodeWithText("No readable text").assertIsDisplayed()
        assertTrue("no engine may be created for an unreadable article", fakeSpeakers.speakers.isEmpty())
    }

    // --- helpers -------------------------------------------------------------------

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    /**
     * The timeline's first filter field starts on Unread and cycles to All; the field has
     * focus on arrival, so OK is the whole interaction.
     */
    private fun openAllFilter() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
    }

    private fun openArticle(title: String) {
        val filterBar = hasText("State: All", substring = true)
        composeRule.waitUntilExactlyOneExists(filterBar, timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 5_000)
        // The timeline autofocuses the filter bar; Down enters the list.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // The filter bar is gone the moment the reader is up, so its absence is the change.
        composeRule.waitUntilDoesNotExist(filterBar, timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 5_000)
    }

    /** Focuses the speech row and presses its first control, which is Read aloud. */
    private fun startSpeaking() {
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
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
