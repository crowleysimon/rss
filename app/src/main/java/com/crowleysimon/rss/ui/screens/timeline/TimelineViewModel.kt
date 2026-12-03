package com.crowleysimon.rss.ui.screens.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.ArticleListItem
import com.crowleysimon.rss.data.FeedWithCount
import com.crowleysimon.rss.data.FolderEntity
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.work.RefreshScheduler
import com.crowleysimon.rss.work.RefreshSummary
import com.crowleysimon.rss.work.Refresher
import com.crowleysimon.rss.ui.nowTicker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SourceFilter(val folderId: String?, val feedId: String?, val label: String) {
    companion object {
        val All = SourceFilter(folderId = null, feedId = null, label = "All feeds")
    }
}

sealed interface RefreshUiState {
    data object Idle : RefreshUiState
    data object Refreshing : RefreshUiState
    data class Done(val summary: RefreshSummary) : RefreshUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TimelineViewModel @Inject constructor(
    private val repository: RssRepository,
    private val refresher: Refresher,
    private val scheduler: RefreshScheduler,
    private val settings: SettingsStore,
    private val clock: Clock,
) : ViewModel() {
    /** Ticks so relative times age on screen; the clock is the injected one. */
    val now: StateFlow<Long> = nowTicker(clock, intervalMs = 60_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock.millis())

    private val _filter = MutableStateFlow(ArticleFilter.UNREAD)
    val filter: StateFlow<ArticleFilter> = _filter

    private val _source = MutableStateFlow(SourceFilter.All)
    val source: StateFlow<SourceFilter> = _source

    private val _refreshState = MutableStateFlow<RefreshUiState>(RefreshUiState.Idle)
    val refreshState: StateFlow<RefreshUiState> = _refreshState

    /** The running refresh and its summary timer; a new refresh replaces both. */
    private var refreshJob: Job? = null

    private val _selectedIndex = MutableStateFlow(0)
    val selectedIndex: StateFlow<Int> = _selectedIndex

    val articles: StateFlow<List<ArticleListItem>> =
        combine(_filter, _source) { filter, source -> filter to source }
            .flatMapLatest { (filter, source) ->
                repository.observeTimeline(filter, source.feedId, source.folderId)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val feeds: StateFlow<List<FeedWithCount>> = repository.observeFeedsWithCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The number of articles matching the active filter and source. */
    val unreadTotal: StateFlow<Int> = articles
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** The failing feeds matching the active source; the first one names the banner detail. */
    val failingFeedItems: StateFlow<List<FeedWithCount>> =
        combine(feeds, _source) { list, source ->
            list.filter { item ->
                item.feed.lastResult == "error" &&
                    (source.feedId == null || item.feed.id == source.feedId) &&
                    (source.folderId == null || item.feed.folderId == source.folderId)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val failingFeeds: StateFlow<Int> = failingFeedItems
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        scheduler.schedulePeriodic()
    }

    fun cycleFilter() {
        _filter.value = when (_filter.value) {
            ArticleFilter.UNREAD -> ArticleFilter.ALL
            ArticleFilter.ALL -> ArticleFilter.STARRED
            ArticleFilter.STARRED -> ArticleFilter.SAVED_OFFLINE
            ArticleFilter.SAVED_OFFLINE -> ArticleFilter.UNREAD
        }
    }

    fun setSource(source: SourceFilter) {
        _source.value = source
    }

    fun moveSelection(index: Int) {
        _selectedIndex.value = index.coerceAtLeast(0)
    }

    fun clampSelection(size: Int) {
        _selectedIndex.value = _selectedIndex.value.coerceIn(0, (size - 1).coerceAtLeast(0))
    }

    fun refreshNow() {
        if (_refreshState.value == RefreshUiState.Refreshing) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _refreshState.value = RefreshUiState.Refreshing
            val summary = refresher.refreshAll()
            _refreshState.value = RefreshUiState.Done(summary)
            delay(SUMMARY_LINGER_MS)
            _refreshState.value = RefreshUiState.Idle
        }
    }

    fun openArticle(articleId: String) {
        viewModelScope.launch { repository.setRead(articleId, true) }
    }

    fun markAllRead() {
        viewModelScope.launch {
            repository.markAllRead(_source.value.feedId, _source.value.folderId)
        }
    }

    val settingsStore: SettingsStore = settings

    private companion object {
        /** How long the finished refresh summary stays on screen before it clears. */
        const val SUMMARY_LINGER_MS = 5_000L
    }
}
