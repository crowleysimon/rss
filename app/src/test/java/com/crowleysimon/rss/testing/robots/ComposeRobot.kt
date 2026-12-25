package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.*
import androidx.compose.ui.test.pressKey as composePressKey
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.test.waitUntilExactlyOneExists
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import org.junit.runner.Description
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

class RobotSelector internal constructor(internal val matcher: SemanticsMatcher) {
    infix fun and(other: RobotSelector) = RobotSelector(matcher and other.matcher)
    infix fun or(other: RobotSelector) = RobotSelector(matcher or other.matcher)
    operator fun not() = RobotSelector(!matcher)

    companion object {
        fun <T> expectValue(key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>, value: T) =
            RobotSelector(SemanticsMatcher.expectValue(key, value))
    }
}

fun textMatcher(value: String, substring: Boolean = false, ignoreCase: Boolean = false) =
    RobotSelector(hasText(value, substring = substring, ignoreCase = ignoreCase))

fun editableMatcher() = RobotSelector(hasSetTextAction())
fun insideDialog() = RobotSelector(hasAnyAncestor(isDialog()))
fun dialogMatcher() = RobotSelector(isDialog())
fun enabledMatcher() = RobotSelector(isEnabled())
fun disabledMatcher() = RobotSelector(isNotEnabled())
fun selectedMatcher() = RobotSelector(isSelected())
fun unselectedMatcher() = RobotSelector(isNotSelected())
fun scrollableMatcher() = RobotSelector(hasScrollAction())
fun ancestor(selector: RobotSelector) = RobotSelector(hasAnyAncestor(selector.matcher))
fun containing(selector: RobotSelector) = RobotSelector(hasAnyDescendant(selector.matcher))
fun matcher(description: String, predicate: (androidx.compose.ui.semantics.SemanticsNode) -> Boolean) =
    RobotSelector(SemanticsMatcher(description, predicate))
fun tagMatcher(value: String) = RobotSelector(hasTestTag(value))
fun descriptionMatcher(value: String, substring: Boolean = false, ignoreCase: Boolean = false) =
    RobotSelector(hasContentDescription(value, substring = substring, ignoreCase = ignoreCase))

/** Exact Compose pressKey forwarding, imported with the robot helpers for key-event blocks. */
fun androidx.compose.ui.test.KeyInjectionScope.pressKey(key: Key) = composePressKey(key)

