package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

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
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: Starred", substring = true), timeoutMillis = 5_000)

        // The label changes before the Starred query emits; until the old rows
        // animate out there are four unread indicators on screen, not one.
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.tags(TAG_UNREAD_DOT, useUnmergedTree = true)
                .fetch().size == 1
        }

        // Only the starred article is listed, and it is unread, so exactly one of each.
        robot.text(ARTICLE_GLYPH).requireDisplayed()
        robot.tag(TAG_UNREAD_DOT, useUnmergedTree = true)
            .requireDisplayed()
            .requireContentDescription("Unread")
        robot.tag(TAG_STARRED_BADGE, useUnmergedTree = true)
            .requireDisplayed()
            .requireContentDescription("Starred")
    }

    @Test
    fun selectionClampsWhenTheListShrinksUnderIt() {
        openTimeline()
        // Rows: Glyph, Clamp one, Clamp two, Long. Down x4 from the filter bar selects Long.
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text(ARTICLE_LONG).requireDisplayed()

        // Marking the selected article read removes its row from the Unread filter, so the
        // selection (index 3) is now past the end of a 3-row list and must clamp to
        // Clamp two. Without the clamp the ring vanishes and OK does nothing.
        runBlocking { repository.setRead("render-long", true) }
        robot.awaitNone(textMatcher(ARTICLE_LONG), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher(ARTICLE_CLAMP_TWO)))

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.text(ARTICLE_CLAMP_TWO).requireDisplayed()
    }

    @Test
    fun theSourcePickerListsAllFeedsThenFoldersThenFeeds() {
        openTimeline()
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("All feeds"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)

        // Options arrive in two emissions: "All feeds" is in the remembered list from the
        // start, while the folder and feed rows appear when their flows emit. Wait for
        // each label's merged row before measuring any bounds.
        val order = listOf("All feeds", FOLDER_NEWS, FOLDER_ALPHA, FEED_BETA, FEED_ZEBRA)
        order.forEach { label ->
            robot.waitUntil(timeoutMillis = 5_000) {
                runCatching { robot.text(label).fetch() }.isSuccess
            }
        }

        // Folders keep their stored order (News, Alpha); feeds follow by title (Beta, Zebra).
        val tops = order.map { label ->
            label to robot.text(label).boundsInRoot().top.value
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
        robot.text("1 $FEED_ZEBRA")
            .requireSubstring("4")
            .requireSelector(!textMatcher(FOLDER_NEWS, ignoreCase = true))
    }

    @Test
    fun theReaderBodyScrollsWithDownOnTheRealArticle() {
        openLongArticle()
        robot.await(textMatcher(PARAGRAPH_ONE, substring = true), timeoutMillis = 5_000)

        val before = robot.text(PARAGRAPH_ONE, substring = true)
            .boundsInRoot().top.value

        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        robot.waitUntil(timeoutMillis = 5_000) {
            robot.text(PARAGRAPH_ONE, substring = true)
                .boundsInRoot().top.value < before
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
        robot.root().keyEvents { pressKey(Key.Four) }

        robot.await(textMatcher("No unread articles"), timeoutMillis = 5_000)
        robot.text("Undo mark all read").refutePresent()
    }

    @Test
    fun extractWithoutALinkIsInert() {
        openLongArticle()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)

        // Extract full text is row 7.
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("7 Extract full text").requireDisplayed()

        // OK on the disabled row must do nothing: no extraction attempt, no label flip.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.idle()
        robot.text("Extracting…").refutePresent()
        assertNull(
            "a link-less article must not be extracted",
            runBlocking { repository.getArticle("render-long")?.extractedText },
        )
        robot.text("7 Extract full text").requireDisplayed()
    }

    @Test
    fun theImportAndExportRowsLaunchTheirDocumentPickers() {
        openMore()
        val shadow = Shadows.shadowOf(robot.host)

        // Import OPML is row 5.
        robot.root().keyEvents { pressKey(Key.Five) }
        robot.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivityForResult() != null }
        val import = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, import.action)
        assertTrue(
            "the import picker must be narrowed to OPML XML",
            import.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )

        // Export OPML is row 6.
        robot.root().keyEvents { pressKey(Key.Six) }
        robot.waitUntil(timeoutMillis = 5_000) { shadow.peekNextStartedActivityForResult() != null }
        val export = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, export.action)
        assertEquals("text/xml", export.type)
        assertEquals("subscriptions.opml", export.getStringExtra(Intent.EXTRA_TITLE))
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    private fun openTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_GLYPH), timeoutMillis = 5_000)
    }

    private fun openLongArticle() {
        openTimeline()
        // Long is the oldest of the four, so it is the fourth row.
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeeds() {
        openMore()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 $FEED_ZEBRA"), timeoutMillis = 5_000)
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
