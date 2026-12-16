// From RedefineNCM_KMP@8c2cc52 (lyric/LyricStateOverlay), adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveLoadingState
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveStatePanel
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveStateTone
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.contentAccentPalette
import com.redstar.redefinencm.lyrics.LyricsState
import com.leejlredstar.redefinencm.kmp.ui.theme.DarkColors

@Composable
internal fun BoxScope.LyricStateOverlay(
    state: LyricsState,
    hasMedia: Boolean,
    onRetry: () -> Unit,
) {
    // The lyric page is dark whatever the app theme is; its panels follow the page.
    MaterialTheme(colorScheme = DarkColors) {
        LyricStateOverlayPanels(state, hasMedia, onRetry)
    }
}

@Composable
private fun BoxScope.LyricStateOverlayPanels(
    state: LyricsState,
    hasMedia: Boolean,
    onRetry: () -> Unit,
) {
    val statePalette = contentAccentPalette(MaterialTheme.colorScheme.primaryContainer)
    val stateModifier = Modifier
        .align(Alignment.Center)
        .padding(horizontal = 32.dp)
    when {
        !hasMedia -> ExpressiveStatePanel(
            title = strings.nothingPlayingYet,
            message = strings.lyricsAppearHere,
            icon = AppIcons.MusicNote,
            accentPalette = statePalette,
            modifier = stateModifier,
        )
        state == LyricsState.Loading -> ExpressiveLoadingState(
            label = strings.loadingLyrics,
            accentColor = statePalette.accent,
            modifier = stateModifier,
        )
        state == LyricsState.Failed -> ExpressiveStatePanel(
            title = strings.lyricsLoadFailed,
            message = strings.lyricsRequestFailed,
            icon = AppIcons.Refresh,
            tone = ExpressiveStateTone.Error,
            accentPalette = statePalette,
            actionLabel = strings.retry,
            onAction = onRetry,
            modifier = stateModifier,
        )
        // Not an error: nothing failed, so there is nothing to retry.
        else -> ExpressiveStatePanel(
            title = strings.noLyrics,
            message = strings.songHasNoLyrics,
            icon = AppIcons.FormatQuote,
            accentPalette = statePalette,
            modifier = stateModifier,
        )
    }
}
