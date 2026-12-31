package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.File
import java.time.Clock
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The reader's two *network* features — full-text extraction and offline images — driven
 * through the real graph with a [MockWebServer] at the network boundary.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderTextPipelineFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    private lateinit var server: MockWebServer
    private var feedId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        server = MockWebServer().apply { start() }
        File(pinnedRoot()).deleteRecursively()
        runBlocking {
            database.clearAllTables()
            feedId = repository.addFeed(
                title = "Pipeline Feed",
                feedUrl = "https://pipeline.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        File(pinnedRoot()).deleteRecursively()
    }

    // ------------------------------------------------------------ full text

    @Test
    fun aShortSummaryIsReplacedByTheRealFullTextFromTheArticlesOwnPage() {
        seedArticle(html = "<p>Teaser only.</p>", link = server.url("/story").toString())
        server.enqueue(MockResponse().setBody(articlePage(EXTRACTED_SENTENCE)))

        openReader()

        app.composeRule.waitUntilExactlyOneExists(
            hasText(EXTRACTED_SENTENCE, substring = true),
            timeoutMillis = 10_000,
        )
        app.composeRule.onNodeWithText("Teaser only.").assertDoesNotExist()
        val stored = article().extractedText
        assertNotNull("the extraction should be persisted, not just shown", stored)
        assertTrue(
            "Room should hold the extracted text, was $stored",
            stored!!.contains(EXTRACTED_SENTENCE),
        )
    }

    @Test
    fun aFeedBodyMadeOfLinkMetadataIsAutoReplacedByTheArticlesRealText() {
        val articleUrl = "https://example.com/2026/10/18/new-york-announces-game-ownership-bill" +
            "?utm_source=hn&utm_medium=social&utm_campaign=discussion&utm_content=feed&utm_term=ownership"
        val commentsUrl = "https://news.ycombinator.com/item?id=42999999" +
            "&utm_source=hn&utm_medium=social&utm_campaign=discussion&utm_content=feed"
        val metadata = """
            <p>Article URL</p>
            <p><a href="$articleUrl">$articleUrl</a></p>
            <p>Comments URL</p>
            <p><a href="$commentsUrl">$commentsUrl</a></p>
            <p>Points: 48</p>
            <p># Comments: 11</p>
        """.trimIndent()
        assertTrue("the metadata body must exceed the old length cutoff", metadata.length > 500)
        seedArticle(html = metadata, link = server.url("/story").toString())
        server.enqueue(MockResponse().setBody(articlePage(EXTRACTED_SENTENCE)))

        openReader()

        app.composeRule.waitUntilExactlyOneExists(
            hasText(EXTRACTED_SENTENCE, substring = true),
            timeoutMillis = 10_000,
        )
        app.composeRule.onNodeWithText("Points: 48").assertDoesNotExist()
        assertEquals("the linked page should have been fetched once", 1, server.requestCount)
        val stored = article().extractedText
        assertNotNull("the extraction should be persisted, not just shown", stored)
        assertTrue(
            "Room should hold the extracted text, was $stored",
            stored!!.contains(EXTRACTED_SENTENCE),
        )
    }

    @Test
    fun aLongFeedBodyOfRealProseIsNotFetchedAutomatically() {
        val long = "<p>${"Feed body sentence. ".repeat(40)}</p>"
        assertTrue("the body must be long enough for the old cutoff", long.length >= 500)
        seedArticle(html = long, link = server.url("/story").toString())
        server.enqueue(MockResponse().setBody(articlePage(EXTRACTED_SENTENCE)))

        openReader()
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Feed body sentence.", substring = true),
            timeoutMillis = 5_000,
        )
        assertNull("no extraction should have been requested", server.takeRequest(2, TimeUnit.SECONDS))
        assertNull("nothing should have been extracted", article().extractedText)
    }

    @Test
    fun theExtractFullTextRowFetchesThePageForAnArticleThatDidNotAutoExtract() {
        val long = "<p>${"Feed body sentence. ".repeat(40)}</p>"
        assertTrue("the body must be long enough not to auto-extract", long.length >= 500)
        seedArticle(html = long, link = server.url("/story").toString())
        assertNull("nothing should be extracted before the user asks", article().extractedText)

        openReader()
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Feed body sentence.", substring = true),
            timeoutMillis = 5_000,
        )

        server.enqueue(MockResponse().setBody(articlePage(FORCED_SENTENCE)))
        openActions()
        app.composeRule.onNodeWithText("7 Extract full text").assertIsDisplayed()
        pressRow(7)

        app.goBack()

        app.composeRule.waitUntilExactlyOneExists(
            hasText(FORCED_SENTENCE, substring = true),
            timeoutMillis = 10_000,
        )
        assertTrue(
            "the forced extraction should be persisted too",
            article().extractedText!!.contains(FORCED_SENTENCE),
        )
    }

    @Test
    fun aPageThatCannotBeFetchedLeavesTheArticleAsItWasAndIsNotRetriedForever() {
        seedArticle(html = "<p>Teaser only.</p>", link = server.url("/story").toString())
        server.enqueue(MockResponse().setResponseCode(404))

        openReader()
        app.composeRule.waitUntilExactlyOneExists(hasText("Teaser only."), timeoutMillis = 10_000)

        app.await(timeoutMillis = 10_000) { server.requestCount == 1 }
        assertNull("a failed extraction must not be written to Room", article().extractedText)

        app.goBack()
        app.timeline.returnToFilterBar()
        app.pressKey(Key.DirectionLeft)
        app.timeline.awaitLoaded()
        app.timeline.openAllFilter()
        openReader(state = "All")
        app.composeRule.waitUntilExactlyOneExists(hasText("Teaser only."), timeoutMillis = 5_000)
        app.waitForIdle()
        assertEquals(
            "the failed extraction should be attempted once, not on every visit",
            1,
            server.requestCount,
        )
    }

    // --------------------------------------------------------- offline images

    @Test
    fun savingOfflineDownloadsTheArticleImagesAndRemovingItDeletesThem() {
        val imageUrl = server.url("/photo.png").toString()
        repeat(3) { server.enqueue(MockResponse().setBody("image-bytes")) }
        seedArticle(
            html = "<p>${"Body sentence. ".repeat(60)}</p><img src=\"$imageUrl\" alt=\"A photo\">",
            link = server.url("/story").toString(),
        )

        openReader()
        openActions()
        app.composeRule.onNodeWithText("5 Save offline").assertIsDisplayed()
        pressRow(5)

        app.reader.awaitActionLabel("5 Remove offline", timeoutMillis = 10_000)
        assertTrue("the flag should be persisted", article().savedOffline)
        assertTrue(
            "the image should have been fetched over HTTP, saw ${server.requestCount} requests",
            server.requestCount >= 1,
        )
        val pinned = File(pinnedRoot(), ARTICLE_ID).listFiles().orEmpty()
        assertEquals("one file per image, got ${pinned.map { it.name }}", 1, pinned.size)
        assertEquals("image-bytes", pinned.single().readText())
        app.composeRule.onNodeWithText("Retry images", substring = true).assertDoesNotExist()

        app.composeRule.onNodeWithText("5 Remove offline").assertIsDisplayed()
        pressRow(5)
        app.reader.awaitActionLabel("5 Save offline", timeoutMillis = 10_000)
        assertFalse("the flag should be cleared", article().savedOffline)
        assertTrue(
            "the pinned file should be gone, was ${pinned.single()}",
            !pinned.single().exists(),
        )
    }

    @Test
    fun aBrokenImageOffersARetryRowAndRetryingAfterRecoveryClearsIt() {
        val brokenUrl = server.url("/broken.png").toString()
        val recovered = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (recovered.get()) {
                    MockResponse().setBody("recovered-bytes")
                } else {
                    MockResponse().setResponseCode(500)
                }
        }
        seedArticle(
            html = "<p>${"Body sentence. ".repeat(60)}</p><img src=\"$brokenUrl\" alt=\"A photo\">",
            link = server.url("/story").toString(),
        )

        openReader()
        openActions()
        app.composeRule.onNodeWithText("5 Save offline").assertIsDisplayed()
        pressRow(5)

        app.composeRule.waitUntilExactlyOneExists(
            hasText("Saved offline · 1 image failed"),
            timeoutMillis = 10_000,
        )
        app.reader.awaitActionLabel("5 Save offline", timeoutMillis = 10_000)
        app.reader.awaitActionLabel("6 Retry missing images (1)", timeoutMillis = 10_000)
        app.composeRule.onNodeWithText("6 Retry missing images (1)").assertIsDisplayed()
        assertFalse("the article must remain retryable rather than complete", article().savedOffline)
        assertTrue("a failed image must not leave a file behind", pinnedFiles().isEmpty())

        recovered.set(true)
        app.composeRule.onNodeWithText("6 Retry missing images (1)").assertIsDisplayed()
        pressRow(6)

        app.composeRule.waitUntilExactlyOneExists(
            hasText("Images saved") or hasText("Saved offline · 1 image missing"),
            timeoutMillis = 10_000,
        )
        assertTrue(
            "retry must succeed; article=${article()}, files=${pinnedFiles().map { it.name }}, " +
                "requests=${server.requestCount}, status=${app.composeRule.onRoot().printToString()}",
            app.composeRule.onAllNodesWithText("Images saved").fetchSemanticsNodes().isNotEmpty(),
        )
        app.composeRule.onNodeWithText("Retry images", substring = true).assertDoesNotExist()
        assertEquals(
            "the recovered image should be on disk",
            listOf("recovered-bytes"),
            pinnedFiles().map { it.readText() },
        )
    }

    private fun pinnedRoot(): String =
        "${app.activity.filesDir}/pinned"

    private fun pinnedFiles(): List<File> =
        File(pinnedRoot(), ARTICLE_ID).listFiles().orEmpty().filter { it.isFile }

    private fun article(): ArticleEntity = runBlocking { repository.getArticle(ARTICLE_ID)!! }

    private fun seedArticle(html: String, link: String?) {
        runBlocking {
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = ARTICLE_TITLE,
                    author = null,
                    link = link,
                    publishedAt = clock.millis(),
                    feedHtml = html,
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = clock.millis(),
                    updatedAt = clock.millis(),
                ),
            )
        }
    }

    private fun articlePage(sentence: String): String = """
        <!doctype html>
        <html><body>
          <nav>Home About Subscribe</nav>
          <article>
            <h1>Headline</h1>
            <p>$sentence</p>
            <p>${"Supporting paragraph. ".repeat(20)}</p>
          </article>
          <footer>Copyright</footer>
        </body></html>
    """.trimIndent()

    private fun openReader(state: String = "Unread") {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("State: $state", substring = true),
            timeoutMillis = 5_000,
        )
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(
            hasText("State: $state", substring = true),
            timeoutMillis = 5_000,
        )
    }

    private fun pressRow(number: Int) {
        app.dispatchKey(KeyEvent.KEYCODE_0 + number)
        app.waitForIdle()
    }

    private fun openActions() {
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        app.reader.awaitActionLabel("1 Star")
    }

    private companion object {
        const val ARTICLE_ID = "pipeline-article"
        const val ARTICLE_TITLE = "Pipeline article"
        const val EXTRACTED_SENTENCE = "The full text that only the served page carried."
        const val FORCED_SENTENCE = "The text the user asked the app to go and get."
    }
}
