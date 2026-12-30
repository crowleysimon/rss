package com.crowleysimon.rss.ui.screens.folders

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * FoldersScreen had no render test, so nothing caught a lost name field, a
 * misnumbered row or a delete dialog that stopped naming its folder.
 *
 * Uses the non-v2 Compose rule because only it delivers synthetic key input to a
 * dialog's window under Robolectric (see ConfirmDialogTest); the delete-dialog hints
 * are driven with Right and Back here.
 */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
class FoldersScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()


    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(onClose: () -> Unit = {}) {
        val viewModel = fixture.tracked(FoldersViewModel(repository = fixture.repository))
        composeRule.setContent {
            RssTheme {
                FoldersScreen(
                    controller = fixture.controller,
                    onClose = onClose,
                    viewModel = viewModel,
                )
            }
        }
    }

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

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    private fun focusTheNameField() {
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
    }

    /** The action hints live on the list's side of the Down escape; get there first. */
    private fun escapeToTheList() {
        focusTheNameField()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFocus(hasSetTextAction())
    }

    @Test
    fun `an empty library shows the name field while the actions wait for the list`() {
        show()
        focusTheNameField()

        composeRule.onNodeWithText(fixture.str(R.string.common_folders)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.folders_name_label)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.folders_empty)).assertIsDisplayed()
        // The field opens owning the IME, so the action hints only return once
        // Down has handed focus to the list.
        composeRule.onNodeWithText(fixture.str(R.string.folders_hint_add)).assertDoesNotExist()
    }

    @Test
    fun downFromTheNameFieldReachesTheEmptyList() {
        // The covering test: the DpadList Box is focusable even with no rows, so
        // Down must hand focus over. Keeping it in the field is what let the T9
        // IME swallow Back and Call with no key able to escape.
        show()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput("Sport")

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }

        awaitNoFocus(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        // The escape drops the IME without touching the draft in the field.
        composeRule.onNodeWithText("Sport").assertIsDisplayed()
    }

    @Test
    fun `call commits the typed folder once down has left the empty field`() {
        show()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput("Sport")

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFocus(hasSetTextAction())

        // MainActivity routes KEYCODE_CALL to AppController.handleKey(HardwareKey.Call);
        // with the field no longer focused the screen's gate lets the commit through.
        composeRule.runOnUiThread { fixture.controller.handleKey(HardwareKey.Call) }
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
    }

    @Test
    fun `the hint bar shows the actions only once the field hands focus to the list`() {
        show()
        focusTheNameField()

        // While the field owns the IME the action keys are gated, so the bar
        // only promises the Down · List escape.
        composeRule.onNodeWithText(fixture.str(R.string.folders_hint_list)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.folders_hint_add)).assertDoesNotExist()
        composeRule.onNodeWithText(fixture.str(R.string.common_rename)).assertDoesNotExist()
        composeRule.onNodeWithText("Close").assertDoesNotExist()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFocus(hasSetTextAction())

        composeRule.onNodeWithText(fixture.str(R.string.folders_hint_add)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.common_rename)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.common_delete)).assertIsDisplayed()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
    }

    @Test
    fun `lists folders in order with their number and count`() {
        runBlocking {
            fixture.addFolder("News")
            fixture.addFolder("Tech")
        }
        show()

        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "News")), timeoutMillis = 5_000)
        composeRule.onNodeWithText(numberedLabel(0, "News")).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(1, "Tech")).assertIsDisplayed()
        // ScreenHeader appends the count after two spaces.
        composeRule.onNodeWithText("  2").assertIsDisplayed()
    }

    @Test
    fun `typing a name into the field is what the user sees`() {
        show()

        composeRule.onNode(hasSetTextAction()).performTextInput("Sport")

        composeRule.onNodeWithText("Sport").assertIsDisplayed()
    }

    @Test
    fun imeDoneCommitsTheTypedFolder() {
        show()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput("News")

        // 0044: the T9 IME consumed OK/Enter, so the field never committed.
        // Its Done action must run the same commit the hardware keys do.
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "News")), timeoutMillis = 5_000)

        composeRule.onNodeWithText(numberedLabel(0, "News")).assertIsDisplayed()
        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("News"), folders.map { it.name })
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheNameField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        show()
        focusTheNameField()

        // 0003: '9to5' rendered as 'Wtoj' because the T9 IME remapped the
        // digits the field never claimed.
        composeRule.pressDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.holdDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")
    }

    @Test
    fun `the add hint stores the typed folder`() {
        show()
        focusTheNameField()
        composeRule.onNode(hasSetTextAction()).performTextInput("Sport")

        // The add hint belongs to the list's hint set; Down is the field's escape.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFocus(hasSetTextAction())

        composeRule.onNodeWithText(fixture.str(R.string.folders_hint_add))
            .performClick()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
    }

    @Test
    fun `the delete hint asks which folder and what happens to its feeds`() {
        runBlocking { fixture.addFolder("Sport") }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        escapeToTheList()

        composeRule.onNodeWithText(fixture.str(R.string.common_delete)).performClick()

        // The dialog has to name the folder and warn that its feeds survive,
        // otherwise a user cannot tell a folder delete from an unsubscribe.
        composeRule.onNodeWithText(fixture.str(R.string.folders_delete_title, "Sport")).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.folders_delete_message)).assertIsDisplayed()
    }

    @Test
    fun `confirming the delete removes the folder`() {
        runBlocking { fixture.addFolder("Sport") }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        escapeToTheList()
        composeRule.onNodeWithText(fixture.str(R.string.common_delete)).performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.folders_delete_title, "Sport")),
            timeoutMillis = 5_000,
        )

        // Both the hint bar and the dialog say "Delete", so scope to the one
        // inside the dialog.
        composeRule.onNode(hasText(fixture.str(R.string.common_delete)) and hasAnyAncestor(isDialog()))
            .performClick()
        composeRule.waitUntilDoesNotExist(hasText(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(emptyList<String>(), folders.map { it.name })
    }

    @Test
    fun `dismissing the delete dialog keeps the folder`() {
        runBlocking { fixture.addFolder("Sport") }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        escapeToTheList()
        composeRule.onNodeWithText(fixture.str(R.string.common_delete)).performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.folders_delete_title, "Sport")),
            timeoutMillis = 5_000,
        )

        // The hint bar also names Cancel while the dialog owns focus, so scope the
        // click to the dialog's dismiss button.
        composeRule.onNode(
            hasText(fixture.str(R.string.dialog_cancel)) and hasAnyAncestor(isDialog()),
        ).performClick()
        composeRule.waitUntilDoesNotExist(hasText(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
        composeRule.onNodeWithText(numberedLabel(0, "Sport")).assertIsDisplayed()
    }

    @Test
    fun deleteDialogHidesHintBarAndBackRestoresTheListHints() {
        runBlocking { fixture.addFolder("Tech") }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Tech")), timeoutMillis = 5_000)
        escapeToTheList()

        // Before the dialog the list owns the bar.
        composeRule.onNode(
            hasText(fixture.str(R.string.common_ok)) and
                hasText(fixture.str(R.string.common_rename)) and
                !hasAnyAncestor(isDialog()),
        ).assertIsDisplayed()

        composeRule.onNode(
            hasText(fixture.str(R.string.common_delete)) and !hasAnyAncestor(isDialog()),
        ).performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.folders_delete_title, "Tech")),
            timeoutMillis = 5_000,
        )

        // ConfirmDialog handles itself; no hint bar renders behind the modal.
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        composeRule.onNode(
            hasText(fixture.str(R.string.common_rename)) and !hasAnyAncestor(isDialog()),
        ).assertDoesNotExist()
        composeRule.onNode(
            hasText(fixture.str(R.string.folders_hint_add)) and !hasAnyAncestor(isDialog()),
        ).assertDoesNotExist()

        // Right moves focus to the dialog's Delete button.
        val dialogCancel = composeRule.onNode(
            hasText(fixture.str(R.string.dialog_cancel)) and hasAnyAncestor(isDialog()),
        )
        dialogCancel.assertIsFocused()
        dialogCancel.performKeyInput { pressKey(Key.DirectionRight) }

        // Back dismisses the dialog and hands the bar back to the list.
        val dialogDelete = composeRule.onNode(
            hasText(fixture.str(R.string.common_delete)) and hasAnyAncestor(isDialog()),
        )
        dialogDelete.assertIsFocused()
        dialogDelete.performKeyInput { pressKey(Key.Back) }
        composeRule.waitUntilDoesNotExist(
            hasText(fixture.str(R.string.folders_delete_title, "Tech")),
            timeoutMillis = 5_000,
        )
        composeRule.onNode(
            hasText(fixture.str(R.string.common_ok)) and
                hasText(fixture.str(R.string.common_rename)) and
                !hasAnyAncestor(isDialog()),
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText(fixture.str(R.string.common_call)) and
                hasText(fixture.str(R.string.folders_hint_add)) and
                !hasAnyAncestor(isDialog()),
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText(fixture.str(R.string.hintkey_star)) and
                hasText(fixture.str(R.string.common_delete)) and
                !hasAnyAncestor(isDialog()),
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Close").assertDoesNotExist()

        // Back dismissed rather than confirmed: the folder is still here.
        composeRule.onNodeWithText(numberedLabel(0, "Tech")).assertIsDisplayed()
    }
}
