package com.crowleysimon.rss

import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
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
 * The remaining render/list fidelity and unit-only rows, driven through the real activity.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class RenderListFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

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
        app.timeline.openAllFilter()
        app.timeline.cycleStateFilter()
        app.composeRule.waitUntilExactlyOneExists(hasText("State: Starred", substring = true), timeoutMillis = 5_000)

        app.await {
            app.composeRule.onAllNodesWithTag(TAG_UNREAD_DOT, useUnmergedTree = true)
                .fetchSemanticsNodes().size == 1
        }

        app.composeRule.onNodeWithText(ARTICLE_GLYPH).assertIsDisplayed()
        app.composeRule.onNodeWithTag(TAG_UNREAD_DOT, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Unread")
        app.composeRule.onNodeWithTag(TAG_STARRED_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Starred")
    }

    @Test
    fun selectionClampsWhenTheListShrinksUnderIt() {
        openTimeline()
        app.pressKeys(Key.DirectionDown, 4)
        app.composeRule.onNodeWithText(ARTICLE_LONG).assertIsDisplayed()

        runBlocking { repository.setRead("render-long", true) }
        app.composeRule.waitUntilDoesNotExist(hasText(ARTICLE_LONG), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText(ARTICLE_CLAMP_TWO)))

        app.pressKey(Key.DirectionCenter)
        app.reader.awaitShown()
        app.composeRule.onNodeWithText(ARTICLE_CLAMP_TWO).assertIsDisplayed()
    }

    @Test
    fun theSourcePickerListsAllFeedsThenFoldersThenFeeds() {
        openTimeline()
        app.timeline.openSourcePicker()
        app.composeRule.waitUntilExactlyOneExists(hasText("All feeds"), timeoutMillis = 5_000)
        app.composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)

        val order = listOf("All feeds", FOLDER_NEWS, FOLDER_ALPHA, FEED_BETA, FEED_ZEBRA)
        order.forEach { label ->
            app.await {
                runCatching { app.composeRule.onNodeWithText(label).fetchSemanticsNode() }.isSuccess
            }
        }

        val tops = order.map { label ->
            label to app.composeRule.onNodeWithText(label).getUnclippedBoundsInRoot().top.value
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

        app.composeRule.onNodeWithText("1 $FEED_ZEBRA")
            .assertTextContains("4")
            .assert(!hasText(FOLDER_NEWS, ignoreCase = true))
    }

    @Test
    fun theReaderBodyScrollsWithDownOnTheRealArticle() {
        openLongArticle()
        app.composeRule.waitUntilExactlyOneExists(hasText(PARAGRAPH_ONE, substring = true), timeoutMillis = 5_000)

        val before = app.composeRule.onNodeWithText(PARAGRAPH_ONE, substring = true)
            .getUnclippedBoundsInRoot().top.value

        app.pressKeys(Key.DirectionDown, 3)

        app.await {
            app.composeRule.onNodeWithText(PARAGRAPH_ONE, substring = true)
                .getUnclippedBoundsInRoot().top.value < before
        }
    }

    @Test
    fun markAllReadWithNothingUnreadRefusesAndOffersNoUndo() {
        openMore()
        runBlocking {
            repository.observeTimeline(ArticleFilter.ALL, null, null).first()
                .forEach { repository.setRead(it.article.id, true) }
        }

        app.pressDigit(4)

        app.composeRule.waitUntilExactlyOneExists(hasText("No unread articles"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Undo mark all read").assertDoesNotExist()
    }

    @Test
    fun extractWithoutALinkIsInert() {
        openLongArticle()
        app.reader.openActions()

        app.pressKeys(Key.DirectionDown, 6)
        app.composeRule.onNodeWithText("7 Extract full text").assertIsDisplayed()

        app.pressKey(Key.DirectionCenter)
        app.waitForIdle()
        app.composeRule.onNodeWithText("Extracting…").assertDoesNotExist()
        assertNull(
            "a link-less article must not be extracted",
            runBlocking { repository.getArticle("render-long")?.extractedText },
        )
        app.composeRule.onNodeWithText("7 Extract full text").assertIsDisplayed()
    }

    @Test
    fun theImportAndExportRowsLaunchTheirDocumentPickers() {
        openMore()
        val shadow = Shadows.shadowOf(app.activity)

        app.pressDigit(5)
        app.await { shadow.peekNextStartedActivityForResult() != null }
        val import = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, import.action)
        assertTrue(
            "the import picker must be narrowed to OPML XML",
            import.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )

        app.pressDigit(6)
        app.await { shadow.peekNextStartedActivityForResult() != null }
        val export = shadow.getNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, export.action)
        assertEquals("text/xml", export.type)
        assertEquals("subscriptions.opml", export.getStringExtra(Intent.EXTRA_TITLE))
    }

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        app.await {
            app.composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle(ARTICLE_GLYPH)
    }

    private fun openLongArticle() {
        openTimeline()
        app.timeline.openArticleAt(3)
        app.reader.awaitShown()
    }

    private fun openMore() {
        openTimeline()
        app.timeline.openMore()
    }

    private fun openFeeds() {
        openMore()
        app.more.openFeeds(feedTitle = "1 $FEED_ZEBRA")
    }

    private fun longBody(): String = buildString {
        repeat(20) { index ->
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
