package com.crowleysimon.rss.ui.screens.preview

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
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
import com.crowleysimon.rss.testing.robots.*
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

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = feedPreviewScreenRobot(fixture)


    @After
    fun tearDown() {
        fixture.close()
    }







    private fun rowLabel(position: Int, @StringRes label: Int): String =
        numberedLabel(position, fixture.str(label))



    @Test
    fun `shows title, host, description, and numbered subscribe website and share actions`() {
        robot.show(
            FeedPreviewArgs(
                feedUrl = "https://example.com/rss",
                title = "Search Title",
                description = "Search description",
                website = "https://example.com",
                parsed = robot.feed(),
            ),
        )

        robot.text(fixture.str(R.string.title_feed_preview)).requireDisplayed()
        robot.text("Search Title").requireDisplayed()
        robot.text("example.com").requireDisplayed()
        robot.text("Search description").requireDisplayed()
        robot.text(rowLabel(0, R.string.preview_subscribe)).requireDisplayed()
        robot.text(rowLabel(1, R.string.preview_open_website)).requireDisplayed()
        robot.text(rowLabel(2, R.string.preview_share_feed)).requireDisplayed()
    }

    @Test
    fun `an empty title falls back to the feed url instead of a blank heading`() {
        val feedUrl = "https://example.com/feed"
        robot.show(FeedPreviewArgs(feedUrl = feedUrl, title = "", parsed = robot.feed(title = "")))

        robot.text(feedUrl).requireDisplayed()
    }

    @Test
    fun `shows unreachable note when live discovery fails and keeps actions usable`() {
        robot.show(
            args = FeedPreviewArgs(feedUrl = "https://broken.example/feed.xml"),
            fetcher = FeedPreviewScreenRobot.StubFetcher(status = 404, body = null),
        )

        robot.awaitAny(textMatcher(fixture.str(R.string.preview_unreachable)), timeoutMillis = 5_000)
        robot.text(fixture.str(R.string.preview_unreachable)).requireDisplayed()
        robot.text(rowLabel(0, R.string.preview_subscribe)).requireDisplayed()
    }

    @Test
    fun `shows Open feed instead of Subscribe when already subscribed and invokes onOpenFeed`() {
        val feedId = runBlocking { fixture.addFeed("Existing", feedUrl = "https://example.com/feed") }
        var opened: String? = null

        robot.show(
            args = FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = robot.feed()),
            onOpenFeed = { opened = it },
        )

        robot.awaitAny(textMatcher(rowLabel(0, R.string.preview_open_feed)), timeoutMillis = 5_000)
        robot.text(rowLabel(0, R.string.preview_subscribe)).refutePresent()
        robot.text(rowLabel(0, R.string.preview_open_feed)).click()
        robot.idle()

        assertEquals(feedId, opened)
    }

    @Test
    fun `clicking Subscribe adds feed and invokes onSubscribed`() {
        var subscribed = false

        robot.show(
            args = FeedPreviewArgs(feedUrl = "https://example.com/feed", parsed = robot.feed()),
            onSubscribed = { subscribed = true },
        )
        robot.text(rowLabel(0, R.string.preview_subscribe)).click()
        robot.waitUntil(timeoutMillis = 5_000) { subscribed }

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
        robot.show(
            FeedPreviewArgs(
                feedUrl = "https://example.com/rss",
                title = longTitle,
                description = longDescription,
                website = "https://example.com",
                parsed = robot.feed(title = longTitle),
            ),
        )

        robot.awaitAny(textMatcher(longTitle), timeoutMillis = 5_000)
        robot.text(longTitle).assertEllipsized()
        robot.text(longDescription).assertEllipsized()
    }


}
