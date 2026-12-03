package com.crowleysimon.rss.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("feedId"), Index("read"), Index("starred"), Index("publishedAt")],
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val feedId: String,
    val guid: String?,
    val title: String,
    val author: String?,
    val link: String?,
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
