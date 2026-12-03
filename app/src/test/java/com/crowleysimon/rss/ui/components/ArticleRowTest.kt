package com.crowleysimon.rss.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArticleRowTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun hackerNewsUrlBoilerplateRendersNoSnippet() {
        show(
            title = "Show HN: A small thing",
            feedHtml = """<p>Article URL: <a href="https://example.com/story">https://example.com/story</a></p>""",
        )

        composeRule.onNodeWithText("Article URL", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("https://example.com/story", substring = true).assertDoesNotExist()
    }

    @Test
    fun aLongFeedTitleTitleAndSnippetAreEllipsized() {
        val feedTitle = "Hacker News: Front Page with a feed title that cannot fit on one line"
        val title = "A deliberately long article title that cannot fit inside two lines of a narrow timeline row, " +
            "even before the relative time takes its share of the width"
        val snippet = "This deliberately long summary keeps going so that it cannot fit inside two lines of a " +
            "narrow timeline row. It has enough words to overflow the available width and should end with an ellipsis."

        show(feedTitle = feedTitle, title = title, feedHtml = "<p>$snippet</p>")

        assertEllipsized(feedTitle)
        assertEllipsized(title)
        assertEllipsized(snippet)
    }

    @Test
    fun aPlainSummaryIsUnchanged() {
        show(
            title = "Coroutines explained",
            feedHtml = "<p>A plain summary about coroutines.</p>",
        )

        composeRule.onNodeWithText("A plain summary about coroutines.").assertExists()
    }

    @Test
    fun htmlEntitiesAreDecodedInSnippets() {
        show(
            title = "Kotlin Q&A",
            feedHtml = "<p>Q&amp;A: &lt;Kotlin&gt; &amp; Compose</p>",
        )

        composeRule.onNodeWithText("Q&A: <Kotlin> & Compose").assertExists()
    }

    private fun show(
        feedTitle: String = "Hacker News",
        title: String,
        feedHtml: String?,
    ) {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.width(200.dp)) {
                    ArticleRow(
                        item = ArticleListItem(
                            article = ArticleEntity(
                                id = "article",
                                feedId = "feed",
                                guid = null,
                                title = title,
                                author = null,
                                link = null,
                                publishedAt = 1_000L,
                                feedHtml = feedHtml,
                                extractedText = null,
                                imageUrl = null,
                                read = true,
                                starred = false,
                                savedOffline = false,
                                firstSeenAt = 1_000L,
                                updatedAt = 1_000L,
                            ),
                            feedTitle = feedTitle,
                        ),
                        focused = false,
                        now = 1_000L,
                        onClick = {},
                    )
                }
            }
        }
    }

    private fun assertEllipsized(text: String) {
        var layout: TextLayoutResult? = null
        composeRule.onNode(hasText(text), useUnmergedTree = true).performSemanticsAction(
            SemanticsActions.GetTextLayoutResult,
        ) { action ->
            val results = mutableListOf<TextLayoutResult>()
            action(results)
            layout = results.firstOrNull()
        }

        val result = requireNotNull(layout) { "expected a text layout for '$text'" }
        assertEquals(
            "expected ellipsis overflow for '$text'",
            TextOverflow.Ellipsis,
            result.layoutInput.overflow,
        )
        assertTrue(
            "expected the last line of '$text' to be ellipsized",
            result.isLineEllipsized(result.lineCount - 1),
        )
    }
}
