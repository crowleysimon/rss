package com.crowleysimon.rss.data

import androidx.room.Embedded

enum class ArticleFilter(val sqlValue: Int) {
    ALL(0),
    UNREAD(1),
    STARRED(2),
    SAVED_OFFLINE(3),
}

data class ArticleListItem(
    @Embedded val article: ArticleEntity,
    val feedTitle: String,
)

data class FeedWithCount(
    @Embedded val feed: FeedEntity,
    val unreadCount: Int,
    val articleCount: Int,
)
