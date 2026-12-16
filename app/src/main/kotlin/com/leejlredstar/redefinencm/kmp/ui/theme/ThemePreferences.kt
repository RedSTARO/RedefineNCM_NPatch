// RedefineNCM_KMP@8c2cc52 (ui/theme/ThemePreferences.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light, dark, or whatever the system is set to. */
enum class ThemeMode(val wireValue: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
}

/**
 * The theme the user picked, read by every [RedefineNCMTheme].
 *
 * The user picks light, dark or the system's setting, and on Android 12 and later can use the
 * wallpaper's colours. A shared holder rather than a parameter because the theme is applied in
 * several roots (the app, the desktop window chrome and its lyric window, the Android permission
 * dialog), and all of them have to agree.
 */
object ThemePreferences {
    private val _mode = MutableStateFlow(ThemeMode.System)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(false)
    /** Android 12+ wallpaper colours in place of the app's own scheme. */
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    fun setMode(mode: ThemeMode) {
        _mode.value = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        _dynamicColor.value = enabled
    }
}
