package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The family chrome contracts on the real screens: the IME gate on Search (SR-6/CT-15),
 * the OPML document-picker launch from Add feed's Call key and hint (AF-6), and the §1
 * height contract that every screen's hint bar sits at the root bottom (CT-8).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ChromeContractFlowTest {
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

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://chrome.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = repository.addFolder(FOLDER),
            )
            val now = clock.millis()
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = ARTICLE_TITLE,
                    author = null,
                    link = null,
                    publishedAt = now,
                    feedHtml = "<p>Body.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    @Test
    fun callIsConsumedWhileTheSearchFieldHasFocusSoTheDialerCannotOpen() {
        openSearch()
        app.search.awaitFieldFocused()
        app.search.typeQuery("Chrome")

        assertTrue(
            "Call must be consumed while the Search field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
        val shadow = Shadows.shadowOf(app.activity)
        assertFalse(
            "Call must not start the platform dialer while the Search field has focus",
            shadow.peekNextStartedActivity() != null,
        )
        app.composeRule.onNode(hasSetTextAction()).assertTextEquals("Chrome")

        app.composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        app.search.enterResultsList()
        app.search.awaitResultsFocused(ARTICLE_TITLE)

        assertTrue(
            "Call must be consumed once the results own focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
    }

    @Test
    fun callOnAddFeedLaunchesTheOpmlDocumentPicker() {
        openAddFeed()
        app.addFeed.awaitFieldFocused()

        assertTrue(
            "Call must be consumed while Add feed's URL field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )

        val shadow = Shadows.shadowOf(app.activity)
        app.await { shadow.peekNextStartedActivityForResult() != null }
        val intent = shadow.peekNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(
            "the picker must be narrowed to OPML XML, was ${intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()}",
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )
    }

    @Test
    fun tappingTheImportOpmlHintLaunchesTheOpmlDocumentPicker() {
        openAddFeed()

        app.composeRule.onNodeWithText("Import OPML").performClick()

        val shadow = Shadows.shadowOf(app.activity)
        app.await { shadow.peekNextStartedActivityForResult() != null }
        val intent = shadow.peekNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(
            "the picker must be narrowed to OPML XML, was ${intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()}",
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )
    }

    @Test
    fun starAndPoundOnAddFeedAreNotSwallowedByMainActivityOnKeyDown() {
        openAddFeed()
        app.addFeed.awaitFieldFocused()

        var starConsumed = true
        var poundConsumed = true
        app.composeRule.runOnUiThread {
            starConsumed = app.activity.onKeyDown(
                KeyEvent.KEYCODE_STAR,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0),
            )
            poundConsumed = app.activity.onKeyDown(
                KeyEvent.KEYCODE_POUND,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0),
            )
        }
        app.waitForIdle()
        assertFalse("Star on AddFeed must pass through MainActivity.onKeyDown to TT9", starConsumed)
        assertFalse("Pound on AddFeed must pass through MainActivity.onKeyDown to TT9", poundConsumed)
    }

    @Test
    fun timelineReaderAndActionsHintBarsStayPinned() {
        openTimeline()
        assertHintBarPinned("More")

        openReader()
        assertHintBarPinned("Previous")

        app.reader.openActions()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun listScreensHintBarsStayPinned() {
        openMore()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        app.pressDigit(2)
        app.feeds.awaitFeedsShown(sectionHeader = "NEWS")
        assertHintBarPinned("Search")

        app.feeds.awaitFeedFocused("1 $FEED")
        app.pressDigit(1)
        app.feeds.awaitDetailShown()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "NEWS")
        app.goBack()
        app.more.awaitShown()

        app.pressDigit(3)
        app.feeds.awaitFoldersShown()
        app.feeds.focusFolderNameField()
        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderFieldUnfocused()
        assertHintBarPinned("Delete")
        app.goBack()
        app.more.awaitShown()

        app.pressDigit(7)
        app.settings.awaitShown()
        assertHintBarPinned("Adjust")
    }

    @Test
    fun entryScreensHintBarsStayPinned() {
        openMore()
        app.pressDigit(1)
        app.composeRule.waitUntilExactlyOneExists(hasText("Search or URL: ", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Search"), timeoutMillis = 5_000)
        assertHintBarPinned("Search")
        app.goBack()
        app.more.awaitShown()

        app.dispatchKey(KeyEvent.KEYCODE_POUND)
        app.search.awaitShown()
        app.composeRule.waitUntilExactlyOneExists(hasText("Results"), timeoutMillis = 5_000)
        assertHintBarPinned("Results")
        app.search.focusQueryField()
        app.search.enterResultsList()
        app.search.awaitFieldUnfocused()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        app.goBack()
        app.more.awaitShown()
        app.goBack()
        openTimeline()

        app.timeline.openSourcePicker()
        app.composeRule.waitUntilExactlyOneExists(hasText("All feeds"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    /**
     * Guidelines §1: the bar's bottom sits within a bar's padding of the root's bottom.
     */
    private fun assertHintBarPinned(bottomHintLabel: String) {
        val rootBottom = app.composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val hintBottom = app.composeRule.onNodeWithText(bottomHintLabel).fetchSemanticsNode().boundsInRoot.bottom
        val gap = rootBottom - hintBottom
        assertTrue(
            "'$bottomHintLabel' must be pinned to the screen bottom (gap was $gap, root $rootBottom)",
            gap in 0f..32f,
        )
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        val consumed = app.dispatchKey(keyCode)
        app.waitForIdle()
        return consumed
    }

    private fun openTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle(ARTICLE_TITLE)
    }

    private fun openReader() {
        openTimeline()
        app.timeline.openFirstArticle()
        app.reader.awaitShown()
    }

    private fun openMore() {
        openTimeline()
        app.timeline.openMore()
    }

    private fun openAddFeed() {
        openMore()
        app.more.openAddFeed()
    }

    private fun openSearch() {
        openMore()
        app.dispatchKey(KeyEvent.KEYCODE_POUND)
        app.search.awaitShown()
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val ARTICLE_ID = "chrome-article"
        const val ARTICLE_TITLE = "Chrome article"
    }
}
