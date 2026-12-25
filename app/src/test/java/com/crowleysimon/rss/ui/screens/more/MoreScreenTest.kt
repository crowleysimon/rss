package com.crowleysimon.rss.ui.screens.more

import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.feed.OpmlExporter
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * MoreScreen is the app's only menu and had no render test. The undo row is the
 * part most worth pinning: it appears at the top and renumbers everything under
 * it, which a user navigating by number would feel immediately.
 */
@RunWith(RobolectricTestRunner::class)
class MoreScreenTest {
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = moreScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()



    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun `lists the menu in order`() {
        robot.show()

        robot.text(fixture.str(R.string.title_more)).requireDisplayed()
        listOf(
            R.string.common_add_feed,
            R.string.common_feeds,
            R.string.common_folders,
            R.string.common_mark_all_read,
            R.string.common_import_opml,
            R.string.common_export_opml,
            R.string.common_settings,
        ).forEachIndexed { index, id ->
            robot.text(numberedLabel(index, fixture.str(id))).requireDisplayed()
        }
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        robot.show()

        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun `there is no undo row until something has been marked read`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
        }
        robot.show()

        robot.text(fixture.str(R.string.more_undo_mark_all_read)).refutePresent()
    }

    @Test
    fun `marking all read adds an undo row at the top and renumbers the rest`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
        }
        robot.show()

        robot.text(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .click()
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read))), timeoutMillis = 5_000)

        // Undo takes row 1 and pushes everything else down: a user who memorised
        // "3 = Mark all read" must not still hit it by number afterwards.
        robot.text(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read)))
            .requireDisplayed()
        robot.text(numberedLabel(4, fixture.str(R.string.common_mark_all_read)))
            .requireDisplayed()
        robot.text(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .refutePresent()
        robot.text("All articles marked read").requireDisplayed()
    }

    @Test
    fun `marking all read with nothing unread says so and offers no undo`() {
        robot.show()

        robot.text(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .click()
        robot.awaitAny(textMatcher("No unread articles"), timeoutMillis = 5_000)

        robot.text("No unread articles").requireDisplayed()
        robot.text(fixture.str(R.string.more_undo_mark_all_read)).refutePresent()
    }

    @Test
    fun `the undo row restores the articles it marked read`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
            fixture.addArticle(id = "a2", feedId = feedId)
        }
        robot.show()
        robot.text(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .click()
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read))), timeoutMillis = 5_000)

        robot.text(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read)))
            .click()
        robot.awaitAny(textMatcher("Read state restored"), timeoutMillis = 5_000)

        val unread = runBlocking {
            fixture.repository.observeTimeline(ArticleFilter.UNREAD, null, null).first()
        }
        assertEquals(2, unread.size)
        robot.text(fixture.str(R.string.more_undo_mark_all_read)).refutePresent()
    }

    @Test
    fun `each navigation row calls its own destination`() {
        var added = 0
        var feeds = 0
        var folders = 0
        var settings = 0
        robot.show(
            onAddFeed = { added++ },
            onFeeds = { feeds++ },
            onFolders = { folders++ },
            onSettings = { settings++ },
        )

        robot.text(numberedLabel(0, fixture.str(R.string.common_add_feed))).click()
        robot.text(numberedLabel(1, fixture.str(R.string.common_feeds))).click()
        robot.text(numberedLabel(2, fixture.str(R.string.common_folders))).click()
        robot.text(numberedLabel(6, fixture.str(R.string.common_settings))).click()

        // Getting these crossed would send a user to the wrong screen entirely.
        assertEquals(1, added)
        assertEquals(1, feeds)
        assertEquals(1, folders)
        assertEquals(1, settings)
    }
}
