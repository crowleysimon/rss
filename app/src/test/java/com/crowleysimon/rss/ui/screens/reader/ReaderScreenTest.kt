package com.crowleysimon.rss.ui.screens.reader

import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import com.crowleysimon.rss.testing.robots.*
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
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = readerScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()



    @After
    fun tearDown() {
        fixture.close()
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
        robot.show(id)

        // The whole point of the screen: the title and the words of the article.
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)
        robot.text("A story worth reading", substring = true).requireDisplayed()
        robot.text(HEADING).requireDisplayed()
        robot.text(PARAGRAPH).requireDisplayed()
    }

    @Test
    fun `renders bullets, quotes and headings in the body`() {
        val id = runBlocking { seed(html = RICH_BODY) }
        robot.show(id)
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)

        robot.text(HEADING).requireDisplayed()
        // A list item is drawn as the bullet glyph followed by the text, so match
        // the text alone.
        robot.text(BULLET_ONE, substring = true).requireDisplayed()
        robot.text(QUOTE, substring = true).requireDisplayed()
    }

    @Test
    fun `a starred article shows the star in the header and the hint offers unstar`() {
        val id = runBlocking { seed(starred = true) }
        robot.show(id)
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)

        // The star badge in the header is the only persistent "this is saved"
        // signal while reading.
        robot.tag("starred-badge")
            .requireDisplayed()
            .requireContentDescription(fixture.str(R.string.cd_starred))
        robot.text(fixture.str(R.string.actions_unstar)).requireDisplayed()
    }

    @Test
    fun `an unstarred article shows no star and the hint offers star`() {
        val id = runBlocking { seed(starred = false) }
        robot.show(id)
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)

        robot.tag("starred-badge").refutePresent()
        robot.text(fixture.str(R.string.actions_star)).requireDisplayed()
        robot.text(fixture.str(R.string.actions_unstar)).refutePresent()
    }

    @Test
    fun `the hint bar offers the actions and the neighbouring articles`() {
        val id = runBlocking { seed() }
        robot.show(id)
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)

        robot.text(fixture.str(R.string.common_actions)).requireDisplayed()
        robot.text(fixture.str(R.string.actions_star)).requireDisplayed()
        robot.text(fixture.str(R.string.reader_hint_previous)).requireDisplayed()
        robot.text(fixture.str(R.string.reader_hint_next)).requireDisplayed()
        robot.text("Close").refutePresent()
    }

    @Test
    fun `offers read aloud and stop for a readable article`() {
        val id = runBlocking { seed() }
        robot.show(id)
        robot.awaitAny(textMatcher(HEADING, substring = true), timeoutMillis = 5_000)

        // Speech controls sit above the body; without them the Call key would
        // silently do nothing.
        robot.text(fixture.str(R.string.reader_speech_read_aloud)).requireDisplayed()
        robot.text(fixture.str(R.string.reader_speech_stop)).requireDisplayed()
    }

    @Test
    fun `an article with no text says so instead of offering read aloud`() {
        val id = runBlocking { seed(html = "<div></div>${" ".repeat(600)}") }
        robot.show(id)
        robot.awaitAny(textMatcher(fixture.str(R.string.reader_speech_no_readable_text)), timeoutMillis = 5_000)

        robot.text(fixture.str(R.string.reader_speech_no_readable_text))
            .requireDisplayed()
    }

    @Test
    fun `a missing article falls back to the generic reader header`() {
        robot.show("no-such-article")

        robot.text(fixture.str(R.string.reader_header_fallback)).requireDisplayed()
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
