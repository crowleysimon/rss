package com.crowleysimon.rss.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RssRepositoryTest {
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

    private suspend fun addFeed(url: String = "https://example.com/feed"): String =
        repository.addFeed(title = "Example", feedUrl = url, siteUrl = null, description = null, iconUrl = null, folderId = null)

    private suspend fun addArticle(feedId: String, guid: String, title: String, publishedAt: Long? = null) =
        repository.upsertArticle(
            ArticleEntity(
                id = "$feedId:$guid",
                feedId = feedId,
                guid = guid,
                title = title,
                author = null,
                link = "https://example.com/$guid",
                publishedAt = publishedAt,
                feedHtml = "<p>$title body</p>",
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = clock.millis(),
                updatedAt = clock.millis(),
            ),
        )

    @Test
    fun `timeline filters by read state and source`() = runTest {
        val feedA = addFeed("https://a.example/feed")
        val feedB = addFeed("https://b.example/feed")
        addArticle(feedA, "1", "Alpha one", publishedAt = 1_000)
        addArticle(feedA, "2", "Alpha two", publishedAt = 2_000)
        addArticle(feedB, "1", "Beta one", publishedAt = 3_000)
        repository.setRead("$feedB:1", true)

        assertEquals(3, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
        assertEquals(2, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)
        assertEquals(2, repository.observeTimeline(ArticleFilter.ALL, feedA, null).first().size)
        assertEquals("Beta one", repository.observeTimeline(ArticleFilter.ALL, null, null).first().first().article.title)
    }

    @Test
    fun `neighbours respect the active filter`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha", publishedAt = 1_000)
        addArticle(feedId, "2", "Bravo", publishedAt = 2_000)
        addArticle(feedId, "3", "Charlie", publishedAt = 3_000)
        repository.setRead("$feedId:1", true)

        val all = repository.neighbors("$feedId:2", ArticleFilter.ALL, null, null)
        assertEquals("$feedId:1", all.first)
        assertEquals("$feedId:3", all.second)

        val unread = repository.neighbors("$feedId:2", ArticleFilter.UNREAD, null, null)
        assertNull(unread.first)
        assertEquals("$feedId:3", unread.second)
    }

    @Test
    fun `neighbours respect the active source`() = runTest {
        val folderId = repository.addFolder("Tech")
        val feedA = addFeed("https://a.example/feed")
        val feedB = addFeed("https://b.example/feed")
        repository.moveFeedToFolder(feedB, folderId)
        addArticle(feedA, "1", "Alpha one", publishedAt = 1_000)
        addArticle(feedA, "2", "Alpha two", publishedAt = 4_000)
        addArticle(feedB, "1", "Beta one", publishedAt = 2_000)
        addArticle(feedB, "2", "Beta two", publishedAt = 3_000)

        val feedScoped = repository.neighbors("$feedA:1", ArticleFilter.ALL, feedA, null)
        assertEquals("$feedA:2", feedScoped.second)

        val folderScoped = repository.neighbors("$feedB:1", ArticleFilter.ALL, null, folderId)
        assertNull(folderScoped.first)
        assertEquals("$feedB:2", folderScoped.second)

        val global = repository.neighbors("$feedA:1", ArticleFilter.ALL, null, null)
        assertEquals("$feedB:1", global.second)
    }

    @Test
    fun `an empty parse keeps metadata and marks the feed as failing`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha", publishedAt = 1_000)
        val feed = repository.getFeed(feedId)!!

        val newCount = repository.applyRefreshResult(
            feed = feed,
            parsed = ParsedFeed(
                title = "",
                siteUrl = "https://wrong.example",
                description = "wrong",
                iconUrl = null,
                articles = emptyList(),
            ),
            fetchedAt = 2_000,
            etag = "\"v2\"",
            lastModified = null,
            retentionCap = 500,
        )

        assertEquals(RefreshOutcome.FailedNotDestructive, newCount)
        val updated = repository.getFeed(feedId)!!
        assertEquals("Example", updated.title)
        assertNull(updated.siteUrl)
        assertNull(updated.description)
        assertEquals("error", updated.lastResult)
        assertEquals("Feed returned no items", updated.errorMessage)
        assertEquals(1, repository.observeTimeline(ArticleFilter.ALL, feedId, null).first().size)
    }

    @Test
    fun `an empty parse for a feed with no articles is still a success`() = runTest {
        val feedId = addFeed()
        val feed = repository.getFeed(feedId)!!

        val newCount = repository.applyRefreshResult(
            feed = feed,
            parsed = ParsedFeed("Fresh", null, null, null, emptyList()),
            fetchedAt = 2_000,
            etag = "\"v2\"",
            lastModified = null,
            retentionCap = 500,
        )

        assertEquals(RefreshOutcome.Updated(0), newCount)
        val updated = repository.getFeed(feedId)!!
        assertEquals("Fresh", updated.title)
        assertEquals("success", updated.lastResult)
    }

    @Test
    fun `deleting a folder ungroups live feeds but keeps tombstones grouped`() = runTest {
        val folderId = repository.addFolder("Tech")
        val liveFeed = addFeed("https://live.example/feed")
        val deletedFeed = addFeed("https://deleted.example/feed")
        repository.moveFeedToFolder(liveFeed, folderId)
        repository.moveFeedToFolder(deletedFeed, folderId)
        repository.deleteFeed(deletedFeed)

        repository.deleteFolder(folderId)

        assertNull(repository.getFeed(liveFeed)!!.folderId)
        assertEquals(folderId, repository.getFeed(deletedFeed)!!.folderId)
        assertNull(repository.getFolderByName("Tech"))
    }

    @Test
    fun `search treats percent and underscore literally`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "100% done")
        addArticle(feedId, "2", "Other")

        assertEquals(1, repository.search("%").first().size)
        assertEquals(0, repository.search("_").first().size)
    }

    @Test
    fun `duplicate entries within one parse are stored and counted once`() = runTest {
        val feedId = addFeed()
        val feed = repository.getFeed(feedId)!!
        val duplicate = ParsedArticle(
            guid = "same-guid",
            title = "One",
            author = null,
            link = "https://example.com/1",
            publishedAt = 1_000,
            contentHtml = "<p>One</p>",
            imageUrl = null,
        )

        val newCount = repository.applyRefreshResult(
            feed = feed,
            parsed = ParsedFeed("Example", null, null, null, listOf(duplicate, duplicate)),
            fetchedAt = 2_000,
            etag = null,
            lastModified = null,
            retentionCap = 500,
        )

        assertEquals(RefreshOutcome.Updated(1), newCount)
        assertEquals(1, repository.observeTimeline(ArticleFilter.ALL, feedId, null).first().size)
    }

    @Test
    fun `addFeedIfAbsent inserts once and reports the duplicate`() = runTest {
        val first = repository.addFeedIfAbsent(
            title = "Example",
            feedUrl = "https://example.com/feed",
            siteUrl = null,
            description = null,
            iconUrl = null,
            folderId = null,
        )
        val second = repository.addFeedIfAbsent(
            title = "Example",
            feedUrl = "https://example.com/feed",
            siteUrl = null,
            description = null,
            iconUrl = null,
            folderId = null,
        )

        assertTrue(first)
        assertFalse(second)
        assertEquals(1, repository.observeFeeds().first().size)
    }

    @Test
    fun `starred filter and toggles work`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha")
        repository.setStarred("$feedId:1", true)

        assertEquals(1, repository.observeTimeline(ArticleFilter.STARRED, null, null).first().size)
        assertEquals("Example", repository.observeTimeline(ArticleFilter.STARRED, null, null).first().single().feedTitle)
    }

    @Test
    fun `toggle starred flips the stored value atomically`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha")

        repository.toggleStarred("$feedId:1")

        assertTrue(repository.getArticle("$feedId:1")!!.starred)

        repository.toggleStarred("$feedId:1")

        assertFalse(repository.getArticle("$feedId:1")!!.starred)
    }

    @Test
    fun `mark all read respects the feed filter`() = runTest {
        val feedA = addFeed("https://a.example/feed")
        val feedB = addFeed("https://b.example/feed")
        addArticle(feedA, "1", "Alpha")
        addArticle(feedB, "1", "Beta")

        repository.markAllRead(feedId = feedA, folderId = null, updatedAt = clock.millis())

        assertTrue(repository.observeArticle("$feedA:1").first()!!.read)
        assertFalse(repository.observeArticle("$feedB:1").first()!!.read)
    }

    @Test
    fun `search matches title and body case-insensitively`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Kotlin news")
        addArticle(feedId, "2", "Something else")

        assertEquals(1, repository.search("kotlin").first().size)
        assertEquals(2, repository.search("BODY").first().size)
    }

    @Test
    fun `pruning keeps the newest articles and never drops starred or saved`() = runTest {
        val feedId = addFeed()
        for (i in 1..5) addArticle(feedId, "$i", "Article $i", publishedAt = i * 1_000L)
        repository.setStarred("$feedId:1", true)
        repository.setSavedOffline("$feedId:2", true)

        repository.pruneArticles(feedId, keep = 2)

        val remaining = repository.observeTimeline(ArticleFilter.ALL, feedId, null).first().map { it.article.guid }
        assertEquals(setOf("1", "2", "4", "5"), remaining.toSet())
    }

    @Test
    fun `soft-deleting a feed hides it and its articles`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha")

        repository.deleteFeed(feedId)

        assertNull(repository.observeFeed(feedId).first())
        assertEquals(0, repository.observeTimeline(ArticleFilter.ALL, null, null).first().size)
    }

    @Test
    fun `folder assignment is reflected in the feed list`() = runTest {
        val folderId = repository.addFolder("Tech")
        val feedId = addFeed()
        repository.moveFeedToFolder(feedId, folderId)

        val feed = repository.observeFeedsWithCounts().first().single()
        assertEquals(folderId, feed.feed.folderId)
    }

    @Test
    fun `allArticleIds returns every stored article`() = runTest {
        val feedA = addFeed("https://a.example/feed")
        val feedB = addFeed("https://b.example/feed")
        addArticle(feedA, "1", "Alpha")
        addArticle(feedB, "2", "Beta")

        assertEquals(setOf("$feedA:1", "$feedB:2"), repository.liveArticleIds().toSet())
    }

    @Test
    fun `live article ids exclude soft-deleted feeds`() = runTest {
        val liveFeed = addFeed("https://live.example/feed")
        val deletedFeed = addFeed("https://deleted.example/feed")
        addArticle(liveFeed, "1", "Alpha")
        addArticle(deletedFeed, "2", "Beta")

        repository.deleteFeed(deletedFeed)

        assertEquals(setOf("$liveFeed:1"), repository.liveArticleIds().toSet())
    }

    @Test
    fun `restore unread brings back exactly the captured articles`() = runTest {
        val feedId = addFeed()
        addArticle(feedId, "1", "Alpha")
        addArticle(feedId, "2", "Beta")
        repository.setRead("$feedId:1", true)

        val ids = repository.unreadArticleIds()
        repository.markAllRead(null, null)
        assertEquals(0, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)

        repository.restoreUnread(ids)

        val unread = repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().map { it.article.guid }
        assertEquals(setOf("2"), unread.toSet())
    }

    @Test
    fun `restore unread handles more ids than one chunk`() = runTest {
        val feedId = addFeed()
        val ids = (1..501).map { index ->
            val id = "$feedId:$index"
            repository.upsertArticle(
                ArticleEntity(
                    id = id,
                    feedId = feedId,
                    guid = "$index",
                    title = "Article $index",
                    author = null,
                    link = null,
                    publishedAt = index.toLong(),
                    feedHtml = "<p>body</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = clock.millis(),
                    updatedAt = clock.millis(),
                ),
            )
            id
        }
        repository.markAllRead(null, null)

        repository.restoreUnread(ids)

        assertEquals(501, repository.observeTimeline(ArticleFilter.UNREAD, null, null).first().size)
    }

    @Test
    fun `prune all applies the cap to every feed`() = runTest {
        val feedA = addFeed("https://a.example/feed")
        val feedB = addFeed("https://b.example/feed")
        for (i in 1..3) {
            addArticle(feedA, "$i", "A$i", publishedAt = i * 1_000L)
            addArticle(feedB, "$i", "B$i", publishedAt = i * 1_000L)
        }

        repository.pruneAll(2)

        assertEquals(2, repository.observeTimeline(ArticleFilter.ALL, feedA, null).first().size)
        assertEquals(2, repository.observeTimeline(ArticleFilter.ALL, feedB, null).first().size)
    }
}
