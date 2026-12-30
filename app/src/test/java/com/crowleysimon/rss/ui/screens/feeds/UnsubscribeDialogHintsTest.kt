package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The hint bar must describe the control that owns focus while the unsubscribe dialog
 * is open; the screen hints behind the modal otherwise promise the wrong action.
 *
 * Uses the non-v2 compose rule for the reason documented in ConfirmDialogTest: only
 * that rule delivers synthetic key input to the dialog's own window under Robolectric.
 */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
class UnsubscribeDialogHintsTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(feedId: String) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        composeRule.setContent {
            RssTheme {
                FeedDetailScreen(
                    feedId = feedId,
                    controller = fixture.controller,
                    onClose = {},
                    onDeleted = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun dialogHidesHintBarAndBackDismissesTheModal() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        show(feedId)
        composeRule.waitUntilAtLeastOneExists(hasText("Alpha"), timeoutMillis = 5_000)

        // Normal FeedDetail omits obvious hints.
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha")),
            timeoutMillis = 5_000,
        )

        // ConfirmDialog owns its buttons; no hint bar renders behind the modal.
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        // Right moves focus to the dialog's confirm button.
        val dialogCancel = composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog()))
        dialogCancel.assertIsFocused()
        dialogCancel.performKeyInput { pressKey(Key.DirectionRight) }
        val dialogConfirm = composeRule.onNode(hasText("Unsubscribe") and hasAnyAncestor(isDialog()))
        dialogConfirm.assertIsFocused()

        // Back dismisses the dialog and keeps the screen intact with no hint bar.
        dialogConfirm.performKeyInput { pressKey(Key.Back) }
        composeRule.waitUntilDoesNotExist(
            hasText(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha")),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }
}
