package com.crowleysimon.rss.reader

import org.jsoup.Jsoup

data class ArticleLink(val text: String, val url: String)

object LinkCollector {
    fun links(html: String, baseUrl: String?): List<ArticleLink> {
        val document = Jsoup.parse(html, baseUrl.orEmpty())
        return document.select("a[href]").mapNotNull { anchor ->
            val url = anchor.absUrl("href").takeIf { it.startsWith("http") }
                ?: anchor.attr("href").takeIf { it.startsWith("http") }
                ?: return@mapNotNull null
            ArticleLink(text = anchor.text().ifBlank { url }, url = url)
        }.distinctBy { it.url }
    }
}
