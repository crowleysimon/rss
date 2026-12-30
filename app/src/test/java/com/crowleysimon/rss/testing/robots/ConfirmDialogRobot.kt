package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class ConfirmDialogRobot(private val app: RssAppRobot) {
    fun awaitShown(title: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = timeoutMillis)
    }

    fun awaitDismissed(title: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilDoesNotExist(hasText(title), timeoutMillis = timeoutMillis)
    }

    fun confirm(buttonLabel: String) {
        app.composeRule.onNode(hasText(buttonLabel) and hasAnyAncestor(isDialog())).performClick()
    }

    fun cancel(buttonLabel: String = "Cancel") {
        app.composeRule.onNode(hasText(buttonLabel) and hasAnyAncestor(isDialog())).performClick()
    }
}
