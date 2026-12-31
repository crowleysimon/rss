package com.crowleysimon.rss

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The FeedDetail editing paths, driven through the real `MainActivity` and persisted to
 * the real Room database.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedDetailEditingFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    private lateinit var newsId: String
    private lateinit var techId: String
    private lateinit var feedId: String

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            newsId = repository.addFolder("News")
            techId = repository.addFolder("Tech")
            feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://editing.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = newsId,
            )
            val now = clock.millis()
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = "Unread article",
                    author = null,
                    link = "https://editing.example/a",
                    publishedAt = now,
                    feedHtml = "<p>Body.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    @Test
    fun leftAndRightOnTheFolderRowCycleThroughNoneAndFoldersAndPersist() {
        openFeedDetail()
        app.composeRule.onNodeWithText("1 Folder: News").assertIsDisplayed()

        // Right steps News -> Tech.
        app.feeds.cycleFolderNext()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Folder: Tech"), timeoutMillis = 5_000)
        app.await { storedFolderId() == techId }

        // Left steps back.
        app.feeds.cycleFolderPrevious()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Folder: News"), timeoutMillis = 5_000)
        app.await { storedFolderId() == newsId }

        // Left again from the first folder wraps past the front to None.
        app.feeds.cycleFolderPrevious()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Folder: None"), timeoutMillis = 5_000)
        app.await { storedFolderId() == null }
    }

    @Test
    fun renamingFromTheNameRowCommitsOnOkAndPersists() {
        openFeedDetail()

        app.feeds.startRename()
        app.feeds.replaceRenameDraft(RENAMED)

        app.feeds.commitRename()
        app.composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED"), timeoutMillis = 5_000)
        app.await { storedTitle() == RENAMED }
        app.composeRule.onNodeWithText(RENAMED).assertIsDisplayed()
    }

    @Test
    fun downReleasesTheRenameFieldSoOkCommitsAndTheHintsFlip() {
        openFeedDetail()

        app.feeds.startRename()
        app.feeds.replaceRenameDraft(RENAMED)

        // While the buttonless inline draft is open, OK · Save is shown.
        app.composeRule.onNodeWithText("Close").assertDoesNotExist()
        app.composeRule.onAllNodesWithText("Save").assertCountEquals(1)

        // Down releases the field: the IME drops and the keypad reaches the list again.
        app.feeds.releaseRenameField()
        app.composeRule.onNode(hasSetTextAction()).assertIsNotFocused()

        // OK on the still-selected Name row commits through the row's own handler.
        app.feeds.commitRename()
        app.composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED"), timeoutMillis = 5_000)
        app.await { storedTitle() == RENAMED }
        app.composeRule.onNodeWithText(RENAMED).assertIsDisplayed()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun backWhileRenamingCancelsTheDraftAndClosesTheEditor() {
        openFeedDetail()

        app.feeds.startRename()
        app.feeds.replaceRenameDraft(RENAMED)

        // Back cancels the draft and stays on the screen rather than overwriting the title.
        app.goBack()

        app.composeRule.waitUntilExactlyOneExists(hasText("2 Name: $FEED"), timeoutMillis = 5_000)
        app.await { storedTitle() == FEED }
        app.composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun markAllReadShowsTheStatusAndPersists() {
        openFeedDetail()

        app.feeds.markAllReadInDetail()

        app.composeRule.waitUntilExactlyOneExists(
            hasText("All articles marked read"),
            timeoutMillis = 5_000,
        )
        app.await { articleIsRead() }
    }

    /** More -> Feeds -> the seeded feed's detail screen, with the list focused. */
    private fun openFeedDetail() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("1 Add feed")
        app.more.openFeeds(feedTitle = "1 $FEED")
        app.feeds.awaitFeedFocused(FEED)
        app.feeds.openSelectedFeed()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Folder: News"), timeoutMillis = 5_000)
        app.feeds.awaitDetailListFocused()
    }

    private fun storedTitle(): String? = runBlocking { repository.getFeed(feedId)?.title }

    private fun storedFolderId(): String? = runBlocking { repository.getFeed(feedId)?.folderId }

    private fun articleIsRead(): Boolean = runBlocking { repository.getArticle(ARTICLE_ID)!!.read }

    private companion object {
        const val FEED = "Editing Feed"
        const val RENAMED = "Renamed Feed"
        const val ARTICLE_ID = "editing-article"
    }
}
