package com.crowleysimon.rss.reader

data class SpeechChunk(
    val text: String,
    val startOffset: Int,
)

fun speechChunks(text: String, maxLength: Int): List<SpeechChunk> {
    require(maxLength > 0) { "maxLength must be positive" }
    if (text.isEmpty()) return emptyList()

    val chunks = mutableListOf<SpeechChunk>()
    var start = 0
    while (start < text.length) {
        val limit = (start + maxLength).coerceAtMost(text.length)
        val end = if (limit == text.length) limit else boundaryBefore(text, start, limit)
        chunks += SpeechChunk(text.substring(start, end), start)
        start = end
    }
    return chunks
}

private fun boundaryBefore(text: String, start: Int, limit: Int): Int {
    val window = text.substring(start, limit)
    val paragraphEnd = window.lastIndexOf("\n\n")
    if (paragraphEnd > 0) return start + paragraphEnd + 2

    val sentenceEnd = SENTENCE_BOUNDARY.findAll(window).lastOrNull()?.range?.last?.plus(1)
    if (sentenceEnd != null && sentenceEnd > 0) return start + sentenceEnd

    val whitespaceEnd = window.indexOfLast(Char::isWhitespace) + 1
    if (whitespaceEnd > 0) return start + whitespaceEnd

    return limit
}

private val SENTENCE_BOUNDARY = Regex("[.!?](?:[ \\t]+|\\n+)")
