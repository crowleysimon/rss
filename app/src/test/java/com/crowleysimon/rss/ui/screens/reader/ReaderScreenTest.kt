package com.crowleysimon.rss.ui.screens.reader

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ReaderScreen is where the user actually reads, and the family audit found no
 * test rendered it. The body blocks, the star marker and the hint bar are the
 * three things that can regress without anything else noticing.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderScreenTest {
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
        articleId: String,
        onBack: () -> Unit = {},
        onOpenActions: () -> Unit = {},
        onNavigate: (String) -> Unit = {},
    ) {
        val viewModel = fixture.readerViewModel()
        composeRule.setContent {
            RssTheme {
                ReaderScreen(
                    articleId = articleId,
                    filter = ArticleFilter.ALL,
                    feedId = null,
                    folderId = null,
                    onBack = onBack,
                    onOpenActions = onOpenActions,
                    onNavigate = onNavigate,
                    viewModel = viewModel,
                )
            }
        }
    }

    private suspend fun seed(
        id: String = "article-1",
        title: String = "A story worth reading",
        html: String = BODY,
        starred: Boolean = false,
    ): String {
        val feedId = fixture.addFeed("Example Feed")
        fixture.addArticle(id = id, feedId = feedId, title = title, html = html, starred = starred)
        return id
    }

    @Test
    fun `shows the article title and its body`() {
        val id = runBlocking { seed() }
        show(id)

        // The whole point of the screen: the title and the words of the article.
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("A story worth reading", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(HEADING).assertIsDisplayed()
        composeRule.onNodeWithText(PARAGRAPH).assertIsDisplayed()
    }

    @Test
    fun `renders bullets, quotes and headings in the body`() {
        val id = runBlocking { seed(html = RICH_BODY) }
        show(id)
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithText(HEADING).assertIsDisplayed()
        // A list item is drawn as the bullet glyph followed by the text, so match
        // the text alone.
        composeRule.onNodeWithText(BULLET_ONE, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(QUOTE, substring = true).assertIsDisplayed()
    }

    @Test
    fun `a starred article shows the star in the header and the hint offers unstar`() {
        val id = runBlocking { seed(starred = true) }
        show(id)
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)

        // The star badge in the header is the only persistent "this is saved"
        // signal while reading.
        composeRule.onNodeWithTag("starred-badge")
            .assertIsDisplayed()
            .assertContentDescriptionEquals(fixture.str(R.string.cd_starred))
        composeRule.onNodeWithText(fixture.str(R.string.actions_unstar)).assertIsDisplayed()
    }

    @Test
    fun `an unstarred article shows no star and the hint offers star`() {
        val id = runBlocking { seed(starred = false) }
        show(id)
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("starred-badge").assertDoesNotExist()
        composeRule.onNodeWithText(fixture.str(R.string.actions_star)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.actions_unstar)).assertDoesNotExist()
    }

    @Test
    fun `the hint bar offers the actions and the neighbouring articles`() {
        val id = runBlocking { seed() }
        show(id)
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithText(fixture.str(R.string.common_actions)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.actions_star)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.reader_hint_previous)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.reader_hint_next)).assertIsDisplayed()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
    }

    @Test
    fun `offers read aloud and stop for a readable article`() {
        val id = runBlocking { seed() }
        show(id)
        composeRule.waitUntilAtLeastOneExists(hasText(HEADING, substring = true), timeoutMillis = 5_000)

        // Speech controls sit above the body; without them the Call key would
        // silently do nothing.
        composeRule.onNodeWithText(fixture.str(R.string.reader_speech_read_aloud)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.reader_speech_stop)).assertIsDisplayed()
    }

    @Test
    fun `an article with no text says so instead of offering read aloud`() {
        val id = runBlocking { seed(html = "<div></div>${" ".repeat(600)}") }
        show(id)
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.reader_speech_no_readable_text)),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(fixture.str(R.string.reader_speech_no_readable_text))
            .assertIsDisplayed()
    }

    @Test
    fun `a missing article falls back to the generic reader header`() {
        show("no-such-article")

        composeRule.onNodeWithText(fixture.str(R.string.reader_header_fallback)).assertIsDisplayed()
    }

    private companion object {
        const val HEADING = "The heading"
        const val PARAGRAPH = "The opening paragraph of the story."
        const val BULLET_ONE = "First bullet point"
        const val QUOTE = "A quoted line from the article"

        val BODY = "<h2>$HEADING</h2><p>$PARAGRAPH</p>" +
            "<p>${"Filler body so the reader never auto-extracts. ".repeat(20)}</p>"

        val RICH_BODY = "<h2>$HEADING</h2>" +
            "<ul><li>$BULLET_ONE</li><li>Second bullet point</li></ul>" +
            "<blockquote><p>$QUOTE</p></blockquote>" +
            "<p>${"Filler body so the reader never auto-extracts. ".repeat(20)}</p>"
    }
}
