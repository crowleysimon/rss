package com.crowleysimon.rss.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpeechChunksTest {
    @Test
    fun `chunks respect max length and retain exact source offsets`() {
        val source = "alpha beta gamma delta epsilon zeta"

        val chunks = speechChunks(source, maxLength = 12)

        assertTrue(chunks.all { it.text.length <= 12 })
        assertEquals(source, chunks.joinToString("") { it.text })
        chunks.forEach { chunk ->
            assertEquals(chunk.text, source.substring(chunk.startOffset, chunk.startOffset + chunk.text.length))
        }
    }

    @Test
    fun `chunks prefer paragraph and sentence boundaries`() {
        val paragraphText = "Short paragraph.\n\nSecond paragraph."
        val sentenceText = "First sentence. Second sentence. Third."

        assertEquals("Short paragraph.\n\n", speechChunks(paragraphText, 22).first().text)
        assertEquals("First sentence. ", speechChunks(sentenceText, 20).first().text)
    }

    @Test
    fun `empty text has no chunks and nonpositive bounds are rejected`() {
        assertTrue(speechChunks("", 10).isEmpty())
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            speechChunks("text", 0)
        }
    }
}
