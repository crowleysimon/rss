package com.crowleysimon.rss.reader

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArticleSpeechTextTest {
    @Test
    fun `speech text preserves readable block order without markup images or bullets`() {
        val blocks = listOf(
            ArticleBlock.Heading(level = 2, html = "<h2>Heading <em>one</em></h2>"),
            ArticleBlock.Paragraph(html = "<p>Body <strong>text</strong>.</p>"),
            ArticleBlock.ListItem(html = "<li>First item</li>"),
            ArticleBlock.Quote(html = "<blockquote>Quoted words</blockquote>"),
            ArticleBlock.Image(url = "https://example.com/image.png", alt = "image description"),
        )

        assertEquals(
            "Story\nHeading one\nBody text.\nFirst item\nQuoted words",
            articleSpeechText("Story", blocks),
        )
    }

    @Test
    fun `empty blocks speak only a nonblank title`() {
        assertEquals("Story", articleSpeechText("Story", emptyList()))
        assertEquals("", articleSpeechText("  ", emptyList()))
    }
}
