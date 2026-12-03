package com.crowleysimon.rss.ui.nav

import android.os.Bundle
import com.crowleysimon.rss.data.ArticleFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NavigatorTest {
    @Test
    fun saveAndRestoreRoundTripsFullBackStack() {
        val original = Navigator()
        original.push(Screen.More)
        original.push(Screen.Feeds)
        original.push(Screen.FeedDetail("feed-1"))
        original.push(Screen.Folders)
        original.push(Screen.AddFeed)
        original.push(Screen.SourcePicker)
        original.push(Screen.Search)
        original.push(Screen.Settings)
        original.push(
            Screen.Reader(
                articleId = "art-1",
                filter = ArticleFilter.STARRED,
                feedId = "feed-1",
                folderId = null,
            ),
        )
        original.push(
            Screen.ArticleActions(
                articleId = "art-1",
                filter = ArticleFilter.SAVED_OFFLINE,
                feedId = null,
                folderId = "folder-2",
            ),
        )
        original.push(Screen.Links("art-1"))

        val bundle = Bundle()
        original.saveState(bundle)

        val restored = Navigator()
        restored.restoreState(bundle)

        val expected = listOf(
            Screen.Links("art-1"),
            Screen.ArticleActions("art-1", ArticleFilter.SAVED_OFFLINE, null, "folder-2"),
            Screen.Reader("art-1", ArticleFilter.STARRED, "feed-1", null),
            Screen.Settings,
            Screen.Search,
            Screen.SourcePicker,
            Screen.AddFeed,
            Screen.Folders,
            Screen.FeedDetail("feed-1"),
            Screen.Feeds,
            Screen.More,
            Screen.Timeline,
        )
        for ((index, screen) in expected.withIndex()) {
            assertEquals(screen, restored.current)
            if (index < expected.lastIndex) {
                assertTrue(restored.pop())
            } else {
                assertFalse(restored.canGoBack)
            }
        }
    }

    @Test
    fun `save and restore preserves FeedPreview arguments`() {
        val original = Navigator()
        original.push(Screen.AddFeed)
        original.push(
            Screen.FeedPreview(
                FeedPreviewArgs(
                    feedUrl = "https://example.com/rss",
                    title = "Example",
                    description = "Desc",
                    website = "https://example.com",
                    iconUrl = "https://example.com/icon.png",
                    subscribers = 4200,
                ),
            ),
        )

        val bundle = Bundle()
        original.saveState(bundle)

        val restored = Navigator()
        restored.restoreState(bundle)

        val expected = Screen.FeedPreview(
            FeedPreviewArgs(
                feedUrl = "https://example.com/rss",
                title = "Example",
                description = "Desc",
                website = "https://example.com",
                iconUrl = "https://example.com/icon.png",
                subscribers = 4200,
                parsed = null,
            ),
        )
        assertEquals(expected, restored.current)
        assertTrue(restored.pop())
        assertEquals(Screen.AddFeed, restored.current)
    }

    @Test
    fun malformedBundleLeavesNavigatorAtTimeline() {
        val bad = Bundle().apply {
            putParcelableArrayList(
                "rss.nav.entries",
                arrayListOf(Bundle().apply { putString("type", "add_feed") }),
            )
        }
        val restored = Navigator()
        restored.restoreState(bad)

        assertEquals(Screen.Timeline, restored.current)
        assertFalse(restored.canGoBack)
    }
}
