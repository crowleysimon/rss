package com.crowleysimon.rss

import android.content.Intent
import androidx.core.net.toUri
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = incomingIntentRobot()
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
        robot.assertFeedPreview("https://share.example/cold.xml")
        assertNoFeedsSubscribed()
    }

    @Test
    fun warmFeedViewIntentsUpdateFeedPreview() {
        robot.deliver(Intent(Intent.ACTION_VIEW, "feed:https://share.example/warm.xml".toUri()))
        robot.assertFeedPreview("https://share.example/warm.xml")

        robot.deliver(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType("https://share.example/atom.xml".toUri(), "application/atom+xml"),
        )
        robot.assertFeedPreview("https://share.example/atom.xml")
        assertNoFeedsSubscribed()
    }

    @Test
    fun warmCleartextFeedIntentShowsHttpsErrorWithoutSubscribing() {
        robot.deliver(Intent(Intent.ACTION_VIEW, "feed:http://example.com/feed.xml".toUri()))

        robot.await(textMatcher("Share one HTTPS feed URL to add it."), timeoutMillis = 5_000)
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
        shadowOf(robot.host.contentResolver)
            .registerInputStream(uri, ByteArrayInputStream(opml.toByteArray()))

        robot.deliver(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/octet-stream"),
        )

        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        robot.await(textMatcher("2 imported, 0 skipped"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(2, feeds.size)
        assertTrue(feeds.any { it.feedUrl == "https://example.com/rss.xml" })
        assertTrue(feeds.any { it.feedUrl == "https://tech.example/feed.xml" })
    }

    @Test
    fun warmOpmlFileUriImportsFeedsAndShowsSummary() {
        val file = File(robot.host.cacheDir, "subscriptions.opml")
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

        robot.deliver(Intent(Intent.ACTION_VIEW, file.toUri()))

        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 imported, 0 skipped"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("https://file.example/feed.xml", feeds.single().feedUrl)
    }

    @Test
    fun warmUnreadableOpmlUriShowsImportFailed() {
        val missingFile = File(robot.host.cacheDir, "missing.opml")
        missingFile.delete()

        robot.deliver(Intent(Intent.ACTION_VIEW, missingFile.toUri()))

        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        robot.await(textMatcher("Import failed"), timeoutMillis = 5_000)
        assertNoFeedsSubscribed()
    }





    private fun assertNoFeedsSubscribed() {
        runBlocking { assertTrue(repository.observeFeeds().first().isEmpty()) }
    }
}
