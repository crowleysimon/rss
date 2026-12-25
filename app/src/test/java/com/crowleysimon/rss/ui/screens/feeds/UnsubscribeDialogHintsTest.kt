package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import com.crowleysimon.rss.testing.robots.*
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

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = unsubscribeDialogRobot(fixture)


    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun dialogHidesHintBarAndBackDismissesTheModal() {
        val feedId = runBlocking { fixture.addFeed("Alpha") }
        robot.show(feedId)
        robot.awaitAny(textMatcher("Alpha"), timeoutMillis = 5_000)

        // Normal FeedDetail omits obvious hints.
        robot.tag("hint-bar").refutePresent()

        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitAny(textMatcher(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha")), timeoutMillis = 5_000)

        // ConfirmDialog owns its buttons; no hint bar renders behind the modal.
        robot.tag("hint-bar").refutePresent()

        // Right moves focus to the dialog's confirm button.
        val dialogCancel = robot.select(textMatcher("Cancel") and insideDialog())
        dialogCancel.requireFocused()
        dialogCancel.keyEvents { pressKey(Key.DirectionRight) }
        val dialogConfirm = robot.select(textMatcher("Unsubscribe") and insideDialog())
        dialogConfirm.requireFocused()

        // Back dismisses the dialog and keeps the screen intact with no hint bar.
        dialogConfirm.keyEvents { pressKey(Key.Back) }
        robot.awaitNone(textMatcher(fixture.str(R.string.feeddetail_unsubscribe_title, "Alpha")), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()
    }
}
