package com.crowleysimon.rss.feed

import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FetchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedDiscoveryTest {
    @Test
    fun `findFeedUrl resolves relative rss and atom alternate links`() {
        val html = """
            <html><head>
              <link rel="stylesheet" href="/style.css" />
              <link rel="alternate" type="application/rss+xml" href="/rss/index.xml" />
            </head></html>
        """.trimIndent()
        assertEquals(
            "https://example.com/rss/index.xml",
            FeedAlternateProbe.findFeedUrl(html, "https://example.com/blog/"),
        )
    }

    @Test
    fun `discover returns direct feed when url is already rss`() = runTest {
        val fetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?) =
                FetchResult(200, "<rss/>", null, null)
        }
        val parser = object : FeedParser {
            override suspend fun parse(xml: String) = ParsedFeed("Direct", "https://example.com", null, null, emptyList())
        }
        val discovered = FeedDiscovery(fetcher, parser).discover("https://example.com/feed.xml")
        assertEquals("https://example.com/feed.xml", discovered?.feedUrl)
        assertEquals("Direct", discovered?.parsed?.title)
    }

    @Test
    fun `discover falls back to html alternate link and parses discovered feed`() = runTest {
        val fetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?) = when (url) {
                "https://example.com" -> FetchResult(
                    200,
                    """<html><head><link rel="alternate" type="application/atom+xml" href="/atom.xml"></head></html>""",
                    null,
                    null,
                )
                "https://example.com/atom.xml" -> FetchResult(200, "<feed/>", null, null)
                else -> FetchResult(404, null, null, null)
            }
        }
        val parser = object : FeedParser {
            override suspend fun parse(xml: String): ParsedFeed {
                if (xml.contains("<html")) error("not xml feed")
                return ParsedFeed("Atom Blog", "https://example.com", "Desc", null, emptyList())
            }
        }
        val discovered = FeedDiscovery(fetcher, parser).discover("https://example.com")
        assertEquals("https://example.com/atom.xml", discovered?.feedUrl)
        assertEquals("Atom Blog", discovered?.parsed?.title)
    }

    @Test
    fun `discover returns null when neither direct nor html link succeeds`() = runTest {
        val fetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?) =
                FetchResult(200, "<html><body>No feed here</body></html>", null, null)
        }
        val parser = object : FeedParser {
            override suspend fun parse(xml: String): ParsedFeed = error("not a feed")
        }
        assertNull(FeedDiscovery(fetcher, parser).discover("https://example.com"))
    }
}
