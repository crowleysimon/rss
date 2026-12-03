package com.crowleysimon.rss.ui.screens.folders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowleysimon.rss.data.FolderEntity
import com.crowleysimon.rss.data.RssRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FoldersViewModel @Inject constructor(
    private val repository: RssRepository,
) : ViewModel() {
    val folders: StateFlow<List<FolderEntity>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { repository.addFolder(trimmed) }
    }

    fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { repository.renameFolder(id, trimmed) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.deleteFolder(id) }
    }

    /**
     * Moves [id] one place towards the start of the order ([up]) or the end.
     *
     * The swap is the DAO's, not this class's: Left and Right keep firing while the key
     * is held, so a repeat can arrive before the previous swap has been written. The
     * target has to be computed against the order as it is when the swap runs, or the
     * second press picks the row the first press just displaced and undoes it.
     */
    fun move(id: String, up: Boolean) {
        viewModelScope.launch { repository.moveFolderBy(id, up) }
    }
}
