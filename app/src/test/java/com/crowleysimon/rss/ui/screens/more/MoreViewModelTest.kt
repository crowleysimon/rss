package com.crowleysimon.rss.ui.screens.more

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.OpmlExporter
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.ui.UiText
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MoreViewModelTest {
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun viewModel(): MoreViewModel = MoreViewModel(
        repository = repository,
        importer = OpmlImporter(repository),
        exporter = OpmlExporter(repository),
    )

    private suspend fun addArticle(feedId: String, id: String) {
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = id,
                author = null,
                link = null,
                publishedAt = 1_000,
                feedHtml = "<p>$id</p>",
                extractedText = null,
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
    fun `mark all read then undo restores the captured articles`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        addArticle(feedId, "a1")
        addArticle(feedId, "a2")
        val vm = viewModel()

        vm.markAllRead()
        vm.undoAvailable.first { it }
        assertEquals(0, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)

        vm.undoMarkAllRead()
        vm.undoAvailable.first { !it }
        assertEquals(2, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)
        assertEquals(UiText.Label(R.string.status_read_restored), vm.status.value)
    }

    @Test
    fun `clear undo drops the undo opportunity without restoring`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        addArticle(feedId, "a1")
        val vm = viewModel()

        vm.markAllRead()
        vm.undoAvailable.first { it }
        vm.clearUndo()

        assertFalse(vm.undoAvailable.value)
        assertEquals(0, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)
    }

    @Test
    fun `mark all read with nothing unread offers no undo`() = runTest {
        val vm = viewModel()

        vm.markAllRead()
        val status = vm.status.first { it != null }

        assertEquals(UiText.Label(R.string.status_no_unread_articles), status)
        assertFalse(vm.undoAvailable.value)
        assertTrue(repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().isEmpty())
    }

    @Test
    fun `marking all read again clears the previous undo`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        addArticle(feedId, "a1")
        val vm = viewModel()

        vm.markAllRead()
        vm.undoAvailable.first { it }
        vm.markAllRead()
        val status = vm.status.first { it == UiText.Label(R.string.status_no_unread_articles) }

        assertFalse(vm.undoAvailable.value)
        assertEquals(UiText.Label(R.string.status_no_unread_articles), status)
    }
}
