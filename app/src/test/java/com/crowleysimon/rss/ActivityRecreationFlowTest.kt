package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Activity recreation (configuration change / process state restore) across the real
 * [MainActivity] + [com.crowleysimon.rss.ui.nav.Navigator] save/restore path.
 *
 * Verifies that deep navigation stacks, screen arguments, and Back unwinding survive
 * [androidx.test.core.app.ActivityScenario.recreate] cleanly without losing the user's
 * place or breaking subsequent keypad interactions.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ActivityRecreationFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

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

        awaitTimeline()
        robot.host.dispatchKey(KeyEvent.KEYCODE_STAR)
        robot.await(textMatcher("2 Feeds"), timeoutMillis = 5_000)

        // Open Feeds via number shortcut, then open FeedDetail via OK.
        robot.root().keyEvents { pressKey(Key.Two) }
        robot.await(textMatcher("Kernel Notes", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh now", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        // Recreate MainActivity while deep on Timeline -> More -> Feeds -> FeedDetail.
        robot.recreate()

        robot.await(textMatcher("Refresh now", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        // Unwind the restored back stack step by step via real Back dispatch.
        pressBack()
        robot.awaitNone(textMatcher("Refresh now", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Kernel Notes", substring = true), timeoutMillis = 5_000)

        pressBack()
        robot.await(textMatcher("2 Feeds"), timeoutMillis = 5_000)

        pressBack()
        awaitTimeline()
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

        awaitTimeline()
        robot.await(textMatcher("Recreation Story"), timeoutMillis = 5_000)

        // Enter list, open Reader, open ArticleActions (*), then open Links (row 6).
        robot.root().keyEvents {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionCenter)
        }
        robot.await(textMatcher("reference docs", substring = true), timeoutMillis = 5_000)

        robot.host.dispatchKey(KeyEvent.KEYCODE_STAR)
        robot.await(textMatcher("6 Links (1)"), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.Six) }
        robot.await(textMatcher("https://ref.example/docs"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 found", substring = true), timeoutMillis = 5_000)

        // Recreate on Timeline -> Reader -> ArticleActions -> Links.
        robot.recreate()

        robot.await(textMatcher("https://ref.example/docs"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 found", substring = true), timeoutMillis = 5_000)

        // Back -> ArticleActions -> Back -> Reader -> Back -> Timeline.
        pressBack()
        robot.await(textMatcher("6 Links (1)"), timeoutMillis = 5_000)

        pressBack()
        robot.awaitNone(textMatcher("6 Links (1)"), timeoutMillis = 5_000)
        robot.await(textMatcher("Recreation Story"), timeoutMillis = 5_000)
        robot.await(textMatcher("reference docs", substring = true), timeoutMillis = 5_000)

        pressBack()
        awaitTimeline()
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

        awaitTimeline()
        robot.host.dispatchKey(KeyEvent.KEYCODE_STAR)
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Search or URL: "), timeoutMillis = 5_000)

        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        robot.select(editableMatcher()).enterText("restore")
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.await(textMatcher("Restore Weekly", substring = true), timeoutMillis = 5_000)

        // Open FeedPreview from the search result.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Add feed"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Subscribe"), timeoutMillis = 5_000)

        // Recreate while FeedPreview is on top of Timeline -> More -> AddFeed.
        robot.recreate()

        robot.await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        robot.await(textMatcher("Restore Weekly"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Subscribe"), timeoutMillis = 5_000)

        // Subscribing after recreation must persist the feed and pop back to AddFeed.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Add feed"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) {
            runBlocking { repository.observeFeeds().first() }.any { it.feedUrl == "https://restore.example/rss" }
        }
        val feed = runBlocking { repository.observeFeeds().first() }.single()
        assertEquals("Restore Weekly", feed.title)
    }

    private fun awaitTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
    }

    private fun pressBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }
}
