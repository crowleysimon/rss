package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.DpadList

import androidx.compose.material3.Text
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DpadListFocusTest {
    @get:Rule
    val robot = componentRobot()

    private fun setList(focusRequester: FocusRequester, autoFocus: Boolean) {
        robot.show {
            DpadList(
                items = listOf("one", "two"),
                keyOf = { it },
                selectedIndex = 0,
                onSelectedIndexChange = {},
                onConfirm = {},
                autoFocus = autoFocus,
                focusRequester = focusRequester,
            ) { item, focused ->
                Text(if (focused) "$item focused" else item)
            }
        }
    }

    @Test
    fun `the selected row is not drawn focused while the list is unfocused`() {
        setList(FocusRequester(), autoFocus = false)

        robot.text("one focused").refutePresent()
        robot.text("one").requireDisplayed()
    }

    @Test
    fun `the selected row is drawn focused once the list has focus`() {
        setList(FocusRequester(), autoFocus = true)

        robot.text("one focused").requireDisplayed()
    }

    @Test
    fun `a stale selected index does not crash on Up`() {
        var selected = 5
        robot.show {
            DpadList(
                items = listOf("a", "b"),
                keyOf = { it },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = {},
            ) { item, _ -> Text(item) }
        }

        robot.root().keyEvents { pressKey(Key.DirectionUp) }

        robot.runOnIdle { assertEquals(1, selected) }
    }
}
