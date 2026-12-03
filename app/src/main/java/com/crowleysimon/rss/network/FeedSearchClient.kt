package com.crowleysimon.rss.network

/**
 * A single feed returned by a search provider. [feedUrl] is the canonical feed URL
 * ready to be added; the remaining fields are display metadata and may be absent.
 */
data class FeedSearchResult(
    val feedUrl: String,
    val title: String,
    val description: String?,
    val website: String?,
    val iconUrl: String?,
    val subscribers: Int?,
)

/** Finds feeds by free-text query. Implementations must throw on transport failures. */
interface FeedSearchClient {
    suspend fun search(query: String): List<FeedSearchResult>
}
