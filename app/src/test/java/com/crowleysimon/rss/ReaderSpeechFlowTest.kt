package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isNotSelected
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.SpeechState
import com.crowleysimon.rss.reader.SpeechUnavailableReason
import com.crowleysimon.rss.testing.FakeArticleSpeakerFactory
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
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

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderSpeechFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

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

        app.pressKey(Key.DirectionUp)
        app.composeRule.onNodeWithText("Stop").assertIsNotEnabled()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        assertTrue(fakeSpeakers.speakers.single().playedTexts.single().startsWith("$ARTICLE_TITLE\n"))

        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Paused"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Paused").assertIsDisplayed()

        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionRight)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Read aloud") and isSelected(), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Read aloud").assertIsSelected()

        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
    }

    @Test
    fun stoppingSpeechClampsSelectionToReadAloudAndRightCannotStopAgain() {
        openReader()

        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        app.pressKey(Key.DirectionRight)
        app.composeRule.onNodeWithText("Stop").assertIsSelected()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Stop") and isNotSelected(), timeoutMillis = 5_000)

        val speaker = fakeSpeakers.speakers.single()
        assertEquals(1, speaker.stopCalls)
        app.composeRule.onNode(hasText("Stop") and isNotEnabled()).assertIsNotEnabled()
        app.composeRule.onNodeWithText("Read aloud").assertIsSelected()
        app.composeRule.onNode(hasText("Stop") and isNotSelected()).assertIsNotSelected()

        app.pressKey(Key.DirectionRight)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        assertEquals(1, speaker.stopCalls)
        app.composeRule.onNodeWithText("Pause").assertIsSelected()
        app.composeRule.onNode(hasText("Stop") and isNotSelected()).assertIsNotSelected()
    }

    @Test
    fun readerSpeechRowShowsSpeechHintsAndRestoresArticleHintsOnDown() {
        openReader()

        app.pressKey(Key.DirectionUp)
        app.composeRule.waitUntilExactlyOneExists(hasText("Select"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Select").assertIsDisplayed()
        app.composeRule.onNodeWithText("Body").assertIsDisplayed()
        app.composeRule.onNodeWithText("Close").assertDoesNotExist()
        app.composeRule.onNodeWithText("OK").assertDoesNotExist()
        app.composeRule.onNodeWithText("Actions").assertDoesNotExist()
        app.composeRule.onNodeWithText("Call").assertDoesNotExist()
        app.composeRule.onNodeWithText("Previous").assertDoesNotExist()
        app.composeRule.onNodeWithText("Next").assertDoesNotExist()
        app.composeRule.onNodeWithText("Read aloud").assertIsSelected()

        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Pause").assertIsSelected()

        app.pressKey(Key.DirectionRight)
        app.composeRule.onNodeWithText("Stop").assertIsSelected()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Read aloud") and isSelected(), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Read aloud").assertIsSelected()
        assertEquals(1, fakeSpeakers.speakers.single().stopCalls)

        app.pressKey(Key.DirectionDown)
        app.composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Actions").assertIsDisplayed()
        app.composeRule.onNodeWithText("Select").assertDoesNotExist()
        app.composeRule.onNodeWithText("Body").assertDoesNotExist()
        app.composeRule.onNodeWithText("Close").assertDoesNotExist()
        app.composeRule.onNodeWithText("Previous").assertIsDisplayed()
        app.composeRule.onNodeWithText("Next").assertIsDisplayed()
    }

    @Test
    fun readerWithoutReadableBlocksDisablesSpeech() {
        runBlocking {
            repository.upsertArticle(
                repository.getArticle(ARTICLE_ID)!!.copy(feedHtml = "<div></div>${" ".repeat(600)}"),
            )
        }
        openReader()

        app.pressKey(Key.DirectionUp)

        app.composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
        app.composeRule.onNodeWithText("No readable text").assertIsDisplayed()
        assertTrue(fakeSpeakers.speakers.isEmpty())
    }

    @Test
    fun networkRequiredVoiceShowsOfflineVoiceGuidance() {
        openReader()
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.NETWORK_REQUIRED_VOICE),
        )

        app.composeRule.waitUntilExactlyOneExists(
            hasText("Select an offline text-to-speech voice in Android settings, then reopen this article."),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
    }

    @Test
    fun initializingSpeechDisablesControlsAndShowsStatus() {
        openReader()
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(SpeechState.Initializing)

        app.composeRule.waitUntilAtLeastOneExists(
            hasText("Preparing speech…") and isNotEnabled(),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNode(hasText("Preparing speech…") and isNotEnabled()).assertIsNotEnabled()
        app.composeRule.onNodeWithText("Stop").assertIsNotEnabled()
    }

    @Test
    fun initializationFailureShowsTextToSpeechSettingsGuidance() {
        openReader()
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 15_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED),
        )

        app.composeRule.waitUntilExactlyOneExists(
            hasText("Text-to-speech is unavailable. Check Android text-to-speech settings."),
            timeoutMillis = 15_000,
        )
        app.composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
    }

    @Test
    fun speechResourcesAreReleasedWhenLeavingTheReader() {
        openReader()
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        app.goBack()
        app.timeline.awaitHeader()

        assertEquals(1, fakeSpeakers.speakers.single().releaseCalls)
    }

    private fun openReader() {
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.reader.awaitArticle(ARTICLE_TITLE)
    }

    private companion object {
        const val ARTICLE_ID = "reader-speech-article"
        const val ARTICLE_TITLE = "Speech article"
    }
}
