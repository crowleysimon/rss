package com.crowleysimon.rss.ui.screens.settings

import android.Manifest
import android.app.Application
import androidx.compose.ui.input.key.Key
import coil3.ImageLoader
import com.crowleysimon.rss.R
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import org.junit.After
import com.crowleysimon.rss.testing.robots.*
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

    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = settingsScreenRobot(fixture)


    @After
    fun tearDown() {
        fixture.close()
    }



    /**
     * The settings are a lazy list on a small keypad screen, so the lower rows
     * are only composed once scrolled to. Scrolling is what a user does, and
     * asserting "displayed" on an uncomposed row would pass for the wrong reason.
     */
    private fun assertRowVisible(label: String) {
        val matcher = textMatcher(label)
        robot.select(scrollableMatcher()).scrollTo(matcher)
        robot.select(matcher).requireDisplayed()
    }

    @Test
    fun `lists every setting with its current value`() {
        robot.show()

        robot.text(fixture.str(R.string.common_settings)).requireDisplayed()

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
        robot.show()

        // The row is the only place that combines the stored preference with the
        // runtime permission, so it must read On when both are true.
        robot.text(
            numberedLabel(4, fixture.str(R.string.settings_notifications, fixture.str(R.string.common_on))),
        ).requireDisplayed()
    }

    @Test
    fun `shows adjust hint on adjustable rows and hides hint bar on non-adjustable rows`() {
        robot.show()

        // Row 0: Theme (adjustable)
        robot.tag("hint-bar").requireDisplayed()
        robot.text(fixture.str(R.string.hint_adjust)).requireDisplayed()

        // Row 4: Notifications (OK-only, non-adjustable)
        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.tag("hint-bar").refutePresent()

        // Row 5: Images (adjustable)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.text(fixture.str(R.string.hint_adjust)).requireDisplayed()

        // Row 7: Cache (OK-only, non-adjustable)
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.tag("hint-bar").refutePresent()

        // Row 8: Reader text size (adjustable)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.text(fixture.str(R.string.hint_adjust)).requireDisplayed()
    }

    @Test
    fun `left and right adjust cycling and boolean settings`() {
        robot.show()

        // Row 0: Theme starts at System; Left wraps to Dark, Right returns to System, Right moves to Light.
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_dark)))), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_system)))), timeoutMillis = 5_000)

        // Tapping the Adjust hint steps forward as well.
        robot.text(fixture.str(R.string.hint_adjust)).click()
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light)))), timeoutMillis = 5_000)

        // Row 2: Refresh starts at 60 min; Left steps back to 30 min, Right returns to 60 min.
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.awaitAny(textMatcher(numberedLabel(2, fixture.str(R.string.settings_refresh, 30))), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.awaitAny(textMatcher(numberedLabel(2, fixture.str(R.string.settings_refresh, 60))), timeoutMillis = 5_000)

        // Row 3: Wi-Fi only toggles on Right and Left.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.awaitAny(textMatcher(numberedLabel(3, fixture.str(R.string.settings_wifi_only, fixture.str(R.string.common_on)))), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.awaitAny(textMatcher(numberedLabel(3, fixture.str(R.string.settings_wifi_only, fixture.str(R.string.common_off)))), timeoutMillis = 5_000)
    }

    @Test
    fun `changing the theme updates the row in front of the user`() {
        robot.show()
        val systemTheme = numberedLabel(
            0,
            fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_system)),
        )
        robot.text(systemTheme).requireDisplayed()

        robot.text(systemTheme).click()
        robot.awaitAny(textMatcher(numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light)))), timeoutMillis = 5_000)

        robot.text(
            numberedLabel(0, fixture.str(R.string.settings_theme, fixture.str(R.string.settings_theme_light))),
        ).requireDisplayed()
        robot.text(systemTheme).refutePresent()
    }

    @Test
    fun `changing the hint bar style updates its row`() {
        robot.show()

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitAny(textMatcher(
                numberedLabel(
                    1,
                    fixture.str(R.string.settings_hint_bar, fixture.str(R.string.settings_style_compact)),
                ),
            ), timeoutMillis = 5_000)

        robot.text(
            numberedLabel(1, fixture.str(R.string.settings_hint_bar, fixture.str(R.string.settings_style_compact))),
        ).requireDisplayed()
    }

    @Test
    fun `the version row is the last one and has no hint bar`() {
        robot.show()

        repeat(9) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("RSS v", substring = true).requireDisplayed()
        robot.tag("hint-bar").refutePresent()
    }
}
