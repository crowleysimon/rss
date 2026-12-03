package com.crowleysimon.rss.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import org.jsoup.Jsoup

fun articleSpeechText(title: String, blocks: List<ArticleBlock>): String = buildList {
    title.trim().takeIf(String::isNotEmpty)?.let(::add)
    blocks.forEach { block ->
        val text = when (block) {
            is ArticleBlock.Heading -> htmlToSpeechText(block.html)
            is ArticleBlock.Paragraph -> htmlToSpeechText(block.html)
            is ArticleBlock.ListItem -> htmlToSpeechText(block.html)
            is ArticleBlock.Quote -> htmlToSpeechText(block.html)
            is ArticleBlock.Image -> ""
        }.trim()
        if (text.isNotEmpty()) add(text)
    }
}.joinToString("\n")

private fun htmlToSpeechText(html: String): String =
    runCatching { AnnotatedString.fromHtml(html).text }
        .getOrElse { Jsoup.parse(html).text() }
