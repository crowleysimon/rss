package com.crowleysimon.rss

import android.content.Intent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.IOException
import javax.inject.Inject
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
 * End-to-end flows for Add feed and Feed preview beyond the happy-path subscription.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class AddFeedAndPreviewFlowTest {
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
        TestFeedNetwork.installSearchClient(searchClient)
    }

    @After
    fun tearDown() {
        TestFeedNetwork.uninstall()
    }

    @Test
    fun searchFailureShowsRetryRowAndConfirmingRetryRecoversWithResults() {
        searchClient.error = IOException("network offline")
        openAddFeed()
        app.addFeed.submitQuery("rust")

        app.composeRule.waitUntilExactlyOneExists(
            hasText("Search unavailable · OK to retry", substring = true),
            timeoutMillis = 5_000,
        )

        searchClient.error = null
        searchClient.results = listOf(
            FeedSearchResult(
                feedUrl = "https://rust.example/rss",
                title = "This Week in Rust",
                description = "Weekly Rust news",
                website = "https://rust.example",
                iconUrl = null,
                subscribers = 80_000,
            ),
        )
        app.addFeed.openSelectedResult()

        app.composeRule.waitUntilExactlyOneExists(hasText("This Week in Rust", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("rust", "rust"), searchClient.queries)
    }

    @Test
    fun noMatchesShowsEmptyStateAndBackResetsAddFeedDraftForNextVisit() {
        searchClient.results = emptyList()
        openAddFeed()
        app.addFeed.submitQuery("nonexistent")

        app.composeRule.waitUntilExactlyOneExists(
            hasText("No feeds found for nonexistent"),
            timeoutMillis = 5_000,
        )

        app.goBack()
        app.more.awaitShown()

        app.more.openAddFeed()
        app.composeRule.waitUntilExactlyOneExists(hasText("Search or URL: "), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("No feeds found for nonexistent").assertDoesNotExist()
    }

    @Test
    fun unreachableUrlShowsFetchErrorWithoutFallingBackToNoResults() {
        openAddFeed()
        app.addFeed.submitQuery("https://unreachable.example/feed.xml")

        app.composeRule.waitUntilExactlyOneExists(hasText("Could not load feed"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("No feeds found", substring = true).assertDoesNotExist()
    }

    @Test
    fun alreadySubscribedSearchResultOpensFeedDetailDirectly() {
        runBlocking {
            repository.addFeed(
                title = "Already Here",
                feedUrl = "https://already.example/rss",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        searchClient.results = listOf(
            FeedSearchResult(
                feedUrl = "https://already.example/rss/",
                title = "Already Here",
                description = "Already in library",
                website = "https://already.example",
                iconUrl = null,
                subscribers = 5_000,
            ),
        )

        openAddFeed()
        app.addFeed.submitQuery("already")
        app.composeRule.waitUntilExactlyOneExists(hasText("Subscribed"), timeoutMillis = 5_000)

        app.addFeed.openSelectedResult()
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        app.feeds.awaitDetailShown("Already Here")
        app.composeRule.onNodeWithText("Feed preview").assertDoesNotExist()
    }

    @Test
    fun feedPreviewWebsiteShareAndLiveSubscribedTransitionWorkViaKeypad() {
        searchClient.results = listOf(
            FeedSearchResult(
                feedUrl = "https://site.example/rss",
                title = "Site Dispatch",
                description = "Daily dispatches",
                website = "https://site.example",
                iconUrl = null,
                subscribers = 15_000,
            ),
        )

        openAddFeed()
        app.addFeed.submitQuery("dispatch")
        app.composeRule.waitUntilExactlyOneExists(hasText("Site Dispatch", substring = true), timeoutMillis = 5_000)

        app.addFeed.openSelectedResult()
        app.addFeed.awaitPreviewShown()
        app.addFeed.awaitPreviewAction("1 Subscribe")

        val shadow = Shadows.shadowOf(app.activity)
        // Row 2: Open website -> ACTION_VIEW for website URL.
        app.addFeed.pressPreviewRow(2)
        app.await { shadow.peekNextStartedActivity() != null }
        val viewIntent = shadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, viewIntent.action)
        assertEquals("https://site.example", viewIntent.dataString)

        // Row 3: Share feed -> ACTION_CHOOSER carrying feedUrl.
        app.addFeed.pressPreviewRow(3)
        app.await { shadow.peekNextStartedActivity() != null }
        val chooserIntent = shadow.nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        val innerSend = chooserIntent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(Intent.ACTION_SEND, innerSend?.action)
        assertEquals("https://site.example/rss", innerSend?.getStringExtra(Intent.EXTRA_TEXT))

        // Adding the feed to Room while preview is open flips row 1 live from Subscribe to Open feed.
        runBlocking {
            repository.addFeed(
                title = "Site Dispatch",
                feedUrl = "https://site.example/rss",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        app.addFeed.awaitPreviewAction("1 Open feed")

        // Pressing 1 replaces FeedPreview with FeedDetail, so Back returns to AddFeed.
        app.addFeed.pressPreviewRow(1)
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh now", substring = true), timeoutMillis = 5_000)
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 5_000)
    }

    private fun openAddFeed() {
        app.timeline.awaitLoaded()
        app.timeline.openMore().openAddFeed()
    }
}
