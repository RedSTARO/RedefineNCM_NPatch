/*
 * Copyright (c) 2026 RedefineNCM KMP contributors.
 * Adapted from RedSTARO/RedefineNCM_KMP: NowPlayingTransport, NowPlayingProgress, PlaybackSeekBar.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.playback.Action
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

@Composable
internal fun TransportButtons(player: PlayerPlayback, compact: Boolean, modifier: Modifier = Modifier) {
    val commands = player.snapshot.commands
    val main = if (player.playing) Action.PAUSE else Action.PLAY
    val actions = listOf(Action.PREVIOUS, main, Action.NEXT).filter { it in commands }
    if (actions.isEmpty()) return
    BoxWithConstraints(
        modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val roomy = !compact && maxWidth >= 300.dp
        val normal = !compact && maxWidth >= 228.dp
        val skipSize = when { roomy -> 68.dp; normal -> 56.dp; else -> 48.dp }
        val mainWidth = when { roomy -> 120.dp; normal -> 92.dp; else -> 64.dp }
        val mainHeight = when { roomy -> 92.dp; normal -> 76.dp; else -> 48.dp }
        val gap = when { roomy -> 16.dp; normal -> 12.dp; else -> 4.dp }
        val skips = actions.count { it != main }
        val groupWidth = skipSize * skips + gap * (actions.size - 1) + if (main in actions) mainWidth else 0.dp
        val stacked = maxWidth < groupWidth
        val buttons: @Composable () -> Unit = {
            for (action in actions) key(if (action == main) Action.PLAY else action) {
                if (action == main) {
                    PlayPauseButton(player, main, Modifier.size(mainWidth, mainHeight))
                } else {
                    val next = action == Action.NEXT
                    FilledTonalIconButton(
                        onClick = { player.send(action) },
                        modifier = Modifier.size(skipSize),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = player.colors.quiet, contentColor = player.colors.ink,
                        ),
                    ) {
                        Icon(
                            imageVector = if (next) PlayerIcons.Next else PlayerIcons.Previous,
                            contentDescription = if (next) "下一首" else "上一首",
                            modifier = Modifier.size(skipSize * .55f),
                        )
                    }
                }
            }
        }
        if (stacked) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
                buttons()
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                buttons()
            }
        }
    }
}

/** The M3 Expressive wide toggle, including its round-to-square press and playback states. */
@Composable
private fun PlayPauseButton(player: PlayerPlayback, action: Action, modifier: Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val radius by animateFloatAsState(
        targetValue = when { pressed && player.motion -> 16f; player.playing -> 31f; else -> 50f },
        animationSpec = if (player.motion) spring(dampingRatio = .72f, stiffness = 520f) else snap(),
        label = "playPauseCorner",
    )
    FilledIconButton(
        onClick = { player.send(action) },
        interactionSource = interactions,
        modifier = modifier,
        shape = RoundedCornerShape(percent = radius.roundToInt().coerceIn(0, 50)),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = player.colors.accent, contentColor = player.colors.onAccent,
        ),
    ) {
        Icon(
            if (player.playing) PlayerIcons.Pause else Icons.Filled.PlayArrow,
            contentDescription = if (player.playing) "暂停" else "播放",
            modifier = Modifier.size(if (player.playing) 40.dp else 44.dp),
        )
    }
}

private fun asTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000L
    val hours = seconds / 3600L
    val minutes = seconds / 60L % 60L
    val rest = (seconds % 60L).toString().padStart(2, '0')
    return if (hours == 0L) "$minutes:$rest" else "$hours:${minutes.toString().padStart(2, '0')}:$rest"
}

@Composable
internal fun TransportProgress(player: PlayerPlayback, modifier: Modifier = Modifier) {
    val duration = player.duration
    val position = player.position
    val known by remember(position) { derivedStateOf { position.value != null } }
    if (!known) return
    val seekable = Action.SEEK in player.snapshot.commands
    key(duration, seekable) {
        // Hold a local preview for the drag. Taps, keyboard and accessibility use the same commit.
        val preview = remember { mutableStateOf<Long?>(null) }
        val display = remember(position, duration) {
            derivedStateOf { (preview.value ?: position.value ?: 0L).coerceIn(0L, duration ?: Long.MAX_VALUE) }
        }
        val seconds by remember(display) { derivedStateOf { display.value / 1000L } }
        val elapsed = remember(seconds) { asTime(seconds * 1000L) }
        val total = remember(duration) { duration?.let(::asTime) }
        Column(modifier.fillMaxWidth()) {
            if (duration != null) {
                if (seekable) {
                    WavySeekBar(player, duration, display, elapsed, onPreview = { preview.value = it }, onCommit = {
                        val target = preview.value
                        preview.value = null
                        if (target != null) player.send(Action.SEEK, target)
                    })
                } else {
                    // A live, read-only timeline has no thumb and never claims a slider action.
                    WaveTrack(player, animated = player.playing && player.motion, modifier = Modifier.height(32.dp), hasThumb = false) {
                        display.value.toFloat() / duration
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                val style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(elapsed, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                if (total != null) Text(total, style = style, color = player.colors.secondary, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WavySeekBar(
    player: PlayerPlayback,
    duration: Long,
    display: State<Long>,
    elapsed: String,
    onPreview: (Long) -> Unit,
    onCommit: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragging by interactions.collectIsDraggedAsState()
    Slider(
        value = display.value.toFloat() / duration,
        onValueChange = { fraction ->
            onPreview((fraction.toDouble() * duration).roundToLong().coerceIn(0, duration))
        },
        onValueChangeFinished = onCommit,
        interactionSource = interactions,
        modifier = Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = "播放进度"
            stateDescription = "$elapsed / ${asTime(duration)}"
        },
        colors = SliderDefaults.colors(thumbColor = player.colors.ink),
        track = { slider ->
            WaveTrack(player, animated = player.playing && player.motion && !pressed && !dragging) { slider.value }
        },
    )
}

/** A cached wave translated in draw, not a second animation clock. Paused playback is flat. */
@Composable
private fun WaveTrack(
    player: PlayerPlayback,
    animated: Boolean,
    modifier: Modifier = Modifier,
    hasThumb: Boolean = true,
    progress: () -> Float,
) {
    val fraction by rememberUpdatedState(progress)
    val amplitude by animateFloatAsState(
        if (animated) 1f else 0f,
        animationSpec = if (player.motion) spring(stiffness = 220f) else snap(), label = "playedAmplitude",
    )
    val accent = player.colors.accent
    val rest = player.colors.ink.copy(alpha = .24f)
    val clock = player.position
    Box(modifier.fillMaxWidth().height(18.dp).drawWithCache {
        val period = 28.dp.toPx()
        val step = period / 24f
        val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        val gap = if (hasThumb) 7.dp.toPx() else 0f
        val midline = size.height / 2f
        val wave = Path().apply {
            moveTo(0f, midline)
            var x = step
            while (x < size.width + period + step) {
                lineTo(x, midline + amplitude * 3.dp.toPx() * sin(x * (2f * Math.PI.toFloat()) / period))
                x += step
            }
        }
        onDrawBehind {
            val split = size.width * fraction().coerceIn(0f, 1f)
            val phase = if (animated) ((clock.value ?: 0L) % 1_400L) / 1_400f * period else 0f
            scale(if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) {
                if (split + gap < size.width) {
                    drawLine(rest, Offset(split + gap, center.y), Offset(size.width, center.y), stroke.width, StrokeCap.Round)
                }
                if (split > gap) clipRect(right = split - gap) {
                    translate(left = -phase) { drawPath(wave, accent, style = stroke) }
                }
            }
        }
    })
}