/** A robot that delegates every part of JUnit and Compose to the original rule. */
open class ComposeRobot(protected val composeRule: ComposeTestRule) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = composeRule.apply(base, description)

    val mainClock get() = composeRule.mainClock

    enum class Direction { Up, Down, Left, Right, Enter }

    private fun Direction.key(): Key = when (this) {
        Direction.Up -> Key.DirectionUp
        Direction.Down -> Key.DirectionDown
        Direction.Left -> Key.DirectionLeft
        Direction.Right -> Key.DirectionRight
        Direction.Enter -> Key.DirectionCenter
    }

    fun select(selector: RobotSelector, useUnmergedTree: Boolean = false) =
        RobotNode(composeRule.onNode(selector.matcher, useUnmergedTree))
    fun text(
        value: String,
        substring: Boolean = false,
        ignoreCase: Boolean = false,
        useUnmergedTree: Boolean = false,
    ) = RobotNode(composeRule.onNodeWithText(value, substring, ignoreCase, useUnmergedTree))

    fun tag(value: String, useUnmergedTree: Boolean = false) =
        RobotNode(composeRule.onNodeWithTag(value, useUnmergedTree))

    fun contentDescription(value: String, substring: Boolean = false, ignoreCase: Boolean = false) =
        RobotNode(composeRule.onNodeWithContentDescription(value, substring, ignoreCase))

    fun nickname(value: String) = tag("nickname-$value")
    fun editable() = select(editableMatcher())
    fun hint() = tag("hint-bar")
    fun root() = RobotNode(composeRule.onRoot())
    fun scrollable() = select(RobotSelector(hasScrollAction()))
    fun dialogText(value: String, inside: Boolean = true) =
        select(textMatcher(value) and (if (inside) insideDialog() else !insideDialog()))

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    fun await(selector: RobotSelector, timeoutMillis: Long = 5_000) =
        composeRule.waitUntilExactlyOneExists(selector.matcher, timeoutMillis)

    fun awaitAny(selector: RobotSelector, timeoutMillis: Long = 5_000) =
        composeRule.waitUntilAtLeastOneExists(selector.matcher, timeoutMillis)

    fun awaitNone(selector: RobotSelector, timeoutMillis: Long = 5_000) =
        composeRule.waitUntilDoesNotExist(selector.matcher, timeoutMillis)

    fun awaitText(value: String, substring: Boolean = false, ignoreCase: Boolean = false, timeoutMillis: Long = 5_000) =
        await(textMatcher(value, substring, ignoreCase), timeoutMillis)

    fun awaitAnyText(value: String, substring: Boolean = false, ignoreCase: Boolean = false, timeoutMillis: Long = 5_000) =
        awaitAny(textMatcher(value, substring, ignoreCase), timeoutMillis)

    fun awaitTag(value: String, timeoutMillis: Long = 5_000) = await(tagMatcher(value), timeoutMillis)
    fun awaitAnyTag(value: String, timeoutMillis: Long = 5_000) = awaitAny(tagMatcher(value), timeoutMillis)
    fun awaitEditable(timeoutMillis: Long = 5_000) = await(editableMatcher(), timeoutMillis)
    fun awaitContentDescription(value: String, timeoutMillis: Long = 5_000) =
        await(descriptionMatcher(value), timeoutMillis)

    fun awaitNoText(value: String, substring: Boolean = false, ignoreCase: Boolean = false, timeoutMillis: Long = 5_000) =
        awaitNone(textMatcher(value, substring, ignoreCase), timeoutMillis)

    fun awaitNoTag(value: String, timeoutMillis: Long = 5_000) = awaitNone(tagMatcher(value), timeoutMillis)
    fun awaitNoEditable(timeoutMillis: Long = 5_000) = awaitNone(editableMatcher(), timeoutMillis)
    fun idle() = composeRule.waitForIdle()
    fun <T> runOnIdle(action: () -> T): T = composeRule.runOnIdle(action)
    fun <T> runOnUiThread(action: () -> T): T = composeRule.runOnUiThread(action)
    fun waitUntil(timeoutMillis: Long = 5_000, condition: () -> Boolean) =
        composeRule.waitUntil(timeoutMillis, condition)

    fun awaitFieldFocused(timeoutMillis: Long = 5_000) =
        awaitOptionalFocus(editableMatcher(), timeoutMillis)

    fun awaitFocus(label: String, substring: Boolean = true, timeoutMillis: Long = 5_000) =
        await(RobotSelector(hasAnyDescendant(hasText(label, substring = substring)) and focusedNodes), timeoutMillis)

    /** Keeps the original descendants predicate; zero matching focused nodes does not imply non-focus. */
    fun awaitOptionalFocus(selector: RobotSelector, timeoutMillis: Long = 5_000) =
        composeRule.waitUntil(timeoutMillis) {
            composeRule.onAllNodes(focusedNodes and selector.matcher).fetchSemanticsNodes().isNotEmpty()
        }

    fun awaitOptionalUnfocused(selector: RobotSelector, timeoutMillis: Long = 5_000) =
        composeRule.waitUntil(timeoutMillis) {
            composeRule.onAllNodes(focusedNodes and selector.matcher).fetchSemanticsNodes().isEmpty()
        }

    fun requireTextCount(value: String, ignoreCase: Boolean = false, expected: Int) =
        composeRule.onAllNodesWithText(value, ignoreCase = ignoreCase).assertCountEquals(expected)

    fun texts(value: String, substring: Boolean = false, ignoreCase: Boolean = false, useUnmergedTree: Boolean = false) =
        RobotNodes(composeRule.onAllNodesWithText(value, substring, ignoreCase, useUnmergedTree))

    fun tagCount(value: String, unmerged: Boolean = false) =
        composeRule.onAllNodesWithTag(value, useUnmergedTree = unmerged).fetchSemanticsNodes().size

    fun key(key: Key) = composeRule.onRoot().performKeyInput { pressKey(key) }
    fun all(selector: RobotSelector, useUnmergedTree: Boolean = false) =
        RobotNodes(composeRule.onAllNodes(selector.matcher, useUnmergedTree))
    fun tags(value: String, useUnmergedTree: Boolean = false) =
        RobotNodes(composeRule.onAllNodesWithTag(value, useUnmergedTree))
    fun key(direction: Direction) = key(direction.key())
    fun down() = key(Direction.Down)
    fun up() = key(Direction.Up)
    fun left() = key(Direction.Left)
    fun right() = key(Direction.Right)
    fun enter() = key(Key.DirectionCenter)
    fun pressDigitsInOrder() = composeRule.pressDigitsInOrder()
    fun holdDigitsInOrder() = composeRule.holdDigitsInOrder()
}
