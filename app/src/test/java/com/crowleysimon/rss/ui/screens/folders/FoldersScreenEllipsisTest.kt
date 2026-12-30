package com.crowleysimon.rss.ui.screens.folders

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FoldersScreenEllipsisTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show() {
        val viewModel = fixture.tracked(FoldersViewModel(repository = fixture.repository))
        composeRule.setContent {
            RssTheme {
                FoldersScreen(
                    controller = fixture.controller,
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun folderNameEllipsizesInsteadOfClipping() {
        val longName = "A very long folder name that should be ellipsized on narrow screens instead of clipping"
        runBlocking { fixture.addFolder(longName) }
        show()

        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, longName)), timeoutMillis = 5_000)

        assertEllipsized(composeRule.onNodeWithText(numberedLabel(0, longName)))
    }

    private fun assertEllipsized(node: SemanticsNodeInteraction) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(TextOverflow.Ellipsis, results.first().layoutInput.overflow)
    }
}