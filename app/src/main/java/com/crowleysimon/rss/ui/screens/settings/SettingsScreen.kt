package com.crowleysimon.rss.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.NotificationPermissionPolicy
import com.crowleysimon.rss.settings.NotificationToggle
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.rss.ui.theme.LocalRssAccents

private data class SettingsRow(
    val key: String,
    val text: String,
    val action: (() -> Unit)?,
    val adjust: ((Int) -> Unit)? = null,
)

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val refreshInterval by viewModel.refreshInterval.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val loadImages by viewModel.loadImages.collectAsStateWithLifecycle()
    val retentionCap by viewModel.retentionCap.collectAsStateWithLifecycle()
    val hintBarStyle by viewModel.hintBarStyle.collectAsStateWithLifecycle()
    val readerTextSize by viewModel.readerTextSize.collectAsStateWithLifecycle()
    val canFollowFamily by viewModel.canFollowFamily.collectAsStateWithLifecycle()
    val cacheSize by viewModel.cacheSize.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val notificationsPrompted by viewModel.notificationsPrompted.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationsOn = notificationsEnabled && permissionGranted

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.setNotificationsEnabled(granted) }
    val toggleNotifications = {
        when (NotificationPermissionPolicy.toggleAction(notificationsOn, permissionGranted, notificationsPrompted)) {
            NotificationToggle.Disable -> viewModel.setNotificationsEnabled(false)
            NotificationToggle.Enable -> viewModel.setNotificationsEnabled(true)
            NotificationToggle.RequestPermission -> {
                viewModel.markNotificationsPrompted()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            NotificationToggle.OpenSystemSettings -> openNotificationSettings(context)
        }
    }

    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }

    val hintBarStyleLabel = when (hintBarStyle) {
        HintBarStyle.DEFAULT -> stringResource(R.string.settings_style_default)
        HintBarStyle.COMPACT -> stringResource(R.string.settings_style_compact)
        HintBarStyle.OFF -> stringResource(R.string.common_off)
    }
    val readerTextSizeLabel = when (readerTextSize) {
        ReaderTextSize.SMALL -> stringResource(R.string.settings_reader_text_size_small)
        ReaderTextSize.STANDARD -> stringResource(R.string.settings_reader_text_size_standard)
        ReaderTextSize.LARGE -> stringResource(R.string.settings_reader_text_size_large)
    }
    // Precomputed: stringResource is only legal in composable context, not in a helper fun.
    val onText = stringResource(R.string.common_on)
    val offText = stringResource(R.string.common_off)
    fun onOff(enabled: Boolean): String = if (enabled) onText else offText
    val themeLabel = when (themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
    }

    val rows = buildList {
        add(
            SettingsRow(
                stringResource(R.string.settings_row_theme),
                stringResource(R.string.settings_theme, themeLabel),
                { viewModel.cycleTheme() },
                viewModel::cycleTheme,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_hint_bar),
                stringResource(R.string.settings_hint_bar, hintBarStyleLabel),
                { viewModel.cycleHintBarStyle() },
                viewModel::cycleHintBarStyle,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_refresh),
                stringResource(R.string.settings_refresh, refreshInterval),
                { viewModel.cycleRefreshInterval() },
                viewModel::cycleRefreshInterval,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_wifi_only),
                stringResource(R.string.settings_wifi_only, onOff(wifiOnly)),
                viewModel::toggleWifiOnly,
                { viewModel.toggleWifiOnly() },
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_notifications),
                stringResource(R.string.settings_notifications, onOff(notificationsOn)),
                toggleNotifications,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_images),
                stringResource(R.string.settings_images, onOff(loadImages)),
                viewModel::toggleLoadImages,
                { viewModel.toggleLoadImages() },
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_keep_articles),
                stringResource(R.string.settings_keep_articles, retentionCap),
                { viewModel.cycleRetention() },
                viewModel::cycleRetention,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_cache),
                stringResource(R.string.settings_cache, cacheSize / (1024 * 1024)),
                viewModel::clearCache,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_reader_text_size),
                stringResource(R.string.settings_reader_text_size, readerTextSizeLabel),
                { viewModel.cycleReaderTextSize() },
                viewModel::cycleReaderTextSize,
            ),
        )
        add(
            SettingsRow(
                stringResource(R.string.settings_row_rss),
                stringResource(R.string.settings_version, versionName),
                null,
            ),
        )
        if (canFollowFamily) {
            add(
                SettingsRow(
                    stringResource(R.string.settings_row_follow_family),
                    stringResource(R.string.settings_follow_family),
                    viewModel::clearAppearanceOverrides,
                ),
            )
        }
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(rows.size) {
        if (selected >= rows.size) {
            selected = (rows.size - 1).coerceAtLeast(0)
        }
    }
    val indexedRows = rows.mapIndexed { index, row -> index to row }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.common_settings))
        DpadList(
            items = indexedRows,
            keyOf = { (_, row) -> row.key },
            numberedItems = indexedRows.size.coerceAtMost(9),
            selectedIndex = selected,
            onSelectedIndexChange = { selected = it },
            onConfirm = { (_, row) -> row.action?.invoke() },
            onHorizontal = { direction ->
                val adjust = rows.getOrNull(selected)?.adjust
                if (adjust != null) {
                    adjust(direction)
                    true
                } else {
                    false
                }
            },
            modifier = Modifier.weight(1f),
        ) { (index, item), focused ->
            FocusableRow(
                focused = focused,
                onClick = item.action,
                shortcutNumber = shortcutNumberFor(index),
                hideShortcutSemantics = true,
            ) {
                Text(
                    text = item.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.numberedSemantics(index, item.text),
                )
            }
        }
        status?.let { message ->
            Text(
                text = message.resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = LocalRssAccents.current.success,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        HintBar(
            hints = listOfNotNull(
                rows.getOrNull(selected)?.adjust?.let { adjust ->
                    Hint("◀▶", stringResource(R.string.hint_adjust), onClick = { adjust(1) })
                },
            ),
        )
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    context.startActivity(intent)
}
