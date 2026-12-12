package com.crowleysimon.rss.ui.nav

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class HardwareKey { Call, Star, Pound }

data class PendingFeedShare(
    val requestId: Long,
    val input: SharedFeedInput,
)

data class PendingOpmlImport(
    val requestId: Long,
    val uri: Uri,
)

class AppController(private val navigator: Navigator) {
    var hardwareShortcutsEnabled: Boolean = true
    var pendingFeedShare: PendingFeedShare? by mutableStateOf(null)
        private set
    var pendingOpmlImport: PendingOpmlImport? by mutableStateOf(null)
        private set

    private var keyOverrideOwner: Any? = null
    private var keyOverride: ((HardwareKey) -> Boolean)? = null
    private var nextFeedShareRequestId = 0L
    private var nextOpmlImportRequestId = 0L

    fun receiveSharedFeedText(text: String?) {
        val input = SharedFeedUrlParser.parse(text)
        if (pendingFeedShare?.input == input) return

        pendingFeedShare = PendingFeedShare(nextFeedShareRequestId++, input)
        if (navigator.current is Screen.FeedPreview) navigator.pop()
        if (navigator.current != Screen.AddFeed) navigator.push(Screen.AddFeed)
    }

    fun consumeFeedShare(requestId: Long) {
        if (pendingFeedShare?.requestId == requestId) pendingFeedShare = null
    }

    fun receiveOpmlUri(uri: Uri) {
        if (pendingOpmlImport?.uri == uri) return

        pendingOpmlImport = PendingOpmlImport(nextOpmlImportRequestId++, uri)
        if (navigator.current != Screen.More) navigator.push(Screen.More)
    }

    fun consumeOpmlImport(requestId: Long) {
        if (pendingOpmlImport?.requestId == requestId) pendingOpmlImport = null
    }

    fun setKeyOverride(owner: Any, handler: (HardwareKey) -> Boolean) {
        keyOverrideOwner = owner
        keyOverride = handler
    }

    fun clearKeyOverride(owner: Any) {
        if (keyOverrideOwner === owner) {
            keyOverrideOwner = null
            keyOverride = null
        }
    }

    fun handleKey(key: HardwareKey): Boolean {
        if (!hardwareShortcutsEnabled) return false
        if (keyOverride?.invoke(key) == true) return true

        return when (navigator.current) {
            Screen.Timeline -> when (key) {
                HardwareKey.Star -> {
                    navigator.push(Screen.More)
                    true
                }
                HardwareKey.Pound -> {
                    navigator.push(Screen.Search)
                    true
                }
                HardwareKey.Call -> false
            }

            is Screen.Reader -> {
                val reader = navigator.current as Screen.Reader
                when (key) {
                    HardwareKey.Star -> {
                        navigator.push(
                            Screen.ArticleActions(reader.articleId, reader.filter, reader.feedId, reader.folderId),
                        )
                        true
                    }
                    HardwareKey.Pound -> {
                        navigator.push(Screen.Search)
                        true
                    }
                    HardwareKey.Call -> false
                }
            }

            is Screen.ArticleActions, is Screen.Links -> when (key) {
                HardwareKey.Star -> {
                    navigator.pop()
                    true
                }
                else -> false
            }

            Screen.More -> when (key) {
                HardwareKey.Pound -> {
                    navigator.push(Screen.Search)
                    true
                }
                else -> false
            }

            else -> false
        }
    }
}
