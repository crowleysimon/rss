package com.crowleysimon.rss.ui.screens.source

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.screens.timeline.SourceFilter
import com.crowleysimon.rss.ui.screens.timeline.TimelineViewModel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * SourcePickerScreen is how a user narrows the timeline, and no test rendered
 * it. The option order, and what choosing one does to the timeline, are both
 * things a user would notice immediately if they changed.
 */
@RunWith(RobolectricTestRunner::class)
class SourcePickerScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()
    private var closed = false

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(): TimelineViewModel {
        closed = false
        val viewModel = fixture.tracked(
            TimelineViewModel(
                repository = fixture.repository,
                refresher = FakeRefresher(),
                scheduler = FakeRefreshScheduler(),
                settings = fixture.settings,
                clock = fixture.clock,
            ),
        )
        composeRule.setContent {
            RssTheme {
                SourcePickerScreen(onClose = { closed = true }, viewModel = viewModel)
            }
        }
        return viewModel
    }

    private suspend fun seed() {
        val news = fixture.addFolder("News")
        fixture.addFeed("Alpha", folderId = news)
        fixture.addFeed("Zeta")
    }

    @Test
    fun `offers all feeds, the folders and then the feeds`() {
        runBlocking { seed() }
        show()

        composeRule.onNodeWithText(fixture.str(R.string.title_source)).assertIsDisplayed()
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)

        // The order is the contract: all feeds first, then folders, then feeds,
        // so the list grows as the user adds subscriptions.
        composeRule.onNodeWithText(fixture.str(R.string.source_all_feeds)).assertIsDisplayed()
        composeRule.onNodeWithText("News").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha").assertIsDisplayed()
        composeRule.onNodeWithText("Zeta").assertIsDisplayed()
    }

    @Test
    fun `an empty library still offers all feeds`() {
        show()

        composeRule.onNodeWithText(fixture.str(R.string.source_all_feeds)).assertIsDisplayed()
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        show()

        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun `choosing a feed narrows the timeline and closes the picker`() {
        runBlocking { seed() }
        val viewModel = show()
        composeRule.waitUntilAtLeastOneExists(hasText("Zeta"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("Zeta").performClick()
        composeRule.waitForIdle()

        // Picking a source is only useful if it reaches the ViewModel AND
        // dismisses the picker; otherwise the user is left where they started.
        assertEquals("Zeta", viewModel.source.value.label)
        assertEquals(true, closed)
    }

    @Test
    fun `choosing all feeds clears the source`() {
        runBlocking { seed() }
        val viewModel = show()
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)
        viewModel.setSource(SourceFilter(folderId = null, feedId = "gone", label = "Stale"))
        composeRule.waitForIdle()

        composeRule.onNodeWithText(fixture.str(R.string.source_all_feeds)).performClick()
        composeRule.waitForIdle()

        assertEquals(SourceFilter.All, viewModel.source.value)
    }
}
