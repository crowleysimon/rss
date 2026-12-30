package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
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
import com.crowleysimon.rss.testing.robots.RssAppRobot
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
    val app = RssAppRobot()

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

    private var fetchedBefore: Long = 0L

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
        fetchedBefore = clock.millis()
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        network.useRealRefresher(realRunner())
    }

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
        app.timeline.awaitLoaded()

        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("2 new · 0 failed"), timeoutMillis = 10_000)

        app.timeline.awaitArticle("Served article one", timeoutMillis = 10_000)
        app.composeRule.onNodeWithText("Served article one").assertIsDisplayed()
        app.composeRule.onNodeWithText("Served article two").assertIsDisplayed()
        assertEquals(
            "one feed label per article row",
            2,
            app.composeRule.onAllNodesWithText("Served Feed").fetchSemanticsNodes().size,
        )
        app.composeRule.onNodeWithText("3h").assertIsDisplayed()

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

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("Served Feed", feed.title)
        assertEquals("\"v1\"", feed.etag)
        assertEquals("success", feed.lastResult)
        val fetchedAt = feed.lastFetchedAt
        assertNotNull("the feed should record a fetch time", fetchedAt)
        assertTrue(
            "lastFetchedAt $fetchedAt should be between setUp and now",
            fetchedAt in fetchedBefore..clock.millis(),
        )

        assertEquals(listOf(2 to 1), digests())
    }

    @Test
    fun aSecondCallWhileTheFirstRefreshIsRunningIsIgnored() {
        subscribeServedFeed()
        network.enqueueFeedDelayed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
            delayMillis = 1_500,
            etag = "\"v1\"",
        )
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
            etag = "\"v1\"",
        )
        app.timeline.awaitLoaded()

        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("Refreshing…"), timeoutMillis = 5_000)
        app.dispatchKey(KeyEvent.KEYCODE_CALL)

        app.composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)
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
        app.timeline.awaitLoaded()
        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

        network.drainRequests()

        network.enqueueNotModified()
        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("0 new · 0 failed"), timeoutMillis = 10_000)

        val conditional = network.takeConditionalRequest()
        assertEquals("\"v7\"", conditional)

        assertEquals(1, runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size })
        assertEquals("notModified", runBlocking { repository.activeFeeds().single().lastResult })
        assertEquals(listOf(1 to 1), digests())
    }

    @Test
    fun aFailingFeedReportsItsHttpStatusOnTheTimelineAndInTheFeedList() {
        subscribeServedFeed()
        network.enqueueStatus(503)
        app.timeline.awaitLoaded()

        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("0 new · 1 failed"), timeoutMillis = 10_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 10_000)
        app.composeRule.onNodeWithText("1 feed failing").assertIsDisplayed()

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("error", feed.lastResult)
        assertEquals("HTTP 503", feed.errorMessage)

        openFeeds()
        app.composeRule.waitUntilExactlyOneExists(hasText("HTTP 503"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("HTTP 503").assertIsDisplayed()
    }

    @Test
    fun refreshWithNotificationsDisabledStoresTheArticlesButPostsNoDigest() {
        runBlocking { settings.setNotificationsEnabled(false) }
        subscribeServedFeed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-1", "Served article one", "https://served.example/1")),
        )
        app.timeline.awaitLoaded()

        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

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

        app.pressKeys(Key.DirectionDown, 2)
        app.composeRule.onNodeWithText("3 Refresh now").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilExactlyOneExists(hasText("2 new · 0 failed"), timeoutMillis = 10_000)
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
        app.timeline.awaitLoaded()
        app.timeline.openMore().openAddFeed()

        app.composeRule.onNode(hasSetTextAction()).performTextInput(network.feedUrl())
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Served Feed"), timeoutMillis = 10_000)
        app.composeRule.onNodeWithText("A served feed").assertIsDisplayed()

        app.composeRule.onNodeWithText("Subscribe", substring = true).assertIsDisplayed()
        network.enqueueFeed(
            title = "Served Feed",
            items = listOf(servedItem("served-3", "Subscribed article", "https://served.example/3")),
        )
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 10_000)

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("Served Feed", feed.title)
        assertEquals("A served feed", feed.description)
        assertEquals(network.feedUrl(), feed.feedUrl)

        app.goBack()
        app.goBack()
        app.timeline.awaitArticle("Subscribed article", timeoutMillis = 10_000)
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
        app.timeline.awaitLoaded()
        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 new · 0 failed"), timeoutMillis = 10_000)

        network.enqueueFeed(title = "Served Feed", items = emptyList())
        app.dispatchKey(KeyEvent.KEYCODE_CALL)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 10_000)

        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("error", feed.lastResult)
        assertEquals("Feed returned no items", feed.errorMessage)
        assertEquals(1, runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size })
    }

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
            repository.upsertFeed(repository.getFeed(feedId)!!.copy(etag = "\"v0\""))
        }
    }

    private fun openFeeds() {
        app.timeline.awaitLoaded()
        app.timeline.openMore().openFeeds(feedTitle = "Served Feed")
    }

    private fun openFeedDetail() {
        openFeeds()
        app.feeds.openSelectedFeed("Served Feed")
    }

    private fun digests(): List<Pair<Int, Int>> = (notifier as FakeArticleNotifier).digests

    private companion object {
        val RFC_1123: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
    }
}
