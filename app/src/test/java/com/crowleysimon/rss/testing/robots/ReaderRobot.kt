package com.crowleysimon.rss.testing.robots

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class ReaderRobot(private val app: RssAppRobot) {
    fun awaitShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = timeoutMillis)
    }

    fun awaitArticle(title: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = timeoutMillis)
    }

    fun awaitEnabledHint(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            app.composeRule.onAllNodes(hasText(label) and isEnabled())
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    fun openActions(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.pressKey(Key.DirectionCenter)
        awaitActionsShown(timeoutMillis)
    }

    fun openActionsByTap(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.onNodeWithText("Actions").performClick()
        awaitActionsShown(timeoutMillis)
    }

    fun awaitActionsShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            app.composeRule.onAllNodes(hasText("1 Star")).fetchSemanticsNodes().isNotEmpty() ||
                app.composeRule.onAllNodes(hasText("1 Unstar")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    fun awaitActionLabel(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText(label), timeoutMillis = timeoutMillis)
    }

    fun nextArticle() {
        app.pressKey(Key.DirectionRight)
    }

    fun previousArticle() {
        app.pressKey(Key.DirectionLeft)
    }

    fun toggleStarByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_CALL)

    fun pressActionRow(rowNumber: Int) {
        app.pressKeys(Key.DirectionDown, rowNumber - 1)
        app.pressKey(Key.DirectionCenter)
    }

    fun toggleStarInActions() = pressActionRow(1)
    fun shareInActions() = pressActionRow(2)
    fun openInBrowserInActions() = pressActionRow(3)
    fun markUnreadInActions() = pressActionRow(4)
    fun toggleSaveOfflineInActions() = pressActionRow(5)
}
