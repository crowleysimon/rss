package com.crowleysimon.rss.ui.screens.settings

import android.Manifest
import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import coil3.ImageLoader
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * SettingsScreen had no render test, so a row could lose its value, its number
 * or its OK verb and nothing would fail. The values come from the real
 * SettingsStore, so what is asserted is what a user would read back.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val fixture = ScreenFixture()

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun show(onClose: () -> Unit = {}) {
        // Grant the runtime permission up front so the Notifications row has a
        // value this test can pin, instead of depending on the environment.
        Shadows.shadowOf(fixture.context as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val viewModel = fixture.tracked(
            SettingsViewModel(
                settings = fixture.settings,
                repository = fixture.repository,
                imageLoader = ImageLoader.Builder(fixture.context).build(),
                scheduler = FakeRefreshScheduler(),
            ),
        )
        composeRule.setContent {
            RssTheme {
                SettingsScreen(onClose = onClose, viewModel = viewModel)
            }
        }
    }

    /**
     * The settings are a lazy list on a small keypad screen, so the lower rows
     * are only composed once scrolled to. Scrolling is what a user does, and
     * asserting "displayed" on an uncomposed row would pass for the wrong reason.
     */
    private fun assertRowVisible(label: String) {
        val matcher = hasText(label)
        composeRule.onNode(hasScrollAction()).performScrollToNode(matcher)
        composeRule.onNode(matcher).assertIsDisplayed()
    }

    @Test
    fun `lists every setting with its current value`() {
        show()

        composeRule.onNodeWithText(fixture.str(R.string.common_settings)).assertIsDisplayed()

        val expected = listOf(
            fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_system)),
            fixture.str(R.string.settings_hint_bar, fixture.str(R.string.settings_style_default)),
            fixture.str(R.string.settings_refresh, 60),
            fixture.str(R.string.settings_wifi_only, fixture.str(R.string.common_off)),
            fixture.str(R.string.settings_notifications, fixture.str(R.string.common_on)),
            fixture.str(R.string.settings_images, fixture.str(R.string.common_on)),
            fixture.str(R.string.settings_keep_articles, 500),
            fixture.str(R.string.settings_cache, 0),
            fixture.str(
                R.string.settings_reader_text_size,
                fixture.str(R.string.settings_reader_text_size_standard),
            ),
        )
        // A dropped or misnumbered row would shift every number after it, which
        // is exactly what a user navigating by number would feel.
        expected.forEachIndexed { index, label ->
            assertRowVisible(numberedLabel(index, label))
        }
    }

    @Test
    fun `the notifications row reflects the granted permission`() {
        show()

        // The row is the only place that combines the stored preference with the
        // runtime permission, so it must read On when both are true.
        composeRule.onNodeWithText(
            numberedLabel(4, fixture.str(R.string.settings_notifications, fixture.str(R.string.common_on))),
        ).assertIsDisplayed()
    }

    @Test
    fun `shows adjust hint on adjustable rows and hides hint bar on non-adjustable rows`() {
        show()

        // Row 0: Theme (adjustable)
        composeRule.onNodeWithTag("hint-bar").assertIsDisplayed()
        composeRule.onNodeWithText(fixture.str(R.string.hint_adjust)).assertIsDisplayed()

        // Row 4: Notifications (OK-only, non-adjustable)
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        // Row 5: Images (adjustable)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithText(fixture.str(R.string.hint_adjust)).assertIsDisplayed()

        // Row 7: Cache (OK-only, non-adjustable)
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        // Row 8: Reader text size (adjustable)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithText(fixture.str(R.string.hint_adjust)).assertIsDisplayed()
    }

    @Test
    fun `left and right adjust cycling and boolean settings`() {
        show()

        // Row 0: Theme starts at System; Left wraps to Dark, Right returns to System, Right moves to Light.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_dark)))),
            timeoutMillis = 5_000,
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_system)))),
            timeoutMillis = 5_000,
        )

        // Tapping the Adjust hint steps forward as well.
        composeRule.onNodeWithText(fixture.str(R.string.hint_adjust)).performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light)))),
            timeoutMillis = 5_000,
        )

        // Row 2: Refresh starts at 60 min; Left steps back to 30 min, Right returns to 60 min.
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(2, fixture.str(R.string.settings_refresh, 30))),
            timeoutMillis = 5_000,
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(2, fixture.str(R.string.settings_refresh, 60))),
            timeoutMillis = 5_000,
        )

        // Row 3: Wi-Fi only toggles on Right and Left.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(3, fixture.str(R.string.settings_wifi_only, fixture.str(R.string.common_on)))),
            timeoutMillis = 5_000,
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(3, fixture.str(R.string.settings_wifi_only, fixture.str(R.string.common_off)))),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun `changing the theme updates the row in front of the user`() {
        show()
        val systemTheme = numberedLabel(
            0,
            fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_system)),
        )
        composeRule.onNodeWithText(systemTheme).assertIsDisplayed()

        composeRule.onNodeWithText(systemTheme).performClick()
        composeRule.waitUntilAtLeastOneExists(
            hasText(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light)))),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(
            numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light))),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(systemTheme).assertDoesNotExist()
    }

    @Test
    fun `changing the hint bar style updates its row`() {
        show()

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilAtLeastOneExists(
            hasText(
                numberedLabel(
                    1,
                    fixture.str(R.string.settings_hint_bar, fixture.str(R.string.settings_style_compact)),
                ),
            ),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithText(
            numberedLabel(1, fixture.str(R.string.settings_hint_bar, fixture.str(R.string.settings_style_compact))),
        ).assertIsDisplayed()
    }

    @Test
    fun `the version row is the last one and has no hint bar`() {
        show()

        repeat(9) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithText("RSS v", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()
    }
}
