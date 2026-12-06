package com.crowleysimon.rss.ui.screens.addfeed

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
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AddFeedViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private class FakeFetcher(
        private val status: Int = 200,
        private val body: String? = RSS,
    ) : FeedFetcher {
        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            FetchResult(
                status = status,
                body = if (status in 200..299) body else null,
                etag = null,
                lastModified = null,
            )
    }

    /** Serves a body per URL, so a website and its alternate feed can differ. */
    private class MapFetcher(private val bodies: Map<String, String>) : FeedFetcher {
        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            bodies[url]?.let { FetchResult(status = 200, body = it, etag = null, lastModified = null) }
                ?: FetchResult(status = 404, body = null, etag = null, lastModified = null)
    }

    private class ThrowingDao(private val delegate: RssDao) : RssDao by delegate {
        override suspend fun getFeedByUrl(url: String): FeedEntity? = error("boom")

        override suspend fun insertFeedIfAbsent(feed: FeedEntity): Boolean = error("boom")
    }

    /**
     * Answers the first query only when the test releases it, and keeps answering
     * even after the caller is cancelled. A real provider cannot be forced to
     * ignore cancellation, but a response already on the wire can still land after
     * the app has moved on; that is the race the generation guard exists for.
     */
    private class GatedSearchClient : FeedSearchClient {
        val oldStarted = CompletableDeferred<Unit>()
        val oldRelease = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        val newRelease = CompletableDeferred<Unit>()

        override suspend fun search(query: String): List<FeedSearchResult> =
            if (query == "old") {
                oldStarted.complete(Unit)
                withContext(NonCancellable) { oldRelease.await() }
                listOf(result("Old result", "https://old.example/feed"))
            } else {
                newStarted.complete(Unit)
                withContext(NonCancellable) { newRelease.await() }
                listOf(result("New result", "https://new.example/feed"))
            }
    }

    /** Holds discovery for each URL until the test releases it. */
    private class GatedDiscoveryFetcher(private val bodies: Map<String, String?>) : FeedFetcher {
        val started = bodies.keys.associateWith { CompletableDeferred<Unit>() }
        val release = bodies.keys.associateWith { CompletableDeferred<Unit>() }

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult {
            started[url]?.complete(Unit)
            release[url]?.let { withContext(NonCancellable) { it.await() } }
            val body = bodies[url]
                ?: return FetchResult(status = 404, body = null, etag = null, lastModified = null)
            return FetchResult(status = 200, body = body, etag = null, lastModified = null)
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
        fetcher: FeedFetcher = FakeFetcher(),
        parser: FeedParser = FakeParser(),
        searchClient: FeedSearchClient = FakeFeedSearchClient(),
    ): AddFeedViewModel = AddFeedViewModel(
        repository = repository,
        discovery = FeedDiscovery(fetcher, parser),
        searchClient = searchClient,
        importer = OpmlImporter(repository),
    )

    @Test
    fun `submitting keywords queries FeedSearchClient and marks subscribed feeds by normalized url`() = runTest {
        val existing = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        val client = FakeFeedSearchClient().apply {
            results = listOf(result("Example", "https://example.com/feed/"))
        }
        val viewModel = viewModel(searchClient = client)

        viewModel.setQuery("example")
        viewModel.submit()

        val items = viewModel.items.first { item -> item.any { it is AddFeedItem.Result } }
        assertEquals(listOf("example"), client.queries)
        val item = items.single() as AddFeedItem.Result
        assertEquals("Example", item.result.title)
        assertEquals(existing, item.subscribedFeedId)
    }

    @Test
    fun `submitting a direct feed url emits openPreview without calling FeedSearchClient`() = runTest {
        val client = FakeFeedSearchClient()
        val viewModel = viewModel(searchClient = client)
        viewModel.setQuery("https://example.com/feed")

        val args = async { viewModel.openPreview.first() }
        runCurrent()
        viewModel.submit()

        val preview = args.await()
        assertEquals("https://example.com/feed", preview.feedUrl)
        assertEquals("Example Feed", preview.title)
        assertEquals("A description", preview.description)
        assertEquals("https://example.com", preview.website)
        assertEquals("https://example.com/icon.png", preview.iconUrl)
        assertEquals("Example Feed", preview.parsed?.title)
        assertTrue(client.queries.isEmpty())
    }

    @Test
    fun `a resolved url clears the submitted state instead of reporting no results`() = runTest {
        val viewModel = viewModel()
        viewModel.setQuery("https://example.com/feed")

        val preview = async { viewModel.openPreview.first() }
        runCurrent()
        viewModel.submit()
        preview.await()
        advanceUntilIdle()

        // Back from the preview must show a clean form, not "No feeds found for
        // <url>": the URL resolved, so there is no failed search to report.
        assertEquals("", viewModel.submitted.value)
        assertTrue(viewModel.items.value.isEmpty())
        assertFalse(viewModel.searching.value)
    }

    @Test
    fun `submitting a scheme-less website url discovers html alternate feed and emits openPreview`() = runTest {
        val website = "https://theverge.example"
        val feedUrl = "$website/rss"
        val fetcher = MapFetcher(
            mapOf(
                website to """
                    <html><head>
                      <link rel="alternate" type="application/rss+xml" href="/rss">
                    </head></html>
                """.trimIndent(),
                feedUrl to RSS,
            ),
        )
        val viewModel = viewModel(fetcher = fetcher, parser = RssParserFeedParser())
        viewModel.setQuery("theverge.example")

        val args = async { viewModel.openPreview.first() }
        runCurrent()
        viewModel.submit()

        val preview = args.await()
        assertEquals(feedUrl, preview.feedUrl)
        assertEquals("Preview Feed", preview.title)
    }

    @Test
    fun submittedUrlThatCannotBeFetchedReportsLoadFailure() = runTest {
        val client = FakeFeedSearchClient().apply {
            results = listOf(result("Recovered", "https://recovered.example/feed"))
        }
        val viewModel = viewModel(fetcher = FakeFetcher(status = 304, body = null), searchClient = client)
        val url = "https://broken.example/feed"
        viewModel.setQuery(url)

        viewModel.submit()
        advanceUntilIdle()

        // A failed feed lookup is a fetch error, not a keyword search that ends in
        // "No feeds found for <url>" (and not the provider's unrelated recovery).
        assertEquals(UiText.Label(R.string.status_load_feed_failed, isError = true), viewModel.status.value)
        assertTrue("a failed URL lookup must not fall back to a keyword search", client.queries.isEmpty())
        assertTrue(viewModel.items.value.isEmpty())
        assertFalse(viewModel.searching.value)
    }

    @Test
    fun `a newer submit cancels a slower earlier search so stale results never overwrite`() = runTest {
        val client = GatedSearchClient()
        val viewModel = viewModel(searchClient = client)
        viewModel.setQuery("old")
        viewModel.submit()
        runCurrent()
        assertTrue(client.oldStarted.isCompleted)

        viewModel.setQuery("new")
        viewModel.submit()
        runCurrent()
        assertTrue(client.newStarted.isCompleted)

        // The older response lands last, after cancellation. It must be dropped and
        // must not clear the newer search's spinner.
        client.oldRelease.complete(Unit)
        runCurrent()
        assertTrue(viewModel.searching.value)
        assertFalse(viewModel.items.value.any { it is AddFeedItem.Result && it.result.title == "Old result" })

        client.newRelease.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.searching.value)
        val item = viewModel.items.value.single() as AddFeedItem.Result
        assertEquals("New result", item.result.title)
    }

    @Test
    fun `search failure emits Retry item and retrying succeeds`() = runTest {
        val client = FakeFeedSearchClient().apply { error = IOException("offline") }
        val viewModel = viewModel(searchClient = client)
        viewModel.setQuery("news")
        viewModel.submit()

        val failed = viewModel.items.first { it.singleOrNull() == AddFeedItem.Retry }
        assertEquals(listOf(AddFeedItem.Retry), failed)
        assertFalse(viewModel.searching.value)

        client.error = null
        client.results = listOf(result("Recovered", "https://recovered.example/feed"))
        viewModel.submit()

        val retried = viewModel.items.first { it.singleOrNull() is AddFeedItem.Result }
        assertEquals("Recovered", (retried.single() as AddFeedItem.Result).result.title)
    }

    @Test
    fun `a submitted search with no results reports an empty list`() = runTest {
        val client = FakeFeedSearchClient()
        val viewModel = viewModel(searchClient = client)
        viewModel.setQuery("nothing")

        viewModel.submit()

        val items = viewModel.items.first { it.singleOrNull() == AddFeedItem.Empty }
        assertEquals(listOf(AddFeedItem.Empty), items)
    }

    @Test
    fun `acceptSharedUrl resolves feed and emits openPreview without subscribing`() = runTest {
        val viewModel = viewModel()

        val args = async { viewModel.openPreview.first() }
        runCurrent()
        viewModel.acceptSharedUrl("https://example.com/feed")

        val preview = args.await()
        assertEquals("https://example.com/feed", preview.feedUrl)
        assertEquals("Example Feed", preview.title)
        assertEquals("https://example.com/feed", viewModel.query.value)
        assertTrue(repository.observeFeeds().first().isEmpty())
    }

    @Test
    fun `acceptSharedUrl that cannot be parsed reports a load failure`() = runTest {
        val viewModel = viewModel(fetcher = FakeFetcher(status = 304, body = null))

        viewModel.acceptSharedUrl("https://broken.example/feed")

        assertEquals(UiText.Label(R.string.status_load_feed_failed, isError = true), viewModel.status.value)
        assertTrue(repository.observeFeeds().first().isEmpty())
    }

    @Test
    fun `a submit during an in-flight share discovery emits only the newer preview`() = runTest {
        val oldUrl = "https://old.example/feed"
        val newUrl = "https://new.example/feed"
        val fetcher = GatedDiscoveryFetcher(mapOf(oldUrl to RSS, newUrl to RSS))
        val viewModel = viewModel(fetcher = fetcher)
        val previews = mutableListOf<FeedPreviewArgs>()
        val collector = launch { viewModel.openPreview.collect(previews::add) }
        runCurrent()

        val shared = launch { viewModel.acceptSharedUrl(oldUrl) }
        runCurrent()
        assertTrue(fetcher.started.getValue(oldUrl).isCompleted)

        viewModel.setQuery(newUrl)
        viewModel.submit()
        runCurrent()
        assertTrue(fetcher.started.getValue(newUrl).isCompleted)

        // The stale share lands after cancellation; it must not stack a second
        // preview on top of the one the newer submit is about to open.
        fetcher.release.getValue(oldUrl).complete(Unit)
        runCurrent()
        assertTrue("the stale share must not emit a preview", previews.isEmpty())

        fetcher.release.getValue(newUrl).complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(newUrl), previews.map { it.feedUrl })
        assertFalse(viewModel.items.value.any { it is AddFeedItem.Result })
        shared.join()
        collector.cancel()
    }

    @Test
    fun `a stale share failure does not overwrite the newer submit status`() = runTest {
        val oldUrl = "https://old.example/feed"
        val newUrl = "https://new.example/feed"
        val fetcher = GatedDiscoveryFetcher(mapOf(oldUrl to null, newUrl to RSS))
        val viewModel = viewModel(fetcher = fetcher)

        val shared = launch { viewModel.acceptSharedUrl(oldUrl) }
        runCurrent()
        assertTrue(fetcher.started.getValue(oldUrl).isCompleted)

        viewModel.setQuery(newUrl)
        viewModel.submit()
        runCurrent()
        assertTrue(fetcher.started.getValue(newUrl).isCompleted)
        assertEquals(UiText.Label(R.string.status_fetching), viewModel.status.value)

        // The stale share fails after the newer submit owns the status line; its
        // "Could not load feed" must not replace "Fetching…".
        fetcher.release.getValue(oldUrl).complete(Unit)
        runCurrent()
        assertEquals(UiText.Label(R.string.status_fetching), viewModel.status.value)

        fetcher.release.getValue(newUrl).complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.status.value)
        shared.join()
    }

    @Test
    fun `changing the query does not search`() = runTest {
        val client = FakeFeedSearchClient()
        val viewModel = viewModel(searchClient = client)

        viewModel.setQuery("verge")
        runCurrent()

        assertTrue(client.queries.isEmpty())
    }

    @Test
    fun `reporting a shared input error clears the query and marks the status as an error`() = runTest {
        val viewModel = viewModel()
        viewModel.setQuery("https://example.com/feed")

        viewModel.reportSharedInputError(R.string.addfeed_shared_url_invalid)

        assertEquals("", viewModel.query.value)
        assertEquals(UiText.Label(R.string.addfeed_shared_url_invalid, isError = true), viewModel.status.value)
    }

    @Test
    fun `opml import failure reports an error status`() = runTest {
        val importer = OpmlImporter(RssRepository(ThrowingDao(database.rssDao()), clock))
        val viewModel = AddFeedViewModel(
            repository = repository,
            discovery = FeedDiscovery(FakeFetcher(), FakeParser()),
            searchClient = FakeFeedSearchClient(),
            importer = importer,
        )

        viewModel.importOpml(
            "<opml><body><outline xmlUrl=\"https://example.com/feed\"/></body></opml>",
        )

        val status = viewModel.status.first { it != null }
        assertEquals(UiText.Label(R.string.status_import_failed, isError = true), status)
    }

    @Test
    fun `reporting an unreadable opml file sets a failure status`() = runTest {
        val viewModel = viewModel()

        viewModel.reportImportFailure()

        assertEquals(UiText.Label(R.string.status_import_failed, isError = true), viewModel.status.value)
    }

    private class FakeParser : FeedParser {
        override suspend fun parse(xml: String): ParsedFeed = ParsedFeed(
            title = "Example Feed",
            siteUrl = "https://example.com",
            description = "A description",
            iconUrl = "https://example.com/icon.png",
            articles = emptyList(),
        )
    }

    private companion object {
        val RSS = """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>Preview Feed</title>
                <link>https://preview.example</link>
                <description>A short description</description>
              </channel>
            </rss>
        """.trimIndent()

        fun result(title: String, feedUrl: String) = FeedSearchResult(
            feedUrl = feedUrl,
            title = title,
            description = null,
            website = null,
            iconUrl = null,
            subscribers = null,
        )
    }
}
