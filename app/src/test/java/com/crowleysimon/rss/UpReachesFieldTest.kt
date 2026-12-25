package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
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
class UpReachesFieldTest {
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

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
            it.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    /** The list box: focusable, no own text, not clickable, containing [label]. */
    private fun listBoxContaining(label: String) =
        matcher("focusable list") { n ->
            n.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) &&
                !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) &&
                !n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }.and(
            containing(
                textMatcher(label, substring = true),
            ),
        )

    @Test
    fun searchUpFromTheFirstResultReachesTheQueryField() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)

        robot.select(editableMatcher())
            .performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).enterText("Rain")

        robot.await(textMatcher("Raincheck Article"), timeoutMillis = 5_000)

        // Field Down enters the results list (family text-entry recipe).
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(listBoxContaining("Raincheck Article"))

        // Up from the first result must hand focus back to the query field, not wrap.
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).requireDisplayed()
    }

    @Test
    fun foldersUpFromTheFirstRowReachesTheNameField() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        awaitFocused(
            containing(
                textMatcher("Add feed", substring = true),
            ),
        )
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: "), timeoutMillis = 5_000)
        robot.await(textMatcher("News", substring = true), timeoutMillis = 5_000)

        val lists = robot.all(listBoxContaining("News"))
        assertEquals(1, lists.fetch().size)
        lists[0].performAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        awaitFocused(listBoxContaining("News"))

        // Up from the first folder must hand focus to the name field, not wrap.
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        awaitFocused(editableMatcher())
    }
}
