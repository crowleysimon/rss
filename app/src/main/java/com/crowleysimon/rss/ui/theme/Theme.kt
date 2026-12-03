package com.crowleysimon.rss.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.crowleysimon.family.ui.theme.FamilyAccent
import com.crowleysimon.family.ui.theme.FamilyTheme

val RssAccent = FamilyAccent(
    lightPrimary = Color(0xFF1E7A56),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFD2F2E3),
    lightOnPrimaryContainer = Color(0xFF073623),
    darkPrimary = Color(0xFF6CD9A6),
    darkOnPrimary = Color(0xFF05291A),
    darkPrimaryContainer = Color(0xFF12402C),
    darkOnPrimaryContainer = Color(0xFFBDF5DA),
)

@Immutable
data class RssAccents(val success: Color)

internal val RssDarkAccents = RssAccents(success = Color(0xFF7DDBA0))
internal val RssLightAccents = RssAccents(success = Color(0xFF1E6B3A))

val LocalRssAccents = staticCompositionLocalOf { RssDarkAccents }

fun rssAccents(darkTheme: Boolean): RssAccents =
    if (darkTheme) RssDarkAccents else RssLightAccents

@Composable
fun RssTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalRssAccents provides rssAccents(darkTheme)) {
        FamilyTheme(
            accent = RssAccent,
            darkTheme = darkTheme,
            colorSchemeOverride = { base ->
                if (darkTheme) {
                    base.copy(
                        tertiary = Color(0xFFE9C46A),
                        onTertiary = Color(0xFF3F2E00),
                        tertiaryContainer = Color(0xFF5C4600),
                        onTertiaryContainer = Color(0xFFFFE3A8),
                    )
                } else {
                    base.copy(
                        tertiary = Color(0xFF7A5F17),
                        onTertiary = Color(0xFFFFFFFF),
                        tertiaryContainer = Color(0xFFFFDF9E),
                        onTertiaryContainer = Color(0xFF2C2000),
                    )
                }
            },
            content = content,
        )
    }
}
