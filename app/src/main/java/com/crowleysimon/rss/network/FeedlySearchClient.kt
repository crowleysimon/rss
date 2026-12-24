package com.crowleysimon.rss.network

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Unauthenticated Feedly search. Results are parsed defensively: a malformed or
 * partial entry is skipped rather than failing the whole search, but a non-2xx
 * response throws so the caller can offer Retry.
 */
@Singleton
class FeedlySearchClient(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL,
) : FeedSearchClient {
    @Inject
    constructor(client: OkHttpClient) : this(client, DEFAULT_BASE_URL)

    override suspend fun search(query: String): List<FeedSearchResult> =
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("count", RESULT_COUNT.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Feedly HTTP ${response.code}")
                }
                parse(response.body.readCapped(MAX_BODY_BYTES, "Feedly response"))
            }
        }

    private fun parse(body: String): List<FeedSearchResult> {
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val seen = mutableSetOf<String>()
        val parsed = mutableListOf<FeedSearchResult>()
        for (index in 0 until results.length()) {
            val entry = results.optJSONObject(index) ?: continue
            val rawUrl = entry.text("feedId") ?: entry.text("id") ?: continue
            val feedUrl = rawUrl.removePrefix(FEED_PREFIX)
            if (!isHttpUrl(feedUrl)) continue
            val title = entry.text("title")?.trim().orEmpty()
            if (title.isEmpty()) continue
            if (parsed.size == RESULT_COUNT) break
            if (!seen.add(FeedUrl.normalize(feedUrl))) continue
            parsed += FeedSearchResult(
                feedUrl = feedUrl,
                title = title,
                description = entry.text("description"),
                website = entry.text("website"),
                iconUrl = entry.text("visualUrl") ?: entry.text("iconUrl"),
                subscribers = entry.integer("subscribers"),
            )
        }
        return parsed
    }

    private fun JSONObject.text(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return optString(name).trim().takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.integer(name: String): Int? {
        if (!has(name) || isNull(name)) return null
        return optInt(name)
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    companion object {
        val DEFAULT_BASE_URL: HttpUrl = "https://cloud.feedly.com/v3/search/feeds".toHttpUrl()

        private const val FEED_PREFIX = "feed/"
        const val MAX_BODY_BYTES: Long = 1024L * 1024
        private const val RESULT_COUNT = 20
    }
}
