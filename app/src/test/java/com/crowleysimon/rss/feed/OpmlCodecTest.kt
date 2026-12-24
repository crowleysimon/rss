package com.crowleysimon.rss.feed

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OpmlCodecTest {
    private val sample = """
        <?xml version="1.0"?>
        <opml version="2.0">
          <head><title>Subscriptions</title></head>
          <body>
            <outline text="Tech">
              <outline type="rss" text="Example" xmlUrl="https://example.com/feed" htmlUrl="https://example.com"/>
            </outline>
            <outline type="rss" text="Loose" xmlUrl="https://loose.example/feed"/>
          </body>
        </opml>
    """.trimIndent()

    @Test
    fun `parses folders and ungrouped feeds`() = runTest {
        val document = OpmlCodec.parse(sample)

        assertEquals(1, document.folders.size)
        assertEquals("Tech", document.folders.single().name)
        assertEquals("https://example.com/feed", document.folders.single().feeds.single().xmlUrl)
        assertEquals(1, document.ungrouped.size)
        assertEquals("Loose", document.ungrouped.single().title)
    }

    @Test
    fun `round-trips through write`() = runTest {
        val document = OpmlCodec.parse(sample)
        val reparsed = OpmlCodec.parse(OpmlCodec.write(document))

        assertEquals(document, reparsed)
    }
}
