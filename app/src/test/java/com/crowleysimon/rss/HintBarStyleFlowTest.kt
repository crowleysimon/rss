package com.crowleysimon.rss

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.robots.RssAppRobot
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
    val app = RssAppRobot()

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
        app.timeline.awaitHeader()
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)

        setStyle(HintBarStyle.OFF)
        app.composeRule.waitUntilDoesNotExist(hasText("Refresh"), timeoutMillis = 5_000)

        setStyle(HintBarStyle.DEFAULT)
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Refresh").assertExists()
    }

    @Test
    fun `off hides the hint bar`() {
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)

        setStyle(HintBarStyle.OFF)

        app.composeRule.waitUntilDoesNotExist(hasText("Refresh"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Refresh").assertDoesNotExist()
    }
}
