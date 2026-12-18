package com.crowleysimon.rss.ui.nav

import android.os.Bundle
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.crowleysimon.rss.data.ArticleFilter

class Navigator {
    private val stack: SnapshotStateList<Screen> = mutableStateListOf(Screen.Timeline)

    /** Called for each screen removed by [pop], [popToRoot], or [replaceTop]. */
    var onPop: ((Screen) -> Unit)? = null

    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        val popped = stack.removeAt(stack.lastIndex)
        evictIfUnused(popped)
        return true
    }

    fun replaceTop(screen: Screen) {
        val replaced = stack[stack.lastIndex]
        stack[stack.lastIndex] = screen
        evictIfUnused(replaced)
    }

    fun popToRoot() {
        while (stack.size > 1) {
            val popped = stack.removeAt(stack.lastIndex)
            evictIfUnused(popped)
        }
    }

    private fun evictIfUnused(screen: Screen) {
        val key = screen.saveKey()
        if (stack.none { it.saveKey() == key }) {
            onPop?.invoke(screen)
        }
    }

    fun saveState(outState: Bundle) {
        outState.putParcelableArrayList(
            KEY_ENTRIES,
            ArrayList(stack.map(::screenBundle)),
        )
    }

    fun restoreState(savedState: Bundle?) {
        if (savedState == null) return
        val entries = savedState.getParcelableArrayList(KEY_ENTRIES, Bundle::class.java)
            ?: return
        if (entries.isEmpty()) return
        val screens = entries.map { it.toScreen() ?: return }
        if (screens.first() != Screen.Timeline) return
        stack.clear()
        stack.addAll(screens)
    }

    private fun screenBundle(screen: Screen): Bundle = Bundle().apply {
        when (screen) {
            Screen.Timeline -> putString(KEY_TYPE, TYPE_TIMELINE)
            is Screen.Reader -> {
                putString(KEY_TYPE, TYPE_READER)
                putString(KEY_ARTICLE_ID, screen.articleId)
                putString(KEY_FILTER, screen.filter.name)
                if (screen.feedId != null) putString(KEY_FEED_ID, screen.feedId)
                if (screen.folderId != null) putString(KEY_FOLDER_ID, screen.folderId)
            }
            Screen.Search -> putString(KEY_TYPE, TYPE_SEARCH)
            Screen.More -> putString(KEY_TYPE, TYPE_MORE)
            Screen.Feeds -> putString(KEY_TYPE, TYPE_FEEDS)
            is Screen.FeedDetail -> {
                putString(KEY_TYPE, TYPE_FEED_DETAIL)
                putString(KEY_FEED_ID, screen.feedId)
            }
            Screen.Folders -> putString(KEY_TYPE, TYPE_FOLDERS)
            Screen.AddFeed -> putString(KEY_TYPE, TYPE_ADD_FEED)
            is Screen.FeedPreview -> {
                putString(KEY_TYPE, TYPE_FEED_PREVIEW)
                putString(KEY_FEED_URL, screen.args.feedUrl)
                if (screen.args.title != null) putString(KEY_TITLE, screen.args.title)
                if (screen.args.description != null) putString(KEY_DESCRIPTION, screen.args.description)
                if (screen.args.website != null) putString(KEY_WEBSITE, screen.args.website)
                if (screen.args.iconUrl != null) putString(KEY_ICON_URL, screen.args.iconUrl)
                if (screen.args.subscribers != null) putInt(KEY_SUBSCRIBERS, screen.args.subscribers)
            }
            Screen.SourcePicker -> putString(KEY_TYPE, TYPE_SOURCE_PICKER)
            is Screen.ArticleActions -> {
                putString(KEY_TYPE, TYPE_ARTICLE_ACTIONS)
                putString(KEY_ARTICLE_ID, screen.articleId)
                putString(KEY_FILTER, screen.filter.name)
                if (screen.feedId != null) putString(KEY_FEED_ID, screen.feedId)
                if (screen.folderId != null) putString(KEY_FOLDER_ID, screen.folderId)
            }
            is Screen.Links -> {
                putString(KEY_TYPE, TYPE_LINKS)
                putString(KEY_ARTICLE_ID, screen.articleId)
            }
            Screen.Settings -> putString(KEY_TYPE, TYPE_SETTINGS)
        }
    }

    private fun Bundle.toScreen(): Screen? = when (getString(KEY_TYPE)) {
        TYPE_TIMELINE -> Screen.Timeline
        TYPE_READER -> {
            val articleId = getString(KEY_ARTICLE_ID) ?: return null
            val filter = getString(KEY_FILTER)?.let { name ->
                ArticleFilter.entries.firstOrNull { it.name == name }
            } ?: return null
            Screen.Reader(
                articleId = articleId,
                filter = filter,
                feedId = getString(KEY_FEED_ID),
                folderId = getString(KEY_FOLDER_ID),
            )
        }
        TYPE_SEARCH -> Screen.Search
        TYPE_MORE -> Screen.More
        TYPE_FEEDS -> Screen.Feeds
        TYPE_FEED_DETAIL -> getString(KEY_FEED_ID)?.let(Screen::FeedDetail)
        TYPE_FOLDERS -> Screen.Folders
        TYPE_ADD_FEED -> Screen.AddFeed
        TYPE_FEED_PREVIEW -> {
            val feedUrl = getString(KEY_FEED_URL) ?: return null
            Screen.FeedPreview(
                FeedPreviewArgs(
                    feedUrl = feedUrl,
                    title = getString(KEY_TITLE),
                    description = getString(KEY_DESCRIPTION),
                    website = getString(KEY_WEBSITE),
                    iconUrl = getString(KEY_ICON_URL),
                    subscribers = if (containsKey(KEY_SUBSCRIBERS)) getInt(KEY_SUBSCRIBERS) else null,
                ),
            )
        }
        TYPE_SOURCE_PICKER -> Screen.SourcePicker
        TYPE_ARTICLE_ACTIONS -> {
            val articleId = getString(KEY_ARTICLE_ID) ?: return null
            val filter = getString(KEY_FILTER)?.let { name ->
                ArticleFilter.entries.firstOrNull { it.name == name }
            } ?: return null
            Screen.ArticleActions(
                articleId = articleId,
                filter = filter,
                feedId = getString(KEY_FEED_ID),
                folderId = getString(KEY_FOLDER_ID),
            )
        }
        TYPE_LINKS -> getString(KEY_ARTICLE_ID)?.let(Screen::Links)
        TYPE_SETTINGS -> Screen.Settings
        else -> null
    }

    private companion object {
        const val KEY_ENTRIES = "rss.nav.entries"
        const val KEY_TYPE = "type"
        const val KEY_ARTICLE_ID = "articleId"
        const val KEY_FILTER = "filter"
        const val KEY_FEED_ID = "feedId"
        const val KEY_FOLDER_ID = "folderId"
        const val KEY_FEED_URL = "feedUrl"
        const val KEY_TITLE = "title"
        const val KEY_DESCRIPTION = "description"
        const val KEY_WEBSITE = "website"
        const val KEY_ICON_URL = "iconUrl"
        const val KEY_SUBSCRIBERS = "subscribers"
        const val TYPE_TIMELINE = "timeline"
        const val TYPE_READER = "reader"
        const val TYPE_SEARCH = "search"
        const val TYPE_MORE = "more"
        const val TYPE_FEEDS = "feeds"
        const val TYPE_FEED_DETAIL = "feed_detail"
        const val TYPE_FOLDERS = "folders"
        const val TYPE_ADD_FEED = "add_feed"
        const val TYPE_FEED_PREVIEW = "feed_preview"
        const val TYPE_SOURCE_PICKER = "source_picker"
        const val TYPE_ARTICLE_ACTIONS = "article_actions"
        const val TYPE_LINKS = "links"
        const val TYPE_SETTINGS = "settings"
    }
}
