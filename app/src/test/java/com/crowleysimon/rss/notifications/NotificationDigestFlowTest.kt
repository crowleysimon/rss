package com.crowleysimon.rss.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.di.TestNotifierBinding
import com.crowleysimon.rss.testing.MockFeedNetworkRule
import com.crowleysimon.rss.work.RefreshWorker
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The real `AndroidArticleNotifier`, reached through the production binding by the real
 * `RefreshWorker` — the join the fake-substituted flow tests could not see.
 *
 * `AndroidArticleNotifierTest` posts by hand at tier 2/3; here [TestNotifierBinding]
 * puts the production notifier on the graph, the worker runs the real runner over
 * MockWebServer, and the assertion reads the platform's own posted notification: the
 * channel id (the recorded minor), the digest text, and the content intent the tap
 * fires. The physical tap routing stays on the device checklist.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34])
class NotificationDigestFlowTest {
    @get:Rule(order = -1)
    val network = MockFeedNetworkRule()

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var notifier: ArticleNotifier

    private lateinit var context: Context

    init {
        // Before the Hilt component is created in `hiltRule.inject()`.
        TestNotifierBinding.useProduction = true
    }

    @Before
    fun setUp() {
        hiltRule.inject()
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        runBlocking { database.clearAllTables() }
        assertTrue(
            "the graph must resolve the production notifier in this class, was ${notifier::class.java}",
            notifier is AndroidArticleNotifier,
        )
    }

    @After
    fun tearDown() {
        TestNotifierBinding.useProduction = false
    }

    @Test
    fun theWorkerPostsTheRealDigestOnItsProductionChannel() = runTest {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        seedFeedWithItems(2)

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())

        val manager = context.getSystemService(NotificationManager::class.java)
        val posted = Shadows.shadowOf(manager).getNotification(AndroidArticleNotifier.NOTIFICATION_ID)
        assertNotNull("the real notifier must have posted the digest", posted)
        assertEquals(
            "the posted digest must carry the production channel id",
            AndroidArticleNotifier.CHANNEL_ID,
            posted!!.channelId,
        )
        assertEquals(
            context.getString(R.string.notifications_title),
            posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
        assertEquals(
            "2 new articles from 1 feed",
            posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )

        // The content intent the tap fires is an explicit MainActivity intent with the
        // production flags. The physical tap routing remains device-owned.
        val tap = Shadows.shadowOf(posted.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, tap.component!!.className)
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            tap.flags and (Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    @Test
    fun theRealNotifierRefusesToPostWhenThePermissionIsDenied() = runTest {
        // Robolectric denies by default; pin the guard rather than rely on the harness.
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        seedFeedWithItems(2)

        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())

        val manager = context.getSystemService(NotificationManager::class.java)
        assertNull(
            "the real notifier must refuse to post without POST_NOTIFICATIONS",
            Shadows.shadowOf(manager).getNotification(AndroidArticleNotifier.NOTIFICATION_ID),
        )
        // The articles are still stored: the guard is the notifier's, not the runner's.
        assertEquals(
            2,
            runBlocking { repository.observeTimeline(ArticleFilter.ALL, null, null).first().size },
        )
    }

    private fun seedFeedWithItems(count: Int) {
        val url = network.feedUrl()
        runBlocking {
            repository.addFeed(
                title = "Digest Feed",
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
        network.enqueueFeed(
            title = "Digest Feed",
            items = (1..count).map { index ->
                MockFeedNetworkRule.FeedItem(
                    title = "Digest article $index",
                    link = "https://digest.example/$index",
                    guid = "digest-$index",
                    pubDate = "Sat, 12 Sep 2026 1$index:00:00 GMT",
                )
            },
        )
    }
}
