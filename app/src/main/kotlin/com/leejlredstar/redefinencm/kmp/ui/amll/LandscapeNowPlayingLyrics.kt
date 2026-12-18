// From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.calculateAmllLyricVisualParameters
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette

/** Host the full-lyric page's viewport in just the right pane, under no transport overlay. */
@Composable
internal fun LandscapeNowPlayingLyrics(
    player: PlatformPlayer,
    mediaId: String?,
    androidPresentation: Boolean,
    reducedMotion: Boolean,
    palette: ContentAccentPalette,
    topOverlap: Dp,
    modifier: Modifier = Modifier,
) {
    val (state, document, untimedLines) = rememberPlaybackLyrics(player, mediaId)
    BoxWithConstraints(modifier.fillMaxSize()) {
        when {
            untimedLines.isNotEmpty() -> key(mediaId, player.playbackOccurrence.value) {
                UntimedLyrics(
                    lines = untimedLines,
                    palette = palette,
                    // Start below the system icons, but let the lines scroll behind them.
                    contentPadding = PaddingValues(
                        start = 20.dp, top = 12.dp + topOverlap, end = 20.dp, bottom = 12.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            mediaId != null && document.groups.isNotEmpty() -> {
                val width = maxWidth
                val height = maxHeight
                val parameters = remember(width, height, reducedMotion) {
                    calculateAmllLyricVisualParameters(
                        viewportWidthDp = width.value,
                        viewportHeightDp = height.value,
                        reducedMotion = reducedMotion,
                    )
                }
                PlaybackAmllViewport(
                    document = document,
                    mediaId = mediaId,
                    player = player,
                    parameters = parameters,
                    androidPresentation = androidPresentation,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                // The empty/loading/error UI is not scrollable lyric content; keep it below the bar.
                Box(
                    Modifier.fillMaxSize().padding(top = topOverlap),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        LyricStateOverlay(
                            state = state,
                            selection = player.selection,
                            hasMedia = mediaId != null,
                            onRetry = {
                                if (mediaId != null && player.currentMedia.value?.id == mediaId) player.retry()
                            },
                        )
                    }
                }
            }
        }
    }
}
