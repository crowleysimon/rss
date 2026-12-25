package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.File
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The reader's two *network* features — full-text extraction and offline images — driven
 * through the real graph with a [MockWebServer] at the network boundary.
 *
 * `ReaderViewModelTest` covers both with a fake extractor and a fake image store, which is
 * the right unit for "does the ViewModel ask". Neither answers what the user gets: does a
 * real HTML page come back through the real readability scorer into Room and onto the
 * screen, do the images actually arrive on disk, and does a broken one produce a retry the
 * user can act on and clear?
 *
 * [com.crowleysimon.rss.reader.FullTextExtractor] and
 * [com.crowleysimon.rss.reader.PinnedImageStore] are concrete `@Singleton`s the graph
 * constructs itself, so nothing here is swapped out: the fetches in this file are the
 * production ones and the files written are the production ones.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderTextPipelineFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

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
        // A short feed body is the app's signal that the feed only carried a teaser, which
        // is what makes the reader go and fetch the article's own page.
        seedArticle(html = "<p>Teaser only.</p>", link = server.url("/story").toString())
        server.enqueue(MockResponse().setBody(articlePage(EXTRACTED_SENTENCE)))

        openReader()

        // The saved text is the served page's, not the feed's: that is the whole feature.
        robot.await(textMatcher(EXTRACTED_SENTENCE, substring = true), timeoutMillis = 10_000)
        robot.text("Teaser only.").refutePresent()
        val stored = article().extractedText
        assertNotNull("the extraction should be persisted, not just shown", stored)
        assertTrue(
            "Room should hold the extracted text, was $stored",
            stored!!.contains(EXTRACTED_SENTENCE),
        )
    }

    @Test
    fun aFeedBodyMadeOfLinkMetadataIsAutoReplacedByTheArticlesRealText() {
        // Hacker News link posts carry no prose: just the article URL, the comments URL and
        // a couple of counts. Long URLs push the raw HTML well past the old 500-character
        // threshold even though there is nothing worth reading in it.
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

        // The extractor was asked even though the feed body was long, because its visible
        // text is only link labels and counts. The real article replaces it on screen.
        robot.await(textMatcher(EXTRACTED_SENTENCE, substring = true), timeoutMillis = 10_000)
        robot.text("Points: 48").refutePresent()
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
        robot.await(textMatcher("Feed body sentence.", substring = true), timeoutMillis = 5_000)
        // Real prose is worth reading as-is, so opening it must not silently fetch the page.
        assertNull("no extraction should have been requested", server.takeRequest(2, TimeUnit.SECONDS))
        assertNull("nothing should have been extracted", article().extractedText)
    }

    @Test
    fun theExtractFullTextRowFetchesThePageForAnArticleThatDidNotAutoExtract() {
        // A long feed body is *not* auto-extracted: the app trusts it, and the user has to
        // ask. That is the row's whole reason to exist.
        val long = "<p>${"Feed body sentence. ".repeat(40)}</p>"
        assertTrue("the body must be long enough not to auto-extract", long.length >= 500)
        seedArticle(html = long, link = server.url("/story").toString())
        assertNull("nothing should be extracted before the user asks", article().extractedText)

        openReader()
        // The reader is showing the feed's own text, which is the state the row is offered from.
        robot.await(textMatcher("Feed body sentence.", substring = true), timeoutMillis = 5_000)

        server.enqueue(MockResponse().setBody(articlePage(FORCED_SENTENCE)))
        openActions()
        // The rows are star, share, browser, mark unread, offline, links, extract, so
        // extract is the seventh. The Links row is present but disabled: the feed body
        // carried no anchors, and a disabled row still takes a number.
        robot.text("7 Extract full text").requireDisplayed()
        pressRow(7)

        // "Extracting…" is transient — the real fetch can finish before the frame lands —
        // so the proof that the row fired is what it produced, below.
        goBack()

        robot.await(textMatcher(FORCED_SENTENCE, substring = true), timeoutMillis = 10_000)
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
        // The reader still shows what the feed gave it: a failed fetch is not a blank screen.
        robot.await(textMatcher("Teaser only."), timeoutMillis = 10_000)

        // The first visit's request has to have been *made* before anything is counted. The
        // reader shows the feed's own text the moment the article is rendered and the fetch
        // goes out on another thread, so a count taken straight after that read 0 whenever
        // the machine was busy -- and then the first visit's own request arrived later and
        // was counted as the second visit's. Waiting for the request the 404 answers is what
        // makes the comparison below mean "not retried" rather than "not yet".
        robot.waitUntil(timeoutMillis = 10_000) { server.requestCount == 1 }
        assertNull("a failed extraction must not be written to Room", article().extractedText)

        // Reopening the article must not refetch: the attempt is remembered, so a broken
        // link does not turn every visit into another request. The article is read now, so
        // the revisit has to be under the All filter or there is no row to open.
        goBack()
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        openAllFilter()
        openReader(state = "All")
        robot.await(textMatcher("Teaser only."), timeoutMillis = 5_000)
        // The decision not to retry is made while the article is rendered, and the reader is
        // showing it, so nothing is left in flight to be counted late.
        robot.idle()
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
        // More than one response: the reader's own image composable may fetch the URL too,
        // and MockWebServer holds an unanswered request open rather than failing it.
        repeat(3) { server.enqueue(MockResponse().setBody("image-bytes")) }
        seedArticle(
            // Long enough not to auto-extract, so the images in the feed body are the
            // ones the reader is working with.
            html = "<p>${"Body sentence. ".repeat(60)}</p><img src=\"$imageUrl\" alt=\"A photo\">",
            link = server.url("/story").toString(),
        )

        openReader()
        openActions()
        // star, share, browser, mark unread, then offline.
        robot.text("5 Save offline").requireDisplayed()
        pressRow(5)

        robot.await(textMatcher("5 Remove offline"), timeoutMillis = 10_000)
        assertTrue("the flag should be persisted", article().savedOffline)
        assertTrue(
            "the image should have been fetched over HTTP, saw ${server.requestCount} requests",
            server.requestCount >= 1,
        )
        // The real store wrote a real file, and it is the one the reader will load from.
        val pinned = File(pinnedRoot(), ARTICLE_ID).listFiles().orEmpty()
        assertEquals("one file per image, got ${pinned.map { it.name }}", 1, pinned.size)
        assertEquals("image-bytes", pinned.single().readText())
        // With every image on disk there is nothing to retry, so the row is not offered.
        robot.text("Retry images", substring = true).refutePresent()

        // Removing the offline copy takes the file with it, which is the point of the row.
        robot.text("5 Remove offline").requireDisplayed()
        pressRow(5)
        robot.await(textMatcher("5 Save offline"), timeoutMillis = 10_000)
        assertFalse("the flag should be cleared", article().savedOffline)
        assertTrue(
            "the pinned file should be gone, was ${pinned.single()}",
            !pinned.single().exists(),
        )
    }

    @Test
    fun aBrokenImageOffersARetryRowAndRetryingAfterRecoveryClearsIt() {
        val brokenUrl = server.url("/broken.png").toString()
        // Two failures queued, not one: the reader's own image composable may also ask for
        // the URL, and MockWebServer answers whoever gets there first.
        repeat(2) { server.enqueue(MockResponse().setResponseCode(500)) }
        seedArticle(
            html = "<p>${"Body sentence. ".repeat(60)}</p><img src=\"$brokenUrl\" alt=\"A photo\">",
            link = server.url("/story").toString(),
        )

        openReader()
        openActions()
        robot.text("5 Save offline").requireDisplayed()
        pressRow(5)

        // The user is told how many images failed, and offered a way to try again.
        // The count is a plural resource, so one failed image reads "1 image failed"
        // rather than the interpolated "1 images" the literal used to produce.
        // Exercise the number shortcut only after the initial save has finished and
        // the retry action has been composed from the persisted partial state.
        robot.await(textMatcher("Saved offline · 1 image failed"), timeoutMillis = 10_000)
        robot.await(textMatcher("5 Save offline"), timeoutMillis = 10_000)
        robot.await(textMatcher("6 Retry missing images (1)"), timeoutMillis = 10_000)
        robot.text("6 Retry missing images (1)").requireDisplayed()
        assertFalse("the article must remain retryable rather than complete", article().savedOffline)
        assertTrue("a failed image must not leave a file behind", pinnedFiles().isEmpty())

        // The server recovers; the retry fetches only the missing image. The retry is
        // addressed by number rather than by cursor position, because inserting the row
        // moved the cursor and a positional press could land on the wrong action.
        repeat(2) { server.enqueue(MockResponse().setBody("recovered-bytes")) }
        robot.text("6 Retry missing images (1)").requireDisplayed()
        pressRow(6)

        robot.await(textMatcher("Images saved") or textMatcher("Saved offline · 1 image missing"), timeoutMillis = 10_000)
        assertTrue(
            "retry must succeed; article=${article()}, files=${pinnedFiles().map { it.name }}, " +
                "requests=${server.requestCount}, status=${robot.root().debugDescription()}",
            robot.texts("Images saved").fetch().isNotEmpty(),
        )
        // The row is gone because there is nothing left to retry: that is the only way the
        // user learns the retry worked.
        robot.text("Retry images", substring = true).refutePresent()
        assertEquals(
            "the recovered image should be on disk",
            listOf("recovered-bytes"),
            pinnedFiles().map { it.readText() },
        )
    }

    // ---------------------------------------------------------------- helpers

    private fun pinnedRoot(): String =
        "${robot.host.filesDir}/pinned"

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

    /**
     * A page long enough for the readability scorer to pick a container out of it, which
     * is what the production extractor requires before it will use one.
     */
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
        // The filter bar holds focus on arrival, so the first Down enters the list and OK
        // opens the only row.
        robot.await(textMatcher("State: $state", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("State: $state", substring = true), timeoutMillis = 5_000)
    }

    /** The filter bar holds focus on arrival, so one OK steps Unread -> All. */
    private fun openAllFilter() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
    }

    /** Runs a numbered action row the way a keypad user does. */
    private fun pressRow(number: Int) {
        robot.runOnUiThread {
            robot.host.dispatchKey(KeyEvent.KEYCODE_0 + number)
        }
        robot.idle()
    }

    private fun openActions() {
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)
    }

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        const val ARTICLE_ID = "pipeline-article"
        const val ARTICLE_TITLE = "Pipeline article"
        const val EXTRACTED_SENTENCE = "The full text that only the served page carried."
        const val FORCED_SENTENCE = "The text the user asked the app to go and get."
    }
}
