/*
 * Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.
 * Adapted from RedSTARO/RedefineNCM_KMP: LandscapeNowPlayingLyrics and PlaybackAmllViewport.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.AmllLyricAccessibilityLabels
import com.redstar.redefinencm.amll.AmllLyricDocument
import com.redstar.redefinencm.amll.AmllLyricViewport
import com.redstar.redefinencm.amll.calculateAmllLyricVisualParameters
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import kotlin.math.abs

private val lyricLabels = AmllLyricAccessibilityLabels(
    lyrics = "同步歌词",
    currentLyric = "当前歌词",
    seekToLyric = "跳转到这一句",
    translation = { "翻译：$it" },
    pronunciation = { "读音：$it" },
    backingVocal = { "和声：$it" },
    currentAnnouncement = { "当前歌词：$it" },
)

/** One clock and one already parsed document, regardless of which pane is active. */
@Composable
internal fun LyricsPane(
    player: PlayerPlayback,
    lyrics: LyricsState,
    onRetry: () -> Unit,
    modifier: Modifier,
    onInteraction: (() -> Unit)? = null,
) {
    val position = player.position
    val synchronized by remember(position) { derivedStateOf { position.value != null } }
    val timed = (lyrics as? LyricsState.Timed)?.document?.takeIf { it.groups.isNotEmpty() }
    if (timed != null && synchronized) {
        // AMLL discriminates line taps, inertial scroll and true background taps itself.
        // Never put a second click detector above its pointer input.
        SyncedLyrics(player, timed, onInteraction ?: {}, modifier.clipToBounds())
        return
    }
    val reveal = if (onInteraction == null) Modifier else Modifier.pointerInput(onInteraction) {
        detectTapGestures(onTap = { onInteraction() })
    }
    val lines = remember(lyrics) {
        when {
            lyrics is LyricsState.Plain -> lyrics.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            timed != null -> timed.lines.map { line ->
                listOfNotNull(line.mainText, line.translatedText, line.romanText)
                    .filter { it.isNotBlank() }.joinToString("\n")
            }
            else -> emptyList()
        }
    }
    if (lines.isNotEmpty()) {
        // No time base (or no timed source): present the text without a pretend first active line.
        LazyColumn(
            modifier = modifier.then(reveal),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text("未同步歌词", style = MaterialTheme.typography.labelLarge, color = player.colors.secondary)
            }
            items(lines) { text ->
                Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        Box(modifier.then(reveal), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (lyrics == LyricsState.Loading && player.motion) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = player.colors.accent, strokeWidth = 3.dp)
                }
                Text(
                    text = when (lyrics) {
                        LyricsState.Failed -> "歌词加载失败"
                        LyricsState.Loading -> "正在加载歌词"
                        else -> "暂无歌词"
                    },
                    color = player.colors.ink,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (lyrics == LyricsState.Failed) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = player.colors.accent, contentColor = player.colors.onAccent,
                        ),
                    ) { Text("重试") }
                }
            }
        }
    }
}

@Composable
private fun SyncedLyrics(
    player: PlayerPlayback,
    document: AmllLyricDocument,
    onInteraction: () -> Unit,
    modifier: Modifier,
) {
    val position = player.position
    val anchor = player.snapshot.sample.clock
    val selection = player.snapshot.selection
    val key = remember(selection) { "${selection.session}:${selection.occurrence}:${selection.mediaId}" }
    // An already-running track may be many minutes past the last host callback on entry.
    // Only the renderer subscribes to position frames, not this pane's composition.
    val sample = remember(anchor, position) {
        Snapshot.withoutReadObservation { position.value } ?: anchor.positionMs ?: 0L
    }
    val timeline = remember(position) { derivedStateOf { position.value ?: 0L } }
    var previous by remember { mutableStateOf(anchor) }
    var seekGeneration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(anchor) {
        // Mark a discontinuity only after the session confirms it. Normal samples must not
        // repeatedly snap AMLL back to the active line while the user is browsing the text.
        val expected = previous.positionAt(anchor.sampledAtMs ?: 0L, player.duration, visible = true)
        val current = anchor.positionMs
        if (current != null && expected != null && abs(current - expected) > 750L) seekGeneration++
        previous = anchor
    }
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val height = maxHeight
        if (width <= 0.dp || height <= 0.dp) return@BoxWithConstraints
        val parameters = remember(width, height, player.motion) {
            calculateAmllLyricVisualParameters(
                viewportWidthDp = width.value,
                viewportHeightDp = height.value,
                reducedMotion = !player.motion,
                maxBaseFontSizeDp = if (width <= height) 36f else Float.POSITIVE_INFINITY,
            )
        }
        AmllLyricViewport(
            document = document,
            mediaId = key,
            sampledPositionMs = sample,
            positionState = timeline,
            isPlaying = player.playing,
            parameters = parameters,
            androidPresentation = true,
            seekGeneration = seekGeneration,
            accessibility = lyricLabels,
            seekEnabled = Action.SEEK in player.snapshot.commands,
            onSeek = { id, target -> if (id == key) player.send(Action.SEEK, target) },
            onInteraction = onInteraction,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
