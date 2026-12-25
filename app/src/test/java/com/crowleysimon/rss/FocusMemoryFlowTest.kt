package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    @Test
    fun selectionSurvivesLeavingAndReturningToAScreen() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)

        // Select row 3 (Folders) and open it.
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)

        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)

        // Without focus memory OK would run row 1 (Add feed → "URL: "); with it, Folders reopens.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)
        robot.select(textMatcher("Name: ", substring = true)).requirePresent()
    }

    @Test
    fun foldersRestoreTheFocusedRowWithoutAFieldDetour() {
        runBlocking {
            database.clearAllTables()
            repository.addFolder("News")
            repository.addFolder("Tech")
        }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)

        // Open Folders and leave it with row 2 focused and its Rename action available.
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("1 News"), timeoutMillis = 5_000)
        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher("2 Tech")))

        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)

        // Reopening restores row 2's ring and its Rename action without a Down through
        // the empty name field.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("2 Tech")))
        robot.text("Rename").requireDisplayed()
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
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        // Open the source picker from the filter bar and select the last option.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        awaitFocused(
            containing(textMatcher("All feeds")),
        )
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        // Shrink the option list while the picker is closed (selection 3 is now out of range).
        runBlocking {
            repository.activeFeeds().forEach { repository.deleteFeed(it.id) }
        }
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher("No feeds yet", substring = true))
                .fetch().isNotEmpty()
        }

        // Reopen: hand the filter bar focus (its autofocus only runs on first composition),
        // then the restored selection must clamp to a live option so OK works again.
        val filterBars = robot.all(
            matcher("filter bar") { n ->
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            }.and(
                containing(
                    textMatcher("Source:", substring = true),
                ),
            ),
            useUnmergedTree = true,
        )
        assertEquals(1, filterBars.fetch().size)
        filterBars[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(
            containing(
                textMatcher("Source:", substring = true),
            ),
        )
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        awaitFocused(
            containing(textMatcher("All feeds")),
        )
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("Source"), timeoutMillis = 5_000)
        robot.text("RSS").requireDisplayed()
    }

    @Test
    fun sourcePickerSelectsTheFocusedOptionAndHidesHintBar() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()

        robot.text("All feeds").click()

        robot.awaitNone(textMatcher("Source"), timeoutMillis = 5_000)
        robot.text("RSS").requireDisplayed()
    }

    @Test
    fun timelineRestoresListFocusAfterBack() {
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = "https://example.com",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-1",
                    feedId = feedId,
                    guid = "guid-1",
                    title = FIRST_TITLE,
                    author = "Test Author",
                    link = null,
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body text</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-2",
                    feedId = feedId,
                    guid = "guid-2",
                    title = SECOND_TITLE,
                    author = "Test Author",
                    link = null,
                    publishedAt = 900L,
                    feedHtml = "<p>Body text</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 900L,
                    updatedAt = 900L,
                ),
            )
        }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.await(textMatcher(FIRST_TITLE), timeoutMillis = 5_000)

        // Enter the list and open the first article.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.await(textMatcher(FIRST_TITLE), timeoutMillis = 5_000)

        // Back to the timeline.
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)

        // The filter must not have cycled to All, and the remaining article row must own focus.
        robot.text("State: Unread", substring = true).requireDisplayed()
        awaitFocused(containing(textMatcher(SECOND_TITLE)))

        // OK on the focused row reopens an article instead of cycling the filter.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("RSS"), timeoutMillis = 5_000)
    }

    private companion object {
        const val FIRST_TITLE = "Instrumented article one"
        const val SECOND_TITLE = "Instrumented article two"
    }
}
