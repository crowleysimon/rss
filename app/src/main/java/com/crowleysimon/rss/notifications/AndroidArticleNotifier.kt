package com.crowleysimon.rss.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidArticleNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : ArticleNotifier {
    /**
     * Digest body from real `%d` plurals: the framework's vararg `getQuantityString`
     * substitutes the count (the earlier "noun phrase only" workaround used the two-arg
     * overload, which selects the quantity but formats nothing — hence the false ruling).
     */
    internal fun digestBody(newArticles: Int, feedCount: Int): String = context.getString(
        R.string.notifications_digest_body,
        context.resources.getQuantityString(
            R.plurals.notifications_digest_articles,
            newArticles,
            newArticles,
        ),
        context.resources.getQuantityString(
            R.plurals.notifications_digest_feeds,
            feedCount,
            feedCount,
        ),
    )

    override fun notifyDigest(newArticles: Int, feedCount: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.notifications_title))
            .setContentText(digestBody(newArticles, feedCount))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notifications_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "new_articles"
        const val NOTIFICATION_ID = 1001
    }
}
