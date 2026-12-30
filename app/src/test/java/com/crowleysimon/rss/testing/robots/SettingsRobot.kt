package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class SettingsRobot(private val app: RssAppRobot) {
    fun awaitShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("1 Theme:", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun awaitRow(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText(label), timeoutMillis = timeoutMillis)
    }

    fun pressRow(rowNumber: Int) {
        app.pressKeys(Key.DirectionDown, rowNumber - 1)
        app.pressKey(Key.DirectionCenter)
    }

    fun cycleCurrentRowUntil(expectedLabel: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.pressKey(Key.DirectionCenter)
        awaitRow(expectedLabel, timeoutMillis)
    }

    fun tapRow(label: String) {
        app.composeRule.onNodeWithText(label).performClick()
    }
}
