package com.crowleysimon.rss.testing.robots

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS
import org.junit.Assert.assertEquals

@OptIn(ExperimentalTestApi::class)
class FeedsRobot(private val app: RssAppRobot) {
    // --- Feeds list ---

    fun awaitFeedsShown(
        sectionHeader: String? = null,
        feedTitle: String? = null,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        if (sectionHeader != null) {
            app.composeRule.waitUntilExactlyOneExists(
                hasText(sectionHeader),
                timeoutMillis = timeoutMillis,
            )
        }
        if (feedTitle != null) {
            app.composeRule.waitUntilExactlyOneExists(
                hasText(feedTitle, substring = true),
                timeoutMillis = timeoutMillis,
            )
        }
    }

    fun awaitFeedFocused(feedText: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFocused(
            hasAnyDescendant(hasText(feedText, substring = true)),
            timeoutMillis,
        )
    }

    fun awaitSelectedFeed(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            app.composeRule.onAllNodes(hasText(label, substring = true) and isSelected())
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    fun openFeedByTap(rowLabel: String) {
        app.composeRule.onNodeWithText(rowLabel).performClick()
    }

    fun openSelectedFeed(expectedFeedTitle: String? = null) {
        app.pressKey(Key.DirectionCenter)
        if (expectedFeedTitle != null) {
            awaitDetailShown(expectedFeedTitle)
        }
    }

    fun openFoldersHint() {
        app.composeRule.onNodeWithText("Folders").performClick()
    }

    fun openSearchHint() {
        app.composeRule.onNodeWithText("Search").performClick()
    }

    fun openAddFeedHint() {
        app.composeRule.onNodeWithText("Add feed").performClick()
    }

    fun openAddFeedByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_CALL)
    fun openFoldersByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_STAR)
    fun openSearchByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_POUND)

    // --- Feed detail ---

    fun awaitDetailShown(
        feedTitle: String? = null,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        if (feedTitle != null) {
            app.composeRule.waitUntilExactlyOneExists(
                hasText("Name: $feedTitle", substring = true),
                timeoutMillis = timeoutMillis,
            )
        } else {
            app.composeRule.waitUntilExactlyOneExists(
                hasText("1 Folder:", substring = true),
                timeoutMillis = timeoutMillis,
            )
        }
    }

    fun awaitDetailListFocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFocused(
            hasAnyDescendant(hasText("Refresh now", substring = true)),
            timeoutMillis,
        )
    }

    fun cycleFolderNext() = app.pressKey(Key.DirectionRight)
    fun cycleFolderPrevious() = app.pressKey(Key.DirectionLeft)

    fun startRename() {
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
        app.awaitFieldFocused()
    }

    fun replaceRenameDraft(newName: String) {
        app.composeRule.onNode(hasSetTextAction()).performTextClearance()
        app.composeRule.onNode(hasSetTextAction()).performTextInput(newName)
    }

    fun commitRename() = app.pressKey(Key.DirectionCenter)

    fun releaseRenameField() {
        app.pressKey(Key.DirectionDown)
        app.awaitFieldUnfocused()
    }

    fun markAllReadInDetail() {
        app.pressKeys(Key.DirectionDown, 3)
        app.pressKey(Key.DirectionCenter)
    }

    fun openUnsubscribeDialog() {
        app.pressKeys(Key.DirectionDown, 4)
        app.pressKey(Key.DirectionCenter)
    }

    // --- Folders ---

    fun awaitFoldersShown(
        folderName: String? = null,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Name: ", substring = true),
            timeoutMillis = timeoutMillis,
        )
        if (folderName != null) {
            app.composeRule.waitUntilExactlyOneExists(
                hasText(folderName, substring = true),
                timeoutMillis = timeoutMillis,
            )
        }
    }

    fun focusFolderList(containingText: String? = null) {
        val matcher = if (containingText != null) {
            app.listContaining(containingText)
        } else {
            app.focusableListMatcher()
        }
        val lists = app.composeRule.onAllNodes(matcher, useUnmergedTree = true)
        assertEquals(1, lists.fetchSemanticsNodes().size)
        lists[0].performSemanticsAction(SemanticsActions.RequestFocus)
        if (containingText != null) {
            awaitFolderListFocused(containingText)
        }
    }

    fun awaitFolderListFocused(
        folderName: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        app.awaitFocused(
            hasAnyDescendant(hasText(folderName, substring = true)),
            timeoutMillis,
        )
    }

    fun focusFolderNameField() {
        app.composeRule.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.RequestFocus)
        app.awaitFieldFocused()
    }

    fun awaitFolderFieldFocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFieldFocused(timeoutMillis)
    }

    fun awaitFolderFieldUnfocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFieldUnfocused(timeoutMillis)
    }

    fun enterFolderName(name: String, clearFirst: Boolean = false) {
        val field = app.composeRule.onNode(hasSetTextAction())
        if (clearFirst) {
            field.performTextClearance()
        }
        field.performTextInput(name)
    }

    fun releaseFolderNameField() {
        app.pressKey(Key.DirectionDown)
    }

    fun startRenameSelectedFolder() {
        app.pressKey(Key.DirectionCenter)
        app.awaitFieldFocused()
    }

    fun commitFolderByCall(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_CALL)
    fun openDeleteFolderDialogByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_STAR)
    fun openDeleteFolderDialogByHint() {
        app.composeRule.onNodeWithText("Delete").performClick()
    }
}
