package com.crowleysimon.rss.ui.screens.search

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertTrue
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * SearchScreen had no render test, so nothing pinned the query field, the result
 * rows or the empty result.
 *
 * The ViewModel debounces the query by 250 ms on the injected Main dispatcher,
 * which is a [UnconfinedTestDispatcher] here. Virtual time does not move on its
 * own, so the test holds the scheduler and steps it explicitly rather than
 * sleeping.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SearchScreenTest {
    private val scheduler = TestCoroutineScheduler()

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = searchScreenRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher(scheduler))



    @After
    fun tearDown() {
        fixture.close()
    }



    /** Runs the pending debounce. Never advanceUntilIdle: `now` ticks forever. */
    private fun settleQuery() {
        scheduler.advanceTimeBy(1_000)
        robot.idle()
    }

    private suspend fun seed(publishedHoursAgo: Long = 0L) {
        val feedId = fixture.addFeed("Rust Weekly")
        fixture.addArticle(
            id = "a1",
            feedId = feedId,
            title = "Kotlin coroutines explained",
            html = "<p>Structured concurrency</p>",
            publishedAt = fixture.nowMillis - publishedHoursAgo * 3_600_000L,
        )
    }

    @Test
    fun `shows the query field and down results escape while focused`() {
        robot.show()
        robot.focusTheQueryField()

        robot.text(fixture.str(R.string.title_search)).requireDisplayed()
        robot.text(fixture.str(R.string.search_label)).requireDisplayed()
        robot.text(fixture.str(R.string.search_hint_results)).requireDisplayed()
        robot.text("Open").refutePresent()
        robot.text("Close").refutePresent()
        robot.text("Kotlin coroutines explained").refutePresent()
    }

    @Test
    fun downFromTheQueryFieldReachesTheEmptyResultsList() {
        // The results list is focusable even with no matches, so Down must hand
        // focus over; keeping it in the field leaves the IME owning the keypad.
        robot.show()
        robot.focusTheQueryField()

        robot.key(Key.DirectionDown)

        robot.awaitNoFieldFocus()
        robot.select(editableMatcher()).requireUnfocused()
    }

    @Test
    fun okFromTheQueryFieldHandsFocusToTheResultsList() {
        // Pressing OK in the field must drop the IME and hand focus to the results
        // list, so keypad shortcuts (* / #) work again without hunting for Down.
        robot.show()
        robot.focusTheQueryField()

        robot.key(Key.DirectionCenter)

        robot.awaitNoFieldFocus()
        robot.select(editableMatcher()).requireUnfocused()
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheQueryField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        robot.show()
        robot.focusTheQueryField()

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
    fun `the hint bar hides once down leaves the query field`() {
        robot.show()
        robot.focusTheQueryField()

        robot.text(fixture.str(R.string.search_hint_results)).requireDisplayed()

        robot.key(Key.DirectionDown)
        robot.awaitNoFieldFocus()

        robot.tag("hint-bar").refutePresent()
        robot.text("Open").refutePresent()
        robot.text("Close").refutePresent()
    }

    @Test
    fun `a matching query shows the article with its feed and unread marker`() {
        runBlocking { seed() }
        robot.show()

        robot.select(editableMatcher()).enterText("kotlin")
        settleQuery()
        robot.awaitAny(textMatcher("Kotlin coroutines explained"), timeoutMillis = 5_000)

        // The three things a result row tells a user: which feed, what it is
        // called, and that it is still unread.
        robot.text("Rust Weekly").requireDisplayed()
        robot.text("Kotlin coroutines explained").requireDisplayed()
        robot.tag("unread-dot", useUnmergedTree = true)
            .requireDisplayed()
            .requireContentDescription(fixture.str(R.string.cd_unread))
    }

    @Test
    fun `shows how long ago a result was published`() {
        runBlocking { seed(publishedHoursAgo = 3) }
        robot.show()

        robot.select(editableMatcher()).enterText("kotlin")
        settleQuery()
        robot.awaitAny(textMatcher("Kotlin coroutines explained"), timeoutMillis = 5_000)

        // The fixed clock and a seeded publish time make this "3h" on every run,
        // not "3h" only when the suite happens to run in a particular minute.
        robot.text(fixture.str(R.string.time_hours_short, 3)).requireDisplayed()
    }

    @Test
    fun `a query nothing matches leaves the list empty`() {
        runBlocking { seed() }
        robot.show()

        robot.select(editableMatcher()).enterText("nothingmatchesthis")
        settleQuery()
        robot.idle()

        robot.text("Kotlin coroutines explained").refutePresent()
        robot.text(fixture.str(R.string.search_no_results)).requireDisplayed()
        // The field keeps what was typed, so the user can see and fix the query.
        robot.text("nothingmatchesthis").requireDisplayed()
    }

    @Test
    fun `a read article drops the unread marker`() {
        runBlocking {
            val feedId = fixture.addFeed("Rust Weekly")
            fixture.addArticle(
                id = "a1",
                feedId = feedId,
                title = "Kotlin coroutines explained",
                html = "<p>Structured concurrency</p>",
                read = true,
            )
        }
        robot.show()

        robot.select(editableMatcher()).enterText("kotlin")
        settleQuery()
        robot.awaitAny(textMatcher("Kotlin coroutines explained"), timeoutMillis = 5_000)

        robot.text("Kotlin coroutines explained").requireDisplayed()
        robot.tag("unread-dot", useUnmergedTree = true).refutePresent()
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun promptIsTheFieldPlaceholderAndLeavesOnceAQueryIsTyped() {
        robot.show()
        robot.focusTheQueryField()

        val prompt = fixture.str(R.string.search_label)
        // Empty field: the prompt is the placeholder inside the field.
        robot.text(prompt).requireDisplayed()

        // The field owns the row's content width (200dp minus the FocusableRow
        // padding) instead of sharing it with a static label.
        val field = robot.select(editableMatcher()).boundsInRoot()
        assertTrue("query field was only ${field.width} wide", field.width > 140.dp)

        robot.select(editableMatcher()).enterText("kotlin")

        // Typing replaces the prompt; it is not a permanent prefix beside the value.
        robot.text(prompt).refutePresent()
        robot.text("kotlin").requireDisplayed()
    }
}
