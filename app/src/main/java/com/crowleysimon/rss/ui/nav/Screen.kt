package com.crowleysimon.rss.ui.nav

import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.feed.ParsedFeed

data class FeedPreviewArgs(
    val feedUrl: String,
    val title: String? = null,
    val description: String? = null,
    val website: String? = null,
    val iconUrl: String? = null,
    val subscribers: Int? = null,
    val parsed: ParsedFeed? = null,
)

sealed interface Screen {
    data object Timeline : Screen
    data class Reader(
        val articleId: String,
        val filter: ArticleFilter = ArticleFilter.ALL,
        val feedId: String? = null,
        val folderId: String? = null,
    ) : Screen
    data object Search : Screen
    data object More : Screen
    data object Feeds : Screen
    data class FeedDetail(val feedId: String) : Screen
    data object Folders : Screen
    data object AddFeed : Screen
    data class FeedPreview(val args: FeedPreviewArgs) : Screen
    data object SourcePicker : Screen
    data class ArticleActions(
        val articleId: String,
        val filter: ArticleFilter = ArticleFilter.ALL,
        val feedId: String? = null,
        val folderId: String? = null,
    ) : Screen
    data class Links(val articleId: String) : Screen
    data object Settings : Screen
}

/**
 * Stable key for per-entry saveable state (focus/selection memory). Two visits to the
 * same screen instance (same type and arguments) share state.
 */
fun Screen.saveKey(): String = when (this) {
    Screen.Timeline -> "timeline"
    is Screen.Reader -> "reader:$articleId"
    Screen.Search -> "search"
    Screen.More -> "more"
    Screen.Feeds -> "feeds"
    is Screen.FeedDetail -> "feed-detail:$feedId"
    Screen.Folders -> "folders"
    Screen.AddFeed -> "add-feed"
    is Screen.FeedPreview -> "feed-preview:${args.feedUrl}"
    Screen.SourcePicker -> "source-picker"
    is Screen.ArticleActions -> "actions:$articleId"
    is Screen.Links -> "links:$articleId"
    Screen.Settings -> "settings"
}

/**
 * Whether popping this screen drops its saveable state. Top-level management lists keep
 * revisit focus memory; transient screens start fresh on their next visit.
 */
fun Screen.evictsStateOnPop(): Boolean = when (this) {
    Screen.Feeds, Screen.Folders, Screen.Settings -> false
    else -> true
}
