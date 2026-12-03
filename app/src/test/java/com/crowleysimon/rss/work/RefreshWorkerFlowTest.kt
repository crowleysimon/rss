package com.crowleysimon.rss.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.notifications.ArticleNotifier
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.FakeArticleNotifier
import com.crowleysimon.rss.testing.MockFeedNetworkRule
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The scheduled-refresh worker, on the real Hilt graph.
 *
 * `RefreshRunnerTest` covers the runner with a fake fetcher, and
 * `MockFeedRefreshFlowTest` covers the runner over real HTTP. Neither builds the
 * [RefreshWorker] itself, so nothing checks that the worker's assisted injection
 * actually resolves — a renamed constructor parameter or a dropped `@HiltWorker` would
 * fail at runtime, in the background, after release, and not in this suite.
 *
 * The worker is built here through the graph's own [androidx.hilt.work.HiltWorkerFactory],
 * so the real `RefreshRunner` is constructed by Hilt from the real fetcher, parser,
 * repository, settings and notifier, and the MockWebServer is the only fake.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34])
class RefreshWorkerFlowTest {
    @get:Rule(order = -1)
    val network = MockFeedNetworkRule()

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var notifier: ArticleNotifier

    @Inject
    lateinit var clock: Clock

    @Inject
    lateinit var workerFactory: androidx.hilt.work.HiltWorkerFactory

    private lateinit var context: Context

    @Before
    fun setUp() {
        hiltRule.inject()
        context = ApplicationProvider.getApplicationContext()
        // The worker is a CoroutineWorker resolved through WorkManager's configuration, so
        // initialising the test driver is what makes the factory reachable at all.
        WorkManagerTestInitHelper.initializeTestWorkManager(context, androidx.work.Configuration.Builder().build())
        runBlocking { database.clearAllTables() }
    }

    @Test
    fun theGraphCanBuildTheRefreshWorkerAndItFetchesIntoRoom() = runTest {
        val url = network.feedUrl()
        runBlocking {
            repository.addFeed(
                title = "Worker Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        network.enqueueFeed(
            title = "Worker Feed",
            items = listOf(
                MockFeedNetworkRule.FeedItem(
                    title = "Worker fetched article",
                    link = "https://worker.example/1",
                    guid = "worker-1",
                    pubDate = "Thu, 10 Sep 2026 10:00:00 GMT",
                    body = "Fetched by the worker",
                ),
            ),
            etag = "\"w1\"",
        )

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(
            listOf("Worker fetched article"),
            runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first() }
                .map { it.article.title },
        )
        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("success", feed.lastResult)
        assertEquals("\"w1\"", feed.etag)
        assertEquals(listOf(1 to 1), (notifier as FakeArticleNotifier).digests)
    }

    @Test
    fun aFeedThatFailsStillLetsTheWorkerSucceedAndRecordsTheError() = runTest {
        val url = network.feedUrl()
        runBlocking {
            repository.addFeed(
                title = "Worker Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        network.enqueueStatus(502)

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()

        // A per-feed failure is data, not a worker crash: the runner swallows it, records
        // it, and the worker reports success so WorkManager does not spin on a retry that
        // would fail the same way.
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        val feed = runBlocking { repository.activeFeeds().single() }
        assertEquals("error", feed.lastResult)
        assertEquals("HTTP 502", feed.errorMessage)
        assertTrue((notifier as FakeArticleNotifier).digests.isEmpty())
    }

    @Test
    fun notificationsOffStillStoresTheArticlesAndSkipsTheDigest() = runTest {
        runBlocking { settings.setNotificationsEnabled(false) }
        val url = network.feedUrl()
        runBlocking {
            repository.addFeed(
                title = "Worker Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        network.enqueueFeed(
            title = "Worker Feed",
            items = listOf(
                MockFeedNetworkRule.FeedItem(
                    title = "Quiet article",
                    link = "https://worker.example/2",
                    guid = "worker-2",
                    pubDate = "Fri, 11 Sep 2026 10:00:00 GMT",
                ),
            ),
        )

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())

        assertEquals(
            1,
            runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size },
        )
        assertTrue((notifier as FakeArticleNotifier).digests.isEmpty())
    }

    @Test
    fun anUnexpectedThrowFromThePipelineRetriesTheWorkerInsteadOfSucceeding() = runTest {
        val url = network.feedUrl()
        runBlocking {
            repository.addFeed(
                title = "Worker Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        network.enqueueFeed(
            title = "Worker Feed",
            items = listOf(
                MockFeedNetworkRule.FeedItem(
                    title = "Retried article",
                    link = "https://worker.example/retry",
                    guid = "worker-retry",
                    pubDate = "Sat, 12 Sep 2026 10:00:00 GMT",
                ),
            ),
        )
        // The runner catches per-feed failures; the notifier call sits outside that
        // catch, so this throw escapes refreshAll and reaches the worker's own guard.
        (notifier as FakeArticleNotifier).throwOnDigest = true

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()

        // WorkManager must re-run the job rather than report success: the pipeline
        // broke, and a success would silently drop the refresh.
        assertEquals(ListenableWorker.Result.retry(), worker.doWork())
        // The feed's own work did land before the notifier threw.
        assertEquals(
            listOf("Retried article"),
            runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first() }
                .map { it.article.title },
        )
    }
}
