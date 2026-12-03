package com.crowleysimon.rss.ui.screens.preview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.FeedDiscovery
import com.crowleysimon.rss.network.FeedUrl
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.work.Refresher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FeedPreviewViewModel @Inject constructor(
    private val repository: RssRepository,
    private val discovery: FeedDiscovery,
    private val refresher: Refresher,
) : ViewModel() {
    private val _feedUrl = MutableStateFlow("")
    val feedUrl: StateFlow<String> = _feedUrl

    private val _title = MutableStateFlow<String?>(null)
    val title: StateFlow<String?> = _title

    private val _description = MutableStateFlow<String?>(null)
    val description: StateFlow<String?> = _description

    private val _siteUrl = MutableStateFlow<String?>(null)
    val siteUrl: StateFlow<String?> = _siteUrl

    private val _iconUrl = MutableStateFlow<String?>(null)
    val iconUrl: StateFlow<String?> = _iconUrl

    private val _articleCount = MutableStateFlow<Int?>(null)
    val articleCount: StateFlow<Int?> = _articleCount

    private val _subscribers = MutableStateFlow<Int?>(null)
    val subscribers: StateFlow<Int?> = _subscribers

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _unreachable = MutableStateFlow(false)
    val unreachable: StateFlow<Boolean> = _unreachable

    /**
     * The library changes under the user: subscribing here, or arriving with an
     * already-subscribed URL, must flip the row from Subscribe to Open feed
     * without reloading the screen.
     */
    val existingFeedId: StateFlow<String?> = combine(
        repository.observeFeeds().map { feeds ->
            feeds.associate { feed -> FeedUrl.normalize(feed.feedUrl) to feed.id }
        },
        _feedUrl,
    ) { byNormalizedUrl, url -> byNormalizedUrl[FeedUrl.normalize(url)] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var loadJob: Job? = null
    private var loadToken = 0
    private var subscribeJob: Job? = null

    fun load(args: FeedPreviewArgs) {
        loadJob?.cancel()
        loadJob = null
        val token = ++loadToken

        _feedUrl.value = args.feedUrl
        _title.value = args.title
        _description.value = args.description
        _siteUrl.value = args.website
        _iconUrl.value = args.iconUrl
        _articleCount.value = args.parsed?.articles?.size
        _subscribers.value = args.subscribers
        _unreachable.value = false

        val parsed = args.parsed
        if (parsed != null) {
            _title.value = args.title ?: parsed.title
            _description.value = args.description ?: parsed.description
            _siteUrl.value = args.website ?: parsed.siteUrl
            _iconUrl.value = args.iconUrl ?: parsed.iconUrl
            _loading.value = false
            return
        }

        _loading.value = true
        loadJob = viewModelScope.launch {
            try {
                val discovered = discovery.discover(args.feedUrl)
                if (discovered == null) {
                    _unreachable.value = true
                } else {
                    _feedUrl.value = discovered.feedUrl
                    val feed = discovered.parsed
                    _title.value = args.title ?: feed.title
                    _siteUrl.value = args.website ?: feed.siteUrl
                    _iconUrl.value = args.iconUrl ?: feed.iconUrl
                    _description.value = feed.description ?: args.description
                    _articleCount.value = feed.articles.size
                }
            } finally {
                // A superseded load must not clear the spinner the newer one owns.
                if (token == loadToken) {
                    _loading.value = false
                }
            }
        }
    }

    fun subscribe(onSubscribed: (feedId: String, alreadySubscribed: Boolean) -> Unit) {
        // Double-confirm is routine on a D-pad. The existence check and the
        // insert are not atomic, so a second call while the first is in flight
        // would add a duplicate row; ignore re-entry instead.
        if (subscribeJob?.isActive == true) return
        val url = _feedUrl.value
        if (url.isBlank()) return
        subscribeJob = viewModelScope.launch {
            val normalized = FeedUrl.normalize(url)
            val existing = repository.activeFeeds()
                .firstOrNull { feed -> FeedUrl.normalize(feed.feedUrl) == normalized }
            if (existing != null) {
                onSubscribed(existing.id, true)
                return@launch
            }

            val siteUrl = _siteUrl.value
            val feedId = repository.addFeed(
                title = _title.value?.takeIf { it.isNotBlank() }
                    ?: FeedUrl.displayHost(siteUrl ?: url)
                    ?: url,
                feedUrl = url,
                siteUrl = siteUrl,
                description = _description.value,
                iconUrl = _iconUrl.value,
                folderId = null,
            )
            onSubscribed(feedId, false)
            refreshInBackground(feedId)
        }
    }

    private fun refreshInBackground(feedId: String) {
        viewModelScope.launch {
            try {
                refresher.refreshFeed(feedId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The subscription stands even when the first fetch fails; the
                // feed screen can retry, and the user must not see a crash.
            }
        }
    }
}

/**
 * Compact subscriber counts for the metadata line. Values round to one decimal
 * and a trailing zero is dropped, so 1,455,936 reads "1.5M" and 2,000,000 "2M".
 */
internal fun formatCompactCount(count: Int): String {
    val (unit, suffix) = when {
        count >= 1_000_000 -> 1_000_000 to "M"
        count >= 1_000 -> 1_000 to "K"
        else -> return count.toString()
    }
    val tenths = (count + unit / 20) / (unit / 10)
    val whole = tenths / 10
    val fraction = tenths % 10
    return if (fraction == 0) "$whole$suffix" else "$whole.$fraction$suffix"
}
