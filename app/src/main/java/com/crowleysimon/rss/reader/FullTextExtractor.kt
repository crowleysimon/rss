package com.crowleysimon.rss.reader

import com.crowleysimon.rss.network.readCapped
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
open class FullTextExtractor @Inject constructor(
    private val client: OkHttpClient,
) {
    open suspend fun extract(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                val html = body.readCapped(MAX_BODY_BYTES, "Article HTML")
                val article = ReadabilityScorer.extract(html, url) ?: return@withContext null
                HtmlSanitizer.sanitize(article, url)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_BODY_BYTES: Long = 5L * 1024 * 1024
    }
}
