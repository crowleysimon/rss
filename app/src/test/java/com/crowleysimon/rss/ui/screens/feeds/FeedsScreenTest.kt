package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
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

/**
 * FeedsScreen is the main way a user reaches a feed, and the family audit found
 * no test rendered it. What matters is that the grouping, the unread badge, the
 * per-feed failure text and the empty state all reach the screen.
 */
@RunWith(RobolectricTestRunner::class)
class FeedsScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()


    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(
        onOpenFeed: (String) -> Unit = {},
        onAddFeed: () -> Unit = {},
        onFolders: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        composeRule.setContent {
            RssTheme {
                FeedsScreen(
                    controller = fixture.controller,
                    onOpenFeed = onOpenFeed,
                    onAddFeed = onAddFeed,
                    onFolders = onFolders,
                    onSearch = {},
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun `an empty library says so instead of showing an empty list`() {
        show()

        composeRule.onNodeWithText(fixture.str(R.string.common_feeds)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.feeds_empty)).assertIsDisplayed()
    }

    @Test
    fun `groups feeds under their folder and puts the rest under unfiled`() {
        runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
            fixture.addFeed("Zeta")
        }
        show()

        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // The folder headers are the grouping a user navigates by, and the
        // numbering runs over feeds only, not over headers. SectionHeader
        // uppercases, so match the shouted form.
        composeRule.onNodeWithText("NEWS").assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.feeds_unfiled).uppercase()).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(0, "Alpha")).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(1, "Zeta")).assertIsDisplayed()
    }

    @Test
    fun `does not repeat the folder name under its section header`() {
        runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
        }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // The section header already names the folder, so the row must not
        // repeat it and only one node should carry "News" at any casing.
        composeRule.onNodeWithText("NEWS").assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(0, "Alpha"))
            .assert(!hasText("News", ignoreCase = true))
        composeRule.onAllNodesWithText("News", ignoreCase = true).assertCountEquals(1)
    }

    @Test
    fun `does not repeat unfiled under the unfiled header`() {
        runBlocking { fixture.addFeed("Loose Feed") }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Loose Feed")), timeoutMillis = 5_000)

        // The uppercase section header is the only place the grouping belongs;
        // the row must not spend its secondary line repeating it.
        composeRule.onNodeWithText(fixture.str(R.string.feeds_unfiled).uppercase()).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(0, "Loose Feed"))
            .assert(!hasText(fixture.str(R.string.feeds_unfiled), ignoreCase = true))
        composeRule.onAllNodesWithText(fixture.str(R.string.feeds_unfiled), ignoreCase = true)
            .assertCountEquals(1)
    }

    @Test
    fun `shows the unread count of a feed`() {
        runBlocking {
            val feedId = fixture.addFeed("Busy Feed")
            fixture.addArticle(id = "a1", feedId = feedId)
            fixture.addArticle(id = "a2", feedId = feedId)
        }
        show()

        // The badge is how a user triages without opening anything.
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, "Busy Feed")),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("2").assertIsDisplayed()
    }

    @Test
    fun `a failing feed shows its error text`() {
        runBlocking { fixture.addFeed("Broken Feed", errorMessage = "HTTP 500") }
        show()

        composeRule.waitUntilAtLeastOneExists(hasText("HTTP 500"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("HTTP 500").assertIsDisplayed()
    }

    @Test
    fun `a healthy feed shows no failure row`() {
        runBlocking { fixture.addFeed("Healthy Feed") }
        show()
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, "Healthy Feed")),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(fixture.str(R.string.feeds_failing)).assertDoesNotExist()
    }

    @Test
    fun `pressing a feed row opens that feed`() {
        lateinit var alpha: String
        runBlocking { alpha = fixture.addFeed("Alpha") }
        var opened: String? = null
        show(onOpenFeed = { opened = it })
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        composeRule.onNodeWithText(numberedLabel(0, "Alpha")).performClick()

        assertEquals(alpha, opened)
    }

    @Test
    fun `the header subtitle counts the feeds`() {
        runBlocking {
            fixture.addFeed("Alpha")
            fixture.addFeed("Beta")
        }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(numberedLabel(0, "Alpha")), timeoutMillis = 5_000)

        // ScreenHeader renders the count as its own Text prefixed with two
        // spaces. Matching that exact form is what distinguishes the header
        // count from the "2" that prefixes the second feed's row. The count
        // comes from a plural string resource, not a raw number.
        composeRule.onNodeWithText("  2 feeds").assertIsDisplayed()
    }

    @Test
    fun `feed title and error line ellipsize instead of clipping`() {
        val longTitle = "A very long feed title that should be ellipsized on narrow screens instead of clipping"
        val longError = "A very long error message that should also be ellipsized instead of clipping"
        runBlocking {
            fixture.addFeed(title = longTitle, errorMessage = longError)
        }
        show()
        composeRule.waitUntilAtLeastOneExists(hasText(longError), timeoutMillis = 5_000)

        // Constrained single-line text must ellipsize (family §13) so it never
        // hard-clips mid-glyph on narrow 270-320 dp viewports.
        assertEllipsized(composeRule.onNodeWithText(numberedLabel(0, longTitle)))
        assertEllipsized(composeRule.onNodeWithText(longError))
    }

    private fun assertEllipsized(node: SemanticsNodeInteraction) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(TextOverflow.Ellipsis, results.first().layoutInput.overflow)
    }
}
