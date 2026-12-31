package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FocusMemoryFlowTest {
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
    }

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        app.await {
            app.composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun selectionSurvivesLeavingAndReturningToAScreen() {
        app.timeline.awaitHeader()
        app.timeline.openMore()

        // Select row 3 (Folders) and open it.
        app.more.openFolders()

        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Without focus memory OK would run row 1 (Add feed → "URL: "); with it, Folders reopens.
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)
        app.composeRule.onNode(hasText("Name: ", substring = true)).assertExists()
    }

    @Test
    fun foldersRestoreTheFocusedRowWithoutAFieldDetour() {
        runBlocking {
            database.clearAllTables()
            repository.addFolder("News")
            repository.addFolder("Tech")
        }
        app.timeline.awaitHeader()
        app.timeline.openMore().openFolders(firstFolderName = "1 News")

        app.feeds.focusFolderNameField()
        app.pressKeys(Key.DirectionDown, 2)
        app.feeds.awaitFolderListFocused("2 Tech")

        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Reopening restores row 2's ring and its Rename action without a Down through
        // the empty name field.
        app.pressKey(Key.DirectionCenter)
        app.feeds.awaitFoldersShown()
        app.feeds.awaitFolderListFocused("2 Tech")
        app.composeRule.onNodeWithText("Rename").assertIsDisplayed()
    }

    @Test
    fun sourcePickerSelectionClampsWhenOptionsShrink() {
        runBlocking {
            repeat(3) { i ->
                repository.addFeed(
                    title = "Feed $i",
                    feedUrl = "https://f$i.example/feed.xml",
                    siteUrl = null,
                    description = null,
                    iconUrl = null,
                    folderId = null,
                )
            }
        }
        app.timeline.awaitHeader()

        app.timeline.openSourcePicker()
        awaitFocused(hasAnyDescendant(hasText("All feeds")))
        app.pressKeys(Key.DirectionDown, 3)

        app.goBack()
        app.timeline.awaitHeader()

        // Shrink the option list while the picker is closed (selection 3 is now out of range).
        runBlocking {
            repository.activeFeeds().forEach { repository.deleteFeed(it.id) }
        }
        app.await {
            app.composeRule
                .onAllNodes(hasText("No feeds yet", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Reopen: hand the filter bar focus, then the restored selection must clamp.
        val filterBars = app.composeRule.onAllNodes(
            SemanticsMatcher("filter bar") { n ->
                n.config.contains(SemanticsActions.RequestFocus)
            }.and(hasAnyDescendant(hasText("Source:", substring = true))),
            useUnmergedTree = true,
        )
        assertEquals(1, filterBars.fetchSemanticsNodes().size)
        filterBars[0].performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasAnyDescendant(hasText("Source:", substring = true)))
        app.timeline.openSourcePicker()
        awaitFocused(hasAnyDescendant(hasText("All feeds")))
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }

    @Test
    fun sourcePickerSelectsTheFocusedOptionAndHidesHintBar() {
        app.timeline.awaitHeader()
        app.timeline.openSourcePicker()
        app.composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        app.composeRule.onNodeWithText("All feeds").performClick()

        app.composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }

    @Test
    fun timelineRestoresListFocusAfterBack() {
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
                    title = FIRST_TITLE,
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
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-2",
                    feedId = feedId,
                    guid = "guid-2",
                    title = SECOND_TITLE,
                    author = "Test Author",
                    link = null,
                    publishedAt = 900L,
                    feedHtml = "<p>Body text</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 900L,
                    updatedAt = 900L,
                ),
            )
        }
        app.timeline.awaitHeader()
        app.timeline.awaitArticle(FIRST_TITLE)

        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
        app.reader.awaitArticle(FIRST_TITLE)

        app.goBack()
        app.timeline.awaitHeader()

        app.composeRule.onNodeWithText("State: Unread", substring = true).assertIsDisplayed()
        awaitFocused(hasAnyDescendant(hasText(SECOND_TITLE)))

        // OK on the focused row reopens an article instead of cycling the filter.
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(hasText("RSS"), timeoutMillis = 5_000)
    }

    private companion object {
        const val FIRST_TITLE = "Instrumented article one"
        const val SECOND_TITLE = "Instrumented article two"
    }
}
