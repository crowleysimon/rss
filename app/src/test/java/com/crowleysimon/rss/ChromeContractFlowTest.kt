package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The family chrome contracts on the real screens: the IME gate on Search (SR-6/CT-15),
 * the OPML document-picker launch from Add feed's Call key and hint (AF-6), and the §1
 * height contract that every screen's hint bar sits at the root bottom (CT-8).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ChromeContractFlowTest {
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
                title = FEED,
                feedUrl = "https://chrome.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = repository.addFolder(FOLDER),
            )
            val now = clock.millis()
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = ARTICLE_TITLE,
                    author = null,
                    link = null,
                    publishedAt = now,
                    feedHtml = "<p>Body.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    @Test
    fun callIsConsumedWhileTheSearchFieldHasFocusSoTheDialerCannotOpen() {
        openSearch()
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).enterText("Chrome")

        // The field still gates the app's shortcut actions, but Call itself must be
        // swallowed so the platform dialer cannot open over the draft.
        assertTrue(
            "Call must be consumed while the Search field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
        val shadow = Shadows.shadowOf(robot.host)
        assertFalse(
            "Call must not start the platform dialer while the Search field has focus",
            shadow.peekNextStartedActivity() != null,
        )
        robot.select(editableMatcher()).requireText("Chrome")

        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(ARTICLE_TITLE)))

        // The list owns focus now: Call is still consumed by the activity.
        assertTrue(
            "Call must be consumed once the results own focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
    }

    @Test
    fun callOnAddFeedLaunchesTheOpmlDocumentPicker() {
        openAddFeed()
        awaitFocused(editableMatcher())

        // Call is not an IME editor action, so the screen keeps it live and routes it
        // to the picker instead of letting the platform dial out.
        assertTrue(
            "Call must be consumed while Add feed's URL field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )

        val shadow = Shadows.shadowOf(robot.host)
        robot.waitUntil(timeoutMillis = 5_000) {
            shadow.peekNextStartedActivityForResult() != null
        }
        val intent = shadow.peekNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(
            "the picker must be narrowed to OPML XML, was ${intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()}",
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )
    }

    @Test
    fun tappingTheImportOpmlHintLaunchesTheOpmlDocumentPicker() {
        openAddFeed()

        // The tappable Import OPML hint shares the Call key's action; the system
        // picker itself is device-owned.
        robot.text("Import OPML").click()

        val shadow = Shadows.shadowOf(robot.host)
        robot.waitUntil(timeoutMillis = 5_000) {
            shadow.peekNextStartedActivityForResult() != null
        }
        val intent = shadow.peekNextStartedActivityForResult()!!.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(
            "the picker must be narrowed to OPML XML, was ${intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()}",
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("text/xml") == true,
        )
    }

    @Test
    fun starAndPoundOnAddFeedAreNotSwallowedByMainActivityOnKeyDown() {
        openAddFeed()
        awaitFocused(editableMatcher())

        var starConsumed = true
        var poundConsumed = true
        robot.runOnUiThread {
            starConsumed = robot.host.onKeyDown(
                KeyEvent.KEYCODE_STAR,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0),
            )
            poundConsumed = robot.host.onKeyDown(
                KeyEvent.KEYCODE_POUND,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0),
            )
        }
        robot.idle()
        assertFalse("Star on AddFeed must pass through MainActivity.onKeyDown to TT9", starConsumed)
        assertFalse("Pound on AddFeed must pass through MainActivity.onKeyDown to TT9", poundConsumed)
    }

    @Test
    fun timelineReaderAndActionsHintBarsStayPinned() {
        openTimeline()
        assertHintBarPinned("More")

        openReader()
        assertHintBarPinned("Previous")

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun listScreensHintBarsStayPinned() {
        openMore()
        robot.tag("hint-bar").refutePresent()

        pressDigit(Key.Two)
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        assertHintBarPinned("Search")

        // Wait for the list to finish its jump off the header; digit 1 activates the
        // first selectable feed (the digit path is already the established one here).
        awaitFocused(containing(textMatcher("1 $FEED", substring = true)))
        pressDigit(Key.One)
        robot.await(textMatcher("1 Folder:", substring = true), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()
        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)

        pressDigit(Key.Three)
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        handFocusToTheList()
        assertHintBarPinned("Delete")
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)

        pressDigit(Key.Seven)
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)
        assertHintBarPinned("Adjust")
    }

    @Test
    fun entryScreensHintBarsStayPinned() {
        openMore()
        pressDigit(Key.One)
        robot.await(textMatcher("Search or URL: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Search"), timeoutMillis = 5_000)
        assertHintBarPinned("Search")
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)

        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Results"), timeoutMillis = 5_000)
        assertHintBarPinned("Results")
        handFocusToTheList()
        robot.tag("hint-bar").refutePresent()
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        goBack()
        openTimeline()

        // The filter bar is focused; Right selects the source field and OK opens the picker.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("All feeds"), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()
    }

    // --- helpers -------------------------------------------------------------------

    /**
     * Guidelines §1: the bar's bottom sits within a bar's padding of the root's bottom.
     * `boundsInRoot` is in pixels; 32 px is one bar padding plus text descent at the
     * default test density.
     */
    private fun assertHintBarPinned(bottomHintLabel: String) {
        val rootBottom = robot.root().fetch().boundsInRoot.bottom
        val hintBottom = robot.text(bottomHintLabel).fetch().boundsInRoot.bottom
        val gap = rootBottom - hintBottom
        assertTrue(
            "'$bottomHintLabel' must be pinned to the screen bottom (gap was $gap, root $rootBottom)",
            gap in 0f..32f,
        )
    }

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    /** The field opens holding the IME; Down drops it and hands the bar back to the actions. */
    private fun handFocusToTheList() {
        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        robot.runOnUiThread { consumed = robot.host.dispatchKey(keyCode) }
        robot.idle()
        return consumed
    }

    private fun pressDigit(key: Key) {
        robot.root().keyEvents { pressKey(key) }
    }

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private fun openReader() {
        openTimeline()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openAddFeed() {
        openMore()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("URL: ", substring = true), timeoutMillis = 5_000)
    }

    private fun openSearch() {
        openMore()
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val ARTICLE_ID = "chrome-article"
        const val ARTICLE_TITLE = "Chrome article"
    }
}
