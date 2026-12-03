package com.crowleysimon.rss.feed

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedDateParserTest {
    @Test
    fun `parses RFC 1123 dates`() {
        assertEquals(
            Instant.parse("2026-09-10T10:00:00Z").toEpochMilli(),
            FeedDateParser.parse("Thu, 10 Sep 2026 10:00:00 GMT"),
        )
    }

    @Test
    fun `parses ISO offset and instant dates`() {
        assertEquals(
            Instant.parse("2026-09-10T10:00:00Z").toEpochMilli(),
            FeedDateParser.parse("2026-09-10T12:00:00+02:00"),
        )
        assertEquals(
            Instant.parse("2026-09-10T10:00:00Z").toEpochMilli(),
            FeedDateParser.parse("2026-09-10T10:00:00Z"),
        )
    }

    @Test
    fun `parses naive local dates as UTC and rejects garbage`() {
        assertEquals(
            Instant.parse("2026-09-10T10:00:00Z").toEpochMilli(),
            FeedDateParser.parse("2026-09-10 10:00:00"),
        )
        assertNull(FeedDateParser.parse("not a date"))
        assertNull(FeedDateParser.parse(null))
    }
}
