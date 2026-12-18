// From RedefineNCM_KMP@8c2cc52 (lyric/LyricStateOverlay), adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveStatePanel
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveStateTone
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.DarkColors
import com.leejlredstar.redefinencm.kmp.ui.theme.contentAccentPalette
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Selection
import kotlinx.coroutines.delay

internal const val LyricWaitHintDelayMs = 1_500L

@Composable
internal fun BoxScope.LyricStateOverlay(
    state: LyricsState,
    selection: Selection,
    hasMedia: Boolean,
    onRetry: () -> Unit,
) {
    // The lyric page is dark whatever the app theme is; its panels follow the page.
    MaterialTheme(colorScheme = DarkColors) {
        LyricStateOverlayPanels(state, selection, hasMedia, onRetry)
    }
}

@Composable
private fun BoxScope.LyricStateOverlayPanels(
    state: LyricsState,
    selection: Selection,
    hasMedia: Boolean,
    onRetry: () -> Unit,
) {
    val stateModifier = Modifier
        .align(Alignment.Center)
        .padding(horizontal = 32.dp)
    if (hasMedia && state == LyricsState.Loading) {
        // This branch leaves immediately on completion or a new selection. Keep the lyric
        // pane quiet on ordinary switches, and never keep the previous song's lines on screen.
        var showHint by remember(selection) { mutableStateOf(false) }
        LaunchedEffect(selection) {
            delay(LyricWaitHintDelayMs)
            showHint = true
        }
        if (showHint) Text(
            text = strings.loadingLyrics,
            modifier = stateModifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        return
    }
    val statePalette = contentAccentPalette(MaterialTheme.colorScheme.primaryContainer)
    when {
        !hasMedia -> ExpressiveStatePanel(
            title = strings.nothingPlayingYet,
            message = strings.lyricsAppearHere,
            icon = AppIcons.MusicNote,
            accentPalette = statePalette,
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
