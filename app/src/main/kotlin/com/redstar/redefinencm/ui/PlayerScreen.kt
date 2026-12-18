// PlaybackRoute from RedefineNCM_KMP@8c2cc52 App.kt:1282-1304, adapted 2026-12-15.
// SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.rememberHostPlayer
import com.leejlredstar.redefinencm.kmp.ui.amll.NativeAmllScreen
import com.leejlredstar.redefinencm.kmp.ui.screen.NowPlayingScreen
import com.leejlredstar.redefinencm.kmp.ui.theme.FollowArtworkTheme
import com.leejlredstar.redefinencm.kmp.ui.theme.LocalReducedMotion
import com.leejlredstar.redefinencm.kmp.ui.theme.PlaybackPresentationTheme
import com.redstar.redefinencm.PageAction
import com.redstar.redefinencm.PageButtons
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot

@Composable
internal fun PlayerScreen(
    snapshot: TrackSnapshot,
    artwork: Bitmap?,
    lyrics: LyricsState,
    position: State<Long?>,
    fullLyrics: Boolean,
    motion: Boolean,
    showLyrics: Boolean,
    onFullLyrics: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onRetry: () -> Unit,
    onAction: (Selection, Action, Long?) -> Unit,
    modifier: Modifier = Modifier,
    onOriginal: (() -> Unit)? = null,
    buttons: PageButtons? = null,
    onPageAction: (PageAction) -> Unit = {},
) {
    // Keep the stale-command guard outside key(): it must see the latest occurrence even on A→B→A.
    val animate = motion && !LocalReducedMotion.current
    val player = rememberHostPlayer(snapshot, artwork, position, onAction, lyrics, animate, showLyrics,
        onSettings, onOriginal, onRetry, buttons, onPageAction)
    val expanded = fullLyrics && showLyrics
    FollowArtworkTheme(player.artwork, snapshot.sample.media != null)
    Box(modifier.fillMaxSize().semantics { paneTitle = if (expanded) strings.lyrics else strings.nowPlaying }) {
        CompositionLocalProvider(LocalReducedMotion provides !animate) {
            PlaybackPresentationTheme {
                if (expanded) {
                    // Keep the lyrics scene open, including the island's expanded/collapsed
                    // choice. Only the lyric content and its track-bound gestures are replaced.
                    key(snapshot.selection.session) {
                        NativeAmllScreen(onBack = { onFullLyrics(false) }, player = player)
                    }
                } else {
                    key(snapshot.selection) {
                        NowPlayingScreen(onBack = onClose, onOpenLyrics = { onFullLyrics(true) }, player = player)
                    }
                }
            }
        }
    }
}
