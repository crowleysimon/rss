package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The remaining family contracts on the real screens: list wrap beyond Settings (CT-4),
 * focus memory on Settings and Folders (CT-6), the tappable hints the earlier suites
 * never tapped (CT-7), the Feeds/Links empty states (CT-11), and touch parity for a
 * timeline article and a feed row (CT-12's strongest missing halves).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class WrapMemoryHintFlowTest {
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
            val news = repository.addFolder(FOLDER_NEWS)
            repository.addFolder(FOLDER_ALPHA)
            val zebra = repository.addFeed(
                title = FEED_ZEBRA,
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = news,
            )
            repository.addFeed(
                title = FEED_BETA,
                feedUrl = "https://beta.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            repository.upsertArticle(article("wrap-one", zebra, ARTICLE_ONE, now))
            repository.upsertArticle(article("wrap-two", zebra, ARTICLE_TWO, now - 3_600_000L))
        }
    }

    // --- CT-4: wrap ----------------------------------------------------------------

    @Test
    fun moreWrapsBothWaysBetweenTheFirstAndLastRows() {
        openMore()

        // Up from row 1 wraps to the last row (Settings).
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.settings.awaitShown()

        // Back on More the cursor is on the last row; Down wraps to the first (Add feed).
        app.goBack()
        app.more.awaitShown()
        app.more.awaitRowFocused("1 Add feed")
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
        app.addFeed.awaitShown()
    }

    @Test
    fun feedsWrapFromTheLastFeedToTheFirst() {
        openFeeds()
        // The leading folder header is not selectable. Wait for Zebra's selected-row
        // semantics as well as list focus before exercising the original two-step wrap.
        app.feeds.awaitFeedFocused("1 $FEED_ZEBRA")
        app.feeds.awaitSelectedFeed("1 $FEED_ZEBRA")

        // Entries are Zebra (News) then Beta (Unfiled). Down twice wraps back to Zebra.
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)

        app.feeds.awaitDetailShown()
        app.composeRule.onNodeWithText(FEED_ZEBRA).assertIsDisplayed()
    }

    @Test
    fun foldersWrapFromTheLastFolderToTheFirst() {
        openFolders()

        // Two folders: Down to Alpha, Down wraps back to News.
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)

        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NEWS)
    }

    // --- CT-6: focus memory --------------------------------------------------------

    @Test
    fun settingsRestoresTheFocusedRowAcrossARevisit() {
        openSettings()
        // Wi-Fi only is row 4.
        app.pressKeys(Key.DirectionDown, 3)

        // Settings was the cursor on More; OK re-enters it.
        app.goBack()
        app.more.awaitShown()
        app.pressKey(Key.DirectionCenter)
        app.settings.awaitShown()

        // Pressing OK immediately toggles Wi-Fi only (row 4), proving focus memory survived.
        app.settings.cycleCurrentRowUntil("4 Wi-Fi only: On")
        app.composeRule.onNodeWithText("1 Theme: System").assertIsDisplayed()
    }

    @Test
    fun foldersRestoreTheSelectedFolderAcrossARevisit() {
        openFolders()
        app.pressKey(Key.DirectionDown)
        app.feeds.awaitFolderListFocused("2 $FOLDER_ALPHA")

        // Folders was the cursor on More; OK re-enters it with the cursor on Alpha.
        app.goBack()
        app.more.awaitShown()
        app.pressKey(Key.DirectionCenter)
        app.feeds.awaitFoldersShown(FOLDER_NEWS)

        // Reopening restores the list focus with the row, so OK acts on Alpha without
        // a Down detour through the empty name field.
        app.feeds.awaitFolderListFocused("2 $FOLDER_ALPHA")
        app.pressKey(Key.DirectionCenter)
        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_ALPHA)
    }

    // --- CT-7: hint taps -----------------------------------------------------------

    @Test
    fun timelineMoreAndSearchHintTapsRunTheirScreens() {
        openTimeline()

        app.timeline.tapMoreHint()
        app.more.awaitShown()
        app.goBack()
        openTimeline()

        app.timeline.tapSearchHint()
        app.search.awaitShown()
        app.goBack()
        openTimeline()
    }

    @Test
    fun theReaderActionsHintTapOpensTheActions() {
        openReader()

        app.reader.openActionsByTap()
    }

    @Test
    fun tappingASettingsRowCyclesTheTheme() {
        openSettings()

        app.settings.tapRow("1 Theme: System")

        app.settings.awaitRow("1 Theme: Light")
    }

    @Test
    fun theFeedsHintTapsOpenTheirScreens() {
        openFeeds()

        app.feeds.openFoldersHint()
        app.feeds.awaitFoldersShown()
        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "News")

        app.feeds.openSearchHint()
        app.search.awaitShown()
        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "News")

        app.feeds.openAddFeedHint()
        app.addFeed.awaitShown()
    }

    @Test
    fun backFromMoreAndSearchReturnsToTheTimeline() {
        openMore()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        app.goBack()
        openTimeline()

        // Search is opened from the timeline here, so Back returns to the timeline
        // rather than to More (which is where More's own `#` would stack it).
        app.timeline.openSearch()
        // Tapping the Results hint drops focus out of the query field onto the empty results list.
        app.search.focusQueryField()
        app.search.tapResultsHint()
        app.search.awaitFieldUnfocused()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        app.goBack()
        openTimeline()
    }

    // --- CT-11: empty states -------------------------------------------------------

    @Test
    fun feedsEmptyStateGuidesWithoutAutoNavigating() {
        // Reach More while the timeline still has its articles, then remove the feeds
        // so the Feeds screen opens onto its own empty state.
        openMore()
        runBlocking { repository.activeFeeds().forEach { repository.deleteFeed(it.id) } }
        app.more.openFeeds()

        app.composeRule.waitUntil(timeoutMillis = 5_000) {
            app.composeRule.onAllNodes(hasText("No feeds yet")).fetchSemanticsNodes().size == 1
        }
        // No auto-navigation: still on Feeds with its own hint bar.
        app.composeRule.onNodeWithText("Add feed").assertIsDisplayed()
        app.composeRule.onNodeWithText("No feeds yet").assertIsDisplayed()
    }

    // --- CT-12: touch parity -------------------------------------------------------

    @Test
    fun tappingATimelineArticleOpensTheSameReaderTheOkKeyDoes() {
        openTimeline()

        app.timeline.openArticleByTap(ARTICLE_ONE)

        app.reader.awaitShown()
        app.composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun tappingAFeedRowOpensFeedDetail() {
        openFeeds()

        app.feeds.openFeedByTap("1 $FEED_ZEBRA")

        app.feeds.awaitDetailShown()
        app.composeRule.onNodeWithText(FEED_ZEBRA).assertIsDisplayed()
    }

    // --- helpers -------------------------------------------------------------------

    private fun openTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle(ARTICLE_ONE)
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

    private fun openFeeds() {
        openMore()
        app.more.openFeeds(sectionHeader = "News", feedTitle = FEED_ZEBRA)
    }

    private fun openFolders() {
        openMore()
        app.more.openFolders(firstFolderName = FOLDER_NEWS, focusList = true)
    }

    private fun openSettings() {
        openMore()
        app.more.openSettings()
    }

    private fun article(id: String, feedId: String, title: String, publishedAt: Long) =
        ArticleEntity(
            id = id,
            feedId = feedId,
            guid = id,
            title = title,
            author = null,
            link = null,
            publishedAt = publishedAt,
            feedHtml = "<p>Body for the wrap test.</p>",
            extractedText = null,
            imageUrl = null,
            read = false,
            starred = false,
            savedOffline = false,
            firstSeenAt = publishedAt,
            updatedAt = publishedAt,
        )

    private companion object {
        const val FOLDER_NEWS = "News"
        const val FOLDER_ALPHA = "Alpha"
        const val FEED_ZEBRA = "Zebra Feed"
        const val FEED_BETA = "Beta Feed"
        const val ARTICLE_ONE = "Wrap article one"
        const val ARTICLE_TWO = "Wrap article two"
    }
}
