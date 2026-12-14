/*
 * Copyright (c) 2026 RedefineNCM KMP contributors.
 * Adapted from RedSTARO/RedefineNCM_KMP: NowPlayingScreen and LandscapeNowPlayingLayout.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.rememberReducedMotionEnabled
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport

internal fun isWidePlayer(width: Dp, height: Dp): Boolean =
    width >= 560.dp && height >= 250.dp && width >= height * 1.25f

/** Keep each callback bound to what was on screen; the port rechecks this exact selection. */
internal class PlayerPlayback(
    val snapshot: TrackSnapshot,
    val artwork: Bitmap?,
    val position: State<Long?>,
    val motion: Boolean,
    val colors: PlayerColors,
    private val onAction: (Selection, Action, Long?) -> Unit,
) {
    val media = snapshot.sample.media
    val playing = snapshot.sample.clock.transport == Transport.PLAYING
    val duration = media?.durationMs?.takeIf { it > 0L }
    val title = media?.title?.takeIf(String::isNotBlank)
    val artist = media?.artist?.takeIf(String::isNotBlank)
    val album = media?.album?.takeIf(String::isNotBlank)

    fun send(action: Action, targetMs: Long? = null) {
        if (!snapshot.accepts(action, targetMs)) return
        if (action == Action.SEEK && position.value == null) return
        onAction(snapshot.selection, action, targetMs)
    }
}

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
) {
    val animate = motion && !rememberReducedMotionEnabled()
    val expanded = fullLyrics && showLyrics
    val latestSnapshot by rememberUpdatedState(snapshot)
    val latestAction by rememberUpdatedState(onAction)
    BoxWithConstraints(modifier.fillMaxSize().semantics { paneTitle = if (expanded) "歌词" else "正在播放" }) {
        val wide = showLyrics && isWidePlayer(maxWidth, maxHeight)
        val immersive = wide || expanded
        // A -> B -> A must not reuse the first A's scroll, tint, pending seek or lyric timeline.
        key(snapshot.selection) {
            val cover = artwork?.takeUnless { it.isRecycled || snapshot.sample.media == null }
            val colors = rememberPlayerColors(cover, immersive, animate)
            val player = PlayerPlayback(snapshot, cover, position, animate, colors) { selection, action, target ->
                // A pressed button or a cancelled slider may complete as the tree is being replaced.
                val current = latestSnapshot
                if (selection == current.selection && current.accepts(action, target)) {
                    latestAction(selection, action, target)
                }
            }
            PlayerBackdrop(player, immersive, Modifier.fillMaxSize())
            CompositionLocalProvider(LocalContentColor provides colors.ink) {
                val safe = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                if (expanded) {
                    FullLyricsScreen(player, lyrics, onRetry, { onFullLyrics(false) }, safe)
                } else {
                    NowPlaying(
                        player, lyrics, wide, onClose, onSettings, onRetry,
                        onOpenLyrics = if (showLyrics && player.media != null) ({ onFullLyrics(true) }) else null,
                        modifier = safe,
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlaying(
    player: PlayerPlayback,
    lyrics: LyricsState,
    wide: Boolean,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onRetry: () -> Unit,
    onOpenLyrics: (() -> Unit)?,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val twoPanes = wide && maxWidth >= 500.dp && maxHeight >= 192.dp
        val tight = maxHeight < 460.dp || maxWidth < 340.dp
        val header: @Composable () -> Unit = {
            PlayerHeader(player, tight, onClose, onSettings)
        }
        if (twoPanes) {
            // The original 48% split, with only one transport. A short landscape window keeps
            // a thumbnail in the title row instead of sacrificing any playback commands.
            Row(Modifier.widthIn(max = 1520.dp).fillMaxSize().padding(horizontal = 12.dp)) {
                Column(Modifier.weight(.48f).fillMaxHeight()) {
                    header()
                    PlayerDeck(player, onOpenLyrics, Modifier.weight(1f).fillMaxWidth(), wide = true)
                }
                LyricsPane(
                    player, lyrics, onRetry, modifier = Modifier.weight(.52f).fillMaxHeight(),
                )
            }
        } else {
            Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = if (tight) 8.dp else 16.dp)) {
                header()
                PlayerDeck(player, onOpenLyrics, Modifier.weight(1f).fillMaxWidth(), wide = false)
            }
        }
    }
}

@Composable
private fun PlayerHeader(player: PlayerPlayback, tight: Boolean, onClose: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (tight) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = onClose,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = player.colors.quiet, contentColor = player.colors.ink,
            ),
        ) { Icon(Icons.Filled.KeyboardArrowDown, "收起播放器", Modifier.size(30.dp)) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                text = when (player.snapshot.sample.clock.transport) {
                    Transport.PLAYING -> "正在播放"
                    Transport.PAUSED -> "已暂停"
                    Transport.BUFFERING -> "正在缓冲"
                    Transport.STOPPED -> "已停止"
                    Transport.UNKNOWN -> "播放器"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Settings, "播放器设置", tint = player.colors.ink)
        }
    }
}

