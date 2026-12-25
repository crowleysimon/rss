package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.semantics.SemanticsActions
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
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
 * FeedsScreen is the main way a user reaches a feed, and the family audit found
 * no test rendered it. What matters is that the grouping, the unread badge, the
 * per-feed failure text and the empty state all reach the screen.
 */
@RunWith(RobolectricTestRunner::class)
class FeedsScreenTest {
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = feedsScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()




    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun `an empty library says so instead of showing an empty list`() {
        robot.show()

        robot.text(fixture.str(R.string.common_feeds)).requireDisplayed()
        robot.text(fixture.str(R.string.feeds_empty)).requireDisplayed()
    }

    @Test
    fun `groups feeds under their folder and puts the rest under unfiled`() {
        runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
            fixture.addFeed("Zeta")
        }
        robot.show()

        robot.awaitAny(textMatcher(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // The folder headers are the grouping a user navigates by, and the
        // numbering runs over feeds only, not over headers. SectionHeader
        // uppercases, so match the shouted form.
        robot.text("NEWS").requireDisplayed()
        robot.text(fixture.str(R.string.feeds_unfiled).uppercase()).requireDisplayed()
        robot.text(numberedLabel(0, "Alpha")).requireDisplayed()
        robot.text(numberedLabel(1, "Zeta")).requireDisplayed()
    }

    @Test
    fun `does not repeat the folder name under its section header`() {
        runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
        }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // The section header already names the folder, so the row must not
        // repeat it and only one node should carry "News" at any casing.
        robot.text("NEWS").requireDisplayed()
        robot.text(numberedLabel(0, "Alpha"))
            .requireSelector(!textMatcher("News", ignoreCase = true))
        robot.texts("News", ignoreCase = true).requireCount(1)
    }

    @Test
    fun `does not repeat unfiled under the unfiled header`() {
        runBlocking { fixture.addFeed("Loose Feed") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Loose Feed")), timeoutMillis = 5_000)

        // The uppercase section header is the only place the grouping belongs;
        // the row must not spend its secondary line repeating it.
        robot.text(fixture.str(R.string.feeds_unfiled).uppercase()).requireDisplayed()
        robot.text(numberedLabel(0, "Loose Feed"))
            .requireSelector(!textMatcher(fixture.str(R.string.feeds_unfiled), ignoreCase = true))
        robot.texts(fixture.str(R.string.feeds_unfiled), ignoreCase = true)
            .requireCount(1)
    }

    @Test
    fun `shows the unread count of a feed`() {
        runBlocking {
            val feedId = fixture.addFeed("Busy Feed")
            fixture.addArticle(id = "a1", feedId = feedId)
            fixture.addArticle(id = "a2", feedId = feedId)
        }
        robot.show()

        // The badge is how a user triages without opening anything.
        robot.awaitAny(textMatcher(numberedLabel(0, "Busy Feed")), timeoutMillis = 5_000)
        robot.text("2").requireDisplayed()
    }

    @Test
    fun `a failing feed shows its error text`() {
        runBlocking { fixture.addFeed("Broken Feed", errorMessage = "HTTP 500") }
        robot.show()

        robot.awaitAny(textMatcher("HTTP 500"), timeoutMillis = 5_000)
        robot.text("HTTP 500").requireDisplayed()
    }

    @Test
    fun `a healthy feed shows no failure row`() {
        runBlocking { fixture.addFeed("Healthy Feed") }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Healthy Feed")), timeoutMillis = 5_000)

        robot.text(fixture.str(R.string.feeds_failing)).refutePresent()
    }

    @Test
    fun `pressing a feed row opens that feed`() {
        lateinit var alpha: String
        runBlocking { alpha = fixture.addFeed("Alpha") }
        var opened: String? = null
        robot.show(onOpenFeed = { opened = it })
        robot.awaitAny(textMatcher(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        robot.text(numberedLabel(0, "Alpha")).click()

        assertEquals(alpha, opened)
    }

    @Test
    fun `the header subtitle counts the feeds`() {
        runBlocking {
            fixture.addFeed("Alpha")
            fixture.addFeed("Beta")
        }
        robot.show()
        robot.awaitAny(textMatcher(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // ScreenHeader renders the count as its own Text prefixed with two
        // spaces. Matching that exact form is what distinguishes the header
        // count from the "2" that prefixes the second feed's row. The count
        // comes from a plural string resource, not a raw number.
        robot.text("  2 feeds").requireDisplayed()
    }

    @Test
    fun `feed title and error line ellipsize instead of clipping`() {
        val longTitle = "A very long feed title that should be ellipsized on narrow screens instead of clipping"
        val longError = "A very long error message that should also be ellipsized instead of clipping"
        runBlocking {
            fixture.addFeed(title = longTitle, errorMessage = longError)
        }
        robot.show()
        robot.awaitAny(textMatcher(longError), timeoutMillis = 5_000)

        // Constrained single-line text must ellipsize (family §13) so it never
        // hard-clips mid-glyph on narrow 270-320 dp viewports.
        robot.text(numberedLabel(0, longTitle)).assertEllipsized()
        robot.text(longError).assertEllipsized()
    }


}
