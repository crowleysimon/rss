package com.crowleysimon.rss

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.core.net.toUri
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * End-to-end OPML export and import flows through the real document picker contracts,
 * [android.content.ContentResolver], [com.crowleysimon.rss.feed.OpmlExporter],
 * [com.crowleysimon.rss.feed.OpmlImporter], and Room.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class OpmlExportImportFlowTest {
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
        runBlocking { database.clearAllTables() }
    }

    @Test
    fun exportingOpmlWritesFoldersAndFeedsAndRoundTripsWithDuplicateSkipping() {
        runBlocking {
            val techFolderId = repository.addFolder("Tech")
            repository.addFeed(
                title = "Tech Blog",
                feedUrl = "https://tech.example/rss.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = techFolderId,
            )
            repository.addFeed(
                title = "General News",
                feedUrl = "https://news.example/rss.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
        }

        openMore()
        val shadowActivity = Shadows.shadowOf(composeRule.activity)
        val shadowResolver = Shadows.shadowOf(composeRule.activity.contentResolver)

        // Row 6 on More is Export OPML.
        val exportUri = "content://com.crowleysimon.rss.test/export.opml".toUri()
        val exportedBytes = ByteArrayOutputStream()
        shadowResolver.registerOutputStream(exportUri, exportedBytes)

        composeRule.onRoot().performKeyInput { pressKey(Key.Six) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowActivity.peekNextStartedActivityForResult() != null
        }
        val exportRequest = shadowActivity.getNextStartedActivityForResult()!!
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, exportRequest.intent.action)
        shadowActivity.receiveResult(
            exportRequest.intent,
            Activity.RESULT_OK,
            Intent().setData(exportUri),
        )

        composeRule.waitUntilExactlyOneExists(hasText("Exported subscriptions"), timeoutMillis = 5_000)
        val xml = exportedBytes.toString(Charsets.UTF_8.name())
        assertTrue("exported OPML must include folder", xml.contains("Tech"))
        assertTrue("exported OPML must include filed feed", xml.contains("https://tech.example/rss.xml"))
        assertTrue("exported OPML must include unfiled feed", xml.contains("https://news.example/rss.xml"))

        // Wipe the database and re-import the exact exported OPML through row 5 (Import OPML).
        runBlocking { database.clearAllTables() }
        val importUri = "content://com.crowleysimon.rss.test/reimport.opml".toUri()
        shadowResolver.registerInputStream(importUri, ByteArrayInputStream(xml.toByteArray()))

        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowActivity.peekNextStartedActivityForResult() != null
        }
        val importRequest = shadowActivity.getNextStartedActivityForResult()!!
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, importRequest.intent.action)
        shadowActivity.receiveResult(
            importRequest.intent,
            Activity.RESULT_OK,
            Intent().setData(importUri),
        )

        composeRule.waitUntilExactlyOneExists(hasText("2 imported, 0 skipped"), timeoutMillis = 5_000)
        val restoredFolders = runBlocking { repository.observeFolders().first() }
        val restoredFeeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(listOf("Tech"), restoredFolders.map { it.name })
        assertEquals(2, restoredFeeds.size)
        val techFeed = restoredFeeds.first { it.feedUrl == "https://tech.example/rss.xml" }
        val newsFeed = restoredFeeds.first { it.feedUrl == "https://news.example/rss.xml" }
        assertEquals(restoredFolders.single().id, techFeed.folderId)
        assertNull(newsFeed.folderId)

        // Importing the same OPML a second time skips both existing feeds.
        shadowResolver.registerInputStream(importUri, ByteArrayInputStream(xml.toByteArray()))
        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowActivity.peekNextStartedActivityForResult() != null
        }
        val secondImport = shadowActivity.getNextStartedActivityForResult()!!
        shadowActivity.receiveResult(
            secondImport.intent,
            Activity.RESULT_OK,
            Intent().setData(importUri),
        )

        composeRule.waitUntilExactlyOneExists(hasText("0 imported, 2 skipped"), timeoutMillis = 5_000)
        assertEquals(2, runBlocking { repository.observeFeeds().first() }.size)
    }

    @Test
    fun exportingOpmlToUnwritableUriShowsExportFailed() {
        openMore()
        val shadowActivity = Shadows.shadowOf(composeRule.activity)

        composeRule.onRoot().performKeyInput { pressKey(Key.Six) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowActivity.peekNextStartedActivityForResult() != null
        }
        val exportRequest = shadowActivity.getNextStartedActivityForResult()!!
        // Unregistered content URI has no output stream, so openOutputStream returns null.
        shadowActivity.receiveResult(
            exportRequest.intent,
            Activity.RESULT_OK,
            Intent().setData("content://com.crowleysimon.rss.test/unwritable.opml".toUri()),
        )

        composeRule.waitUntilExactlyOneExists(hasText("Export failed"), timeoutMillis = 5_000)
    }

    @Test
    fun importingOpmlFromAddFeedViaCallKeyPersistsFeedsAndReportsSummary() {
        openMore()
        // Open Add feed (row 1 on More).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Search or URL: "), timeoutMillis = 5_000)

        val shadowActivity = Shadows.shadowOf(composeRule.activity)
        val shadowResolver = Shadows.shadowOf(composeRule.activity.contentResolver)
        val opmlUri = "content://com.crowleysimon.rss.test/addfeed-import.opml".toUri()
        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="Science">
                  <outline text="Space Desk" xmlUrl="https://space.example/feed.xml" />
                </outline>
              </body>
            </opml>
        """.trimIndent()
        shadowResolver.registerInputStream(opmlUri, ByteArrayInputStream(opml.toByteArray()))

        // Call on AddFeed launches the OPML document picker.
        assertConsumed(
            composeRule.activity.dispatchKey(KeyEvent.KEYCODE_CALL),
            "Call on AddFeed",
        )
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowActivity.peekNextStartedActivityForResult() != null
        }
        val importRequest = shadowActivity.getNextStartedActivityForResult()!!
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, importRequest.intent.action)
        shadowActivity.receiveResult(
            importRequest.intent,
            Activity.RESULT_OK,
            Intent().setData(opmlUri),
        )

        composeRule.waitUntilExactlyOneExists(hasText("1 imported, 0 skipped"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("Space Desk", feeds.single().title)
        assertNotNull(feeds.single().folderId)
    }

    private fun openMore() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }
}
