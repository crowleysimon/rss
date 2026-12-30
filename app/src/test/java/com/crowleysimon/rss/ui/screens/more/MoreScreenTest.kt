package com.crowleysimon.rss.ui.screens.more

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        onAddFeed: () -> Unit = {},
        onFeeds: () -> Unit = {},
        onFolders: () -> Unit = {},
        onSettings: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            MoreViewModel(
                repository = fixture.repository,
                importer = OpmlImporter(fixture.repository),
                exporter = OpmlExporter(fixture.repository),
            ),
        )
        composeRule.setContent {
            RssTheme {
                MoreScreen(
                    onAddFeed = onAddFeed,
                    onFeeds = onFeeds,
                    onFolders = onFolders,
                    onSettings = onSettings,
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun `lists the menu in order`() {
        show()

        composeRule.onNodeWithText(fixture.str(R.string.title_more)).assertIsDisplayed()
        listOf(
            R.string.common_add_feed,
            R.string.common_feeds,
            R.string.common_folders,
            R.string.common_mark_all_read,
            R.string.common_import_opml,
            R.string.common_export_opml,
            R.string.common_settings,
        ).forEachIndexed { index, id ->
            composeRule.onNodeWithText(numberedLabel(index, fixture.str(id))).assertIsDisplayed()
        }
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        show()

        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun `there is no undo row until something has been marked read`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
        }
        show()

        composeRule.onNodeWithText(fixture.str(R.string.more_undo_mark_all_read)).assertDoesNotExist()
    }

    @Test
    fun `marking all read adds an undo row at the top and renumbers the rest`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
        }
        show()

        composeRule.onNodeWithText(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read))),
            timeoutMillis = 5_000,
        )

        // Undo takes row 1 and pushes everything else down: a user who memorised
        // "3 = Mark all read" must not still hit it by number afterwards.
        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read)))
            .assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(4, fixture.str(R.string.common_mark_all_read)))
            .assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .assertDoesNotExist()
        composeRule.onNodeWithText("All articles marked read").assertIsDisplayed()
    }

    @Test
    fun `marking all read with nothing unread says so and offers no undo`() {
        show()

        composeRule.onNodeWithText(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("No unread articles"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("No unread articles").assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.more_undo_mark_all_read)).assertDoesNotExist()
    }

    @Test
    fun `the undo row restores the articles it marked read`() {
        runBlocking {
            val feedId = fixture.addFeed("Example")
            fixture.addArticle(id = "a1", feedId = feedId)
            fixture.addArticle(id = "a2", feedId = feedId)
        }
        show()
        composeRule.onNodeWithText(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read))),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.more_undo_mark_all_read)))
            .performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Read state restored"), timeoutMillis = 5_000)

        val unread = runBlocking {
            fixture.repository.observeTimeline(ArticleFilter.UNREAD, null, null).first()
        }
        assertEquals(2, unread.size)
        composeRule.onNodeWithText(fixture.str(R.string.more_undo_mark_all_read)).assertDoesNotExist()
    }

    @Test
    fun `each navigation row calls its own destination`() {
        var added = 0
        var feeds = 0
        var folders = 0
        var settings = 0
        show(
            onAddFeed = { added++ },
            onFeeds = { feeds++ },
            onFolders = { folders++ },
            onSettings = { settings++ },
        )

        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.common_add_feed))).performClick()
        composeRule.onNodeWithText(numberedLabel(1, fixture.str(R.string.common_feeds))).performClick()
        composeRule.onNodeWithText(numberedLabel(2, fixture.str(R.string.common_folders))).performClick()
        composeRule.onNodeWithText(numberedLabel(6, fixture.str(R.string.common_settings))).performClick()

        // Getting these crossed would send a user to the wrong screen entirely.
        assertEquals(1, added)
        assertEquals(1, feeds)
        assertEquals(1, folders)
        assertEquals(1, settings)
    }
}
