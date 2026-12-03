package com.crowleysimon.rss.work

interface Refresher {
    suspend fun refreshAll(): RefreshSummary
    suspend fun refreshFeed(feedId: String): RefreshSummary
}
