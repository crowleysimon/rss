package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.SpeechState
import com.crowleysimon.rss.reader.SpeechUnavailableReason
import com.crowleysimon.rss.testing.FakeArticleSpeakerFactory
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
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

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderSpeechFlowTest {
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

    private val fakeSpeakers: FakeArticleSpeakerFactory
        get() = speakerFactory as FakeArticleSpeakerFactory

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Speech feed",
                feedUrl = "https://example.com/speech-feed",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = ARTICLE_TITLE,
                    author = null,
                    link = null,
                    publishedAt = 1_000L,
                    feedHtml = "<p>${"Narrated body ".repeat(80)}</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
        }
    }

    @Test
    fun readerSpeechControlsAreDpadOperableAndStopOnCommand() {
        openReader()

        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.text("Stop").requireDisabled()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
        assertTrue(fakeSpeakers.speakers.single().playedTexts.single().startsWith("$ARTICLE_TITLE\n"))

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Paused"), timeoutMillis = 5_000)
        robot.text("Paused").requireDisplayed()

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        // Stopping clamps the selection back to the Read aloud chip.
        robot.await(textMatcher("Read aloud") and selectedMatcher(), timeoutMillis = 5_000)
        robot.text("Read aloud").requireSelected()

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Actions"), timeoutMillis = 5_000)
    }

    @Test
    fun stoppingSpeechClampsSelectionToReadAloudAndRightCannotStopAgain() {
        openReader()

        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.text("Stop").requireSelected()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Stop") and unselectedMatcher(), timeoutMillis = 5_000)

        val speaker = fakeSpeakers.speakers.single()
        assertEquals(1, speaker.stopCalls)
        robot.select(textMatcher("Stop") and disabledMatcher()).requireDisabled()
        robot.text("Read aloud").requireSelected()
        robot.select(textMatcher("Stop") and unselectedMatcher()).requireNotSelected()

        // Right skips the disabled Stop chip, so OK reads aloud again instead of stopping.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
        assertEquals(1, speaker.stopCalls)
        // Had Right parked the hidden selection on Stop, restarting would select it immediately.
        robot.text("Pause").requireSelected()
        robot.select(textMatcher("Stop") and unselectedMatcher()).requireNotSelected()
    }

    @Test
    fun readerSpeechRowShowsSpeechHintsAndRestoresArticleHintsOnDown() {
        openReader()

        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.await(textMatcher("Select"), timeoutMillis = 5_000)
        robot.text("Select").requireDisplayed()
        robot.text("Body").requireDisplayed()
        robot.text("Close").refutePresent()
        robot.text("OK").refutePresent()
        robot.text("Actions").refutePresent()
        robot.text("Call").refutePresent()
        robot.text("Previous").refutePresent()
        robot.text("Next").refutePresent()
        robot.text("Read aloud").requireSelected()

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)
        robot.text("Pause").requireSelected()

        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.text("Stop").requireSelected()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Read aloud") and selectedMatcher(), timeoutMillis = 5_000)
        robot.text("Read aloud").requireSelected()
        assertEquals(1, fakeSpeakers.speakers.single().stopCalls)

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.await(textMatcher("Actions"), timeoutMillis = 5_000)
        robot.text("Actions").requireDisplayed()
        robot.text("Select").refutePresent()
        robot.text("Body").refutePresent()
        robot.text("Close").refutePresent()
        robot.text("Previous").requireDisplayed()
        robot.text("Next").requireDisplayed()
    }

    @Test
    fun readerWithoutReadableBlocksDisablesSpeech() {
        runBlocking {
            repository.upsertArticle(
                repository.getArticle(ARTICLE_ID)!!.copy(feedHtml = "<div></div>${" ".repeat(600)}"),
            )
        }
        openReader()

        robot.root().keyEvents { pressKey(Key.DirectionUp) }

        robot.select(textMatcher("Read aloud") and disabledMatcher()).requireDisabled()
        robot.text("No readable text").requireDisplayed()
        assertTrue(fakeSpeakers.speakers.isEmpty())
    }

    @Test
    fun networkRequiredVoiceShowsOfflineVoiceGuidance() {
        openReader()
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.NETWORK_REQUIRED_VOICE),
        )

        robot.await(textMatcher("Select an offline text-to-speech voice in Android settings, then reopen this article."), timeoutMillis = 5_000)
        robot.select(textMatcher("Read aloud") and disabledMatcher()).requireDisabled()
    }

    @Test
    fun initializingSpeechDisablesControlsAndShowsStatus() {
        openReader()
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(SpeechState.Initializing)

        robot.awaitAny(textMatcher("Preparing speech…") and disabledMatcher(), timeoutMillis = 5_000)
        robot.select(textMatcher("Preparing speech…") and disabledMatcher()).requireDisabled()
        robot.text("Stop").requireDisabled()
    }

    @Test
    fun initializationFailureShowsTextToSpeechSettingsGuidance() {
        openReader()
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 15_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED),
        )

        robot.await(textMatcher("Text-to-speech is unavailable. Check Android text-to-speech settings."), timeoutMillis = 15_000)
        robot.select(textMatcher("Read aloud") and disabledMatcher()).requireDisabled()
    }

    @Test
    fun speechResourcesAreReleasedWhenLeavingTheReader() {
        openReader()
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Speaking…"), timeoutMillis = 5_000)

        robot.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        assertEquals(1, fakeSpeakers.speakers.single().releaseCalls)
    }

    private fun openReader() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private companion object {
        const val ARTICLE_ID = "reader-speech-article"
        const val ARTICLE_TITLE = "Speech article"
    }
}
