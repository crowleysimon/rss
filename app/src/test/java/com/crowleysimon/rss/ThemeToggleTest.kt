package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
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
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var settings: SettingsStore

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun themeLabel(): String {
        composeRule.waitUntilExactlyOneExists(hasText("Theme: ", substring = true), timeoutMillis = 5_000)
        val node = composeRule.onNodeWithText("Theme: ", substring = true).fetchSemanticsNode()
        return node.config[SemanticsProperties.Text].first().text
    }

    @Test
    fun settingsWrapsFromTheLastRowToTheFirst() {
        // * from the timeline opens More; Settings is the last row in a fresh state.
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Settings", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Refresh: ", substring = true), timeoutMillis = 5_000)

        // Ten rows: Down past the last (RSS, inert) wraps onto Theme, so OK cycles it
        // to Light; no wrap leaves OK on the inert version row.
        repeat(10) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme: Light"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 Theme: Light").assertIsDisplayed()
    }

    @Test
    fun settingsRowFormatsRenderByteIdenticalToThePreResourceEnglish() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Settings", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Refresh: ", substring = true), timeoutMillis = 5_000)

        // Fresh-store defaults; pins every settings format string against silent drift.
        composeRule.onNodeWithText("1 Theme: System").assertIsDisplayed()
        composeRule.onNodeWithText("2 Hint bar: Default").assertIsDisplayed()
        composeRule.onNodeWithText("3 Refresh: 60 min").assertIsDisplayed()
        composeRule.onNodeWithText("4 Wi-Fi only: Off").assertIsDisplayed()
        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()
        composeRule.onNodeWithText("6 Images: On").assertIsDisplayed()
        composeRule.onNodeWithText("7 Keep articles: 500").assertIsDisplayed()
        composeRule.onNodeWithText("8 Cache: 0 MB · OK to clear").assertIsDisplayed()
        composeRule.onNodeWithText("9 Reader text size: Standard").assertIsDisplayed()
        composeRule.onNodeWithText("RSS v", substring = true).assertExists()
        composeRule.onNodeWithText("10 RSS v", substring = true).assertDoesNotExist()
    }

    @Test
    fun themeSettingCyclesAndPersists() {
        // * from the timeline opens More; Settings is the last row in a fresh state.
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Settings", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // Theme is the first Settings row; OK cycles it.
        val before = themeLabel()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 5_000) { themeLabel() != before }
        composeRule.onNodeWithText(themeLabel()).assertIsDisplayed()

        val stored = runBlocking { settings.themeMode.first() }
        assertEquals("1 Theme: ${stored.label}", themeLabel())
    }

    @Test
    fun readerTextSizeSettingCyclesAndPersists() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("Settings", substring = true), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Refresh: ", substring = true), timeoutMillis = 5_000)

        repeat(8) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("9 Reader text size: Large"), timeoutMillis = 5_000)
        assertEquals(ReaderTextSize.LARGE, runBlocking { settings.readerTextSize.first() })
    }
}
