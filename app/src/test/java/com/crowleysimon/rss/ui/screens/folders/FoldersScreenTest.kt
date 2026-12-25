package com.crowleysimon.rss.ui.screens.folders

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import com.crowleysimon.rss.testing.robots.*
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
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = foldersScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()




    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun `an empty library shows the name field while the actions wait for the list`() {
        robot.show()
        robot.focusTheNameField()

        robot.text(fixture.str(R.string.common_folders)).requireDisplayed()
        robot.text(fixture.str(R.string.folders_name_label)).requireDisplayed()
        robot.text(fixture.str(R.string.folders_empty)).requireDisplayed()
        // The field opens owning the IME, so the action hints only return once
        // Down has handed focus to the list.
        robot.text(fixture.str(R.string.folders_hint_add)).refutePresent()
    }

    @Test
    fun downFromTheNameFieldReachesTheEmptyList() {
        // The covering test: the DpadList Box is focusable even with no rows, so
        // Down must hand focus over. Keeping it in the field is what let the T9
        // IME swallow Back and Call with no key able to escape.
        robot.show()
        robot.focusTheNameField()
        robot.select(editableMatcher()).enterText("Sport")

        robot.key(Key.DirectionDown)

        robot.awaitNoFocus(editableMatcher())
        robot.select(editableMatcher()).requireUnfocused()
        // The escape drops the IME without touching the draft in the field.
        robot.text("Sport").requireDisplayed()
    }

    @Test
    fun `call commits the typed folder once down has left the empty field`() {
        robot.show()
        robot.focusTheNameField()
        robot.select(editableMatcher()).enterText("Sport")

        robot.key(Key.DirectionDown)
        robot.awaitNoFocus(editableMatcher())

        // MainActivity routes KEYCODE_CALL to AppController.handleKey(HardwareKey.Call);
        // with the field no longer focused the screen's gate lets the commit through.
        robot.runOnUiThread { fixture.controller.handleKey(HardwareKey.Call) }
        robot.awaitAny(textMatcher(numberedLabel(0, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
    }

    @Test
    fun `the hint bar shows the actions only once the field hands focus to the list`() {
        robot.show()
        robot.focusTheNameField()

        // While the field owns the IME the action keys are gated, so the bar
        // only promises the Down · List escape.
        robot.text(fixture.str(R.string.folders_hint_list)).requireDisplayed()
        robot.text(fixture.str(R.string.folders_hint_add)).refutePresent()
        robot.text(fixture.str(R.string.common_rename)).refutePresent()
        robot.text("Close").refutePresent()

        robot.key(Key.DirectionDown)
        robot.awaitNoFocus(editableMatcher())

        robot.text(fixture.str(R.string.folders_hint_add)).requireDisplayed()
        robot.text(fixture.str(R.string.common_rename)).requireDisplayed()
        robot.text(fixture.str(R.string.common_delete)).requireDisplayed()
        robot.text("Close").refutePresent()
    }

    @Test
    fun `lists folders in order with their number and count`() {
        runBlocking {
            fixture.addFolder("News")
            fixture.addFolder("Tech")
        }
        robot.show()

        robot.awaitAny(textMatcher(numberedLabel(0, "News")), timeoutMillis = 5_000)
        robot.text(numberedLabel(0, "News")).requireDisplayed()
        robot.text(numberedLabel(1, "Tech")).requireDisplayed()
        // ScreenHeader appends the count after two spaces.
        robot.text("  2").requireDisplayed()
    }

    @Test
    fun `typing a name into the field is what the user sees`() {
        robot.show()

        robot.select(editableMatcher()).enterText("Sport")

        robot.text("Sport").requireDisplayed()
    }

    @Test
    fun imeDoneCommitsTheTypedFolder() {
        robot.show()
        robot.focusTheNameField()
        robot.select(editableMatcher()).enterText("News")

        // 0044: the T9 IME consumed OK/Enter, so the field never committed.
        // Its Done action must run the same commit the hardware keys do.
        robot.editable().submitIme()
        robot.awaitAny(textMatcher(numberedLabel(0, "News")), timeoutMillis = 5_000)

        robot.text(numberedLabel(0, "News")).requireDisplayed()
        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("News"), folders.map { it.name })
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheNameField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        robot.show()
        robot.focusTheNameField()

        // 0003: '9to5' rendered as 'Wtoj' because the T9 IME remapped the
        // digits the field never claimed.
        robot.pressDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        robot.select(editableMatcher()).clear()
        robot.holdDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")
    }

    @Test
    fun `the add hint stores the typed folder`() {
        robot.show()
        robot.focusTheNameField()
        robot.select(editableMatcher()).enterText("Sport")

        // The add hint belongs to the list's hint set; Down is the field's escape.
        robot.key(Key.DirectionDown)
        robot.awaitNoFocus(editableMatcher())

        robot.text(fixture.str(R.string.folders_hint_add))
            .click()
        robot.awaitAny(textMatcher(numberedLabel(0, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
    }

    @Test
    fun `the delete hint asks which folder and what happens to its feeds`() {
        runBlocking { fixture.addFolder("Sport") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        robot.escapeToTheList()

        robot.text(fixture.str(R.string.common_delete)).click()

        // The dialog has to name the folder and warn that its feeds survive,
        // otherwise a user cannot tell a folder delete from an unsubscribe.
        robot.text(fixture.str(R.string.folders_delete_title, "Sport")).requireDisplayed()
        robot.text(fixture.str(R.string.folders_delete_message)).requireDisplayed()
    }

    @Test
    fun `confirming the delete removes the folder`() {
        runBlocking { fixture.addFolder("Sport") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        robot.escapeToTheList()
        robot.text(fixture.str(R.string.common_delete)).click()
        robot.awaitAny(textMatcher(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        // Both the hint bar and the dialog say "Delete", so scope to the one
        // inside the dialog.
        robot.select(textMatcher(fixture.str(R.string.common_delete)) and insideDialog())
            .click()
        robot.awaitNone(textMatcher(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(emptyList<String>(), folders.map { it.name })
    }

    @Test
    fun `dismissing the delete dialog keeps the folder`() {
        runBlocking { fixture.addFolder("Sport") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Sport")), timeoutMillis = 5_000)
        robot.escapeToTheList()
        robot.text(fixture.str(R.string.common_delete)).click()
        robot.awaitAny(textMatcher(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        // The hint bar also names Cancel while the dialog owns focus, so scope the
        // click to the dialog's dismiss button.
        robot.select(
            textMatcher(fixture.str(R.string.dialog_cancel)) and insideDialog(),
        ).click()
        robot.awaitNone(textMatcher(fixture.str(R.string.folders_delete_title, "Sport")), timeoutMillis = 5_000)

        val folders = runBlocking { fixture.repository.observeFolders().first() }
        assertEquals(listOf("Sport"), folders.map { it.name })
        robot.text(numberedLabel(0, "Sport")).requireDisplayed()
    }

    @Test
    fun deleteDialogHidesHintBarAndBackRestoresTheListHints() {
        runBlocking { fixture.addFolder("Tech") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Tech")), timeoutMillis = 5_000)
        robot.escapeToTheList()

        // Before the dialog the list owns the bar.
        robot.select(
            textMatcher(fixture.str(R.string.common_ok)) and
                textMatcher(fixture.str(R.string.common_rename)) and
                !insideDialog(),
        ).requireDisplayed()

        robot.select(
            textMatcher(fixture.str(R.string.common_delete)) and !insideDialog(),
        ).click()
        robot.awaitAny(textMatcher(fixture.str(R.string.folders_delete_title, "Tech")), timeoutMillis = 5_000)

        // ConfirmDialog handles itself; no hint bar renders behind the modal.
        robot.tag("hint-bar").refutePresent()
        robot.select(
            textMatcher(fixture.str(R.string.common_rename)) and !insideDialog(),
        ).refutePresent()
        robot.select(
            textMatcher(fixture.str(R.string.folders_hint_add)) and !insideDialog(),
        ).refutePresent()

        // Right moves focus to the dialog's Delete button.
        val dialogCancel = robot.select(
            textMatcher(fixture.str(R.string.dialog_cancel)) and insideDialog(),
        )
        dialogCancel.requireFocused()
        dialogCancel.key(Key.DirectionRight)

        // Back dismisses the dialog and hands the bar back to the list.
        val dialogDelete = robot.select(
            textMatcher(fixture.str(R.string.common_delete)) and insideDialog(),
        )
        dialogDelete.requireFocused()
        dialogDelete.key(Key.Back)
        robot.awaitNone(textMatcher(fixture.str(R.string.folders_delete_title, "Tech")), timeoutMillis = 5_000)
        robot.select(
            textMatcher(fixture.str(R.string.common_ok)) and
                textMatcher(fixture.str(R.string.common_rename)) and
                !insideDialog(),
        ).requireDisplayed()
        robot.select(
            textMatcher(fixture.str(R.string.common_call)) and
                textMatcher(fixture.str(R.string.folders_hint_add)) and
                !insideDialog(),
        ).requireDisplayed()
        robot.select(
            textMatcher(fixture.str(R.string.hintkey_star)) and
                textMatcher(fixture.str(R.string.common_delete)) and
                !insideDialog(),
        ).requireDisplayed()
        robot.text("Close").refutePresent()

        // Back dismissed rather than confirmed: the folder is still here.
        robot.text(numberedLabel(0, "Tech")).requireDisplayed()
    }
}
