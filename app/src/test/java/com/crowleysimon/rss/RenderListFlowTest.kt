package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The remaining render/list fidelity and unit-only rows, driven through the real
 * activity: timeline row glyphs (TL-10), the selection clamp when the list shrinks
 * (TL-12), the full source picker order (SP-4), the feeds row badge without a
 * repeated folder sub-label (FD-2), reader scroll movement (RD-5), the
 * mark-all-read refusal (MR-3), the inert extract row without a link (AC-10),
 * and the OPML picker launches (MR-4/MR-5's app-side half).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class RenderListFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val news = repository.addFolder(FOLDER_NEWS)
            repository.addFolder(FOLDER_ALPHA)
            val zebra = repository.addFeed(
                title = FEED_ZEBRA,
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = news,
            )
            repository.addFeed(
                title = FEED_BETA,
                feedUrl = "https://beta.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            repository.upsertArticle(
                article("render-glyph", zebra, ARTICLE_GLYPH, now).copy(starred = true),
            )
            repository.upsertArticle(article("render-clamp-one", zebra, ARTICLE_CLAMP_ONE, now - 60_000L))
            repository.upsertArticle(article("render-clamp-two", zebra, ARTICLE_CLAMP_TWO, now - 120_000L))
            repository.upsertArticle(
                article("render-long", zebra, ARTICLE_LONG, now - 180_000L)
                    .copy(feedHtml = longBody(), link = null),
            )
        }
    }

    @Test
    fun timelineRowsRenderTheUnreadAndStarredGlyphs() {
        openTimeline()
        // Unread -> All -> Starred, asserting each step so the wrong filter fails here.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: Starred", substring = true), timeoutMillis = 5_000)

        // The label changes before the Starred query emits; until the old rows
        // animate out there are four unread indicators on screen, not one.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(TAG_UNREAD_DOT, useUnmergedTree = true)
                .fetchSemanticsNodes().size == 1
        }

        // Only the starred article is listed, and it is unread, so exactly one of each.
        composeRule.onNodeWithText(ARTICLE_GLYPH).assertIsDisplayed()
        composeRule.onNodeWithTag(TAG_UNREAD_DOT, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Unread")
        composeRule.onNodeWithTag(TAG_STARRED_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Starred")
    }

    @Test
    fun selectionClampsWhenTheListShrinksUnderIt() {
        openTimeline()
        // Rows: Glyph, Clamp one, Clamp two, Long. Down x4 from the filter bar selects Long.
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithText(ARTICLE_LONG).assertIsDisplayed()

        // Marking the selected article read removes its row from the Unread filter, so the
        // selection (index 3) is now past the end of a 3-row list and must clamp to
        // Clamp two. Without the clamp the ring vanishes and OK does nothing.
        runBlocking { repository.setRead("render-long", true) }
        composeRule.waitUntilDoesNotExist(hasText(ARTICLE_LONG), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText(ARTICLE_CLAMP_TWO)))

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_CLAMP_TWO).assertIsDisplayed()
    }

    @Test
    fun theSourcePickerListsAllFeedsThenFoldersThenFeeds() {
        openTimeline()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("All feeds"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)

        // Options arrive in two emissions: "All feeds" is in the remembered list from the
        // start, while the folder and feed rows appear when their flows emit. Wait for
        // each label's merged row before measuring any bounds.
        val order = listOf("All feeds", FOLDER_NEWS, FOLDER_ALPHA, FEED_BETA, FEED_ZEBRA)
        order.forEach { label ->
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runCatching { composeRule.onNodeWithText(label).fetchSemanticsNode() }.isSuccess
            }
        }

        // Folders keep their stored order (News, Alpha); feeds follow by title (Beta, Zebra).
        val tops = order.map { label ->
            label to composeRule.onNodeWithText(label).getUnclippedBoundsInRoot().top.value
        }
        tops.zipWithNext { (above, aboveTop), (below, belowTop) ->
            assertTrue(
                "'$above' must sit above '$below' in the picker, tops were $tops",
                aboveTop < belowTop,
            )
        }
    }

    @Test
    fun feedsRowsShowTheUnreadBadgeWithoutRepeatingTheFolder() {
        openFeeds()

        // The clickable row is one merged node: its title and unread badge read
        // back from the same node. The folder is already the section header, so
        // the row must not repeat it.
        composeRule.onNodeWithText("1 $FEED_ZEBRA")
            .assertTextContains("4")
            .assert(!hasText(FOLDER_NEWS, ignoreCase = true))
    }

    @Test
    fun theReaderBodyScrollsWithDownOnTheRealArticle() {
        openLongArticle()
        composeRule.waitUntilExactlyOneExists(hasText(PARAGRAPH_ONE, substring = true), timeoutMillis = 5_000)

        val before = composeRule.onNodeWithText(PARAGRAPH_ONE, substring = true)
            .getUnclippedBoundsInRoot().top.value

        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onNodeWithText(PARAGRAPH_ONE, substring = true)
                .getUnclippedBoundsInRoot().top.value < before
        }
    }

    @Test
    fun markAllReadWithNothingUnreadRefusesAndOffersNoUndo() {
        // Reach More while the timeline still has its articles, then read them all: the
        // refusal is about the store's unread set, not about the timeline's rows.
        openMore()
        runBlocking {
            repository.observeTimeline(com.crowleysimon.rss.data.ArticleFilter.ALL, null, null).first()
                .forEach { repository.setRead(it.article.id, true) }
        }

        // Mark all read is row 4 of More.
        composeRule.onRoot().performKeyInput { pressKey(Key.Four) }

        composeRule.waitUntilExactlyOneExists(hasText("No unread articles"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Undo mark all read").assertDoesNotExist()
    }

    @Test
    fun extractWithoutALinkIsInert() {
        openLongArticle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)

        // Extract full text is row 7.
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithText("7 Extract full text").assertIsDisplayed()

        // OK on the disabled row must do nothing: no extraction attempt, no label flip.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Extracting…").assertDoesNotExist()
        assertNull(
            "a link-less article must not be extracted",
            runBlocking { repository.getArticle("render-long")?.extractedText },
        )
        composeRule.onNodeWithText("7 Extract full text").assertIsDisplayed()
    }

    @Test
    fun theImportAndExportRowsLaunchTheirDocumentPickers() {
        openMore()
        val shadow = Shadows.shadowOf(composeRule.activity)

        // Import OPML is row 5.
        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivityForResult() != null }
        val import = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, import.action)
        assertTrue(
            "the import picker must be narrowed to OPML XML",
            import.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )

        // Export OPML is row 6.
        composeRule.onRoot().performKeyInput { pressKey(Key.Six) }
        composeRule.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivityForResult() != null }
        val export = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, export.action)
        assertEquals("text/xml", export.type)
        assertEquals("subscriptions.opml", export.getStringExtra(Intent.EXTRA_TITLE))
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_GLYPH), timeoutMillis = 5_000)
    }

    private fun openLongArticle() {
        openTimeline()
        // Long is the oldest of the four, so it is the fourth row.
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeeds() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED_ZEBRA"), timeoutMillis = 5_000)
    }

    private fun longBody(): String = buildString {
        repeat(20) { index ->
            // Zero-padded so "Paragraph 01" cannot also match 10..19 and make the
            // substring waits see a dozen nodes.
            append("<p>Paragraph ${"%02d".format(index + 1)} has enough words to fill a line and make the reader scroll.</p>")
        }
    }

    private fun article(id: String, feedId: String, title: String, publishedAt: Long) =
        ArticleEntity(
            id = id,
            feedId = feedId,
            guid = id,
            title = title,
            author = null,
            link = "https://zebra.example/$id",
            publishedAt = publishedAt,
            feedHtml = "<p>Short body for $title.</p>",
            extractedText = null,
            imageUrl = null,
            read = false,
            starred = false,
            savedOffline = false,
            firstSeenAt = publishedAt,
            updatedAt = publishedAt,
        )

    private companion object {
        const val FOLDER_NEWS = "News"
        const val FOLDER_ALPHA = "Alpha"
        const val FEED_ZEBRA = "Zebra Feed"
        const val FEED_BETA = "Beta Feed"
        const val ARTICLE_GLYPH = "Glyph article"
        const val ARTICLE_CLAMP_ONE = "Clamp one"
        const val ARTICLE_CLAMP_TWO = "Clamp two"
        const val ARTICLE_LONG = "Long article"
        const val PARAGRAPH_ONE = "Paragraph 01"
        const val TAG_UNREAD_DOT = "unread-dot"
        const val TAG_STARRED_BADGE = "starred-badge"
    }
}
