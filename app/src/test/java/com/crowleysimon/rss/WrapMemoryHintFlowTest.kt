package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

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
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)

        // Back on More the cursor is on the last row; Down wraps to the first (Add feed).
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 Add feed")))
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("URL: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun feedsWrapFromTheLastFeedToTheFirst() {
        openFeeds()
        // The leading folder header is not selectable. Wait for Zebra's selected-row
        // semantics as well as list focus before exercising the original two-step wrap.
        awaitFocused(containing(textMatcher("1 $FEED_ZEBRA", substring = true)))
        robot.await(textMatcher("1 $FEED_ZEBRA", substring = true) and selectedMatcher())

        // Entries are Zebra (News) then Beta (Unfiled). Down twice wraps back to Zebra.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("1 Folder:", substring = true), timeoutMillis = 5_000)
        robot.text(FEED_ZEBRA).requireDisplayed()
    }

    @Test
    fun foldersWrapFromTheLastFolderToTheFirst() {
        openFolders()

        // Two folders: Down to Alpha, Down wraps back to News.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.select(editableMatcher()).requireText(FOLDER_NEWS)
    }

    // --- CT-6: focus memory --------------------------------------------------------

    @Test
    fun settingsRestoresTheFocusedRowAcrossARevisit() {
        openSettings()
        // Wi-Fi only is row 4.
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        // Settings was the cursor on More; OK re-enters it.
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)

        // Pressing OK immediately toggles Wi-Fi only (row 4), proving focus memory survived.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("4 Wi-Fi only: On"), timeoutMillis = 5_000)
        robot.text("1 Theme: System").requireDisplayed()
    }

    @Test
    fun foldersRestoreTheSelectedFolderAcrossARevisit() {
        openFolders()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher("2 $FOLDER_ALPHA")))

        // Folders was the cursor on More; OK re-enters it with the cursor on Alpha.
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("1 $FOLDER_NEWS"), timeoutMillis = 5_000)

        // Reopening restores the list focus with the row, so OK acts on Alpha without
        // a Down detour through the empty name field.
        awaitFocused(containing(textMatcher("2 $FOLDER_ALPHA")))
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.select(editableMatcher()).requireText(FOLDER_ALPHA)
    }

    // --- CT-7: hint taps -----------------------------------------------------------

    @Test
    fun timelineMoreAndSearchHintTapsRunTheirScreens() {
        openTimeline()

        robot.text("More").click()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        goBack()
        openTimeline()

        robot.text("Search").click()
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
        goBack()
        openTimeline()
    }

    @Test
    fun theReaderActionsHintTapOpensTheActions() {
        openReader()

        robot.text("Actions").click()

        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)
    }

    @Test
    fun tappingASettingsRowCyclesTheTheme() {
        openSettings()

        robot.text("1 Theme: System").click()

        robot.await(textMatcher("1 Theme: Light"), timeoutMillis = 5_000)
    }

    @Test
    fun theFeedsHintTapsOpenTheirScreens() {
        openFeeds()

        robot.text("Folders").click()
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)

        robot.text("Search").click()
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)

        robot.text("Add feed").click()
        robot.await(textMatcher("URL: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun backFromMoreAndSearchReturnsToTheTimeline() {
        openMore()
        robot.tag("hint-bar").refutePresent()
        goBack()
        openTimeline()

        // Search is opened from the timeline here, so Back returns to the timeline
        // rather than to More (which is where More's own `#` would stack it).
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
        // Tapping the Results hint drops focus out of the query field onto the empty results list.
        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        robot.text("Results").click()
        awaitNoFieldFocus()
        robot.tag("hint-bar").refutePresent()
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
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("No feeds yet"), timeoutMillis = 5_000)
        // No auto-navigation: still on Feeds with its own hint bar.
        robot.text("Add feed").requireDisplayed()
        robot.text("No feeds yet").requireDisplayed()
    }

    // --- CT-12: touch parity -------------------------------------------------------

    @Test
    fun tappingATimelineArticleOpensTheSameReaderTheOkKeyDoes() {
        openTimeline()

        robot.text(ARTICLE_ONE).click()

        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.text(ARTICLE_ONE).requireDisplayed()
    }

    @Test
    fun tappingAFeedRowOpensFeedDetail() {
        openFeeds()

        robot.text("1 $FEED_ZEBRA").click()

        robot.await(textMatcher("1 Folder:", substring = true), timeoutMillis = 5_000)
        robot.text(FEED_ZEBRA).requireDisplayed()
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    private fun awaitNoFieldFocus() {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
    }

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_ONE), timeoutMillis = 5_000)
    }

    private fun openReader() {
        openTimeline()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeeds() {
        openMore()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 $FEED_ZEBRA"), timeoutMillis = 5_000)
    }

    private fun openFolders() {
        openMore()
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("1 $FOLDER_NEWS"), timeoutMillis = 5_000)

        val lists = robot.all(
            matcher("focusable list") { n ->
                n.config.contains(SemanticsActions.RequestFocus) &&
                    !n.config.contains(SemanticsProperties.Text) &&
                    !n.config.contains(SemanticsActions.OnClick)
            }.and(containing(textMatcher(FOLDER_NEWS, substring = true))),
            useUnmergedTree = true,
        )
        assertEquals(1, lists.fetch().size)
        lists[0].performAction(SemanticsActions.RequestFocus)
        awaitFocused(containing(textMatcher(FOLDER_NEWS, substring = true)))
    }

    private fun openSettings() {
        openMore()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)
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
