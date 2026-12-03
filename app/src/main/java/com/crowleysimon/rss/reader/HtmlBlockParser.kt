package com.crowleysimon.rss.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

object HtmlBlockParser {
    private val blockTags = setOf("h1", "h2", "h3", "h4", "p", "li", "blockquote")

    fun parse(html: String, baseUrl: String?): List<ArticleBlock> {
        val document = Jsoup.parse(html, baseUrl.orEmpty())
        val body = document.body() ?: return emptyList()
        val blocks = mutableListOf<ArticleBlock>()
        body.select("h1, h2, h3, h4, p, li, blockquote, img").forEach { element ->
            val tag = element.tagName().lowercase()
            if (tag != "img" && element.hasBlockAncestor(body)) return@forEach
            when (tag) {
                "h1", "h2", "h3", "h4" -> blocks += ArticleBlock.Heading(
                    level = element.tagName().substring(1).toInt(),
                    html = element.html(),
                )

                "p" -> if (element.text().isNotBlank() || element.select("img").isNotEmpty()) {
                    blocks += ArticleBlock.Paragraph(element.html())
                }

                "li" -> if (element.text().isNotBlank()) blocks += ArticleBlock.ListItem(element.html())

                "blockquote" -> blocks += ArticleBlock.Quote(element.html())

                "img" -> element.absoluteImageUrl()?.let { url ->
                    blocks += ArticleBlock.Image(url, element.attr("alt").takeIf { it.isNotBlank() })
                }
            }
        }
        return blocks
    }

    private fun Element.hasBlockAncestor(body: Element): Boolean {
        var ancestor = parent()
        while (ancestor != null && ancestor !== body) {
            if (ancestor.tagName().lowercase() in blockTags) return true
            ancestor = ancestor.parent()
        }
        return false
    }

    private fun Element.absoluteImageUrl(): String? {
        val source = attr("src").takeIf { it.isNotBlank() } ?: return null
        val absolute = absUrl("src").takeIf { it.startsWith("http") } ?: source
        return absolute.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }
}
