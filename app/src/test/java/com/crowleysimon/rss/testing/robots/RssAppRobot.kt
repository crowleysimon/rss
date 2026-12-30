package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.testing.dispatchKey as activityDispatchKey
import com.crowleysimon.rss.testing.dispatchKeyDown as activityDispatchKeyDown
import com.crowleysimon.rss.testing.dispatchKeyUp as activityDispatchKeyUp
import org.junit.rules.TestRule

/**
 * Layer-4 `MainActivity` driver for Robolectric end-to-end flow tests.
 *
 * Exposes [composeRule] directly for one-off assertions instead of wrapping Compose APIs,
 * and provides typed per-screen domain robots for shared navigation and interactions.
 */
class RssAppRobot(
    val composeRule: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity> =
        createAndroidComposeRule<MainActivity>(),
) : TestRule by composeRule {
    val activity: MainActivity get() = composeRule.activity

    val timeline = TimelineRobot(this)
    val reader = ReaderRobot(this)
    val feeds = FeedsRobot(this)
    val addFeed = AddFeedRobot(this)
    val search = SearchRobot(this)
    val more = MoreMenuRobot(this)
    val settings = SettingsRobot(this)
    val confirmDialog = ConfirmDialogRobot(this)

    fun onActivity(action: (MainActivity) -> Unit) =
        composeRule.activityRule.scenario.onActivity(action)

    fun recreate() = composeRule.activityRule.scenario.recreate()

    fun goBack() {
        onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    fun pressKey(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
    }

    fun pressKeys(key: Key, count: Int) {
        repeat(count) { pressKey(key) }
    }

    fun pressDigit(digit: Int) {
        val key = when (digit) {
            0 -> Key.Zero
            1 -> Key.One
            2 -> Key.Two
            3 -> Key.Three
            4 -> Key.Four
            5 -> Key.Five
            6 -> Key.Six
            7 -> Key.Seven
            8 -> Key.Eight
            9 -> Key.Nine
            else -> error("Expected digit 0..9, got $digit")
        }
        pressKey(key)
    }

    fun dispatchKey(keyCode: Int, repeatCount: Int = 0): Boolean {
        var consumed = false
        composeRule.runOnUiThread { consumed = activity.activityDispatchKey(keyCode, repeatCount) }
        return consumed
    }

    fun dispatchKeyDown(keyCode: Int, repeatCount: Int): Boolean {
        var consumed = false
        composeRule.runOnUiThread {
            consumed = activity.activityDispatchKeyDown(keyCode, repeatCount)
        }
        return consumed
    }

    fun dispatchKeyUp(keyCode: Int, repeatCount: Int) {
        composeRule.runOnUiThread { activity.activityDispatchKeyUp(keyCode, repeatCount) }
    }

    fun holdKey(keyCode: Int, repeats: Int = 3) {
        composeRule.onRoot().performKeyInput { activity.activityDispatchKeyDown(keyCode, 0) }
        for (repeat in 1..repeats) {
            composeRule.onRoot().performKeyInput { activity.activityDispatchKeyDown(keyCode, repeat) }
        }
        composeRule.onRoot().performKeyInput { activity.activityDispatchKeyUp(keyCode, repeats) }
    }

    fun waitForIdle() = composeRule.waitForIdle()

    fun await(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis, condition = condition)
    }

    internal fun awaitFocused(
        inside: SemanticsMatcher,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            composeRule.onAllNodes(focusedNodeMatcher.and(inside))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    internal fun awaitNoFocus(
        inside: SemanticsMatcher,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            composeRule.onAllNodes(focusedNodeMatcher.and(inside))
                .fetchSemanticsNodes()
                .isEmpty()
        }
    }

    internal fun awaitFieldFocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        awaitFocused(hasSetTextAction(), timeoutMillis)
    }

    internal fun awaitFieldUnfocused(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        awaitNoFocus(hasSetTextAction(), timeoutMillis)
    }

    internal fun focusableListMatcher(): SemanticsMatcher =
        SemanticsMatcher("focusable list") { node ->
            node.config.contains(SemanticsActions.RequestFocus) &&
                !node.config.contains(SemanticsProperties.Text) &&
                !node.config.contains(SemanticsActions.OnClick)
        }

    internal fun listContaining(text: String, substring: Boolean = true): SemanticsMatcher =
        focusableListMatcher().and(hasAnyDescendant(hasText(text, substring = substring)))

    internal companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 5_000L

        val focusedNodeMatcher = SemanticsMatcher("focused nodes") {
            it.config.contains(SemanticsProperties.Focused) &&
                it.config[SemanticsProperties.Focused]
        }
    }
}
