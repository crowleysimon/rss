package com.crowleysimon.rss.ui.screens.addfeed

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.crowleysimon.rss.R
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.network.HttpFeedFetcher
import com.crowleysimon.rss.testing.FakeFeedFetcher
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.theme.RssTheme
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The Add feed screen is a search-or-URL entry point: the field only searches on
 * an explicit submit, results carry a Subscribed marker for feeds already in the
 * library, and a URL that resolves to a feed opens the preview instead of a
 * result list.
 */
@RunWith(RobolectricTestRunner::class)
class AddFeedScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = addFeedScreenRobot(fixture)

    private var server: MockWebServer? = null

    /** Holds discovery open until the test releases it, so progress can be observed. */


    @After
    fun tearDown() {
        fixture.close()
        server?.shutdown()
    }



    @Test
    fun `shows the search-or-url label and the down and call hints`() {
        robot.show()
        robot.focusTheUrlField()

        robot.text(fixture.str(R.string.common_add_feed)).requireDisplayed()
        robot.text(fixture.str(R.string.addfeed_search_or_url_label)).requireDisplayed()
        robot.text(fixture.str(R.string.addfeed_hint_search)).requireDisplayed()
        robot.text(fixture.str(R.string.common_import_opml)).requireDisplayed()
    }

    @Test
    fun `typing a url puts it in the field without searching`() {
        val client = FakeFeedSearchClient()
        robot.show(searchClient = client)

        robot.select(editableMatcher()).enterText("https://typed.example/feed.xml")

        robot.text("https://typed.example/feed.xml").requireDisplayed()
        // The client must not see a query until the user submits.
        assertTrue(client.queries.isEmpty())
    }

    @Test
    fun `submitting keywords renders results with their website and reader count`() {
        val client = FakeFeedSearchClient().apply {
            results = listOf(
                FeedSearchResult(
                    feedUrl = "https://theverge.example/rss",
                    title = "The Verge",
                    description = null,
                    website = "https://theverge.example",
                    iconUrl = null,
                    subscribers = 1_400_000,
                ),
            )
        }
        robot.show(searchClient = client)
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("verge")

        robot.select(editableMatcher()).submitIme()

        robot.awaitAny(textMatcher("The Verge", substring = true), timeoutMillis = 5_000)
        robot.text("The Verge", substring = true).requireDisplayed()
        val readers = fixture.str(R.string.addfeed_readers, "1.4M")
        robot.text(
            fixture.str(R.string.addfeed_subtitle_pair, "theverge.example", readers),
        ).requireDisplayed()
        assertEquals(listOf("verge"), client.queries)
    }

    @Test
    fun `a subscribed result shows the marker and opens the existing feed`() {
        val existing = runBlocking {
            fixture.addFeed("Already", "https://already.example/feed")
        }
        val client = FakeFeedSearchClient().apply {
            results = listOf(
                FeedSearchResult(
                    feedUrl = "https://already.example/feed/",
                    title = "Already",
                    description = null,
                    website = "https://already.example",
                    iconUrl = null,
                    subscribers = null,
                ),
            )
        }
        var openedFeed: String? = null
        robot.show(searchClient = client, onOpenFeed = { openedFeed = it })
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("already")
        robot.submitFromTheField()

        robot.await(textMatcher("Subscribed"), timeoutMillis = 5_000)
        robot.text("Subscribed").click()

        robot.waitUntil(timeoutMillis = 5_000) { openedFeed != null }
        assertEquals(existing, openedFeed)
    }

    @Test
    fun `confirming an unsubscribed result opens the preview with its metadata`() {
        val client = FakeFeedSearchClient().apply {
            results = listOf(
                FeedSearchResult(
                    feedUrl = "https://theverge.example/rss",
                    title = "The Verge",
                    description = "Tech news",
                    website = "https://theverge.example",
                    iconUrl = "https://theverge.example/icon.png",
                    subscribers = 4200,
                ),
            )
        }
        var opened: FeedPreviewArgs? = null
        robot.show(searchClient = client, onOpenPreview = { opened = it })
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("verge")
        robot.submitFromTheField()

        robot.awaitAny(textMatcher("The Verge", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.waitUntil(timeoutMillis = 5_000) { opened != null }
        val args = requireNotNull(opened)
        assertEquals("https://theverge.example/rss", args.feedUrl)
        assertEquals("The Verge", args.title)
        assertEquals("Tech news", args.description)
        assertEquals("https://theverge.example", args.website)
        assertEquals("https://theverge.example/icon.png", args.iconUrl)
        assertEquals(4200, args.subscribers)
    }

    @Test
    fun `a direct url submission opens the preview with the discovered feed`() {
        val stub = MockWebServer().apply { start() }
        server = stub
        stub.enqueue(MockResponse().setResponseCode(200).setBody(RSS))
        val client = FakeFeedSearchClient()
        var opened: FeedPreviewArgs? = null
        robot.show(
            fetcher = HttpFeedFetcher(OkHttpClient()),
            searchClient = client,
            onOpenPreview = { opened = it },
        )
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText(stub.url("/feed.xml").toString())

        robot.select(editableMatcher()).submitIme()

        robot.waitUntil(timeoutMillis = 10_000) { opened != null }
        val args = requireNotNull(opened)
        assertEquals(stub.url("/feed.xml").toString(), args.feedUrl)
        assertEquals(PREVIEW_TITLE, args.title)
        assertEquals(PREVIEW_DESCRIPTION, args.description)
        assertNotNull(args.parsed)
        assertTrue(client.queries.isEmpty())

        // The resolved URL must not leave the no-results state behind it.
        robot.idle()
        robot.text(
            fixture.str(R.string.addfeed_no_results, stub.url("/feed.xml").toString()),
        ).refutePresent()
    }

    @Test
    fun `url discovery shows its status line instead of a second progress message`() {
        val fetcher = AddFeedScreenRobot.GatedFetcher(RSS)
        var opened: FeedPreviewArgs? = null
        robot.show(fetcher = fetcher, onOpenPreview = { opened = it })
        robot.focusTheUrlField()
        val url = "https://progress.example/feed.xml"
        robot.select(editableMatcher()).enterText(url)

        robot.select(editableMatcher()).submitIme()

        robot.waitUntil(timeoutMillis = 5_000) { fetcher.started.isCompleted }
        // The status line owns the progress copy during URL discovery; the empty
        // state must not say "Searching…" (or claim there are no results) too.
        robot.text(fixture.str(R.string.status_fetching)).requireDisplayed()
        robot.text(fixture.str(R.string.addfeed_searching)).refutePresent()
        robot.text(fixture.str(R.string.addfeed_no_results, url)).refutePresent()

        fetcher.release.complete(Unit)
        robot.waitUntil(timeoutMillis = 5_000) { opened != null }
    }

    @Test
    fun `a search failure shows the retry row and retries with OK`() {
        val client = FakeFeedSearchClient().apply { error = IOException("offline") }
        robot.show(searchClient = client)
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("news")
        robot.select(editableMatcher()).submitIme()

        robot.await(textMatcher(fixture.str(R.string.addfeed_search_unavailable), substring = true), timeoutMillis = 5_000)

        client.error = null
        client.results = listOf(
            FeedSearchResult(
                feedUrl = "https://news.example/feed",
                title = "Recovered",
                description = null,
                website = null,
                iconUrl = null,
                subscribers = null,
            ),
        )
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitAny(textMatcher("Recovered", substring = true), timeoutMillis = 5_000)
        robot.text("Recovered", substring = true).requireDisplayed()
    }

    @Test
    fun `a submitted search with no matches shows the empty state`() {
        robot.show()
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("nothing")
        robot.select(editableMatcher()).submitIme()

        robot.await(textMatcher(fixture.str(R.string.addfeed_no_results, "nothing")), timeoutMillis = 5_000)
    }

    @Test
    fun `down from an empty field leaves the field and focuses the results area`() {
        robot.show()
        robot.focusTheUrlField()

        robot.root().keyEvents { pressKey(Key.DirectionDown) }

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(robot.focusedNodes.and(robot.resultsBox)).fetch().isNotEmpty() &&
                robot.all(robot.focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
    }

    @Test
    fun okAndImeSearchFromTheQueryFieldSubmitAndHandFocusToTheResultsList() {
        val client = FakeFeedSearchClient().apply {
            results = listOf(
                FeedSearchResult(
                    feedUrl = "https://focus.example/feed",
                    title = "Focusable",
                    description = null,
                    website = null,
                    iconUrl = null,
                    subscribers = null,
                ),
            )
        }
        robot.show(searchClient = client)
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("focus")

        robot.select(editableMatcher()).submitIme()

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(robot.focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
        robot.select(editableMatcher()).requireUnfocused()
        robot.awaitAny(textMatcher("Focusable", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("focus"), client.queries)

        // Pressing OK on an already-submitted draft hands focus to the results
        // without firing a duplicate network search.
        robot.focusTheUrlField()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(robot.focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
        robot.select(editableMatcher()).requireUnfocused()
        robot.idle()
        assertEquals(listOf("focus"), client.queries)

        // Changing the draft and pressing OK submits the new query and hands focus to results.
        robot.focusTheUrlField()
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText("kotlin")
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(robot.focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
        robot.select(editableMatcher()).requireUnfocused()
        robot.waitUntil(timeoutMillis = 5_000) { client.queries.size == 2 }
        assertEquals(listOf("focus", "kotlin"), client.queries)

        // Pressing IME Search on the already-submitted draft also skips a duplicate search.
        robot.focusTheUrlField()
        robot.select(editableMatcher()).submitIme()

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(robot.focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
        robot.select(editableMatcher()).requireUnfocused()
        robot.idle()
        assertEquals(listOf("focus", "kotlin"), client.queries)
    }

    @Test
    fun `up from the results returns to the field and down returns to the results`() {
        val client = FakeFeedSearchClient().apply {
            results = listOf(
                FeedSearchResult(
                    feedUrl = "https://focus.example/feed",
                    title = "Focusable",
                    description = null,
                    website = null,
                    iconUrl = null,
                    subscribers = null,
                ),
            )
        }
        robot.show(searchClient = client)
        robot.focusTheUrlField()
        robot.select(editableMatcher()).enterText("focus")
        robot.submitFromTheField()
        robot.awaitFocused(robot.listBoxContaining("Focusable"))

        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.awaitFocused(editableMatcher())

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.awaitFocused(robot.listBoxContaining("Focusable"))
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheUrlField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        robot.show()
        // Clearing focuses the field, which starts empty on this screen.
        robot.select(editableMatcher()).clear()

        // Feed URLs carry digits; a T9 IME remaps them to letters unless the
        // field consumes each number key and types the literal character.
        robot.pressDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        robot.select(editableMatcher()).clear()
        robot.holdDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")
    }

    @Test
    fun `call starts the opml import path from the search field`() {
        robot.show()
        robot.focusTheUrlField()

        robot.runOnUiThread { fixture.controller.handleKey(HardwareKey.Call) }

        val shadow = Shadows.shadowOf(robot.host)
        robot.waitUntil(timeoutMillis = 5_000) {
            shadow.peekNextStartedActivityForResult() != null
        }
        val intent = shadow.peekNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        val mimeTypes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toSet().orEmpty()
        assertTrue(
            "the picker must accept standard OPML/XML MIME types",
            mimeTypes.containsAll(listOf("text/xml", "application/xml", "text/x-opml", "*/*")),
        )
    }

    @Test
    fun `add feed keeps the app-wide hardware shortcuts enabled`() {
        robot.show()
        robot.idle()

        assertTrue(fixture.controller.hardwareShortcutsEnabled)
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun promptIsTheFieldPlaceholderAndLeavesOnceTextIsTyped() {
        robot.show()
        robot.focusTheUrlField()

        val prompt = fixture.str(R.string.addfeed_search_or_url_label)
        // Empty field: the prompt is the placeholder inside the field.
        robot.text(prompt).requireDisplayed()

        // The field owns the row's content width (200dp minus the FocusableRow
        // padding) instead of sharing it with a static label.
        val field = robot.select(editableMatcher()).boundsInRoot()
        assertTrue("URL field was only ${field.width} wide", field.width > 140.dp)

        robot.select(editableMatcher()).enterText("https://xkcd.com/rss.xml")

        // Typing replaces the prompt; it is not a permanent prefix beside the value.
        robot.text(prompt).refutePresent()
        robot.text("https://xkcd.com/rss.xml").requireDisplayed()
    }

    private companion object {
        const val PREVIEW_TITLE = "Preview Feed"
        const val PREVIEW_DESCRIPTION = "A short description"
        val RSS = """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>$PREVIEW_TITLE</title>
                <link>https://preview.example</link>
                <description>$PREVIEW_DESCRIPTION</description>
              </channel>
            </rss>
        """.trimIndent()
    }
}
