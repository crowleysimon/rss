package com.crowleysimon.rss.ui.nav

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.text.SpannableString
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IncomingIntentParserTest {
    @Test
    fun `ACTION_SEND text plain extracts extra text`() {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://example.com/feed.xml")

        assertEquals(
            IncomingIntent.SharedFeedText("https://example.com/feed.xml"),
            IncomingIntentParser.parse(intent),
        )
    }

    @Test
    fun `ACTION_SEND parameterized text plain with CharSequence is accepted`() {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain; charset=utf-8")
            .putExtra(Intent.EXTRA_TEXT, SpannableString("https://example.com/feed.xml"))

        assertEquals(
            IncomingIntent.SharedFeedText("https://example.com/feed.xml"),
            IncomingIntentParser.parse(intent),
        )
    }

    @Test
    fun `ACTION_SEND non plain text is ignored`() {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_TEXT, "https://example.com/feed.xml")

        assertNull(IncomingIntentParser.parse(intent))
    }

    @Test
    fun `ACTION_VIEW feed scheme normalizes to https`() {
        val intent = Intent(Intent.ACTION_VIEW, "feed://example.com/feed.xml".toUri())

        assertEquals(
            IncomingIntent.FeedUrl("https://example.com/feed.xml"),
            IncomingIntentParser.parse(intent),
        )
    }

    @Test
    fun `ACTION_VIEW feed https and http schemes strip feed prefix`() {
        assertEquals(
            IncomingIntent.FeedUrl("https://example.com/feed.xml"),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "feed:https://example.com/feed.xml".toUri())),
        )
        assertEquals(
            IncomingIntent.FeedUrl("http://example.com/feed.xml"),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "feed:http://example.com/feed.xml".toUri())),
        )
        assertEquals(
            IncomingIntent.FeedUrl("https://example.com/feed.xml"),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "FEED://example.com/feed.xml".toUri())),
        )
    }

    @Test
    fun `ACTION_VIEW malformed feed URI is ignored`() {
        assertNull(IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "feed://".toUri())))
        assertNull(IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "feed:not-a-url".toUri())))
    }

    @Test
    fun `ACTION_VIEW https and http with RSS or Atom MIME types are parsed as FeedUrl`() {
        val rssIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType("https://example.com/rss".toUri(), "application/rss+xml")
        assertEquals(
            IncomingIntent.FeedUrl("https://example.com/rss"),
            IncomingIntentParser.parse(rssIntent),
        )

        val atomIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType("https://example.com/atom".toUri(), "application/atom+xml; charset=utf-8")
        assertEquals(
            IncomingIntent.FeedUrl("https://example.com/atom"),
            IncomingIntentParser.parse(atomIntent),
        )

        val httpRssIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType("http://example.com/rss".toUri(), "application/rss+xml")
        assertEquals(
            IncomingIntent.FeedUrl("http://example.com/rss"),
            IncomingIntentParser.parse(httpRssIntent),
        )
    }

    @Test
    fun `ACTION_VIEW regular web URLs are ignored`() {
        assertNull(IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, "https://example.com/article".toUri())))
        assertNull(
            IncomingIntentParser.parse(
                Intent(Intent.ACTION_VIEW).setDataAndType("https://example.com/article".toUri(), "text/html"),
            ),
        )
    }

    @Test
    fun `ACTION_VIEW OPML content and file URIs are parsed as OpmlUri`() {
        val filesUri = "content://com.crowleysimon.files.fileprovider/external_files/Download/subscriptions.opml".toUri()
        val filesIntent = Intent(Intent.ACTION_VIEW).setDataAndType(filesUri, "application/octet-stream")
        assertEquals(IncomingIntent.OpmlUri(filesUri), IncomingIntentParser.parse(filesIntent))

        val opmlMimeUri = "content://com.example.documents/document/42".toUri()
        assertEquals(
            IncomingIntent.OpmlUri(opmlMimeUri),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW).setDataAndType(opmlMimeUri, "text/x-opml")),
        )
        assertEquals(
            IncomingIntent.OpmlUri(opmlMimeUri),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW).setDataAndType(opmlMimeUri, "text/x-opml+xml")),
        )

        val fileUri = "file:///storage/emulated/0/Download/feeds.OPML".toUri()
        assertEquals(
            IncomingIntent.OpmlUri(fileUri),
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW, fileUri)),
        )
    }

    @Test
    fun `ACTION_VIEW generic XML or unrelated intents are ignored`() {
        val xmlUri = "content://com.crowleysimon.files.fileprovider/external_files/Download/notes.xml".toUri()
        assertNull(
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW).setDataAndType(xmlUri, "application/xml")),
        )
        assertNull(
            IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW).setDataAndType(xmlUri, "text/xml")),
        )
        assertNull(IncomingIntentParser.parse(Intent(Intent.ACTION_MAIN)))
        assertNull(IncomingIntentParser.parse(Intent(Intent.ACTION_VIEW)))
        assertNull(IncomingIntentParser.parse(null))
    }

    @Test
    fun `manifest intent filters resolve supported intents and reject generic web and xml intents`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        fun resolvesToMainActivity(intent: Intent): Boolean =
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name == MainActivity::class.java.name }

        assertTrue(resolvesToMainActivity(Intent(Intent.ACTION_VIEW, "feed://example.com/feed.xml".toUri())))
        assertTrue(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType("https://example.com/rss".toUri(), "application/rss+xml"),
            ),
        )
        assertTrue(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType("https://example.com/atom".toUri(), "application/atom+xml"),
            ),
        )
        assertTrue(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(
                    "content://com.crowleysimon.files.fileprovider/external_files/Download/subscriptions.opml".toUri(),
                    "application/octet-stream",
                ),
            ),
        )
        assertTrue(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(
                    "content://com.example.docs/document/42".toUri(),
                    "text/x-opml",
                ),
            ),
        )
        assertTrue(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW, "file:///storage/emulated/0/Download/my.feeds.opml".toUri()),
            ),
        )

        assertFalse(resolvesToMainActivity(Intent(Intent.ACTION_VIEW, "https://example.com/article".toUri())))
        assertFalse(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(
                    "content://com.crowleysimon.files.fileprovider/external_files/Download/notes.xml".toUri(),
                    "application/xml",
                ),
            ),
        )
        assertFalse(
            resolvesToMainActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(
                    "content://com.crowleysimon.files.fileprovider/external_files/Download/archive.bin".toUri(),
                    "application/octet-stream",
                ),
            ),
        )
    }
}
