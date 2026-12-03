package com.crowleysimon.rss.ui.screens.search

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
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
class SearchViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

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

    private suspend fun addArticle(feedId: String, guid: String, title: String, body: String) {
        repository.upsertArticle(
            ArticleEntity(
                id = "$feedId:$guid",
                feedId = feedId,
                guid = guid,
                title = title,
                author = null,
                link = null,
                publishedAt = 1_000,
                feedHtml = "<p>$body</p>",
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
    fun `debounced query matches titles and bodies`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        addArticle(feedId, "1", "Kotlin news", "Kotlin coroutines")
        addArticle(feedId, "2", "Gardening", "Planting in the body of the garden")
        val viewModel = SearchViewModel(repository, clock)
        val collectJob = launch { viewModel.results.collect {} }
        advanceUntilIdle()

        viewModel.setQuery("kotlin")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(1, viewModel.results.value.size)
        assertEquals("Kotlin news", viewModel.results.value.single().article.title)

        viewModel.setQuery("")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(0, viewModel.results.value.size)

        viewModel.setQuery("body")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(1, viewModel.results.value.size)
        assertEquals("Gardening", viewModel.results.value.single().article.title)

        collectJob.cancel()
    }

    @Test
    fun `clearing the query empties results immediately`() = runTest {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        addArticle(feedId, "1", "Kotlin news", "Kotlin coroutines")
        val viewModel = SearchViewModel(repository, clock)
        val collectJob = launch { viewModel.results.collect {} }
        advanceUntilIdle()

        viewModel.setQuery("kotlin")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(1, viewModel.results.value.size)

        viewModel.setQuery("")
        runCurrent()

        assertEquals(0, viewModel.results.value.size)
        collectJob.cancel()
    }
}
