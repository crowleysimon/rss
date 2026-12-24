package com.crowleysimon.rss

import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import coil3.SingletonImageLoader
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.OfflineState
import com.crowleysimon.rss.work.RefreshWorker
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real `RssApplication` startup, driven by Robolectric instantiating the production
 * application itself (`@Config(application = RssApplication::class)`). There is no Hilt
 * test rule: Hilt injects through the production generated component, which is exactly
 * the wiring the rest of the suite replaces with `HiltTestApplication`.
 *
 * Browser proved this technique in the family: `@CustomTestApplication` is rejected for
 * an application that is itself `@HiltAndroidApp`, but a plain Robolectric `@Config`
 * boots the real `onCreate`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RssApplication::class, sdk = [34])
class ApplicationStartupFlowTest {
    private val app: RssApplication
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = app
    }

    @After
    fun tearDown() {
        // Wait for the startup recovery coroutine launched by RssApplication.onCreate()
        // to finish before Robolectric tears down the sandbox and temp database files;
        // otherwise an uncaught IO/SQLite error can leak into the next runTest's
        // ExceptionCollector as UncaughtExceptionsBeforeTest.
        runBlocking {
            app.applicationScope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() }
        }
        app.applicationScope.cancel()
    }

    @Test
    fun theRealOnCreateSweepsOrphanedPinnedDirectoriesAndStaleTemps() {
        val liveId = runBlocking {
            val feedId = app.repository.addFeed(
                title = "Startup Feed",
                feedUrl = "https://startup.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val id = "startup-live-article"
            val now = System.currentTimeMillis()
            app.repository.upsertArticle(
                ArticleEntity(
                    id = id,
                    feedId = feedId,
                    guid = id,
                    title = "Live",
                    author = null,
                    link = null,
                    publishedAt = now,
                    feedHtml = "<p>Live</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = true,
                    offlineState = OfflineState.SAVED,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
            id
        }
        val root = File(app.filesDir, "pinned")
        val orphan = File(root, "startup-orphan-article")
        orphan.mkdirs()
        File(orphan, "image").writeBytes(byteArrayOf(1))
        val live = File(root, liveId)
        live.mkdirs()
        File(live, "image").writeBytes(byteArrayOf(1))
        File(live, "downloading.tmp").writeBytes(byteArrayOf(1))

        // The startup launch already ran once before the files existed; run the
        // production startup block again and observe its real effects.
        app.onCreate()

        awaitUntil("the orphaned pinned directory to be swept") { !orphan.exists() }
        assertTrue("the live article's directory must survive the sweep", live.isDirectory)
        awaitUntil("the stale temp file in the live directory to be cleaned") {
            !File(live, "downloading.tmp").exists()
        }
        assertTrue("the pinned image itself must survive", File(live, "image").exists())
    }

    @Test
    fun theRealOnCreateInstallsTheGraphImageLoaderAsTheCoilSingleton() {
        awaitUntil("the Coil singleton loader to be installed") {
            runCatching { SingletonImageLoader.get(app) === app.imageLoader }.getOrDefault(false)
        }
        assertSame(
            "the startup must install the graph's own ImageLoader as Coil's singleton",
            app.imageLoader,
            SingletonImageLoader.get(app),
        )
    }

    @Test
    fun theRealOnCreateKeepsAnInterruptedOfflineSaveRetryableNotComplete() {
        val id = "startup-interrupted-offline"
        runBlocking {
            val feedId = app.repository.addFeed(
                title = "Interrupted Offline Feed",
                feedUrl = "https://interrupted-offline.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = System.currentTimeMillis()
            app.repository.upsertArticle(
                ArticleEntity(
                    id = id,
                    feedId = feedId,
                    guid = id,
                    title = "Interrupted save",
                    author = null,
                    link = null,
                    publishedAt = now,
                    feedHtml = "<p>Text</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = true,
                    offlineState = OfflineState.SAVING,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
        }

        app.onCreate()

        awaitUntil("the durable saving state to become partial") {
            runBlocking { app.repository.getArticle(id)?.offlineState == OfflineState.PARTIAL }
        }
        val recovered = runBlocking { app.repository.getArticle(id)!! }
        assertEquals(OfflineState.PARTIAL, recovered.offlineState)
        assertTrue("an interrupted save must not remain complete", !recovered.savedOffline)
        assertTrue(runBlocking { app.repository.offlineArticleIds().contains(id) })
    }

    @Test
    fun theProductionWorkManagerConfigurationCarriesTheHiltWorkerFactory() {
        val configuration = app.workManagerConfiguration
        assertTrue(
            "the production WorkManager configuration must carry the graph's " +
                "HiltWorkerFactory, was ${configuration.workerFactory}",
            configuration.workerFactory is HiltWorkerFactory,
        )
        assertSame(
            "the factory on the configuration must be the one Hilt injected",
            app.workerFactory,
            configuration.workerFactory,
        )

        // And that factory can actually construct the worker production schedules.
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        runBlocking { app.repository.activeFeeds().forEach { app.repository.deleteFeed(it.id) } }
        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setWorkerFactory(configuration.workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
    }

    /** Polls a condition on real threads; the startup sweep runs on `Dispatchers.IO`. */
    private fun awaitUntil(
        what: String,
        timeoutMillis: Long = 5_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        if (!condition()) fail("timed out after ${timeoutMillis}ms waiting for $what")
    }
}
