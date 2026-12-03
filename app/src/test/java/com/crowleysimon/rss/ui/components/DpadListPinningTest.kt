package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.HintBar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seven list screens hand this list `Modifier.weight(1f)` so the HintBar below pins to
 * the bottom; a modifier the list stopped applying would leave the bar floating after
 * the rows (the Settings `*Content` defect, family §1, 2026-10-04). Two rows keep the
 * content short, so a dropped weight shows as dead space under the bar. The static
 * audit found no defect; this pins the handoff.
 */
@RunWith(RobolectricTestRunner::class)
class DpadListPinningTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun theListFillsItsWeightedSlotSoAFollowingBarPinsToTheBottom() {
        composeRule.setContent {
            MaterialTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    DpadList(
                        items = listOf("one", "two"),
                        keyOf = { it },
                        selectedIndex = 0,
                        onSelectedIndexChange = {},
                        onConfirm = {},
                        modifier = Modifier.weight(1f),
                    ) { item, _ -> Text(item) }
                    Text("bar", modifier = Modifier.testTag("bar"))
                }
            }
        }
        val gap = composeRule.onRoot().getBoundsInRoot().bottom -
            composeRule.onNodeWithTag("bar").getBoundsInRoot().bottom
        assertTrue("the bar must pin to the root bottom (gap=$gap)", gap < 8.dp)
    }
}
