package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.app.UiModeManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.dispatchKey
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
 * The Settings rows whose effect lived in the ViewModel or the store but never reached
 * the target capability through the real activity: theme -> application night mode
 * (ST-2), the notifications policy branches (ST-8), and cache clearing (ST-12).
 *
 * The rows are driven with the same key path a remote uses; the assertions read what
 * the app did — the `UiModeManager` state, the permission request shadow, the real
 * Coil disk cache and Room.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SettingsEffectsFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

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
        // The platform getter is hidden API; Robolectric's shadow exposes the value the
        // production setter wrote.
        val uiMode = Shadows.shadowOf(
            composeRule.activity.getSystemService(UiModeManager::class.java),
        )
        // The first store emission already applied SYSTEM.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_AUTO
        }

        cycleThemeTo("1 Theme: Light")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_NO
        }

        cycleThemeTo("1 Theme: Dark")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_YES
        }

        // Dark -> System closes the loop, so the app really follows the stored mode.
        cycleThemeTo("1 Theme: System")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            uiMode.applicationNightMode == UiModeManager.MODE_NIGHT_AUTO
        }
    }

    @Test
    fun theNotificationsRowDisablesWhenOnAndGranted() {
        grantNotificationPermission()
        openSettings()
        composeRule.onNodeWithText("5 Notifications: On").assertIsDisplayed()

        pressRow(5)

        composeRule.waitUntilExactlyOneExists(hasText("5 Notifications: Off"), timeoutMillis = 5_000)
        assertFalse(runBlocking { settings.notificationsEnabled.first() })
    }

    @Test
    fun theNotificationsRowEnablesWhenOffAndGranted() {
        runBlocking { settings.setNotificationsEnabled(false) }
        grantNotificationPermission()
        openSettings()
        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()

        pressRow(5)

        composeRule.waitUntilExactlyOneExists(hasText("5 Notifications: On"), timeoutMillis = 5_000)
        assertTrue(runBlocking { settings.notificationsEnabled.first() })
    }

    @Test
    fun theNotificationsRowRequestsThePermissionWhenNeverPrompted() {
        openSettings()
        // Enabled in the store, denied at the platform: the row reads Off.
        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()

        pressRow(5)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            lastRequestedPermission() == Manifest.permission.POST_NOTIFICATIONS
        }
        // The flag is written by a ViewModel coroutine, so wait for the store, not the
        // scheduler's frame.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { settings.notificationsPrompted.first() }
        }
        // No grant came back, so the row must still read Off rather than lying.
        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()
    }

    @Test
    fun theNotificationsRowOpensSystemSettingsWhenPromptedAndStillDenied() {
        runBlocking { settings.setNotificationsPrompted(true) }
        openSettings()
        composeRule.onNodeWithText("5 Notifications: Off").assertIsDisplayed()

        pressRow(5)

        val shadow = Shadows.shadowOf(composeRule.activity)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadow.peekNextStartedActivity() != null
        }
        val started = shadow.peekNextStartedActivity()!!
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(
            composeRule.activity.packageName,
            started.getStringExtra(Settings.EXTRA_APP_PACKAGE),
        )
        // Opening the system screen is not a toggle: the stored flag must not move.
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
        // Cache is row 8.
        pressRow(8)

        composeRule.waitUntilExactlyOneExists(hasText("Cache cleared"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            (imageLoader.diskCache?.size ?: 0L) == 0L
        }
        assertNull(
            "clearing the cache must drop cached extracted text too",
            runBlocking { repository.getArticle(ARTICLE_ID)?.extractedText },
        )
    }

    // --- helpers -------------------------------------------------------------------

    private fun grantNotificationPermission() {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun lastRequestedPermission(): String? =
        Shadows.shadowOf(composeRule.activity).lastRequestedPermission?.requestedPermissions
            ?.singleOrNull()

    private fun cycleThemeTo(label: String) {
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText(label), timeoutMillis = 5_000)
    }

    /** Moves the cursor to Settings row [row] (1-based) and presses OK. */
    private fun pressRow(row: Int) {
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
        repeat(row - 1) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
    }

    private fun openSettings() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        // Settings is row 7 of More.
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
    }

    private companion object {
        const val ARTICLE_ID = "settings-article"
    }
}
