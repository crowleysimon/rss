package com.crowleysimon.rss.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PinnedImageStoreTest {
    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var store: PinnedImageStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "pinned").deleteRecursively()
        server = MockWebServer()
        server.start()
        store = PinnedImageStore(context, OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
        File(context.filesDir, "pinned").deleteRecursively()
    }

    @Test
    fun `pin downloads an image and localFile resolves it`() = runTest {
        server.enqueue(MockResponse().setBody("image-bytes"))
        val url = server.url("/a.jpg").toString()

        val result = store.pin("article-1", listOf(url))

        assertEquals(PinResult(pinned = 1, failed = 0), result)
        assertEquals("image-bytes", store.localFile("article-1", url)!!.readText())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `pin skips an image that is already stored`() = runTest {
        server.enqueue(MockResponse().setBody("image-bytes"))
        val url = server.url("/a.jpg").toString()
        store.pin("article-1", listOf(url))

        val second = store.pin("article-1", listOf(url))

        assertEquals(PinResult(pinned = 0, failed = 0), second)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a failed image is counted and does not stop the next one`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody("ok-bytes"))
        val bad = server.url("/bad.jpg").toString()
        val good = server.url("/good.jpg").toString()

        val result = store.pin("article-1", listOf(bad, good))

        assertEquals(PinResult(pinned = 1, failed = 1), result)
        assertNull(store.localFile("article-1", bad))
        assertEquals("ok-bytes", store.localFile("article-1", good)!!.readText())
    }

    @Test
    fun `an oversized image is rejected`() = runTest {
        val oversized = "a".repeat((PinnedImageStore.MAX_IMAGE_BYTES + 1).toInt())
        server.enqueue(MockResponse().setBody(oversized))
        val url = server.url("/huge.jpg").toString()

        val result = store.pin("article-1", listOf(url))

        assertEquals(PinResult(pinned = 0, failed = 1), result)
        assertNull(store.localFile("article-1", url))
    }

    @Test
    fun `remove deletes only the article directory`() = runTest {
        server.enqueue(MockResponse().setBody("one"))
        server.enqueue(MockResponse().setBody("two"))
        val url = server.url("/a.jpg").toString()
        store.pin("article-1", listOf(url))
        store.pin("article-2", listOf(url))

        store.remove("article-1")

        assertNull(store.localFile("article-1", url))
        assertTrue(store.localFile("article-2", url)!!.isFile)
    }

    @Test
    fun `sweep deletes directories for unknown articles`() = runTest {
        server.enqueue(MockResponse().setBody("one"))
        server.enqueue(MockResponse().setBody("two"))
        val url = server.url("/a.jpg").toString()
        store.pin("keep", listOf(url))
        store.pin("drop", listOf(url))

        store.sweep(setOf("keep"))

        assertTrue(store.localFile("keep", url)!!.isFile)
        assertNull(store.localFile("drop", url))
    }

    @Test
    fun `pin removes stale temp files in the article directory`() = runTest {
        val directory = File(context.filesDir, "pinned/article-1").apply { mkdirs() }
        val temp = File(directory, "stale.tmp").apply { writeText("partial") }

        store.pin("article-1", emptyList())

        assertFalse(temp.exists())
    }

    @Test
    fun `sweep removes stale temp files in a kept directory`() = runTest {
        val directory = File(context.filesDir, "pinned/keep").apply { mkdirs() }
        val temp = File(directory, "stale.tmp").apply { writeText("partial") }

        store.sweep(setOf("keep"))

        assertFalse(temp.exists())
    }

    @Test
    fun `a dropped response leaves no file and reports a failure`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody("partial-image-bytes")
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        val url = server.url("/dropped.jpg").toString()

        val result = store.pin("article-1", listOf(url))

        assertEquals(PinResult(pinned = 0, failed = 1), result)
        assertNull(store.localFile("article-1", url))
        val leftovers = File(context.filesDir, "pinned/article-1").listFiles()
            ?.filter { it.name.endsWith(".tmp") }
            .orEmpty()
        assertTrue(leftovers.isEmpty())
    }
}
