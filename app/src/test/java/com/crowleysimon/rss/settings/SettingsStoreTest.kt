package com.crowleysimon.rss.settings

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    private lateinit var context: Context
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    private fun newStore(name: String = "settings-test-${UUID.randomUUID()}"): SettingsStore =
        SettingsStore(createSettingsDataStore(context, testScope, name))

    @Test
    fun `defaults are system theme, hourly refresh, any network, notifications on, images on, 500 retention`() = runTest {
        val store = newStore()
        assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
        assertEquals(60, store.refreshIntervalMinutes.first())
        assertFalse(store.wifiOnly.first())
        assertTrue(store.notificationsEnabled.first())
        assertTrue(store.loadImages.first())
        assertEquals(500, store.retentionCap.first())
    }

    @Test
    fun `settings persist`() = runTest {
        val store = newStore()
        store.setThemeMode(ThemeMode.DARK)
        store.setRefreshIntervalMinutes(15)
        store.setWifiOnly(true)
        store.setNotificationsEnabled(false)
        store.setLoadImages(false)
        store.setRetentionCap(100)

        assertEquals(ThemeMode.DARK, store.themeMode.first())
        assertEquals(15, store.refreshIntervalMinutes.first())
        assertTrue(store.wifiOnly.first())
        assertFalse(store.notificationsEnabled.first())
        assertFalse(store.loadImages.first())
        assertEquals(100, store.retentionCap.first())
    }

    @Test
    fun `corrupt settings file falls back to defaults`() = runTest {
        val name = "settings-corrupt-${UUID.randomUUID()}"
        val file = context.preferencesDataStoreFile(name)
        file.parentFile?.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        val store = newStore(name)
        assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
        assertEquals(60, store.refreshIntervalMinutes.first())
    }

    @Test
    fun `notifications prompted defaults false and persists`() = runTest {
        val store = newStore()
        assertFalse(store.notificationsPrompted.first())

        store.setNotificationsPrompted(true)

        assertTrue(store.notificationsPrompted.first())
    }

    @Test
    fun `hint bar style defaults to default and persists`() = runTest {
        val store = newStore()
        assertEquals(HintBarStyle.DEFAULT, store.hintBarStyle.first())

        store.setHintBarStyle(HintBarStyle.OFF)

        assertEquals(HintBarStyle.OFF, store.hintBarStyle.first())
    }
}
