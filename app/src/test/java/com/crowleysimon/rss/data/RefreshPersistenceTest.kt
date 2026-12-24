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
import org.junit.Assert.assertNull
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

    @Test fun `blank guids never merge different links and preserve independent local state`() = runTest {
        for ((index, guid) in listOf("", " \t").withIndex()) {
            val repository = repository()
            val feedId = repository.addFeed("News", "https://$index.example/feed", null, null, null, null)
            val items = listOf(
                article(guid, "https://$index.example/first"),
                article(guid, "https://$index.example/second"),
            )

            assertEquals(RefreshOutcome.Updated(2), refresh(repository, feedId, items))
            val before = db.rssDao().articlesForFeed(feedId)
            assertEquals(2, before.size)
            assertTrue(before.all { it.guid == null })
            val first = before.single { it.link!!.endsWith("first") }
            val second = before.single { it.link!!.endsWith("second") }
            repository.setRead(first.id, true)
            repository.setStarred(second.id, true)

            assertEquals(RefreshOutcome.Updated(0), refresh(repository, feedId, items))
            val after = db.rssDao().articlesForFeed(feedId)
            assertEquals(before.map { it.id }.toSet(), after.map { it.id }.toSet())
            assertTrue(repository.getArticle(first.id)!!.read)
            assertTrue(repository.getArticle(second.id)!!.starred)
            assertFalse(repository.getArticle(first.id)!!.starred)
            assertFalse(repository.getArticle(second.id)!!.read)
            assertEquals(2, after.map { it.canonicalLink }.toSet().size)
        }
    }

    @Test fun `blank links preserve path-independent guid identity and own local state`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.com/feed", null, null, null, null)
        val items = listOf(
            article("guid-empty", ""),
            article("guid-spaces", " \t"),
        )
        assertEquals(RefreshOutcome.Updated(2), refresh(repository, feedId, items))
        val before = db.rssDao().articlesForFeed(feedId)
        assertEquals(2, before.size)
        assertEquals(setOf("guid-empty", "guid-spaces"), before.map { it.guid }.toSet())
        assertEquals(listOf("", " \t").toSet(), before.map { it.link }.toSet())
        assertTrue(before.all { it.canonicalLink == null })
        val empty = before.single { it.guid == "guid-empty" }
        val spaces = before.single { it.guid == "guid-spaces" }
        repository.setRead(empty.id, true)
        repository.setStarred(spaces.id, true)
        repository.saveExtractedText(empty.id, "empty link text")
        repository.saveExtractedText(spaces.id, "spaces link text")

        assertEquals(RefreshOutcome.Updated(0), refresh(repository, feedId, items))
        val after = db.rssDao().articlesForFeed(feedId)
        assertEquals(before.map { it.id }.toSet(), after.map { it.id }.toSet())
        assertEquals("", repository.getArticle(empty.id)!!.link)
        assertEquals(" \t", repository.getArticle(spaces.id)!!.link)
        assertTrue(repository.getArticle(empty.id)!!.read)
        assertTrue(repository.getArticle(spaces.id)!!.starred)
        assertEquals("empty link text", repository.getArticle(empty.id)!!.extractedText)
        assertEquals("spaces link text", repository.getArticle(spaces.id)!!.extractedText)
    }

    @Test fun `established link alias survives link and guid transitions`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.org/feed", null, null, null, null)
        val original = "https://example.com/story/"
        val moved = "https://example.com/moved"
        refresh(repository, feedId, listOf(article("guid-one", original)))
        val id = db.rssDao().articlesForFeed(feedId).single().id
        repository.setRead(id, true)
        repository.setStarred(id, true)
        repository.setSavedOffline(id, true)

        refresh(repository, feedId, listOf(article("guid-one", moved)))
        assertEquals(moved, repository.getArticle(id)!!.link)
        assertEquals("https://example.com/story", repository.getArticle(id)!!.canonicalLink)

        refresh(repository, feedId, listOf(article("guid-two", original)))
        val remaining = db.rssDao().articlesForFeed(feedId)
        assertEquals(1, remaining.size)
        val article = remaining.single()
        assertEquals(id, article.id)
        assertEquals("guid-two", article.guid)
        assertEquals(original, article.link)
        assertEquals("https://example.com/story", article.canonicalLink)
        assertTrue(article.read && article.starred && article.savedOffline)
    }

    @Test fun `matching guid and canonical siblings reconcile all local state`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.org/feed", null, null, null, null)
        suspend fun insert(id: String, guid: String, link: String, read: Boolean, starred: Boolean, saved: Boolean, text: String, editedAt: Long) {
            repository.upsertArticle(ArticleEntity(
                id = id, feedId = feedId, guid = guid, title = id, author = null, link = link,
                publishedAt = null, feedHtml = null, extractedText = text, imageUrl = null,
                read = read, starred = starred, savedOffline = saved, firstSeenAt = 1, updatedAt = editedAt,
            ))
        }
        insert("stable", "guid-one", "https://example.com/first", true, false, false, "old", 1)
        insert("alias", "guid-old", "https://example.com/second", false, true, true, "latest", 2)

        refresh(repository, feedId, listOf(article("guid-one", "https://example.com/second")))

        val remaining = db.rssDao().articlesForFeed(feedId).single()
        assertEquals("stable", remaining.id)
        assertEquals("https://example.com/first", remaining.canonicalLink)
        assertEquals("https://example.com/second", remaining.link)
        assertTrue(remaining.read && remaining.starred && !remaining.savedOffline)
        assertEquals(OfflineState.PARTIAL, remaining.offlineState)
        assertEquals("latest", remaining.extractedText)
    }

    @Test fun `clearing cache retains text for active offline states and starred articles`() = runTest {
        val repository = repository()
        val feedId = repository.addFeed("News", "https://example.org/feed", null, null, null, null)
        val states = listOf(
            Triple("saving", OfflineState.SAVING, false),
            Triple("partial", OfflineState.PARTIAL, false),
            Triple("saved", OfflineState.SAVED, true),
            Triple("starred", OfflineState.NONE, false),
            Triple("ordinary", OfflineState.NONE, false),
        )
        for ((id, state, saved) in states) {
            repository.upsertArticle(ArticleEntity(
                id = id, feedId = feedId, guid = id, title = id, author = null, link = null,
                publishedAt = null, feedHtml = null, extractedText = id, imageUrl = null,
                read = false, starred = id == "starred", savedOffline = saved,
                firstSeenAt = 1, updatedAt = 1, offlineState = state,
            ))
        }

        repository.clearCachedText()

        for (id in listOf("saving", "partial", "saved", "starred")) {
            assertEquals(id, repository.getArticle(id)!!.extractedText)
        }
        assertNull(repository.getArticle("ordinary")!!.extractedText)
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
