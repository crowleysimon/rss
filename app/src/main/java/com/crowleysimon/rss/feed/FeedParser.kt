package com.crowleysimon.rss.feed

interface FeedParser {
    suspend fun parse(xml: String): ParsedFeed
}
