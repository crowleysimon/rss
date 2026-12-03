package com.crowleysimon.rss.testing

import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.network.HttpFeedFetcher
import com.crowleysimon.rss.work.Refresher
import com.crowleysimon.rss.work.RefreshSummary
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.rules.ExternalResource

/**
 * The seam that lets a test put the *real* [HttpFeedFetcher], the *real*
 * [RssParserFeedParser] and the *real* refresh pipeline behind the Hilt graph, with
 * a [MockWebServer] as the only fake. Fakes at the fetcher boundary are fine for
 * "does the UI call refresh", but they cannot answer "does a real RSS document end
 * up in Room with its title, link and guid intact, and does the digest count it",
 * which is the question the service tier is here to ask.
 *
 * `TestBindingsModule` resolves these three lazily, on every call, so install order
 * never matters: a test can swap them in from `@Before` even though the Compose rule
 * has already launched `MainActivity`. Uninstalled (the default for every other test)
 * each one falls back to the cheap stub, so nothing else in the suite is affected.
 */
object TestFeedNetwork {
    @Volatile
    private var fetcher: FeedFetcher? = null

    @Volatile
    private var parser: FeedParser? = null

    @Volatile
    private var refresher: Refresher? = null

    @Volatile
    private var searchClient: FeedSearchClient? = null

    /** The installed fetcher, or the stub's answer when nothing is installed. */
    suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult? =
        fetcher?.fetch(url, etag, lastModified)

    suspend fun parse(xml: String): ParsedFeed? = parser?.parse(xml)

    suspend fun refreshAll(): RefreshSummary? = refresher?.refreshAll()

    suspend fun refreshFeed(feedId: String): RefreshSummary? = refresher?.refreshFeed(feedId)

    /** The installed search client's results, or null when no client is installed. */
    suspend fun search(query: String): List<FeedSearchResult>? = searchClient?.search(query)

    internal fun install(
        fetcher: FeedFetcher = HttpFeedFetcher(OkHttpClient()),
        parser: FeedParser = RssParserFeedParser(),
        refresher: Refresher? = null,
    ) {
        this.fetcher = fetcher
        this.parser = parser
        this.refresher = refresher
    }

    internal fun installRefresher(refresher: Refresher) {
        this.refresher = refresher
    }

    /**
     * Puts a real (or scripted) search client behind the Hilt graph. Pass the real
     * client pointed at a MockWebServer when the test wants the wire format; pass a
     * [FakeFeedSearchClient] when it only wants a canned result list.
     */
    internal fun installSearchClient(client: FeedSearchClient) {
        searchClient = client
    }

    internal fun uninstall() {
        fetcher = null
        parser = null
        refresher = null
        searchClient = null
    }
}

/**
 * Owns a [MockWebServer] for one test and wires the real fetcher and parser into the
 * Hilt graph for its duration. Teardown runs even when the test body throws, so a red
 * test cannot leak a MockWebServer-backed graph into the next class in the run.
 */
class MockFeedNetworkRule : ExternalResource() {
    private lateinit var server: MockWebServer

    override fun before() {
        server = MockWebServer().apply { start() }
        TestFeedNetwork.install()
    }

    override fun after() {
        TestFeedNetwork.uninstall()
        if (::server.isInitialized) server.shutdown()
    }

    /**
     * Puts a real [com.crowleysimon.rss.work.RefreshRunner] (real fetcher, real parser,
     * real Room, real settings) on the graph, so the "Refresh now" and Call keys in the
     * UI run the actual service pipeline rather than a stub.
     */
    fun useRealRefresher(refresher: Refresher) = TestFeedNetwork.installRefresher(refresher)

    fun feedUrl(path: String = "/feed.xml"): String = server.url(path).toString()

    /** A complete RSS 2.0 document the real parser accepts. */
    fun enqueueFeed(
        title: String,
        items: List<FeedItem>,
        status: Int = 200,
        etag: String? = null,
    ) {
        server.enqueue(feedResponse(title, items, status, etag))
    }

    /**
     * The same document, but the response body only completes after [delayMillis]. Used to
     * hold a real refresh in flight so a re-entry guard can be observed.
     */
    fun enqueueFeedDelayed(
        title: String,
        items: List<FeedItem>,
        delayMillis: Long,
        status: Int = 200,
        etag: String? = null,
    ) {
        server.enqueue(
            feedResponse(title, items, status, etag)
                .setBodyDelay(delayMillis, java.util.concurrent.TimeUnit.MILLISECONDS),
        )
    }

    /** How many requests the server has received in this test. */
    fun requestCount(): Int = server.requestCount

    private fun feedResponse(
        title: String,
        items: List<FeedItem>,
        status: Int = 200,
        etag: String? = null,
    ): MockResponse {
        val itemXml = items.joinToString("\n") { item ->
            """
            <item>
              <title>${item.title}</title>
              <link>${item.link}</link>
              <guid>${item.guid}</guid>
              <pubDate>${item.pubDate}</pubDate>
              <description><![CDATA[<p>${item.body}</p>]]></description>
            </item>
            """.trimIndent()
        }
        return MockResponse()
            .setResponseCode(status)
            .apply { if (etag != null) addHeader("ETag", etag) }
            .setBody(
                """
                <?xml version="1.0"?>
                <rss version="2.0">
                  <channel>
                    <title>$title</title>
                    <link>https://example.com</link>
                    <description>A served feed</description>
                    $itemXml
                  </channel>
                </rss>
                """.trimIndent(),
            )
    }

    fun enqueueNotModified() {
        server.enqueue(MockResponse().setResponseCode(304))
    }

    /** Discards every request recorded so far, so the next [takeConditionalRequest] is a new one. */
    fun drainRequests() {
        val deadline = System.currentTimeMillis() + REQUEST_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            server.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) ?: return
        }
    }

    /**
     * The `If-None-Match` header of the next request that carried one, or null. Proves the
     * ETag a previous response carried was stored and replayed, rather than the assertion
     * inferring it from the 304 alone. Pair with [drainRequests] so a stale request from an
     * earlier refresh in the same test cannot be mistaken for the conditional one.
     */
    fun takeConditionalRequest(): String? {
        val deadline = System.currentTimeMillis() + REQUEST_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val request = server.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) ?: return null
            request.getHeader("If-None-Match")?.let { return it }
        }
        return null
    }

    private companion object {
        const val REQUEST_TIMEOUT_MS = 2_000L
    }

    fun enqueueStatus(status: Int) {
        server.enqueue(MockResponse().setResponseCode(status))
    }

    data class FeedItem(
        val title: String,
        val link: String,
        val guid: String,
        val pubDate: String,
        val body: String = "Body text",
    )
}
