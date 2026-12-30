package com.crowleysimon.rss.ui

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.crowleysimon.rss.MainActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Edge-to-edge defect (port of Clock `9f2b19c`): the hint bar's rounded background stopped at
 * the navigation-bar inset, so the screen background showed through the strip below it. The root
 * now leaves the bottom inset to the hint bar, whose background owns it, so its colour reaches
 * the bottom of the screen.
 *
 * Falsified by padding the root's bottom again (or dropping the bar's inset padding): the bottom
 * row then renders the screen background and the colour comparison fails.
 *
 * Harness (b) from the port brief: [RssRoot] is plain, but every screen that composes a hint bar
 * resolves a `hiltViewModel()` default and rss has no plain screen to push to, so the test renders
 * MainActivity's real root through the app's Hilt activity harness. Robolectric windows have no
 * system bars, so the 96 px navigation-bar inset is dispatched onto the decor view; the layout
 * check that the hint content stays above it proves the inset reached Compose before the pixel
 * sample relies on it. The assertion samples the real rendering, so it needs native graphics.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HintBarEdgeToEdgeTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun theHintBarBackgroundReachesTheBottomOfTheScreen() {
        val navBarPx = 96
        composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)

        composeRule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                composeRule.activity.window.decorView,
                WindowInsetsCompat.Builder()
                    .setInsets(
                        WindowInsetsCompat.Type.navigationBars(),
                        Insets.of(0, 0, 0, navBarPx),
                    )
                    .build(),
            )
        }
        composeRule.waitForIdle()

        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        val centre = pixels.width / 2
        val bottom = pixels[centre, pixels.height - 2]
        // Inset above the bottom edge: inside the hint bar whether or not the bar covers the
        // navigation-bar strip (its text sits above it either way), so this is the bar's own
        // colour.
        val insideTheHintBar = pixels[centre, pixels.height - navBarPx - 2]
        val screenBackground = pixels[pixels.width - 2, 2]

        // The injected inset has to reach Compose, otherwise the pixel samples below would agree
        // for the wrong reason. The hint content stays clear of the navigation bar in both the
        // broken and fixed layouts, so this holds before and after the port.
        val refresh = composeRule.onNodeWithText("Refresh").fetchSemanticsNode()
        assertTrue(
            "the injected navigation-bar inset must keep the hint content clear of the bottom",
            refresh.boundsInRoot.bottom <= pixels.height - navBarPx,
        )
        assertNotEquals(
            "the screen background must be visible somewhere other than the bar",
            screenBackground,
            insideTheHintBar,
        )
        assertEquals(
            "the hint bar's colour must extend down to the bottom of the screen",
            insideTheHintBar,
            bottom,
        )
    }
}
