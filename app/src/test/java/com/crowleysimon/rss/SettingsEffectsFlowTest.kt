package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.app.UiModeManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.File
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The Settings rows whose effect reaches the platform: theme -> night mode (ST-2),
 * notifications policy branches (ST-8), and cache clearing (ST-12).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SettingsEffectsFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var clock: Clock

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Settings Feed",
                feedUrl = "https://settings.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = "Settings article",
                    author = null,
                    link = "https://settings.example/a",
                    publishedAt = clock.millis(),
                    feedHtml = "<p>Body for the settings effects test.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = clock.millis(),
                    updatedAt = clock.millis(),
                ),
            )
        }
    }

    @Test
    fun cyclingTheThemeAppliesTheNightModeToTheApp() {
        openSettings()
        val uiMode = Shadows.shadowOf(app.activity.getSystemService(UiModeManager::class.java))
        app.await { uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_AUTO }

        app.settings.cycleCurrentRowUntil("1 Theme: Light")
        app.await { uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_NO }

        app.settings.cycleCurrentRowUntil("1 Theme: Dark")
        app.await { uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_YES }

        app.settings.cycleCurrentRowUntil("1 Theme: System")
        app.await { uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_AUTO }
    }

    @Test
    fun theNotificationsRowDisablesWhenOnAndGranted() {
        grantNotificationPermission()
        openSettings()
        app.settings.awaitRow("5 Notifications: On")

        app.settings.pressRow(5)

        app.settings.awaitRow("5 Notifications: Off")
        assertFalse(runBlocking { settings.notificationsEnabled.first() })
    }

    @Test
    fun theNotificationsRowEnablesWhenOffAndGranted() {
        runBlocking { settings.setNotificationsEnabled(false) }
        grantNotificationPermission()
        openSettings()
        app.settings.awaitRow("5 Notifications: Off")

        app.settings.pressRow(5)

        app.settings.awaitRow("5 Notifications: On")
        assertTrue(runBlocking { settings.notificationsEnabled.first() })
    }

    @Test
    fun theNotificationsRowRequestsThePermissionWhenNeverPrompted() {
        openSettings()
        app.settings.awaitRow("5 Notifications: Off")

        app.settings.pressRow(5)

        app.await { lastRequestedPermission() == Manifest.permission.POST_NOTIFICATIONS }
        app.await { runBlocking { settings.notificationsPrompted.first() } }
        app.settings.awaitRow("5 Notifications: Off")
    }

    @Test
    fun theNotificationsRowOpensSystemSettingsWhenPromptedAndStillDenied() {
        runBlocking { settings.setNotificationsPrompted(true) }
        openSettings()
        app.settings.awaitRow("5 Notifications: Off")

        app.settings.pressRow(5)

        val shadow = Shadows.shadowOf(app.activity)
        app.await { shadow.peekNextStartedActivity() != null }
        val started = shadow.peekNextStartedActivity()!!
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(app.activity.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertTrue(runBlocking { settings.notificationsEnabled.first() })
    }

    @Test
    fun clearingTheCacheEmptiesTheDiskCacheAndTheCachedExtractedText() {
        runBlocking {
            repository.saveExtractedText(ARTICLE_ID, "cached extracted text")
            imageLoader.diskCache?.clear()
            val editor = imageLoader.diskCache?.openEditor("cache-flow-test")
            requireNotNull(editor) { "the graph must provide a disk-backed image loader" }
            File(editor.data.toString()).writeBytes(ByteArray(4096) { 7 })
            editor.commit()
        }
        assertTrue(
            "the test's own cache entry must be visible before the clear",
            (imageLoader.diskCache?.size ?: 0L) > 0L,
        )

        openSettings()
        app.settings.pressRow(8)

        app.settings.awaitRow("Cache cleared")
        app.await { (imageLoader.diskCache?.size ?: 0L) == 0L }
        assertNull(
            "clearing the cache must drop cached extracted text too",
            runBlocking { repository.getArticle(ARTICLE_ID)?.extractedText },
        )
    }

    private fun grantNotificationPermission() {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun lastRequestedPermission(): String? =
        Shadows.shadowOf(app.activity).lastRequestedPermission?.requestedPermissions
            ?.singleOrNull()

    private fun openSettings() {
        app.timeline.awaitHeader()
        app.timeline.openMore().openSettings()
    }

    private companion object {
        const val ARTICLE_ID = "settings-article"
    }
}
