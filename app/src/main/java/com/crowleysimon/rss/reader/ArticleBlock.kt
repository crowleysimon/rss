package com.crowleysimon.rss.reader

import java.io.File

sealed interface ArticleBlock {
    data class Paragraph(val html: String) : ArticleBlock
    data class Heading(val level: Int, val html: String) : ArticleBlock
    data class ListItem(val html: String) : ArticleBlock
    data class Quote(val html: String) : ArticleBlock
    data class Image(val url: String, val alt: String?, val localFile: File? = null) : ArticleBlock
}
