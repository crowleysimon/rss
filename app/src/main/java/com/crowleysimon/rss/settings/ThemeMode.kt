package com.crowleysimon.rss.settings

import android.app.UiModeManager
import com.crowleysimon.family.ui.prefs.FamilyThemeMode

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    fun next(): ThemeMode = step(1)

    fun step(direction: Int): ThemeMode = entries[(ordinal + direction).mod(entries.size)]

    fun toUiNightMode(): Int = when (this) {
        SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        LIGHT -> UiModeManager.MODE_NIGHT_NO
        DARK -> UiModeManager.MODE_NIGHT_YES
    }
}

fun FamilyThemeMode.toLocal(): ThemeMode = when (this) {
    FamilyThemeMode.SYSTEM -> ThemeMode.SYSTEM
    FamilyThemeMode.LIGHT -> ThemeMode.LIGHT
    FamilyThemeMode.DARK -> ThemeMode.DARK
}
