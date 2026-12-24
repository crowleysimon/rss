package com.crowleysimon.rss.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.crowleysimon.rss.network.FeedUrl

object DatabaseMigrations {
    private data class LegacyArticle(
        val id: String,
        val feedId: String,
        val guid: String?,
        val canonicalLink: String?,
        val read: Boolean,
        val starred: Boolean,
        val savedOffline: Boolean,
        val extractedText: String?,
        val updatedAt: Long,
    )

    private data class LegacyFeed(
        val id: String,
        val canonicalUrl: String,
        val createdAt: Long,
        val updatedAt: Long,
        val deletedAt: Long?,
    )

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val feeds = readFeeds(db)
            // A renamed parent carries the children's foreign-key reference in SQLite.
            // Rename the children too, then recreate the final parent name before them.
            db.execSQL("ALTER TABLE feeds RENAME TO feeds_v1")
            db.execSQL("ALTER TABLE articles RENAME TO articles_v1")
            db.execSQL(CREATE_FEEDS)
            db.execSQL(CREATE_ARTICLES)
            feeds.forEach { old ->
                db.execSQL("""INSERT INTO feeds SELECT id, title, feedUrl, ?, siteUrl, description,
                    iconUrl, folderId, lastFetchedAt, lastResult, etag, lastModified, errorMessage,
                    createdAt, updatedAt, deletedAt,
                    CASE WHEN updatedAt > COALESCE(lastFetchedAt, createdAt) THEN 1 ELSE 0 END
                    FROM feeds_v1 WHERE id = ?""", arrayOf(old.canonicalUrl, old.id))
            }

