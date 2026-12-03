package com.crowleysimon.rss.reader

import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

object HtmlSanitizer {
    private val safelist: Safelist = Safelist.relaxed()
        .addTags("figure", "figcaption")
        .addAttributes("img", "src", "alt")
        .removeProtocols("a", "href", "ftp", "mailto")
        .removeProtocols("img", "src", "ftp", "mailto")

    fun sanitize(html: String, baseUrl: String?): String =
        Jsoup.clean(html, baseUrl.orEmpty(), safelist)
}
