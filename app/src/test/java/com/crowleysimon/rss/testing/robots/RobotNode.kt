package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.DpRect

/** Compose collection assertions stay in the robot support package. */
class RobotNodes internal constructor(private val nodes: SemanticsNodeInteractionCollection) {
    fun requireCount(expected: Int) = apply { nodes.assertCountEquals(expected) }
    fun fetch(): List<SemanticsNode> = nodes.fetchSemanticsNodes()
    fun filter(selector: RobotSelector) = RobotNodes(nodes.filter(selector.matcher))
    operator fun get(index: Int) = RobotNode(nodes[index])
}

/** Compose node assertions and mechanics stay in the robot support package. */
class RobotNode internal constructor(private val node: SemanticsNodeInteraction) {
    fun requireDisplayed() = apply { node.assertIsDisplayed() }
    fun requireSelected() = apply { node.assertIsSelected() }
    fun requireNotSelected() = apply { node.assertIsNotSelected() }
    fun requireFocused() = apply { node.assertIsFocused() }
    fun requireUnfocused() = apply { node.assertIsNotFocused() }
    fun requireEnabled() = apply { node.assertIsEnabled() }
    fun requireDisabled() = apply { node.assertIsNotEnabled() }
    fun requirePresent() = apply { node.assertExists() }
    fun refutePresent() = apply { node.assertDoesNotExist() }
    fun requireText(value: String) = apply { node.assertTextEquals(value) }
    fun requireSubstring(value: String, substring: Boolean = false, ignoreCase: Boolean = false) = apply {
        node.assertTextContains(value, substring, ignoreCase)
    }
    fun refuteText(value: String, ignoreCase: Boolean = false) = apply {
        node.assert(!hasText(value, ignoreCase = ignoreCase))
    }
    fun requireEmptyEditableText() = apply {
        node.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText, AnnotatedString("")))
    }
    fun requireContentDescription(value: String) = apply { node.assertContentDescriptionEquals(value) }
    fun requireSelector(selector: RobotSelector) = apply { node.assert(selector.matcher) }
    fun refuteSelector(selector: RobotSelector) = apply { node.assert(!selector.matcher) }
    fun requestFocus() = apply { node.requestFocus() }
    fun click() = apply { node.performClick() }
    fun clear() = apply { node.performTextClearance() }
    fun enterText(value: String) = apply { node.performTextInput(value) }
    fun submitIme() = apply { node.performImeAction() }
    fun selectRange(selection: TextRange) = apply { node.performTextInputSelection(selection) }
    fun selectAllText() = apply { node.performTextInputSelection(TextRange(0, Int.MAX_VALUE)) }
    fun key(key: androidx.compose.ui.input.key.Key) = apply { node.performKeyInput { pressKey(key) } }
    fun keyEvents(events: androidx.compose.ui.test.KeyInjectionScope.() -> Unit) = apply { node.performKeyInput(events) }
    fun <T : Function<Boolean>> performAction(
        action: SemanticsPropertyKey<AccessibilityAction<T>>,
        arguments: (T) -> Unit,
    ) = apply {
        node.performSemanticsAction(action, arguments)
    }
    fun performAction(action: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>) = apply {
        node.performSemanticsAction(action)
    }
    fun scrollTo(selector: RobotSelector) = apply { node.performScrollToNode(selector.matcher) }
    fun image() = node.captureToImage()
    fun debugDescription() = node.printToString()
    fun bounds(): DpRect = node.getBoundsInRoot()
    fun fetch(): SemanticsNode = node.fetchSemanticsNode()
    fun <T> read(block: (SemanticsNode) -> T): T = block(node.fetchSemanticsNode())
    fun boundsInRoot(): DpRect = node.getUnclippedBoundsInRoot()
    /** Original assertion: read the layout result through its real semantics action. */
    fun assertEllipsized() {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        org.junit.Assert.assertEquals(TextOverflow.Ellipsis, results.first().layoutInput.overflow)
    }
}
