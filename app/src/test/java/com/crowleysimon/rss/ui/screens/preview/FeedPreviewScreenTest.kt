package com.crowleysimon.rss.ui.screens.preview

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import coil3.ImageLoader
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.R
import com.crowleysimon.rss.feed.FeedDiscovery
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.ui.screens.settings.SettingsViewModel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * FeedPreviewScreen is the decision point between a search result and a
 * subscription. These tests pin what the user reads (title, host, blurb) and
 * that the numbered rows actually subscribe or open the feed they name.
 */
@RunWith(RobolectricTestRunner::class)
class FeedPreviewScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixture = ScreenFixture()

    @After
    fun tearDown() {
        fixture.close()
    }

    private class StubFetcher(
        private val status: Int = 200,
        private val body: String? = "<rss/>",
    ) : FeedFetcher {
        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            FetchResult(status = status, body = body, etag = null, lastModified = null)
    }

    private class StubParser(private val feed: ParsedFeed) : FeedParser {
        override suspend fun parse(xml: String): ParsedFeed = feed
    }

    private fun feed(title: String = "Live Title", articles: Int = 2) = ParsedFeed(
        title = title,
        siteUrl = "https://example.com",
        description = "Live description",
        iconUrl = null,
        articles = List(articles) { index ->
            ParsedArticle(
                guid = "guid-$index",
                title = "Article $index",
                author = null,
                link = "https://example.com/$index",
                publishedAt = null,
                contentHtml = null,
                imageUrl = null,
            )
        },
    )

    private fun rowLabel(position: Int, @StringRes label: Int): String =
        numberedLabel(position, fixture.str(label))

    private fun show(
        args: FeedPreviewArgs,
        onSubscribed: () -> Unit = {},
        onOpenFeed: (String) -> Unit = {},
        fetcher: FeedFetcher = StubFetcher(),
        parser: FeedParser = StubParser(feed()),
    ) {
        // Grant the runtime permission so the subscribe row takes the plain
        // "added" path instead of opening the prompt from a render test.
        Shadows.shadowOf(fixture.context as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val viewModel = fixture.tracked(
            FeedPreviewViewModel(
                repository = fixture.repository,
                discovery = FeedDiscovery(fetcher, parser),
                refresher = FakeRefresher(),
            ),
        )
        val settingsViewModel = fixture.tracked(
            SettingsViewModel(
                settings = fixture.settings,
                repository = fixture.repository,
                imageLoader = ImageLoader.Builder(fixture.context).build(),
                scheduler = FakeRefreshScheduler(),
            ),
        )
        composeRule.setContent {
            RssTheme {
                FeedPreviewScreen(
                    args = args,
                    onSubscribed = onSubscribed,
                    onOpenFeed = onOpenFeed,
                    viewModel = viewModel,
                    settingsViewModel = settingsViewModel,
                )
            }
        }
    }

    @Test
    fun `shows title, host, description, and numbered subscribe website and share actions`() {
        show(
            FeedPreviewArgs(
                feedUrl = "https://example.com/rss",
                title = "Search Title",
                description = "Search description",
                website = "https://example.com",
                parsed = feed(),
            ),
        )

        composeRule.onNodeWithText(fixture.str(R.string.title_feed_preview)).assertIsDisplayed()
        composeRule.onNodeWithText("Search Title").assertIsDisplayed()
        composeRule.onNodeWithText("example.com").assertIsDisplayed()
        composeRule.onNodeWithText("Search description").assertIsDisplayed()
        composeRule.onNodeWithText(rowLabel(0, R.string.preview_subscribe)).assertIsDisplayed()
        composeRule.onNodeWithText(rowLabel(1, R.string.preview_open_website)).assertIsDisplayed()
        composeRule.onNodeWithText(rowLabel(2, R.string.preview_share_feed)).assertIsDisplayed()
    }

    @Test
    fun `an empty title falls back to the feed url instead of a blank heading`() {
        val feedUrl = "https://example.com/feed"
        show(FeedPreviewArgs(feedUrl = feedUrl, title = "", parsed = feed(title = "")))

        composeRule.onNodeWithText(feedUrl).assertIsDisplayed()
    }

    @Test
    fun `shows unreachable note when live discovery fails and keeps actions usable`() {
        show(
            args = FeedPreviewArgs(feedUrl = "https://broken.example/feed.xml"),
            fetcher = StubFetcher(status = 404, body = null),
        )

        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.preview_unreachable)),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText(fixture.str(R.string.preview_unreachable)).assertIsDisplayed()
        composeRule.onNodeWithText(rowLabel(0, R.string.preview_subscribe)).assertIsDisplayed()
    }

    @Test
    fun `shows Open feed instead of Subscribe when already subscribed and invokes onOpenFeed`() {
        val feedId = runBlocking { fixture.addFeed("Existing", feedUrl = "https://example.com/feed") }
        var opened: String? = null

        show(
            args = FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = feed()),
            onOpenFeed = { opened = it },
        )

        composeRule.waitUntilAtLeastOneExists(
            hasText(rowLabel(0, R.string.preview_open_feed)),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText(rowLabel(0, R.string.preview_subscribe)).assertDoesNotExist()
        composeRule.onNodeWithText(rowLabel(0, R.string.preview_open_feed)).performClick()
        composeRule.waitForIdle()

        assertEquals(feedId, opened)
    }

    @Test
    fun `clicking Subscribe adds feed and invokes onSubscribed`() {
        var subscribed = false

        show(
            args = FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = feed()),
            onSubscribed = { subscribed = true },
        )
        composeRule.onNodeWithText(rowLabel(0, R.string.preview_subscribe)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { subscribed }

        val feeds = runBlocking { fixture.repository.observeFeeds().first { it.isNotEmpty() } }
        assertTrue(subscribed)
        assertEquals(1, feeds.size)
        assertEquals("https://example.com/feed", feeds.single().feedUrl)
        assertEquals("Live Title", feeds.single().title)
    }

    @Test
    fun feedTitleAndDescriptionEllipsizeInsteadOfClipping() {
        val longTitle = "Adafruit Industries – Makers, hackers, artists, designers and engineers!"
        val longDescription = "A very long feed description that should be ellipsized instead of clipping mid-glyph on narrow screens"
        show(
            FeedPreviewArgs(
                feedUrl = "https://example.com/rss",
                title = longTitle,
                description = longDescription,
                website = "https://example.com",
                parsed = feed(title = longTitle),
            ),
        )

        composeRule.waitUntilAtLeastOneExists(hasText(longTitle), timeoutMillis = 5_000)
        assertEllipsized(composeRule.onNodeWithText(longTitle))
        assertEllipsized(composeRule.onNodeWithText(longDescription))
    }

    private fun assertEllipsized(node: SemanticsNodeInteraction) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(TextOverflow.Ellipsis, results.first().layoutInput.overflow)
    }
}
