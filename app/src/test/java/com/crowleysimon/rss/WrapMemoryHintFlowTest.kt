package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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
            repository.upsertArticle(
                article("wrap-one", zebra, ARTICLE_ONE, now),
            )
            repository.upsertArticle(
                article("wrap-two", zebra, ARTICLE_TWO, now - 3_600_000L),
            )
        }
    }

    // --- CT-4: wrap ----------------------------------------------------------------

    @Test
    fun moreWrapsBothWaysBetweenTheFirstAndLastRows() {
        openMore()

        // Up from row 1 wraps to the last row (Settings).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)

        // Back on More the cursor is on the last row; Down wraps to the first (Add feed).
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 Add feed")))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("URL: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun feedsWrapFromTheLastFeedToTheFirst() {
        openFeeds()

        // Entries are Zebra (News) then Beta (Unfiled). Down twice wraps back to Zebra.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("1 Folder:", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(FEED_ZEBRA).assertIsDisplayed()
    }

    @Test
    fun foldersWrapFromTheLastFolderToTheFirst() {
        openFolders()

        // Two folders: Down to Alpha, Down wraps back to News.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NEWS)
    }

    // --- CT-6: focus memory --------------------------------------------------------

    @Test
    fun settingsRestoresTheFocusedRowAcrossARevisit() {
        openSettings()
        // Wi-Fi only is row 4.
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        // Settings was the cursor on More; OK re-enters it.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)

        // Pressing OK immediately toggles Wi-Fi only (row 4), proving focus memory survived.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("4 Wi-Fi only: On"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 Theme: System").assertIsDisplayed()
    }

    @Test
    fun foldersRestoreTheSelectedFolderAcrossARevisit() {
        openFolders()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText("2 $FOLDER_ALPHA")))

        // Folders was the cursor on More; OK re-enters it with the cursor on Alpha.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 $FOLDER_NEWS"), timeoutMillis = 5_000)

        // Reopening restores the list focus with the row, so OK acts on Alpha without
        // a Down detour through the empty name field.
        awaitFocused(hasAnyDescendant(hasText("2 $FOLDER_ALPHA")))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_ALPHA)
    }

    // --- CT-7: hint taps -----------------------------------------------------------

    @Test
    fun timelineMoreAndSearchHintTapsRunTheirScreens() {
        openTimeline()

        composeRule.onNodeWithText("More").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        goBack()
        openTimeline()

        composeRule.onNodeWithText("Search").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        goBack()
        openTimeline()
    }

    @Test
    fun theReaderActionsHintTapOpensTheActions() {
        openReader()

        composeRule.onNodeWithText("Actions").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)
    }

    @Test
    fun tappingASettingsRowCyclesTheTheme() {
        openSettings()

        composeRule.onNodeWithText("1 Theme: System").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("1 Theme: Light"), timeoutMillis = 5_000)
    }

    @Test
    fun theFeedsHintTapsOpenTheirScreens() {
        openFeeds()

        composeRule.onNodeWithText("Folders").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("Search").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("Add feed").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("URL: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun backFromMoreAndSearchReturnsToTheTimeline() {
        openMore()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        goBack()
        openTimeline()

        // Search is opened from the timeline here, so Back returns to the timeline
        // rather than to More (which is where More's own `#` would stack it).
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_POUND) }
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        // Tapping the Results hint drops focus out of the query field onto the empty results list.
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
        composeRule.onNodeWithText("Results").performClick()
        awaitNoFieldFocus()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        goBack()
        openTimeline()
    }

    // --- CT-11: empty states -------------------------------------------------------

    @Test
    fun feedsEmptyStateGuidesWithoutAutoNavigating() {
        // Reach More while the timeline still has its articles, then remove the feeds
        // so the Feeds screen opens onto its own empty state.
        openMore()
        runBlocking { repository.activeFeeds().forEach { repository.deleteFeed(it.id) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("No feeds yet"), timeoutMillis = 5_000)
        // No auto-navigation: still on Feeds with its own hint bar.
        composeRule.onNodeWithText("Add feed").assertIsDisplayed()
        composeRule.onNodeWithText("No feeds yet").assertIsDisplayed()
    }

    // --- CT-12: touch parity -------------------------------------------------------

    @Test
    fun tappingATimelineArticleOpensTheSameReaderTheOkKeyDoes() {
        openTimeline()

        composeRule.onNodeWithText(ARTICLE_ONE).performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun tappingAFeedRowOpensFeedDetail() {
        openFeeds()

        composeRule.onNodeWithText("1 $FEED_ZEBRA").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("1 Folder:", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(FEED_ZEBRA).assertIsDisplayed()
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitNoFieldFocus() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_ONE), timeoutMillis = 5_000)
    }

    private fun openReader() {
        openTimeline()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeeds() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED_ZEBRA"), timeoutMillis = 5_000)
    }

    private fun openFolders() {
        openMore()
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 $FOLDER_NEWS"), timeoutMillis = 5_000)

        val lists = composeRule.onAllNodes(
            SemanticsMatcher("focusable list") { n ->
                n.config.contains(SemanticsActions.RequestFocus) &&
                    !n.config.contains(SemanticsProperties.Text) &&
                    !n.config.contains(SemanticsActions.OnClick)
            }.and(hasAnyDescendant(hasText(FOLDER_NEWS, substring = true))),
            useUnmergedTree = true,
        )
        assertEquals(1, lists.fetchSemanticsNodes().size)
        lists[0].performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasAnyDescendant(hasText(FOLDER_NEWS, substring = true)))
    }

    private fun openSettings() {
        openMore()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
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
