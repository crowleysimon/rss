package com.crowleysimon.rss.ui.screens.preview

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.FeedEntity
import com.crowleysimon.rss.data.RssDao
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.FeedDiscovery
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.work.RefreshSummary
import com.crowleysimon.rss.work.Refresher
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedPreviewViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    /** Records every URL discovery asks for and answers with [status]/[body]. */
    private class RecordingFetcher(
        private val status: Int = 200,
        private val body: String? = "<rss/>",
    ) : FeedFetcher {
        val urls = mutableListOf<String>()

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult {
            urls += url
            return FetchResult(status = status, body = body, etag = null, lastModified = null)
        }
    }

    /** A parser that always answers [feed] or throws when it is null. */
    private class StubParser(private val feed: ParsedFeed?) : FeedParser {
        override suspend fun parse(xml: String): ParsedFeed = feed ?: error("not a feed")
    }

    private class RecordingRefresher : Refresher {
        val refreshed = mutableListOf<String>()

        override suspend fun refreshAll(): RefreshSummary = RefreshSummary(newArticles = 0, failedFeeds = 0)

        override suspend fun refreshFeed(feedId: String): RefreshSummary {
            refreshed += feedId
            return RefreshSummary(newArticles = 0, failedFeeds = 0)
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun viewModel(
        fetcher: FeedFetcher = RecordingFetcher(),
        parser: FeedParser = StubParser(feed()),
        refresher: Refresher = RecordingRefresher(),
        repo: RssRepository = repository,
    ): FeedPreviewViewModel = FeedPreviewViewModel(
        repository = repo,
        discovery = FeedDiscovery(fetcher, parser),
        refresher = refresher,
    )

    private fun feed(
        title: String = "Live Title",
        description: String? = "Live desc",
        articles: Int = 0,
    ) = ParsedFeed(
        title = title,
        siteUrl = "https://example.com",
        description = description,
        iconUrl = "https://example.com/icon.png",
        articles = List(articles) { index ->
            ParsedArticle(
                guid = "guid-$index",
                title = "Article $index",
                author = null,
                link = "https://example.com/$index",
                publishedAt = null,
                contentHtml = null,
                imageUrl = null,
            )
        },
    )

    @Test
    fun `load enriches metadata and article count from live discovery when parsed is null`() = runTest {
        val viewModel = viewModel(
            fetcher = RecordingFetcher(),
            parser = StubParser(feed(articles = 2)),
        )

        viewModel.load(FeedPreviewArgs(feedUrl = "https://example.com/rss", title = "Search Title"))

        assertEquals("Search Title", viewModel.title.value)
        assertEquals("Live desc", viewModel.description.value)
        assertEquals("https://example.com", viewModel.siteUrl.value)
        assertEquals(2, viewModel.articleCount.value)
        assertFalse(viewModel.loading.value)
        assertFalse(viewModel.unreachable.value)
    }

    @Test
    fun `load sets unreachable when live discovery returns null`() = runTest {
        val viewModel = viewModel(
            fetcher = RecordingFetcher(status = 404, body = null),
        )

        viewModel.load(FeedPreviewArgs(feedUrl = "https://broken.example/rss"))

        assertFalse(viewModel.loading.value)
        assertTrue(viewModel.unreachable.value)
    }

    @Test
    fun `load skips network discovery when parsed is already provided`() = runTest {
        val fetcher = RecordingFetcher()
        val parsed = feed(articles = 3)
        val viewModel = viewModel(fetcher = fetcher, parser = StubParser(parsed))

        viewModel.load(FeedPreviewArgs(feedUrl = "https://example.com/rss", parsed = parsed))

        assertTrue(fetcher.urls.isEmpty())
        assertEquals(3, viewModel.articleCount.value)
        assertEquals("Live Title", viewModel.title.value)
        assertFalse(viewModel.loading.value)
        assertFalse(viewModel.unreachable.value)
    }

    @Test
    fun `existingFeedId matches subscribed feed across normalized url differences`() = runTest {
        val id = repository.addFeed(
            title = "Existing",
            feedUrl = "https://example.com/feed",
            siteUrl = null,
            description = null,
            iconUrl = null,
            folderId = null,
        )
        val viewModel = viewModel()

        viewModel.load(
            FeedPreviewArgs(feedUrl = "HTTPS://EXAMPLE.COM/feed/", parsed = feed()),
        )

        assertEquals(id, viewModel.existingFeedId.first { it != null })
    }

    @Test
    fun `subscribe inserts feed, triggers refresh, and prevents normalized duplicates`() = runTest {
        val refresher = RecordingRefresher()
        val viewModel = viewModel(refresher = refresher)
        viewModel.load(
            FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = feed()),
        )

        var reported: Pair<String, Boolean>? = null
        viewModel.subscribe { feedId, alreadySubscribed -> reported = feedId to alreadySubscribed }

        val feeds = repository.observeFeeds().first { it.isNotEmpty() }
        val id = feeds.single().id
        assertEquals(id to false, reported)
        assertEquals(listOf(id), refresher.refreshed)

        viewModel.load(
            FeedPreviewArgs(feedUrl = "HTTPS://EXAMPLE.COM/feed/", parsed = feed()),
        )
        var second: Pair<String, Boolean>? = null
        viewModel.subscribe { feedId, alreadySubscribed -> second = feedId to alreadySubscribed }

        assertEquals(id to true, second)
        assertEquals(1, repository.observeFeeds().first().size)
    }

    @Test
    fun `subscribe stores a host title when the feed title is blank`() = runTest {
        val viewModel = viewModel(parser = StubParser(feed(title = "")))
        viewModel.load(FeedPreviewArgs(feedUrl = "https://example.com/feed"))

        viewModel.subscribe { _, _ -> }

        val feed = repository.observeFeeds().first { it.isNotEmpty() }.single()
        assertEquals("example.com", feed.title)
    }

    @Test
    fun `two subscribe calls fired before either completes add only one feed`() = runTest {
        // Suspend inside the canonical insert transaction so the calls genuinely overlap.
        // Re-entry suppression is still the UI contract, with the unique persisted key
        // both have passed the old existence check. Canonical persistence closes that race.
        val gate = CompletableDeferred<Unit>()
        val delegate = database.rssDao()
        val gatedDao = object : RssDao by delegate {
            override suspend fun insertFeedIfAbsent(feed: FeedEntity): Boolean {
                gate.await()
                return delegate.insertFeedIfAbsent(feed)
            }
        }
        val refresher = RecordingRefresher()
        val repo = RssRepository(gatedDao, clock)
        val viewModel = viewModel(repo = repo, refresher = refresher)
        viewModel.load(
            FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = feed()),
        )

        val inserted = mutableListOf<String>()
        var alreadySubscribed = 0
        val report: (String, Boolean) -> Unit = { feedId, already ->
            if (already) {
                alreadySubscribed++
            } else {
                inserted += feedId
            }
        }
        viewModel.subscribe(report)
        viewModel.subscribe(report)

        gate.complete(Unit)

        assertEquals(1, repo.activeFeeds().size)
        assertEquals(1, inserted.size)
        assertEquals(0, alreadySubscribed)
        assertEquals(inserted, refresher.refreshed)
    }

    @Test
    fun `compact counts round to one decimal and drop a trailing zero`() {
        assertEquals("1.5M", formatCompactCount(1_455_936))
        assertEquals("12.4K", formatCompactCount(12_400))
        assertEquals("850", formatCompactCount(850))
        assertEquals("2M", formatCompactCount(2_000_000))
    }
}
