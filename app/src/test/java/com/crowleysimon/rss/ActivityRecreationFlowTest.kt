package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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
        composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("2 Feeds"), timeoutMillis = 5_000)

        // Open Feeds via number shortcut, then open FeedDetail via OK.
        composeRule.onRoot().performKeyInput { pressKey(Key.Two) }
        composeRule.waitUntilExactlyOneExists(hasText("Kernel Notes", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        // Recreate MainActivity while deep on Timeline -> More -> Feeds -> FeedDetail.
        composeRule.activityRule.scenario.recreate()

        composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Folder: Engineering", substring = true), timeoutMillis = 5_000)

        // Unwind the restored back stack step by step via real Back dispatch.
        pressBack()
        composeRule.waitUntilDoesNotExist(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 Kernel Notes", substring = true), timeoutMillis = 5_000)

        pressBack()
        composeRule.waitUntilExactlyOneExists(hasText("2 Feeds"), timeoutMillis = 5_000)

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
        composeRule.waitUntilExactlyOneExists(hasText("Recreation Story"), timeoutMillis = 5_000)

        // Enter list, open Reader, open ArticleActions (*), then open Links (row 6).
        composeRule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionCenter)
        }
        composeRule.waitUntilExactlyOneExists(hasText("reference docs", substring = true), timeoutMillis = 5_000)

        composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("6 Links (1)"), timeoutMillis = 5_000)

        composeRule.onRoot().performKeyInput { pressKey(Key.Six) }
        composeRule.waitUntilExactlyOneExists(hasText("https://ref.example/docs"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 found", substring = true), timeoutMillis = 5_000)

        // Recreate on Timeline -> Reader -> ArticleActions -> Links.
        composeRule.activityRule.scenario.recreate()

        composeRule.waitUntilExactlyOneExists(hasText("https://ref.example/docs"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 found", substring = true), timeoutMillis = 5_000)

        // Back -> ArticleActions -> Back -> Reader -> Back -> Timeline.
        pressBack()
        composeRule.waitUntilExactlyOneExists(hasText("6 Links (1)"), timeoutMillis = 5_000)

        pressBack()
        composeRule.waitUntilDoesNotExist(hasText("6 Links (1)"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Recreation Story"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("reference docs", substring = true), timeoutMillis = 5_000)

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
        composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Search or URL: "), timeoutMillis = 5_000)

        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNode(hasSetTextAction()).performTextInput("restore")
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilExactlyOneExists(hasText("Restore Weekly", substring = true), timeoutMillis = 5_000)

        // Open FeedPreview from the search result.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Feed preview"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasText("Add feed"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 Subscribe"), timeoutMillis = 5_000)

        // Recreate while FeedPreview is on top of Timeline -> More -> AddFeed.
        composeRule.activityRule.scenario.recreate()

        composeRule.waitUntilExactlyOneExists(hasText("Feed preview"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Restore Weekly"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 Subscribe"), timeoutMillis = 5_000)

        // Subscribing after recreation must persist the feed and pop back to AddFeed.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { repository.observeFeeds().first() }.any { it.feedUrl == "https://restore.example/rss" }
        }
        val feed = runBlocking { repository.observeFeeds().first() }.single()
        assertEquals("Restore Weekly", feed.title)
    }

    private fun awaitTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
    }

    private fun pressBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }
}
