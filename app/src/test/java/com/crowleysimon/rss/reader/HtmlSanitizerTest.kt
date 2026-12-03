package com.crowleysimon.rss.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlSanitizerTest {
    @Test
    fun `removes scripts iframes and event handlers`() {
        val html = """
            <p>Hello</p>
            <script>alert('x')</script>
            <iframe src="https://example.com/frame"></iframe>
            <a href="https://example.com" onclick="steal()">link</a>
        """.trimIndent()

        val sanitized = HtmlSanitizer.sanitize(html, null)

        assertFalse(sanitized.contains("script", ignoreCase = true))
        assertFalse(sanitized.contains("iframe", ignoreCase = true))
        assertFalse(sanitized.contains("onclick", ignoreCase = true))
        assertTrue(sanitized.contains("<p>Hello</p>"))
        assertTrue(sanitized.contains("https://example.com"))
    }

    @Test
    fun `keeps safe tags and https image urls`() {
        val html = """
            <h2>Title</h2>
            <p>Some <b>bold</b> text</p>
            <ul><li>One</li></ul>
            <img src="https://example.com/a.png" alt="A"/>
        """.trimIndent()

        val sanitized = HtmlSanitizer.sanitize(html, null)

        assertTrue(sanitized.contains("<h2>Title</h2>"))
        assertTrue(sanitized.contains("<b>bold</b>"))
        assertTrue(sanitized.contains("<li>One</li>"))
        assertTrue(sanitized.contains("https://example.com/a.png"))
        assertTrue(sanitized.contains("alt=\"A\""))
    }

    @Test
    fun `drops javascript and data image urls`() {
        val html = """
            <a href="javascript:alert(1)">bad link</a>
            <img src="data:image/png;base64,AAAA" alt="inline"/>
            <img src="https://example.com/ok.png" alt="ok"/>
        """.trimIndent()

        val sanitized = HtmlSanitizer.sanitize(html, null)

        assertFalse(sanitized.contains("javascript", ignoreCase = true))
        assertFalse(sanitized.contains("data:image", ignoreCase = true))
        assertTrue(sanitized.contains("https://example.com/ok.png"))
    }

    @Test
    fun `drops mailto and ftp links but keeps http and https`() {
        val html = """
            <a href="mailto:someone@example.com">mail</a>
            <a href="ftp://example.com/file">ftp</a>
            <a href="http://example.com/plain">plain</a>
            <a href="https://example.com/safe">safe</a>
        """.trimIndent()

        val sanitized = HtmlSanitizer.sanitize(html, null)

        assertFalse(sanitized.contains("mailto", ignoreCase = true))
        assertFalse(sanitized.contains("ftp:", ignoreCase = true))
        assertTrue(sanitized.contains("http://example.com/plain"))
        assertTrue(sanitized.contains("https://example.com/safe"))
    }

    @Test
    fun `makes relative links absolute against the base url`() {
        val html = "<p><a href=\"/story/1\">read</a> <img src=\"images/a.png\"/></p>"

        val sanitized = HtmlSanitizer.sanitize(html, "https://example.com/news/")

        assertTrue(sanitized.contains("https://example.com/story/1"))
        assertTrue(sanitized.contains("https://example.com/news/images/a.png"))
    }
}
