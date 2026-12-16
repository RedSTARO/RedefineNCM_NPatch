// RedefineNCM_KMP@8c2cc52 (ui/theme/Theme.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.rememberReducedMotionEnabled

/** Shared by custom controls so a long list does not install one platform observer per row. */
internal val LocalReducedMotion = staticCompositionLocalOf { false }

/** Keep Material components on their component-specific corner scale. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

private val PlaybackShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(28.dp),
    large = RoundedCornerShape(40.dp),
    extraLarge = RoundedCornerShape(52.dp),
)

/** Keep the original player silhouettes and text scale without changing the active palette. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaybackPresentationTheme(content: @Composable () -> Unit) {
    val typography = MaterialTheme.typography
    MaterialExpressiveTheme(
        colorScheme = MaterialTheme.colorScheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = PlaybackShapes,
        typography = remember(typography) { playbackTypography(typography) },
        content = content,
    )
}

/**
 * RedefineNCM Material 3 Expressive theme, used on all platforms (Android, iOS, Desktop, Web).
 *
 * Uses [MaterialExpressiveTheme] (not plain `MaterialTheme`), so every Material component
 * inherits the expressive [MotionScheme] (physics-based animation specs) in addition to the
 * expressive color/shape/type scales defined here.
 *
 * Light or dark follows [ThemePreferences] (the system's setting unless the user picked one).
 *
 * The scheme itself is generated from the cover that is playing (see [artworkColorScheme]). The
 * app has no brand colour; before anything has played the scheme is grey. Android 12+ wallpaper
 * colours take over when the user turns them on, so the choice is between the wallpaper's colour
 * and the cover's.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RedefineNCMTheme(
    /** Forces light or dark; null follows the user's choice in [ThemePreferences]. */
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val mode by ThemePreferences.mode.collectAsState()
    val useDynamicColor by ThemePreferences.dynamicColor.collectAsState()
    val dark = darkTheme ?: when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val dynamicScheme = if (useDynamicColor) rememberDynamicColorScheme(dark) else null
    val reducedMotion = rememberReducedMotionEnabled()
    val motionScheme = remember { MotionScheme.expressive() }
    // Use a lazy branch: wallpaper mode must not subscribe to the artwork seed or start its
    // animations. An unavailable platform scheme still falls back to the artwork theme.
    val scheme = resolveAppColorScheme(dynamicScheme) {
        rememberAnimatedArtworkScheme(dark, reducedMotion, motionScheme)
    }
    val fontFamily = LocalPreloadedFontFamily.current ?: FontFamily.Default
    val typography = remember(fontFamily) {
        expressiveTypography(fontFamily, LocaleList("zh-CN"))
    }
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = motionScheme,
            shapes = ExpressiveShapes,
            typography = typography,
            content = content,
        )
    }
}

internal inline fun resolveAppColorScheme(dynamicScheme: ColorScheme?, artwork: () -> ColorScheme): ColorScheme =
    dynamicScheme ?: artwork()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberAnimatedArtworkScheme(dark: Boolean, reducedMotion: Boolean, motionScheme: MotionScheme): ColorScheme {
    val seed by ArtworkTheme.seed.collectAsState()
    val animatedSeed by animateColorAsState(
        targetValue = seed ?: NeutralSchemeSeed,
        animationSpec = if (reducedMotion) snap() else motionScheme.defaultEffectsSpec(),
        label = "artworkSchemeSeed",
    )
    return remember(animatedSeed, seed == null, dark) {
        artworkColorScheme(seed = animatedSeed.takeIf { seed != null }, dark = dark)
    }
}
