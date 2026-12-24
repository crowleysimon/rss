package com.crowleysimon.rss.data

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RefreshPersistenceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneId.of("UTC"))
    private lateinit var db: RssDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun tearDown() { db.close() }

    private fun repository(dao: RssDao = db.rssDao()) = RssRepository(dao, clock)

    private fun article(guid: String, link: String? = "https://example.com/story/") = ParsedArticle(
        guid, "Server title", null, link, 100L, "<p>Server body</p>", null,
    )

    @Test fun `empty existing feed is typed failure and matches persisted error`() = runTest {
        val feedId = repository().addFeed("News", "https://example.org/feed", null, null, null, null)
        val repo = repository()
        refresh(repo, feedId, listOf(article("one")))
        assertEquals("success", repo.getFeed(feedId)!!.lastResult)
        assertEquals(RefreshOutcome.FailedNotDestructive, refresh(repo, feedId, emptyList()))
        assertEquals("error", repo.getFeed(feedId)!!.lastResult)
    }

    private suspend fun refresh(
        repository: RssRepository,
        feedId: String,
        items: List<ParsedArticle>,
        keep: Int = 500,
        fetchedFeed: FeedEntity? = null,
    ) =
        repository.applyRefreshResult(
            fetchedFeed ?: repository.getFeed(feedId)!!,
            ParsedFeed("Remote feed", "https://example.com", "Remote description", null, items),
            2_000L, "v2", null, keep,
        )

    @Test fun `refresh preserves current local fields and reconciles changed guid by link`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.com/feed", null, null, null, null)
        assertEquals(RefreshOutcome.Updated(1), refresh(repository, feedId, listOf(article("old-guid"))))
        val original = repository.getFeed(feedId)!!
        val id = db.rssDao().articlesForFeed(feedId).single().id
        val folder = repository.addFolder("Saved")
        repository.setRead(id, true)
        repository.setStarred(id, true)
        repository.setSavedOffline(id, true)
        repository.saveExtractedText(id, "<p>Saved extraction</p>")
        repository.renameFeed(feedId, "My title")
        repository.moveFeedToFolder(feedId, folder)

        assertEquals(RefreshOutcome.Updated(0), refresh(repository, feedId, listOf(article("new-guid")), fetchedFeed = original))
        assertEquals(RefreshOutcome.Updated(0), refresh(repository, feedId, listOf(article("new-guid", link = null))))
        assertEquals(RefreshOutcome.Updated(0), refresh(repository, feedId, listOf(article("third-guid"))))
        assertEquals(1, db.rssDao().articlesForFeed(feedId).size)
        val current = repository.getArticle(id)!!
        assertEquals("third-guid", current.guid)
        assertEquals("Server title", current.title)
        assertTrue(current.read)
        assertTrue(current.starred)
        assertTrue(current.savedOffline)
        assertEquals("<p>Saved extraction</p>", current.extractedText)
        assertEquals(1, db.rssDao().articlesForFeed(feedId).size)
        assertEquals("My title", repository.getFeed(feedId)!!.title)
        assertEquals(folder, repository.getFeed(feedId)!!.folderId)
        assertEquals("v2", repository.getFeed(feedId)!!.etag)
    }

    @Test fun `deleted feed cannot be restored by refresh`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.com/feed", null, null, null, null)
        repository.deleteFeed(feedId)
        refresh(repository, feedId, listOf(article("one")))
        assertNotNull(repository.getFeed(feedId)!!.deletedAt)
        assertEquals(0, db.rssDao().articlesForFeed(feedId).size)
    }

    @Test fun `feed and article inserts update status and prune roll back together`() = runTest {
        for (failure in listOf("article", "feed", "prune")) {
            val trigger = "abort_${failure}_test"
            db.openHelper.writableDatabase.execSQL(
                when (failure) {
                    "article" -> "CREATE TRIGGER $trigger BEFORE INSERT ON articles BEGIN SELECT RAISE(ABORT, 'article write'); END"
                    "feed" -> "CREATE TRIGGER $trigger BEFORE UPDATE OF siteUrl ON feeds BEGIN SELECT RAISE(ABORT, 'feed write'); END"
                    else -> "CREATE TRIGGER $trigger BEFORE DELETE ON articles BEGIN SELECT RAISE(ABORT, 'prune'); END"
                },
            )
            val repository = repository()
            val feedId = repository.addFeed("News", "https://$failure.example/feed", null, null, null, null)
            val result = runCatching { refresh(repository, feedId, listOf(article("one")), keep = 0) }
            assertTrue(failure, result.isFailure)
            assertEquals(failure, 0, db.rssDao().articlesForFeed(feedId).size)
            assertEquals(failure, null, repository.getFeed(feedId)!!.lastFetchedAt)
            assertEquals(failure, null, repository.getFeed(feedId)!!.siteUrl)
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER $trigger")
        }
    }

    @Test fun `subscription canonicalizes deduplicates and restores tombstone with local state`() = runTest {
        val repository = repository()
        val first = repository.subscribe("Original", "HTTPS://Example.COM/feed/", null, null, null, null)
        val duplicate = repository.subscribe("Duplicate", "https://example.com/feed", null, null, null, null)
        assertTrue(first.added)
        assertFalse(duplicate.added)
        assertEquals(first.feedId, duplicate.feedId)
        assertEquals("https://example.com/feed", repository.getFeed(first.feedId)!!.feedUrl)
        repository.renameFeed(first.feedId, "Mine")
        repository.deleteFeed(first.feedId)
        val restored = repository.subscribe("New metadata", "https://EXAMPLE.com/feed/", null, null, null, null)
        assertTrue(restored.added)
        assertEquals(first.feedId, restored.feedId)
        assertEquals("Mine", repository.getFeed(first.feedId)!!.title)
        assertEquals(1, repository.observeFeeds().first().size)
    }

}
