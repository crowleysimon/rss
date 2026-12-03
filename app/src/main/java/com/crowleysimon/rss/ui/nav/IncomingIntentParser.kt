package com.crowleysimon.rss.ui.nav

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import java.util.Locale

sealed interface IncomingIntent {
    data class SharedFeedText(val text: String?) : IncomingIntent
    data class FeedUrl(val url: String) : IncomingIntent
    data class OpmlUri(val uri: Uri) : IncomingIntent
}

object IncomingIntentParser {
    private val feedMimeTypes = setOf(
        "application/rss+xml",
        "application/atom+xml",
    )
    private val opmlMimeTypes = setOf(
        "text/x-opml",
        "text/x-opml+xml",
    )

    fun parse(intent: Intent?): IncomingIntent? {
        if (intent == null) return null
        return parse(
            action = intent.action,
            data = intent.data,
            mimeType = intent.type,
            extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        )
    }

    fun parse(
        action: String?,
        data: Uri?,
        mimeType: String?,
        extraText: String? = null,
    ): IncomingIntent? {
        val normalizedType = normalizeMimeType(mimeType)
        return when (action) {
            Intent.ACTION_SEND -> {
                if (normalizedType == "text/plain") {
                    IncomingIntent.SharedFeedText(extraText)
                } else {
                    null
                }
            }

            Intent.ACTION_VIEW -> parseView(data, normalizedType)
            else -> null
        }
    }

    private fun parseView(data: Uri?, normalizedType: String?): IncomingIntent? {
        if (data == null) return null
        val scheme = data.scheme?.lowercase(Locale.ROOT) ?: return null

        if (scheme == "feed") {
            val normalized = normalizeFeedSchemeUrl(data.toString()) ?: return null
            return IncomingIntent.FeedUrl(normalized)
        }

        if (scheme == "http" || scheme == "https") {
            if (normalizedType in feedMimeTypes && !data.host.isNullOrBlank()) {
                return IncomingIntent.FeedUrl(data.toString())
            }
            return null
        }

        if (scheme == "content" || scheme == "file") {
            if (normalizedType in opmlMimeTypes || hasOpmlExtension(data)) {
                return IncomingIntent.OpmlUri(data)
            }
            return null
        }

        return null
    }

    fun normalizeFeedSchemeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("feed:", ignoreCase = true)) return null
        val rest = trimmed.substring(5)
        val normalized = when {
            rest.startsWith("https://", ignoreCase = true) -> "https://" + rest.substring(8)
            rest.startsWith("http://", ignoreCase = true) -> "http://" + rest.substring(7)
            rest.startsWith("//") -> "https:$rest"
            else -> return null
        }
        val uri = normalized.toUri()
        if (uri.host.isNullOrBlank()) return null
        return normalized
    }

    private fun normalizeMimeType(mimeType: String?): String? =
        mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.takeIf(String::isNotEmpty)

    private fun hasOpmlExtension(uri: Uri): Boolean {
        val path = uri.path
        if (path != null && path.endsWith(".opml", ignoreCase = true)) return true
        val lastSegment = uri.lastPathSegment
        if (lastSegment != null && lastSegment.endsWith(".opml", ignoreCase = true)) return true
        return false
    }
}
