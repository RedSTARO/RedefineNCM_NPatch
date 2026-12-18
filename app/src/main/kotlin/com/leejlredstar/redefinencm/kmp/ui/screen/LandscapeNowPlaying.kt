/*
 * Copyright (c) 2026 RedefineNCM KMP contributors.
 * SPDX-License-Identifier: AGPL-3.0-only
 * Source: RedSTARO/RedefineNCM_KMP@8c2cc52, shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/screen/LandscapeNowPlaying.kt
 * Modified 2026-12-15 for NPatch: bind session controls and omit unsupported service and volume actions.
 * Modified 2026-12-16: expose native playback actions on the deck and lyric footer.
 */
package com.leejlredstar.redefinencm.kmp.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveLayout
import com.leejlredstar.redefinencm.kmp.ui.component.NowPlayingUiState
import com.leejlredstar.redefinencm.kmp.ui.component.PlayModeButton
import com.leejlredstar.redefinencm.kmp.ui.component.formatPlaybackClock
import com.leejlredstar.redefinencm.kmp.ui.component.inPlaybackPane
import com.leejlredstar.redefinencm.kmp.ui.component.rememberSeekDragState
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.icon.LandscapePlayerIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette
import com.redstar.redefinencm.lyrics.LyricsState

private val PlayerWhite = Color.White
private val SecondaryWhite = Color.White.copy(alpha = 0.78f)
private val PlayerButtonSize = ExpressiveLayout.MinimumTouchTarget
private val LandscapeThumbnailSize = 68.dp

/** A single edge-to-edge scene. The footer and deck stay put while the words scroll. */
@Composable
internal fun LandscapeNowPlayingLayout(
    panes: LandscapePlayerPanes,
    safeOrigin: IntOffset,
    lyricViewport: IntRect,
    player: PlatformPlayer,
    onBack: () -> Unit,
    onOpenLyrics: () -> Unit,
    hasMedia: Boolean,
    palette: ContentAccentPalette,
    artwork: @Composable (Modifier) -> Unit,
    controls: @Composable (scale: Float, compact: Boolean, thumbnail: (@Composable () -> Unit)?) -> Unit,
    lyrics: @Composable (topOverlap: Dp, modifier: Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.inPlaybackPane(panes.deck.translate(safeOrigin))) {
            val height = maxHeight
            val compact = height < 430.dp
            val shallow = height < 320.dp
            val scale = (height.value / 768f).coerceIn(0.78f, 1.15f)
            // Reserve the top-left arrow's height, including above short-window thumbnails.
            val top = (height * 0.10f).coerceIn(PlayerButtonSize, 92.dp)
            val bottom = (height * 0.025f).coerceIn(4.dp, 24.dp)
            val deckWidth = landscapeDeckWidth(maxWidth, height)
            val footer = PlayerButtonSize
            BoxWithConstraints(
                Modifier.padding(top = top, bottom = bottom + footer).width(deckWidth).fillMaxSize(),
            ) {
                val availableHeight = constraints.maxHeight
                val scroll = rememberScrollState()
                val scrollModifier = Modifier.fillMaxWidth().verticalScroll(scroll)
                if (shallow) {
                    // This still leaves a useful square cover at split-screen heights; keeping
                    // it above the controls would reduce it to a few pixels or hide it entirely.
                    Column(scrollModifier) {
                        controls(scale, compact) { artwork(Modifier.size(LandscapeThumbnailSize)) }
                    }
                } else {
                    Layout(
                        modifier = scrollModifier,
                        content = {
                            Box { artwork(Modifier.fillMaxSize()) }
                            Column {
                                controls(scale, compact, null)
                            }
                        },
                    ) { (cover, deck), bounds ->
                        val measuredDeck = deck.measure(Constraints.fixedWidth(bounds.maxWidth))
                        val gap = (if (compact) 12.dp else 26.dp * scale).roundToPx()
                        val coverSize = landscapeCoverSize(bounds.maxWidth, availableHeight, measuredDeck.height, gap)
                        val coverPlaceable = if (coverSize > 0) {
                            cover.measure(Constraints.fixed(coverSize, coverSize))
                        } else null
                        val deckY = if (coverPlaceable == null) 0 else coverSize + gap
                        layout(bounds.maxWidth, deckY + measuredDeck.height) {
                            coverPlaceable?.placeRelative((bounds.maxWidth - coverSize) / 2, 0)
                            measuredDeck.placeRelative(0, deckY)
                        }
                    }
                }
            }
        }
        val density = LocalDensity.current
        val lyricPaneHeight = with(density) { panes.lyrics.height.toDp() }
        val bottom = (lyricPaneHeight * 0.025f).coerceIn(4.dp, 24.dp)
        val topOverlap = with(density) { (panes.lyrics.top - lyricViewport.top).toDp() }
        // Timed lyrics roll behind the footer. A final plain line or Retry must scroll clear of it.
        val timeline = player.timeline
        val hasPosition by remember(timeline) { derivedStateOf { timeline.value != null } }
        val viewport = if (player.lyrics is LyricsState.Timed && hasPosition) lyricViewport else {
            val footer = with(density) { (PlayerButtonSize + bottom).roundToPx() }
            lyricViewport.copy(bottom = panes.lyrics.bottom - footer)
        }
        lyrics(topOverlap, Modifier.inPlaybackPane(viewport.translate(safeOrigin)))
        Box(Modifier.inPlaybackPane(panes.lyrics.translate(safeOrigin))) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LandscapeIconButton(
                    icon = LandscapePlayerIcons.Lyrics,
                    label = strings.openLyrics,
                    onClick = onOpenLyrics,
                    enabled = hasMedia,
                    size = 28.dp,
                    tint = PlayerWhite.copy(alpha = 0.9f),
                )
                LandscapeIconButton(
                    icon = LandscapePlayerIcons.Queue,
                    label = strings.queue,
                    onClick = player::openQueue,
                    enabled = player.canOpenQueue,
                    size = 21.dp,
                    tint = SecondaryWhite,
                )
                LandscapeIconButton(
                    icon = AppIcons.Comment,
                    label = strings.comments,
                    onClick = player::openComments,
                    enabled = player.canComment,
                    size = 24.dp,
                    tint = SecondaryWhite,
                )
            }
        }
        CollapsePlayerButton(
            onClick = onBack,
            palette = palette,
            tight = true,
            modifier = Modifier.inPlaybackPane(panes.collapse.translate(safeOrigin)),
        )
    }
}

