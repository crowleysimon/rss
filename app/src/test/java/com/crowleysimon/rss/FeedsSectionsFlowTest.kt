package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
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
class FeedsSectionsFlowTest {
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
            val folderId = repository.addFolder("News")
            repository.addFeed(
                title = "Zebra Feed",
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
            repository.addFeed(
                title = "Alpha Feed",
                feedUrl = "https://alpha.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
    }

    @Test
    fun feedsRenderAsFolderSectionsAndDigitOpensAFeed() {
        app.timeline.awaitHeader()
        app.timeline.openMore().openFeeds(sectionHeader = "News")
        app.composeRule.onNodeWithText("Unfiled").assertIsDisplayed()

        // Digit 1 must hit the first *feed*; the section header above it is not selectable,
        // and the auto-jump keeps the highlight off headers.
        app.pressDigit(1)

        app.composeRule.waitUntilDoesNotExist(hasText("News"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Zebra Feed").assertIsDisplayed()
    }

    @Test
    fun focusMemoryKeepsTheSelectedFeedAcrossSections() {
        app.timeline.awaitHeader()
        app.timeline.openMore().openFeeds(sectionHeader = "News")
        app.feeds.awaitFeedFocused("News")

        // Auto-selected entry 0 (Zebra, under NEWS); Down skips UNFILED to Alpha at index 3.
        app.pressKey(Key.DirectionDown)
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Return to Feeds: selection must still be Alpha (sections space), not clamped into
        // the feeds space onto Zebra.
        app.pressKey(Key.DirectionCenter)
        app.feeds.awaitFeedsShown(sectionHeader = "News")
        app.feeds.awaitFeedFocused("News")
        app.feeds.openSelectedFeed()

        app.composeRule.waitUntilDoesNotExist(hasText("Unfiled"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Alpha Feed").assertIsDisplayed()
        app.composeRule.onNodeWithText("Zebra Feed").assertDoesNotExist()
    }
}
