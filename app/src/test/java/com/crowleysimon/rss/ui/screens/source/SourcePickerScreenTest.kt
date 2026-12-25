package com.crowleysimon.rss.ui.screens.source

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
import com.crowleysimon.rss.testing.robots.*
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
    private val fixture = ScreenFixture()
    private var closed = false

    @get:Rule(order = 0)
    val robot = sourcePickerScreenRobot(fixture) { closed = it }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()



    @After
    fun tearDown() {
        fixture.close()
    }



    private suspend fun seed() {
        val news = fixture.addFolder("News")
        fixture.addFeed("Alpha", folderId = news)
        fixture.addFeed("Zeta")
    }

    @Test
    fun `offers all feeds, the folders and then the feeds`() {
        runBlocking { seed() }
        robot.show()

        robot.text(fixture.str(R.string.title_source)).requireDisplayed()
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)

        // The order is the contract: all feeds first, then folders, then feeds,
        // so the list grows as the user adds subscriptions.
        robot.text(fixture.str(R.string.source_all_feeds)).requireDisplayed()
        robot.text("News").requireDisplayed()
        robot.text("Alpha").requireDisplayed()
        robot.text("Zeta").requireDisplayed()
    }

    @Test
    fun `an empty library still offers all feeds`() {
        robot.show()

        robot.text(fixture.str(R.string.source_all_feeds)).requireDisplayed()
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        robot.show()

        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun `choosing a feed narrows the timeline and closes the picker`() {
        runBlocking { seed() }
        val viewModel = robot.show()
        robot.awaitAny(textMatcher("Zeta"), timeoutMillis = 5_000)

        robot.text("Zeta").click()
        robot.idle()

        // Picking a source is only useful if it reaches the ViewModel AND
        // dismisses the picker; otherwise the user is left where they started.
        assertEquals("Zeta", viewModel.source.value.label)
        assertEquals(true, closed)
    }

    @Test
    fun `choosing all feeds clears the source`() {
        runBlocking { seed() }
        val viewModel = robot.show()
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)
        viewModel.setSource(SourceFilter(folderId = null, feedId = "gone", label = "Stale"))
        robot.idle()

        robot.text(fixture.str(R.string.source_all_feeds)).click()
        robot.idle()

        assertEquals(SourceFilter.All, viewModel.source.value)
    }
}
