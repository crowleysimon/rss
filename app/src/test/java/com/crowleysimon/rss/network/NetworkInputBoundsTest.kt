package com.crowleysimon.rss.network

import com.crowleysimon.rss.reader.FullTextExtractor
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkInputBoundsTest {
    private fun body(bytes: Int) = ByteArray(bytes) { 'a'.code.toByte() }

    @Test fun `shared reader accepts exact bytes and rejects actual overage without headers`() = runTest {
        assertEquals("abcd", BoundedText.read(ByteArrayInputStream("abcd".toByteArray()), 4))
        val failure = runCatching { BoundedText.read(ByteArrayInputStream("abcde".toByteArray()), 4) }
        assertTrue(failure.exceptionOrNull() is IOException)
    }

    @Test fun `shared reader propagates cancellation`() = runTest {
        val cancelled = Job().apply { cancel() }
        assertTrue(runCatching {
            withContext(cancelled) { BoundedText.read(ByteArrayInputStream(body(20)), 10) }
        }.exceptionOrNull() is CancellationException)
    }

    @Test fun `article HTML over five mebibytes is rejected even when length is absent`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().apply {
                setBody(Buffer().write(body(FullTextExtractor.MAX_BODY_BYTES.toInt() + 1)))
                setHeader("Transfer-Encoding", "chunked")
            })
            server.start()
            val result = FullTextExtractor(OkHttpClient()).extract(server.url("/article").toString())
            assertNull(result)
        }
    }

    @Test fun `feedly search rejects overlarge chunked response`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().apply {
                setChunkedBody(body(FeedlySearchClient.MAX_BODY_BYTES.toInt() + 1).toString(Charsets.UTF_8), 8192)
            })
            server.start()
            val client = FeedlySearchClient(OkHttpClient(), server.url("/v3/search/feeds"))
            assertTrue(runCatching { client.search("anything") }.exceptionOrNull() is IOException)
        }
    }
}
