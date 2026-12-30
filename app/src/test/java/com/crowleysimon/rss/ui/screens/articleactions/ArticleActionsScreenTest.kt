package com.crowleysimon.rss.ui.screens.articleactions

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.screens.reader.ReaderViewModel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The actions dialog and the links list behind it are the reader's whole toolbox,
 * and neither was rendered by any test. A row that silently loses its label, its
 * number or its enabled state would reach a user unnoticed.
 */
@RunWith(RobolectricTestRunner::class)
class ArticleActionsScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()
    private lateinit var viewModel: ReaderViewModel


    @After
    fun tearDown() {
        fixture.close()
    }

    private fun showActions(
        articleId: String,
        onOpenLinks: () -> Unit = {},
        onBack: () -> Unit = {},
    ) {
        viewModel = fixture.readerViewModel()
        composeRule.setContent {
            RssTheme {
                ArticleActionsScreen(
                    articleId = articleId,
                    filter = ArticleFilter.ALL,
                    feedId = null,
                    folderId = null,
                    onBack = onBack,
                    onOpenLinks = onOpenLinks,
                    viewModel = viewModel,
                )
            }
        }
    }

    private fun showLinks(articleId: String) {
        viewModel = fixture.readerViewModel()
        composeRule.setContent {
            RssTheme {
                LinksScreen(articleId = articleId, onBack = {}, viewModel = viewModel)
            }
        }
    }

    private suspend fun seedArticle(
        id: String = "article-1",
        title: String = "A story worth acting on",
        link: String? = "https://story.example/full",
        html: String = LONG_HTML,
        starred: Boolean = false,
        savedOffline: Boolean = false,
    ): String {
        val feedId = fixture.addFeed("Example Feed")
        fixture.addArticle(
            id = id,
            feedId = feedId,
            title = title,
            link = link,
            html = html,
            starred = starred,
            savedOffline = savedOffline,
        )
        return id
    }

    @Test
    fun `lists the actions in order under the article title`() {
        val id = runBlocking { seedArticle(html = NO_LINK_HTML) }
        showActions(id)

        // The header subtitle is the article being acted on; without it the user
        // cannot tell which of several open articles the menu belongs to.
        composeRule.waitUntilAtLeastOneExists(hasText(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.common_actions)).assertIsDisplayed()

        // Reading order is the whole contract of a numbered d-pad menu.
        listOf(
            fixture.str(R.string.actions_star),
            fixture.str(R.string.actions_share),
            fixture.str(R.string.actions_open_in_browser),
            fixture.str(R.string.actions_mark_unread),
            fixture.str(R.string.actions_save_offline),
            fixture.str(R.string.actions_links_count, 0),
            fixture.str(R.string.actions_extract_full_text),
        ).forEachIndexed { index, label ->
            composeRule.onNodeWithText(numberedLabel(index, label)).assertIsDisplayed()
        }
    }

    @Test
    fun `a starred article offers unstar and a saved one offers remove offline`() {
        val id = runBlocking {
            seedArticle(html = NO_LINK_HTML, starred = true, savedOffline = true)
        }
        showActions(id)
        composeRule.waitUntilAtLeastOneExists(hasText(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.actions_unstar))).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(4, fixture.str(R.string.actions_remove_offline))).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.actions_star))).assertDoesNotExist()
    }

    @Test
    fun `the links row counts the links found in the article`() {
        val id = runBlocking { seedArticle() }
        showActions(id)
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(5, fixture.str(R.string.actions_links_count, 0))).assertDoesNotExist()
    }

    @Test
    fun `a link-less article cannot be extracted and the row stays inert`() {
        val id = runBlocking { seedArticle(link = null, html = NO_LINK_HTML) }
        showActions(id)
        composeRule.waitUntilAtLeastOneExists(hasText(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        // Extract full text is gated on article.link. Pressing it on an article
        // with none must not start an extraction, so the hint must never flip to
        // "Extracting…".
        composeRule.onNodeWithText(numberedLabel(6, fixture.str(R.string.actions_extract_full_text)))
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(fixture.str(R.string.actions_extracting)).assertDoesNotExist()
        assertEquals(false, viewModel.extracting.value)
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        val id = runBlocking { seedArticle(html = NO_LINK_HTML) }
        showActions(id)
        composeRule.waitUntilAtLeastOneExists(hasText(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun `the links screen lists every link with its url`() {
        val id = runBlocking { seedArticle() }
        showLinks(id)
        composeRule.waitUntilAtLeastOneExists(hasText(FIRST_LINK_TEXT), timeoutMillis = 5_000)

        composeRule.onNodeWithText(fixture.str(R.string.title_links)).assertIsDisplayed()
        composeRule.onNodeWithText(FIRST_LINK_TEXT).assertIsDisplayed()
        composeRule.onNodeWithText(FIRST_LINK_URL).assertIsDisplayed()
        composeRule.onNodeWithText(SECOND_LINK_TEXT).assertIsDisplayed()
        composeRule.onNodeWithText(SECOND_LINK_URL).assertIsDisplayed()
        // The count in the header subtitle is how the user knows nothing was dropped.
        composeRule.onNodeWithText(
            fixture.plural(R.plurals.links_found, 2, 2),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun `an article with no links says so instead of showing a bare header`() {
        val id = runBlocking { seedArticle(html = NO_LINK_HTML) }
        showLinks(id)
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.plural(R.plurals.links_found, 0, 0), substring = true),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(
            fixture.plural(R.plurals.links_found, 0, 0),
            substring = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.links_empty)).assertIsDisplayed()
        composeRule.onNodeWithText(FIRST_LINK_TEXT).assertDoesNotExist()
    }

    @Test
    fun linkTitleAndUrlEllipsizeInsteadOfClipping() {
        val id = runBlocking { seedArticle() }
        showLinks(id)
        composeRule.waitUntilAtLeastOneExists(hasText(FIRST_LINK_TEXT), timeoutMillis = 5_000)

        assertEllipsized(composeRule.onNodeWithText(FIRST_LINK_TEXT))
        assertEllipsized(composeRule.onNodeWithText(FIRST_LINK_URL))
    }

    private fun assertEllipsized(node: SemanticsNodeInteraction) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(TextOverflow.Ellipsis, results.first().layoutInput.overflow)
    }

    @Test
    fun `the links hint opens the links screen`() {
        var opened = false
        val id = runBlocking { seedArticle() }
        showActions(id, onOpenLinks = { opened = true })
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(numberedLabel(5, fixture.str(R.string.actions_links_count, 2)))
            .performClick()

        assertEquals(true, opened)
    }


    private companion object {
        const val ARTICLE_TITLE = "A story worth acting on"
        const val FIRST_LINK_TEXT = "Read the follow-up"
        const val FIRST_LINK_URL = "https://story.example/follow-up"
        const val SECOND_LINK_TEXT = "Source data"
        const val SECOND_LINK_URL = "https://story.example/data"

        val LONG_HTML = "<p>$ARTICLE_TITLE</p>" +
            "<p><a href=\"$FIRST_LINK_URL\">$FIRST_LINK_TEXT</a></p>" +
            "<p><a href=\"$SECOND_LINK_URL\">$SECOND_LINK_TEXT</a></p>" +
            "<p>${"Filler body so the reader never auto-extracts. ".repeat(20)}</p>"

        val NO_LINK_HTML = "<p>$ARTICLE_TITLE</p>" +
            "<p>${"Filler body so the reader never auto-extracts. ".repeat(20)}</p>"
    }
}
