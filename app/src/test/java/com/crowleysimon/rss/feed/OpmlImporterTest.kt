package com.crowleysimon.rss.feed

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpmlImporterTest {
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private val document = OpmlDocument(
        folders = listOf(
            OpmlFolder(
                name = "Tech",
                feeds = listOf(
                    OpmlFeed(
                        title = "Example",
                        xmlUrl = "https://example.com/feed",
                        htmlUrl = "https://example.com",
                    ),
                ),
            ),
        ),
        ungrouped = listOf(
            OpmlFeed(title = "Loose", xmlUrl = "https://loose.example/feed", htmlUrl = null),
        ),
    )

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

    @Test
    fun `import creates the folder and both feeds`() = runTest {
        val summary = OpmlImporter(repository).import(document)

        assertEquals(ImportSummary(added = 2, skipped = 0), summary)
        val folders = repository.observeFolders().first()
        assertEquals(1, folders.size)
        val feeds = repository.observeFeeds().first()
        assertEquals(2, feeds.size)
        val grouped = feeds.first { it.feedUrl == "https://example.com/feed" }
        assertEquals(folders.single().id, grouped.folderId)
        val ungrouped = feeds.first { it.feedUrl == "https://loose.example/feed" }
        assertNull(ungrouped.folderId)
    }

    @Test
    fun `importing the same document twice skips existing feeds`() = runTest {
        val importer = OpmlImporter(repository)

        importer.import(document)
        val summary = importer.import(document)

        assertEquals(ImportSummary(added = 0, skipped = 2), summary)
        assertEquals(2, repository.observeFeeds().first().size)
        assertEquals(1, repository.observeFolders().first().size)
    }

    @Test
    fun `import reuses an existing folder ignoring case`() = runTest {
        repository.addFolder("Tech")
        val lowerCase = OpmlDocument(
            folders = listOf(
                OpmlFolder(
                    name = "tech",
                    feeds = listOf(
                        OpmlFeed("Example", "https://example.com/feed", null),
                    ),
                ),
            ),
            ungrouped = emptyList(),
        )

        OpmlImporter(repository).import(lowerCase)

        val folders = repository.observeFolders().first()
        assertEquals(1, folders.size)
        val feed = repository.observeFeeds().first().single()
        assertEquals(folders.single().id, feed.folderId)
    }
}
