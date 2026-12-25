package com.crowleysimon.rss.ui.screens.articleactions

import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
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
 * The actions dialog and the links list behind it are the reader's whole toolbox,
 * and neither was rendered by any test. A row that silently loses its label, its
 * number or its enabled state would reach a user unnoticed.
 */
@RunWith(RobolectricTestRunner::class)
class ArticleActionsScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = articleActionsScreenRobot(fixture)



    @After
    fun tearDown() {
        fixture.close()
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
        robot.showActions(id)

        // The header subtitle is the article being acted on; without it the user
        // cannot tell which of several open articles the menu belongs to.
        robot.awaitAny(textMatcher(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)
        robot.text(ARTICLE_TITLE, substring = true).requireDisplayed()
        robot.text(fixture.str(R.string.common_actions)).requireDisplayed()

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
            robot.text(numberedLabel(index, label)).requireDisplayed()
        }
    }

    @Test
    fun `a starred article offers unstar and a saved one offers remove offline`() {
        val id = runBlocking {
            seedArticle(html = NO_LINK_HTML, starred = true, savedOffline = true)
        }
        robot.showActions(id)
        robot.awaitAny(textMatcher(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        robot.text(numberedLabel(0, fixture.str(R.string.actions_unstar))).requireDisplayed()
        robot.text(numberedLabel(4, fixture.str(R.string.actions_remove_offline))).requireDisplayed()
        robot.text(numberedLabel(0, fixture.str(R.string.actions_star))).refutePresent()
    }

    @Test
    fun `the links row counts the links found in the article`() {
        val id = runBlocking { seedArticle() }
        robot.showActions(id)
        robot.awaitAny(textMatcher(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))), timeoutMillis = 5_000)

        robot.text(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))).requireDisplayed()
        robot.text(numberedLabel(5, fixture.str(R.string.actions_links_count, 0))).refutePresent()
    }

    @Test
    fun `a link-less article cannot be extracted and the row stays inert`() {
        val id = runBlocking { seedArticle(link = null, html = NO_LINK_HTML) }
        robot.showActions(id)
        robot.awaitAny(textMatcher(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        // Extract full text is gated on article.link. Pressing it on an article
        // with none must not start an extraction, so the hint must never flip to
        // "Extracting…".
        robot.text(numberedLabel(6, fixture.str(R.string.actions_extract_full_text)))
            .click()
        robot.idle()

        robot.text(fixture.str(R.string.actions_extracting)).refutePresent()
        assertEquals(false, robot.viewModel.extracting.value)
    }

    @Test
    fun `omits obvious hints by hiding the hint bar`() {
        val id = runBlocking { seedArticle(html = NO_LINK_HTML) }
        robot.showActions(id)
        robot.awaitAny(textMatcher(ARTICLE_TITLE, substring = true), timeoutMillis = 5_000)

        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun `the links screen lists every link with its url`() {
        val id = runBlocking { seedArticle() }
        robot.showLinks(id)
        robot.awaitAny(textMatcher(FIRST_LINK_TEXT), timeoutMillis = 5_000)

        robot.text(fixture.str(R.string.title_links)).requireDisplayed()
        robot.text(FIRST_LINK_TEXT).requireDisplayed()
        robot.text(FIRST_LINK_URL).requireDisplayed()
        robot.text(SECOND_LINK_TEXT).requireDisplayed()
        robot.text(SECOND_LINK_URL).requireDisplayed()
        // The count in the header subtitle is how the user knows nothing was dropped.
        robot.text(
            fixture.plural(R.plurals.links_found, 2, 2),
            substring = true,
        ).requireDisplayed()
    }

    @Test
    fun `an article with no links says so instead of showing a bare header`() {
        val id = runBlocking { seedArticle(html = NO_LINK_HTML) }
        robot.showLinks(id)
        robot.awaitAny(textMatcher(fixture.plural(R.plurals.links_found, 0, 0), substring = true), timeoutMillis = 5_000)

        robot.text(
            fixture.plural(R.plurals.links_found, 0, 0),
            substring = true,
        ).requireDisplayed()
        robot.text(fixture.str(R.string.links_empty)).requireDisplayed()
        robot.text(FIRST_LINK_TEXT).refutePresent()
    }

    @Test
    fun linkTitleAndUrlEllipsizeInsteadOfClipping() {
        val id = runBlocking { seedArticle() }
        robot.showLinks(id)
        robot.awaitAny(textMatcher(FIRST_LINK_TEXT), timeoutMillis = 5_000)

        robot.text(FIRST_LINK_TEXT).assertEllipsized()
        robot.text(FIRST_LINK_URL).assertEllipsized()
    }



    @Test
    fun `the links hint opens the links screen`() {
        var opened = false
        val id = runBlocking { seedArticle() }
        robot.showActions(id, onOpenLinks = { opened = true })
        robot.awaitAny(textMatcher(numberedLabel(5, fixture.str(R.string.actions_links_count, 2))), timeoutMillis = 5_000)

        robot.text(numberedLabel(5, fixture.str(R.string.actions_links_count, 2)))
            .click()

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
