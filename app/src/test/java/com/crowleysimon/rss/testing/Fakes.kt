package com.crowleysimon.rss.testing

import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.work.RefreshScheduler
import com.crowleysimon.rss.work.RefreshSummary
import com.crowleysimon.rss.work.Refresher

const val TEST_SHARED_FEED_URL = "https://share.example/feed.xml"

class FakeFeedFetcher : FeedFetcher {
    override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
        FetchResult(status = 304, body = null, etag = null, lastModified = null)
}

class FakeFeedParser : FeedParser {
    override suspend fun parse(xml: String): ParsedFeed =
        ParsedFeed(title = "", siteUrl = null, description = null, iconUrl = null, articles = emptyList())
}

class FakeFeedSearchClient : FeedSearchClient {
    var results: List<FeedSearchResult> = emptyList()

    /** When set, [search] throws instead of returning [results]. */
    var error: Throwable? = null

    /** Every query passed to [search], in order. */
    val queries = mutableListOf<String>()

    override suspend fun search(query: String): List<FeedSearchResult> {
        queries += query
        error?.let { throw it }
        return results
    }
}

class FakeRefresher : Refresher {
    override suspend fun refreshAll(): RefreshSummary = RefreshSummary(newArticles = 0, failedFeeds = 0)

    override suspend fun refreshFeed(feedId: String): RefreshSummary =
        RefreshSummary(newArticles = 0, failedFeeds = 0)
}

class FakeRefreshScheduler : RefreshScheduler {
    override fun schedulePeriodic() = Unit

    override fun refreshNow() = Unit
}

class FakeArticleNotifier : ArticleNotifier {
    val digests = mutableListOf<Pair<Int, Int>>()

    /** When set, the digest call throws — the trigger for the worker's retry branch. */
    var throwOnDigest = false

    override fun notifyDigest(newArticles: Int, feedCount: Int) {
        if (throwOnDigest) throw IllegalStateException("notifier exploded")
        digests += newArticles to feedCount
    }
}
