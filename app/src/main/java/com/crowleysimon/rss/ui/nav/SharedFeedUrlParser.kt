package com.crowleysimon.rss.ui.nav

import androidx.core.net.toUri

sealed interface SharedFeedInput {
    data class Url(val value: String) : SharedFeedInput
    data object Invalid : SharedFeedInput
    data object Ambiguous : SharedFeedInput
}

object SharedFeedUrlParser {
    private val urlPattern = Regex("https?://[^\\s<>\\\"']+", RegexOption.IGNORE_CASE)
    private val trailingPunctuation = ".,;:!?)]}"

    fun parse(text: String?): SharedFeedInput {
        val candidates = text.orEmpty()
            .let(urlPattern::findAll)
            .map { match -> match.value.trimEnd(*trailingPunctuation.toCharArray()) }
            .filter(String::isNotBlank)
            .toList()

        if (candidates.size > 1) return SharedFeedInput.Ambiguous
        val candidate = candidates.singleOrNull() ?: return SharedFeedInput.Invalid
        val uri = candidate.toUri()
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
            return SharedFeedInput.Invalid
        }
        return SharedFeedInput.Url(candidate)
    }
}
