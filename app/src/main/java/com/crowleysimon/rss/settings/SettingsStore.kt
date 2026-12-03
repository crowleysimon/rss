package com.crowleysimon.rss.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.crowleysimon.family.ui.prefs.FamilyPreferences
import com.crowleysimon.family.ui.prefs.FamilyPreferencesClient
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@Singleton
class SettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val familyPreferences: Flow<FamilyPreferences?> = flowOf(null),
) {
    @Inject
    constructor(
        dataStore: DataStore<Preferences>,
        @ApplicationContext context: Context,
    ) : this(
        dataStore = dataStore,
        familyPreferences = FamilyPreferencesClient.observe(context),
    )

    val isFamilyPreferencesAvailable: Flow<Boolean> = familyPreferences
        .map { it != null }
        .distinctUntilChanged()

    val themeModeOverride: Flow<ThemeMode?> = safeData().map { preferences ->
        preferences[KEY_THEME_MODE]
            ?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } }
    }.distinctUntilChanged()

    val themeMode: Flow<ThemeMode> =
        combine(themeModeOverride, familyPreferences) { local, family ->
            local ?: family?.themeMode?.toLocal() ?: ThemeMode.SYSTEM
        }.distinctUntilChanged()

    val refreshIntervalMinutes: Flow<Int> = safeData().map { it[KEY_REFRESH_INTERVAL] ?: 60 }

    val wifiOnly: Flow<Boolean> = safeData().map { it[KEY_WIFI_ONLY] ?: false }

    val notificationsEnabled: Flow<Boolean> = safeData().map { it[KEY_NOTIFICATIONS] ?: true }

    val notificationsPrompted: Flow<Boolean> = safeData().map { it[KEY_NOTIFICATIONS_PROMPTED] ?: false }

    val loadImages: Flow<Boolean> = safeData().map { it[KEY_LOAD_IMAGES] ?: true }

    val retentionCap: Flow<Int> = safeData().map { it[KEY_RETENTION_CAP] ?: 500 }

    val hintBarStyleOverride: Flow<HintBarStyle?> = safeData().map { preferences ->
        preferences[KEY_HINT_BAR_STYLE]
            ?.let { stored -> HintBarStyle.entries.firstOrNull { it.name == stored } }
    }.distinctUntilChanged()

    val hintBarStyle: Flow<HintBarStyle> =
        combine(hintBarStyleOverride, familyPreferences) { local, family ->
            local ?: family?.hintBarStyle?.toLocal() ?: HintBarStyle.DEFAULT
        }.distinctUntilChanged()

    val hasAppearanceOverride: Flow<Boolean> =
        combine(themeModeOverride, hintBarStyleOverride) { theme, hint ->
            theme != null || hint != null
        }.distinctUntilChanged()

    val readerTextSize: Flow<ReaderTextSize> = safeData().map { preferences ->
        ReaderTextSize.fromPreference(preferences[KEY_READER_TEXT_SIZE])
    }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[KEY_THEME_MODE] = mode.name }

    suspend fun clearThemeModeOverride() = edit { it.remove(KEY_THEME_MODE) }

    suspend fun setRefreshIntervalMinutes(minutes: Int) = edit { it[KEY_REFRESH_INTERVAL] = minutes }

    suspend fun setWifiOnly(enabled: Boolean) = edit { it[KEY_WIFI_ONLY] = enabled }

    suspend fun setNotificationsEnabled(enabled: Boolean) = edit { it[KEY_NOTIFICATIONS] = enabled }

    suspend fun setNotificationsPrompted(prompted: Boolean) = edit { it[KEY_NOTIFICATIONS_PROMPTED] = prompted }

    suspend fun setLoadImages(enabled: Boolean) = edit { it[KEY_LOAD_IMAGES] = enabled }

    suspend fun setRetentionCap(cap: Int) = edit { it[KEY_RETENTION_CAP] = cap }

    suspend fun setHintBarStyle(style: HintBarStyle) = edit { it[KEY_HINT_BAR_STYLE] = style.name }

    suspend fun clearHintBarStyleOverride() = edit { it.remove(KEY_HINT_BAR_STYLE) }

    suspend fun clearAppearanceOverrides() = edit { prefs ->
        prefs.remove(KEY_THEME_MODE)
        prefs.remove(KEY_HINT_BAR_STYLE)
    }

    suspend fun setReaderTextSize(size: ReaderTextSize) = edit { it[KEY_READER_TEXT_SIZE] = size.name }

    private fun safeData(): Flow<Preferences> = dataStore.data.catch { throwable ->
        if (throwable is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
        else throw throwable
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("themeMode")
        val KEY_REFRESH_INTERVAL = intPreferencesKey("refreshIntervalMinutes")
        val KEY_WIFI_ONLY = booleanPreferencesKey("wifiOnly")
        val KEY_NOTIFICATIONS = booleanPreferencesKey("notificationsEnabled")
        val KEY_NOTIFICATIONS_PROMPTED = booleanPreferencesKey("notificationsPrompted")
        val KEY_LOAD_IMAGES = booleanPreferencesKey("loadImages")
        val KEY_RETENTION_CAP = intPreferencesKey("retentionCap")
        val KEY_HINT_BAR_STYLE = stringPreferencesKey("hintBarStyle")
        val KEY_READER_TEXT_SIZE = stringPreferencesKey("readerTextSize")
    }
}
