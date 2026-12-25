package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ThemeToggleTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Inject
    lateinit var settings: SettingsStore

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun themeLabel(): String {
        robot.await(textMatcher("Theme: ", substring = true), timeoutMillis = 5_000)
        val node = robot.text("Theme: ", substring = true).fetch()
        return node.config[SemanticsProperties.Text].first().text
    }

    @Test
    fun settingsWrapsFromTheLastRowToTheFirst() {
        // * from the timeline opens More; Settings is the last row in a fresh state.
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Settings", substring = true), timeoutMillis = 5_000)
        robot.idle()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh: ", substring = true), timeoutMillis = 5_000)

        // Ten rows: Down past the last (RSS, inert) wraps onto Theme, so OK cycles it
        // to Light; no wrap leaves OK on the inert version row.
        repeat(10) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme: Light"), timeoutMillis = 5_000)
        robot.text("1 Theme: Light").requireDisplayed()
    }

    @Test
    fun settingsRowFormatsRenderByteIdenticalToThePreResourceEnglish() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Settings", substring = true), timeoutMillis = 5_000)
        robot.idle()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh: ", substring = true), timeoutMillis = 5_000)

        // Fresh-store defaults; pins every settings format string against silent drift.
        robot.text("1 Theme: System").requireDisplayed()
        robot.text("2 Hint bar: Default").requireDisplayed()
        robot.text("3 Refresh: 60 min").requireDisplayed()
        robot.text("4 Wi-Fi only: Off").requireDisplayed()
        robot.text("5 Notifications: Off").requireDisplayed()
        robot.text("6 Images: On").requireDisplayed()
        robot.text("7 Keep articles: 500").requireDisplayed()
        robot.text("8 Cache: 0 MB · OK to clear").requireDisplayed()
        robot.text("9 Reader text size: Standard").requireDisplayed()
        robot.text("RSS v", substring = true).requirePresent()
        robot.text("10 RSS v", substring = true).refutePresent()
    }

    @Test
    fun themeSettingCyclesAndPersists() {
        // * from the timeline opens More; Settings is the last row in a fresh state.
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Settings", substring = true), timeoutMillis = 5_000)
        robot.idle()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // Theme is the first Settings row; OK cycles it.
        val before = themeLabel()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.waitUntil(timeoutMillis = 5_000) { themeLabel() != before }
        robot.text(themeLabel()).requireDisplayed()

        val stored = runBlocking { settings.themeMode.first() }
        assertEquals("1 Theme: ${stored.label}", themeLabel())
    }

    @Test
    fun readerTextSizeSettingCyclesAndPersists() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("Settings", substring = true), timeoutMillis = 5_000)
        robot.idle()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh: ", substring = true), timeoutMillis = 5_000)

        repeat(8) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("9 Reader text size: Large"), timeoutMillis = 5_000)
        assertEquals(ReaderTextSize.LARGE, runBlocking { settings.readerTextSize.first() })
    }
}
