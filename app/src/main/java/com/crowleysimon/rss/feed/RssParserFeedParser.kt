package com.crowleysimon.rss.feed

import com.prof18.rssparser.RssParser
import com.prof18.rssparser.RssParserBuilder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class RssParserFeedParser @Inject constructor() : FeedParser {
    private val parser: RssParser = RssParserBuilder().build()

    override suspend fun parse(xml: String): ParsedFeed = withContext(Dispatchers.IO) {
        val channel = parser.parse(xml)
        ParsedFeed(
            title = channel.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled feed",
            siteUrl = channel.link,
            description = channel.description,
            iconUrl = channel.image?.url ?: channel.itunesChannelData?.image,
            articles = channel.items.mapNotNull { item ->
                val title = item.title?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                ParsedArticle(
                    guid = item.guid,
                    title = title,
                    author = item.author,
                    link = item.link,
                    publishedAt = FeedDateParser.parse(item.pubDate),
                    contentHtml = item.content ?: item.description,
                    imageUrl = item.image,
                )
            },
        )
    }
}
