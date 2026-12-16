// RedefineNCM_KMP@8c2cc52 (ui/theme/ArtworkTheme.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.theme

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** App.kt's chrome colour binding, using the decoded session cover instead of a URI. */
@Composable
internal fun FollowArtworkTheme(artwork: Bitmap?, hasMedia: Boolean) {
    LaunchedEffect(artwork, hasMedia) {
        val rawChromeAccent = if (hasMedia && artwork != null) {
            withContext(Dispatchers.Default) { themeColorFromBitmap(artwork)?.let { Color(it) } }
        } else null
        ArtworkTheme.follow(rawChromeAccent, hasMedia)
    }
}

/**
 * The colour the whole app is drawn from: the accent of the cover that is playing.
 *
 * A holder rather than a parameter for the same reason [ThemePreferences] is one: the theme is
 * applied at each platform's entry point, above everything that knows what is playing, and the
 * scheme has to be the same in the app, the desktop window chrome and its lyric window.
 *
 * Null until a cover has been read, which is when the scheme is grey.
 */
object ArtworkTheme {
    private val _seed = MutableStateFlow<Color?>(null)
    val seed: StateFlow<Color?> = _seed.asStateFlow()

    fun setSeed(color: Color?) {
        _seed.value = color
    }

    /**
     * Follows the player: [extracted] is the accent read from the current track's cover, or null
     * while that cover has not been read.
     *
     * A track whose cover is still loading keeps the colour that was there. Dropping to grey
     * between two covers would flash the whole app at every track change. Only a player with
     * nothing in it returns the app to grey.
     */
    fun follow(extracted: Color?, hasMedia: Boolean) {
        when {
            extracted != null -> _seed.value = extracted
            !hasMedia -> _seed.value = null
        }
    }
}
