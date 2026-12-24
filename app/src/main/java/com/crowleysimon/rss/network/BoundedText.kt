package com.crowleysimon.rss.network

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.ResponseBody

/** Reads a complete document only when its actual bytes fit the budget. */
object BoundedText {
    suspend fun read(
        input: InputStream,
        maxBytes: Long,
        charset: Charset = Charsets.UTF_8,
        description: String = "Document",
    ): String = input.use { stream ->
        require(maxBytes >= 0) { "maxBytes must not be negative" }
        val content = ByteArrayOutputStream(minOf(maxBytes.toInt(), 8192))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val remaining = maxBytes - total
            val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1L).toInt())
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("$description exceeds $maxBytes bytes")
            content.write(buffer, 0, count)
        }
        String(content.toByteArray(), charset)
    }
}

suspend fun ResponseBody.readCapped(maxBytes: Long, description: String): String =
    BoundedText.read(byteStream(), maxBytes, contentType()?.charset() ?: Charsets.UTF_8, description)
