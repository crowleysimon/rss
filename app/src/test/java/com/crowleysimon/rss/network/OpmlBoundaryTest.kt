package com.crowleysimon.rss.network

import com.crowleysimon.rss.feed.OpmlCodec
import com.crowleysimon.rss.feed.OpmlFileReader
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpmlBoundaryTest {
    @Test fun `OPML rejects oversized documents including absent lengths`() = runTest {
        val failure = runCatching {
            "<opml>".byteInputStream().use { OpmlFileReader().readText(it, maxBytes = 5) }
        }.exceptionOrNull()
        assertTrue("Expected IOException, got $failure", failure is IOException)
    }

    @Test fun `OPML canonicalizes and deduplicates outlines`() = runTest {
        val result = OpmlCodec.parseImports("""
            <opml><body>
              <outline xmlUrl="HTTPS://Example.com/feed/" />
              <outline xmlUrl="https://example.com/feed" />
              <outline xmlUrl="https://other.example/feed" />
            </body></opml>
        """.trimIndent())
        assertEquals(setOf("https://example.com/feed", "https://other.example/feed"), result)
    }

    @Test fun `highly nested OPML has a parse budget`() = runTest {
        val depth = OpmlCodec.MAX_DEPTH + 1
        val input = "<opml><body>" + "<outline>".repeat(depth) + "</outline>".repeat(depth) + "</body></opml>"
        assertTrue(runCatching { OpmlCodec.parseImports(input) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `streaming reads respect cancellation`() = runTest {
        val input = object : java.io.InputStream() {
            override fun read(): Int = 'x'.code
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                cancel()
                return super.read(bytes, offset, length)
            }
        }
        val cancelled = Job().apply { cancel() }
        val exception = runCatching {
            withContext(cancelled) { BoundedText.read(input, 1024) }
        }.exceptionOrNull()
        assertTrue(exception is CancellationException)
    }
}
