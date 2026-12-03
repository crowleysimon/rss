package com.crowleysimon.rss.feed

import com.crowleysimon.rss.network.FeedFetcher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup

data class DiscoveredFeed(
    val feedUrl: String,
    val parsed: ParsedFeed,
)

object FeedAlternateProbe {
    private val FEED_TYPES = setOf("application/rss+xml", "application/atom+xml")

    fun findFeedUrl(html: String, baseUrl: String): String? =
        Jsoup.parse(html, baseUrl)
            .select("link[rel=alternate]")
            .firstOrNull { link ->
                link.attr("type").substringBefore(';').trim().lowercase() in FEED_TYPES
            }
            ?.absUrl("href")
            ?.takeIf { it.isNotBlank() }
}

@Singleton
class FeedDiscovery @Inject constructor(
    private val fetcher: FeedFetcher,
    private val parser: FeedParser,
) {
    suspend fun discover(url: String): DiscoveredFeed? {
        val body = fetchBody(url) ?: return null
        parseBody(body)?.let { return DiscoveredFeed(url, it) }

        val alternateUrl = FeedAlternateProbe.findFeedUrl(body, url) ?: return null
        val alternateBody = fetchBody(alternateUrl) ?: return null
        val parsed = parseBody(alternateBody) ?: return null
        return DiscoveredFeed(alternateUrl, parsed)
    }

    private suspend fun fetchBody(url: String): String? = try {
        val result = fetcher.fetch(url, etag = null, lastModified = null)
        if (result.status in 200..299) result.body else null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun parseBody(xml: String): ParsedFeed? = try {
        parser.parse(xml)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
