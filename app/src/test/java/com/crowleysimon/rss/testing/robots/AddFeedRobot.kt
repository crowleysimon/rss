package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class AddFeedRobot(private val app: RssAppRobot) {
    fun awaitShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("URL: ", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun focusUrlField() {
        app.composeRule.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.RequestFocus)
        app.awaitFieldFocused()
    }

    fun awaitFieldFocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFieldFocused(timeoutMillis)
    }

    fun submitQuery(text: String) {
        focusUrlField()
        app.composeRule.onNode(hasSetTextAction()).performTextInput(text)
        app.pressKey(Key.DirectionDown)
    }

    fun openSelectedResult() {
        app.pressKey(Key.DirectionCenter)
    }

    fun awaitPreviewShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Feed preview"),
            timeoutMillis = timeoutMillis,
        )
        app.composeRule.waitUntilDoesNotExist(
            hasText("Add feed"),
            timeoutMillis = timeoutMillis,
        )
    }

    fun awaitPreviewAction(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText(label),
            timeoutMillis = timeoutMillis,
        )
    }

    fun pressPreviewRow(rowNumber: Int) {
        app.pressDigit(rowNumber)
    }
}
