@file:Suppress("RestrictedApi")

package com.crowleysimon.rss.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.bundle.SchemaBundle
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Uses the exported schema to create v1; opening Room performs its v2 schema validation. */
@RunWith(RobolectricTestRunner::class)
class DatabaseMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `v1 migration merges duplicate feeds articles and tombstones with local state`() {
        val name = "rss-v1-migration"
        val database = migrate(name) {
            insertFeed("older", "https://Example.com/feed", deletedAt = null)
            insertFeed("newer", "https://example.com/feed/", deletedAt = null, createdAt = 2)
            insertFeed("removed", "https://example.com/feed", deletedAt = 3)
            insertArticle("article-old", "older", read = 1, starred = 1, saved = 1, extracted = "latest extraction")
            insertArticle("article-new", "newer")
            insertArticle("article-removed", "removed", saved = 1)
            insertFeed("tomb-old", "https://Example.com/archive", deletedAt = 1)
            insertFeed("tomb-new", "https://example.com/archive/", deletedAt = 3)
            insertArticle("archive-old", "tomb-old")
            insertArticle("archive-new", "tomb-new")
        }
        val migrated = database.openHelper.writableDatabase
        assertEquals(2, migrated.count("SELECT COUNT(*) FROM feeds"))
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM feeds WHERE deletedAt IS NULL"))
        assertTrue(migrated.query("PRAGMA foreign_key_check").use { !it.moveToFirst() })
        // The old GUID-priority ids share this link, so migration reconciles them too.
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE feedId = 'older' AND canonicalLink = 'https://example.com/story'"))
        // The removed duplicate has a distinct article that must not be aliased to the two above.
        assertEquals(2, migrated.count("SELECT COUNT(*) FROM articles WHERE feedId = 'older'"))
        assertEquals(3, migrated.count("SELECT COUNT(*) FROM articles"))
        assertEquals(3, migrated.count("SELECT COUNT(*) FROM articles WHERE canonicalLink IS NOT NULL"))
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE feedId = 'older' AND read = 1 AND starred = 1 AND extractedText = 'latest extraction' AND savedOffline = 0 AND offlineState = 'partial'"))
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE feedId = 'tomb-new'"))
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE id = 'article-removed' AND savedOffline = 1 AND offlineState = 'saved'"))
        assertEquals("https://example.com/archive", migrated.string("SELECT canonicalFeedUrl FROM feeds WHERE id = 'tomb-new'"))
        val repository = RssRepository(database.rssDao(), Clock.systemUTC())
        runBlocking {
            repository.deleteFeed("older")
            val restored = repository.subscribe("Restored", "https://EXAMPLE.com/feed/", null, null, null, null)
            val archived = repository.subscribe("Archived", "https://example.com/archive/", null, null, null, null)
            assertTrue(restored.added && archived.added)
            assertEquals("older", restored.feedId)
            assertEquals("tomb-new", archived.feedId)
            assertEquals(2, repository.activeFeeds().size)
            assertNull(repository.getFeed(restored.feedId)!!.deletedAt)
        }
        database.close()
        context.deleteDatabase(name)
    }

    @Test fun `v1 migration merges transitive guid link groups and preserves distinct blank guid articles`() {
        val name = "rss-v1-transitive-migration"
        val database = migrate(name) {
            insertFeed("feed", "https://example.com/feed", deletedAt = null)
            insertArticle("article-a", "feed", guid = "guid-one", link = "https://example.com/X", title = "A",
                author = "Author A", feedHtml = "A body", image = "A image", read = 1, starred = 1, saved = 1,
                extracted = "old extraction", firstSeenAt = 1, updatedAt = 10)
            insertArticle("article-b", "feed", guid = "guid-one", link = "https://example.com/Y", title = "B",
                firstSeenAt = 2, updatedAt = 20)
            insertArticle("article-c", "feed", guid = "guid-two", link = "https://example.com/Y/", title = "C",
                author = "Author C", feedHtml = "C body", image = "C image", extracted = "latest extraction",
                firstSeenAt = 3, updatedAt = 30)
            insertArticle("different", "feed", guid = "different", link = "https://example.com/different",
                extracted = "keep different", firstSeenAt = 4, updatedAt = 40)
            insertArticle("blank", "feed", guid = "", link = "https://example.com/blank", firstSeenAt = 5)
            insertArticle("whitespace", "feed", guid = " \t", link = "https://example.com/whitespace", firstSeenAt = 6)
            insertArticle("empty-link", "feed", guid = "guid-empty-link", link = "", title = "Empty link",
                author = "Author empty", image = "https://example.com/empty.png", read = 1, firstSeenAt = 7, updatedAt = 7)
            insertArticle("space-link", "feed", guid = "guid-space-link", link = " \t", title = "Space link",
                author = "Author space", image = "https://example.com/space.png", starred = 1, firstSeenAt = 8, updatedAt = 8)
        }
        val migrated = database.openHelper.writableDatabase

        assertEquals(6, migrated.count("SELECT COUNT(*) FROM articles"))
        assertEquals(0, migrated.count("SELECT COUNT(*) FROM articles WHERE id IN ('article-a', 'article-b')"))
        migrated.query("SELECT guid, title, author, link, canonicalLink, feedHtml, imageUrl, extractedText, read, starred, savedOffline, offlineState, firstSeenAt, updatedAt FROM articles WHERE id = 'article-c'").use { row ->
            assertTrue(row.moveToFirst())
            assertEquals(
                listOf("guid-two", "C", "Author C", "https://example.com/Y/", "https://example.com/X",
                    "C body", "C image", "latest extraction", "1", "1", "0", "partial", "1", "30"),
                (0 until row.columnCount).map { row.getString(it) },
            )
        }
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE id = 'different' AND extractedText = 'keep different'"))
        assertEquals(2, migrated.count("SELECT COUNT(*) FROM articles WHERE id IN ('blank', 'whitespace') AND guid IS NULL"))
        assertTrue(migrated.query("PRAGMA foreign_key_check").use { !it.moveToFirst() })
        assertEquals(1, migrated.count("SELECT COUNT(*) FROM articles WHERE feedId = 'feed' AND canonicalLink = 'https://example.com/X'"))
        for (id in listOf("empty-link", "space-link")) {
            migrated.query("SELECT rowid, guid, link, canonicalLink, title, author, imageUrl, read, starred FROM articles WHERE id = ?", arrayOf(id)).use { row ->
                assertTrue(row.moveToFirst())
                assertTrue(row.getString(0).toLong() > 0)
                assertNull(row.getString(3))
                assertEquals(if (id == "empty-link") "" else " \t", row.getString(2))
                assertEquals(if (id == "empty-link") "Empty link" else "Space link", row.getString(4))
                assertEquals(if (id == "empty-link") "Author empty" else "Author space", row.getString(5))
                assertEquals("https://example.com/${if (id == "empty-link") "empty" else "space"}.png", row.getString(6))
                assertTrue(row.getInt(7) == 1 || row.getInt(8) == 1)
            }
        }
        assertEquals(2, migrated.count("SELECT COUNT(*) FROM articles WHERE id IN ('empty-link', 'space-link') AND canonicalLink IS NULL"))
        database.close()
        context.deleteDatabase(name)
    }

    private fun migrate(name: String, seed: SupportSQLiteDatabase.() -> Unit): RssDatabase {
        context.deleteDatabase(name)
        val schema = SchemaBundle.deserialize(checkNotNull(checkNotNull(javaClass.classLoader)
            .getResourceAsStream("com.crowleysimon.rss.data.RssDatabase/1.json")))
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                schema.database.buildCreateQueries().forEach(db::execSQL)
                db.execSQL("PRAGMA user_version = 1")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build(),
        ).writableDatabase.apply {
            seed()
            close()
        }
        return Room.databaseBuilder(context, RssDatabase::class.java, name)
            .addMigrations(DatabaseMigrations.MIGRATION_1_2).allowMainThreadQueries().build()
            .also { it.openHelper.writableDatabase } // Production migration and Room's v2 validation.
    }

    private fun SupportSQLiteDatabase.insertFeed(id: String, url: String, deletedAt: Long?, createdAt: Long = 1) {
        execSQL("INSERT INTO feeds(id,title,feedUrl,siteUrl,description,iconUrl,folderId,lastFetchedAt,lastResult,etag,lastModified,errorMessage,createdAt,updatedAt,deletedAt) VALUES(?,?,?,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,?,?,?)", arrayOf<Any?>(id, id, url, createdAt, deletedAt ?: createdAt, deletedAt))
    }

    private fun SupportSQLiteDatabase.insertArticle(
        id: String,
        feedId: String,
        read: Int = 0,
        starred: Int = 0,
        saved: Int = 0,
        extracted: String? = null,
        guid: String? = id,
        link: String = if (id == "article-removed") "https://example.com/removed" else "https://example.com/story/",
        title: String = id,
        author: String? = null,
        feedHtml: String? = null,
        image: String? = null,
        firstSeenAt: Long = 1,
        updatedAt: Long = if (extracted != null) 2 else 1,
    ) {
        execSQL("INSERT INTO articles(id,feedId,guid,title,author,link,publishedAt,feedHtml,extractedText,imageUrl,read,starred,savedOffline,firstSeenAt,updatedAt) VALUES(?,?,?,?,?,?,NULL,?,?,?,?,?,?,?,?)", arrayOf<Any?>(id, feedId, guid, title, author, link, feedHtml, extracted, image, read, starred, saved, firstSeenAt, updatedAt))
    }

    private fun SupportSQLiteDatabase.count(sql: String) = query(sql).use { it.moveToFirst(); it.getInt(0) }
    private fun SupportSQLiteDatabase.string(sql: String) = query(sql).use { it.moveToFirst(); it.getString(0) }
}
