package com.crowleysimon.rss.network

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

@Singleton
class HttpFeedFetcher @Inject constructor(
    private val client: OkHttpClient,
) : FeedFetcher {
    override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/xml, text/xml, */*",
                )
                .apply {
                    if (!etag.isNullOrBlank()) header("If-None-Match", etag)
                    if (!lastModified.isNullOrBlank()) header("If-Modified-Since", lastModified)
                }
                .build()
            client.newCall(request).execute().use { response ->
                FetchResult(
                    status = response.code,
                    body = if (response.code == 304) null else response.body.readCapped(MAX_BODY_BYTES),
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                )
            }
        }

    private fun ResponseBody.readCapped(limit: Long): String {
        val source = source()
        if (source.request(limit + 1)) throw IOException("Response body exceeds $limit bytes")
        return source.readString(contentType()?.charset() ?: Charsets.UTF_8)
    }

    companion object {
        const val MAX_BODY_BYTES: Long = 5L * 1024 * 1024
    }
}
