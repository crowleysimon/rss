package com.crowleysimon.rss.di

import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.notifications.AndroidArticleNotifier
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.testing.FakeArticleNotifier
import com.crowleysimon.rss.testing.FakeArticleSpeakerFactory
import com.crowleysimon.rss.testing.FakeFeedFetcher
import com.crowleysimon.rss.testing.FakeFeedParser
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.TEST_SHARED_FEED_URL
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.work.RefreshScheduler
import com.crowleysimon.rss.work.Refresher
import com.crowleysimon.rss.work.RefreshSummary
import com.crowleysimon.rss.work.WorkManagerRefreshScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Provider
import javax.inject.Singleton

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [BindingsModule::class])
object TestBindingsModule {
    /**
     * Everything below the ViewModels is a late-bound proxy: the cheap stub by default,
     * or the real fetcher/parser/runner against a MockWebServer when the test installed
     * one through [TestFeedNetwork]. Resolving the delegate on every call rather than
     * once at injection time is what lets a test install the real pipeline from
     * `@Before`, after the Compose rule has already launched `MainActivity`.
     */
    @Provides
    @Singleton
    fun provideFeedFetcher(): FeedFetcher = object : FeedFetcher {
        private val fallback = FakeFeedFetcher()

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            TestFeedNetwork.fetch(url, etag, lastModified) ?: if (url.startsWith("https://share.example/")) {
                FetchResult(status = 200, body = "<rss/>", etag = null, lastModified = null)
            } else {
                fallback.fetch(url, etag, lastModified)
            }
    }

    @Provides
    @Singleton
    fun provideFeedParser(): FeedParser = object : FeedParser {
        private val fallback = FakeFeedParser()

        override suspend fun parse(xml: String): ParsedFeed =
            TestFeedNetwork.parse(xml) ?: fallback.parse(xml)
    }

    @Provides
    @Singleton
    fun provideFeedSearchClient(): FeedSearchClient = object : FeedSearchClient {
        private val fallback = FakeFeedSearchClient()

        override suspend fun search(query: String): List<FeedSearchResult> =
            TestFeedNetwork.search(query) ?: fallback.search(query)
    }

    @Provides
    @Singleton
    fun provideRefresher(): Refresher = object : Refresher {
        override suspend fun refreshAll(): RefreshSummary =
            TestFeedNetwork.refreshAll() ?: RefreshSummary(newArticles = 0, failedFeeds = 0)

        override suspend fun refreshFeed(feedId: String): RefreshSummary =
            TestFeedNetwork.refreshFeed(feedId) ?: RefreshSummary(newArticles = 0, failedFeeds = 0)
    }

    @Provides
    @Singleton
    fun provideRefreshScheduler(
        production: Provider<WorkManagerRefreshScheduler>,
    ): RefreshScheduler =
        if (TestSchedulerBinding.useProduction) {
            // The production join *function*, verbatim. What this exercises is the
            // function, not the Dagger binding: `@TestInstallIn(replaces = …)` keeps
            // `BindingsModule` out of the component, so its install is still only
            // exercised in production. `RefreshSchedulerGraphTest` pins the join.
            BindingsModule.provideRefreshScheduler(production.get())
        } else {
            FakeRefreshScheduler()
        }

    @Provides
    @Singleton
    fun provideArticleNotifier(production: Provider<AndroidArticleNotifier>): ArticleNotifier =
        if (TestNotifierBinding.useProduction) production.get() else FakeArticleNotifier()

    @Provides
    @Singleton
    fun provideArticleSpeakerFactory(): ArticleSpeakerFactory = FakeArticleSpeakerFactory()
}

/**
 * Which [RefreshScheduler] the graph gets. `useProduction` swaps the fake for the
 * production [WorkManagerRefreshScheduler] so a test can resolve the real one from the
 * graph. Set it in an instance initialiser: Dagger resolves the binding when the Hilt
 * component is created, which is before `@Before`, and reset it in `@After` so it cannot
 * leak into another test class.
 */
object TestSchedulerBinding {
    var useProduction: Boolean = false
}

/**
 * Which [ArticleNotifier] the graph gets. `useProduction` swaps the fake for the real
 * [AndroidArticleNotifier], so a worker test can post a real notification through the
 * production binding. Set it in an instance initialiser and reset it in `@After`.
 */
object TestNotifierBinding {
    var useProduction: Boolean = false
}
