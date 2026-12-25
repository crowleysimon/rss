package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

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
        robot.text("RSS").requireDisplayed()
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE).requireDisplayed()
    }

    @Test
    fun poundKeyOpensSearch() {
        robot.text("RSS").requireDisplayed()

        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }

        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.text("Search: ", substring = true).requireDisplayed()
    }

    @Test
    fun failingFeedBannerIsShown() {
        addBrokenFeed()

        robot.await(textMatcher("1 feed failing"), timeoutMillis = 5_000)
        robot.text("1 feed failing").requireDisplayed()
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
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher(detail)).fetch().size == 1
        }
        robot.all(textMatcher(detail)).requireCount(1)
        robot.await(textMatcher("No articles here yet"), timeoutMillis = 5_000)
        robot.text("No articles here yet").requireDisplayed()

        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.awaitAny(textMatcher("Tech", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("Source"), timeoutMillis = 5_000)
        robot.await(textMatcher("Source: Tech", substring = true), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Probe failing feed", substring = true), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("HTTP 500", substring = true), timeoutMillis = 5_000)
        robot.all(textMatcher("Probe failing feed", substring = true)).requireCount(0)
        robot.all(textMatcher("HTTP 500", substring = true)).requireCount(0)
    }

    @Test
    fun feedsScreenShowsFailingFeedError() {
        addBrokenFeed()

        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Import OPML", substring = true), timeoutMillis = 5_000)
        robot.idle()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("HTTP 500"), timeoutMillis = 5_000)
        robot.text("HTTP 500").requireDisplayed()
    }

    @Test
    fun markUnreadReturnsToTimelineWithoutDuplicateReader() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE).requireDisplayed()
        robot.idle()

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Actions"), timeoutMillis = 5_000)
        robot.idle()
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("Mark unread", substring = true), timeoutMillis = 5_000)
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.text("RSS").requireDisplayed()
    }

    @Test
    fun filterBarOpensSourcePicker() {
        robot.text("RSS").requireDisplayed()

        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.text("Source").requireDisplayed()
        robot.text("All feeds").requireDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsReadSavedArticle() {
        runBlocking {
            repository.setSavedOffline("article-1", true)
            repository.setRead("article-1", true)
        }

        robot.text("RSS").requireDisplayed()
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionCenter) } }

        robot.await(textMatcher("State: Saved Offline"), timeoutMillis = 5_000)
        // The filter label updates before Room's saved-filter query emits; wait for
        // the row the filter promises rather than racing the database.
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE).requireDisplayed()
    }

    @Test
    fun savedOfflineFilterShowsSpecificEmptyStateWhenNoneAreSaved() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionCenter) } }

        robot.await(textMatcher("No saved articles offline"), timeoutMillis = 5_000)
        robot.text("No saved articles offline").requireDisplayed()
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

        robot.text("RSS").requireDisplayed()
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionCenter) } }

        robot.await(textMatcher("State: Saved Offline"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 saved", substring = true), timeoutMillis = 5_000)
        robot.text("1 saved", substring = true).requireDisplayed()
        robot.text("37 unread", substring = true).refutePresent()
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE).requireDisplayed()

        runBlocking { repository.setSavedOffline("article-1", false) }

        robot.await(textMatcher("0 saved", substring = true), timeoutMillis = 5_000)
        robot.text("0 saved", substring = true).requireDisplayed()
        robot.text("37 unread", substring = true).refutePresent()
        robot.await(textMatcher("No saved articles offline"), timeoutMillis = 5_000)
    }

    @Test
    fun markAllReadCanBeUndone() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)

        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Mark all read", substring = true), timeoutMillis = 5_000)
        robot.idle()
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitAny(textMatcher("Undo mark all read", substring = true), timeoutMillis = 5_000)
        // Selection now persists through the Undo row's insertion (it used to reset to row 1
        // on the size change), so drive Up from row 3 (0-based) to the row inserted at 0.
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionUp) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Undo mark all read", substring = true), timeoutMillis = 5_000)

        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE).requireDisplayed()
    }

    @Test
    fun emptyTimelineWithoutFeedsShowsGuidance() {
        runBlocking { database.clearAllTables() }

        robot.await(textMatcher("No feeds yet · Add a feed from More"), timeoutMillis = 5_000)
        robot.text("No feeds yet · Add a feed from More").requireDisplayed()
    }

    @Test
    fun upFromTheFirstRowMovesFocusBackToTheFilterBar() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)

        // Down enters the list from the filter bar; Up from the first row must hand focus
        // back to the source field instead of wrapping (family §1 exception).
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.text("Source").requireDisplayed()
        robot.text("All feeds").requireDisplayed()
    }

    @Test
    fun filterHintsFollowFocusAndOkCyclesTheFilter() {
        runBlocking { repository.setStarred("article-1", true) }
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)

        // The State field owns focus on arrival, so Down · List is shown while obvious OK hints are omitted.
        robot.text("List").requireDisplayed()
        robot.text("Filter").refutePresent()
        robot.text("Open").refutePresent()

        // Physical OK cycles the focused State filter: Unread -> All, not open the first row.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
        robot.text("Open").refutePresent()

        // Down hands focus to the list, dropping the Down · List escape hint.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.awaitNone(textMatcher("List"), timeoutMillis = 5_000)
        robot.text("Open").refutePresent()

        // Up returns to the Source field (restoring Down · List); Left crosses back to State.
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.await(textMatcher("List"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: Starred", substring = true), timeoutMillis = 5_000)
        robot.text("RSS").requireDisplayed()

        // Tapping the Down · List hint moves focus into the list.
        robot.text("List").click()
        robot.awaitNone(textMatcher("List"), timeoutMillis = 5_000)
    }

    @Test
    fun emptyTimelineHidesListHintAndKeepsFocusOnFilterBarOnDown() {
        runBlocking { database.clearAllTables() }

        robot.await(textMatcher("No feeds yet · Add a feed from More"), timeoutMillis = 5_000)
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)

        robot.text("List").refutePresent()

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
        robot.text("List").refutePresent()
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun theFilterChipsKeepWorkingAtTheBindingWidth() {
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)

        // At the binding width the chips render the bare values, not the State:/Source: forms.
        robot.text("Unread").requireDisplayed()
        robot.text("All feeds").requireDisplayed()
        robot.text("State: Unread").refutePresent()

        // Down enters the list; Up returns focus to the filter bar's source field; Left
        // crosses to the state field; OK cycles the state filter there.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("Unread"), timeoutMillis = 5_000)
        robot.text("All").requireDisplayed()

        // Down hands back to the list.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.text(ARTICLE_TITLE).requireDisplayed()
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
