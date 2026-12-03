package com.crowleysimon.rss.reader

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
open class FullTextExtractor @Inject constructor(
    private val client: OkHttpClient,
) {
    open suspend fun extract(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val html = response.body?.string() ?: return@withContext null
                val article = ReadabilityScorer.extract(html, url) ?: return@withContext null
                HtmlSanitizer.sanitize(article, url)
            }
        }.getOrNull()
    }
}
