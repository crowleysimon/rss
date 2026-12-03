package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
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
class FeedsSectionsFlowTest {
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
        runBlocking {
            database.clearAllTables()
            val folderId = repository.addFolder("News")
            repository.addFeed(
                title = "Zebra Feed",
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
            repository.addFeed(
                title = "Alpha Feed",
                feedUrl = "https://alpha.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }
    }

    @Test
    fun feedsRenderAsFolderSectionsAndDigitOpensAFeed() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("UNFILED").assertIsDisplayed()

        // Digit 1 must hit the first *feed*; the section header above it is not selectable,
        // and the auto-jump keeps the highlight off headers.
        composeRule.onRoot().performKeyInput { pressKey(Key.One) }

        composeRule.waitUntilDoesNotExist(hasText("NEWS"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Zebra Feed").assertIsDisplayed()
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
    fun focusMemoryKeepsTheSelectedFeedAcrossSections() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("NEWS")),
        )

        // Auto-selected entry 0 (Zebra, under NEWS); Down skips UNFILED to Alpha at index 3.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)

        // Return to Feeds: selection must still be Alpha (sections space), not clamped into
        // the feeds space onto Zebra.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("NEWS"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("NEWS")),
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("UNFILED"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Alpha Feed").assertIsDisplayed()
        composeRule.onNodeWithText("Zebra Feed").assertDoesNotExist()
    }
}
