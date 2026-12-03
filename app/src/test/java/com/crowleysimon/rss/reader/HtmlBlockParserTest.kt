package com.crowleysimon.rss.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlBlockParserTest {
    @Test
    fun `parses headings paragraphs lists and images`() {
        val html = """
            <h2>Title</h2>
            <p>Hello <b>world</b></p>
            <ul><li>One</li></ul>
            <img src="https://example.com/a.png" alt="A"/>
        """.trimIndent()

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(
            listOf(
                ArticleBlock.Heading(2, "Title"),
                ArticleBlock.Paragraph("Hello <b>world</b>"),
                ArticleBlock.ListItem("One"),
                ArticleBlock.Image("https://example.com/a.png", "A"),
            ),
            blocks,
        )
    }

    @Test
    fun `resolves relative image urls against the base url`() {
        val html = """<p>Text</p><img src="images/a.png" alt="A"/>"""

        val blocks = HtmlBlockParser.parse(html, "https://example.com/news/")

        assertEquals(
            ArticleBlock.Image("https://example.com/news/images/a.png", "A"),
            blocks.last(),
        )
    }

    @Test
    fun `drops images without a usable source`() {
        val html = """<p>Text</p><img alt="no source"/><img src="data:image/png;base64,AAAA" alt="inline"/>"""

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(listOf(ArticleBlock.Paragraph("Text")), blocks)
    }

    @Test
    fun `keeps paragraph images but not duplicate block images`() {
        val html = """<figure><img src="https://example.com/a.png" alt="A"/><figcaption>Caption</figcaption></figure>"""

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(listOf(ArticleBlock.Image("https://example.com/a.png", "A")), blocks)
    }

    @Test
    fun `paragraph inside a blockquote is not emitted twice`() {
        val html = "<blockquote><p>x</p></blockquote>"

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(listOf(ArticleBlock.Quote("<p>x</p>")), blocks)
    }

    @Test
    fun `paragraph inside a list item is not emitted twice`() {
        val html = "<ul><li><p>x</p></li></ul>"

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(listOf(ArticleBlock.ListItem("<p>x</p>")), blocks)
    }

    @Test
    fun `nested lists are not duplicated`() {
        val html = "<ul><li>a<ul><li>b</li></ul></li></ul>"

        val blocks = HtmlBlockParser.parse(html, null)

        assertEquals(1, blocks.size)
        val item = blocks.single() as ArticleBlock.ListItem
        assertEquals(1, Regex("a").findAll(item.html).count())
        assertEquals(1, Regex("b").findAll(item.html).count())
    }

    @Test
    fun `images nested in block content are still emitted`() {
        val html = """<blockquote><p><img src="https://example.com/a.png" alt="A"/></p></blockquote>"""

        val blocks = HtmlBlockParser.parse(html, null)

        assertTrue(blocks.contains(ArticleBlock.Image("https://example.com/a.png", "A")))
    }
}
