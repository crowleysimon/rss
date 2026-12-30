package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.robolectric.Shadows
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class OkLabelFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-1",
                    feedId = feedId,
                    guid = "guid-1",
                    title = "Readable article",
                    author = null,
                    link = "https://example.com/a",
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body</p> <a href=\"https://example.com/x\">x</a>",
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
    fun feedDetailHidesHintBarInNormalMode() {
        openFeedDetail()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        composeRule.onNodeWithText("5 Unsubscribe").assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun settingsHidesHintBarOnNonAdjustableRows() {
        openSettings()
        composeRule.onNodeWithText("Adjust").assertIsDisplayed()

        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun moreHidesHintBar() {
        openMore()
        composeRule.onNodeWithText("1 Add feed").assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun articleActionsRendersLabelsAndHidesHintBar() {
        openArticleActions()
        composeRule.onNodeWithText("1 Star").assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        // Render pins for extracted action labels (byte-parity with the pre-resource English).
        composeRule.onNodeWithText("3 Open in browser").assertIsDisplayed()
        composeRule.onNodeWithText("4 Mark unread").assertIsDisplayed()
    }

    @Test
    fun linksOkOpensTheFocusedLinkAndHidesHintBar() {
        openArticleActions()
        // star 1, share 2, browser 3, mark unread 4, offline 5, links 6.
        repeat(5) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Links"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var started: Intent? = null
        composeRule.waitUntil(timeoutMillis = 5_000) {
            (shadow.nextStartedActivity?.also { started = it }) != null
        }
        assertEquals(Intent.ACTION_VIEW, started!!.action)
    }

    private fun openMore() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeedDetail() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Test Feed", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
    }

    private fun openSettings() {
        openMore()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Refresh: ", substring = true), timeoutMillis = 5_000)
    }

    private fun openArticleActions() {
        composeRule.waitUntilExactlyOneExists(hasText("Readable article"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // The reader is open when its neighbour hints appear; "Actions" alone is ambiguous
        // with the reader's own OK hint.
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
    }
}
