package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class TimelineFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = "https://example.com",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-1",
                    feedId = feedId,
                    guid = "guid-1",
                    title = ARTICLE_TITLE,
                    author = "Test Author",
                    link = null,
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body text</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
        }
    }

    @Test
    fun dpadOpensFocusedArticle() {
        composeRule.onNodeWithText("RSS").assertIsDisplayed()
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun poundKeyOpensSearch() {
        composeRule.onNodeWithText("RSS").assertIsDisplayed()

        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_POUND) }

        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Search: ", substring = true).assertIsDisplayed()
    }

    @Test
    fun failingFeedBannerIsShown() {
        addBrokenFeed()

        composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 feed failing").assertIsDisplayed()
    }

    @Test
    fun failingFeedBannerAndEmptyStateNameTheFeedAndErrorUntilAnotherSourceIsChosen() {
        runBlocking {
            database.clearAllTables()
            val tech = repository.addFolder("Tech")
            repository.addFeed(
                title = "Tech Feed",
                feedUrl = "https://tech.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = tech,
            )
            val brokenId = repository.addFeed(
                title = "Probe failing feed",
                feedUrl = "https://probe.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertFeed(
                repository.getFeed(brokenId)!!.copy(lastResult = "error", errorMessage = "HTTP 500"),
            )
        }

        val detail = "Probe failing feed: HTTP 500"
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasText(detail)).fetchSemanticsNodes().size == 1
        }
        composeRule.onAllNodes(hasText(detail)).assertCountEquals(1)
        composeRule.waitUntilExactlyOneExists(hasText("No articles here yet"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("No articles here yet").assertIsDisplayed()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilAtLeastOneExists(hasText("Tech", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Source: Tech", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(
            hasText("Probe failing feed", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntilDoesNotExist(hasText("HTTP 500", substring = true), timeoutMillis = 5_000)
        composeRule.onAllNodes(hasText("Probe failing feed", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("HTTP 500", substring = true)).assertCountEquals(0)
    }

    @Test
    fun feedsScreenShowsFailingFeedError() {
        addBrokenFeed()

        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Import OPML", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("HTTP 500"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("HTTP 500").assertIsDisplayed()
    }

    @Test
    fun markUnreadReturnsToTimelineWithoutDuplicateReader() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
        composeRule.waitForIdle()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("Mark unread", substring = true), timeoutMillis = 5_000)
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }

    @Test
    fun filterBarOpensSourcePicker() {
        composeRule.onNodeWithText("RSS").assertIsDisplayed()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Source").assertIsDisplayed()
        composeRule.onNodeWithText("All feeds").assertIsDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsReadSavedArticle() {
        runBlocking {
            repository.setSavedOffline("article-1", true)
            repository.setRead("article-1", true)
        }

        composeRule.onNodeWithText("RSS").assertIsDisplayed()
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) } }

        composeRule.waitUntilExactlyOneExists(hasText("State: Saved Offline"), timeoutMillis = 5_000)
        // The filter label updates before Room's saved-filter query emits; wait for
        // the row the filter promises rather than racing the database.
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsSpecificEmptyStateWhenNoneAreSaved() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) } }

        composeRule.waitUntilExactlyOneExists(
            hasText("No saved articles offline"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("No saved articles offline").assertIsDisplayed()
    }

    @Test
    fun savedOfflineHeaderCountsOnlySavedArticles() {
        runBlocking {
            val otherFeed = repository.addFeed(
                title = "Other Feed",
                feedUrl = "https://other.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repeat(37) { index -> addUnreadArticle(otherFeed, index) }
            repository.setSavedOffline("article-1", true)
            repository.setRead("article-1", true)
        }

        composeRule.onNodeWithText("RSS").assertIsDisplayed()
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) } }

        composeRule.waitUntilExactlyOneExists(hasText("State: Saved Offline"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 saved", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 saved", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("37 unread", substring = true).assertDoesNotExist()
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()

        runBlocking { repository.setSavedOffline("article-1", false) }

        composeRule.waitUntilExactlyOneExists(hasText("0 saved", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("0 saved", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("37 unread", substring = true).assertDoesNotExist()
        composeRule.waitUntilExactlyOneExists(
            hasText("No saved articles offline"),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun markAllReadCanBeUndone() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Mark all read", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilAtLeastOneExists(hasText("Undo mark all read", substring = true), timeoutMillis = 5_000)
        // Selection now persists through the Undo row's insertion (it used to reset to row 1
        // on the size change), so drive Up from row 3 (0-based) to the row inserted at 0.
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Undo mark all read", substring = true), timeoutMillis = 5_000)

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun emptyTimelineWithoutFeedsShowsGuidance() {
        runBlocking { database.clearAllTables() }

        composeRule.waitUntilExactlyOneExists(
            hasText("No feeds yet · Add a feed from More"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("No feeds yet · Add a feed from More").assertIsDisplayed()
    }

    @Test
    fun upFromTheFirstRowMovesFocusBackToTheFilterBar() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        // Down enters the list from the filter bar; Up from the first row must hand focus
        // back to the source field instead of wrapping (family §1 exception).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Source").assertIsDisplayed()
        composeRule.onNodeWithText("All feeds").assertIsDisplayed()
    }

    @Test
    fun filterHintsFollowFocusAndOkCyclesTheFilter() {
        runBlocking { repository.setStarred("article-1", true) }
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)

        // The State field owns focus on arrival, so Down · List is shown while obvious OK hints are omitted.
        composeRule.onNodeWithText("List").assertIsDisplayed()
        composeRule.onNodeWithText("Filter").assertDoesNotExist()
        composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Physical OK cycles the focused State filter: Unread -> All, not open the first row.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Down hands focus to the list, dropping the Down · List escape hint.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilDoesNotExist(hasText("List"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Up returns to the Source field (restoring Down · List); Left crosses back to State.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.waitUntilExactlyOneExists(hasText("List"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: Starred", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("RSS").assertIsDisplayed()

        // Tapping the Down · List hint moves focus into the list.
        composeRule.onNodeWithText("List").performClick()
        composeRule.waitUntilDoesNotExist(hasText("List"), timeoutMillis = 5_000)
    }

    @Test
    fun emptyTimelineHidesListHintAndKeepsFocusOnFilterBarOnDown() {
        runBlocking { database.clearAllTables() }

        composeRule.waitUntilExactlyOneExists(
            hasText("No feeds yet · Add a feed from More"),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithText("List").assertDoesNotExist()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("List").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun theFilterChipsKeepWorkingAtTheBindingWidth() {
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        // At the binding width the chips render the bare values, not the State:/Source: forms.
        composeRule.onNodeWithText("Unread").assertIsDisplayed()
        composeRule.onNodeWithText("All feeds").assertIsDisplayed()
        composeRule.onNodeWithText("State: Unread").assertDoesNotExist()

        // Down enters the list; Up returns focus to the filter bar's source field; Left
        // crosses to the state field; OK cycles the state filter there.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("Unread"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("All").assertIsDisplayed()

        // Down hands back to the list.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    private suspend fun addUnreadArticle(feedId: String, index: Int) {
        repository.upsertArticle(
            ArticleEntity(
                id = "unread-$index",
                feedId = feedId,
                guid = "unread-guid-$index",
                title = "Unread article $index",
                author = null,
                link = null,
                publishedAt = 2_000L + index,
                feedHtml = "<p>Body text</p>",
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = 2_000L + index,
                updatedAt = 2_000L + index,
            ),
        )
    }

    private fun addBrokenFeed() {
        runBlocking {
            val feedId = repository.addFeed(
                title = "Broken Feed",
                feedUrl = "https://broken.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertFeed(
                repository.getFeed(feedId)!!.copy(lastResult = "error", errorMessage = "HTTP 500"),
            )
        }
    }

    private companion object {
        const val ARTICLE_TITLE = "Instrumented article title"
    }
}
