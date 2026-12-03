package com.crowleysimon.rss

import android.app.Application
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The global keys assigned to the Feeds and Folders screens, driven through the real
 * `MainActivity` key path, plus the Activity-level Call swallow while a text field owns
 * the IME.
 *
 * `FeedsScreen` and `FoldersScreen` install a `setKeyOverride` handler, so the app's
 * `AppController` routes Call/`*`/`#` to their own actions before the generic branch.
 * The screens' own tests covered the hints and the row paths; this pins the key
 * handlers themselves — the half a user on the target handset actually has.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class GlobalKeysFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    private lateinit var feedId: String

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val folderId = repository.addFolder(FOLDER)
            feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
        }
    }

    @Test
    fun callOnFeedsOpensAddFeed() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Feeds")
        composeRule.waitUntilExactlyOneExists(hasText("URL: ", substring = true), timeoutMillis = 5_000)

        // A push, not a replace: one Back returns to the Feeds screen.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun starOnFeedsOpensFolders() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* on Feeds")
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(FOLDER, substring = true).assertIsDisplayed()

        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun poundOnFeedsOpensSearch() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# on Feeds")
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)

        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun callOnFoldersCommitsANewFolderWhenTheListOwnsFocus() {
        openFolders()

        val field = composeRule.onNode(hasSetTextAction())
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
        field.performTextInput(NEW_FOLDER)

        // Down hands focus to the list without committing, so the draft stays in the
        // field — the state Call's commit branch exists for.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(FOLDER, substring = true)))

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        composeRule.waitUntilExactlyOneExists(hasText("2 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft name as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsARenameWhenTheListOwnsFocus() {
        openFolders()

        // OK on the selected row loads its name into the field and starts the edit.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FOLDER)

        // Down hands focus back to the list with the draft still in the field.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(FOLDER, substring = true)))

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        composeRule.waitUntilExactlyOneExists(hasText("1 $RENAMED_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a rename",
            runBlocking { repository.getFolderByName(RENAMED_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsADraftAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput(NEW_FOLDER)
        // Sanity: zero rows is what made the old handoff a no-op.
        composeRule.onNodeWithText("1 $NEW_FOLDER").assertDoesNotExist()

        // Down must reach the DpadList Box even though it is empty: the field
        // consumed the key while the isNotEmpty guard was the only handoff,
        // which left the IME owning Call as well as Back.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFieldFocus()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        composeRule.waitUntilExactlyOneExists(hasText("1 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun backClosesFoldersAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput(NEW_FOLDER)

        // The Down escape drops the IME, so Back reaches the app and closes Folders.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFieldFocus()

        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasText("Name: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun callWhileATextFieldHasFocusIsConsumedAndKeepsTheDraft() {
        openFolders()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput(NEW_FOLDER)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the Folders field focused")
        assertEquals(
            "Call with the Folders field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        composeRule.onNode(hasSetTextAction()).assertTextEquals(NEW_FOLDER)
        assertNull(
            "Call with the Folders field focused must not commit the draft",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )

        // Down hands the IME back to the list so Back can leave Folders for More.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(FOLDER, substring = true)))
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasText("Name: ", substring = true), timeoutMillis = 5_000)

        // More -> Feeds -> the seeded feed's detail, then the Name row's inline editor.
        composeRule.onNodeWithText("2 Feeds").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED", substring = true), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 $FEED", substring = true)))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $FEED", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FEED)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the feed rename field focused")
        assertEquals(
            "Call with the feed rename field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        composeRule.onNode(hasSetTextAction()).assertTextEquals(RENAMED_FEED)
        assertEquals(
            "Call with the feed rename field focused must not commit the draft",
            FEED,
            runBlocking { repository.getFeed(feedId)?.title },
        )
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    /** Waits until a node matching [inside] actually owns focus. */
    private fun awaitFocused(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Feeds is the only screen with the NEWS section header and the feed row. */
    private fun openFeeds() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 Add feed")))
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED"), timeoutMillis = 5_000)
    }

    /** Folders, with the LIST focused so the Call override's hardware gate is open. */
    private fun openFolders() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 Add feed")))
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 $FOLDER"), timeoutMillis = 5_000)

        // The field autofocus races the screen transition under Robolectric; hand the
        // list focus explicitly (the focusable, non-clickable container without text).
        val lists = composeRule.onAllNodes(
            SemanticsMatcher("focusable list") { n ->
                n.config.contains(SemanticsActions.RequestFocus) &&
                    !n.config.contains(SemanticsProperties.Text) &&
                    !n.config.contains(SemanticsActions.OnClick)
            }.and(hasAnyDescendant(hasText(FOLDER, substring = true))),
            useUnmergedTree = true,
        )
        assertEquals(1, lists.fetchSemanticsNodes().size)
        lists[0].performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasAnyDescendant(hasText(FOLDER, substring = true)))
    }

    /** Folders with no folders at all, the name field holding the IME (the probe state). */
    private fun openEmptyFolders() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("1 Add feed")))
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
    }

    /** The arrival autofocus races the screen transition; put focus there explicitly. */
    private fun focusTheNameField() {
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
    }

    private fun awaitNoFieldFocus() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        composeRule.runOnUiThread { consumed = composeRule.activity.dispatchKey(keyCode) }
        composeRule.waitForIdle()
        return consumed
    }

    private fun startedActivityCount(): Int {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        return shadow.peekNextStartedActivity()?.let { 1 } ?: 0
    }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val NEW_FOLDER = "Reading List"
        const val RENAMED_FOLDER = "Renamed"
        const val RENAMED_FEED = "Renamed Zebra Feed"
    }
}
