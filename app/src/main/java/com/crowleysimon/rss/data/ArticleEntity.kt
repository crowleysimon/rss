package com.crowleysimon.rss.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.crowleysimon.rss.network.FeedUrl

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
    indices = [
        Index("feedId"),
        Index("read"),
        Index("starred"),
        Index("publishedAt"),
        Index(value = ["feedId", "canonicalLink"], unique = true),
    ],
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val feedId: String,
    val guid: String?,
    val title: String,
    val author: String?,
    val link: String?,
    /** First established link alias; [link] may evolve with the feed's current presentation URL. */
    val canonicalLink: String? = link?.takeIf { it.isNotBlank() }?.let(FeedUrl::normalize),
    val publishedAt: Long?,
    val feedHtml: String?,
    val extractedText: String?,
    val imageUrl: String?,
    val read: Boolean,
    val starred: Boolean,
    /** True only after the requested pin set is complete. */
    val savedOffline: Boolean,
    val firstSeenAt: Long,
    val updatedAt: Long,
    val offlineState: String = if (savedOffline) OfflineState.SAVED else OfflineState.NONE,
)

object OfflineState {
    const val NONE = "none"
    const val SAVING = "saving"
    const val PARTIAL = "partial"
    const val SAVED = "saved"
}
