package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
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
import com.crowleysimon.rss.testing.robots.*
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
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)

        // Cancel first: the feed and the screen survive. Scope to the dialog because the
        // hint bar also names Cancel while it owns focus.
        robot.select(textMatcher("Cancel") and insideDialog()).click()
        robot.awaitNone(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)
        robot.text("Test Feed").requireDisplayed()

        // Reopen (list focus survived the dialog), then press the dialog's confirm button.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)
        // The hint bar now names Cancel while Cancel owns focus, so the dialog's confirm
        // button is the one Unsubscribe node. Scope to the dialog rather than guessing an
        // index; the pop below is the behavioural proof it was the button.
        robot.select(textMatcher("Unsubscribe") and insideDialog()).click()
        robot.awaitNone(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        robot.text("More").requireDisplayed()
    }

    @Test
    fun folderDeleteAsksAndOnlyConfirmedRemovesTheFolder() {
        openFolders()
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Delete folder News?"), timeoutMillis = 5_000)

        // The hint bar also names Cancel while the dialog owns focus.
        robot.select(textMatcher("Cancel") and insideDialog()).click()
        robot.awaitNone(textMatcher("Delete folder News?"), timeoutMillis = 5_000)
        robot.text("News", substring = true).requireDisplayed()

        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Delete folder News?"), timeoutMillis = 5_000)
        // The dialog's confirm button ("Delete") is registered after the activity's nodes.
        // The behavioural assertion below is the proof the right node was clicked.
        val deletes = robot.texts("Delete")
        deletes[deletes.fetch().size - 1].click()
        robot.awaitNone(textMatcher("News", substring = true), timeoutMillis = 5_000)
        robot.text("Folders").requireDisplayed()
    }

    @Test
    fun digitsTypeIntoTheRenameFieldInsteadOfRunningMenuRows() {
        openFeedDetail()
        // Name row is index 1; OK starts the inline rename and focuses its text field.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())

        robot.root().keyEvents { pressKey(Key.Five) }

        // The digit must reach the text field — not select/run row 5 (Unsubscribe).
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(editableMatcher())
                .fetch()
                .any {
                    it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText]
                        .text.contains("5")
                }
        }
        robot.text("Unsubscribe from Test Feed?").refutePresent()
        // While the buttonless inline draft editor is open, OK saves.
        assertEquals(1, robot.texts("Save").fetch().size)
    }

    @Test
    fun hardwareKeysAreInertWhileAConfirmDialogIsShowing() {
        openFolders()

        // Put a name in the field but leave the LIST focused, so the field's own IME gate
        // is not what blocks Call: Call's global action on Folders is `commit()`, which
        // adds a folder when the field is non-blank. If the field held focus, the IME gate
        // alone would block the key and the dialog gate would go untested.
        robot.select(editableMatcher())
            .performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        robot.select(editableMatcher()).enterText("Uninvited")
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(
            containing(
                textMatcher("News", substring = true),
            ),
        )

        // Open the delete confirm on the selected folder.
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Delete folder News?"), timeoutMillis = 5_000)

        // A second * must not stack a dialog; Call must not run the commit action.
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_CALL) }
        robot.idle()

        assertEquals(
            1,
            robot.texts("Delete folder News?").fetch().size,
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

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    /** Waits until a node matching [inside] actually owns focus (transitions leave stale focus behind). */
    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    @Test
    fun hardwareShortcutGateFollowsFieldFocusAcrossDialogDismissal() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        awaitFocused(
            containing(
                textMatcher("Add feed", substring = true),
            ),
        )
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)
        robot.await(textMatcher("News", substring = true), timeoutMillis = 5_000)

        // Hand the NAME FIELD focus explicitly.
        val fields = robot.all(editableMatcher())
        assertEquals(1, fields.fetch().size)
        fields[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())

        // Field focus gates hardware keys: * must not open the dialog.
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.idle()
        robot.text("Delete folder News?").refutePresent()

        // The field's hint set only offers the Down escape (OK/Call/* and Back are
        // IME-owned), so press it to hand the keypad to the list, then tap the
        // tappable delete hint.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(
            containing(
                textMatcher("News", substring = true),
            ),
        )
        robot.text("Delete").click()
        robot.await(textMatcher("Delete folder News?"), timeoutMillis = 5_000)
        // The hint bar also names Cancel while the dialog owns focus.
        robot.select(textMatcher("Cancel") and insideDialog()).click()
        robot.awaitNone(textMatcher("Delete folder News?"), timeoutMillis = 5_000)

        // Re-entering the field gates shortcuts again after the dismissal.
        fields[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.idle()
        robot.text("Delete folder News?").refutePresent()

        // Positive control: with the list focused, * works again.
        val focusableLists = robot.all(
            matcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            }.and(
                containing(
                    textMatcher("News", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, focusableLists.fetch().size)
        focusableLists[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            containing(
                textMatcher("News", substring = true),
            ),
        )
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Delete folder News?"), timeoutMillis = 5_000)
    }

    @Test
    fun starAndTheDeleteHintShowNoDialogWhenThereAreNoFolders() {
        runBlocking { repository.getFolderByName("News")?.let { repository.deleteFolder(it.id) } }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)

        // Empty list: focus the (only) focusable list box directly.
        val boxes = robot.all(
            matcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            },
            useUnmergedTree = true,
        )
        assertEquals(1, boxes.fetch().size)
        boxes[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)

        // Both entry points are guarded: no folder to delete, no dialog to show.
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.idle()
        robot.text("Delete folder ").refutePresent()
        robot.text("Delete").click()
        robot.idle()
        robot.text("Delete folder ").refutePresent()
        robot.text("Name: ").requireDisplayed()
    }

    @Test
    fun unsubscribeOpensFromRowFiveAndDismissesOnCancel() {
        openFeedDetail()
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)
        robot.select(textMatcher("Cancel") and insideDialog()).click()
        robot.awaitNone(textMatcher("Unsubscribe from Test Feed?"), timeoutMillis = 5_000)
    }

    private fun openFeedDetail() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        awaitFocused(
            containing(
                textMatcher("Add feed", substring = true),
            ),
        )
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Test Feed", substring = true), timeoutMillis = 5_000)
        awaitFocused(
            containing(
                textMatcher("Test Feed", substring = true),
            ),
        )
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
        // Rows compose before the feed flow emits; wait for the real title so confirmRow
        // sees a non-null feed.
        robot.await(textMatcher("Name: Test Feed", substring = true), timeoutMillis = 5_000)
        // The test body's Down presses belong to the FeedDetail list, not the outgoing Feeds list.
        awaitFocused(
            containing(
                textMatcher("Refresh now", substring = true),
            ),
        )
    }

    private fun openFolders() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        awaitFocused(
            containing(
                textMatcher("Add feed", substring = true),
            ),
        )
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)
        robot.await(textMatcher("News", substring = true), timeoutMillis = 5_000)
        // Hand the folder list focus explicitly: the field's autofocus races the screen
        // transition under Robolectric, and hardware keys must not stay gated behind it.
        // The focusable, non-clickable container without own text is the list box, not a row.
        val focusableLists = robot.all(
            matcher("focusable list") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            }.and(
                containing(
                    textMatcher("News", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, focusableLists.fetch().size)
        focusableLists[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            containing(
                textMatcher("News", substring = true),
            ),
        )
        robot.text("News", substring = true).requireDisplayed()
    }
}
