package com.crowleysimon.rss.ui.screens.addfeed

import androidx.annotation.StringRes
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.DiscoveredFeed
import com.crowleysimon.rss.feed.FeedDiscovery
import com.crowleysimon.rss.feed.OpmlCodec
import com.crowleysimon.rss.feed.OpmlFileReader
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.network.FeedSearchClient
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FeedUrl
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One row of the Add feed results list. */
sealed interface AddFeedItem {
    /** A feed the provider returned, with the library id when it is already subscribed. */
    data class Result(
        val result: FeedSearchResult,
        val subscribedFeedId: String?,
    ) : AddFeedItem

    /** The provider failed; OK retries the submitted query. */
    data object Retry : AddFeedItem

    /** The submitted query finished with no matches (or is still searching). */
    data object Empty : AddFeedItem
}

@HiltViewModel
class AddFeedViewModel @Inject constructor(
    private val repository: RssRepository,
    private val discovery: FeedDiscovery,
    private val searchClient: FeedSearchClient,
    private val importer: OpmlImporter,
    private val opmlReader: OpmlFileReader = OpmlFileReader(),
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val _submitted = MutableStateFlow("")
    val submitted: StateFlow<String> = _submitted

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching

    private val _results = MutableStateFlow<List<FeedSearchResult>>(emptyList())
    private val _error = MutableStateFlow(false)

    // A UiText, not a formatted String: the copy lives in strings.xml and the Composable
    // resolves it, so the status is translatable like every other label in the app.
    private val _status = MutableStateFlow<UiText?>(null)
    val status: StateFlow<UiText?> = _status

    private val _openPreview = MutableSharedFlow<FeedPreviewArgs>(extraBufferCapacity = 1)

    /** Emitted when a URL resolves to a feed, so the screen can push the preview. */
    val openPreview: SharedFlow<FeedPreviewArgs> = _openPreview

    /**
     * Results carry the library id of an already-subscribed feed so the row can say
     * Subscribed and open the feed instead of re-subscribing. Keyed by the normalized
     * URL because a provider and the library rarely spell the trailing slash the same.
     */
    val items: StateFlow<List<AddFeedItem>> = combine(
        _results,
        _error,
        _submitted,
        repository.observeFeeds(),
    ) { results, error, submitted, feeds ->
        when {
            error -> listOf(AddFeedItem.Retry)
            results.isNotEmpty() -> {
                val subscribedByUrl = feeds.associate { feed ->
                    FeedUrl.normalize(feed.feedUrl) to feed.id
                }
                results.map { result ->
                    AddFeedItem.Result(
                        result = result,
                        subscribedFeedId = subscribedByUrl[FeedUrl.normalize(result.feedUrl)],
                    )
                }
            }
            submitted.isNotBlank() -> listOf(AddFeedItem.Empty)
            else -> emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var searchJob: Job? = null
    private var searchGeneration = 0

    fun setQuery(value: String) {
        if (value == _query.value) return
        _query.value = value
        _status.value = null
    }

    fun submit() {
        val term = _query.value.trim()
        searchJob?.cancel()
        searchJob = null
        if (term.isEmpty()) {
            ++searchGeneration
            _submitted.value = ""
            _results.value = emptyList()
            _error.value = false
            _searching.value = false
            _status.value = null
            return
        }

        val generation = ++searchGeneration
        _submitted.value = term
        _searching.value = true
        _error.value = false
        _results.value = emptyList()
        val urlLike = FeedUrl.looksLikeUrl(term)
        // Discovery is a fetch, so it is slower than a keyword search: name it.
        _status.value = if (urlLike) UiText.Label(R.string.status_fetching) else null

        searchJob = viewModelScope.launch {
            try {
                if (urlLike) {
                    val discovered = discovery.discover(FeedUrl.ensureHttpsScheme(term))
                    // A newer submit owns the state now; this response is stale.
                    if (generation != searchGeneration) return@launch
                    if (discovered != null) {
                        _status.value = null
                        // Returning from the preview must be a clean form, not an
                        // empty-result state for the URL that just resolved.
                        _submitted.value = ""
                        _openPreview.emit(discovered.toPreviewArgs())
                        return@launch
                    }
                    // The lookup failed (an unreachable URL, or a page with no feed):
                    // report the fetch failure instead of searching for the URL as a
                    // keyword and then claiming there are no feeds for it.
                    _status.value = UiText.Label(R.string.status_load_feed_failed, isError = true)
                    _submitted.value = ""
                    return@launch
                }
                val results = searchClient.search(term)
                if (generation != searchGeneration) return@launch
                _results.value = results
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                if (generation == searchGeneration) {
                    _status.value = null
                    _error.value = true
                }
            } finally {
                // A superseded search must not clear the spinner the newer one owns.
                if (generation == searchGeneration) {
                    _searching.value = false
                }
            }
        }
    }

    /**
     * A shared URL goes straight to discovery; it must never subscribe on its own.
     *
     * The screen calls this from its share effect rather than through [searchJob], so
     * the discovery runs as [searchJob] under the same generation as [submit]: a
     * submit or a newer share must own the state while this fetch is still in flight.
     */
    suspend fun acceptSharedUrl(url: String) {
        val term = url.trim()
        cancelSearch()
        _query.value = term
        _status.value = null
        val generation = searchGeneration
        coroutineScope {
            val job = launch {
                try {
                    val discovered = discovery.discover(term)
                    // A newer submit owns the state now; this response is stale.
                    if (generation != searchGeneration) return@launch
                    if (discovered != null) {
                        _openPreview.emit(discovered.toPreviewArgs())
                    } else {
                        _status.value = UiText.Label(R.string.status_load_feed_failed, isError = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    if (generation == searchGeneration) {
                        _status.value = UiText.Label(R.string.status_load_feed_failed, isError = true)
                    }
                }
            }
            searchJob = job
            job.join()
        }
    }

    /** [message] names a resource rather than carrying copy, so it stays translatable. */
    fun reportSharedInputError(@StringRes message: Int) {
        cancelSearch()
        _query.value = ""
        _status.value = UiText.Label(message, isError = true)
    }

    fun reportImportFailure() {
        _status.value = UiText.Label(R.string.status_import_failed, isError = true)
    }

    fun importOpml(resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            try {
                importOpml(opmlReader.read(resolver, uri))
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                reportImportFailure()
            }
        }
    }

    fun importOpml(xml: String) {
        viewModelScope.launch {
            try {
                val summary = importer.import(OpmlCodec.parse(xml))
                _status.value = UiText.Label(
                    R.string.status_imported_summary,
                    listOf(imported(summary.added), skipped(summary.skipped)),
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _status.value = UiText.Label(R.string.status_import_failed, isError = true)
            }
        }
    }

    /** Clears transient draft, search results, status, and any in-flight lookup when leaving the screen. */
    fun reset() {
        cancelSearch()
        _query.value = ""
        _status.value = null
    }

    private fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        ++searchGeneration
        _submitted.value = ""
        _results.value = emptyList()
        _error.value = false
        _searching.value = false
    }

    private fun DiscoveredFeed.toPreviewArgs() = FeedPreviewArgs(
        feedUrl = feedUrl,
        title = parsed.title,
        description = parsed.description,
        website = parsed.siteUrl,
        iconUrl = parsed.iconUrl,
        parsed = parsed,
    )

    private companion object {
        /** Counts are plurals, so a locale with more than one plural form gets it. */
        fun imported(count: Int) = UiText.Count(R.plurals.status_imported, count, listOf(count))

        fun skipped(count: Int) = UiText.Count(R.plurals.status_skipped, count, listOf(count))
    }
}
