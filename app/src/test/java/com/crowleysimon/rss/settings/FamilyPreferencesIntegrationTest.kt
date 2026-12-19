package com.crowleysimon.rss.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.crowleysimon.family.ui.prefs.FamilyPreferencesClient
import com.crowleysimon.family.ui.prefs.FamilyPreferencesContract
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.ui.screens.settings.SettingsViewModel
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class FamilyPreferencesIntegrationTest {
    private fun newStore(context: Context, scope: CoroutineScope): SettingsStore =
        SettingsStore(
            dataStore = createSettingsDataStore(context, scope, "family-prefs-${UUID.randomUUID()}"),
            familyPreferences = FamilyPreferencesClient.observe(context),
        )

    @Test
    fun `falls back to system theme and default hint bar when Settings provider is absent`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = newStore(context, scope)
            assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
            assertEquals(HintBarStyle.DEFAULT, store.hintBarStyle.first())
            assertNull(store.themeModeOverride.first())
            assertNull(store.hintBarStyleOverride.first())
            assertFalse(store.isFamilyPreferencesAvailable.first())
            assertFalse(store.hasAppearanceOverride.first())

            store.setThemeMode(ThemeMode.LIGHT)
            store.setHintBarStyle(HintBarStyle.COMPACT)
            assertEquals(ThemeMode.LIGHT, store.themeMode.first())
            assertEquals(HintBarStyle.COMPACT, store.hintBarStyle.first())
            assertTrue(store.hasAppearanceOverride.first())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `reflects family provider live and gives local overrides precedence until cleared`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.buildContentProvider(FakeFamilyPrefsProvider::class.java)
            .create(FamilyPreferencesContract.AUTHORITY)
        FakeFamilyPrefsProvider.theme = "DARK"
        FakeFamilyPrefsProvider.hint = "COMPACT"

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        val clock = Clock.fixed(Instant.parse("2026-09-15T10:00:00Z"), ZoneId.of("UTC"))
        val store = newStore(context, scope)
        val viewModel = SettingsViewModel(
            settings = store,
            repository = RssRepository(database.rssDao(), clock),
            imageLoader = ImageLoader.Builder(context).build(),
            scheduler = FakeRefreshScheduler(),
        )
        try {
            // Follows family provider when no local override is persisted.
            assertTrue(store.isFamilyPreferencesAvailable.first())
            assertEquals(ThemeMode.DARK, store.themeMode.first())
            assertEquals(HintBarStyle.COMPACT, store.hintBarStyle.first())
            assertFalse(store.hasAppearanceOverride.first())
            assertFalse(viewModel.canFollowFamily.value)
            withTimeout(20_000) {
                while (viewModel.themeMode.value != ThemeMode.DARK ||
                    viewModel.hintBarStyle.value != HintBarStyle.COMPACT
                ) {
                    shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
            }

            // Live reflection when Settings updates the provider.
            FakeFamilyPrefsProvider.theme = "LIGHT"
            FakeFamilyPrefsProvider.hint = "OFF"
            context.contentResolver.notifyChange(FamilyPreferencesContract.CONTENT_URI, null)
            withTimeout(20_000) {
                while (viewModel.themeMode.value != ThemeMode.LIGHT ||
                    viewModel.hintBarStyle.value != HintBarStyle.OFF
                ) {
                    shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
            }

            // Local overrides take precedence over family values and enable "Follow family".
            store.setThemeMode(ThemeMode.DARK)
            store.setHintBarStyle(HintBarStyle.DEFAULT)
            assertEquals(ThemeMode.DARK, store.themeMode.first())
            assertEquals(HintBarStyle.DEFAULT, store.hintBarStyle.first())
            assertEquals(ThemeMode.DARK, store.themeModeOverride.first())
            assertEquals(HintBarStyle.DEFAULT, store.hintBarStyleOverride.first())
            assertTrue(store.hasAppearanceOverride.first())
            withTimeout(20_000) {
                while (!viewModel.canFollowFamily.value) {
                    shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
            }

            // Clearing overrides ("Follow family") returns to the live family provider values.
            viewModel.clearAppearanceOverrides()
            withTimeout(20_000) {
                while (store.hasAppearanceOverride.first()) {
                    shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
                assertEquals(ThemeMode.LIGHT, store.themeMode.first { it == ThemeMode.LIGHT })
                assertEquals(HintBarStyle.OFF, store.hintBarStyle.first { it == HintBarStyle.OFF })
                while (viewModel.canFollowFamily.value) {
                    shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
                assertFalse(viewModel.canFollowFamily.value)
            }
            assertNull(store.themeModeOverride.first())
            assertNull(store.hintBarStyleOverride.first())
            assertFalse(store.hasAppearanceOverride.first())
        } finally {
            viewModel.viewModelScope.cancel()
            database.close()
            scope.cancel()
        }
    }

    class FakeFamilyPrefsProvider : ContentProvider() {
        companion object {
            @Volatile
            var theme: String = "SYSTEM"

            @Volatile
            var hint: String = "DEFAULT"
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(FamilyPreferencesContract.PROJECTION).apply {
            addRow(arrayOf(theme, hint))
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
