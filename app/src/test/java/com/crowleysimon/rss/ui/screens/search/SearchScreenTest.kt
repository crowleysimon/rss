package com.crowleysimon.rss.ui.screens.search

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertTrue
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

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher(scheduler))

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show() {
        val viewModel = fixture.tracked(SearchViewModel(fixture.repository, fixture.clock))
        composeRule.setContent {
            RssTheme {
                SearchScreen(
                    controller = fixture.controller,
                    onOpenArticle = {},
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    /** Runs the pending debounce. Never advanceUntilIdle: `now` ticks forever. */
    private fun settleQuery() {
        scheduler.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    private fun focusTheQueryField() {
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitNoFieldFocus() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isEmpty()
        }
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
        show()
        focusTheQueryField()

        composeRule.onNodeWithText(fixture.str(R.string.title_search)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.search_label)).assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.search_hint_results)).assertIsDisplayed()
        composeRule.onNodeWithText("Open").assertDoesNotExist()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
        composeRule.onNodeWithText("Kotlin coroutines explained").assertDoesNotExist()
    }

    @Test
    fun downFromTheQueryFieldReachesTheEmptyResultsList() {
        // The results list is focusable even with no matches, so Down must hand
        // focus over; keeping it in the field leaves the IME owning the keypad.
        show()
        focusTheQueryField()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }

        awaitNoFieldFocus()
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun okFromTheQueryFieldHandsFocusToTheResultsList() {
        // Pressing OK in the field must drop the IME and hand focus to the results
        // list, so keypad shortcuts (* / #) work again without hunting for Down.
        show()
        focusTheQueryField()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        awaitNoFieldFocus()
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheQueryField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        show()
        focusTheQueryField()

        composeRule.pressDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")

        // A held digit sends a stream of KeyDowns with climbing repeatCounts
        // and must append exactly once. The platform's own typed-key handling
        // repeats, so this assertion fails while the field does not consume.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.holdDigitsInOrder()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("0123456789")
    }

    @Test
    fun `the hint bar hides once down leaves the query field`() {
        show()
        focusTheQueryField()

        composeRule.onNodeWithText(fixture.str(R.string.search_hint_results)).assertIsDisplayed()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitNoFieldFocus()

        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
        composeRule.onNodeWithText("Open").assertDoesNotExist()
        composeRule.onNodeWithText("Close").assertDoesNotExist()
    }

    @Test
    fun `a matching query shows the article with its feed and unread marker`() {
        runBlocking { seed() }
        show()

        composeRule.onNode(hasSetTextAction()).performTextInput("kotlin")
        settleQuery()
        composeRule.waitUntilAtLeastOneExists(
            hasText("Kotlin coroutines explained"),
            timeoutMillis = 5_000,
        )

        // The three things a result row tells a user: which feed, what it is
        // called, and that it is still unread.
        composeRule.onNodeWithText("Rust Weekly").assertIsDisplayed()
        composeRule.onNodeWithText("Kotlin coroutines explained").assertIsDisplayed()
        composeRule.onNodeWithTag("unread-dot", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(fixture.str(R.string.cd_unread))
    }

    @Test
    fun `shows how long ago a result was published`() {
        runBlocking { seed(publishedHoursAgo = 3) }
        show()

        composeRule.onNode(hasSetTextAction()).performTextInput("kotlin")
        settleQuery()
        composeRule.waitUntilAtLeastOneExists(
            hasText("Kotlin coroutines explained"),
            timeoutMillis = 5_000,
        )

        // The fixed clock and a seeded publish time make this "3h" on every run,
        // not "3h" only when the suite happens to run in a particular minute.
        composeRule.onNodeWithText(fixture.str(R.string.time_hours_short, 3)).assertIsDisplayed()
    }

    @Test
    fun `a query nothing matches leaves the list empty`() {
        runBlocking { seed() }
        show()

        composeRule.onNode(hasSetTextAction()).performTextInput("nothingmatchesthis")
        settleQuery()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Kotlin coroutines explained").assertDoesNotExist()
        composeRule.onNodeWithText(fixture.str(R.string.search_no_results)).assertIsDisplayed()
        // The field keeps what was typed, so the user can see and fix the query.
        composeRule.onNodeWithText("nothingmatchesthis").assertIsDisplayed()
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
        show()

        composeRule.onNode(hasSetTextAction()).performTextInput("kotlin")
        settleQuery()
        composeRule.waitUntilAtLeastOneExists(
            hasText("Kotlin coroutines explained"),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText("Kotlin coroutines explained").assertIsDisplayed()
        composeRule.onNodeWithTag("unread-dot", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w200dp-h320dp")
    fun promptIsTheFieldPlaceholderAndLeavesOnceAQueryIsTyped() {
        show()
        focusTheQueryField()

        val prompt = fixture.str(R.string.search_label)
        // Empty field: the prompt is the placeholder inside the field.
        composeRule.onNodeWithText(prompt).assertIsDisplayed()

        // The field owns the row's content width (200dp minus the FocusableRow
        // padding) instead of sharing it with a static label.
        val field = composeRule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        assertTrue("query field was only ${field.width} wide", field.width > 140.dp)

        composeRule.onNode(hasSetTextAction()).performTextInput("kotlin")

        // Typing replaces the prompt; it is not a permanent prefix beside the value.
        composeRule.onNodeWithText(prompt).assertDoesNotExist()
        composeRule.onNodeWithText("kotlin").assertIsDisplayed()
    }
}
