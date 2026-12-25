package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.IOException
import javax.inject.Inject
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
 * End-to-end flows for Add feed and Feed preview beyond the happy-path subscription:
 * search error recovery via the Retry row, empty-result handling and draft reset on Back,
 * unreachable URL discovery reporting, already-subscribed result shortcuts, and Feed preview's
 * website/share/live-Open-feed actions.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class AddFeedAndPreviewFlowTest {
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
        submitQuery("rust")

        robot.await(textMatcher("Search unavailable · OK to retry", substring = true), timeoutMillis = 5_000)

        // Network recovers; pressing OK on the focused Retry row re-runs the same query.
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
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("This Week in Rust", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("rust", "rust"), searchClient.queries)
    }

    @Test
    fun noMatchesShowsEmptyStateAndBackResetsAddFeedDraftForNextVisit() {
        searchClient.results = emptyList()
        openAddFeed()
        submitQuery("nonexistent")

        robot.await(textMatcher("No feeds found for nonexistent"), timeoutMillis = 5_000)

        // Leaving AddFeed via Back triggers navigator.onPop -> addFeedViewModel.reset().
        pressBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)

        // Re-entering AddFeed starts with a clean empty field and no stale empty-state message.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Search or URL: "), timeoutMillis = 5_000)
        robot.text("No feeds found for nonexistent").refutePresent()
    }

    @Test
    fun unreachableUrlShowsFetchErrorWithoutFallingBackToNoResults() {
        openAddFeed()
        // Default FakeFeedFetcher answers 304 so discovery returns null.
        submitQuery("https://unreachable.example/feed.xml")

        robot.await(textMatcher("Could not load feed"), timeoutMillis = 5_000)
        robot.text("No feeds found", substring = true).refutePresent()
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
        // Trailing slash exercises FeedUrl.normalize matching between provider and Room.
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
        submitQuery("already")
        robot.await(textMatcher("Subscribed"), timeoutMillis = 5_000)

        // Confirming a subscribed result skips FeedPreview and opens FeedDetail directly.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh now", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Name: Already Here", substring = true), timeoutMillis = 5_000)
        robot.text("Feed preview").refutePresent()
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
        submitQuery("dispatch")
        robot.await(textMatcher("Site Dispatch", substring = true), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Add feed"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Subscribe"), timeoutMillis = 5_000)

        val shadow = Shadows.shadowOf(robot.host)
        // Row 2: Open website -> ACTION_VIEW for website URL.
        robot.root().keyEvents { pressKey(Key.Two) }
        robot.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivity() != null }
        val viewIntent = shadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, viewIntent.action)
        assertEquals("https://site.example", viewIntent.dataString)

        // Row 3: Share feed -> ACTION_CHOOSER carrying feedUrl.
        robot.root().keyEvents { pressKey(Key.Three) }
        robot.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivity() != null }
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
        robot.await(textMatcher("1 Open feed"), timeoutMillis = 5_000)

        // Pressing 1 replaces FeedPreview with FeedDetail, so Back returns to AddFeed.
        robot.root().keyEvents { pressKey(Key.One) }
        robot.await(textMatcher("Refresh now", substring = true), timeoutMillis = 5_000)
        pressBack()
        robot.await(textMatcher("Add feed"), timeoutMillis = 5_000)
    }

    private fun openAddFeed() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.host.dispatchKey(KeyEvent.KEYCODE_STAR)
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Search or URL: "), timeoutMillis = 5_000)
    }

    private fun submitQuery(text: String) {
        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        robot.select(editableMatcher()).enterText(text)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
    }

    private fun pressBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }
}
