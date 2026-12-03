package com.crowleysimon.rss.feed

import com.prof18.rssparser.exception.RssParsingException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RssParserFeedParserTest {
    private val parser = RssParserFeedParser()

    private val rss = """
        <?xml version="1.0"?>
        <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
          <channel>
            <title>Example Feed</title>
            <link>https://example.com</link>
            <description>An example</description>
            <item>
              <title>First post</title>
              <link>https://example.com/1</link>
              <guid>post-1</guid>
              <pubDate>Thu, 10 Sep 2026 10:00:00 GMT</pubDate>
              <content:encoded><![CDATA[<p>Hello world</p>]]></content:encoded>
            </item>
            <item>
              <title>Second post</title>
              <link>https://example.com/2</link>
              <description><![CDATA[<p>Second body</p>]]></description>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun `normalises an RSS feed`() = runTest {
        val feed = parser.parse(rss)

        assertEquals("Example Feed", feed.title)
        assertEquals("https://example.com", feed.siteUrl)
        assertEquals(2, feed.articles.size)

        val first = feed.articles.first()
        assertEquals("post-1", first.guid)
        assertEquals("First post", first.title)
        assertEquals("https://example.com/1", first.link)
        assertTrue(first.contentHtml!!.contains("Hello world"))
        assertEquals(
            Instant.parse("2026-09-10T10:00:00Z").toEpochMilli(),
            first.publishedAt,
        )
    }

    @Test
    fun `throws on malformed XML`() {
        assertThrows(RssParsingException::class.java) {
            kotlinx.coroutines.runBlocking { parser.parse("<rss><channel></rss>") }
        }
    }
}
