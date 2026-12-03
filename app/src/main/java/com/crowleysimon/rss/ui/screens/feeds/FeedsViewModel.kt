package com.crowleysimon.rss.ui.screens.feeds

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.FeedEntity
import com.crowleysimon.rss.data.FeedWithCount
import com.crowleysimon.rss.data.FolderEntity
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.work.Refresher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FeedsViewModel @Inject constructor(
    private val repository: RssRepository,
    private val refresher: Refresher,
) : ViewModel() {
    val feeds: StateFlow<List<FeedWithCount>> = repository.observeFeedsWithCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // A UiText, not a formatted String: the copy lives in strings.xml and the Composable
    // resolves it, so the status is translatable like every other label in the app.
    private val _status = MutableStateFlow<UiText?>(null)
    val status: StateFlow<UiText?> = _status

    private val _statusOk = MutableStateFlow(true)
    val statusOk: StateFlow<Boolean> = _statusOk

    fun observeFeed(id: String): Flow<FeedEntity?> = repository.observeFeed(id)

    fun renameFeed(id: String, title: String) {
        viewModelScope.launch { repository.renameFeed(id, title) }
    }

    fun moveFeed(id: String, folderId: String?) {
        viewModelScope.launch { repository.moveFeedToFolder(id, folderId) }
    }

    fun markAllRead(id: String) {
        viewModelScope.launch {
            repository.markAllRead(id, null)
            _statusOk.value = true
            _status.value = UiText.Label(R.string.status_all_marked_read)
        }
    }

    fun deleteFeed(id: String) {
        viewModelScope.launch { repository.deleteFeed(id) }
    }

    fun refreshFeed(id: String) {
        viewModelScope.launch {
            _statusOk.value = true
            _status.value = UiText.Label(R.string.status_refreshing)
            val summary = refresher.refreshFeed(id)
            _statusOk.value = summary.failedFeeds == 0
            _status.value = UiText.Label(
                R.string.status_refresh_summary,
                listOf(newCount(summary.newArticles), failedCount(summary.failedFeeds)),
            )
        }
    }

    private companion object {
        /** Counts are plurals, so a locale with more than one plural form gets it. */
        fun newCount(count: Int) = UiText.Count(R.plurals.status_new, count, listOf(count))

        fun failedCount(count: Int) = UiText.Count(R.plurals.status_failed, count, listOf(count))
    }
}
