package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * FeedDetailScreen is the only place a user can rename, refile or unsubscribe a
 * feed, and no test rendered it. These pin the five rows, the header identity
 * and the failure text a user needs before trusting a refresh.
 */
@RunWith(RobolectricTestRunner::class)
class FeedDetailScreenTest {
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = feedDetailScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()




    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun `names the feed in the header and lists its five rows`() {
        val feedId = runBlocking { fixture.addFeed("Alpha", feedUrl = "https://alpha.example/feed.xml") }
        robot.show(feedId)

        // The header is the only thing telling the user which feed they are
        // about to unsubscribe from.
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)
        robot.text("Alpha").requireDisplayed()
        // The feed URL is the header subtitle, which ScreenHeader prefixes with
        // two spaces, hence the substring match.
        robot.text("https://alpha.example/feed.xml", substring = true)
            .requireDisplayed()

        // The five rows in order, numbered for the d-pad.
        robot.text(
            numberedLabel(0, fixture.str(R.string.feeddetail_folder, fixture.str(R.string.feeddetail_none))),
        ).requireDisplayed()
        robot.text(numberedLabel(1, fixture.str(R.string.feeddetail_name, "Alpha")))
            .requireDisplayed()
        robot.text(numberedLabel(2, fixture.str(R.string.feeddetail_refresh_now)))
            .requireDisplayed()
        robot.text(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .requireDisplayed()
        robot.text(numberedLabel(4, fixture.str(R.string.feeddetail_unsubscribe)))
            .requireDisplayed()
    }

    @Test
    fun `a feed inside a folder names that folder`() {
        val feedId = runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
        }
        robot.show(feedId)

        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)
        robot.text(numberedLabel(0, fixture.str(R.string.feeddetail_folder, "News")))
            .requireDisplayed()
        robot.text(
            numberedLabel(0, fixture.str(R.string.feeddetail_folder, fixture.str(R.string.feeddetail_none))),
        ).refutePresent()
    }

    @Test
    fun `a failing feed explains why before the user refreshes`() {
        val feedId = runBlocking {
            fixture.addFeed("Broken Feed", errorMessage = "HTTP 500")
        }
        robot.show(feedId)

        robot.awaitAny(textMatcher("HTTP 500"), timeoutMillis = 5_000)
        robot.text("HTTP 500").requireDisplayed()
    }

    @Test
    fun `a healthy feed shows no error line`() {
        val feedId = runBlocking { fixture.addFeed("Healthy Feed") }
        robot.show(feedId)

        robot.awaitAny(textMatcher("Healthy Feed"), timeoutMillis = 5_000)
        robot.text("HTTP 500").refutePresent()
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheRenameField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        val feedId = runBlocking { fixture.addFeed("ab") }
        robot.show(feedId)
        robot.awaitAny(textMatcher("ab"), timeoutMillis = 5_000)

        // Row 2 is Name; OK opens its inline editor seeded with the title.
        robot.key(Key.DirectionDown)
        robot.key(Key.DirectionCenter)
        robot.text(
            numberedLabel(1, fixture.str(R.string.folders_name_label)),
        ).requireDisplayed()
        robot.editable().requestFocus()
        robot.awaitFieldFocused()
        robot.select(editableMatcher()).clear()

        robot.pressDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        robot.select(editableMatcher()).clear()
        robot.holdDigitsInOrder()
        robot.select(editableMatcher()).requireText("0123456789")
    }

    @Test
    fun imeDoneSavesTheRenameAndDoesNotRunUnsubscribe() {
        val feedId = runBlocking { fixture.addFeed("Old Title") }
        var deleted = false
        robot.show(feedId, onDeleted = { deleted = true })
        robot.awaitAny(textMatcher("Old Title"), timeoutMillis = 5_000)

        // Name is row 2; OK opens the inline editor seeded with the title.
        robot.key(Key.DirectionDown)
        robot.key(Key.DirectionCenter)
        robot.editable().requestFocus()
        robot.awaitFieldFocused()
        robot.select(editableMatcher()).clear()

        // 0018: the T9 IME remaps keypad digits, and '5' must not run row 5.
        // The digits go in through the hardware path, the letters around them
        // through the field, so the saved title is exactly '9to5 Mac'. Pin the
        // cursor to the end after each hardware append, which updates the text
        // without moving the field's selection.
        robot.select(editableMatcher()).key(Key.Nine)
        robot.select(editableMatcher()).selectRange(TextRange(1))
        robot.select(editableMatcher()).enterText("to")
        robot.select(editableMatcher()).key(Key.Five)
        robot.select(editableMatcher()).selectRange(TextRange(4))
        robot.select(editableMatcher()).enterText(" Mac")
        robot.select(editableMatcher()).requireText("9to5 Mac")

        // Hardware OK reaches the field as its IME Done action; it must save
        // the draft rather than falling through to the screen's row action.
        robot.editable().submitIme()

        robot.waitUntil(timeoutMillis = 5_000) {
            runBlocking { fixture.repository.getFeed(feedId)?.title } == "9to5 Mac"
        }
        assertEquals("9to5 Mac", runBlocking { fixture.repository.getFeed(feedId)?.title })
        assertFalse("row 5 Unsubscribe must not run", deleted)
        // The dialog copy, not the title, proves row 5 never opened its confirm;
        // during typing the feed still had its old title.
        robot.text(fixture.str(R.string.feeddetail_unsubscribe_message))
            .refutePresent()
        val renamedRow = numberedLabel(1, fixture.str(R.string.feeddetail_name, "9to5 Mac"))
        robot.awaitAny(textMatcher(renamedRow), timeoutMillis = 5_000)
        robot.text(renamedRow).requireDisplayed()
    }

    @Test
    fun `hides the hint bar in normal mode and shows save while renaming`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        robot.show(feedId)

        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()

        robot.key(Key.DirectionDown)
        robot.key(Key.DirectionCenter)
        robot.text(fixture.str(R.string.common_save)).requireDisplayed()
    }

    @Test
    fun `mark all read reports back that it worked`() {
        val feedId = runBlocking {
            val id = fixture.addFeed("Alpha")
            fixture.addArticle(id = "a1", feedId = id)
            id
        }
        robot.show(feedId)
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)

        // Row 4 is Mark all read. A user reaches it with Down three times from
        // the folder row, then OK. Nothing else on the screen reports the
        // outcome, so if the status line went away the user would get no
        // confirmation their articles were marked read.
        repeat(3) { robot.key(Key.DirectionDown) }
        robot.key(Key.DirectionCenter)
        robot.awaitAny(textMatcher("All articles marked read"), timeoutMillis = 5_000)

        robot.text("All articles marked read").requireDisplayed()
    }

    @Test
    fun `unsubscribing asks for confirmation first`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        robot.show(feedId)
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)

        repeat(4) { robot.key(Key.DirectionDown) }
        robot.key(Key.DirectionCenter)

        // Losing a subscription is destructive, so the dialog must name the feed
        // and say what happens to its articles before anything is deleted.
        robot.text(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha"))
            .requireDisplayed()
        robot.text(fixture.str(R.string.feeddetail_unsubscribe_message))
            .requireDisplayed()
    }

    @Test
    fun `a deleted feed is not on screen`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        robot.show(feedId)
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)
        runBlocking { fixture.repository.deleteFeed(feedId) }
        robot.idle()

        // Without the row the screen falls back to the generic header rather
        // than showing a feed the user no longer has.
        robot.text(fixture.str(R.string.feeddetail_header_fallback)).requireDisplayed()
        robot.text("Alpha").refutePresent()
    }
}
