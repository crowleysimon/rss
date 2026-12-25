package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.DpadList

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DpadListNumberTest {
    @get:Rule
    val robot = componentRobot()

    @Test
    fun `number keys confirm only the numbered items`() {
        val confirmed = mutableListOf<String>()
        robot.show {
            DpadList(
                items = listOf("one", "two", "three"),
                keyOf = { it },
                selectedIndex = 0,
                onSelectedIndexChange = {},
                onConfirm = { confirmed += it },
                numberedItems = 2,
            ) { item, _ -> Text(item) }
        }

        robot.root().keyEvents { pressKey(Key.One) }
        robot.root().keyEvents { pressKey(Key.Two) }
        robot.root().keyEvents { pressKey(Key.Three) }

        assertEquals(listOf("one", "two"), confirmed)
    }

    @Test
    fun `number keys count only selectable rows`() {
        val confirmed = mutableListOf<String>()
        robot.show {
            var selected by remember { mutableIntStateOf(0) }
            DpadList(
                items = listOf("# heading", "one", "two"),
                keyOf = { it },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = { confirmed += it },
                numberedItems = 2,
                isSelectable = { !it.startsWith("#") },
            ) { item, _ -> Text(item) }
        }

        robot.root().keyEvents { pressKey(Key.One) }
        robot.root().keyEvents { pressKey(Key.Two) }

        assertEquals(listOf("one", "two"), confirmed)
    }
}
