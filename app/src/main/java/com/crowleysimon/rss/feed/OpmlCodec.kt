package com.crowleysimon.rss.feed

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

data class OpmlFeed(val title: String, val xmlUrl: String, val htmlUrl: String?)

data class OpmlFolder(val name: String, val feeds: List<OpmlFeed>)

data class OpmlDocument(val folders: List<OpmlFolder>, val ungrouped: List<OpmlFeed>)

object OpmlCodec {
    suspend fun parse(xml: String): OpmlDocument {
        val document = Jsoup.parse(xml, "", Parser.xmlParser())
        val body = document.selectFirst("body") ?: return OpmlDocument(emptyList(), emptyList())
        require(document.select("outline[xmlUrl]").size <= MAX_FEEDS) {
            "OPML contains too many feeds (maximum $MAX_FEEDS)"
        }
        val candidates = body.children().filter { it.tagName().equals("outline", ignoreCase = true) }
        require(candidates.size <= MAX_FOLDERS) { "OPML contains too many folders (maximum $MAX_FOLDERS)" }
        val folders = mutableListOf<OpmlFolder>()
        val ungrouped = mutableListOf<OpmlFeed>()

        fun checkDepth(element: Element) {
            var depth = 0
            var ancestor: Element? = element
            while (ancestor?.tagName()?.equals("outline", ignoreCase = true) == true) {
                depth++
                require(depth <= MAX_DEPTH) { "OPML outlines nest too deeply" }
                ancestor = ancestor.parent()
            }
        }
        document.select("outline").forEach(::checkDepth)

        candidates.forEach { outline ->
            currentCoroutineContext().ensureActive()
            val directUrl = outline.attr("xmlUrl").takeIf { it.isNotBlank() }
            if (directUrl != null) {
                ungrouped += outline.toFeed(directUrl)
            } else {
                val feeds = outline.children()
                    .filter { it.tagName().equals("outline", ignoreCase = true) }
                    .mapNotNull { child ->
                        currentCoroutineContext().ensureActive()
                        val url = child.attr("xmlUrl").takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        child.toFeed(url)
                    }
                folders += OpmlFolder(outline.displayTitle(), feeds)
            }
        }
        return OpmlDocument(folders, ungrouped)
    }

    /** Flattened, canonical subscription set used by the root-and-add import route. */
    suspend fun parseImports(xml: String): Set<String> {
        val document = parse(xml)
        val urls = (document.folders.flatMap { it.feeds } + document.ungrouped).map { it.xmlUrl }
        require(urls.size <= MAX_FEEDS) { "OPML contains too many feeds" }
        return urls.map { com.crowleysimon.rss.network.FeedUrl.normalize(it) }.toCollection(LinkedHashSet())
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

    const val MAX_FEEDS = 5_000
    const val MAX_FOLDERS = 1_000
    const val MAX_DEPTH = 32
}
