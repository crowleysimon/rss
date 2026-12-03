package com.crowleysimon.rss.di

import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedlySearchClient
import com.crowleysimon.rss.network.HttpFeedFetcher
import com.crowleysimon.rss.notifications.AndroidArticleNotifier
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.reader.AndroidArticleSpeakerFactory
import com.crowleysimon.rss.reader.AndroidSpeechAudioFocusFactory
import com.crowleysimon.rss.reader.AndroidTextToSpeechEngineFactory
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.SpeechAudioFocusFactory
import com.crowleysimon.rss.reader.SpeechEngineFactory
import com.crowleysimon.rss.work.RefreshScheduler
import com.crowleysimon.rss.work.Refresher
import com.crowleysimon.rss.work.RefreshRunner
import com.crowleysimon.rss.work.WorkManagerRefreshScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    @Singleton
    abstract fun bindFeedFetcher(impl: HttpFeedFetcher): FeedFetcher

    @Binds
    @Singleton
    abstract fun bindFeedParser(impl: RssParserFeedParser): FeedParser

    @Binds
    @Singleton
    abstract fun bindFeedSearchClient(impl: FeedlySearchClient): FeedSearchClient

    @Binds
    @Singleton
    abstract fun bindRefresher(impl: RefreshRunner): Refresher

    @Binds
    @Singleton
    abstract fun bindArticleNotifier(impl: AndroidArticleNotifier): ArticleNotifier

    @Binds
    @Singleton
    abstract fun bindSpeechEngineFactory(impl: AndroidTextToSpeechEngineFactory): SpeechEngineFactory

    @Binds
    abstract fun bindSpeechAudioFocusFactory(impl: AndroidSpeechAudioFocusFactory): SpeechAudioFocusFactory

    @Binds
    @Singleton
    abstract fun bindArticleSpeakerFactory(impl: AndroidArticleSpeakerFactory): ArticleSpeakerFactory

    companion object {
        /**
         * A `@Provides` join rather than a `@Binds`, so a test can delegate to the
         * production binding function behind a flag (see `TestBindingsModule`). The body
         * *is* the join: `WorkManagerRefreshScheduler` is the only implementation that
         * reaches WorkManager.
         */
        @Provides
        @Singleton
        @JvmStatic
        fun provideRefreshScheduler(impl: WorkManagerRefreshScheduler): RefreshScheduler = impl
    }
}
