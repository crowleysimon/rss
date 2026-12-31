package com.crowleysimon.rss.testing.robots

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class TimelineRobot(private val app: RssAppRobot) {
    fun awaitLoaded(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("State: Unread", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun awaitHeader(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = timeoutMillis)
    }

    fun awaitArticle(title: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = timeoutMillis)
    }

    fun openFirstArticle() {
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
    }

    fun openArticleAt(index: Int) {
        app.pressKey(Key.DirectionDown)
        app.pressKeys(Key.DirectionDown, index)
        app.pressKey(Key.DirectionCenter)
    }

    fun openArticleByTap(title: String) {
        app.composeRule.onNodeWithText(title).performClick()
    }

    fun openMoreByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_STAR)

    fun openMore(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): MoreMenuRobot {
        openMoreByKey()
        return app.more.apply { awaitShown(timeoutMillis) }
    }

    fun openSearchByKey(): Boolean = app.dispatchKey(KeyEvent.KEYCODE_POUND)

    fun openSearch(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): SearchRobot {
        openSearchByKey()
        return app.search.apply { awaitShown(timeoutMillis) }
    }

    fun openSourcePicker(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.pressKey(Key.DirectionRight)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = timeoutMillis)
    }

    fun cycleStateFilter(times: Int = 1) {
        app.pressKeys(Key.DirectionCenter, times)
    }

    fun openAllFilter(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        cycleStateFilter()
        app.composeRule.waitUntilExactlyOneExists(
            hasText("State: All", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun openSavedOfflineFilter(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        cycleStateFilter(3)
        app.composeRule.waitUntilExactlyOneExists(
            hasText("State: Saved Offline", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun focusList() {
        app.pressKey(Key.DirectionDown)
    }

    fun returnToFilterBar() {
        app.pressKey(Key.DirectionUp)
    }

    fun tapMoreHint() {
        app.composeRule.onNodeWithText("More").performClick()
    }

    fun tapSearchHint() {
        app.composeRule.onNodeWithText("Search").performClick()
    }

    fun tapListHint() {
        app.composeRule.onNodeWithText("List").performClick()
    }
}
