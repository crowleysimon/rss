package com.crowleysimon.rss.network

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedlySearchClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parses results, strips feed prefix, filters invalid entries, and deduplicates`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "results": [
                    {
                      "feedId": "feed/https://www.theverge.com/rss/index.xml",
                      "title": "The Verge",
                      "description": "Tech news",
                      "website": "https://www.theverge.com",
                      "visualUrl": "https://cdn.example/visual.png",
                      "iconUrl": "https://cdn.example/icon.png",
                      "subscribers": 1455936
                    },
                    {
                      "feedId": "feed/HTTPS://WWW.THEVERGE.COM/rss/index.xml/",
                      "title": "The Verge Duplicate",
                      "subscribers": 10
                    },
                    {
                      "feedId": "feed/javascript:alert(1)",
                      "title": "Bad Scheme"
                    },
                    {
                      "feedId": "feed/https://notitle.example/rss",
                      "title": "   "
                    },
                    {
                      "id": "feed/https://fallback.example/atom.xml",
                      "title": "Fallback ID",
                      "iconUrl": "https://fallback.example/icon.png"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val client = FeedlySearchClient(OkHttpClient(), server.url("/v3/search/feeds"))
        val results = client.search("the verge")

        val request = server.takeRequest()
        assertEquals("the verge", request.requestUrl?.queryParameter("q"))
        assertEquals("20", request.requestUrl?.queryParameter("count"))
        assertEquals(2, results.size)
        assertEquals("https://www.theverge.com/rss/index.xml", results[0].feedUrl)
        assertEquals("The Verge", results[0].title)
        assertEquals("Tech news", results[0].description)
        assertEquals("https://www.theverge.com", results[0].website)
        assertEquals("https://cdn.example/visual.png", results[0].iconUrl)
        assertEquals(1455936, results[0].subscribers)
        assertEquals("https://fallback.example/atom.xml", results[1].feedUrl)
        assertEquals("https://fallback.example/icon.png", results[1].iconUrl)
    }

    @Test(expected = IllegalStateException::class)
    fun `throws on non-2xx response`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        val client = FeedlySearchClient(OkHttpClient(), server.url("/v3/search/feeds"))
        client.search("tech")
    }

    @Test
    fun `returns empty list when results array is missing`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val client = FeedlySearchClient(OkHttpClient(), server.url("/v3/search/feeds"))
        assertTrue(client.search("nothing").isEmpty())
    }
}
