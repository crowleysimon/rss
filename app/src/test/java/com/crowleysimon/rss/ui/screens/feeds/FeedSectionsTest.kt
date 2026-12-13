package com.crowleysimon.rss.ui.screens.feeds

import com.crowleysimon.rss.data.FeedEntity
import com.crowleysimon.rss.data.FeedWithCount
import com.crowleysimon.rss.data.FolderEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedSectionsTest {
    private fun feed(id: String, title: String, folderId: String?) = FeedWithCount(
        feed = FeedEntity(
            id = id,
            title = title,
            feedUrl = "https://example.com/$id.xml",
            siteUrl = null,
            description = null,
            iconUrl = null,
            folderId = folderId,
            lastFetchedAt = null,
            lastResult = null,
            etag = null,
            lastModified = null,
            errorMessage = null,
            createdAt = 1_000L,
            updatedAt = 1_000L,
        ),
        unreadCount = 0,
        articleCount = 0,
    )

    private fun folder(id: String, name: String, position: Int) = FolderEntity(
        id = id,
        name = name,
        position = position,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    @Test
    fun `sections follow folder order, feeds sort by title, unfiled goes last`() {
        val news = folder("f-news", "News", 0)
        val tech = folder("f-tech", "Tech", 1)

        val items = feedSections(
            listOf(news, tech),
            listOf(
                feed("b", "Beta", null),
                feed("d", "Delta", "f-tech"),
                feed("a", "Alpha", null),
                feed("c", "Cyber", "f-news"),
            ),
            "Unfiled",
        )

        assertEquals(
            listOf(
                FeedListItem.Section("folder:f-news", "News"),
                FeedListItem.Entry(feed("c", "Cyber", "f-news"), 0),
                FeedListItem.Section("folder:f-tech", "Tech"),
                FeedListItem.Entry(feed("d", "Delta", "f-tech"), 1),
                FeedListItem.Section("unfiled", "Unfiled"),
                FeedListItem.Entry(feed("a", "Alpha", null), 2),
                FeedListItem.Entry(feed("b", "Beta", null), 3),
            ),
            items,
        )
    }

    @Test
    fun `folders without feeds are skipped`() {
        val items = feedSections(
            listOf(folder("f-empty", "Empty", 0), folder("f-news", "News", 1)),
            listOf(feed("a", "Alpha", "f-news")),
            "Unfiled",
        )

        assertEquals(
            listOf(
                FeedListItem.Section("folder:f-news", "News"),
                FeedListItem.Entry(feed("a", "Alpha", "f-news"), 0),
            ),
            items,
        )
    }

    @Test
    fun `an unknown folder id counts as unfiled`() {
        val items = feedSections(
            listOf(folder("f-news", "News", 0)),
            listOf(feed("a", "Alpha", "f-ghost")),
            "Unfiled",
        )

        assertEquals(
            listOf(
                FeedListItem.Section("unfiled", "Unfiled"),
                FeedListItem.Entry(feed("a", "Alpha", "f-ghost"), 0),
            ),
            items,
        )
    }

    @Test
    fun `duplicate folder names and Unfiled folder get distinct section ids`() {
        val items = feedSections(
            listOf(
                folder("f-1", "News", 0),
                folder("f-2", "News", 1),
                folder("f-3", "Unfiled", 2),
            ),
            listOf(
                feed("a", "Alpha", "f-1"),
                feed("b", "Beta", "f-2"),
                feed("c", "Gamma", "f-3"),
                feed("d", "Delta", null),
            ),
            "Unfiled",
        )

        val sectionIds = items.filterIsInstance<FeedListItem.Section>().map { it.id }
        assertEquals(
            listOf("folder:f-1", "folder:f-2", "folder:f-3", "unfiled"),
            sectionIds,
        )
    }
}
