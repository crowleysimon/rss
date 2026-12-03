package com.crowleysimon.rss.feed

data class ParsedArticle(
    val guid: String?,
    val title: String,
    val author: String?,
    val link: String?,
    val publishedAt: Long?,
    val contentHtml: String?,
    val imageUrl: String?,
)

data class ParsedFeed(
    val title: String,
    val siteUrl: String?,
    val description: String?,
    val iconUrl: String?,
    val articles: List<ParsedArticle>,
)
