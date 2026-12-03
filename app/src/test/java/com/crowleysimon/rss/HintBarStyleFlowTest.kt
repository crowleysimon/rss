package com.crowleysimon.rss

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.SettingsStore
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class HintBarStyleFlowTest {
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

    private fun setStyle(style: HintBarStyle) {
        runBlocking { settings.setHintBarStyle(style) }
    }

    @Test
    fun `the default style shows the hint bar`() {
        // The store default is DEFAULT, so the bar is shown before any write.
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)

        // Set a NON-default style first. The old test set DEFAULT, which is already the
        // store's default, so the bar was there before the write and the assertion proved
        // nothing. OFF is the observable non-default (COMPACT differs only in metrics the
        // JVM cannot read), and DEFAULT then has to bring the bar back.
        setStyle(HintBarStyle.OFF)
        composeRule.waitUntilDoesNotExist(hasText("Refresh"), timeoutMillis = 5_000)

        setStyle(HintBarStyle.DEFAULT)
        composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Refresh").assertExists()
    }

    @Test
    fun `off hides the hint bar`() {
        // The bar is shown under the store default before the write, so the negative below
        // is a real disappearance and not a screen that never composed.
        composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)

        setStyle(HintBarStyle.OFF)

        // Wait on a node query for the bar to leave the tree: a node query idles the
        // compose clock and the main looper, so it waits for the style to reach the UI.
        // The old `runBlocking { settings.hintBarStyle.first { ... } }` only proved the
        // store had changed and pumped nothing, so the assertion could race the
        // recomposition.
        composeRule.waitUntilDoesNotExist(hasText("Refresh"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Refresh").assertDoesNotExist()
    }
}
