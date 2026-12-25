package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.DpadList

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DpadListWrapTest {
    @get:Rule
    val robot = componentRobot()

    private fun setList(
        items: List<String>,
        wrapUp: Boolean = true,
        selectable: (String) -> Boolean = { true },
    ) {
        robot.show {
            var selected by remember { mutableIntStateOf(0) }
            DpadList(
                items = items,
                keyOf = { it },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = {},
                wrapUp = wrapUp,
                isSelectable = selectable,
            ) { item, focused ->
                Text(if (focused) "$item focused" else item)
            }
        }
    }

    private fun press(key: Key) {
        robot.root().keyEvents { pressKey(key) }
    }

    @Test
    fun `down at the last row wraps to the first`() {
        setList(listOf("a", "b", "c"))

        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)

        robot.text("a focused").requireDisplayed()
    }

    @Test
    fun `up at the first row wraps to the last`() {
        setList(listOf("a", "b", "c"))

        press(Key.DirectionUp)

        robot.text("c focused").requireDisplayed()
    }

    @Test
    fun `up at the first row does not wrap when wrapUp is false`() {
        setList(listOf("a", "b", "c"), wrapUp = false)

        press(Key.DirectionUp)

        robot.text("a focused").requireDisplayed()
        robot.text("c focused").refutePresent()
    }

    @Test
    fun `down wraps past a non-selectable last row`() {
        setList(listOf("a", "b", "c"), selectable = { it != "c" })

        press(Key.DirectionDown)
        press(Key.DirectionDown)

        robot.text("a focused").requireDisplayed()
    }

    @Test
    fun `up wraps past a non-selectable first row`() {
        setList(listOf("a", "b", "c"), selectable = { it != "a" })

        press(Key.DirectionUp)

        robot.text("c focused").requireDisplayed()
    }

    @Test
    fun `a single row list does not crash on wrap`() {
        setList(listOf("a"))

        press(Key.DirectionDown)
        press(Key.DirectionUp)

        robot.text("a focused").requireDisplayed()
    }

    @Test
    fun `an empty list does not crash on wrap`() {
        setList(emptyList())

        press(Key.DirectionDown)
        press(Key.DirectionUp)
    }

    @Test
    fun `selection jumps off a non-selectable first row without any key press`() {
        setList(listOf("hdr", "a", "b"), selectable = { it != "hdr" })

        robot.text("a focused").requireDisplayed()
        robot.text("hdr focused").refutePresent()
    }
}
