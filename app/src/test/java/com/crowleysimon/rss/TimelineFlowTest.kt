package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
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
    val app = RssAppRobot()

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
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
        app.timeline.awaitArticle(ARTICLE_TITLE)

        app.timeline.openFirstArticle()

        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.reader.awaitArticle(ARTICLE_TITLE)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun poundKeyOpensSearch() {
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()

        app.timeline.openSearchByKey()

        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Search: ", substring = true).assertIsDisplayed()
    }

    @Test
    fun failingFeedBannerIsShown() {
        addBrokenFeed()

        app.composeRule.waitUntilExactlyOneExists(hasText("1 feed failing"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("1 feed failing").assertIsDisplayed()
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
        app.composeRule.waitUntil(timeoutMillis = 5_000) {
            app.composeRule.onAllNodes(hasText(detail)).fetchSemanticsNodes().size == 1
        }
        app.composeRule.onAllNodes(hasText(detail)).assertCountEquals(1)
        app.composeRule.waitUntilExactlyOneExists(hasText("No articles here yet"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("No articles here yet").assertIsDisplayed()

        app.timeline.openSourcePicker()
        app.pressKey(Key.DirectionDown)
        app.composeRule.waitUntilAtLeastOneExists(hasText("Tech", substring = true), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Source: Tech", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilDoesNotExist(
            hasText("Probe failing feed", substring = true),
            timeoutMillis = 5_000,
        )
        app.composeRule.waitUntilDoesNotExist(hasText("HTTP 500", substring = true), timeoutMillis = 5_000)
        app.composeRule.onAllNodes(hasText("Probe failing feed", substring = true)).assertCountEquals(0)
        app.composeRule.onAllNodes(hasText("HTTP 500", substring = true)).assertCountEquals(0)
    }

    @Test
    fun feedsScreenShowsFailingFeedError() {
        addBrokenFeed()

        app.timeline.openMoreByKey()
        app.composeRule.waitUntilExactlyOneExists(hasText("Import OPML", substring = true), timeoutMillis = 5_000)
        app.waitForIdle()
        app.more.openFeeds()

        app.composeRule.waitUntilExactlyOneExists(hasText("HTTP 500"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("HTTP 500").assertIsDisplayed()
    }

    @Test
    fun markUnreadReturnsToTimelineWithoutDuplicateReader() {
        app.timeline.awaitArticle(ARTICLE_TITLE)

        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
        app.waitForIdle()

        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        app.waitForIdle()
        app.reader.markUnreadInActions()

        app.composeRule.waitUntilDoesNotExist(hasText("Mark unread", substring = true), timeoutMillis = 5_000)
        app.goBack()

        app.timeline.awaitHeader()
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }

    @Test
    fun filterBarOpensSourcePicker() {
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()

        app.timeline.openSourcePicker()

        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Source").assertIsDisplayed()
        app.composeRule.onNodeWithText("All feeds").assertIsDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsReadSavedArticle() {
        runBlocking {
            repository.setSavedOffline("article-1", true)
            repository.setRead("article-1", true)
        }

        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
        app.timeline.openSavedOfflineFilter()

        // The filter label updates before Room's saved-filter query emits; wait for
        // the row the filter promises rather than racing the database.
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsSpecificEmptyStateWhenNoneAreSaved() {
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.cycleStateFilter(3)

        app.composeRule.waitUntilExactlyOneExists(
            hasText("No saved articles offline"),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNodeWithText("No saved articles offline").assertIsDisplayed()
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

        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
        app.timeline.openSavedOfflineFilter()

        app.composeRule.waitUntilExactlyOneExists(hasText("1 saved", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("1 saved", substring = true).assertIsDisplayed()
        app.composeRule.onNodeWithText("37 unread", substring = true).assertDoesNotExist()
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()

        runBlocking { repository.setSavedOffline("article-1", false) }

        app.composeRule.waitUntilExactlyOneExists(hasText("0 saved", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("0 saved", substring = true).assertIsDisplayed()
        app.composeRule.onNodeWithText("37 unread", substring = true).assertDoesNotExist()
        app.composeRule.waitUntilExactlyOneExists(
            hasText("No saved articles offline"),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun markAllReadCanBeUndone() {
        app.timeline.awaitArticle(ARTICLE_TITLE)

        app.timeline.openMoreByKey()
        app.composeRule.waitUntilExactlyOneExists(hasText("Mark all read", substring = true), timeoutMillis = 5_000)
        app.waitForIdle()
        app.more.markAllRead()

        // Selection now persists through the Undo row's insertion (it used to reset to row 1
        // on the size change), so drive Up from row 3 (0-based) to the row inserted at 0.
        app.more.undoMarkAllRead()

        app.goBack()
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun emptyTimelineWithoutFeedsShowsGuidance() {
        runBlocking { database.clearAllTables() }

        app.composeRule.waitUntilExactlyOneExists(
            hasText("No feeds yet · Add a feed from More"),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNodeWithText("No feeds yet · Add a feed from More").assertIsDisplayed()
    }

    @Test
    fun upFromTheFirstRowMovesFocusBackToTheFilterBar() {
        app.timeline.awaitArticle(ARTICLE_TITLE)

        // Down enters the list from the filter bar; Up from the first row must hand focus
        // back to the source field instead of wrapping (family §1 exception).
        app.timeline.focusList()
        app.timeline.returnToFilterBar()
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Source").assertIsDisplayed()
        app.composeRule.onNodeWithText("All feeds").assertIsDisplayed()
    }

    @Test
    fun filterHintsFollowFocusAndOkCyclesTheFilter() {
        runBlocking { repository.setStarred("article-1", true) }
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.awaitLoaded()

        // The State field owns focus on arrival, so Down · List is shown while obvious OK hints are omitted.
        app.composeRule.onNodeWithText("List").assertIsDisplayed()
        app.composeRule.onNodeWithText("Filter").assertDoesNotExist()
        app.composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Physical OK cycles the focused State filter: Unread -> All, not open the first row.
        app.timeline.openAllFilter()
        app.composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Down hands focus to the list, dropping the Down · List escape hint.
        app.timeline.focusList()
        app.composeRule.waitUntilDoesNotExist(hasText("List"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Open").assertDoesNotExist()

        // Up returns to the Source field (restoring Down · List); Left crosses back to State.
        app.timeline.returnToFilterBar()
        app.composeRule.waitUntilExactlyOneExists(hasText("List"), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionLeft)
        app.timeline.cycleStateFilter()
        app.composeRule.waitUntilExactlyOneExists(hasText("State: Starred", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()

        // Tapping the Down · List hint moves focus into the list.
        app.timeline.tapListHint()
        app.composeRule.waitUntilDoesNotExist(hasText("List"), timeoutMillis = 5_000)
    }

    @Test
    fun emptyTimelineHidesListHintAndKeepsFocusOnFilterBarOnDown() {
        runBlocking { database.clearAllTables() }

        app.composeRule.waitUntilExactlyOneExists(
            hasText("No feeds yet · Add a feed from More"),
            timeoutMillis = 5_000,
        )
        app.timeline.awaitLoaded()

        app.composeRule.onNodeWithText("List").assertDoesNotExist()

        app.timeline.focusList()
        app.timeline.openAllFilter()
        app.composeRule.onNodeWithText("List").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun theFilterChipsKeepWorkingAtTheBindingWidth() {
        app.timeline.awaitArticle(ARTICLE_TITLE)

        // At the binding width the chips render the bare values, not the State:/Source: forms.
        app.composeRule.onNodeWithText("Unread").assertIsDisplayed()
        app.composeRule.onNodeWithText("All feeds").assertIsDisplayed()
        app.composeRule.onNodeWithText("State: Unread").assertDoesNotExist()

        // Down enters the list; Up returns focus to the filter bar's source field; Left
        // crosses to the state field; OK cycles the state filter there.
        app.timeline.focusList()
        app.timeline.returnToFilterBar()
        app.pressKey(Key.DirectionLeft)
        app.timeline.cycleStateFilter()

        app.composeRule.waitUntilDoesNotExist(hasText("Unread"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("All").assertIsDisplayed()

        // Down hands back to the list.
        app.timeline.focusList()
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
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
