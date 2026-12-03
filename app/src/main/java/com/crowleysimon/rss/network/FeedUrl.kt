package com.crowleysimon.rss.network

import java.net.URI
import java.net.URISyntaxException

object FeedUrl {
    private val HOST_PATTERN = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$")

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if (scheme == null || host == null) {
                trimmed
            } else {
                buildString {
                    append(scheme).append("://").append(host)
                    if (uri.port != -1) append(':').append(uri.port)
                    append(uri.rawPath.orEmpty().removeSuffix("/"))
                    uri.rawQuery?.let { append('?').append(it) }
                }
            }
        } catch (_: URISyntaxException) {
            trimmed
        }
    }

    fun looksLikeUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isWhitespace() }) return false
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return true
        return HOST_PATTERN.matches(trimmed.substringBefore('/'))
    }

    fun ensureHttpsScheme(raw: String): String {
        val trimmed = raw.trim()
        return if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun displayHost(raw: String?): String? {
        if (raw == null) return null
        return try {
            URI(raw.trim()).host
                ?.lowercase()
                ?.removePrefix("www.")
                ?.takeIf { it.isNotBlank() }
        } catch (_: URISyntaxException) {
            null
        }
    }
}
