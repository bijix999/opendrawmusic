package com.opendrawmusic

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

data class AppThemePalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceContainer: Color,
    val gridBackground: Color,
    val gridLine: Color,
    val gridBeatLine: Color,
    val primary: Color,
    val primaryText: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val border: Color,
    val selectedItemBg: Color,
    val dangerText: Color,
    val dangerContainer: Color,
    val liveStroke: Color
)

fun appPalette(darkMode: Boolean): AppThemePalette = if (darkMode) {
    AppThemePalette(
        isDark = true,
        background = Color(0xFF141218),
        surface = Color(0xFF1D1B20),
        surfaceContainer = Color(0xFF26232B),
        gridBackground = Color(0xFF18161E),
        gridLine = Color(0xFF2C2834),
        gridBeatLine = Color(0xFF3B3646),
        primary = Color(0xFF7C5DC7),
        primaryText = Color(0xFFD0BCFF),
        secondaryContainer = Color(0xFF382C4B),
        onSecondaryContainer = Color(0xFFEADDFF),
        textPrimary = Color(0xFFE6E1E5),
        textSecondary = Color(0xFFCAC4D0),
        border = Color(0xFF3A3544),
        selectedItemBg = Color(0xFF2D2936),
        dangerText = Color(0xFFF2B8B5),
        dangerContainer = Color(0xFF4A2525),
        liveStroke = Color(0xFFD0BCFF)
    )
} else {
    AppThemePalette(
        isDark = false,
        background = Color(0xFFFEF7FF),
        surface = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFECE6F0),
        gridBackground = Color(0xFFF8F7FC),
        gridLine = Color(0xFFE2E0E9),
        gridBeatLine = Color(0xFFD7D5E1),
        primary = Color(0xFF6750A4),
        primaryText = Color(0xFF6750A4),
        secondaryContainer = Color(0xFFE9DDF9),
        onSecondaryContainer = Color(0xFF6750A4),
        textPrimary = Color(0xFF1D1B20),
        textSecondary = Color(0xFF625B71),
        border = Color(0xFFE5E0F0),
        selectedItemBg = Color(0xFFEEEEEE),
        dangerText = Color(0xFFB3261E),
        dangerContainer = Color(0xFFFFE8E8),
        liveStroke = Color(0xFF5146A5)
    )
}

fun materialColorScheme(palette: AppThemePalette) = if (palette.isDark) {
    darkColorScheme(
        primary = palette.primary,
        onPrimary = Color.White,
        background = palette.background,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceContainer,
        onSurfaceVariant = palette.textSecondary
    )
} else {
    lightColorScheme(
        primary = palette.primary,
        onPrimary = Color.White,
        background = palette.background,
        surface = palette.surface
    )
}

val LocalAppPalette = compositionLocalOf { appPalette(darkMode = false) }
