package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Activity recreation (configuration change / process state restore) across the real
 * [MainActivity] + [com.crowleysimon.rss.ui.nav.Navigator] save/restore path.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ActivityRecreationFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    private val searchClient = FakeFeedSearchClient()

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        TestFeedNetwork.uninstall()
    }

    @Test
    fun recreatingOnDeepManagementStackRestoresFeedDetailAndUnwindsCleanlyToTimeline() {
        runBlocking {
            val folderId = repository.addFolder("Engineering")
            repository.addFeed(
                title = "Kernel Notes",
                feedUrl = "https://kernel.example/rss",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
        }

        app.timeline.awaitLoaded()
        app.timeline.openMoreByKey()
        app.composeRule.waitUntilExactlyOneExists(hasText("2 Feeds"), timeoutMillis = 5_000)

        // Open Feeds via number shortcut, then open FeedDetail via OK.
        app.pressDigit(2)
        app.feeds.awaitFeedsShown(feedTitle = "Kernel Notes")
        app.feeds.openSelectedFeed()
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        app.recreate()

        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        // Unwind the restored back stack step by step via real Back dispatch.
        app.goBack()
        app.composeRule.waitUntilDoesNotExist(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Kernel Notes", substring = true), timeoutMillis = 5_000)

        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("2 Feeds"), timeoutMillis = 5_000)

        app.goBack()
        app.timeline.awaitLoaded()
    }

    @Test
    fun recreatingOnLinksScreenRestoresFullReaderStackAndUnwindsThroughActionsAndReader() {
        val now = System.currentTimeMillis()
        runBlocking {
            val feedId = repository.addFeed(
                title = "Daily Wire",
                feedUrl = "https://wire.example/rss",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "recreate-art-1",
                    feedId = feedId,
                    guid = "recreate-art-1",
                    title = "Recreation Story",
                    author = "Ada",
                    link = "https://wire.example/story",
                    publishedAt = now - 60_000L,
                    feedHtml = "<p>Read the <a href=\"https://ref.example/docs\">reference docs</a> for details.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = now - 60_000L,
                    updatedAt = now - 60_000L,
                ),
            )
        }

        app.timeline.awaitLoaded()
        app.timeline.awaitArticle("Recreation Story")

        // Enter list, open Reader, open ArticleActions (*), then open Links (row 6).
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilExactlyOneExists(hasText("reference docs", substring = true), timeoutMillis = 5_000)

        app.dispatchKey(KeyEvent.KEYCODE_STAR)
        app.composeRule.waitUntilExactlyOneExists(hasText("6 Links (1)"), timeoutMillis = 5_000)

        app.pressDigit(6)
        app.composeRule.waitUntilExactlyOneExists(hasText("https://ref.example/docs"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 found", substring = true), timeoutMillis = 5_000)

        app.recreate()

        app.composeRule.waitUntilExactlyOneExists(hasText("https://ref.example/docs"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 found", substring = true), timeoutMillis = 5_000)

        // Back -> ArticleActions -> Back -> Reader -> Back -> Timeline.
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("6 Links (1)"), timeoutMillis = 5_000)

        app.goBack()
        app.composeRule.waitUntilDoesNotExist(hasText("6 Links (1)"), timeoutMillis = 5_000)
        app.reader.awaitArticle("Recreation Story")
        app.composeRule.waitUntilExactlyOneExists(hasText("reference docs", substring = true), timeoutMillis = 5_000)

        app.goBack()
        app.timeline.awaitLoaded()
    }

    @Test
    fun recreatingOnFeedPreviewRestoresArgsAndSubscribingPersistsFeed() {
        searchClient.results = listOf(
            FeedSearchResult(
                feedUrl = "https://restore.example/rss",
                title = "Restore Weekly",
                description = "Resilient journalism",
                website = "https://restore.example",
                iconUrl = null,
                subscribers = 12_000,
            ),
        )
        TestFeedNetwork.installSearchClient(searchClient)

        app.timeline.awaitLoaded()
        app.timeline.openMore().openAddFeed()
        app.addFeed.submitQuery("restore")
        app.composeRule.waitUntilExactlyOneExists(hasText("Restore Weekly", substring = true), timeoutMillis = 5_000)

        app.addFeed.openSelectedResult()
        app.addFeed.awaitPreviewShown()
        app.addFeed.awaitPreviewAction("1 Subscribe")

        app.recreate()

        app.composeRule.waitUntilExactlyOneExists(hasText("Feed preview"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Restore Weekly"), timeoutMillis = 5_000)
        app.addFeed.awaitPreviewAction("1 Subscribe")

        // Subscribing after recreation must persist the feed and pop back to AddFeed.
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 5_000)
        app.await {
            runBlocking { repository.observeFeeds().first() }.any { it.feedUrl == "https://restore.example/rss" }
        }
        val feed = runBlocking { repository.observeFeeds().first() }.single()
        assertEquals("Restore Weekly", feed.title)
    }
}