@Composable
internal fun LandscapeTrackControls(
    player: PlatformPlayer,
    state: NowPlayingUiState,
    scale: Float,
    short: Boolean,
    onSeek: (Long) -> Unit,
    onOpenOriginal: (() -> Unit)?,
    thumbnail: (@Composable () -> Unit)? = null,
    title: @Composable (scale: Float, modifier: Modifier) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (thumbnail != null) Box(Modifier.padding(end = 12.dp)) { thumbnail() }
        title(scale, Modifier.weight(1f))
        LandscapeTrackMenu(state, player::openSettings, onOpenOriginal)
    }
    key(state.media?.id) { LandscapePlaybackProgress(state, onSeek) }
    LandscapeTransport(state, scale, short, player, onOpenOriginal.takeIf { player.waitingForSession })
}

@Composable
private fun LandscapeTrackMenu(
    state: NowPlayingUiState,
    onSettings: () -> Unit,
    onOpenOriginal: (() -> Unit)?,
) {
    var expanded by remember(state.media?.id) { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(PlayerButtonSize),
            colors = landscapeButtonColors(SecondaryWhite),
        ) {
            Box(Modifier.size(28.dp).background(PlayerWhite.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(LandscapePlayerIcons.More, strings.moreActions, Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(strings.settings) },
                leadingIcon = { Icon(AppIcons.Settings, null) },
                onClick = { expanded = false; onSettings() },
            )
            if (onOpenOriginal != null) {
                DropdownMenuItem(
                    text = { Text(strings.openOriginal) },
                    leadingIcon = { Icon(AppIcons.OpenInNew, null) },
                    onClick = { expanded = false; onOpenOriginal() },
                )
            }
        }
    }
}

