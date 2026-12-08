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
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithText("Stop").assertIsNotEnabled()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        assertTrue(fakeSpeakers.speakers.single().playedTexts.single().startsWith("$ARTICLE_TITLE\n"))

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Paused"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Paused").assertIsDisplayed()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // Stopping clamps the selection back to the Read aloud chip.
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud") and isSelected(), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Read aloud").assertIsSelected()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
    }

    @Test
    fun stoppingSpeechClampsSelectionToReadAloudAndRightCannotStopAgain() {
        openReader()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithText("Stop").assertIsSelected()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Stop") and isNotSelected(), timeoutMillis = 5_000)

        val speaker = fakeSpeakers.speakers.single()
        assertEquals(1, speaker.stopCalls)
        composeRule.onNode(hasText("Stop") and isNotEnabled()).assertIsNotEnabled()
        composeRule.onNodeWithText("Read aloud").assertIsSelected()
        composeRule.onNode(hasText("Stop") and isNotSelected()).assertIsNotSelected()

        // Right skips the disabled Stop chip, so OK reads aloud again instead of stopping.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        assertEquals(1, speaker.stopCalls)
        // Had Right parked the hidden selection on Stop, restarting would select it immediately.
        composeRule.onNodeWithText("Pause").assertIsSelected()
        composeRule.onNode(hasText("Stop") and isNotSelected()).assertIsNotSelected()
    }

    @Test
    fun readerSpeechRowShowsSpeechHintsAndRestoresArticleHintsOnDown() {
        openReader()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.waitUntilExactlyOneExists(hasText("Select"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Select").assertIsDisplayed()
        composeRule.onNodeWithText("Body").assertIsDisplayed()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
        composeRule.onNodeWithText("OK").assertDoesNotExist()
        composeRule.onNodeWithText("Actions").assertDoesNotExist()
        composeRule.onNodeWithText("Call").assertDoesNotExist()
        composeRule.onNodeWithText("Previous").assertDoesNotExist()
        composeRule.onNodeWithText("Next").assertDoesNotExist()
        composeRule.onNodeWithText("Read aloud").assertIsSelected()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Pause").assertIsSelected()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithText("Stop").assertIsSelected()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud") and isSelected(), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Read aloud").assertIsSelected()
        assertEquals(1, fakeSpeakers.speakers.single().stopCalls)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Actions").assertIsDisplayed()
        composeRule.onNodeWithText("Select").assertDoesNotExist()
        composeRule.onNodeWithText("Body").assertDoesNotExist()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
        composeRule.onNodeWithText("Previous").assertIsDisplayed()
        composeRule.onNodeWithText("Next").assertIsDisplayed()
    }

    @Test
    fun readerWithoutReadableBlocksDisablesSpeech() {
        runBlocking {
            repository.upsertArticle(
                repository.getArticle(ARTICLE_ID)!!.copy(feedHtml = "<div></div>${" ".repeat(600)}"),
            )
        }
        openReader()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }

        composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
        composeRule.onNodeWithText("No readable text").assertIsDisplayed()
        assertTrue(fakeSpeakers.speakers.isEmpty())
    }

    @Test
    fun networkRequiredVoiceShowsOfflineVoiceGuidance() {
        openReader()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.NETWORK_REQUIRED_VOICE),
        )

        composeRule.waitUntilExactlyOneExists(
            hasText("Select an offline text-to-speech voice in Android settings, then reopen this article."),
            timeoutMillis = 5_000,
        )
        composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
    }

    @Test
    fun initializingSpeechDisablesControlsAndShowsStatus() {
        openReader()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        fakeSpeakers.speakers.single().setState(SpeechState.Initializing)

        composeRule.waitUntilAtLeastOneExists(
            hasText("Preparing speech…") and isNotEnabled(),
            timeoutMillis = 5_000,
        )
        composeRule.onNode(hasText("Preparing speech…") and isNotEnabled()).assertIsNotEnabled()
        composeRule.onNodeWithText("Stop").assertIsNotEnabled()
    }

    @Test
    fun initializationFailureShowsTextToSpeechSettingsGuidance() {
        openReader()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 15_000)

        fakeSpeakers.speakers.single().setState(
            SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED),
        )

        composeRule.waitUntilExactlyOneExists(
            hasText("Text-to-speech is unavailable. Check Android text-to-speech settings."),
            timeoutMillis = 15_000,
        )
        composeRule.onNode(hasText("Read aloud") and isNotEnabled()).assertIsNotEnabled()
    }

    @Test
    fun speechResourcesAreReleasedWhenLeavingTheReader() {
        openReader()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Speaking…"), timeoutMillis = 5_000)

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)

        assertEquals(1, fakeSpeakers.speakers.single().releaseCalls)
    }

    private fun openReader() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private companion object {
        const val ARTICLE_ID = "reader-speech-article"
        const val ARTICLE_TITLE = "Speech article"
    }
}
