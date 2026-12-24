package com.crowleysimon.rss.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.crowleysimon.rss.network.FeedUrl

@Entity(
    tableName = "feeds",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("folderId"), Index(value = ["canonicalFeedUrl"], unique = true)],
)
data class FeedEntity(
    @PrimaryKey val id: String,
    val title: String,
    val feedUrl: String,
    val canonicalFeedUrl: String = FeedUrl.normalize(feedUrl),
    val siteUrl: String?,
    val description: String?,
    val iconUrl: String?,
    val folderId: String?,
    val lastFetchedAt: Long?,
    val lastResult: String?,
    val etag: String?,
    val lastModified: String?,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val titleCustomized: Boolean = false,
)
