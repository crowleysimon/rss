package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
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
class UpReachesFieldTest {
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
            val feedId = repository.addFeed(
                title = "Rainfeed",
                feedUrl = "https://rain.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.addFolder("News")
            repository.upsertArticle(
                ArticleEntity(
                    id = "rain-1",
                    feedId = feedId,
                    guid = "rain-1",
                    title = "Raincheck Article",
                    author = null,
                    link = "https://rain.example/a",
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
        }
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

    /** The list box: focusable, no own text, not clickable, containing [label]. */
    private fun listBoxContaining(label: String) =
        androidx.compose.ui.test.SemanticsMatcher("focusable list") { n ->
            n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }.and(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText(label, substring = true),
            ),
        )

    @Test
    fun searchUpFromTheFirstResultReachesTheQueryField() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_POUND) }
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)

        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())
        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Rain")

        composeRule.waitUntilExactlyOneExists(hasText("Raincheck Article"), timeoutMillis = 5_000)

        // Field Down enters the results list (family text-entry recipe).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFocused(listBoxContaining("Raincheck Article"))

        // Up from the first result must hand focus back to the query field, not wrap.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())
        composeRule.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun foldersUpFromTheFirstRowReachesTheNameField() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        awaitFocused(
            androidx.compose.ui.test.hasAnyDescendant(
                androidx.compose.ui.test.hasText("Add feed", substring = true),
            ),
        )
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: "), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("News", substring = true), timeoutMillis = 5_000)

        val lists = composeRule.onAllNodes(listBoxContaining("News"))
        assertEquals(1, lists.fetchSemanticsNodes().size)
        lists[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(listBoxContaining("News"))

        // Up from the first folder must hand focus to the name field, not wrap.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        awaitFocused(androidx.compose.ui.test.hasSetTextAction())
    }
}
