package com.crowleysimon.rss.data

import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FeedUrl
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

sealed interface RefreshOutcome {
    data class Updated(val newArticles: Int) : RefreshOutcome
    data object FailedNotDestructive : RefreshOutcome
}

data class SubscriptionResult(val feedId: String, val added: Boolean)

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

    suspend fun getFeedByUrl(url: String): FeedEntity? = dao.getFeedByUrl(FeedUrl.normalize(url))
    suspend fun activeFeeds(): List<FeedEntity> = dao.activeFeeds()
    suspend fun getFeed(id: String): FeedEntity? = dao.getFeed(id)

    suspend fun addFeed(
        title: String,
        feedUrl: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        folderId: String?,
    ): String = subscribe(title, feedUrl, siteUrl, description, iconUrl, folderId).feedId

    /** The only subscription ingress: canonical identity is assigned before the transaction. */
    suspend fun subscribe(
        title: String,
        feedUrl: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        folderId: String?,
    ): SubscriptionResult {
        val now = clock.millis()
        val normalized = FeedUrl.normalize(feedUrl)
        val candidate = FeedEntity(
            id = UUID.randomUUID().toString(),
            title = title,
            feedUrl = normalized,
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
        )
        val added = dao.insertFeedIfAbsent(candidate)
        val stored = dao.getFeedByUrl(normalized) ?: candidate
        return SubscriptionResult(stored.id, added)
    }

    suspend fun addFeedIfAbsent(
        title: String,
        feedUrl: String,
        siteUrl: String?,
        description: String?,
        iconUrl: String?,
        folderId: String?,
    ): Boolean = subscribe(title, feedUrl, siteUrl, description, iconUrl, folderId).added

    suspend fun upsertFeed(feed: FeedEntity) = dao.upsertFeed(feed)

    suspend fun applyRefreshResult(
        feed: FeedEntity,
        parsed: ParsedFeed,
        fetchedAt: Long,
        etag: String?,
        lastModified: String?,
        retentionCap: Int,
    ): RefreshOutcome {
        val candidates = parsed.articles
            .distinctBy { articleId(feed.id, it) }
            .map { it.toEntity(feed.id, fetchedAt) }
        return dao.applyRefreshResult(
            feedId = feed.id,
            candidates = candidates,
            parsedTitle = parsed.title,
            parsedSiteUrl = parsed.siteUrl,
            parsedDescription = parsed.description,
            parsedIconUrl = parsed.iconUrl,
            fetchedAt = fetchedAt,
            etag = etag,
            lastModified = lastModified,
            retentionCap = retentionCap,
        )
    }

    suspend fun recordFeedResult(feedId: String, result: String, error: String?, fetchedAt: Long) =
        dao.updateFeedFetchStatus(feedId, fetchedAt, result, error)

    private fun ParsedArticle.toEntity(feedId: String, fetchedAt: Long) = ArticleEntity(
        id = articleId(feedId, this),
        feedId = feedId,
        guid = guid?.takeUnless(String::isBlank),
        title = title,
        author = author,
        link = link,
        publishedAt = publishedAt,
        feedHtml = contentHtml,
        extractedText = null,
        imageUrl = imageUrl,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = fetchedAt,
        updatedAt = fetchedAt,
    )

    private fun articleId(feedId: String, item: ParsedArticle): String {
        val key = item.guid?.takeIf { it.isNotBlank() }
            ?: item.link?.takeIf { it.isNotBlank() }?.let(FeedUrl::normalize)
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
    suspend fun setOfflineState(id: String, state: String, saved: Boolean) =
        dao.setOfflineState(id, saved, state, clock.millis())
    suspend fun unfinishedOfflineArticles(): List<ArticleEntity> = dao.unfinishedOfflineArticles()
    suspend fun offlineArticleIds(): List<String> = dao.offlineArticleIds()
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
    suspend fun pruneAll(cap: Int) { dao.activeFeeds().forEach { feed -> dao.pruneArticles(feed.id, cap) } }
    suspend fun countNewSince(feedId: String, since: Long): Int = dao.countNewSince(feedId, since)
    suspend fun liveArticleIds(): List<String> = dao.liveArticleIds()
    suspend fun clearCachedText() = dao.clearCachedText()

    private companion object {
        const val RESTORE_CHUNK_SIZE = 500
    }
}
