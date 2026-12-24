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

    @Query("SELECT * FROM feeds WHERE canonicalFeedUrl = :url LIMIT 1")
    suspend fun getFeedByUrl(url: String): FeedEntity?

    @Query("SELECT * FROM feeds WHERE deletedAt IS NULL")
    suspend fun activeFeeds(): List<FeedEntity>

    @Upsert
    suspend fun upsertFeed(feed: FeedEntity)

    @Transaction
    suspend fun insertFeedIfAbsent(feed: FeedEntity): Boolean {
        val existing = getFeedByUrl(feed.canonicalFeedUrl)
        if (existing?.deletedAt == null && existing != null) return false
        if (existing != null) {
            restoreFeed(existing.id, feed.feedUrl, feed.updatedAt)
        } else {
            upsertFeed(feed)
        }
        return true
    }

    @Query(
        """UPDATE feeds SET feedUrl = :feedUrl, deletedAt = NULL, updatedAt = :updatedAt,
            lastResult = NULL, errorMessage = NULL WHERE id = :id AND deletedAt IS NOT NULL""",
    )
    suspend fun restoreFeed(id: String, feedUrl: String, updatedAt: Long)

    @Query("UPDATE feeds SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id")
    suspend fun softDeleteFeed(id: String, deletedAt: Long)

    @Query("UPDATE feeds SET folderId = :folderId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFeedFolder(id: String, folderId: String?, updatedAt: Long)

    @Query("UPDATE feeds SET title = :title, titleCustomized = 1, updatedAt = :updatedAt WHERE id = :id")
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

    @Query("SELECT * FROM articles WHERE feedId = :feedId AND guid IS NOT NULL AND TRIM(guid) <> '' AND guid = :guid LIMIT 1")
    suspend fun articleByGuid(feedId: String, guid: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArticle(article: ArticleEntity): Long

    @Query("SELECT * FROM articles WHERE feedId = :feedId AND canonicalLink = :link ORDER BY firstSeenAt, id LIMIT 1")
    suspend fun articleByCanonicalLink(feedId: String, link: String): ArticleEntity?

    @Query(
        """UPDATE articles SET guid = :guid, title = :title, author = :author, link = :link,
            canonicalLink = COALESCE(canonicalLink, :canonicalLink), publishedAt = COALESCE(:publishedAt, publishedAt),
            feedHtml = COALESCE(:feedHtml, feedHtml), imageUrl = COALESCE(:imageUrl, imageUrl),
            updatedAt = :updatedAt WHERE id = :id""",
    )
    suspend fun updateArticleNetwork(
        id: String,
        guid: String?,
        title: String,
        author: String?,
        link: String?,
        canonicalLink: String?,
        publishedAt: Long?,
        feedHtml: String?,
        imageUrl: String?,
        updatedAt: Long,
    )

    @Query(
        """UPDATE feeds SET title = CASE WHEN titleCustomized THEN title ELSE :title END,
            siteUrl = :siteUrl, description = :description, iconUrl = COALESCE(:iconUrl, iconUrl),
            lastFetchedAt = :fetchedAt, lastResult = 'success', etag = :etag,
            lastModified = :lastModified, errorMessage = NULL, updatedAt = :fetchedAt
            WHERE id = :feedId AND deletedAt IS NULL""",
    )
    suspend fun updateFeedAfterRefresh(
        feedId: String,
        title: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        fetchedAt: Long,
        etag: String?,
        lastModified: String?,
    )

    @Query(
        """UPDATE feeds SET lastFetchedAt = :fetchedAt, lastResult = :result,
            errorMessage = :error, updatedAt = :fetchedAt WHERE id = :feedId AND deletedAt IS NULL""",
    )
    suspend fun updateFeedFetchStatus(feedId: String, fetchedAt: Long, result: String, error: String?)

    /** Merge both sides of a GUID/alias collision before removing the duplicate row. */
    @Query(
        """UPDATE articles SET
            read = MAX(read, (SELECT read FROM articles WHERE id = :duplicateId)),
            starred = MAX(starred, (SELECT starred FROM articles WHERE id = :duplicateId)),
            extractedText = CASE
                WHEN (SELECT updatedAt FROM articles WHERE id = :duplicateId) > updatedAt
                THEN COALESCE((SELECT extractedText FROM articles WHERE id = :duplicateId), extractedText)
                ELSE COALESCE(extractedText, (SELECT extractedText FROM articles WHERE id = :duplicateId)) END,
            savedOffline = savedOffline AND (SELECT savedOffline FROM articles WHERE id = :duplicateId),
            offlineState = CASE
                WHEN offlineState = 'saving' OR (SELECT offlineState FROM articles WHERE id = :duplicateId) = 'saving'
                THEN 'saving'
                WHEN offlineState = 'saved'
                    AND (SELECT offlineState FROM articles WHERE id = :duplicateId) = 'saved'
                    AND savedOffline AND (SELECT savedOffline FROM articles WHERE id = :duplicateId)
                THEN 'saved'
                WHEN offlineState != 'none'
                    OR (SELECT offlineState FROM articles WHERE id = :duplicateId) != 'none'
                    OR savedOffline OR (SELECT savedOffline FROM articles WHERE id = :duplicateId)
                THEN 'partial' ELSE 'none' END,
            firstSeenAt = MIN(firstSeenAt, (SELECT firstSeenAt FROM articles WHERE id = :duplicateId)),
            updatedAt = MAX(updatedAt, (SELECT updatedAt FROM articles WHERE id = :duplicateId))
            WHERE id = :survivorId""",
    )
    suspend fun mergeArticleState(survivorId: String, duplicateId: String)

    @Query("DELETE FROM articles WHERE id = :id")
    suspend fun deleteArticle(id: String)

    @Transaction
    suspend fun reconcileArticle(survivorId: String, duplicateId: String) {
        mergeArticleState(survivorId, duplicateId)
        deleteArticle(duplicateId)
    }

    @Transaction
    suspend fun applyRefreshResult(
        feedId: String,
        candidates: List<ArticleEntity>,
        parsedTitle: String,
        parsedSiteUrl: String?,
        parsedDescription: String?,
        parsedIconUrl: String?,
        fetchedAt: Long,
        etag: String?,
        lastModified: String?,
        retentionCap: Int,
    ): RefreshOutcome {
        val feed = getFeed(feedId) ?: return RefreshOutcome.Updated(0)
        if (feed.deletedAt != null) return RefreshOutcome.Updated(0)
        val existing = articlesForFeed(feedId).associateBy { it.id }
        updateFeedFetchStatus(feedId, fetchedAt, "success", null)
        if (candidates.isEmpty() && existing.isNotEmpty()) {
            updateFeedFetchStatus(feedId, fetchedAt, "error", "Feed returned no items")
            pruneArticles(feedId, retentionCap)
            return RefreshOutcome.FailedNotDestructive
        }
        val claimedArticles = mutableSetOf<String>()
        val claimedLinks = mutableSetOf<String>()
        var newCount = 0
        candidates.forEach { candidate ->
            val direct = existing[candidate.id]?.takeUnless { it.id in claimedArticles }
            val alias = candidate.canonicalLink
                ?.takeUnless { it in claimedLinks }
                ?.let { articleByCanonicalLink(feedId, it) }
                ?.takeUnless { it.id in claimedArticles }
            val stableGuid = candidate.guid?.takeIf { it.isNotBlank() }
                ?.let { articleByGuid(feedId, it) }
                ?.takeUnless { it.id in claimedArticles }
            val old = direct ?: stableGuid ?: alias
            if (old == null) {
                if (candidate.canonicalLink == null || claimedLinks.add(candidate.canonicalLink)) {
                    if (insertArticle(candidate) != -1L) newCount++
                }
            } else {
                // A candidate may independently match one row by stable GUID and another
                // by old link. Reconcile every matching sibling, not just LIMIT 1, so
                // read/star/offline/extraction history cannot be stranded on the loser.
                val siblings = existing.values.filter { sibling ->
                    sibling.id != old.id && sibling.id !in claimedArticles && (
                        sibling.id == candidate.id ||
                            (candidate.guid != null && sibling.guid == candidate.guid) ||
                            (candidate.canonicalLink != null && sibling.canonicalLink == candidate.canonicalLink)
                        )
                }.sortedBy { it.id }
                for (sibling in siblings) {
                    reconcileArticle(old.id, sibling.id)
                    claimedArticles += sibling.id
                    sibling.canonicalLink?.let(claimedLinks::add)
                }
                claimedArticles += old.id
                candidate.canonicalLink?.let(claimedLinks::add)
                updateArticleNetwork(
                    id = old.id,
                    guid = candidate.guid,
                    title = candidate.title,
                    author = candidate.author,
                    link = candidate.link ?: old.link,
                    canonicalLink = candidate.canonicalLink ?: old.canonicalLink,
                    publishedAt = candidate.publishedAt,
                    feedHtml = candidate.feedHtml,
                    imageUrl = candidate.imageUrl,
                    updatedAt = fetchedAt,
                )
            }
        }
        updateFeedAfterRefresh(
            feedId, parsedTitle, parsedSiteUrl, parsedDescription, parsedIconUrl,
            fetchedAt, etag, lastModified,
        )
        pruneArticles(feedId, retentionCap)
        return RefreshOutcome.Updated(newCount)
    }

    @Query("UPDATE articles SET read = :read, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setRead(id: String, read: Boolean, updatedAt: Long)

    @Query("UPDATE articles SET starred = :starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean, updatedAt: Long)

    @Query("UPDATE articles SET starred = NOT starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun toggleStarred(id: String, updatedAt: Long)

    @Query("UPDATE articles SET savedOffline = :saved, offlineState = :state, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setOfflineState(id: String, saved: Boolean, state: String, updatedAt: Long)

    @Transaction
    suspend fun setSavedOffline(id: String, saved: Boolean, updatedAt: Long) {
        setOfflineState(id, saved, if (saved) OfflineState.SAVED else OfflineState.NONE, updatedAt)
    }

    @Query("SELECT * FROM articles WHERE offlineState IN ('saving', 'partial')")
    suspend fun unfinishedOfflineArticles(): List<ArticleEntity>

    @Query("SELECT id FROM articles WHERE offlineState IN ('saving', 'partial', 'saved') OR savedOffline = 1")
    suspend fun offlineArticleIds(): List<String>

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
          AND offlineState IN ('none', 'saved')
          AND id NOT IN (
            SELECT id FROM articles WHERE feedId = :feedId
            ORDER BY COALESCE(publishedAt, firstSeenAt) DESC
            LIMIT :keep
          )
        """,
    )
    suspend fun pruneArticles(feedId: String, keep: Int)

    @Query("UPDATE articles SET extractedText = NULL WHERE savedOffline = 0 AND starred = 0 AND offlineState NOT IN ('saving', 'partial')")
    suspend fun clearCachedText()

    @Query("SELECT COUNT(*) FROM articles WHERE starred = 1 OR savedOffline = 1")
    suspend fun protectedArticleCount(): Int
}
