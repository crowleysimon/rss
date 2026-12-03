package com.crowleysimon.rss.network

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpFeedFetcherTest {
    private lateinit var server: MockWebServer
    private lateinit var fetcher: HttpFeedFetcher

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        fetcher = HttpFeedFetcher(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `returns body and validators on 200`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"abc\"")
                .addHeader("Last-Modified", "Thu, 10 Sep 2026 10:00:00 GMT")
                .setBody("<rss/>"),
        )

        val result = fetcher.fetch(server.url("/feed").toString(), etag = null, lastModified = null)

        assertEquals(200, result.status)
        assertEquals("<rss/>", result.body)
        assertEquals("\"abc\"", result.etag)
        assertEquals("Thu, 10 Sep 2026 10:00:00 GMT", result.lastModified)
    }

    @Test
    fun `sends conditional headers and handles 304`() = runTest {
        server.enqueue(MockResponse().setResponseCode(304))

        val result = fetcher.fetch(
            server.url("/feed").toString(),
            etag = "\"abc\"",
            lastModified = "Thu, 10 Sep 2026 10:00:00 GMT",
        )

        assertEquals(304, result.status)
        assertNull(result.body)
        val request = server.takeRequest()
        assertEquals("\"abc\"", request.getHeader("If-None-Match"))
        assertEquals("Thu, 10 Sep 2026 10:00:00 GMT", request.getHeader("If-Modified-Since"))
    }

    @Test
    fun `rejects a body larger than the cap`() = runTest {
        val oversized = "a".repeat((HttpFeedFetcher.MAX_BODY_BYTES + 1).toInt())
        server.enqueue(MockResponse().setResponseCode(200).setBody(oversized))

        val failure = runCatching {
            fetcher.fetch(server.url("/feed").toString(), etag = null, lastModified = null)
        }.exceptionOrNull()

        assertTrue(failure is IOException)
    }
}
