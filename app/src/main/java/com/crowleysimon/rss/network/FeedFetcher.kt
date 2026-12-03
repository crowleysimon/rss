package com.crowleysimon.rss.network

interface FeedFetcher {
    suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult
}
