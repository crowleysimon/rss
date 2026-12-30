package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()

    private val focusedNodes = SemanticsMatcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(
        feedId: String,
        onClose: () -> Unit = {},
        onDeleted: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        composeRule.setContent {
            RssTheme {
                FeedDetailScreen(
                    feedId = feedId,
                    controller = fixture.controller,
                    onClose = onClose,
                    onDeleted = onDeleted,
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun `names the feed in the header and lists its five rows`() {
        val feedId = runBlocking { fixture.addFeed("Alpha", feedUrl = "https://alpha.example/feed.xml") }
        show(feedId)

        // The header is the only thing telling the user which feed they are
        // about to unsubscribe from.
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Alpha").assertIsDisplayed()
        // The feed URL is the header subtitle, which ScreenHeader prefixes with
        // two spaces, hence the substring match.
        composeRule.onNodeWithText("https://alpha.example/feed.xml", substring = true)
            .assertIsDisplayed()

        // The five rows in order, numbered for the d-pad.
        composeRule.onNodeWithText(
            numberedLabel(0, fixture.str(R.string.feeddetail_folder, fixture.str(R.string.feeddetail_none))),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(1, fixture.str(R.string.feeddetail_name, "Alpha")))
            .assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(2, fixture.str(R.string.feeddetail_refresh_now)))
            .assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(3, fixture.str(R.string.common_mark_all_read)))
            .assertIsDisplayed()
        composeRule.onNodeWithText(numberedLabel(4, fixture.str(R.string.feeddetail_unsubscribe)))
            .assertIsDisplayed()
    }

    @Test
    fun `a feed inside a folder names that folder`() {
        val feedId = runBlocking {
            val news = fixture.addFolder("News")
            fixture.addFeed("Alpha", folderId = news)
        }
        show(feedId)

        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(numberedLabel(0, fixture.str(R.string.feeddetail_folder, "News")))
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            numberedLabel(0, fixture.str(R.string.feeddetail_folder, fixture.str(R.string.feeddetail_none))),
        ).assertDoesNotExist()
    }

    @Test
    fun `a failing feed explains why before the user refreshes`() {
        val feedId = runBlocking {
            fixture.addFeed("Broken Feed", errorMessage = "HTTP 500")
        }
        show(feedId)

        composeRule.waitUntilAtLeastOneExists(hasText("HTTP 500"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("HTTP 500").assertIsDisplayed()
    }

    @Test
    fun `a healthy feed shows no error line`() {
        val feedId = runBlocking { fixture.addFeed("Healthy Feed") }
        show(feedId)

        composeRule.waitUntilAtLeastOneExists(hasText("Healthy Feed"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("HTTP 500").assertDoesNotExist()
    }

    @Test
    fun digitKeysTypeTheirLiteralCharactersIntoTheRenameField() {
        // The mapping is pinned through the real field rather than a direct
        // call to `literalDigit`: the proof runner reverts the production
        // change and recompiles the tests, so a test naming the new function
        // would fail to build before it could fail as a test.
        val feedId = runBlocking { fixture.addFeed("ab") }
        show(feedId)
        composeRule.waitUntilAtLeastOneExists(hasText("ab"), timeoutMillis = 5_000)

        // Row 2 is Name; OK opens its inline editor seeded with the title.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText(
            numberedLabel(1, fixture.str(R.string.folders_name_label)),
        ).assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextClearance()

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
    fun imeDoneSavesTheRenameAndDoesNotRunUnsubscribe() {
        val feedId = runBlocking { fixture.addFeed("Old Title") }
        var deleted = false
        show(feedId, onDeleted = { deleted = true })
        composeRule.waitUntilAtLeastOneExists(hasText("Old Title"), timeoutMillis = 5_000)

        // Name is row 2; OK opens the inline editor seeded with the title.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(hasSetTextAction())).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextClearance()

        // 0018: the T9 IME remaps keypad digits, and '5' must not run row 5.
        // The digits go in through the hardware path, the letters around them
        // through the field, so the saved title is exactly '9to5 Mac'. Pin the
        // cursor to the end after each hardware append, which updates the text
        // without moving the field's selection.
        composeRule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Nine) }
        composeRule.onNode(hasSetTextAction()).performTextInputSelection(TextRange(1))
        composeRule.onNode(hasSetTextAction()).performTextInput("to")
        composeRule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Five) }
        composeRule.onNode(hasSetTextAction()).performTextInputSelection(TextRange(4))
        composeRule.onNode(hasSetTextAction()).performTextInput(" Mac")
        composeRule.onNode(hasSetTextAction()).assertTextEquals("9to5 Mac")

        // Hardware OK reaches the field as its IME Done action; it must save
        // the draft rather than falling through to the screen's row action.
        composeRule.onNode(hasSetTextAction()).performImeAction()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { fixture.repository.getFeed(feedId)?.title } == "9to5 Mac"
        }
        assertEquals("9to5 Mac", runBlocking { fixture.repository.getFeed(feedId)?.title })
        assertFalse("row 5 Unsubscribe must not run", deleted)
        // The dialog copy, not the title, proves row 5 never opened its confirm;
        // during typing the feed still had its old title.
        composeRule.onNodeWithText(fixture.str(R.string.feeddetail_unsubscribe_message))
            .assertDoesNotExist()
        val renamedRow = numberedLabel(1, fixture.str(R.string.feeddetail_name, "9to5 Mac"))
        composeRule.waitUntilAtLeastOneExists(hasText(renamedRow), timeoutMillis = 5_000)
        composeRule.onNodeWithText(renamedRow).assertIsDisplayed()
    }

    @Test
    fun `hides the hint bar in normal mode and shows save while renaming`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        show(feedId)

        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText(fixture.str(R.string.common_save)).assertIsDisplayed()
    }

    @Test
    fun `mark all read reports back that it worked`() {
        val feedId = runBlocking {
            val id = fixture.addFeed("Alpha")
            fixture.addArticle(id = "a1", feedId = id)
            id
        }
        show(feedId)
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)

        // Row 4 is Mark all read. A user reaches it with Down three times from
        // the folder row, then OK. Nothing else on the screen reports the
        // outcome, so if the status line went away the user would get no
        // confirmation their articles were marked read.
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilAtLeastOneExists(
            hasText("All articles marked read"),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText("All articles marked read").assertIsDisplayed()
    }

    @Test
    fun `unsubscribing asks for confirmation first`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        show(feedId)
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)

        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // Losing a subscription is destructive, so the dialog must name the feed
        // and say what happens to its articles before anything is deleted.
        composeRule.onNodeWithText(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha"))
            .assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.feeddetail_unsubscribe_message))
            .assertIsDisplayed()
    }

    @Test
    fun `a deleted feed is not on screen`() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        show(feedId)
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)
        runBlocking { fixture.repository.deleteFeed(feedId) }
        composeRule.waitForIdle()

        // Without the row the screen falls back to the generic header rather
        // than showing a feed the user no longer has.
        composeRule.onNodeWithText(fixture.str(R.string.feeddetail_header_fallback)).assertIsDisplayed()
        composeRule.onNodeWithText("Alpha").assertDoesNotExist()
    }
}
