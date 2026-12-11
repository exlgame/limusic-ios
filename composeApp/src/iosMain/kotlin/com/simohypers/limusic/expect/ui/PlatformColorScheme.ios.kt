package com.simohypers.limusic.expect.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/** iOS has no wallpaper-derived palette for third-party apps. */
@Composable
actual fun platformDynamicColorScheme(isDark: Boolean): ColorScheme? = null

actual fun isWallpaperDynamicColorSupported(): Boolean = false

/** The status bar follows the app's color scheme through the Compose shell, not here. */
@Composable
actual fun SystemBarAppearanceEffect(isDark: Boolean) = Unit
