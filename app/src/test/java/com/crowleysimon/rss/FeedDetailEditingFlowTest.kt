package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The FeedDetail editing paths, driven through the real `MainActivity` and persisted to
 * the real Room database.
 *
 * The screen's folder row cycles an inline picker and the name row hosts an inline
 * editor whose commit/Back behaviour lives in the screen's key handler; the existing
 * tests proved digits reach the field and that the delete dialog works, but never
 * committed an edit or moved the folder. This pins all four outcomes.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedDetailEditingFlowTest {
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

    private lateinit var newsId: String
    private lateinit var techId: String
    private lateinit var feedId: String

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            newsId = repository.addFolder("News")
            techId = repository.addFolder("Tech")
            feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://editing.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = newsId,
            )
            val now = clock.millis()
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = "Unread article",
                    author = null,
                    link = "https://editing.example/a",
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
    fun leftAndRightOnTheFolderRowCycleThroughNoneAndFoldersAndPersist() {
        openFeedDetail()
        composeRule.onNodeWithText("1 Folder: News").assertIsDisplayed()

        // Right steps News -> Tech.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder: Tech"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedFolderId() == techId }

        // Left steps back.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder: News"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedFolderId() == newsId }

        // Left again from the first folder wraps past the front to None.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder: None"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedFolderId() == null }
    }

    @Test
    fun renamingFromTheNameRowCommitsOnOkAndPersists() {
        openFeedDetail()

        // Name is row 2; OK starts the inline editor with the current title loaded.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED)

        // OK commits the editor.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedTitle() == RENAMED }
        composeRule.onNodeWithText(RENAMED).assertIsDisplayed()
    }

    @Test
    fun downReleasesTheRenameFieldSoOkCommitsAndTheHintsFlip() {
        openFeedDetail()

        // Name is row 2. Before the editor opens, the normal list omits obvious hints.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        // OK starts the inline editor with the field focused and the IME up.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED)

        // While the buttonless inline draft is open, OK · Save is shown.
        composeRule.onNodeWithText("Close").assertDoesNotExist()
        composeRule.onAllNodesWithText("Save").assertCountEquals(1)

        // Down releases the field: the IME drops and the keypad reaches the list
        // again, instead of the direction being consumed as a no-op.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFocus(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()

        // OK on the still-selected Name row commits through the row's own handler.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedTitle() == RENAMED }
        composeRule.onNodeWithText(RENAMED).assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun backWhileRenamingCancelsTheDraftAndClosesTheEditor() {
        openFeedDetail()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED)

        // Back is the editor's own handler while renaming: it cancels the draft and
        // stays on the screen rather than overwriting the feed title or popping.
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $FEED"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedTitle() == FEED }
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun markAllReadShowsTheStatusAndPersists() {
        openFeedDetail()

        // Mark all read is row 4.
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(
            hasText("All articles marked read"),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntil(timeoutMillis = 5_000) { articleIsRead() }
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

    private fun awaitNoFocus(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isEmpty()
        }
    }

    /** More -> Feeds -> the seeded feed's detail screen, with the list focused. */
    private fun openFeedDetail() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 Add feed")))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED", substring = true), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText(FEED, substring = true)))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder: News"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("Refresh now", substring = true)))
    }

    private fun storedTitle(): String? = runBlocking { repository.getFeed(feedId)?.title }

    private fun storedFolderId(): String? = runBlocking { repository.getFeed(feedId)?.folderId }

    private fun articleIsRead(): Boolean = runBlocking { repository.getArticle(ARTICLE_ID)!!.read }

    private companion object {
        const val FEED = "Editing Feed"
        const val RENAMED = "Renamed Feed"
        const val ARTICLE_ID = "editing-article"
    }
}
