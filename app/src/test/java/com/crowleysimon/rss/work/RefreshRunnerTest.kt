package com.crowleysimon.rss.work

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.testSettingsStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RefreshRunnerTest {
    private lateinit var context: Context
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository
    private lateinit var settings: SettingsStore
    private lateinit var settingsScope: CoroutineScope

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private class FakeFetcher : FeedFetcher {
        private val results = mutableMapOf<String, FetchResult>()
        fun set(url: String, result: FetchResult) {
            results[url] = result
        }

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            results[url] ?: FetchResult(status = 500, body = null, etag = null, lastModified = null)
    }

    private class FakeParser : FeedParser {
        var feed: ParsedFeed = ParsedFeed("Parsed", null, null, null, emptyList())
        override suspend fun parse(xml: String): ParsedFeed = feed
    }

    private class RecordingNotifier : ArticleNotifier {
        val digests = mutableListOf<Pair<Int, Int>>()
        override fun notifyDigest(newArticles: Int, feedCount: Int) {
            digests += newArticles to feedCount
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        settingsScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
        settings = testSettingsStore(context, settingsScope)
    }

    @After
    fun tearDown() {
        database.close()
        settingsScope.cancel()
    }

    private fun runner(
        fetcher: FeedFetcher,
        parser: FeedParser,
        notifier: ArticleNotifier,
    ): RefreshRunner = RefreshRunner(repository, fetcher, parser, notifier, settings, clock)

    @Test
    fun `new articles are stored and a digest is posted`() = runTest {
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://example.com/feed", FetchResult(200, "<rss/>", "\"v1\"", null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Example",
                "https://example.com",
                null,
                null,
                listOf(
                    ParsedArticle("g1", "One", null, "https://example.com/1", 1_000, "<p>One</p>", null),
                    ParsedArticle("g2", "Two", null, "https://example.com/2", 2_000, "<p>Two</p>", null),
                ),
            )
        }
        val notifier = RecordingNotifier()

        val summary = runner(fetcher, parser, notifier).refreshAll()

        assertEquals(2, summary.newArticles)
        assertEquals(0, summary.failedFeeds)
        assertEquals(2, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
        assertEquals(listOf(2 to 1), notifier.digests)
        val feed = repository.observeFeeds().first().single()
        assertEquals("\"v1\"", feed.etag)
        assertEquals("success", feed.lastResult)
    }

    @Test
    fun `empty existing feed persists error and counts as failed refresh`() = runTest {
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply { set("https://example.com/feed", FetchResult(200, "<rss/>", null, null)) }
        val parser = FakeParser().apply {
            feed = ParsedFeed("Example", null, null, null, listOf(ParsedArticle("g1", "One", null, "https://example.com/1", 1_000, "<p>One</p>", null)))
        }
        runner(fetcher, parser, RecordingNotifier()).refreshAll()
        parser.feed = parser.feed.copy(articles = emptyList())
        assertEquals(RefreshSummary(newArticles = 0, failedFeeds = 1), runner(fetcher, parser, RecordingNotifier()).refreshAll())
        assertEquals("error", repository.observeFeeds().first().single().lastResult)
    }

    @Test
    fun `digest counts only feeds that produced new articles`() = runTest {
        repository.addFeed("Quiet", "https://quiet.example/feed", null, null, null, null)
        repository.addFeed("Busy", "https://busy.example/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://quiet.example/feed", FetchResult(304, null, "\"v1\"", null))
            set("https://busy.example/feed", FetchResult(200, "<rss/>", "\"v2\"", null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Busy",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, "https://busy.example/1", 1_000, "<p>One</p>", null)),
            )
        }
        val notifier = RecordingNotifier()

        val summary = runner(fetcher, parser, notifier).refreshAll()

        assertEquals(1, summary.newArticles)
        assertEquals(listOf(1 to 1), notifier.digests)
    }

    @Test
    fun `new articles are stored without a digest when notifications are disabled`() = runTest {
        settings.setNotificationsEnabled(false)
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://example.com/feed", FetchResult(200, "<rss/>", "\"v1\"", null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Example",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, "https://example.com/1", 1_000, "<p>One</p>", null)),
            )
        }
        val notifier = RecordingNotifier()

        val summary = runner(fetcher, parser, notifier).refreshAll()

        assertEquals(1, summary.newArticles)
        assertEquals(1, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
        assertTrue(notifier.digests.isEmpty())
    }

    @Test
    fun `per-feed refresh does not post a digest when notifications are disabled`() = runTest {
        settings.setNotificationsEnabled(false)
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://example.com/feed", FetchResult(200, "<rss/>", "\"v1\"", null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Example",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, "https://example.com/1", 1_000, "<p>One</p>", null)),
            )
        }
        val notifier = RecordingNotifier()

        val summary = runner(fetcher, parser, notifier).refreshFeed(feedId)

        assertEquals(1, summary.newArticles)
        assertTrue(notifier.digests.isEmpty())
    }

    @Test
    fun `304 posts nothing and keeps the feed`() = runTest {
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://example.com/feed", FetchResult(304, null, "\"v1\"", null))
        }
        val notifier = RecordingNotifier()

        val summary = runner(fetcher, FakeParser(), notifier).refreshAll()

        assertEquals(0, summary.newArticles)
        assertEquals(0, summary.failedFeeds)
        assertTrue(notifier.digests.isEmpty())
    }

    @Test
    fun `a failing feed does not stop the refresh`() = runTest {
        repository.addFeed("Broken", "https://broken.example/feed", null, null, null, null)
        repository.addFeed("Good", "https://good.example/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://good.example/feed", FetchResult(200, "<rss/>", null, null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Good",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, null, 1_000, "<p>One</p>", null)),
            )
        }

        val summary = runner(fetcher, parser, RecordingNotifier()).refreshAll()

        assertEquals(1, summary.newArticles)
        assertEquals(1, summary.failedFeeds)
        val broken = repository.observeFeeds().first().first { it.title == "Broken" }
        assertEquals("error", broken.lastResult)
    }

    @Test
    fun `concurrent refreshes do not overlap and store one set of articles and one digest`() = runTest {
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        var activeFetches = 0
        var maxActiveFetches = 0
        val fetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult {
                activeFetches++
                maxActiveFetches = maxOf(maxActiveFetches, activeFetches)
                delay(50)
                activeFetches--
                return FetchResult(200, "<rss/>", "\"v1\"", null)
            }
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Example",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, "https://example.com/1", 1_000, "<p>One</p>", null)),
            )
        }
        val notifier = RecordingNotifier()
        val runner = runner(fetcher, parser, notifier)

        val first = async { runner.refreshAll() }
        val second = async { runner.refreshAll() }
        val summaries = listOf(first.await(), second.await())

        assertEquals(1, maxActiveFetches)
        assertEquals(1, summaries.sumOf { it.newArticles })
        assertEquals(1, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
        assertEquals(listOf(1 to 1), notifier.digests)
    }

    @Test
    fun `re-fetching updates instead of duplicating and preserves read state`() = runTest {
        repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val fetcher = FakeFetcher().apply {
            set("https://example.com/feed", FetchResult(200, "<rss/>", null, null))
        }
        val parser = FakeParser().apply {
            feed = ParsedFeed(
                "Example",
                null,
                null,
                null,
                listOf(ParsedArticle("g1", "One", null, null, 1_000, "<p>One</p>", null)),
            )
        }
        val runner = runner(fetcher, parser, RecordingNotifier())

        runner.refreshAll()
        val articleId = repository.observeTimeline(ArticleFilter.ALL, null, null).first().single().article.id
        repository.setRead(articleId, true)

        val summary = runner.refreshAll()

        assertEquals(0, summary.newArticles)
        assertEquals(1, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
        assertTrue(repository.observeArticle(articleId).first()!!.read)
    }
}
