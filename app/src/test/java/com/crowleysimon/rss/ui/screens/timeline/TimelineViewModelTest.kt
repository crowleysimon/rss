package com.crowleysimon.rss.ui.screens.timeline

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.ArticleListItem
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.testSettingsStore
import com.crowleysimon.rss.work.RefreshScheduler
import com.crowleysimon.rss.work.RefreshSummary
import com.crowleysimon.rss.work.Refresher
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TimelineViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var testScope: CoroutineScope
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private class FakeRefresher : Refresher {
        var calls = 0
        override suspend fun refreshAll(): RefreshSummary {
            calls++
            return RefreshSummary(newArticles = 3, failedFeeds = 0)
        }

        override suspend fun refreshFeed(feedId: String): RefreshSummary = refreshAll()
    }

    private class FakeScheduler : RefreshScheduler {
        override fun schedulePeriodic() = Unit
        override fun refreshNow() = Unit
    }

    private class GatedRefresher : Refresher {
        val gate = CompletableDeferred<Unit>()
        var calls = 0

        override suspend fun refreshAll(): RefreshSummary {
            calls++
            gate.await()
            return RefreshSummary(newArticles = 3, failedFeeds = 0)
        }

        override suspend fun refreshFeed(feedId: String): RefreshSummary = refreshAll()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        testScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
    }

    @After
    fun tearDown() {
        database.close()
        testScope.cancel()
    }

    private fun viewModel(refresher: Refresher = FakeRefresher()): TimelineViewModel {
        return TimelineViewModel(
            repository = repository,
            refresher = refresher,
            scheduler = FakeScheduler(),
            settings = testSettingsStore(context, testScope),
            clock = clock,
        )
    }

    private suspend fun addArticle(feedId: String, id: String, publishedAt: Long = 1_000) {
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = id,
                author = null,
                link = null,
                publishedAt = publishedAt,
                feedHtml = "<p>$id</p>",
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = publishedAt,
                updatedAt = publishedAt,
            ),
        )
    }

    @Test
    fun `defaults to unread and cycles filters`() = runTest {
        val vm = viewModel()
        assertEquals(ArticleFilter.UNREAD, vm.filter.value)
        vm.cycleFilter()
        assertEquals(ArticleFilter.ALL, vm.filter.value)
        vm.cycleFilter()
        assertEquals(ArticleFilter.STARRED, vm.filter.value)
        vm.cycleFilter()
        assertEquals(ArticleFilter.SAVED_OFFLINE, vm.filter.value)
        vm.cycleFilter()
        assertEquals(ArticleFilter.UNREAD, vm.filter.value)
    }

    @Test
    fun `saved offline filter includes read items and respects feed and folder sources`() = runTest {
        val folderId = repository.addFolder("Tech")
        val feedA = repository.addFeed("A", "https://a.example/feed", null, null, null, null)
        val feedB = repository.addFeed("B", "https://b.example/feed", null, null, null, folderId)
        addArticle(feedA, "saved-read")
        addArticle(feedA, "unsaved-unread")
        addArticle(feedB, "saved-other-feed")
        repository.setSavedOffline("saved-read", true)
        repository.setRead("saved-read", true)
        repository.setSavedOffline("saved-other-feed", true)

        val feedResults = repository.observeTimeline(ArticleFilter.SAVED_OFFLINE, feedA, null).first()
        val folderResults = repository.observeTimeline(ArticleFilter.SAVED_OFFLINE, null, folderId).first()
        val allResults = repository.observeTimeline(ArticleFilter.SAVED_OFFLINE, null, null).first()

        assertEquals(listOf("saved-read"), feedResults.map { it.article.id })
        assertEquals(listOf("saved-other-feed"), folderResults.map { it.article.id })
        assertEquals(setOf("saved-read", "saved-other-feed"), allResults.map { it.article.id }.toSet())
    }

    @Test
    fun `saved offline timeline flow emits when an article is saved`() = runTest {
        val feedId = repository.addFeed("A", "https://a.example/feed", null, null, null, null)
        addArticle(feedId, "saved-later")
        val emissions = mutableListOf<List<ArticleListItem>>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.observeTimeline(ArticleFilter.SAVED_OFFLINE, null, null)
                .take(2)
                .toList(emissions)
        }

        runCurrent()
        assertEquals(1, emissions.size)
        assertEquals(emptyList<ArticleListItem>(), emissions[0])

        repository.setSavedOffline("saved-later", true)
        runCurrent()
        collector.join()

        assertEquals(listOf("saved-later"), emissions[1].map { it.article.id })
    }

    @Test
    fun `saved offline reader neighbors skip unsaved articles`() = runTest {
        val feedId = repository.addFeed("A", "https://a.example/feed", null, null, null, null)
        addArticle(feedId, "saved-older", 1_000)
        addArticle(feedId, "unsaved-before", 1_500)
        addArticle(feedId, "saved-current", 2_000)
        addArticle(feedId, "unsaved-after", 2_500)
        addArticle(feedId, "saved-newer", 3_000)
        repository.setSavedOffline("saved-older", true)
        repository.setSavedOffline("saved-current", true)
        repository.setSavedOffline("saved-newer", true)

        val neighbors = repository.neighbors("saved-current", ArticleFilter.SAVED_OFFLINE, feedId, null)

        assertEquals("saved-older" to "saved-newer", neighbors)
    }

    @Test
    fun `selection is kept by the view model across screen changes`() = runTest {
        val vm = viewModel()

        vm.moveSelection(2)

        assertEquals(2, vm.selectedIndex.value)
    }

    @Test
    fun `selection clamps when the timeline shrinks`() = runTest {
        val vm = viewModel()

        vm.moveSelection(4)
        vm.clampSelection(2)

        assertEquals(1, vm.selectedIndex.value)
    }

    @Test
    fun `refresh updates the summary state`() = runTest {
        val refresher = FakeRefresher()
        val vm = viewModel(refresher)

        vm.refreshNow()

        assertEquals(1, refresher.calls)
        assertEquals(RefreshUiState.Done(RefreshSummary(3, 0)), vm.refreshState.value)
    }

    @Test
    fun `refresh summary clears after the linger`() = runTest {
        val vm = viewModel()

        vm.refreshNow()
        vm.refreshState.first { it is RefreshUiState.Done }

        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(RefreshUiState.Idle, vm.refreshState.value)
    }

    @Test
    fun `header count follows the active filter and source`() = runTest {
        val feedA = repository.addFeed("A", "https://a.example/feed", null, null, null, null)
        val feedB = repository.addFeed("B", "https://b.example/feed", null, null, null, null)
        addArticle(feedA, "saved-read")
        repeat(37) { index -> addArticle(feedB, "unread-$index") }
        repository.setSavedOffline("saved-read", true)
        repository.setRead("saved-read", true)
        val vm = viewModel()

        assertEquals(37, vm.unreadTotal.first { it == 37 })

        vm.cycleFilter()
        assertEquals(38, vm.unreadTotal.first { it == 38 })

        vm.cycleFilter()
        assertEquals(0, vm.unreadTotal.first { it == 0 })

        vm.cycleFilter()
        assertEquals(1, vm.unreadTotal.first { it == 1 })

        vm.setSource(SourceFilter(folderId = null, feedId = feedB, label = "B"))
        assertEquals(0, vm.unreadTotal.first { it == 0 })

        vm.cycleFilter()
        assertEquals(37, vm.unreadTotal.first { it == 37 })
    }

    @Test
    fun `mark all read clears the unread timeline`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        repository.upsertArticle(
            ArticleEntity(
                id = "a1",
                feedId = feedId,
                guid = "g1",
                title = "One",
                author = null,
                link = null,
                publishedAt = 1_000,
                feedHtml = "<p>One</p>",
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = 1_000,
                updatedAt = 1_000,
            ),
        )
        val vm = viewModel()

        vm.markAllRead()

        assertEquals(0, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)
    }

    @Test
    fun `refresh ignores re-entry while running`() = runTest {
        val refresher = GatedRefresher()
        val vm = viewModel(refresher)

        vm.refreshNow()
        vm.refreshState.first { it == RefreshUiState.Refreshing }
        vm.refreshNow()

        refresher.gate.complete(Unit)
        vm.refreshState.first { it is RefreshUiState.Done }

        assertEquals(1, refresher.calls)
    }

    @Test
    fun `failing feeds respect the source filter`() = runTest {
        val feedA = repository.addFeed("A", "https://a.example/feed", null, null, null, null)
        val feedB = repository.addFeed("B", "https://b.example/feed", null, null, null, null)
        repository.upsertFeed(
            repository.getFeed(feedA)!!.copy(lastResult = "error", errorMessage = "HTTP 500"),
        )
        val vm = viewModel()

        assertEquals(1, vm.failingFeeds.first { it == 1 })

        vm.setSource(SourceFilter(feedId = feedB, folderId = null, label = "B"))

        assertEquals(0, vm.failingFeeds.first { it == 0 })
    }
}
