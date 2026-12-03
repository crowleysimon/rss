package com.crowleysimon.rss.ui.screens.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.testSettingsStore
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.work.RefreshScheduler
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var testScope: CoroutineScope
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository
    private lateinit var settings: SettingsStore
    private lateinit var scheduler: FakeScheduler

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private class FakeScheduler : RefreshScheduler {
        var periodicCalls = 0

        override fun schedulePeriodic() {
            periodicCalls++
        }

        override fun refreshNow() = Unit
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
        settings = testSettingsStore(context, testScope)
        scheduler = FakeScheduler()
    }

    @After
    fun tearDown() {
        database.close()
        testScope.cancel()
    }

    private fun viewModel(): SettingsViewModel = SettingsViewModel(
        settings = settings,
        repository = repository,
        imageLoader = ImageLoader.Builder(context).build(),
        scheduler = scheduler,
    )

    private suspend fun addArticle(id: String, extractedText: String?) {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = "Article",
                author = null,
                link = null,
                publishedAt = 1_000,
                feedHtml = "<p>Article</p>",
                extractedText = extractedText,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = 1_000,
                updatedAt = 1_000,
            ),
        )
    }

    @Test
    fun `cycleTheme moves system to light and persists to the store`() = runTest {
        val viewModel = viewModel()
        assertEquals(ThemeMode.SYSTEM, settings.themeMode.first())

        viewModel.cycleTheme()
        viewModel.themeMode.first { it == ThemeMode.LIGHT }

        assertEquals(ThemeMode.LIGHT, settings.themeMode.first())
    }

    @Test
    fun `cycleRefreshInterval moves 60 to 180 and reschedules`() = runTest {
        val viewModel = viewModel()
        assertEquals(60, settings.refreshIntervalMinutes.first())

        viewModel.cycleRefreshInterval()
        viewModel.refreshInterval.first { it == 180 }

        assertEquals(180, settings.refreshIntervalMinutes.first())
        assertEquals(1, scheduler.periodicCalls)
    }

    @Test
    fun `cycleRetention moves 500 to 1000`() = runTest {
        val viewModel = viewModel()
        assertEquals(500, settings.retentionCap.first())

        viewModel.cycleRetention()
        viewModel.retentionCap.first { it == 1000 }

        assertEquals(1000, settings.retentionCap.first())
    }

    @Test
    fun `clearCache clears cached text and sets a status`() = runTest {
        addArticle("a1", "full extracted text")
        val viewModel = viewModel()

        viewModel.clearCache()

        assertEquals(UiText.Label(R.string.status_cache_cleared), viewModel.status.first { it != null })
        assertNull(repository.getArticle("a1")?.extractedText)
    }

    @Test
    fun `setNotificationsEnabled persists the permission result`() = runTest {
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(false)
        viewModel.notificationsEnabled.first { !it }

        assertEquals(false, settings.notificationsEnabled.first())
    }

    @Test
    fun `status clears on the next settings action`() = runTest {
        val viewModel = viewModel()
        viewModel.clearCache()
        assertEquals(UiText.Label(R.string.status_cache_cleared), viewModel.status.first { it != null })

        viewModel.cycleTheme()

        assertNull(viewModel.status.value)
    }

    @Test
    fun `cycleRetention prunes every feed to the new cap`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        for (i in 1..102) {
            repository.upsertArticle(
                ArticleEntity(
                    id = "a$i",
                    feedId = feedId,
                    guid = "g$i",
                    title = "Article $i",
                    author = null,
                    link = null,
                    publishedAt = i.toLong(),
                    feedHtml = "<p>body</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = i.toLong(),
                    updatedAt = i.toLong(),
                ),
            )
        }
        settings.setRetentionCap(5000)
        val viewModel = viewModel()
        viewModel.retentionCap.first { it == 5000 }

        viewModel.cycleRetention()
        val status = viewModel.status.first { it != null }

        assertEquals(UiText.Label(R.string.status_keeping_newest, listOf(100)), status)
        assertEquals(100, settings.retentionCap.first())
        assertEquals(100, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
    }

    @Test
    fun `mark notifications prompted persists the flag`() = runTest {
        val viewModel = viewModel()

        viewModel.markNotificationsPrompted()
        viewModel.notificationsPrompted.first { it }

        assertTrue(settings.notificationsPrompted.first())
    }

    @Test
    fun `cycleHintBarStyle walks the entries and wraps`() = runTest {
        val viewModel = viewModel()
        assertEquals(HintBarStyle.DEFAULT, settings.hintBarStyle.first())

        viewModel.cycleHintBarStyle()
        viewModel.hintBarStyle.first { it == HintBarStyle.COMPACT }
        assertEquals(HintBarStyle.COMPACT, settings.hintBarStyle.first())

        viewModel.cycleHintBarStyle()
        viewModel.hintBarStyle.first { it == HintBarStyle.OFF }

        viewModel.cycleHintBarStyle()
        viewModel.hintBarStyle.first { it == HintBarStyle.DEFAULT }
        assertEquals(HintBarStyle.DEFAULT, settings.hintBarStyle.first())
    }

    @Test
    fun `cycleReaderTextSize persists values and wraps in display order`() = runTest {
        assertEquals(ReaderTextSize.STANDARD, settings.readerTextSize.first())
        val viewModel = viewModel()

        viewModel.cycleReaderTextSize()
        assertEquals(ReaderTextSize.LARGE, settings.readerTextSize.first())
        viewModel.cycleReaderTextSize()
        assertEquals(ReaderTextSize.SMALL, settings.readerTextSize.first())
        viewModel.cycleReaderTextSize()
        assertEquals(ReaderTextSize.STANDARD, settings.readerTextSize.first())

        val recreatedViewModel = viewModel()
        assertEquals(ReaderTextSize.STANDARD, recreatedViewModel.readerTextSize.first())
    }

    @Test
    fun `cycling settings backwards with direction -1 wraps cleanly`() = runTest {
        val viewModel = viewModel()

        viewModel.cycleTheme(-1)
        viewModel.themeMode.first { it == ThemeMode.DARK }
        assertEquals(ThemeMode.DARK, settings.themeMode.first())

        viewModel.cycleHintBarStyle(-1)
        viewModel.hintBarStyle.first { it == HintBarStyle.OFF }
        assertEquals(HintBarStyle.OFF, settings.hintBarStyle.first())

        viewModel.cycleRefreshInterval(-1)
        viewModel.refreshInterval.first { it == 30 }
        assertEquals(30, settings.refreshIntervalMinutes.first())

        viewModel.cycleRetention(-1)
        viewModel.retentionCap.first { it == 100 }
        assertEquals(100, settings.retentionCap.first())

        viewModel.cycleReaderTextSize(-1)
        viewModel.readerTextSize.first { it == ReaderTextSize.SMALL }
        assertEquals(ReaderTextSize.SMALL, settings.readerTextSize.first())
    }
}
