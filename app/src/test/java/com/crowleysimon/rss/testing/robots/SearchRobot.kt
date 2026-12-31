package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class SearchRobot(private val app: RssAppRobot) {
    fun awaitShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Search: ", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun focusQueryField() {
        app.composeRule.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.RequestFocus)
        app.awaitFieldFocused()
    }

    fun awaitFieldFocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFieldFocused(timeoutMillis)
    }

    fun typeQuery(text: String) {
        app.composeRule.onNode(hasSetTextAction()).performTextInput(text)
    }

    fun enterResultsList() {
        app.pressKey(Key.DirectionDown)
    }

    fun awaitResultsFocused(text: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFocused(hasAnyDescendant(hasText(text, substring = true)), timeoutMillis)
    }

    fun awaitResultsListFocused(text: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFocused(app.listContaining(text), timeoutMillis)
    }

    fun openFirstResult() {
        enterResultsList()
        app.pressKey(Key.DirectionCenter)
    }

    fun tapResultsHint() {
        app.composeRule.onNodeWithText("Results").performClick()
    }

    fun awaitFieldUnfocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFieldUnfocused(timeoutMillis)
    }
}
