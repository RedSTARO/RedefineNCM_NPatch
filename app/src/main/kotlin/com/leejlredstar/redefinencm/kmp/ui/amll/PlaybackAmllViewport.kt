/*
 * Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.
 * From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.AmllLyricAccessibilityLabels
import com.redstar.redefinencm.amll.AmllLyricDocument
import com.redstar.redefinencm.amll.AmllLyricViewport
import com.redstar.redefinencm.amll.AmllLyricVisualParameters
import com.leejlredstar.redefinencm.kmp.i18n.AppStrings
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import kotlin.math.abs

/** The same renderer and playback clock for the full-lyric page and the inline pane. */
@Composable
internal fun PlaybackAmllViewport(
    document: AmllLyricDocument,
    mediaId: String,
    player: PlatformPlayer,
    parameters: AmllLyricVisualParameters,
    androidPresentation: Boolean,
    modifier: Modifier = Modifier,
    onInteraction: () -> Unit = {},
) {
    val timeline = player.timeline
    val occurrence by player.playbackOccurrence
    val selection = remember(mediaId, occurrence) { "$occurrence:$mediaId" }
    val presentationPosition = remember(timeline) { derivedStateOf { timeline.value ?: 0L } }
    var seekGeneration by remember(selection) { mutableLongStateOf(0L) }
    // The native timer supplies the actual seek position, including any host-side snapping.
    val sample = remember(selection, timeline, seekGeneration) {
        Snapshot.withoutReadObservation { presentationPosition.value }
    }
    LaunchedEffect(selection, timeline) {
        var previous = timeline.value
        snapshotFlow { timeline.value }.collect { current ->
            val last = previous
            if (last != null && current != null && (current < last || abs(current - last) > 2_000L)) seekGeneration++
            previous = current
        }
    }
    val language = strings
    val accessibility = remember(language) { language.amllAccessibilityLabels() }
    AmllLyricViewport(
        document = document,
        mediaId = selection,
        sampledPositionMs = sample,
        positionState = presentationPosition,
        isPlaying = player.isPlaying.value,
        parameters = parameters,
        androidPresentation = androidPresentation,
        seekGeneration = seekGeneration,
        accessibility = accessibility,
        seekEnabled = player.canSeek,
        onSeek = { id, target ->
            if (id == selection && player.currentMedia.value?.id == mediaId && player.canSeek) player.seekTo(target)
        },
        onInteraction = onInteraction,
        modifier = modifier,
    )
}

internal fun AppStrings.amllAccessibilityLabels() = AmllLyricAccessibilityLabels(
    lyrics = lyricsA11yTitle,
    currentLyric = lyricsA11yCurrent,
    seekToLyric = lyricsA11ySeek,
    translation = ::lyricsA11yTranslation,
    pronunciation = ::lyricsA11yPronunciation,
    backingVocal = ::lyricsA11yBackingVocal,
    currentAnnouncement = ::lyricsA11yAnnouncement,
)

/** Lyrics without timing remain readable, without highlighting or a fake seek target. */
@Composable
internal fun UntimedLyrics(
    lines: List<String>,
    palette: ContentAccentPalette,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "untimed-note") {
            Text(
                text = strings.lyricsUntimedNote,
                color = palette.secondaryOnQuietContainer,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        itemsIndexed(lines) { _, line ->
            Text(
                text = line,
                color = palette.onPageEnd,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
