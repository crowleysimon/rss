package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * CT-5. Focus has to be *visible*: the family contract is a 2 dp border + container
 * fill + shape morph, and the DpadList flag alone cannot show that the user can see it.
 *
 * The proof is a NATIVE-graphics capture of the real timeline: the focused row's
 * outermost stroke must be a line whose colour is not the row's fill, and after Down
 * moves focus away the same row must not paint it. What stays on the device checklist
 * (the row keeps its `harness-limited` flag): how the ring *looks* on a real panel —
 * contrast, 2 dp feel, animation.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusAppearanceFlowTest {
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
            val feedId = repository.addFeed(
                title = "Focus Feed",
                feedUrl = "https://focus.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            repository.upsertArticle(article("focus-one", feedId, ARTICLE_ONE, now))
            repository.upsertArticle(article("focus-two", feedId, ARTICLE_TWO, now - 3_600_000L))
        }
    }

    @Test
    fun theFocusedRowPaintsABorderTheUnfocusedRowDoesNot() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_ONE), timeoutMillis = 5_000)

        // The filter bar owns focus on arrival; Down hands it to the list (row 1).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(ARTICLE_ONE)))

        // A transparent legacy capture would make every comparison below vacuous.
        val root = composeRule.onRoot().captureToImage().toPixelMap()
        assertTrue("the window capture must contain opaque pixels", root.hasOpaquePixel())

        val focused = captureRow(ARTICLE_ONE)
        assertTrue("the focused row capture must be real", focused.hasOpaquePixel())
        val focusedFill = focused[focused.width / 2, focused.height / 2]
        assertNotNull(
            "a focused row must paint a left accent rail distinct from its fill",
            findLeftRail(focused, focusedFill),
        )

        // Down moves the ring to row 2; row 1 is now unfocused.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(ARTICLE_TWO)))

        val unfocused = captureRow(ARTICLE_ONE)
        val unfocusedFill = unfocused[unfocused.width / 2, unfocused.height / 2]
        assertNull(
            "an unfocused row must not paint the left accent rail",
            findLeftRail(unfocused, unfocusedFill),
        )
    }

    // --- helpers -------------------------------------------------------------------

    private fun captureRow(title: String): PixelMap =
        composeRule.onNodeWithText(title).captureToImage().toPixelMap()

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun PixelMap.hasOpaquePixel(): Boolean {
        for (x in 0 until width step 4) {
            for (y in 0 until height step 4) {
                if (this[x, y].alpha == 1f) return true
            }
        }
        return false
    }

    /**
     * The row's outermost stroke, if it has one: a horizontal line, uniform across the
     * central half of the width, whose colour is not the row's own fill. The capture's
     * bounds are the row's border box, so a 2 dp stroke shows up in the first rows; an
     * unfocused row's top band is its fill all the way up.
     */
    private fun findLeftRail(pixels: PixelMap, fill: Color): Color? {
        for (x in 0 until minOf(12, pixels.width)) {
            val colours = ((pixels.height / 4) until (pixels.height * 3 / 4)).map { y -> pixels[x, y] }
            val first = colours.first()
            if (first != fill && colours.all { it == first }) return first
        }
        return null
    }

    private fun article(id: String, feedId: String, title: String, publishedAt: Long) =
        ArticleEntity(
            id = id,
            feedId = feedId,
            guid = id,
            title = title,
            author = null,
            link = null,
            publishedAt = publishedAt,
            feedHtml = "<p>Body for the focus test.</p>",
            extractedText = null,
            imageUrl = null,
            read = false,
            starred = false,
            savedOffline = false,
            firstSeenAt = publishedAt,
            updatedAt = publishedAt,
        )

    private companion object {
        const val ARTICLE_ONE = "Focus article one"
        const val ARTICLE_TWO = "Focus article two"
    }
}
