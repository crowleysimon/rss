package com.crowleysimon.rss.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.crowleysimon.rss.network.FeedUrl

object DatabaseMigrations {
    private data class LegacyArticle(
        val id: String,
        val feedId: String,
        val guid: String?,
        val title: String,
        val author: String?,
        val link: String?,
        val canonicalLink: String?,
        val publishedAt: Long?,
        val feedHtml: String?,
        val extractedText: String?,
        val imageUrl: String?,
        val read: Boolean,
        val starred: Boolean,
        val savedOffline: Boolean,
        val firstSeenAt: Long,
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
            connectedArticleGroups(articles).forEach { group ->
                if (group.size > 1) {
                    mergeArticles(db, group)
                } else {
                    val article = group.single()
                    db.execSQL("UPDATE articles SET guid = ?, canonicalLink = ? WHERE id = ?",
                        arrayOf(article.guid, article.canonicalLink, article.id))
                }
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
            db.execSQL("CREATE UNIQUE INDEX index_articles_feedId_canonicalLink ON articles(feedId, canonicalLink)")
        }

        private fun mergeArticles(db: SupportSQLiteDatabase, duplicates: List<LegacyArticle>) {
            // Newest presentation fields win deterministically. The oldest first-seen
            // link remains the immutable alias, so a later old-link reference can return.
            val survivor = duplicates.maxWithOrNull(
                compareBy<LegacyArticle> { it.updatedAt }.thenBy { it.id },
            )!!
            val canonical = duplicates.filter { it.canonicalLink != null }
                .minWithOrNull(compareBy(LegacyArticle::firstSeenAt, LegacyArticle::updatedAt, LegacyArticle::id))
                ?.canonicalLink
            // An older extraction must not be discarded merely because a refresh row is newer.
            val extraction = duplicates.filter { it.extractedText != null }
                .maxWithOrNull(compareBy(LegacyArticle::updatedAt, LegacyArticle::id))
                ?.extractedText
            val state = if (duplicates.all { it.savedOffline }) OfflineState.SAVED else
                if (duplicates.any { it.savedOffline }) OfflineState.PARTIAL else OfflineState.NONE
            db.execSQL("""UPDATE articles SET guid = ?, title = ?, author = ?, link = ?,
                canonicalLink = ?, publishedAt = ?, feedHtml = ?, extractedText = ?, imageUrl = ?,
                read = ?, starred = ?, savedOffline = ?, firstSeenAt = ?, updatedAt = ?, offlineState = ?
                WHERE id = ?""", arrayOf<Any?>(survivor.guid, survivor.title, survivor.author, survivor.link,
                canonical, survivor.publishedAt, survivor.feedHtml, extraction, survivor.imageUrl,
                duplicates.any { it.read }, duplicates.any { it.starred }, state == OfflineState.SAVED,
                duplicates.minOf { it.firstSeenAt }, survivor.updatedAt, state, survivor.id))
            duplicates.filterNot { it.id == survivor.id }.forEach { duplicate ->
                db.execSQL("DELETE FROM articles WHERE id = ?", arrayOf(duplicate.id))
            }
        }

        private fun readArticles(db: SupportSQLiteDatabase) = db.query(
            """SELECT id, feedId, guid, title, author, link, publishedAt, feedHtml,
                    extractedText, imageUrl, read, starred, savedOffline, firstSeenAt, updatedAt
                FROM articles_v1 ORDER BY id""",
        ).use { cursor ->
            val id = cursor.getColumnIndexOrThrow("id")
            val feedId = cursor.getColumnIndexOrThrow("feedId")
            val guid = cursor.getColumnIndexOrThrow("guid")
            val title = cursor.getColumnIndexOrThrow("title")
            val author = cursor.getColumnIndexOrThrow("author")
            val link = cursor.getColumnIndexOrThrow("link")
            val published = cursor.getColumnIndexOrThrow("publishedAt")
            val html = cursor.getColumnIndexOrThrow("feedHtml")
            val extracted = cursor.getColumnIndexOrThrow("extractedText")
            val image = cursor.getColumnIndexOrThrow("imageUrl")
            val read = cursor.getColumnIndexOrThrow("read")
            val starred = cursor.getColumnIndexOrThrow("starred")
            val saved = cursor.getColumnIndexOrThrow("savedOffline")
            val firstSeen = cursor.getColumnIndexOrThrow("firstSeenAt")
            val updated = cursor.getColumnIndexOrThrow("updatedAt")
            buildList {
                while (cursor.moveToNext()) {
                    val articleLink = if (cursor.isNull(link)) null else cursor.getString(link)
                    add(LegacyArticle(
                        id = cursor.getString(id), feedId = cursor.getString(feedId),
                        guid = (if (cursor.isNull(guid)) null else cursor.getString(guid))
                            ?.takeUnless(String::isBlank),
                        title = cursor.getString(title),
                        author = if (cursor.isNull(author)) null else cursor.getString(author),
                        link = articleLink,
                        canonicalLink = articleLink?.takeIf { it.isNotBlank() }?.let(FeedUrl::normalize),
                        publishedAt = if (cursor.isNull(published)) null else cursor.getLong(published),
                        feedHtml = if (cursor.isNull(html)) null else cursor.getString(html),
                        extractedText = if (cursor.isNull(extracted)) null else cursor.getString(extracted),
                        imageUrl = if (cursor.isNull(image)) null else cursor.getString(image),
                        read = cursor.getInt(read) != 0, starred = cursor.getInt(starred) != 0,
                        savedOffline = cursor.getInt(saved) != 0,
                        firstSeenAt = cursor.getLong(firstSeen), updatedAt = cursor.getLong(updated),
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

    /** Union typed identities within a feed; a GUID and URL that happen to be equal are unrelated. */
    private fun connectedArticleGroups(articles: List<LegacyArticle>): List<List<LegacyArticle>> {
        data class Identity(val feedId: String, val kind: String, val value: String)
        val parent = IntArray(articles.size) { it }
        fun root(index: Int): Int {
            var current = index
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }
        fun union(first: Int, second: Int) {
            val a = root(first)
            val b = root(second)
            if (a != b) parent[maxOf(a, b)] = minOf(a, b)
        }
        val owners = mutableMapOf<Identity, Int>()
        articles.forEachIndexed { index, article ->
            listOfNotNull(
                article.guid?.let { Identity(article.feedId, "guid", it) },
                article.canonicalLink?.let { Identity(article.feedId, "link", it) },
            ).forEach { identity ->
                owners.put(identity, index)?.let { previous -> union(index, previous) }
            }
        }
        return articles.indices.groupBy(::root).values.map { indices -> indices.map(articles::get) }
    }
}
