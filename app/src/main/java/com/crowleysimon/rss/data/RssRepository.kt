package com.crowleysimon.rss.data

import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class RssRepository @Inject constructor(
    private val dao: RssDao,
    private val clock: Clock,
) {
    fun observeTimeline(filter: ArticleFilter, feedId: String?, folderId: String?): Flow<List<ArticleListItem>> =
        dao.observeTimeline(filter.sqlValue, feedId, folderId)

    fun observeFeedsWithCounts(): Flow<List<FeedWithCount>> = dao.observeFeedsWithCounts()

    fun observeFeeds(): Flow<List<FeedEntity>> = dao.observeFeeds()

    fun observeFolders(): Flow<List<FolderEntity>> = dao.observeFolders()

    fun observeFeed(id: String): Flow<FeedEntity?> = dao.observeFeed(id)

    fun observeArticle(id: String): Flow<ArticleEntity?> = dao.observeArticle(id)

    fun search(query: String): Flow<List<ArticleListItem>> = dao.search(escapeLike(query))

    private fun escapeLike(value: String): String = value
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

    suspend fun getFeedByUrl(url: String): FeedEntity? = dao.getFeedByUrl(url)

    suspend fun activeFeeds(): List<FeedEntity> = dao.activeFeeds()

    suspend fun getFeed(id: String): FeedEntity? = dao.getFeed(id)

    suspend fun addFeed(
        title: String,
        feedUrl: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        folderId: String?,
    ): String {
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        dao.upsertFeed(
            FeedEntity(
                id = id,
                title = title,
                feedUrl = feedUrl,
                siteUrl = siteUrl,
                description = description,
                iconUrl = iconUrl,
                folderId = folderId,
                lastFetchedAt = null,
                lastResult = null,
                etag = null,
                lastModified = null,
                errorMessage = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return id
    }

    suspend fun addFeedIfAbsent(
        title: String,
        feedUrl: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        folderId: String?,
    ): Boolean {
        val now = clock.millis()
        return dao.insertFeedIfAbsent(
            FeedEntity(
                id = UUID.randomUUID().toString(),
                title = title,
                feedUrl = feedUrl,
                siteUrl = siteUrl,
                description = description,
                iconUrl = iconUrl,
                folderId = folderId,
                lastFetchedAt = null,
                lastResult = null,
                etag = null,
                lastModified = null,
                errorMessage = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    suspend fun upsertFeed(feed: FeedEntity) = dao.upsertFeed(feed)

    suspend fun applyRefreshResult(
        feed: FeedEntity,
        parsed: ParsedFeed,
        fetchedAt: Long,
        etag: String?,
        lastModified: String?,
        retentionCap: Int,
    ): Int {
        val existing = dao.articlesForFeed(feed.id).associateBy { it.id }
        if (parsed.articles.isEmpty() && existing.isNotEmpty()) {
            dao.upsertFeed(
                feed.copy(
                    lastFetchedAt = fetchedAt,
                    lastResult = "error",
                    errorMessage = "Feed returned no items",
                    updatedAt = fetchedAt,
                ),
            )
            return 0
        }
        var newCount = 0
        val toUpsert = parsed.articles.distinctBy { articleId(feed.id, it) }.map { item ->
            val id = articleId(feed.id, item)
            val old = existing[id]
            if (old == null) newCount++
            ArticleEntity(
                id = id,
                feedId = feed.id,
                guid = item.guid,
                title = item.title,
                author = item.author,
                link = item.link,
                publishedAt = item.publishedAt ?: old?.publishedAt,
                feedHtml = item.contentHtml ?: old?.feedHtml,
                extractedText = old?.extractedText,
                imageUrl = item.imageUrl ?: old?.imageUrl,
                read = old?.read ?: false,
                starred = old?.starred ?: false,
                savedOffline = old?.savedOffline ?: false,
                firstSeenAt = old?.firstSeenAt ?: fetchedAt,
                updatedAt = fetchedAt,
            )
        }
        dao.upsertArticles(toUpsert)
        dao.upsertFeed(
            feed.copy(
                title = parsed.title,
                siteUrl = parsed.siteUrl,
                description = parsed.description,
                iconUrl = parsed.iconUrl ?: feed.iconUrl,
                lastFetchedAt = fetchedAt,
                lastResult = "success",
                etag = etag,
                lastModified = lastModified,
                errorMessage = null,
                updatedAt = fetchedAt,
            ),
        )
        dao.pruneArticles(feed.id, retentionCap)
        return newCount
    }

    private fun articleId(feedId: String, item: ParsedArticle): String {
        val key = item.guid?.takeIf { it.isNotBlank() }
            ?: item.link?.takeIf { it.isNotBlank() }
            ?: (item.title + "|" + (item.publishedAt ?: 0L))
        return "$feedId:${UUID.nameUUIDFromBytes(key.toByteArray()).toString()}"
    }

    suspend fun deleteFeed(id: String) = dao.softDeleteFeed(id, clock.millis())

    suspend fun renameFeed(id: String, title: String) = dao.renameFeed(id, title, clock.millis())

    suspend fun moveFeedToFolder(id: String, folderId: String?) = dao.setFeedFolder(id, folderId, clock.millis())

    suspend fun getFolderByName(name: String): FolderEntity? = dao.getFolderByName(name)

    suspend fun addFolder(name: String): String {
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        val position = dao.nextFolderPosition()
        dao.upsertFolder(FolderEntity(id = id, name = name, position = position, createdAt = now, updatedAt = now))
        return id
    }

    suspend fun renameFolder(id: String, name: String) = dao.renameFolder(id, name, clock.millis())

    suspend fun deleteFolder(id: String) = dao.deleteFolder(id, clock.millis())

    suspend fun upsertFolder(folder: FolderEntity) = dao.upsertFolder(folder)

    suspend fun moveFolderBy(id: String, up: Boolean) = dao.moveFolderBy(id, up, clock.millis())

    suspend fun upsertArticle(article: ArticleEntity) = dao.upsertArticle(article)

    suspend fun getArticle(id: String): ArticleEntity? = dao.getArticle(id)

    suspend fun neighbors(
        articleId: String,
        filter: ArticleFilter,
        feedId: String?,
        folderId: String?,
    ): Pair<String?, String?> {
        val article = dao.getArticle(articleId) ?: return null to null
        val sortValue = article.publishedAt ?: article.firstSeenAt
        val before = dao.articleBefore(filter.sqlValue, feedId, folderId, sortValue, article.firstSeenAt)?.id
        val after = dao.articleAfter(filter.sqlValue, feedId, folderId, sortValue, article.firstSeenAt)?.id
        return before to after
    }

    suspend fun setRead(id: String, read: Boolean) = dao.setRead(id, read, clock.millis())

    suspend fun setStarred(id: String, starred: Boolean) = dao.setStarred(id, starred, clock.millis())

    suspend fun toggleStarred(id: String) = dao.toggleStarred(id, clock.millis())

    suspend fun setSavedOffline(id: String, saved: Boolean) = dao.setSavedOffline(id, saved, clock.millis())

    suspend fun saveExtractedText(id: String, text: String) = dao.setExtractedText(id, text, clock.millis())

    suspend fun markAllRead(feedId: String?, folderId: String?, updatedAt: Long = clock.millis()) =
        dao.markAllRead(feedId, folderId, updatedAt)

    suspend fun unreadArticleIds(feedId: String? = null, folderId: String? = null): List<String> =
        dao.unreadArticleIds(feedId, folderId)

    suspend fun restoreUnread(ids: List<String>) {
        val now = clock.millis()
        ids.chunked(RESTORE_CHUNK_SIZE).forEach { chunk -> dao.restoreUnread(chunk, now) }
    }

    suspend fun pruneArticles(feedId: String, keep: Int) = dao.pruneArticles(feedId, keep)

    suspend fun pruneAll(cap: Int) {
        dao.activeFeeds().forEach { feed -> dao.pruneArticles(feed.id, cap) }
    }

    suspend fun countNewSince(feedId: String, since: Long): Int = dao.countNewSince(feedId, since)

    suspend fun liveArticleIds(): List<String> = dao.liveArticleIds()

    suspend fun clearCachedText() = dao.clearCachedText()

    private companion object {
        const val RESTORE_CHUNK_SIZE = 500
    }
}
