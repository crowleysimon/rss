package com.crowleysimon.rss.ui.screens.addfeed

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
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

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixture = ScreenFixture()
    private var server: MockWebServer? = null

    /** Holds discovery open until the test releases it, so progress can be observed. */
    private class GatedFetcher(private val body: String) : FeedFetcher {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult {
            started.complete(Unit)
            release.await()
            return FetchResult(status = 200, body = body, etag = null, lastModified = null)
        }
    }

    @After
    fun tearDown() {
        fixture.close()
        server?.shutdown()
    }

    private fun show(
        fetcher: FeedFetcher = FakeFeedFetcher(),
        parser: FeedParser = RssParserFeedParser(),
        searchClient: FakeFeedSearchClient = FakeFeedSearchClient(),
        onOpenPreview: (FeedPreviewArgs) -> Unit = {},
        onOpenFeed: (String) -> Unit = {},
        onClose: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            AddFeedViewModel(
                repository = fixture.repository,
                discovery = com.crowleysimon.rss.feed.FeedDiscovery(fetcher, parser),
                searchClient = searchClient,
                importer = OpmlImporter(fixture.repository),
            ),
        )
        composeRule.setContent {
            RssTheme {
                AddFeedScreen(
                    controller = fixture.controller,
                    onOpenPreview = onOpenPreview,
                    onOpenFeed = onOpenFeed,
                    onClose = onClose,
                    viewModel = viewModel,
                )
            }
        }
    }

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    /** The list box: focusable, no own text, not clickable, containing [label]. */
    private fun listBoxContaining(label: String) =
        SemanticsMatcher("focusable list") { node ->
            node.config.contains(SemanticsActions.RequestFocus) &&
                !node.config.contains(SemanticsProperties.Text) &&
                !node.config.contains(SemanticsActions.OnClick)
        }.and(hasAnyDescendant(hasText(label, substring = true)))

    /** The results list container: focusable and not the text field. */
    private val resultsBox = SemanticsMatcher("focusable results box") { node ->
        node.config.contains(SemanticsActions.RequestFocus) &&
            !node.config.contains(SemanticsProperties.Text) &&
            !node.config.contains(SemanticsActions.OnClick) &&
            !node.config.contains(SemanticsActions.SetText)
    }

    private fun awaitFocused(matcher: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(matcher)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    private fun focusTheUrlField() {
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
    }

    private fun submitFromTheField() {
        focusTheUrlField()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
    }

    @Test
    fun `shows the search-or-url label and the down and call hints`() {
        show()
        focusTheUrlField()

        composeRule.onNodeWithText(fixture.str(R.string.common_add_feed)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.addfeed_search_or_url_label)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.addfeed_hint_search)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.common_import_opml)).assertIsDisplayed()
    }

    @Test
    fun `typing a url puts it in the field without searching`() {
        val client = FakeFeedSearchClient()
        show(searchClient = client)

        composeRule.onNode(hasSetTextAction()).performTextInput("https://typed.example/feed.xml")

        composeRule.onNodeWithText("https://typed.example/feed.xml").assertIsDisplayed()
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
        show(searchClient = client)
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("verge")

        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntilAtLeastOneExists(hasText("The Verge", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("The Verge", substring = true).assertIsDisplayed()
        val readers = fixture.str(R.string.addfeed_readers, "1.4M")
        composeRule.onNodeWithText(
            fixture.str(R.string.addfeed_subtitle_pair, "theverge.example", readers),
        ).assertIsDisplayed()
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
        show(searchClient = client, onOpenFeed = { openedFeed = it })
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("already")
        submitFromTheField()

        composeRule.waitUntilExactlyOneExists(hasText("Subscribed"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Subscribed").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { openedFeed != null }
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
        show(searchClient = client, onOpenPreview = { opened = it })
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("verge")
        submitFromTheField()

        composeRule.waitUntilAtLeastOneExists(hasText("The Verge", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntil(timeoutMillis = 5_000) { opened != null }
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
        show(
            fetcher = HttpFeedFetcher(OkHttpClient()),
            searchClient = client,
            onOpenPreview = { opened = it },
        )
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput(stub.url("/feed.xml").toString())

        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntil(timeoutMillis = 10_000) { opened != null }
        val args = requireNotNull(opened)
        assertEquals(stub.url("/feed.xml").toString(), args.feedUrl)
        assertEquals(PREVIEW_TITLE, args.title)
        assertEquals(PREVIEW_DESCRIPTION, args.description)
        assertNotNull(args.parsed)
        assertTrue(client.queries.isEmpty())

        // The resolved URL must not leave the no-results state behind it.
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            fixture.str(R.string.addfeed_no_results, stub.url("/feed.xml").toString()),
        ).assertDoesNotExist()
    }

    @Test
    fun `url discovery shows its status line instead of a second progress message`() {
        val fetcher = GatedFetcher(RSS)
        var opened: FeedPreviewArgs? = null
        show(fetcher = fetcher, onOpenPreview = { opened = it })
        focusTheUrlField()
        val url = "https://progress.example/feed.xml"
        composeRule.onNode(hasSetTextAction()).performTextInput(url)

        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntil(timeoutMillis = 5_000) { fetcher.started.isCompleted }
        // The status line owns the progress copy during URL discovery; the empty
        // state must not say "Searching…" (or claim there are no results) too.
        composeRule.onNodeWithText(fixture.str(R.string.status_fetching)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.addfeed_searching)).assertDoesNotExist()
        composeRule.onNodeWithText(fixture.str(R.string.addfeed_no_results, url)).assertDoesNotExist()

        fetcher.release.complete(Unit)
        composeRule.waitUntil(timeoutMillis = 5_000) { opened != null }
    }

    @Test
    fun `a search failure shows the retry row and retries with OK`() {
        val client = FakeFeedSearchClient().apply { error = IOException("offline") }
        show(searchClient = client)
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("news")
        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntilExactlyOneExists(
            hasText(fixture.str(R.string.addfeed_search_unavailable), substring = true),
            timeoutMillis = 5_000,
        )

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
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilAtLeastOneExists(hasText("Recovered", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Recovered", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a submitted search with no matches shows the empty state`() {
        show()
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("nothing")
        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntilExactlyOneExists(
            hasText(fixture.str(R.string.addfeed_no_results, "nothing")),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun `down from an empty field leaves the field and focuses the results area`() {
        show()
        focusTheUrlField()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(resultsBox)).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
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
        show(searchClient = client)
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("focus")

        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        composeRule.waitUntilAtLeastOneExists(hasText("Focusable", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("focus"), client.queries)

        // Pressing OK on an already-submitted draft hands focus to the results
        // without firing a duplicate network search.
        focusTheUrlField()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        composeRule.waitForIdle()
        assertEquals(listOf("focus"), client.queries)

        // Changing the draft and pressing OK submits the new query and hands focus to results.
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput("kotlin")
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        composeRule.waitUntil(timeoutMillis = 5_000) { client.queries.size == 2 }
        assertEquals(listOf("focus", "kotlin"), client.queries)

        // Pressing IME Search on the already-submitted draft also skips a duplicate search.
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        composeRule.waitForIdle()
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
        show(searchClient = client)
        focusTheUrlField()
        composeRule.onNode(hasSetTextAction()).performTextInput("focus")
        submitFromTheField()
        awaitFocused(listBoxContaining("Focusable"))

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        awaitFocused(hasSetTextAction())

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(listBoxContaining("Focusable"))
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheUrlField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        show()
        // Clearing focuses the field, which starts empty on this screen.
        composeRule.onNode(hasSetTextAction()).performTextClearance()

        // Feed URLs carry digits; a T9 IME remaps them to letters unless the
        // field consumes each number key and types the literal character.
        composeRule.pressDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.holdDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")
    }

    @Test
    fun `call starts the opml import path from the search field`() {
        show()
        focusTheUrlField()

        composeRule.runOnUiThread { fixture.controller.handleKey(HardwareKey.Call) }

        val shadow = Shadows.shadowOf(composeRule.activity)
        composeRule.waitUntil(timeoutMillis = 5_000) {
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
        show()
        composeRule.waitForIdle()

        assertTrue(fixture.controller.hardwareShortcutsEnabled)
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun promptIsTheFieldPlaceholderAndLeavesOnceTextIsTyped() {
        show()
        focusTheUrlField()

        val prompt = fixture.str(R.string.addfeed_search_or_url_label)
        // Empty field: the prompt is the placeholder inside the field.
        composeRule.onNodeWithText(prompt).assertIsDisplayed()

        // The field owns the row's content width (200dp minus the FocusableRow
        // padding) instead of sharing it with a static label.
        val field = composeRule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        assertTrue("URL field was only ${field.width} wide", field.width > 140.dp)

        composeRule.onNode(hasSetTextAction()).performTextInput("https://xkcd.com/rss.xml")

        // Typing replaces the prompt; it is not a permanent prefix beside the value.
        composeRule.onNodeWithText(prompt).assertDoesNotExist()
        composeRule.onNodeWithText("https://xkcd.com/rss.xml").assertIsDisplayed()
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