@Composable
private fun PlayerDeck(
    player: PlayerPlayback,
    onOpenLyrics: (() -> Unit)?,
    modifier: Modifier,
    wide: Boolean,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val fontScale = LocalDensity.current.fontScale
        val compact = maxHeight < 480.dp || maxWidth < 280.dp
        val thumbnail = maxHeight < 300.dp + 64.dp * (fontScale - 1f).coerceAtLeast(0f)
        val available = constraints.maxHeight
        val inset = if (maxWidth < 280.dp) 4.dp else if (compact) 12.dp else 16.dp
        // Measure the controls at their actual font scale before allocating a square cover.
        // Scrolling is a fallback for split windows smaller than the controls themselves.
        Layout(
            modifier = Modifier.widthIn(max = if (wide) 460.dp else 504.dp).fillMaxWidth()
                .padding(horizontal = inset).verticalScroll(rememberScrollState()),
            content = {
                Box {
                    if (!thumbnail) PlayerArtwork(player, Modifier.fillMaxSize(), onOpenLyrics = onOpenLyrics)
                }
                Column(Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (thumbnail) {
                            PlayerArtwork(player, Modifier.size(52.dp), small = true, onOpenLyrics = onOpenLyrics)
                            Spacer(Modifier.width(10.dp))
                        }
                        PlayerTitle(player, compact, Modifier.weight(1f))
                        if (onOpenLyrics != null) {
                            Spacer(Modifier.width(8.dp))
                            FilledTonalIconButton(
                                onClick = onOpenLyrics,
                                modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = player.colors.quiet, contentColor = player.colors.ink,
                                ),
                            ) { Icon(PlayerIcons.Quote, "打开歌词", Modifier.size(28.dp)) }
                        }
                    }
                    Spacer(Modifier.height(if (compact) 0.dp else 8.dp))
                    TransportProgress(player)
                    TransportButtons(player, compact)
                }
            },
        ) { (cover, deck), bounds ->
            val width = bounds.maxWidth
            val controls = deck.measure(Constraints.fixedWidth(width))
            val gap = (if (compact) 8.dp else 20.dp).roundToPx()
            val artSize = if (thumbnail) 0 else minOf(
                width, 420.dp.roundToPx(), (available - controls.height - gap).coerceAtLeast(72.dp.roundToPx()),
            )
            val square = cover.measure(Constraints.fixed(artSize, artSize))
            val deckY = if (artSize > 0) artSize + gap else 0
            layout(width, deckY + controls.height) {
                square.placeRelative((width - artSize) / 2, 0)
                controls.placeRelative(0, deckY)
            }
        }
    }
}

@Composable
internal fun PlayerTitle(player: PlayerPlayback, compact: Boolean, modifier: Modifier) {
    Column(modifier) {
        Text(
            text = player.title ?: player.artist ?: "暂无歌曲信息",
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        val byline = listOfNotNull(player.artist.takeIf { player.title != null }, player.album)
            .distinct().joinToString(" · ")
        if (byline.isNotEmpty()) {
            Text(
                byline,
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                color = player.colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
