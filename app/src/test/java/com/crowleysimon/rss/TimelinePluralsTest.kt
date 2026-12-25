package com.crowleysimon.rss

import android.view.KeyEvent
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class TimelinePluralsTest {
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
            addBrokenFeed("Broken A", "https://broken-a.example/feed.xml")
            addBrokenFeed("Broken B", "https://broken-b.example/feed.xml")
        }
    }

    private suspend fun addBrokenFeed(title: String, url: String) {
        val feedId = repository.addFeed(
            title = title,
            feedUrl = url,
            siteUrl = null,
            description = null,
            iconUrl = null,
            folderId = null,
        )
        repository.upsertFeed(
            repository.getFeed(feedId)!!.copy(lastResult = "error", errorMessage = "HTTP 500"),
        )
    }

    @Test
    fun pluralFailingBannerShowsTheOtherQuantity() {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher("failing", substring = true))
                .fetch().isNotEmpty()
        }
        val texts = robot.all(textMatcher("failing", substring = true))
            .fetch()
            .map { n ->
                n.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                    .joinToString { it.text }
            }
        assertEquals(listOf("2 feeds failing"), texts)
    }

    @Test
    fun refreshSummaryFormatsFromResources() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_CALL) }
        robot.await(textMatcher("0 new · 0 failed"), timeoutMillis = 5_000)
        robot.text("0 new · 0 failed").requireDisplayed()
    }

    @Test
    fun formattedStringResourcesSubstituteTheirArguments() {
        // Guards the extraction: the count plural and filter "State: %1$s".
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(textMatcher("unread", substring = true))
                .fetch().isNotEmpty()
        }
        val headerTexts = robot.all(textMatcher("unread", substring = true))
            .fetch()
            .map { n ->
                n.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                    .joinToString { it.text }
            }
        headerTexts.forEach { text ->
            assertFalse("subtitle not formatted: $text", text.startsWith("%"))
        }
        robot.text("State: ", substring = true).requirePresent()
    }
}
