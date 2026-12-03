package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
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
class FocusMemoryFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private val focusedNodes = androidx.compose.ui.test.SemanticsMatcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: androidx.compose.ui.test.SemanticsMatcher) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(focusedNodes.and(inside)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun selectionSurvivesLeavingAndReturningToAScreen() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Select row 3 (Folders) and open it.
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Without focus memory OK would run row 1 (Add feed → "URL: "); with it, Folders reopens.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)
        composeRule.onNode(hasText("Name: ", substring = true)).assertExists()
    }

    @Test
    fun foldersRestoreTheFocusedRowWithoutAFieldDetour() {
        runBlocking {
            database.clearAllTables()
            repository.addFolder("News")
            repository.addFolder("Tech")
        }
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Open Folders and leave it with row 2 focused and its Rename action available.
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 News"), timeoutMillis = 5_000)
        composeRule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocused(hasSetTextAction())
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(hasAnyDescendant(hasText("2 Tech")))

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Reopening restores row 2's ring and its Rename action without a Down through
        // the empty name field.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        awaitFocused(hasAnyDescendant(hasText("2 Tech")))
        composeRule.onNodeWithText("Rename").assertIsDisplayed()
    }

    @Test
    fun sourcePickerSelectionClampsWhenOptionsShrink() {
        runBlocking {
            repeat(3) { i ->
                repository.addFeed(
                    title = "Feed $i",
                    feedUrl = "https://f$i.example/feed.xml",
                    siteUrl = null,
                    description = null,
                    iconUrl = null,
                    folderId = null,
                )
            }
        }
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)

        // Open the source picker from the filter bar and select the last option.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("All feeds")),
        )
        repeat(3) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)

        // Shrink the option list while the picker is closed (selection 3 is now out of range).
        runBlocking {
            repository.activeFeeds().forEach { repository.deleteFeed(it.id) }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule
                .onAllNodes(androidx.compose.ui.test.hasText("No feeds yet", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Reopen: hand the filter bar focus (its autofocus only runs on first composition),
        // then the restored selection must clamp to a live option so OK works again.
        val filterBars = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("filter bar") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            }.and(
                androidx.compose.ui.test.hasAnyDescendant(
                    androidx.compose.ui.test.hasText("Source:", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, filterBars.fetchSemanticsNodes().size)
        filterBars[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Source:", substring = true),
            ),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("All feeds")),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }

    @Test
    fun sourcePickerSelectsTheFocusedOptionAndHidesHintBar() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("hint-bar").assertDoesNotExist()

        composeRule.onNodeWithText("All feeds").performClick()

        composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("RSS").assertIsDisplayed()
    }
}
