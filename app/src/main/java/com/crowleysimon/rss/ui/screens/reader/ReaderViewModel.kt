package com.crowleysimon.rss.ui.screens.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.OfflineState
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.ArticleBlock
import com.crowleysimon.rss.reader.ArticleLink
import com.crowleysimon.rss.reader.ArticleSpeaker
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.SpeechState
import com.crowleysimon.rss.reader.SpeechUnavailableReason
import com.crowleysimon.rss.reader.articleSpeechText
import com.crowleysimon.rss.reader.FullTextExtractor
import com.crowleysimon.rss.reader.HtmlBlockParser
import com.crowleysimon.rss.reader.HtmlSanitizer
import com.crowleysimon.rss.reader.LinkCollector
import com.crowleysimon.rss.reader.PinnedImageStore
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.ui.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * [message] is a [UiText] rather than a formatted String, so the copy lives in
 * strings.xml and the Composable resolves it. [isError] stays alongside it because the
 * colour of the status line is a separate concern from its wording.
 */
data class ReaderStatus(val message: UiText, val isError: Boolean = false)

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val repository: RssRepository,
    private val extractor: FullTextExtractor,
    private val settings: SettingsStore,
    private val pinnedImages: PinnedImageStore,
    private val speakerFactory: ArticleSpeakerFactory,
) : ViewModel() {
    private val _article = MutableStateFlow<ArticleEntity?>(null)
    val article: StateFlow<ArticleEntity?> = _article

    private val _blocks = MutableStateFlow<List<ArticleBlock>>(emptyList())
    val blocks: StateFlow<List<ArticleBlock>> = _blocks

    private val _links = MutableStateFlow<List<ArticleLink>>(emptyList())
    val links: StateFlow<List<ArticleLink>> = _links

    private val _extracting = MutableStateFlow(false)
    val extracting: StateFlow<Boolean> = _extracting

    private val _savingOffline = MutableStateFlow(false)
    val savingOffline: StateFlow<Boolean> = _savingOffline

    private val _status = MutableStateFlow<ReaderStatus?>(null)
    val status: StateFlow<ReaderStatus?> = _status

    private val _missingImages = MutableStateFlow(0)
    val missingImages: StateFlow<Int> = _missingImages

    private val _speechState = MutableStateFlow<SpeechState>(SpeechState.Ready)
    val speechState: StateFlow<SpeechState> = _speechState

    private val _neighbours = MutableStateFlow<Pair<String?, String?>>(null to null)
    val neighbours: StateFlow<Pair<String?, String?>> = _neighbours

    val loadImages: StateFlow<Boolean> = settings.loadImages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val readerTextSize: StateFlow<ReaderTextSize> = settings.readerTextSize
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderTextSize.STANDARD)

    private data class ObservationKey(
        val articleId: String,
        val filter: ArticleFilter,
        val feedId: String?,
        val folderId: String?,
    )

    private var observing: Job? = null
    private var observingKey: ObservationKey? = null
    private var neighboursJob: Job? = null
    private var speaker: ArticleSpeaker? = null
    private var speechStateJob: Job? = null
    private val extractionAttempted = mutableSetOf<String>()
    private var activeExtractions = 0

    fun observe(
        articleId: String,
        filter: ArticleFilter = ArticleFilter.ALL,
        feedId: String? = null,
        folderId: String? = null,
    ) {
        val key = ObservationKey(articleId, filter, feedId, folderId)
        if (observingKey == key && observing?.isActive == true) return
        stopSpeech()
        observingKey = key
        _status.value = null
        _missingImages.value = 0
        observing?.cancel()
        observing = viewModelScope.launch {
            var firstEmission = true
            repository.observeArticle(articleId).collect { entity ->
                if (firstEmission) {
                    firstEmission = false
                    if (entity != null && !entity.read) repository.setRead(entity.id, true)
                }
                _article.value = entity
                render(entity)
            }
        }
        neighboursJob?.cancel()
        _neighbours.value = null to null
        neighboursJob = viewModelScope.launch {
            _neighbours.value = repository.neighbors(articleId, filter, feedId, folderId)
        }
    }

    private suspend fun render(entity: ArticleEntity?) {
        if (entity == null) {
            _blocks.value = emptyList()
            _missingImages.value = 0
            return
        }
        val html = (entity.extractedText ?: entity.feedHtml)
            ?.let { HtmlSanitizer.sanitize(it, entity.link) }
        val parsed = html?.let { HtmlBlockParser.parse(it, entity.link) }.orEmpty()
        val blocks = withContext(Dispatchers.IO) {
            parsed.map { block ->
                if (block is ArticleBlock.Image) {
                    block.copy(localFile = pinnedImages.localFile(entity.id, block.url))
                } else {
                    block
                }
            }
        }
        _blocks.value = blocks
        _missingImages.value = blocks.filterIsInstance<ArticleBlock.Image>().count { it.localFile == null }
        _links.value = html?.let { LinkCollector.links(it, entity.link) } ?: emptyList()
        if (entity.extractedText == null && needsFullText(entity.feedHtml, html) && entity.link != null) {
            extractFullText()
        }
    }

    /**
     * A short body is a teaser, but so is a long body whose visible text is only link
     * metadata (a Hacker News link post). Count the words that are not URLs so long URLs
     * do not make an otherwise empty body look like prose.
     */
    private fun needsFullText(feedHtml: String?, sanitizedHtml: String?): Boolean {
        if ((feedHtml?.length ?: 0) < SHORT_BODY_LENGTH) return true
        val words = sanitizedHtml
            ?.let { Jsoup.parse(it).text() }
            ?.split(WHITESPACE)
            ?.filter { it.isNotEmpty() && !it.isUrl() }
            .orEmpty()
        return words.size < AUTO_EXTRACT_WORD_LIMIT
    }

    private fun String.isUrl(): Boolean = contains("://") || startsWith("www.", ignoreCase = true)

    fun extractFullText(force: Boolean = false) {
        val entity = _article.value ?: return
        val url = entity.link ?: return
        if (!force && !extractionAttempted.add(entity.id)) return
        viewModelScope.launch {
            activeExtractions++
            _extracting.value = true
            try {
                val text = extractor.extract(url)
                if (text != null) repository.saveExtractedText(entity.id, text)
            } finally {
                activeExtractions--
                _extracting.value = activeExtractions > 0
            }
        }
    }

    fun toggleStar() {
        val entity = _article.value ?: return
        viewModelScope.launch { repository.toggleStarred(entity.id) }
    }

    fun markUnread() {
        val entity = _article.value ?: return
        viewModelScope.launch { repository.setRead(entity.id, false) }
    }

    fun toggleSavedOffline() {
        val entity = _article.value ?: return
        if (_savingOffline.value) return
        if (entity.savedOffline) {
            viewModelScope.launch {
                repository.setSavedOffline(entity.id, false)
                pinnedImages.remove(entity.id)
                _status.value = null
            }
            return
        }
        val urls = _blocks.value.filterIsInstance<ArticleBlock.Image>().map { it.url }.distinct()
        _savingOffline.value = true
        viewModelScope.launch { pinForOffline(entity, urls, retry = false) }
    }

    fun retryMissingImages() {
        val entity = _article.value ?: return
        if (!entity.savedOffline && entity.offlineState != OfflineState.PARTIAL) return
        if (_savingOffline.value) return
        val urls = _blocks.value.filterIsInstance<ArticleBlock.Image>().map { it.url }.distinct()
        _savingOffline.value = true
        viewModelScope.launch { pinForOffline(entity, urls, retry = true) }
    }

    private suspend fun pinForOffline(entity: ArticleEntity, urls: List<String>, retry: Boolean) {
        try {
            repository.setOfflineState(entity.id, OfflineState.SAVING, false)
            val result = pinnedImages.pin(entity.id, urls)
            repository.setOfflineState(
                entity.id,
                if (result.failed > 0) OfflineState.PARTIAL else OfflineState.SAVED,
                result.failed == 0,
            )
            _status.value = if (result.failed > 0) {
                ReaderStatus(
                    UiText.Label(
                        R.string.status_saved_offline_summary,
                        listOf(
                            UiText.Label(R.string.status_saved_offline),
                            if (retry) imagesMissing(result.failed) else imagesFailed(result.failed),
                        ),
                    ),
                    isError = true,
                )
            } else {
                ReaderStatus(UiText.Label(if (retry) R.string.status_images_saved else R.string.status_saved_offline))
            }
            _article.value?.let { render(it) }
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable) {
                repository.setOfflineState(entity.id, OfflineState.PARTIAL, false)
            }
            throw cancellation
        } catch (_: Exception) {
            repository.setOfflineState(entity.id, OfflineState.PARTIAL, false)
        } finally {
            _savingOffline.value = false
        }
    }

    fun toggleSpeech() {
        when (_speechState.value) {
            SpeechState.Playing -> speaker?.pause()
            SpeechState.Paused -> speaker?.resume()
            SpeechState.Ready -> startSpeech()
            SpeechState.Initializing, is SpeechState.Unavailable -> Unit
        }
    }

    fun stopSpeech() {
        speaker?.stop() ?: run { _speechState.value = SpeechState.Ready }
    }

    fun releaseSpeech(articleId: String? = null) {
        if (articleId != null && _article.value?.id != articleId) return
        speechStateJob?.cancel()
        speechStateJob = null
        speaker?.release()
        speaker = null
        _speechState.value = SpeechState.Ready
    }

    private fun startSpeech() {
        val entity = _article.value ?: return
        if (_extracting.value || _blocks.value.isEmpty()) return
        val text = articleSpeechText(entity.title, _blocks.value)
        if (text.isBlank()) return

        val currentSpeaker = speaker ?: createSpeaker() ?: return
        currentSpeaker.play(text)
    }

    private fun createSpeaker(): ArticleSpeaker? = try {
        speakerFactory.create().also { created ->
            speaker = created
            speechStateJob = viewModelScope.launch {
                created.state.collect { _speechState.value = it }
            }
        }
    } catch (_: Exception) {
        _speechState.value = SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED)
        null
    }

    private companion object {
        const val SHORT_BODY_LENGTH = 500
        const val AUTO_EXTRACT_WORD_LIMIT = 40
        val WHITESPACE = Regex("\\s+")

        /** Counts are plurals, so a locale with more than one plural form gets it. */
        fun imagesFailed(count: Int) = UiText.Count(R.plurals.status_images_failed, count, listOf(count))

        fun imagesMissing(count: Int) = UiText.Count(R.plurals.status_images_missing, count, listOf(count))
    }
}
