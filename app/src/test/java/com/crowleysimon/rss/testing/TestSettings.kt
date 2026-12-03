package com.crowleysimon.rss.testing

import android.content.Context
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.createSettingsDataStore
import java.util.UUID
import kotlinx.coroutines.CoroutineScope

fun testSettingsStore(context: Context, scope: CoroutineScope): SettingsStore =
    SettingsStore(createSettingsDataStore(context, scope, "settings-test-${UUID.randomUUID()}"))
