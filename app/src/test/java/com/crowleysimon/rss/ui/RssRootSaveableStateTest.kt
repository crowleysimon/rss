package com.crowleysimon.rss.ui

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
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
class RssRootSaveableStateTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun poppedTransientScreenEvictsSaveableStateOnRevisit() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        // Open More and move its rememberSaveable selection from row 1 (Add feed) to row 2 (Feeds).
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }

        // Pop More back to Timeline and wait for the exit transition to dispose it.
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("1 Add feed"), timeoutMillis = 5_000)

        // Re-open More: its saved selection was evicted on pop, so OK opens row 1 (Add feed)
        // rather than row 2 (Feeds).
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("URL: ", substring = true), timeoutMillis = 5_000)
        robot.select(textMatcher("URL: ", substring = true)).requireDisplayed()
    }

    @Test
    fun poppedAddFeedResetsViewModelQueryOnRevisit() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        // Open More -> Add feed and type a draft query.
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(editableMatcher(), timeoutMillis = 5_000)

        robot.select(editableMatcher()).enterText("stale query")
        robot.await(textMatcher("stale query"), timeoutMillis = 5_000)

        // Pop Add feed back to More and wait for the exit transition to dispose it.
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.awaitNone(editableMatcher(), timeoutMillis = 5_000)

        // Re-open Add feed: its ViewModel was reset on pop, so the query field starts empty.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(editableMatcher(), timeoutMillis = 5_000)
        robot.select(editableMatcher()).requireSelector(
            RobotSelector.expectValue(SemanticsProperties.EditableText, AnnotatedString("")),
        )
        robot.select(textMatcher("URL: ", substring = true)).requireDisplayed()
        robot.select(textMatcher("stale query")).refutePresent()
    }
}
