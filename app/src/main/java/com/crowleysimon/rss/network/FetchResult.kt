package com.crowleysimon.rss.network

data class FetchResult(
    val status: Int,
    val body: String?,
    val etag: String?,
    val lastModified: String?,
)
