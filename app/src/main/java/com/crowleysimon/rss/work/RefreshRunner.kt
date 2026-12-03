package com.crowleysimon.rss.work

import com.crowleysimon.rss.data.FeedEntity
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.settings.SettingsStore
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface FeedOutcome {
    data class Updated(val newArticles: Int) : FeedOutcome
    data object NotModified : FeedOutcome
    data object Failed : FeedOutcome
}

@Singleton
class RefreshRunner @Inject constructor(
    private val repository: RssRepository,
    private val fetcher: FeedFetcher,
    private val parser: FeedParser,
    private val notifier: ArticleNotifier,
    private val settings: SettingsStore,
    private val clock: Clock,
) : Refresher {
    private val refreshMutex = Mutex()

    override suspend fun refreshAll(): RefreshSummary = refreshMutex.withLock {
        val retentionCap = settings.retentionCap.first()
        var newArticles = 0
        var failedFeeds = 0
        val feedsWithNewArticles = mutableSetOf<String>()
        val feeds = repository.activeFeeds()
        for (feed in feeds) {
            when (val outcome = refreshFeed(feed, retentionCap)) {
                is FeedOutcome.Updated -> {
                    newArticles += outcome.newArticles
                    if (outcome.newArticles > 0) feedsWithNewArticles += feed.id
                }

                FeedOutcome.NotModified -> Unit
                FeedOutcome.Failed -> failedFeeds++
            }
        }
        if (newArticles > 0 && settings.notificationsEnabled.first()) {
            notifier.notifyDigest(newArticles, feedsWithNewArticles.size)
        }
        RefreshSummary(newArticles, failedFeeds)
    }

    override suspend fun refreshFeed(feedId: String): RefreshSummary = refreshMutex.withLock {
        val feed = repository.getFeed(feedId) ?: return@withLock RefreshSummary(0, 0)
        val retentionCap = settings.retentionCap.first()
        when (val outcome = refreshFeed(feed, retentionCap)) {
            is FeedOutcome.Updated -> {
                if (outcome.newArticles > 0 && settings.notificationsEnabled.first()) {
                    notifier.notifyDigest(outcome.newArticles, 1)
                }
                RefreshSummary(outcome.newArticles, 0)
            }

            FeedOutcome.NotModified -> RefreshSummary(0, 0)
            FeedOutcome.Failed -> RefreshSummary(0, 1)
        }
    }

    private suspend fun refreshFeed(feed: FeedEntity, retentionCap: Int): FeedOutcome {
        val now = clock.millis()
        return try {
            val result = fetcher.fetch(feed.feedUrl, feed.etag, feed.lastModified)
            when {
                result.status == 304 -> {
                    repository.upsertFeed(
                        feed.copy(
                            lastFetchedAt = now,
                            lastResult = "notModified",
                            errorMessage = null,
                            updatedAt = now,
                        ),
                    )
                    FeedOutcome.NotModified
                }

                result.status in 200..299 && result.body != null -> {
                    val parsed = parser.parse(result.body)
                    val newCount = repository.applyRefreshResult(
                        feed = feed,
                        parsed = parsed,
                        fetchedAt = now,
                        etag = result.etag,
                        lastModified = result.lastModified,
                        retentionCap = retentionCap,
                    )
                    FeedOutcome.Updated(newCount)
                }

                else -> {
                    repository.upsertFeed(
                        feed.copy(
                            lastFetchedAt = now,
                            lastResult = "error",
                            errorMessage = "HTTP ${result.status}",
                            updatedAt = now,
                        ),
                    )
                    FeedOutcome.Failed
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            repository.upsertFeed(
                feed.copy(
                    lastFetchedAt = now,
                    lastResult = "error",
                    errorMessage = throwable.message ?: throwable::class.java.simpleName,
                    updatedAt = now,
                ),
            )
            FeedOutcome.Failed
        }
    }
}
