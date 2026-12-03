package com.crowleysimon.rss.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.work.RefreshScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsStore,
    private val repository: RssRepository,
    private val imageLoader: ImageLoader,
    private val scheduler: RefreshScheduler,
) : ViewModel() {
    val themeMode: StateFlow<ThemeMode> = settings.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    val refreshInterval: StateFlow<Int> = settings.refreshIntervalMinutes
        .stateIn(viewModelScope, SharingStarted.Eagerly, 60)

    val wifiOnly: StateFlow<Boolean> = settings.wifiOnly
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val notificationsEnabled: StateFlow<Boolean> = settings.notificationsEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val notificationsPrompted: StateFlow<Boolean> = settings.notificationsPrompted
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val loadImages: StateFlow<Boolean> = settings.loadImages
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val retentionCap: StateFlow<Int> = settings.retentionCap
        .stateIn(viewModelScope, SharingStarted.Eagerly, 500)

    val hintBarStyle: StateFlow<HintBarStyle> = settings.hintBarStyle
        .stateIn(viewModelScope, SharingStarted.Eagerly, HintBarStyle.DEFAULT)

    val readerTextSize: StateFlow<ReaderTextSize> = settings.readerTextSize
        .stateIn(viewModelScope, SharingStarted.Eagerly, ReaderTextSize.STANDARD)

    val canFollowFamily: StateFlow<Boolean> =
        combine(settings.isFamilyPreferencesAvailable, settings.hasAppearanceOverride) { available, hasOverride ->
            available && hasOverride
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _cacheSize = MutableStateFlow(0L)
    val cacheSize: StateFlow<Long> = _cacheSize

    // A UiText, not a formatted String: the copy lives in strings.xml and the Composable
    // resolves it, so the status is translatable like every other label in the app.
    private val _status = MutableStateFlow<UiText?>(null)
    val status: StateFlow<UiText?> = _status

    init {
        refreshCacheSize()
    }

    fun cycleTheme(direction: Int = 1) {
        clearStatus()
        viewModelScope.launch { settings.setThemeMode(themeMode.value.step(direction)) }
    }

    fun cycleHintBarStyle(direction: Int = 1) {
        clearStatus()
        viewModelScope.launch {
            val entries = HintBarStyle.entries
            val next = entries[(entries.indexOf(hintBarStyle.value).coerceAtLeast(0) + direction).mod(entries.size)]
            settings.setHintBarStyle(next)
        }
    }

    fun clearAppearanceOverrides() {
        clearStatus()
        viewModelScope.launch { settings.clearAppearanceOverrides() }
    }

    fun cycleReaderTextSize(direction: Int = 1) {
        clearStatus()
        viewModelScope.launch { settings.setReaderTextSize(readerTextSize.value.step(direction)) }
    }

    fun cycleRefreshInterval(direction: Int = 1) {
        clearStatus()
        viewModelScope.launch {
            val values = listOf(15, 30, 60, 180, 360, 720, 1440)
            val next = values[(values.indexOf(refreshInterval.value).coerceAtLeast(0) + direction).mod(values.size)]
            settings.setRefreshIntervalMinutes(next)
            scheduler.schedulePeriodic()
        }
    }

    fun toggleWifiOnly() {
        clearStatus()
        viewModelScope.launch {
            settings.setWifiOnly(!wifiOnly.value)
            scheduler.schedulePeriodic()
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        clearStatus()
        viewModelScope.launch { settings.setNotificationsEnabled(enabled) }
    }

    fun markNotificationsPrompted() {
        viewModelScope.launch { settings.setNotificationsPrompted(true) }
    }

    fun toggleLoadImages() {
        clearStatus()
        viewModelScope.launch { settings.setLoadImages(!loadImages.value) }
    }

    fun cycleRetention(direction: Int = 1) {
        clearStatus()
        viewModelScope.launch {
            val values = listOf(100, 500, 1000, 5000)
            val next = values[(values.indexOf(retentionCap.value).coerceAtLeast(0) + direction).mod(values.size)]
            settings.setRetentionCap(next)
            repository.pruneAll(next)
            _status.value = UiText.Label(R.string.status_keeping_newest, listOf(next))
        }
    }

    private fun clearStatus() {
        _status.value = null
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheSize.value = withContext(Dispatchers.IO) {
                imageLoader.diskCache?.size ?: 0L
            }
        }
    }

    fun clearCache() {
        clearStatus()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                imageLoader.diskCache?.clear()
                repository.clearCachedText()
            }
            _cacheSize.value = withContext(Dispatchers.IO) {
                imageLoader.diskCache?.size ?: 0L
            }
            _status.value = UiText.Label(R.string.status_cache_cleared)
        }
    }
}
