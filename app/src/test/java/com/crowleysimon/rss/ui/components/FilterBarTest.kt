package com.crowleysimon.rss.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class FilterBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(width: Dp, state: String = "Unread", source: String = "All feeds") {
        val focusRequester = FocusRequester()
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.width(width)) {
                    FilterBar(
                        stateLabel = state,
                        sourceLabel = source,
                        focusedField = null,
                        onFocusedFieldChange = {},
                        onActivateField = {},
                        onEnterList = {},
                        focusRequester = focusRequester,
                    )
                }
            }
        }
    }

    @Test
    fun `below 220dp the chips drop the State and Source prefixes`() {
        show(200.dp)

        composeRule.onNodeWithText("Unread").assertIsDisplayed()
        composeRule.onNodeWithText("All feeds").assertIsDisplayed()
        composeRule.onNodeWithText("State: Unread").assertDoesNotExist()
        composeRule.onNodeWithText("Source: All feeds").assertDoesNotExist()
    }

    @Test
    fun `at 360dp the chips keep the prefixed labels`() {
        show(360.dp)

        composeRule.onNodeWithText("State: Unread").assertIsDisplayed()
        composeRule.onNodeWithText("Source: All feeds").assertIsDisplayed()
        composeRule.onNodeWithText("Unread").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the longest state value stays one bounded line below the threshold`() {
        show(200.dp, state = "Saved Offline")

        val chip = composeRule.onNodeWithText("Saved Offline").getUnclippedBoundsInRoot()
        // Bounds include the chip's 6 dp top/bottom padding, so one label line is
        // ~28 dp and two are ~44 dp: this fails if `maxLines = 1` is lost and the
        // value wraps. Whether a fitted chip ellipsises or clips is not
        // semantics-observable; the exact-node lookup above is what proves the
        // compact path rendered the bare value.
        assertTrue("chip wrapped to ${chip.height}", chip.height < 40.dp)
    }
}
