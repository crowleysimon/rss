package com.crowleysimon.rss.ui.nav

import androidx.core.net.toUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppControllerTest {
    @Test
    fun `pending shared URL is idempotent and stale requests cannot consume a newer share`() {
        val navigator = Navigator()
        val controller = AppController(navigator)

        controller.receiveSharedFeedText("https://example.com/one.xml")
        val first = controller.pendingFeedShare!!
        assertEquals(SharedFeedInput.Url("https://example.com/one.xml"), first.input)
        assertEquals(Screen.AddFeed, navigator.current)

        controller.receiveSharedFeedText("https://example.com/one.xml")
        assertEquals(first, controller.pendingFeedShare)
        assertTrue(navigator.pop())
        assertEquals(Screen.Timeline, navigator.current)

        controller.receiveSharedFeedText("https://example.com/two.xml")
        val second = controller.pendingFeedShare!!
        assertNotEquals(first.requestId, second.requestId)
        controller.consumeFeedShare(first.requestId)
        assertEquals(second, controller.pendingFeedShare)

        controller.consumeFeedShare(second.requestId)
        assertNull(controller.pendingFeedShare)
    }

    @Test
    fun `receiving a shared feed while on FeedPreview returns to AddFeed without stacking duplicates`() {
        val navigator = Navigator()
        val controller = AppController(navigator)
        navigator.push(Screen.AddFeed)
        navigator.push(
            Screen.FeedPreview(
                FeedPreviewArgs(feedUrl = "https://example.com/rss", title = "Example"),
            ),
        )

        controller.receiveSharedFeedText("https://share.example/other.xml")

        assertEquals(Screen.AddFeed, navigator.current)
        assertTrue(navigator.pop())
        assertEquals(Screen.Timeline, navigator.current)
    }

    @Test
    fun `pending OPML import is idempotent and stale requests cannot consume a newer import`() {
        val navigator = Navigator()
        val controller = AppController(navigator)
        val firstUri = "content://com.crowleysimon.files.fileprovider/external_files/one.opml".toUri()
        val secondUri = "content://com.crowleysimon.files.fileprovider/external_files/two.opml".toUri()

        controller.receiveOpmlUri(firstUri)
        val first = controller.pendingOpmlImport!!
        assertEquals(firstUri, first.uri)
        assertEquals(Screen.More, navigator.current)

        controller.receiveOpmlUri(firstUri)
        assertEquals(first, controller.pendingOpmlImport)
        assertTrue(navigator.pop())
        assertEquals(Screen.Timeline, navigator.current)

        controller.receiveOpmlUri(secondUri)
        val second = controller.pendingOpmlImport!!
        assertNotEquals(first.requestId, second.requestId)
        controller.consumeOpmlImport(first.requestId)
        assertEquals(second, controller.pendingOpmlImport)

        controller.consumeOpmlImport(second.requestId)
        assertNull(controller.pendingOpmlImport)
    }
}
