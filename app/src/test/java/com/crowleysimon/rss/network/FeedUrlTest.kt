package com.crowleysimon.rss.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedUrlTest {
    @Test
    fun `normalize lowercases scheme and host and strips trailing slash`() {
        assertEquals(
            "https://example.com/feed",
            FeedUrl.normalize("  HTTPS://Example.COM/feed/  "),
        )
        assertEquals(
            "https://example.com/feed?format=atom",
            FeedUrl.normalize("https://example.com/feed/?format=atom"),
        )
    }

    @Test
    fun `looksLikeUrl distinguishes urls and domains from keywords`() {
        assertTrue(FeedUrl.looksLikeUrl("https://theverge.com/rss/index.xml"))
        assertTrue(FeedUrl.looksLikeUrl("http://example.org"))
        assertTrue(FeedUrl.looksLikeUrl("theverge.com"))
        assertTrue(FeedUrl.looksLikeUrl("daringfireball.net/feeds/main"))
        assertFalse(FeedUrl.looksLikeUrl("the verge"))
        assertFalse(FeedUrl.looksLikeUrl("linux"))
        assertFalse(FeedUrl.looksLikeUrl("c++"))
        assertFalse(FeedUrl.looksLikeUrl(""))
    }

    @Test
    fun `ensureHttpsScheme prepends https only when scheme is missing`() {
        assertEquals("https://theverge.com", FeedUrl.ensureHttpsScheme("theverge.com"))
        assertEquals("http://example.com/rss", FeedUrl.ensureHttpsScheme("http://example.com/rss"))
        assertEquals("https://example.com/rss", FeedUrl.ensureHttpsScheme("https://example.com/rss"))
    }

    @Test
    fun `displayHost strips www prefix and returns null for invalid input`() {
        assertEquals("theverge.com", FeedUrl.displayHost("https://www.theverge.com/tech"))
        assertEquals("daringfireball.net", FeedUrl.displayHost("https://daringfireball.net"))
        assertNull(FeedUrl.displayHost(null))
        assertNull(FeedUrl.displayHost("not a url"))
    }
}
