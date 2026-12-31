package com.crowleysimon.rss

import android.app.Application
import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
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
 * The reader route through the real graph: navigation between articles, the marks a
 * reader row writes, and the outbound intents the action rows fire.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderAndActionsFlowTest {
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

    private var feedId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            feedId = repository.addFeed(
                title = "Reader Feed",
                feedUrl = "https://reader.example/feed.xml",
                siteUrl = "https://reader.example",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            repository.upsertArticle(
                article("reader-two", feedId, "Reader article two", "https://reader.example/two", now - 7_200_000L),
            )
            repository.upsertArticle(
                article("reader-one", feedId, "Reader article one", "https://reader.example/one", now),
            )
        }
    }

    @Test
    fun rightAndLeftWalkBetweenArticlesInTheTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.openAllFilter()
        openSecondRow("Reader article two")

        app.reader.awaitEnabledHint("Next")
        app.composeRule.onNodeWithText("Next").assertIsDisplayed()
        app.composeRule.onNodeWithText("Previous").assertDoesNotExist()

        app.reader.nextArticle()
        app.reader.awaitArticle("Reader article one")
        app.composeRule.onNodeWithText("Reader article one").assertIsDisplayed()

        app.reader.awaitEnabledHint("Previous")
        app.composeRule.onNodeWithText("Previous").assertIsDisplayed()
        app.composeRule.onNodeWithText("Next").assertDoesNotExist()

        app.reader.previousArticle()
        app.reader.awaitArticle("Reader article two")
        app.composeRule.onNodeWithText("Reader article two").assertIsDisplayed()

        assertTrue(article(ARTICLE_ONE)!!.read)
        assertTrue(article(ARTICLE_TWO)!!.read)
    }

    @Test
    fun openingAnArticleMarksItReadInRoomAndDropsItFromTheUnreadTimeline() {
        app.timeline.awaitArticle("Reader article one")
        app.composeRule.onNodeWithText("2 unread", substring = true).assertIsDisplayed()

        openArticle("Reader article one")

        assertTrue(article(ARTICLE_ONE)!!.read)
        assertFalse("the other article must stay unread", article(ARTICLE_TWO)!!.read)

        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 unread", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Reader article one").assertDoesNotExist()
        app.composeRule.onNodeWithText("Reader article two").assertIsDisplayed()
    }

    @Test
    fun markUnreadFromActionsReturnsToTheTimelineWithTheArticleUnreadAgain() {
        openArticle("Reader article one")
        assertTrue(article(ARTICLE_ONE)!!.read)

        openActions()
        app.pressKeys(Key.DirectionDown, 3)
        app.composeRule.onNodeWithText("4 Mark unread").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        app.reader.awaitArticle("Reader article one")
        app.composeRule.onNodeWithText("1 Star").assertDoesNotExist()
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("2 unread", substring = true), timeoutMillis = 5_000)
        assertFalse(article(ARTICLE_ONE)!!.read)
        app.composeRule.onNodeWithText("Reader article one").assertIsDisplayed()
    }

    @Test
    fun theStarToggleRowFlipsThePersistedFlagAndTheReaderHeaderGlyph() {
        openArticle("Reader article one")
        app.composeRule.onNodeWithTag("starred-badge").assertDoesNotExist()

        openActions()
        app.composeRule.onNodeWithText("1 Star").assertIsDisplayed()
        app.reader.toggleStarInActions()

        app.reader.awaitActionLabel("1 Unstar")
        assertTrue(article(ARTICLE_ONE)!!.starred)

        app.goBack()
        app.reader.awaitArticle("Reader article one")
        app.composeRule.onNodeWithTag("starred-badge").assertIsDisplayed()
    }

    @Test
    fun saveOfflinePersistsTheFlagAndAddsTheRowToTheActionsList() {
        openArticle("Reader article one")
        openActions()
        app.pressKeys(Key.DirectionDown, 4)
        app.composeRule.onNodeWithText("5 Save offline").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        app.reader.awaitActionLabel("5 Remove offline")
        assertTrue(article(ARTICLE_ONE)!!.savedOffline)

        app.goBack()
        app.reader.awaitArticle("Reader article one")
        app.goBack()
        app.timeline.returnToFilterBar()
        app.pressKey(Key.DirectionLeft)
        openSavedOfflineFilter()
        app.await {
            app.composeRule.onAllNodes(hasText("Reader article one")).fetchSemanticsNodes().isNotEmpty() &&
                app.composeRule.onAllNodes(hasText("Reader article two")).fetchSemanticsNodes().isEmpty()
        }
        app.composeRule.onNodeWithText("Reader article one").assertIsDisplayed()
        app.composeRule.onNodeWithText("Reader article two").assertDoesNotExist()
    }

    @Test
    fun openInBrowserStartsAViewIntentForTheArticlesOwnLink() {
        openArticle("Reader article one")
        openActions()
        app.pressKeys(Key.DirectionDown, 2)
        app.composeRule.onNodeWithText("3 Open in browser").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/one", started.data.toString())
    }

    @Test
    fun shareStartsAChooserCarryingTheArticleLink() {
        openArticle("Reader article one")
        openActions()
        app.pressKey(Key.DirectionDown)
        app.composeRule.onNodeWithText("2 Share").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        val chooser = nextStartedActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val shared = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, shared.action)
        assertEquals("text/plain", shared.type)
        assertEquals("https://reader.example/one", shared.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun theLinksScreenListsEveryLinkAndOpensTheFocusedOne() {
        runBlocking {
            repository.upsertArticle(
                article("reader-one", feedId, "Reader article one", "https://reader.example/one", clock.millis())
                    .copy(
                        feedHtml = "<p>Body</p>" +
                            "<a href=\"https://reader.example/docs\">The docs</a>" +
                            "<a href=\"https://reader.example/changelog\">The changelog</a>",
                    ),
            )
        }
        openArticle("Reader article one")
        openActions()

        app.pressKeys(Key.DirectionDown, 5)
        app.composeRule.onNodeWithText("6 Links (2)").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("The docs"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("The changelog").assertIsDisplayed()
        app.composeRule.onNodeWithText("2 found", substring = true).assertIsDisplayed()

        app.pressKey(Key.DirectionCenter)
        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/docs", started.data.toString())
    }

    @Test
    fun aRowDisabledByAMissingLinkIsSkippedByTheOkKey() {
        runBlocking {
            repository.upsertArticle(
                article("reader-two", feedId, "Reader article two", "https://reader.example/two", clock.millis())
                    .copy(link = null),
            )
        }
        openArticle("Reader article two")
        openActions()

        app.composeRule.onNodeWithText("2 Share").assertIsDisplayed()
        app.reader.openInBrowserInActions()
        app.waitForIdle()

        assertEquals(0, startedActivityCount())
        app.composeRule.onNodeWithText("1 Star").assertIsDisplayed()

        app.goBack()
        app.goBack()
        openArticle("Reader article one")
        openActions()
        app.pressKeys(Key.DirectionDown, 2)
        app.composeRule.onNodeWithText("3 Open in browser").assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/one", started.data.toString())
    }

    private fun openArticle(title: String) = openTimelineRow(title, downs = 1, state = "Unread")

    private fun openSecondRow(title: String) = openTimelineRow(title, downs = 2, state = "All")

    private fun openTimelineRow(title: String, downs: Int, state: String) {
        val filterBar = hasText("State: $state", substring = true)
        app.composeRule.waitUntilExactlyOneExists(filterBar, timeoutMillis = 5_000)
        app.timeline.awaitArticle(title)
        app.pressKeys(Key.DirectionDown, downs)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(filterBar, timeoutMillis = 5_000)
        app.reader.awaitArticle(title)
    }

    private fun openActions() {
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(hasText("Previous"), timeoutMillis = 5_000)
        app.reader.awaitActionLabel("1 Star")
    }

    private fun openSavedOfflineFilter() {
        listOf("State: All", "State: Starred", "State: Saved Offline").forEach { expected ->
            app.timeline.cycleStateFilter()
            app.composeRule.waitUntilExactlyOneExists(
                hasText(expected, substring = true),
                timeoutMillis = 5_000,
            )
        }
    }

    private fun article(id: String) = runBlocking { repository.getArticle(id) }

    private fun nextStartedActivity(): Intent {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var started: Intent? = null
        app.await {
            (shadow.nextStartedActivity?.also { started = it }) != null
        }
        return started!!
    }

    private fun startedActivityCount(): Int {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        return shadow.nextStartedActivity?.let { 1 } ?: 0
    }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        link: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = link,
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for ${"the reader flow test. ".repeat(20)}</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )

    private companion object {
        const val ARTICLE_ONE = "reader-one"
        const val ARTICLE_TWO = "reader-two"
    }
}
