package com.crowleysimon.rss

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.test.core.app.ApplicationProvider
import android.app.Application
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
 * The reader route through the real graph: navigation between articles, the marks a
 * reader row writes, and the outbound intents the action rows fire.
 *
 * These all assert on persisted Room state as well as on screen text, because the screen
 * text is fed *by* that state and would agree with itself even if the write were wrong.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderAndActionsFlowTest {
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

    /** The seeded feed's id, so the tests that rewrite an article share one. */
    private var feedId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            feedId = repository.addFeed(
                title = "Reader Feed",
                feedUrl = "https://reader.example/feed.xml",
                siteUrl = "https://reader.example",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            // Newest first, so "one" sorts above "two" and the Right key moves to two.
            repository.upsertArticle(
                article("reader-two", feedId, "Reader article two", "https://reader.example/two", now - 7_200_000L),
            )
            repository.upsertArticle(
                article("reader-one", feedId, "Reader article one", "https://reader.example/one", now),
            )
        }
    }

    /**
     * The reader computes its neighbours asynchronously (`neighboursJob`), so the walk
     * hints' enabledness lands a moment after the article title does. Wait for a node
     * query to see the enabled state instead of racing the coroutine that sets it.
     */
    private fun awaitEnabledHint(label: String) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher(label) and enabledMatcher()).fetch().isNotEmpty()
        }
    }

    @Test
    fun rightAndLeftWalkBetweenArticlesInTheTimeline() {
        // Switch to the All filter first. Neighbour lookup uses the same filter as the
        // timeline, and opening an article marks it read, so under Unread the article
        // just visited drops out of the set and the walk would be one-directional. All
        // keeps both rows in the set, so the walk really is symmetric.
        openAllFilter()
        // "Reader article one" is newer, so the timeline lists it first and row 2 is
        // "Reader article two".
        openSecondRow("Reader article two")

        // The hint set is the reader's view of the timeline's ordering: the newer article
        // is one Right away, and nothing older exists, so the left hint is disabled
        // rather than absent. Enabledness is the assertion, not presence.
        awaitEnabledHint("Next")
        robot.text("Next").requireEnabled()
        robot.text("Previous").requireDisabled()

        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.await(textMatcher("Reader article one"), timeoutMillis = 5_000)
        robot.text("Reader article one").requireDisplayed()

        // Now the older article is one Left away and the newer one is already behind, so
        // the hint set is the mirror image. That makes the assertions above a claim about
        // the ordering rather than about one fixed screen.
        awaitEnabledHint("Previous")
        robot.text("Previous").requireEnabled()
        robot.text("Next").requireDisabled()

        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.await(textMatcher("Reader article two"), timeoutMillis = 5_000)
        robot.text("Reader article two").requireDisplayed()

        // Both articles were visited, so both are now read in Room.
        assertTrue(article(ARTICLE_ONE)!!.read)
        assertTrue(article(ARTICLE_TWO)!!.read)
    }

    @Test
    fun openingAnArticleMarksItReadInRoomAndDropsItFromTheUnreadTimeline() {
        robot.await(textMatcher("Reader article one"), timeoutMillis = 5_000)
        // Both articles start unread, so the subtitle counts two.
        robot.text("2 unread", substring = true).requireDisplayed()

        openArticle("Reader article one")

        assertTrue(article(ARTICLE_ONE)!!.read)
        assertFalse("the other article must stay unread", article(ARTICLE_TWO)!!.read)

        // Back to the timeline: the default Unread filter now shows only the one left.
        goBack()
        robot.await(textMatcher("1 unread", substring = true), timeoutMillis = 5_000)
        robot.text("Reader article one").refutePresent()
        robot.text("Reader article two").requireDisplayed()
    }

    @Test
    fun markUnreadFromActionsReturnsToTheTimelineWithTheArticleUnreadAgain() {
        openArticle("Reader article one")
        assertTrue(article(ARTICLE_ONE)!!.read)

        openActions()
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("4 Mark unread").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // Mark unread pops back to the reader it came from; one more Back reaches the
        // timeline, where the default Unread filter is showing again.
        robot.await(textMatcher("Reader article one"), timeoutMillis = 5_000)
        robot.text("1 Star").refutePresent()
        goBack()
        robot.await(textMatcher("2 unread", substring = true), timeoutMillis = 5_000)
        assertFalse(article(ARTICLE_ONE)!!.read)
        robot.text("Reader article one").requireDisplayed()
    }

    @Test
    fun theStarToggleRowFlipsThePersistedFlagAndTheReaderHeaderGlyph() {
        openArticle("Reader article one")
        robot.tag("starred-badge").refutePresent()

        openActions()
        robot.text("1 Star").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("1 Unstar"), timeoutMillis = 5_000)
        assertTrue(article(ARTICLE_ONE)!!.starred)

        // Back into the reader, the header now carries the starred badge icon.
        goBack()
        robot.await(textMatcher("Reader article one"), timeoutMillis = 5_000)
        robot.tag("starred-badge").requireDisplayed()
    }

    @Test
    fun saveOfflinePersistsTheFlagAndAddsTheRowToTheActionsList() {
        openArticle("Reader article one")
        openActions()
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("5 Save offline").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("5 Remove offline"), timeoutMillis = 5_000)
        assertTrue(article(ARTICLE_ONE)!!.savedOffline)

        // The saved-offline filter on the timeline is the user-visible consequence.
        // Actions pop to the reader, and the reader to the timeline.
        goBack()
        robot.await(textMatcher("Reader article one"), timeoutMillis = 5_000)
        goBack()
        // The timeline restores list focus on return; move it back to the State field
        // so the filter can be cycled.
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        openSavedOfflineFilter()
        // The filter label updates before Room's saved-filter query emits, and
        // article two is still on screen until that query lands. Wait for the
        // filtered list rather than racing the database.
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher("Reader article one")).fetch().isNotEmpty() &&
                robot.all(textMatcher("Reader article two")).fetch().isEmpty()
        }
        robot.text("Reader article one").requireDisplayed()
        robot.text("Reader article two").refutePresent()
    }

    @Test
    fun openInBrowserStartsAViewIntentForTheArticlesOwnLink() {
        openArticle("Reader article one")
        openActions()
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("3 Open in browser").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/one", started.data.toString())
    }

    @Test
    fun shareStartsAChooserCarryingTheArticleLink() {
        openArticle("Reader article one")
        openActions()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.text("2 Share").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // createChooser wraps the SEND intent, so the payload sits one level in.
        val chooser = nextStartedActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val shared = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, shared.action)
        assertEquals("text/plain", shared.type)
        assertEquals("https://reader.example/one", shared.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun theLinksScreenListsEveryLinkAndOpensTheFocusedOne() {
        runBlocking {
            repository.upsertArticle(
                article("reader-one", feedId, "Reader article one", "https://reader.example/one", clock.millis())
                    .copy(
                        feedHtml = "<p>Body</p>" +
                            "<a href=\"https://reader.example/docs\">The docs</a>" +
                            "<a href=\"https://reader.example/changelog\">The changelog</a>",
                    ),
            )
        }
        openArticle("Reader article one")
        openActions()

        // star 1, share 2, browser 3, mark unread 4, offline 5, links 6.
        repeat(5) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("6 Links (2)").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("The docs"), timeoutMillis = 5_000)
        robot.text("The changelog").requireDisplayed()

        // The header subtitle is "Links" plus a plural, rendered with the two leading
        // spaces ScreenHeader puts before every subtitle.
        robot.text("2 found", substring = true).requireDisplayed()

        // The first row is focused, so OK opens the first link, not the second.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/docs", started.data.toString())
    }

    @Test
    fun aRowDisabledByAMissingLinkIsSkippedByTheOkKey() {
        runBlocking {
            repository.upsertArticle(
                article("reader-two", feedId, "Reader article two", "https://reader.example/two", clock.millis())
                    .copy(link = null),
            )
        }
        openArticle("Reader article two")
        openActions()

        // With no link, Share and Open in browser are disabled, so their rows render in
        // the dimmed colour but are still rows; the enabled-ness is what OK acts on.
        robot.text("2 Share").requireDisplayed()
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.idle()

        // Nothing was started, and the screen did not move.
        assertEquals(0, startedActivityCount())
        robot.text("1 Star").requireDisplayed()

        // The control: the same key on the ENABLED row of an article that does have a link
        // DOES start the activity, so the zero above is about the disabled row and not
        // about a dead OK. Opening reader-two marked it read, so the default Unread
        // timeline now lists only reader-one.
        goBack()
        goBack()
        openArticle("Reader article one")
        openActions()
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("3 Open in browser").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        val started = nextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://reader.example/one", started.data.toString())
    }

    // --- helpers -------------------------------------------------------------------

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openArticle(title: String) = openTimelineRow(title, downs = 1, state = "Unread")

    /** Row 2 of the timeline: Down enters the list on row 1, a second Down moves to row 2. */
    private fun openSecondRow(title: String) = openTimelineRow(title, downs = 2, state = "All")

    /**
     * The timeline's first filter field starts on Unread and cycles to All. The field has
     * focus on arrival, so OK is the whole interaction.
     */
    private fun openAllFilter() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
    }

    /**
     * Opens a timeline row. [state] is the filter the field is on, which is also how the
     * helper knows the timeline is showing: the filter bar is gone the moment the reader
     * is, so its absence is the screen change.
     */
    private fun openTimelineRow(title: String, downs: Int, state: String) {
        val filterBar = textMatcher("State: $state", substring = true)
        robot.await(filterBar, timeoutMillis = 5_000)
        robot.await(textMatcher(title), timeoutMillis = 5_000)
        // The timeline autofocuses the filter bar; the first Down enters the list.
        repeat(downs) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(filterBar, timeoutMillis = 5_000)
        robot.await(textMatcher(title), timeoutMillis = 5_000)
    }

    private fun openActions() {
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)
    }

    /**
     * The timeline's first filter field cycles Unread -> All -> Starred -> Saved Offline,
     * so three OK presses reach Saved Offline. The state label is asserted after each step
     * so a test that lands on the wrong filter fails here rather than on a row assertion
     * that happens not to be there.
     */
    private fun openSavedOfflineFilter() {
        listOf("State: All", "State: Starred", "State: Saved Offline").forEach { expected ->
            robot.root().keyEvents { pressKey(Key.DirectionCenter) }
            robot.await(textMatcher(expected, substring = true), timeoutMillis = 5_000)
        }
    }

    private fun article(id: String) = runBlocking { repository.getArticle(id) }

    private fun nextStartedActivity(): Intent {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var started: Intent? = null
        robot.waitUntil(timeoutMillis = 5_000) {
            (shadow.nextStartedActivity?.also { started = it }) != null
        }
        return started!!
    }

    private fun startedActivityCount(): Int {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        return shadow.nextStartedActivity?.let { 1 } ?: 0
    }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        link: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = link,
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for ${"the reader flow test. ".repeat(20)}</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )

    private companion object {
        const val ARTICLE_ONE = "reader-one"
        const val ARTICLE_TWO = "reader-two"
    }
}
