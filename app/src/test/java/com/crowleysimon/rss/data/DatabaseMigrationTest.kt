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
        context.deleteDatabase(name)
        val schema = SchemaBundle.deserialize(checkNotNull(checkNotNull(javaClass.classLoader)
            .getResourceAsStream("com.crowleysimon.rss.data.RssDatabase/1.json")))
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                schema.database.buildCreateQueries().forEach(db::execSQL)
                // Same raw identity, no primary-key collision, but a later extraction is kept.
                db.execSQL("PRAGMA user_version = 1")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build(),
        ).writableDatabase.apply {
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
            close()
        }
        val database = Room.databaseBuilder(context, RssDatabase::class.java, name)
            .addMigrations(DatabaseMigrations.MIGRATION_1_2).allowMainThreadQueries().build()
        val migrated = database.openHelper.writableDatabase // Runs production migration and Room's v2 validation.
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

    private fun SupportSQLiteDatabase.insertFeed(id: String, url: String, deletedAt: Long?, createdAt: Long = 1) {
        execSQL("INSERT INTO feeds(id,title,feedUrl,siteUrl,description,iconUrl,folderId,lastFetchedAt,lastResult,etag,lastModified,errorMessage,createdAt,updatedAt,deletedAt) VALUES(?,?,?,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,?,?,?)", arrayOf<Any?>(id, id, url, createdAt, deletedAt ?: createdAt, deletedAt))
    }

    private fun SupportSQLiteDatabase.insertArticle(id: String, feedId: String, read: Int = 0, starred: Int = 0, saved: Int = 0, extracted: String? = null) {
        execSQL("INSERT INTO articles(id,feedId,guid,title,author,link,publishedAt,feedHtml,extractedText,imageUrl,read,starred,savedOffline,firstSeenAt,updatedAt) VALUES(?,?,?,?,NULL,?,NULL,NULL,?,NULL,?,?,?,1,?)", arrayOf<Any?>(id, feedId, id, id, if (id == "article-removed") "https://example.com/removed" else "https://example.com/story/", extracted, read, starred, saved, if (extracted != null) 2 else 1))
    }

    private fun SupportSQLiteDatabase.count(sql: String) = query(sql).use { it.moveToFirst(); it.getInt(0) }
    private fun SupportSQLiteDatabase.string(sql: String) = query(sql).use { it.moveToFirst(); it.getString(0) }
}
