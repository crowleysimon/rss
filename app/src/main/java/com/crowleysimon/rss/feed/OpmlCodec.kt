package com.crowleysimon.rss.feed

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

data class OpmlFeed(val title: String, val xmlUrl: String, val htmlUrl: String?)

data class OpmlFolder(val name: String, val feeds: List<OpmlFeed>)

data class OpmlDocument(val folders: List<OpmlFolder>, val ungrouped: List<OpmlFeed>)

object OpmlCodec {
    fun parse(xml: String): OpmlDocument {
        val document = Jsoup.parse(xml, "", Parser.xmlParser())
        val body = document.selectFirst("body") ?: return OpmlDocument(emptyList(), emptyList())
        val folders = mutableListOf<OpmlFolder>()
        val ungrouped = mutableListOf<OpmlFeed>()

        body.children().forEach { outline ->
            if (!outline.tagName().equals("outline", ignoreCase = true)) return@forEach
            val directUrl = outline.attr("xmlUrl").takeIf { it.isNotBlank() }
            if (directUrl != null) {
                ungrouped += outline.toFeed(directUrl)
            } else {
                val feeds = outline.children()
                    .filter { it.tagName().equals("outline", ignoreCase = true) }
                    .mapNotNull { child ->
                        val url = child.attr("xmlUrl").takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        child.toFeed(url)
                    }
                folders += OpmlFolder(outline.displayTitle(), feeds)
            }
        }
        return OpmlDocument(folders, ungrouped)
    }

    fun write(document: OpmlDocument, title: String = "RSS subscriptions"): String {
        val doc = Document("")
        val opml = doc.appendElement("opml").attr("version", "2.0")
        opml.appendElement("head").appendElement("title").text(title)
        val body = opml.appendElement("body")
        document.ungrouped.forEach { body.appendFeed(it) }
        document.folders.forEach { folder ->
            val outline = body.appendElement("outline")
                .attr("text", folder.name)
                .attr("title", folder.name)
            folder.feeds.forEach { outline.appendFeed(it) }
        }
        return doc.outerHtml()
    }

    private fun Element.toFeed(url: String): OpmlFeed = OpmlFeed(
        title = displayTitle(),
        xmlUrl = url,
        htmlUrl = attr("htmlUrl").takeIf { it.isNotBlank() },
    )

    private fun Element.displayTitle(): String =
        attr("text").takeIf { it.isNotBlank() }
            ?: attr("title").takeIf { it.isNotBlank() }
            ?: "Untitled"

    private fun Element.appendFeed(feed: OpmlFeed): Element {
        val outline = appendElement("outline")
            .attr("type", "rss")
            .attr("text", feed.title)
            .attr("title", feed.title)
            .attr("xmlUrl", feed.xmlUrl)
        feed.htmlUrl?.let { outline.attr("htmlUrl", it) }
        return outline
    }
}