            feeds.groupBy { it.canonicalUrl }.values.filter { it.size > 1 }.forEach { duplicates ->
                val active = duplicates.filter { it.deletedAt == null }
                // The oldest live subscription wins. If all are tombstones, retain the
                // most recently changed tombstone; re-subscription restores that same row.
                val survivor = active.minWithOrNull(compareBy(LegacyFeed::createdAt, LegacyFeed::id))
                    ?: duplicates.maxWithOrNull(compareBy(LegacyFeed::updatedAt, LegacyFeed::id))!!
                duplicates.filterNot { it.id == survivor.id }.forEach { duplicate ->
                    db.execSQL("UPDATE articles_v1 SET feedId = ? WHERE feedId = ?", arrayOf(survivor.id, duplicate.id))
                    db.execSQL("DELETE FROM feeds WHERE id = ?", arrayOf(duplicate.id))
                }
            }
            // Read after reparenting so aliases from canonical duplicate feeds merge together.
            val articles = readArticles(db)
            db.execSQL("""INSERT INTO articles SELECT id, feedId, guid, title, author, link, NULL,
                publishedAt, feedHtml, extractedText, imageUrl, read, starred, savedOffline,
                firstSeenAt, updatedAt, CASE WHEN savedOffline != 0 THEN 'saved' ELSE 'none' END
                FROM articles_v1""")
            articles.groupBy { it.feedId to (it.canonicalLink ?: it.guid) }
                .filterKeys { it.second != null }
                .values.filter { it.size > 1 }
                .forEach { duplicates ->
                    // Favour the most recently edited extraction, but never lose another
                    // duplicate's read/star flag while merging its history.
                    val survivor = duplicates.maxWithOrNull(
                        compareBy<LegacyArticle> { it.updatedAt }.thenBy { it.id },
                    )!!
                    val state = if (duplicates.all { it.savedOffline }) OfflineState.SAVED else
                        if (duplicates.any { it.savedOffline }) OfflineState.PARTIAL else OfflineState.NONE
                    db.execSQL("""UPDATE articles SET read = ?, starred = ?,
                        extractedText = ?, savedOffline = ?, offlineState = ? WHERE id = ?""",
                        arrayOf<Any?>(duplicates.any { it.read }, duplicates.any { it.starred },
                            survivor.extractedText, state == OfflineState.SAVED, state, survivor.id))
                    duplicates.filterNot { it.id == survivor.id }.forEach { duplicate ->
                        db.execSQL("DELETE FROM articles WHERE id = ?", arrayOf(duplicate.id))
                    }
                }
            articles.forEach { article ->
                db.execSQL("UPDATE articles SET canonicalLink = ? WHERE id = ?",
                    arrayOf(article.canonicalLink, article.id))
            }
            // Never remove a legacy parent while its original children still refer to it.
            // Both v2 copies are complete now, and dropping the old child first preserves
            // history even when SQLite has rewritten the foreign key to the renamed parent.
            db.execSQL("DROP TABLE articles_v1")
            db.execSQL("DROP TABLE feeds_v1")
            db.execSQL("CREATE UNIQUE INDEX index_feeds_canonicalFeedUrl ON feeds(canonicalFeedUrl)")
            db.execSQL("CREATE INDEX index_feeds_folderId ON feeds(folderId)")
            db.execSQL("CREATE INDEX index_articles_feedId ON articles(feedId)")
            db.execSQL("CREATE INDEX index_articles_read ON articles(read)")
            db.execSQL("CREATE INDEX index_articles_starred ON articles(starred)")
            db.execSQL("CREATE INDEX index_articles_publishedAt ON articles(publishedAt)")
            db.execSQL("CREATE INDEX index_articles_feedId_canonicalLink ON articles(feedId, canonicalLink)")
        }

        private fun readArticles(db: SupportSQLiteDatabase) = db.query(
            """SELECT id, feedId, guid, link, read, starred, savedOffline,
                extractedText, updatedAt FROM articles_v1""",
        ).use { cursor ->
            val id = cursor.getColumnIndexOrThrow("id")
            val feedId = cursor.getColumnIndexOrThrow("feedId")
            val guid = cursor.getColumnIndexOrThrow("guid")
            val link = cursor.getColumnIndexOrThrow("link")
            val read = cursor.getColumnIndexOrThrow("read")
            val starred = cursor.getColumnIndexOrThrow("starred")
            val saved = cursor.getColumnIndexOrThrow("savedOffline")
            val extracted = cursor.getColumnIndexOrThrow("extractedText")
            val updated = cursor.getColumnIndexOrThrow("updatedAt")
            buildList {
                while (cursor.moveToNext()) {
                    val articleLink = if (cursor.isNull(link)) null else cursor.getString(link)
                    add(LegacyArticle(
                        id = cursor.getString(id), feedId = cursor.getString(feedId),
                        guid = if (cursor.isNull(guid)) null else cursor.getString(guid),
                        canonicalLink = articleLink?.let(FeedUrl::normalize),
                        read = cursor.getInt(read) != 0, starred = cursor.getInt(starred) != 0,
                        savedOffline = cursor.getInt(saved) != 0,
                        extractedText = if (cursor.isNull(extracted)) null else cursor.getString(extracted),
                        updatedAt = cursor.getLong(updated),
                    ))
                }
            }
        }

        private fun readFeeds(db: SupportSQLiteDatabase) = db.query("SELECT * FROM feeds").use { cursor ->
            val id = cursor.getColumnIndexOrThrow("id")
            val url = cursor.getColumnIndexOrThrow("feedUrl")
            val created = cursor.getColumnIndexOrThrow("createdAt")
            val updated = cursor.getColumnIndexOrThrow("updatedAt")
            val deleted = cursor.getColumnIndexOrThrow("deletedAt")
            buildList {
                while (cursor.moveToNext()) {
                    add(LegacyFeed(
                        id = cursor.getString(id),
                        canonicalUrl = FeedUrl.normalize(cursor.getString(url)),
                        createdAt = cursor.getLong(created),
                        updatedAt = cursor.getLong(updated),
                        deletedAt = if (cursor.isNull(deleted)) null else cursor.getLong(deleted)),
                    )
                }
            }
        }

        private val CREATE_FEEDS = "CREATE TABLE feeds (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `feedUrl` TEXT NOT NULL, `canonicalFeedUrl` TEXT NOT NULL, `siteUrl` TEXT, `description` TEXT, `iconUrl` TEXT, `folderId` TEXT, `lastFetchedAt` INTEGER, `lastResult` TEXT, `etag` TEXT, `lastModified` TEXT, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `titleCustomized` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
        private val CREATE_ARTICLES = "CREATE TABLE articles (`id` TEXT NOT NULL, `feedId` TEXT NOT NULL, `guid` TEXT, `title` TEXT NOT NULL, `author` TEXT, `link` TEXT, `canonicalLink` TEXT, `publishedAt` INTEGER, `feedHtml` TEXT, `extractedText` TEXT, `imageUrl` TEXT, `read` INTEGER NOT NULL, `starred` INTEGER NOT NULL, `savedOffline` INTEGER NOT NULL, `firstSeenAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `offlineState` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`feedId`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
    }
}
