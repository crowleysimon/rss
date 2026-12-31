package com.crowleysimon.rss

import android.app.Application
import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class OkLabelFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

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
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        app.pressKeys(Key.DirectionDown, 4)

        app.composeRule.onNodeWithText("5 Unsubscribe").assertIsDisplayed()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun settingsHidesHintBarOnNonAdjustableRows() {
        openSettings()
        app.composeRule.onNodeWithText("Adjust").assertIsDisplayed()

        app.pressKeys(Key.DirectionDown, 4)

        app.composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun moreHidesHintBar() {
        openMore()
        app.composeRule.onNodeWithText("1 Add feed").assertIsDisplayed()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun articleActionsRendersLabelsAndHidesHintBar() {
        openArticleActions()
        app.composeRule.onNodeWithText("1 Star").assertIsDisplayed()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        app.composeRule.onNodeWithText("3 Open in browser").assertIsDisplayed()
        app.composeRule.onNodeWithText("4 Mark unread").assertIsDisplayed()
    }

    @Test
    fun linksOkOpensTheFocusedLinkAndHidesHintBar() {
        openArticleActions()
        // star 1, share 2, browser 3, mark unread 4, offline 5, links 6.
        app.reader.pressActionRow(6)
        app.composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Links"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        app.pressKey(Key.DirectionCenter)

        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var started: Intent? = null
        app.await {
            (shadow.nextStartedActivity?.also { started = it }) != null
        }
        assertEquals(Intent.ACTION_VIEW, started!!.action)
    }

    private fun openMore() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
    }

    private fun openFeedDetail() {
        openMore()
        app.more.openFeeds(feedTitle = "Test Feed")
        app.feeds.openSelectedFeed()
        app.composeRule.waitUntilDoesNotExist(hasText("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
    }

    private fun openSettings() {
        openMore()
        app.more.openSettings()
    }

    private fun openArticleActions() {
        app.timeline.awaitArticle("Readable article")
        app.timeline.openFirstArticle()
        app.reader.awaitShown()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
    }
}
