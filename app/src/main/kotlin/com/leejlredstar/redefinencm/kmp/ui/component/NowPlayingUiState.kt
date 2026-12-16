// RedefineNCM_KMP@8c2cc52 ui/component/NowPlayingUiState.kt, 2026-12-15; AGPL-3.0-only.
// The host advertises transport commands, not KMP account, queue or provider state.
package com.leejlredstar.redefinencm.kmp.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.leejlredstar.redefinencm.kmp.player.MediaInfo
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer

@Immutable
internal data class NowPlayingUiState(
    val media: MediaInfo?,
    val isPlaying: Boolean,
    val position: Long,
    val duration: Long,
    val canSeek: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
    val canToggle: Boolean,
) {
    val hasMedia: Boolean get() = media != null

    /** A player that has not reported a duration yet still knows one from the queue metadata. */
    val totalDuration: Long
        get() = duration.takeIf { it > 0L }
            ?: media?.duration?.takeIf { it > 0L }
            ?: 0L

    /** Some backends report a negative position between selecting and opening a track. */
    val safePosition: Long get() = position.coerceAtLeast(0L)

    val progress: Float
        get() = if (totalDuration > 0L) {
            (safePosition.toDouble() / totalDuration.toDouble()).coerceIn(0.0, 1.0).toFloat()
        } else {
            0f
        }
}

@Composable
internal fun rememberNowPlayingUiState(player: PlatformPlayer): NowPlayingUiState {
    val media by player.currentMedia
    val isPlaying by player.isPlaying
    val position by player.position
    val duration by player.duration
    return remember(player, position, player.canSeek) {
        NowPlayingUiState(media, isPlaying, position, duration,
            player.canSeek, player.canPrevious, player.canNext, player.canToggle)
    }
}
