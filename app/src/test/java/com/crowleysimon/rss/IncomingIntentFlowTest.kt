package com.crowleysimon.rss

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.net.toUri
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.ByteArrayInputStream
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class IncomingIntentFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    @Suppress("DEPRECATION")
    val composeRule = AndroidComposeTestRule(
        activityRule = ActivityScenarioRule<MainActivity>(
            Intent(Intent.ACTION_VIEW, "feed://share.example/cold.xml".toUri()),
        ),
        activityProvider = { rule ->
            var activity: MainActivity? = null
            rule.scenario.onActivity { activity = it }
            requireNotNull(activity)
        },
    )

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
    }

    @Test
    fun coldLaunchFeedSchemeNormalizesToHttpsAndPreviewsWithoutSubscribing() {
        assertFeedPreview("https://share.example/cold.xml")
        assertNoFeedsSubscribed()
    }

    @Test
    fun warmFeedViewIntentsUpdateFeedPreview() {
        deliverIntent(Intent(Intent.ACTION_VIEW, "feed:https://share.example/warm.xml".toUri()))
        assertFeedPreview("https://share.example/warm.xml")

        deliverIntent(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType("https://share.example/atom.xml".toUri(), "application/atom+xml"),
        )
        assertFeedPreview("https://share.example/atom.xml")
        assertNoFeedsSubscribed()
    }

    @Test
    fun warmCleartextFeedIntentShowsHttpsErrorWithoutSubscribing() {
        deliverIntent(Intent(Intent.ACTION_VIEW, "feed:http://example.com/feed.xml".toUri()))

        composeRule.waitUntilExactlyOneExists(
            hasText("Share one HTTPS feed URL to add it."),
            timeoutMillis = 5_000,
        )
        assertNoFeedsSubscribed()
    }

    @Test
    fun warmOpmlContentUriImportsFeedsAndShowsSummary() {
        val uri = "content://com.crowleysimon.files.fileprovider/external_files/Download/subscriptions.opml".toUri()
        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="Example Feed" xmlUrl="https://example.com/rss.xml" />
                <outline text="Tech">
                  <outline text="Tech Blog" xmlUrl="https://tech.example/feed.xml" />
                </outline>
              </body>
            </opml>
        """.trimIndent()
        shadowOf(composeRule.activity.contentResolver)
            .registerInputStream(uri, ByteArrayInputStream(opml.toByteArray()))

        deliverIntent(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/octet-stream"),
        )

        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(
            hasText("2 imported, 0 skipped"),
            timeoutMillis = 5_000,
        )
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(2, feeds.size)
        assertTrue(feeds.any { it.feedUrl == "https://example.com/rss.xml" })
        assertTrue(feeds.any { it.feedUrl == "https://tech.example/feed.xml" })
    }

    @Test
    fun warmOpmlFileUriImportsFeedsAndShowsSummary() {
        val file = File(composeRule.activity.cacheDir, "subscriptions.opml")
        file.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="File Feed" xmlUrl="https://file.example/feed.xml" />
              </body>
            </opml>
            """.trimIndent(),
        )

        deliverIntent(Intent(Intent.ACTION_VIEW, file.toUri()))

        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(
            hasText("1 imported, 0 skipped"),
            timeoutMillis = 5_000,
        )
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("https://file.example/feed.xml", feeds.single().feedUrl)
    }

    @Test
    fun warmUnreadableOpmlUriShowsImportFailed() {
        val missingFile = File(composeRule.activity.cacheDir, "missing.opml")
        missingFile.delete()

        deliverIntent(Intent(Intent.ACTION_VIEW, missingFile.toUri()))

        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Import failed"), timeoutMillis = 5_000)
        assertNoFeedsSubscribed()
    }

    private fun deliverIntent(intent: Intent) {
        composeRule.runOnUiThread {
            composeRule.activity.handleIncomingIntent(intent)
        }
    }

    private fun assertFeedPreview(url: String) {
        composeRule.waitUntilExactlyOneExists(hasText("Feed preview"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(url), timeoutMillis = 5_000)
        composeRule.waitUntilAtLeastOneExists(
            hasText("Subscribe", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText(url).assertIsDisplayed()
    }

    private fun assertNoFeedsSubscribed() {
        runBlocking { assertTrue(repository.observeFeeds().first().isEmpty()) }
    }
}
