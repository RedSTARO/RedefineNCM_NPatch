// RedefineNCM_KMP@8c2cc52 player/PlatformPlayer.kt:151-160, 2026-12-15; AGPL-3.0-only.
package com.leejlredstar.redefinencm.kmp.player

import android.graphics.Bitmap

data class MediaInfo(
    val id: String,
    val title: String,
    val artist: String,
    val albumTitle: String = "",
    val artworkUri: String = "",
    val placeholderUri: String = "",   // redefinencm://playbackPlaceHolder?id=xxx
    val duration: Long = 0,
    val sourceId: String = "",
    val artwork: Bitmap? = null,
)
