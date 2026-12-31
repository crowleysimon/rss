package com.crowleysimon.rss

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class NumberShortcutsFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun numberKeyRunsTheNumberedRow() {
        app.timeline.awaitHeader()
        app.timeline.openMore()

        app.pressDigit(2)

        app.composeRule.waitUntilDoesNotExist(hasText("1 Add feed"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Feeds").assertIsDisplayed()
    }
}
