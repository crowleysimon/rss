package com.crowleysimon.rss.ui.screens.more

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.feed.OpmlCodec
import com.crowleysimon.rss.feed.OpmlExporter
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.ui.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val repository: RssRepository,
    private val importer: OpmlImporter,
    private val exporter: OpmlExporter,
) : ViewModel() {
    // A UiText, not a formatted String: the copy lives in strings.xml and the Composable
    // resolves it, so the status is translatable like every other label in the app.
    private val _status = MutableStateFlow<UiText?>(null)
    val status: StateFlow<UiText?> = _status

    private val _statusOk = MutableStateFlow(true)
    val statusOk: StateFlow<Boolean> = _statusOk

    private val _undoAvailable = MutableStateFlow(false)
    val undoAvailable: StateFlow<Boolean> = _undoAvailable

    private var undoIds: List<String>? = null

    fun markAllRead() {
        viewModelScope.launch {
            val ids = repository.unreadArticleIds()
            if (ids.isEmpty()) {
                undoIds = null
                _undoAvailable.value = false
                _statusOk.value = true
                _status.value = UiText.Label(R.string.status_no_unread_articles)
                return@launch
            }
            repository.markAllRead(null, null)
            undoIds = ids
            _undoAvailable.value = true
            _statusOk.value = true
            _status.value = UiText.Label(R.string.status_all_marked_read)
        }
    }

    fun undoMarkAllRead() {
        val ids = undoIds ?: return
        viewModelScope.launch {
            repository.restoreUnread(ids)
            undoIds = null
            _undoAvailable.value = false
            _statusOk.value = true
            _status.value = UiText.Label(R.string.status_read_restored)
        }
    }

    fun clearUndo() {
        undoIds = null
        _undoAvailable.value = false
    }

    fun importOpml(resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                runCatching {
                    val xml = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Could not read file")
                    importer.import(OpmlCodec.parse(xml))
                }
            }
            summary
                .onSuccess {
                    _statusOk.value = true
                    _status.value = UiText.Label(
                        R.string.status_imported_summary,
                        listOf(imported(it.added), skipped(it.skipped)),
                    )
                }
                .onFailure {
                    _statusOk.value = false
                    _status.value = UiText.Label(R.string.status_import_failed)
                }
        }
    }

    fun exportOpml(resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val xml = exporter.export()
                    resolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(xml) }
                        ?: error("Could not write file")
                }
            }
            result
                .onSuccess {
                    _statusOk.value = true
                    _status.value = UiText.Label(R.string.status_exported)
                }
                .onFailure {
                    _statusOk.value = false
                    _status.value = UiText.Label(R.string.status_export_failed)
                }
        }
    }

    private companion object {
        /** Counts are plurals, so a locale with more than one plural form gets it. */
        fun imported(count: Int) = UiText.Count(R.plurals.status_imported, count, listOf(count))

        fun skipped(count: Int) = UiText.Count(R.plurals.status_skipped, count, listOf(count))
    }
}
