package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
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
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ConfirmDialogFlowTest {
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
            repository.addFeed(
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.addFolder("News")
        }
    }

    @Test
    fun unsubscribeAsksAndOnlyConfirmedRemovesTheFeed() {
        openFeedDetail()
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )

        // Cancel first: the feed and the screen survive. Scope to the dialog because the
        // hint bar also names Cancel while it owns focus.
        composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilDoesNotExist(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("Test Feed").assertIsDisplayed()

        // Reopen (list focus survived the dialog), then press the dialog's confirm button.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )
        // The hint bar now names Cancel while Cancel owns focus, so the dialog's confirm
        // button is the one Unsubscribe node. Scope to the dialog rather than guessing an
        // index; the pop below is the behavioural proof it was the button.
        composeRule.onNode(hasText("Unsubscribe") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilDoesNotExist(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("More").assertIsDisplayed()
    }

    @Test
    fun folderDeleteAsksAndOnlyConfirmedRemovesTheFolder() {
        openFolders()
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Delete folder News?"),
            timeoutMillis = 5_000,
        )

        // The hint bar also names Cancel while the dialog owns focus.
        composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilDoesNotExist(hasText("Delete folder News?"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("News", substring = true).assertIsDisplayed()

        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Delete folder News?"),
            timeoutMillis = 5_000,
        )
        // The dialog's confirm button ("Delete") is registered after the activity's nodes.
        // The behavioural assertion below is the proof the right node was clicked.
        val deletes = composeRule.onAllNodesWithText("Delete")
        deletes[deletes.fetchSemanticsNodes().size - 1].performClick()
        composeRule.waitUntilDoesNotExist(hasText("News", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Folders").assertIsDisplayed()
    }

    @Test
    fun digitsTypeIntoTheRenameFieldInsteadOfRunningMenuRows() {
        openFeedDetail()
        // Name row is index 1; OK starts the inline rename and focuses its text field.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())

        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }

        // The digit must reach the text field — not select/run row 5 (Unsubscribe).
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule
                .onAllNodes(androidx.compose.ui.test.hasSetTextAction())
                .fetchSemanticsNodes()
                .any {
                    it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText]
                        .text.contains("5")
                }
        }
        composeRule.onNodeWithText("Unsubscribe from Test Feed?").assertDoesNotExist()
        // While the buttonless inline draft editor is open, OK saves.
        assertEquals(1, composeRule.onAllNodesWithText("Save").fetchSemanticsNodes().size)
    }

    @Test
    fun hardwareKeysAreInertWhileAConfirmDialogIsShowing() {
        openFolders()

        // Put a name in the field but leave the LIST focused, so the field's own IME gate
        // is not what blocks Call: Call's global action on Folders is `commit()`, which
        // adds a folder when the field is non-blank. If the field held focus, the IME gate
        // alone would block the key and the dialog gate would go untested.
        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Uninvited")
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("News", substring = true),
            ),
        )

        // Open the delete confirm on the selected folder.
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Delete folder News?"),
            timeoutMillis = 5_000,
        )

        // A second * must not stack a dialog; Call must not run the commit action.
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL) }
        composeRule.waitForIdle()

        assertEquals(
            1,
            composeRule.onAllNodesWithText("Delete folder News?").fetchSemanticsNodes().size,
        )
        // The effect the gate prevents, not just the dialog's presence: had Call reached
        // the Folders screen, `commit()` would have added the pending name as a folder.
        assertNull(
            "Call must not have committed the pending folder name while the dialog was up",
            runBlocking { repository.getFolderByName("Uninvited") },
        )
        assertNotNull(
            "the folder the dialog targets must still exist",
            runBlocking { repository.getFolderByName("News") },
        )
    }

    private val focusedNodes = androidx.compose.ui.test.SemanticsMatcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    /** Waits until a node matching [inside] actually owns focus (transitions leave stale focus behind). */
    private fun awaitFocused(inside: androidx.compose.ui.test.SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun hardwareShortcutGateFollowsFieldFocusAcrossDialogDismissal() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Add feed", substring = true),
            ),
        )
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("News", substring = true), timeoutMillis = 5_000)

        // Hand the NAME FIELD focus explicitly.
        val fields = composeRule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())
        assertEquals(1, fields.fetchSemanticsNodes().size)
        fields[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())

        // Field focus gates hardware keys: * must not open the dialog.
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete folder News?").assertDoesNotExist()

        // The field's hint set only offers the Down escape (OK/Call/* and Back are
        // IME-owned), so press it to hand the keypad to the list, then tap the
        // tappable delete hint.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("News", substring = true),
            ),
        )
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasText("Delete folder News?"),
            timeoutMillis = 5_000,
        )
        // The hint bar also names Cancel while the dialog owns focus.
        composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilDoesNotExist(hasText("Delete folder News?"), timeoutMillis = 5_000)

        // Re-entering the field gates shortcuts again after the dismissal.
        fields[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete folder News?").assertDoesNotExist()

        // Positive control: with the list focused, * works again.
        val focusableLists = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            }.and(
                androidx.compose.ui.test.hasAnyDescendant(
                    androidx.compose.ui.test.hasText("News", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, focusableLists.fetchSemanticsNodes().size)
        focusableLists[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("News", substring = true),
            ),
        )
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Delete folder News?"),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun starAndTheDeleteHintShowNoDialogWhenThereAreNoFolders() {
        runBlocking { repository.getFolderByName("News")?.let { repository.deleteFolder(it.id) } }
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)

        // Empty list: focus the (only) focusable list box directly.
        val boxes = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            },
            useUnmergedTree = true,
        )
        assertEquals(1, boxes.fetchSemanticsNodes().size)
        boxes[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)

        // Both entry points are guarded: no folder to delete, no dialog to show.
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete folder ").assertDoesNotExist()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete folder ").assertDoesNotExist()
        composeRule.onNodeWithText("Name: ").assertIsDisplayed()
    }

    @Test
    fun unsubscribeOpensFromRowFiveAndDismissesOnCancel() {
        openFeedDetail()
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )
        composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntilDoesNotExist(
            hasText("Unsubscribe from Test Feed?"),
            timeoutMillis = 5_000,
        )
    }

    private fun openFeedDetail() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Add feed", substring = true),
            ),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Test Feed", substring = true),
            timeoutMillis = 5_000,
        )
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Test Feed", substring = true),
            ),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
        // Rows compose before the feed flow emits; wait for the real title so confirmRow
        // sees a non-null feed.
        composeRule.waitUntilExactlyOneExists(
            hasText("Name: Test Feed", substring = true),
            timeoutMillis = 5_000,
        )
        // The test body's Down presses belong to the FeedDetail list, not the outgoing Feeds list.
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Refresh now", substring = true),
            ),
        )
    }

    private fun openFolders() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Add feed", substring = true),
            ),
        )
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("News", substring = true), timeoutMillis = 5_000)
        // Hand the folder list focus explicitly: the field's autofocus races the screen
        // transition under Robolectric, and hardware keys must not stay gated behind it.
        // The focusable, non-clickable container without own text is the list box, not a row.
        val focusableLists = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            }.and(
                androidx.compose.ui.test.hasAnyDescendant(
                    androidx.compose.ui.test.hasText("News", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, focusableLists.fetchSemanticsNodes().size)
        focusableLists[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("News", substring = true),
            ),
        )
        composeRule.onNodeWithText("News", substring = true).assertIsDisplayed()
    }
}
