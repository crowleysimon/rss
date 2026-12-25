package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.robolectric.Shadows
import com.crowleysimon.rss.data.ArticleEntity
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
class OkLabelFlowTest {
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
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = "article-1",
                    feedId = feedId,
                    guid = "guid-1",
                    title = "Readable article",
                    author = null,
                    link = "https://example.com/a",
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body</p> <a href=\"https://example.com/x\">x</a>",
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

    @Test
    fun feedDetailHidesHintBarInNormalMode() {
        openFeedDetail()
        robot.tag("hint-bar").refutePresent()

        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        robot.text("5 Unsubscribe").requireDisplayed()
        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun settingsHidesHintBarOnNonAdjustableRows() {
        openSettings()
        robot.text("Adjust").requireDisplayed()

        repeat(4) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }

        robot.text("5 Notifications: Off").requireDisplayed()
        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun moreHidesHintBar() {
        openMore()
        robot.text("1 Add feed").requireDisplayed()
        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun articleActionsRendersLabelsAndHidesHintBar() {
        openArticleActions()
        robot.text("1 Star").requireDisplayed()
        robot.tag("hint-bar").refutePresent()
        // Render pins for extracted action labels (byte-parity with the pre-resource English).
        robot.text("3 Open in browser").requireDisplayed()
        robot.text("4 Mark unread").requireDisplayed()
    }

    @Test
    fun linksOkOpensTheFocusedLinkAndHidesHintBar() {
        openArticleActions()
        // star 1, share 2, browser 3, mark unread 4, offline 5, links 6.
        repeat(5) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Actions"), timeoutMillis = 5_000)
        robot.await(textMatcher("Links"), timeoutMillis = 5_000)
        robot.tag("hint-bar").refutePresent()

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var started: Intent? = null
        robot.waitUntil(timeoutMillis = 5_000) {
            (shadow.nextStartedActivity?.also { started = it }) != null
        }
        assertEquals(Intent.ACTION_VIEW, started!!.action)
    }

    private fun openMore() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openFeedDetail() {
        openMore()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Test Feed", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
    }

    private fun openSettings() {
        openMore()
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Refresh: ", substring = true), timeoutMillis = 5_000)
    }

    private fun openArticleActions() {
        robot.await(textMatcher("Readable article"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        // The reader is open when its neighbour hints appear; "Actions" alone is ambiguous
        // with the reader's own OK hint.
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("Previous"), timeoutMillis = 5_000)
    }
}
