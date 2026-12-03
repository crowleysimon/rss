package com.crowleysimon.rss.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharedFeedUrlParserTest {
    @Test
    fun `bare https feed URL is accepted`() {
        assertEquals(
            SharedFeedInput.Url("https://example.com/feed.xml"),
            SharedFeedUrlParser.parse("https://example.com/feed.xml"),
        )
    }

    @Test
    fun `one https URL is extracted from surrounding share text`() {
        assertEquals(
            SharedFeedInput.Url("https://example.com/feed.xml"),
            SharedFeedUrlParser.parse("Subscribe to this: https://example.com/feed.xml"),
        )
    }

    @Test
    fun `blank and missing URL inputs are invalid`() {
        assertEquals(SharedFeedInput.Invalid, SharedFeedUrlParser.parse(null))
        assertEquals(SharedFeedInput.Invalid, SharedFeedUrlParser.parse("  \n"))
        assertEquals(SharedFeedInput.Invalid, SharedFeedUrlParser.parse("Open this feed"))
    }

    @Test
    fun `http URLs are rejected`() {
        assertEquals(SharedFeedInput.Invalid, SharedFeedUrlParser.parse("http://example.com/feed.xml"))
    }

    @Test
    fun `multiple https URLs are ambiguous`() {
        assertEquals(
            SharedFeedInput.Ambiguous,
            SharedFeedUrlParser.parse("https://one.example/feed https://two.example/feed"),
        )
    }

    @Test
    fun `trailing share punctuation is not part of the URL`() {
        assertEquals(
            SharedFeedInput.Url("https://example.com/feed.xml"),
            SharedFeedUrlParser.parse("Read this (https://example.com/feed.xml)."),
        )
    }
}
