package com.crowleysimon.rss.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.data.ArticleListItem
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.ui.nowTicker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: RssRepository,
    private val clock: Clock,
) : ViewModel() {
    /** Ticks so relative times age on screen; the clock is the injected one. */
    val now: StateFlow<Long> = nowTicker(clock, intervalMs = 60_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock.millis())

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val searchState: StateFlow<Pair<String, List<ArticleListItem>>> = _query
        .debounce { value -> if (value.isBlank()) 0L else 250L }
        .flatMapLatest { value ->
            if (value.isBlank()) {
                flowOf("" to emptyList())
            } else {
                repository.search(value.trim()).map { value.trim() to it }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "" to emptyList())

    val results: StateFlow<List<ArticleListItem>> = searchState
        .map { it.second }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val searchedQuery: StateFlow<String> = searchState
        .map { it.first }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun setQuery(value: String) {
        _query.value = value
    }

    /** Clears the draft query, cancelling any in-flight search and resetting results. */
    fun reset() {
        _query.value = ""
    }
}
