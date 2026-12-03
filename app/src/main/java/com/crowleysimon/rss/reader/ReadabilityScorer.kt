package com.crowleysimon.rss.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

object ReadabilityScorer {
    private const val MIN_ARTICLE_LENGTH = 200
    private val noise =
        "script,style,noscript,nav,header,footer,aside,form," +
            "[aria-label=\"Repository files navigation\"],.react-directory-header," +
            ".file-navigation,[data-testid=\"latest-commit\"]"
    private val chromeHeadings = setOf(
        "latest commit",
        "history",
        "folders and files",
        "repository files navigation",
    )

    fun extract(html: String, baseUrl: String?): String? {
        val document = Jsoup.parse(html, baseUrl.orEmpty())
        document.select(noise).remove()
        val body = document.body() ?: return null
        body.select("h1,h2,h3,h4").filter { it.text().trim().lowercase() in chromeHeadings }
            .forEach { it.remove() }
        val markdownBody = body.selectFirst("article.markdown-body, .markdown-body")
            ?.takeIf { it.text().length >= MIN_ARTICLE_LENGTH }
        if (markdownBody != null) return markdownBody.html()
        val best = body.select("article, main, section, div")
            .maxByOrNull(::score)
        val content = best?.takeIf { it.text().length >= MIN_ARTICLE_LENGTH } ?: body
        return content.html()
    }

    private fun score(element: Element): Int {
        val textLength = element.text().length
        if (textLength == 0) return 0
        val linkLength = element.select("a").sumOf { it.text().length }
        val linkDensity = linkLength.toDouble() / textLength
        val paragraphs = element.select("p").size
        return (textLength * (1.0 - linkDensity)).toInt() + paragraphs * 25
    }
}
