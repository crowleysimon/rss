package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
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
class FeedsSectionsFlowTest {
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
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        robot.text("UNFILED").requireDisplayed()

        // Digit 1 must hit the first *feed*; the section header above it is not selectable,
        // and the auto-jump keeps the highlight off headers.
        robot.root().keyEvents { pressKey(Key.One) }

        robot.awaitNone(textMatcher("NEWS"), timeoutMillis = 5_000)
        robot.text("Zebra Feed").requireDisplayed()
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
    fun focusMemoryKeepsTheSelectedFeedAcrossSections() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        awaitFocused(
            containing(textMatcher("NEWS")),
        )

        // Auto-selected entry 0 (Zebra, under NEWS); Down skips UNFILED to Alpha at index 3.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)

        // Return to Feeds: selection must still be Alpha (sections space), not clamped into
        // the feeds space onto Zebra.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        awaitFocused(
            containing(textMatcher("NEWS")),
        )
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("UNFILED"), timeoutMillis = 5_000)
        robot.text("Alpha Feed").requireDisplayed()
        robot.text("Zebra Feed").refutePresent()
    }
}
