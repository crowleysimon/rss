package com.crowleysimon.rss.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidArticleNotifierTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val application: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `digest body resolves singular and plural for both counts`() {
        val notifier = AndroidArticleNotifier(context)

        assertEquals("1 new article from 1 feed", notifier.digestBody(1, 1))
        assertEquals("1 new article from 3 feeds", notifier.digestBody(1, 3))
        assertEquals("4 new articles from 1 feed", notifier.digestBody(4, 1))
        assertEquals("4 new articles from 12 feeds", notifier.digestBody(4, 12))
    }

    /**
     * The production notifier against the platform's own `NotificationManager`, not against
     * the resolved strings: the channel it declares, the content it carries, and the fact
     * that it reaches the shade. Asserting `digestBody` alone would pass even if the
     * notification were never posted or posted on the wrong channel.
     */
    @Test
    fun `the digest is posted to the production notification channel`() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        AndroidArticleNotifier(context).notifyDigest(newArticles = 4, feedCount = 2)

        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(AndroidArticleNotifier.CHANNEL_ID)
        assertNotNull("the production notifier must create its channel", channel)
        assertEquals(context.getString(R.string.notifications_channel_name), channel!!.name)

        val posted = Shadows.shadowOf(manager).getNotification(AndroidArticleNotifier.NOTIFICATION_ID)
        assertNotNull("the digest must reach the platform", posted)
        assertEquals(
            context.getString(R.string.notifications_title),
            posted!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
        assertEquals(
            "4 new articles from 2 feeds",
            posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    @Test
    fun `nothing is posted without the notification permission`() {
        // Robolectric denies by default; denying explicitly pins the guard rather than
        // relying on the harness default.
        Shadows.shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        AndroidArticleNotifier(context).notifyDigest(newArticles = 4, feedCount = 2)

        assertNull(
            Shadows.shadowOf(context.getSystemService(NotificationManager::class.java))
                .getNotification(AndroidArticleNotifier.NOTIFICATION_ID),
        )
    }
}