@Composable
private fun LandscapeTransport(
    state: NowPlayingUiState,
    scale: Float,
    short: Boolean,
    player: PlatformPlayer,
    waitingFallback: (() -> Unit)?,
) {
    val height = maxOf(PlayerButtonSize, (if (short) 56.dp else 72.dp) * scale)
    val small = 20.dp * scale
    if (waitingFallback != null) {
        Text(strings.waitingForSession, Modifier.fillMaxWidth(), color = PlayerWhite,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = height),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayModeButton(
            player = player,
            modifier = Modifier.size(PlayerButtonSize),
            colors = landscapeToggleColors(),
            iconSize = small,
        )
        // Waiting replaces only transport. Mode and favorite are player-page actions, not
        // MediaController commands, and must keep their slots even on the narrowest deck.
        if (waitingFallback != null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                FilledTonalButton(onClick = waitingFallback,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    Text(strings.openOriginal, textAlign = TextAlign.Center)
                }
            }
        } else {
            LandscapeIconButton(LandscapePlayerIcons.Previous, strings.previous, player::seekToPrevious, state.canPrevious, 34.dp * scale)
            LandscapeIconButton(
                if (state.isPlaying) LandscapePlayerIcons.Pause else LandscapePlayerIcons.Play,
                if (state.isPlaying) strings.pause else strings.play,
                player::togglePlayPause,
                state.canToggle,
                46.dp * scale,
            )
            LandscapeIconButton(LandscapePlayerIcons.Next, strings.next, player::seekToNext, state.canNext, 34.dp * scale)
        }
        LandscapeToggle(
            if (player.isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
            if (player.isFavorite) strings.liked else strings.like,
            player.isFavorite, player.canFavorite, small, { player.favorite() },
        )
    }
}

@Composable
private fun LandscapeToggle(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    size: Dp,
    onCheckedChange: (Boolean) -> Unit,
) {
    IconToggleButton(
        checked = selected,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = Modifier.size(PlayerButtonSize),
        colors = landscapeToggleColors(),
    ) { Icon(icon, label, Modifier.size(size)) }
}

@Composable
private fun landscapeToggleColors() = IconButtonDefaults.iconToggleButtonColors(
    contentColor = SecondaryWhite,
    checkedContentColor = PlayerWhite,
    checkedContainerColor = PlayerWhite.copy(alpha = 0.15f),
    disabledContentColor = PlayerWhite.copy(alpha = 0.28f),
)

@Composable
private fun LandscapeIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    size: Dp,
    tint: Color = PlayerWhite,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(PlayerButtonSize),
        colors = landscapeButtonColors(tint),
    ) { Icon(icon, label, Modifier.size(size)) }
}

@Composable
private fun landscapeButtonColors(tint: Color) = IconButtonDefaults.iconButtonColors(
    contentColor = tint,
    disabledContentColor = PlayerWhite.copy(alpha = 0.28f),
)

@Composable
private fun LandscapePlaybackProgress(state: NowPlayingUiState, onSeek: (Long) -> Unit) {
    val seek = rememberSeekDragState(state.media?.id)
    val duration = state.totalDuration
    val elapsed = seek.positionFor(state.safePosition, duration)
    Box(Modifier.fillMaxWidth()) {
        LandscapeSlider(
            value = seek.progressFor(state.progress),
            label = strings.playbackPosition,
            enabled = state.canSeek && duration > 0L,
            onValueChange = seek::preview,
            onValueChangeFinished = { if (seek.isDragging) seek.commit(duration)?.let(onSeek) },
            modifier = Modifier.fillMaxWidth(),
            trackBias = -6.dp,
        )
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum", letterSpacing = 0.sp)
            Text(formatPlaybackClock(elapsed), Modifier.weight(1f, fill = false), color = SecondaryWhite,
                style = timeStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatPlaybackClock(duration), Modifier.weight(1f, fill = false), color = SecondaryWhite,
                style = timeStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Keep Material's slider input, arrows and accessibility, while drawing the reference's slim rails. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LandscapeSlider(
    value: Float,
    label: String,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    trackBias: Dp = 0.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val focused by interaction.collectIsFocusedAsState()
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.height(PlayerButtonSize).semantics { contentDescription = label },
        thumb = {},
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(PlayerButtonSize)) {
                val thickness = if (dragged || focused) 6.dp.toPx() else 4.dp.toPx()
                val y = (size.height - thickness) / 2f + trackBias.toPx()
                val corner = CornerRadius(thickness / 2f)
                drawRoundRect(PlayerWhite.copy(alpha = if (enabled) 0.24f else 0.12f),
                    topLeft = Offset(0f, y), size = Size(size.width, thickness), cornerRadius = corner)
                val fill = size.width * state.value.coerceIn(0f, 1f)
                if (fill > 0f) {
                    val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - fill
                    drawRoundRect(PlayerWhite.copy(alpha = if (dragged || focused) 0.99f else 0.76f),
                        topLeft = Offset(start, y), size = Size(fill, thickness), cornerRadius = corner)
                }
            }
        },
    )
}
