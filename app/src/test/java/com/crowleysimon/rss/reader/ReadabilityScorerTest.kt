package com.crowleysimon.rss.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadabilityScorerTest {
    @Test
    fun `extracts the long article and drops navigation and footer`() {
        val paragraph = "This is a substantial article paragraph with plenty of detail. ".repeat(6)
        val html = """
            <html>
            <head><title>Site</title></head>
            <body>
                <nav><a href="/">Home</a> <a href="/about">About</a></nav>
                <article>
                    <h1>The article title</h1>
                    <p>$paragraph</p>
                    <p>$paragraph</p>
                </article>
                <footer>Footer navigation text</footer>
            </body>
            </html>
        """.trimIndent()

        val extracted = ReadabilityScorer.extract(html, "https://example.com/story")

        assertNotNull(extracted)
        assertTrue(extracted!!.contains("substantial article paragraph"))
        assertFalse(extracted.contains("Footer navigation text"))
        assertFalse(extracted.contains(">About<"))
    }

    @Test
    fun `falls back to the body when no candidate is long enough`() {
        val html = "<html><body><div><p>Short note</p></div></body></html>"

        val extracted = ReadabilityScorer.extract(html, null)

        assertNotNull(extracted)
        assertTrue(extracted!!.contains("Short note"))
    }

    @Test
    fun `prefers markdown-body and strips GitHub repository chrome headings`() {
        val readme = "A complete keypad-first RSS reader built for small Android phones. ".repeat(6)
        val html = """
            <html>
            <body>
                <main>
                    <div aria-label="Repository files navigation">
                        <h2>Repository files navigation</h2>
                        <a href="/tree/main">main</a>
                    </div>
                    <div class="react-directory-header">
                        <h2>Folders and files</h2>
                    </div>
                    <div data-testid="latest-commit">
                        <h2>Latest commit</h2>
                        <h2>History</h2>
                    </div>
                    <article class="markdown-body">
                        <h1>Project README</h1>
                        <p>$readme</p>
                    </article>
                </main>
            </body>
            </html>
        """.trimIndent()

        val extracted = ReadabilityScorer.extract(html, "https://github.com/crowleysimon/rss")

        assertNotNull(extracted)
        assertTrue(extracted!!.contains("Project README"))
        assertTrue(extracted.contains("keypad-first RSS reader"))
        assertFalse(extracted.contains("Repository files navigation"))
        assertFalse(extracted.contains("Folders and files"))
        assertFalse(extracted.contains("Latest commit"))
        assertFalse(extracted.contains("History"))
    }
}
