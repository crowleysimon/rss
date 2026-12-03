package com.crowleysimon.rss.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface RssDao {
    @Query("SELECT * FROM feeds WHERE deletedAt IS NULL ORDER BY title COLLATE NOCASE")
    fun observeFeeds(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM folders WHERE deletedAt IS NULL ORDER BY position, name COLLATE NOCASE")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM feeds WHERE id = :id AND deletedAt IS NULL")
    fun observeFeed(id: String): Flow<FeedEntity?>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getFeed(id: String): FeedEntity?

    @Query("SELECT * FROM feeds WHERE feedUrl = :url AND deletedAt IS NULL LIMIT 1")
    suspend fun getFeedByUrl(url: String): FeedEntity?

    @Query("SELECT * FROM feeds WHERE deletedAt IS NULL")
    suspend fun activeFeeds(): List<FeedEntity>

    @Upsert
    suspend fun upsertFeed(feed: FeedEntity)

    @Transaction
    suspend fun insertFeedIfAbsent(feed: FeedEntity): Boolean {
        if (getFeedByUrl(feed.feedUrl) != null) return false
        upsertFeed(feed)
        return true
    }

    @Query("UPDATE feeds SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id")
    suspend fun softDeleteFeed(id: String, deletedAt: Long)

    @Query("UPDATE feeds SET folderId = :folderId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFeedFolder(id: String, folderId: String?, updatedAt: Long)

    @Query("UPDATE feeds SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameFeed(id: String, title: String, updatedAt: Long)

    @Query("SELECT * FROM folders WHERE name = :name COLLATE NOCASE AND deletedAt IS NULL LIMIT 1")
    suspend fun getFolderByName(name: String): FolderEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM folders WHERE deletedAt IS NULL")
    suspend fun nextFolderPosition(): Int

    @Upsert
    suspend fun upsertFolder(folder: FolderEntity)

    @Query("UPDATE folders SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id")
    suspend fun softDeleteFolder(id: String, deletedAt: Long)

    @Query("UPDATE folders SET name = :name, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameFolder(id: String, name: String, updatedAt: Long)

    @Query("UPDATE folders SET position = :position, updatedAt = :updatedAt WHERE id = :id")
    suspend fun moveFolder(id: String, position: Int, updatedAt: Long)

    @Query("SELECT * FROM folders WHERE deletedAt IS NULL ORDER BY position, name COLLATE NOCASE")
    suspend fun currentFolders(): List<FolderEntity>

    /**
     * Swaps [id] with its neighbour, in one transaction.
     *
     * The order is read here rather than by the caller because Left and Right keep
     * firing while the key is held, so two presses overlap. A caller that read the
     * list itself would have the second press compute its target from the order the
     * first press was about to produce, and the pair would swap straight back. One
     * transaction also means a reader never sees the half-finished state where both
     * rows already claim the same position.
     */
    @Transaction
    suspend fun moveFolderBy(id: String, up: Boolean, updatedAt: Long) {
        val current = currentFolders()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in current.indices) return
        moveFolder(current[index].id, current[target].position, updatedAt)
        moveFolder(current[target].id, current[index].position, updatedAt)
    }

    @Query(
        "UPDATE feeds SET folderId = NULL, updatedAt = :updatedAt " +
            "WHERE folderId = :folderId AND deletedAt IS NULL",
    )
    suspend fun ungroupFeeds(folderId: String, updatedAt: Long)

    @Transaction
    suspend fun deleteFolder(id: String, deletedAt: Long) {
        ungroupFeeds(id, deletedAt)
        softDeleteFolder(id, deletedAt)
    }

    @Query("SELECT * FROM articles WHERE id = :id")
    suspend fun getArticle(id: String): ArticleEntity?

    @Query("SELECT * FROM articles WHERE id = :id")
    fun observeArticle(id: String): Flow<ArticleEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArticle(article: ArticleEntity)

    @Query("SELECT * FROM articles WHERE feedId = :feedId")
    suspend fun articlesForFeed(feedId: String): List<ArticleEntity>

    @Query(
        """
        SELECT a.id FROM articles a
        JOIN feeds f ON f.id = a.feedId
        WHERE f.deletedAt IS NULL
        """,
    )
    suspend fun liveArticleIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArticles(articles: List<ArticleEntity>)

    @Query("UPDATE articles SET read = :read, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setRead(id: String, read: Boolean, updatedAt: Long)

    @Query("UPDATE articles SET starred = :starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean, updatedAt: Long)

    @Query("UPDATE articles SET starred = NOT starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun toggleStarred(id: String, updatedAt: Long)

    @Query("UPDATE articles SET savedOffline = :saved, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setSavedOffline(id: String, saved: Boolean, updatedAt: Long)

    @Query("UPDATE articles SET extractedText = :text, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setExtractedText(id: String, text: String, updatedAt: Long)

    @Query(
        """
        UPDATE articles SET read = 1, updatedAt = :updatedAt
        WHERE read = 0 AND feedId IN (
            SELECT id FROM feeds
            WHERE deletedAt IS NULL
              AND (:feedId IS NULL OR id = :feedId)
              AND (:folderId IS NULL OR folderId = :folderId)
        )
        """,
    )
    suspend fun markAllRead(feedId: String?, folderId: String?, updatedAt: Long)

    @Query(
        """
        SELECT id FROM articles
        WHERE read = 0 AND feedId IN (
            SELECT id FROM feeds
            WHERE deletedAt IS NULL
              AND (:feedId IS NULL OR id = :feedId)
              AND (:folderId IS NULL OR folderId = :folderId)
        )
        """,
    )
    suspend fun unreadArticleIds(feedId: String?, folderId: String?): List<String>

    @Query("UPDATE articles SET read = 0, updatedAt = :updatedAt WHERE read = 1 AND id IN (:ids)")
    suspend fun restoreUnread(ids: List<String>, updatedAt: Long)

    @Query(
        """
        SELECT a.*, f.title AS feedTitle
        FROM articles a JOIN feeds f ON f.id = a.feedId
        WHERE f.deletedAt IS NULL
          AND (:state = 0 OR (:state = 1 AND a.read = 0) OR (:state = 2 AND a.starred = 1)
               OR (:state = 3 AND a.savedOffline = 1))
          AND (:feedId IS NULL OR a.feedId = :feedId)
          AND (:folderId IS NULL OR f.folderId = :folderId)
        ORDER BY COALESCE(a.publishedAt, a.firstSeenAt) DESC, a.firstSeenAt DESC
        """,
    )
    fun observeTimeline(state: Int, feedId: String?, folderId: String?): Flow<List<ArticleListItem>>

    @Query(
        """
        SELECT a.*, f.title AS feedTitle
        FROM articles a JOIN feeds f ON f.id = a.feedId
        WHERE f.deletedAt IS NULL
          AND (
            a.title LIKE '%' || :query || '%' ESCAPE '\'
            OR a.extractedText LIKE '%' || :query || '%' ESCAPE '\'
            OR a.feedHtml LIKE '%' || :query || '%' ESCAPE '\'
          )
        ORDER BY COALESCE(a.publishedAt, a.firstSeenAt) DESC
        LIMIT 200
        """,
    )
    fun search(query: String): Flow<List<ArticleListItem>>

    @Query(
        """
        SELECT f.*,
            (SELECT COUNT(*) FROM articles a WHERE a.feedId = f.id AND a.read = 0) AS unreadCount,
            (SELECT COUNT(*) FROM articles a WHERE a.feedId = f.id) AS articleCount
        FROM feeds f WHERE f.deletedAt IS NULL ORDER BY f.title COLLATE NOCASE
        """,
    )
    fun observeFeedsWithCounts(): Flow<List<FeedWithCount>>

    @Query(
        """
        SELECT a.* FROM articles a JOIN feeds f ON f.id = a.feedId
        WHERE f.deletedAt IS NULL
          AND (:state = 0 OR (:state = 1 AND a.read = 0) OR (:state = 2 AND a.starred = 1)
               OR (:state = 3 AND a.savedOffline = 1))
          AND (:feedId IS NULL OR a.feedId = :feedId)
          AND (:folderId IS NULL OR f.folderId = :folderId)
          AND (
            COALESCE(a.publishedAt, a.firstSeenAt) < :sortValue
            OR (COALESCE(a.publishedAt, a.firstSeenAt) = :sortValue AND a.firstSeenAt < :firstSeenAt)
          )
        ORDER BY COALESCE(a.publishedAt, a.firstSeenAt) DESC, a.firstSeenAt DESC
        LIMIT 1
        """,
    )
    suspend fun articleBefore(
        state: Int,
        feedId: String?,
        folderId: String?,
        sortValue: Long,
        firstSeenAt: Long,
    ): ArticleEntity?

    @Query(
        """
        SELECT a.* FROM articles a JOIN feeds f ON f.id = a.feedId
        WHERE f.deletedAt IS NULL
          AND (:state = 0 OR (:state = 1 AND a.read = 0) OR (:state = 2 AND a.starred = 1)
               OR (:state = 3 AND a.savedOffline = 1))
          AND (:feedId IS NULL OR a.feedId = :feedId)
          AND (:folderId IS NULL OR f.folderId = :folderId)
          AND (
            COALESCE(a.publishedAt, a.firstSeenAt) > :sortValue
            OR (COALESCE(a.publishedAt, a.firstSeenAt) = :sortValue AND a.firstSeenAt > :firstSeenAt)
          )
        ORDER BY COALESCE(a.publishedAt, a.firstSeenAt) ASC, a.firstSeenAt ASC
        LIMIT 1
        """,
    )
    suspend fun articleAfter(
        state: Int,
        feedId: String?,
        folderId: String?,
        sortValue: Long,
        firstSeenAt: Long,
    ): ArticleEntity?

    @Query("SELECT COUNT(*) FROM articles WHERE feedId = :feedId AND firstSeenAt > :since")
    suspend fun countNewSince(feedId: String, since: Long): Int

    @Query(
        """
        DELETE FROM articles
        WHERE feedId = :feedId
          AND starred = 0
          AND savedOffline = 0
          AND id NOT IN (
            SELECT id FROM articles WHERE feedId = :feedId
            ORDER BY COALESCE(publishedAt, firstSeenAt) DESC
            LIMIT :keep
          )
        """,
    )
    suspend fun pruneArticles(feedId: String, keep: Int)

    @Query("UPDATE articles SET extractedText = NULL WHERE savedOffline = 0 AND starred = 0")
    suspend fun clearCachedText()

    @Query("SELECT COUNT(*) FROM articles WHERE starred = 1 OR savedOffline = 1")
    suspend fun protectedArticleCount(): Int
}
