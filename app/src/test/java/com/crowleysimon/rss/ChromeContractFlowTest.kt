package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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
        awaitFocused(hasSetTextAction())
        composeRule.onNode(hasSetTextAction()).performTextInput("Chrome")

        // The field still gates the app's shortcut actions, but Call itself must be
        // swallowed so the platform dialer cannot open over the draft.
        assertTrue(
            "Call must be consumed while the Search field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
        val shadow = Shadows.shadowOf(composeRule.activity)
        assertFalse(
            "Call must not start the platform dialer while the Search field has focus",
            shadow.peekNextStartedActivity() != null,
        )
        composeRule.onNode(hasSetTextAction()).assertTextEquals("Chrome")

        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText(ARTICLE_TITLE)))

        // The list owns focus now: Call is still consumed by the activity.
        assertTrue(
            "Call must be consumed once the results own focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )
    }

    @Test
    fun callOnAddFeedLaunchesTheOpmlDocumentPicker() {
        openAddFeed()
        awaitFocused(hasSetTextAction())

        // Call is not an IME editor action, so the screen keeps it live and routes it
        // to the picker instead of letting the platform dial out.
        assertTrue(
            "Call must be consumed while Add feed's URL field has focus",
            keyConsumed(KeyEvent.KEYCODE_CALL),
        )

        val shadow = Shadows.shadowOf(composeRule.activity)
        composeRule.waitUntil(timeoutMillis = 5_000) {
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
        composeRule.onNodeWithText("Import OPML").performClick()

        val shadow = Shadows.shadowOf(composeRule.activity)
        composeRule.waitUntil(timeoutMillis = 5_000) {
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
        awaitFocused(hasSetTextAction())

        var starConsumed = true
        var poundConsumed = true
        composeRule.runOnUiThread {
            starConsumed = composeRule.activity.onKeyDown(
                KeyEvent.KEYCODE_STAR,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0),
            )
            poundConsumed = composeRule.activity.onKeyDown(
                KeyEvent.KEYCODE_POUND,
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0),
            )
        }
        composeRule.waitForIdle()
        assertFalse("Star on AddFeed must pass through MainActivity.onKeyDown to TT9", starConsumed)
        assertFalse("Pound on AddFeed must pass through MainActivity.onKeyDown to TT9", poundConsumed)
    }

    @Test
    fun timelineReaderAndActionsHintBarsStayPinned() {
        openTimeline()
        assertHintBarPinned("More")

        openReader()
        assertHintBarPinned("Previous")

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    @Test
    fun listScreensHintBarsStayPinned() {
        openMore()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        pressDigit(Key.Two)
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        assertHintBarPinned("Search")

        // Wait for the list to finish its jump off the header; digit 1 activates the
        // first selectable feed (the digit path is already the established one here).
        awaitFocused(hasAnyDescendant(hasText("1 $FEED", substring = true)))
        pressDigit(Key.One)
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder:", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)

        pressDigit(Key.Three)
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        handFocusToTheList()
        assertHintBarPinned("Delete")
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)

        pressDigit(Key.Seven)
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
        assertHintBarPinned("Adjust")
    }

    @Test
    fun entryScreensHintBarsStayPinned() {
        openMore()
        pressDigit(Key.One)
        composeRule.waitUntilExactlyOneExists(hasText("Search or URL: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Search"), timeoutMillis = 5_000)
        assertHintBarPinned("Search")
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)

        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_POUND) }
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Results"), timeoutMillis = 5_000)
        assertHintBarPinned("Results")
        handFocusToTheList()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        goBack()
        openTimeline()

        // The filter bar is focused; Right selects the source field and OK opens the picker.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("All feeds"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }

    // --- helpers -------------------------------------------------------------------

    /**
     * Guidelines §1: the bar's bottom sits within a bar's padding of the root's bottom.
     * `boundsInRoot` is in pixels; 32 px is one bar padding plus text descent at the
     * default test density.
     */
    private fun assertHintBarPinned(bottomHintLabel: String) {
        val rootBottom = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val hintBottom = composeRule.onNodeWithText(bottomHintLabel).fetchSemanticsNode().boundsInRoot.bottom
        val gap = rootBottom - hintBottom
        assertTrue(
            "'$bottomHintLabel' must be pinned to the screen bottom (gap was $gap, root $rootBottom)",
            gap in 0f..32f,
        )
    }

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The field opens holding the IME; Down drops it and hands the bar back to the actions. */
    private fun handFocusToTheList() {
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        composeRule.runOnUiThread { consumed = composeRule.activity.dispatchKey(keyCode) }
        composeRule.waitForIdle()
        return consumed
    }

    private fun pressDigit(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
    }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private fun openReader() {
        openTimeline()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openAddFeed() {
        openMore()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("URL: ", substring = true), timeoutMillis = 5_000)
    }

    private fun openSearch() {
        openMore()
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_POUND) }
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val ARTICLE_ID = "chrome-article"
        const val ARTICLE_TITLE = "Chrome article"
    }
}
