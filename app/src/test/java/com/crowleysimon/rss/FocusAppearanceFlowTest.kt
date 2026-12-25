package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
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
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_ONE), timeoutMillis = 5_000)

        // The filter bar owns focus on arrival; Down hands it to the list (row 1).
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(ARTICLE_ONE)))

        // A transparent legacy capture would make every comparison below vacuous.
        val root = robot.root().image().toPixelMap()
        assertTrue("the window capture must contain opaque pixels", root.hasOpaquePixel())

        val focused = captureRow(ARTICLE_ONE)
        assertTrue("the focused row capture must be real", focused.hasOpaquePixel())
        val focusedFill = focused[focused.width / 2, focused.height / 2]
        assertNotNull(
            "a focused row must paint a border line distinct from its fill",
            findBorderLine(focused, focusedFill),
        )

        // Down moves the ring to row 2; row 1 is now unfocused.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(ARTICLE_TWO)))

        val unfocused = captureRow(ARTICLE_ONE)
        val unfocusedFill = unfocused[unfocused.width / 2, unfocused.height / 2]
        assertNull(
            "an unfocused row must not paint the focus border",
            findBorderLine(unfocused, unfocusedFill),
        )
    }

    // --- helpers -------------------------------------------------------------------

    private fun captureRow(title: String): PixelMap =
        robot.text(title).image().toPixelMap()

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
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
    private fun findBorderLine(pixels: PixelMap, fill: Color): Color? {
        for (y in 0 until minOf(12, pixels.height)) {
            val colours = ((pixels.width / 4) until (pixels.width * 3 / 4)).map { x -> pixels[x, y] }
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
