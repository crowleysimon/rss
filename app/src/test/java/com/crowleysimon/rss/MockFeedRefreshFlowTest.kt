package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.HttpFeedFetcher
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.FakeArticleNotifier
import com.crowleysimon.rss.testing.MockFeedNetworkRule
import com.crowleysimon.rss.testing.dispatchKey
import com.crowleysimon.rss.work.RefreshRunner
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.test.core.app.ApplicationProvider
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The service tier: the real refresh pipeline end to end.
 *
 * `RefreshRunnerTest` covers the runner with a fake fetcher and a fake parser, which is
 * the right unit for "does it count new articles". It cannot answer the questions a user
 * actually has: does a real RSS document arrive with its title, link, guid and body
 * intact, does the conditional-request bookkeeping survive a second fetch, does a failing
 * feed surface its HTTP status, and does the UI then show the result and persist it.
 *
 * So here the graph runs the real [HttpFeedFetcher] and the real [RssParserFeedParser]
 * over a [MockWebServer], through the real [RefreshRunner], into the real Room database
 * and the real settings store. The MockWebServer is the only fake, and it is at the
 * network boundary, which is where a fake belongs.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class MockFeedRefreshFlowTest {
    @get:Rule(order = -1)
    val network = MockFeedNetworkRule()

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var notifier: ArticleNotifier

    @Inject
    lateinit var clock: Clock

    /** `clock.millis()` as of `setUp`, so a stored fetch time can be bounded, not just read. */
    private var fetchedBefore: Long = 0L

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
        fetchedBefore = clock.millis()
        // Subscribing pops Add feed only once the notification permission is settled.
        // Robolectric denies it by default, and the request would then never be answered,
        // so grant it up front: what is under test is the fetch and the store, not the
        // permission prompt.
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        network.useRealRefresher(realRunner())
    }

    /**
     * The production runner, wired by hand to the same real collaborators Hilt would
     * pick in a release build, so the test exercises the class under test rather than a
     * re-implementation of it.
     */
    private fun realRunner(): RefreshRunner = RefreshRunner(
        repository = repository,
        fetcher = HttpFeedFetcher(OkHttpClient()) as FeedFetcher,
        parser = RssParserFeedParser() as FeedParser,
        notifier = notifier,
        settings = settings,
        clock = clock,
    )

    @Test
    fun theCallKeyOnTheTimelineFetchesRealArticlesIntoRoomAndShowsTheSummary() {
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(
                servedItem("served-1", "Served article one", "https://served.example/1", hoursAgo = 3),
                servedItem("served-2", "Served article two", "https://served.example/2", hoursAgo = 1),
            ),
            etag = "\"v1\"",
        )
        awaitTimeline()

        // Call is the timeline's "Refresh now" key (family: the * call * row shortcut).
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("2 new · 0 failed"), timeoutMillis = 10_000)

        // Real parsed titles, newest first. The feed name rides on every row, so match
        // the article titles exactly and check the feed label through the row they share.
        // Room may deliver the summary before the article-flow invalidation is composed.
        composeRule.waitUntilExactlyOneExists(hasText("Served article one"), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Served article one").assertIsDisplayed()
        composeRule.onNodeWithText("Served article two").assertIsDisplayed()
        assertEquals(
            "one feed label per article row",
            2,
            composeRule.onAllNodesWithText("Served Feed").fetchSemanticsNodes().size,
        )
        // "3h" comes from the injected clock minus the served pubDate, so it is stable.
        composeRule.onNodeWithText("3h").assertIsDisplayed()

        // The same facts read back out of Room, not inferred from the screen.
        val stored = runBlocking {
            repository.observeTimeline(ArticleFilter.ALL, null, null).first()
        }
        assertEquals(
            listOf("Served article two", "Served article one"),
            stored.map { it.article.title },
        )
        assertEquals(
            listOf("served-2", "served-1"),
            stored.map { it.article.guid },
        )
        assertEquals(
            listOf("https://served.example/2", "https://served.example/1"),
            stored.map { it.article.link },
        )
        assertTrue(
            "the parsed body should reach Room, not just the title",
            stored.all { it.article.feedHtml!!.contains("Body text") },
        )
        assertTrue("nothing should be read yet", stored.all { !it.article.read })

        // The ETag the server sent is stored, so the next fetch can be conditional.
        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("Served Feed", feed.title)
        assertEquals("\"v1\"", feed.etag)
        assertEquals("success", feed.lastResult)
        // lastFetchedAt is stamped from the injected clock. Asserted as a bound rather than
        // an equality: the clock is the system clock here, so it has moved on since setUp,
        // and a window still fails if the timestamp is never written or is written wrong.
        val fetchedAt = feed.lastFetchedAt
        assertNotNull("the feed should record a fetch time", fetchedAt)
        assertTrue(
            "lastFetchedAt $fetchedAt should be between setUp and now",
            fetchedAt in fetchedBefore..clock.millis(),
        )

        // The digest counts the two new articles from the one feed that produced them.
        assertEquals(listOf(2 to 1), digests())
    }

    /**
     * TL-11. The first refresh is held in flight by a delayed response body, so the second
     * Call really arrives while `_refreshState` is `Refreshing` and the re-entry guard is
     * what it tests. The count is a negative assertion (nothing else must fetch), so the
     * final assert follows a bounded 500 ms settle — guidelines §13 permits a bounded
     * settle exactly there, where there is no condition to wait for and a false pass is
     * the only failure mode.
     */
    @Test
    fun aSecondCallWhileTheFirstRefreshIsRunningIsIgnored() {
        subscribeServedFeed()
        network.enqueueFeedDelayed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
            delayMillis = 1_500,
            etag = "\"v1\"",
        )
        // A second response, deliberately: if the guard fails, the second refresh consumes
        // it and the request count below reads 2 rather than this test hanging.
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
            etag = "\"v1\"",
        )
        awaitTimeline()

        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        // The body is delayed, so the refresh really is in flight for this second Call.
        composeRule.waitUntilExactlyOneExists(hasText("Refreshing…"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }

        composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)
        // A second refresh, if the guard were missing, would be queued behind the first
        // at the instant the summary lands; the bounded settle below lets any second
        // fetch land before the count is read (negative assertion, guidelines §13).
        Thread.sleep(500)
        assertEquals(
            "a Call while a refresh is running must not start a second fetch",
            1,
            network.requestCount(),
        )
        assertEquals("and must not post a second digest", listOf(1 to 1), digests())
    }

    @Test
    fun aSecondFetchSendsTheStoredEtagAndStoresNothingNew() {
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
            etag = "\"v7\"",
        )
        awaitTimeline()
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

        // The first fetch replayed the seeded "v0"; drop it so the request read below is
        // unambiguously the second, conditional one.
        network.drainRequests()

        // 304 is the server saying "you already have this".
        network.enqueueNotModified()
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("0 new · 0 failed"), timeoutMillis = 10_000)

        // The conditional header really went out, which is the point of storing the ETag.
        val conditional = network.takeConditionalRequest()
        assertEquals("\"v7\"", conditional)

        assertEquals(1, runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size })
        assertEquals("notModified", runBlocking { repository.activeFeeds().single().lastResult })
        // One digest, from the first fetch only.
        assertEquals(listOf(1 to 1), digests())
    }

    @Test
    fun aFailingFeedReportsItsHttpStatusOnTheTimelineAndInTheFeedList() {
        subscribeServedFeed()
        network.enqueueStatus(503)
        awaitTimeline()

        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("0 new · 1 failed"), timeoutMillis = 10_000)
        // The summary and the failing-feeds flow settle independently, so wait for
        // the banner before asserting it is on screen.
        composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 10_000)
        composeRule.onNodeWithText("1 feed failing").assertIsDisplayed()

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("error", feed.lastResult)
        assertEquals("HTTP 503", feed.errorMessage)

        // And the Feeds screen shows the same error text against that feed.
        openFeeds()
        composeRule.waitUntilExactlyOneExists(hasText("HTTP 503"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("HTTP 503").assertIsDisplayed()
    }

    @Test
    fun refreshWithNotificationsDisabledStoresTheArticlesButPostsNoDigest() {
        runBlocking { settings.setNotificationsEnabled(false) }
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
        )
        awaitTimeline()

        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

        // The fetch is not gated on notifications; only the notification is.
        assertEquals(1, runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size })
        assertTrue("no digest should be posted", digests().isEmpty())
    }

    @Test
    fun refreshFromFeedDetailStoresTheArticlesAndReportsTheSameSummary() {
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(
                servedItem("served-1", "Served article one", "https://served.example/1", hoursAgo = 3),
                servedItem("served-2", "Served article two", "https://served.example/2", hoursAgo = 1),
            ),
        )
        openFeedDetail()

        // FeedDetail's third row is "3 Refresh now".
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithText("3 Refresh now").assertIsDisplayed()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("2 new · 0 failed"), timeoutMillis = 10_000)
        assertEquals(
            listOf("Served article two", "Served article one"),
            runBlocking {
                repository.observeTimeline(ArticleFilter.ALL, null, null).first().map { it.article.title }
            },
        )
    }

    @Test
    fun subscribingFromTheAddFeedScreenFetchesTheRealDocumentAndPersistsTheFeed() {
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(
                servedItem("served-1", "Served article one", "https://served.example/1", hoursAgo = 3),
                servedItem("served-2", "Served article two", "https://served.example/2", hoursAgo = 1),
            ),
            etag = "\"v1\"",
        )
        awaitTimeline()
        openAddFeed()

        // Type the served URL and OK discovers the real feed through the real
        // fetcher+parser, then opens the preview with the parsed metadata.
        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performTextInput(network.feedUrl())
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Served Feed"), timeoutMillis = 10_000)
        // The description came out of the served document, not a stub.
        composeRule.onNodeWithText("A served feed").assertIsDisplayed()

        // The preview's first action is Subscribe.
        composeRule.onNodeWithText("Subscribe", substring = true).assertIsDisplayed()
        // Subscribing kicks off a real refreshFeed, so serve the document that fetch asks for.
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(
                servedItem("served-3", "Subscribed article", "https://served.example/3"),
            ),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // Subscribe pops back to Add feed, which is where the preview was opened from.
        // The URL is still in the field, so wait for the header rather than the
        // placeholder, which only shows while the field is empty.
        composeRule.waitUntilExactlyOneExists(
            hasText("Add feed"),
            timeoutMillis = 10_000,
        )

        // The row is stored from the preview before the subscription's fetch finishes.
        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("Served Feed", feed.title)
        assertEquals("A served feed", feed.description)
        assertEquals(network.feedUrl(), feed.feedUrl)

        // The subscription's first fetch lands the served article on the timeline.
        goBack()
        goBack()
        composeRule.waitUntilExactlyOneExists(
            hasText("Subscribed article"),
            timeoutMillis = 10_000,
        )
        assertEquals(
            listOf("Subscribed article"),
            runBlocking {
                repository.observeTimeline(ArticleFilter.ALL, null, null).first().map { it.article.title }
            },
        )
    }

    @Test
    fun aFeedThatReturnsNoItemsIsMarkedFailingRatherThanWipingTheFeed() {
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
        )
        awaitTimeline()
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

        // A channel that parses but carries no items is a server-side fault, and silently
        // keeping the feed healthy would hide it. The fetch itself succeeded, so the
        // summary reports it as an update; the failing marker is on the feed row and on
        // the timeline's failing-feeds banner.
        network.enqueueFeed(title = "Served Feed", items = emptyList())
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 10_000)

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("error", feed.lastResult)
        assertEquals("Feed returned no items", feed.errorMessage)
        // The article already fetched is still there.
        assertEquals(1, runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size })
    }

    // --- helpers -------------------------------------------------------------------

    /**
     * A served item whose `pubDate` is a real offset from the *injected* clock rather than
     * a fixed date, for two reasons. The relative-time column then reads a fixed "0m" or
     * "3h" on every run; and two items sharing a timestamp would order on `firstSeenAt`
     * instead, which would make the newest-first assertions above vacuous.
     */
    private fun servedItem(
        guid: String,
        title: String,
        link: String,
        hoursAgo: Long = 0L,
    ) = MockFeedNetworkRule.FeedItem(
        title = title,
        link = link,
        guid = guid,
        pubDate = RFC_1123.format(
            Instant.ofEpochMilli(clock.millis()).minus(hoursAgo, ChronoUnit.HOURS)
                .atZone(ZoneOffset.UTC),
        ),
    )

    private fun subscribeServedFeed() {
        val url = network.feedUrl()
        runBlocking {
            val feedId = repository.addFeed(
                title = "Served Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            // Mark the row as "fetched once" so the ETag bookkeeping under test starts
            // from a realistic state rather than a null ETag.
            repository.upsertFeed(repository.getFeed(feedId)!!.copy(etag = "\"v0\""))
        }
    }

    private fun awaitTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
    }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openFeeds() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Served Feed", substring = true), timeoutMillis = 5_000)
    }

    private fun openFeedDetail() {
        openFeeds()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Name: Served Feed", substring = true),
            timeoutMillis = 5_000,
        )
    }

    private fun openMore() {
        awaitTimeline()
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openAddFeed() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("URL: ", substring = true), timeoutMillis = 5_000)
    }

    private fun digests(): List<Pair<Int, Int>> = (notifier as FakeArticleNotifier).digests

    private companion object {
        val RFC_1123: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
    }
}
