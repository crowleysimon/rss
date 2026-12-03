package com.crowleysimon.rss.notifications

interface ArticleNotifier {
    fun notifyDigest(newArticles: Int, feedCount: Int)
}
