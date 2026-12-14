// SPDX-License-Identifier: AGPL-3.0-only
// Adapted from RedSTARO/RedefineNCM_KMP (8c2cc52c9), App.kt and MiniNowPlayingBar.kt.
// Android host adaptation: one bounded row, host tab identities and session-owned playback.
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport

/** A null badge is absent; an empty badge is the host's notification dot. */
internal data class DockTab(
    val key: Int,
    val label: String,
    val selected: Boolean,
    val icon: Bitmap?,
    val badge: String? = null,
)

private val Target = 48.dp
private const val SettingsAction = "打开模块设置"

@Composable
internal fun BrowseDock(
    tabs: List<DockTab>,
    snapshot: TrackSnapshot?,
    artwork: Bitmap?,
    position: State<Long?>,
    onTab: (Int) -> Unit,
    onOpen: () -> Unit,
    onAction: (Selection, Action, Long?) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = snapshot?.takeIf { it.sample.media != null }
    if (tabs.isEmpty() && track == null) return
    val action = track?.commands?.firstOrNull { it == Action.PLAY || it == Action.PAUSE }
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    BoxWithConstraints(
        modifier.fillMaxSize(),
        contentAlignment = if (tabs.isEmpty()) Alignment.CenterEnd else Alignment.Center,
    ) {
        val scheme = MaterialTheme.colorScheme
        val minTabs = Target * tabs.size
        val fullMini = if (action == null) 60.dp else 116.dp
        val gap = if (tabs.isNotEmpty() && track != null) 8.dp else 0.dp
        val width = (maxWidth - 16.dp).coerceAtLeast(0.dp)
        val short = windowHeight > 0 && with(density) { windowHeight.toDp() < 480.dp }
        val compact = gap > 0.dp && (short || maxWidth < 320.dp || density.fontScale > 1.3f ||
            width < minTabs + 16.dp + gap + fullMini)
        val pad = ((minOf(maxHeight, 68.dp) - Target) / 2).coerceIn(0.dp, if (compact) 6.dp else 8.dp)
        // Reserve the player before measuring the scrollable tabs. Never shrink a touch target.
        val miniWidth = when {
            track == null -> 0.dp
            compact && action == null -> Target
            compact && width < minTabs + pad * 2 + 104.dp -> Target
            compact -> 104.dp
            else -> fullMini
        }
        val tabSpace = (width - pad * 2 - miniWidth - if (compact) 0.dp else gap).coerceAtLeast(Target)
        val outer = if (compact) Modifier.capsule(scheme.surfaceContainer).padding(pad) else Modifier
        val minimum = miniWidth + if (tabs.isEmpty()) 0.dp else pad * 2 + Target
        val overflow = if (minimum > width) Modifier.horizontalScroll(rememberScrollState()) else Modifier
        val miniHeight = if (compact) Target else minOf(maxHeight, 60.dp)
        Row(
            modifier = Modifier.padding(horizontal = 8.dp).then(overflow).then(outer),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tabs.isNotEmpty()) {
                val toolbar = if (compact) Modifier else Modifier.capsule(scheme.surfaceContainer).padding(pad)
                DockTabs(tabs, tabSpace, onTab, onSettings, toolbar)
            }
            if (track != null) {
                if (!compact) Spacer(Modifier.width(gap))
                MiniNowPlaying(
                    track, artwork, position, action?.takeIf { miniWidth > Target },
                    onOpen, onAction, onSettings,
                    modifier = Modifier.size(miniWidth, miniHeight),
                    compact = compact,
                )
            }
        }
    }
}

private fun Modifier.capsule(color: Color) = shadow(3.dp, CircleShape).background(color, CircleShape)

@Composable
private fun DockTabs(
    tabs: List<DockTab>,
    available: Dp,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val selectedIndex = tabs.indexOfFirst { it.selected }
    val showAll = available / tabs.size >= 96.dp * density.fontScale.coerceAtLeast(1f)
    // At large font sizes the slot must still fit two CJK glyphs, not only the ellipsis.
    val textSize = MaterialTheme.typography.labelLarge.fontSize
    val minimum = maxOf(Target, with(density) { textSize.toDp() } * 2 + 13.dp)
    // Show an integral number of tabs at rest, keeping the last visible badge off the clip edge.
    val visibleCount = (available / minimum).toInt().coerceAtLeast(1)
    val slot = if (visibleCount < tabs.size) maxOf(minimum, available / visibleCount) else minimum
    val activeWidth = (available - slot * (tabs.size - 1)).coerceIn(slot, maxOf(slot, 132.dp))
    LaunchedEffect(selectedIndex, available, tabs.size, slot) {
        if (selectedIndex >= 0 && available < slot * tabs.size) {
            val item = with(density) { slot.roundToPx() }
            val viewport = with(density) { available.roundToPx() }
            val left = selectedIndex * item
            val first = (left + item - viewport).coerceIn(0, left)
            scroll.scrollTo(scroll.value.coerceIn(first, left))
        }
    }
    Row(modifier.widthIn(max = available).horizontalScroll(scroll).selectableGroup()) {
        tabs.forEach { tab ->
            key(tab.key) {
                val width = when {
                    showAll -> minOf(available / tabs.size, 152.dp)
                    tab.selected -> activeWidth
                    else -> slot
                }
                DockToggle(tab, width, showAll || tab.selected, { onTab(tab.key) }, onSettings)
            }
        }
    }
}

@Composable
private fun DockToggle(tab: DockTab, width: Dp, showLabel: Boolean, onClick: () -> Unit, onSettings: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (tab.selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, spring(.76f, 900f), label = "tabPress")
    val icon = tab.icon?.takeUnless { it.isRecycled }
    val label = showLabel || icon == null
    val showIcon = icon != null && (!label || width >= 74.dp * LocalDensity.current.fontScale)
    val badge = tab.badge
    val padding = if (showIcon && label && width >= 88.dp) 12.dp else 6.dp
    val badgeSpace = if (!badge.isNullOrBlank() && !label && width >= 64.dp) 20.dp else 0.dp
    Box(Modifier.size(width, Target)) {
        Row(
            Modifier.fillMaxSize().clip(CircleShape)
                .background(if (tab.selected) scheme.secondaryContainer else Color.Transparent)
                .semantics {
                    selected = tab.selected
                    contentDescription = if (badge == null) tab.label else "${tab.label}，${badge.ifBlank { "有新消息" }}"
                }
                .combinedClickable(
                    role = Role.Tab, interactionSource = source, onLongClickLabel = SettingsAction,
                    onLongClick = onSettings, onClick = onClick,
                )
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clearAndSetSemantics {}.padding(start = padding, end = padding + badgeSpace),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                Icon(icon.asImageBitmap(), null, Modifier.size(24.dp), tint = ink)
                if (label) Spacer(Modifier.width(8.dp))
            }
            if (label) {
                Text(
                    tab.label, color = ink, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (tab.selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge != null) {
            val inset = if (badge.isBlank()) 5.dp else 2.dp
            val marker = Modifier.align(Alignment.TopEnd).clearAndSetSemantics {}
                .padding(top = inset, end = maxOf(inset, width / 2 - 42.dp)).background(scheme.error, CircleShape)
            if (badge.isBlank()) {
                Spacer(marker.size(8.dp))
            } else {
                Box(marker.widthIn(min = 16.dp, max = 36.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(badge, color = scheme.onError, style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MiniNowPlaying(
    track: TrackSnapshot,
    artwork: Bitmap?,
    position: State<Long?>,
    action: Action?,
    onOpen: () -> Unit,
    onAction: (Selection, Action, Long?) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier,
    compact: Boolean,
) {
    val media = track.sample.media ?: return
    val scheme = MaterialTheme.colorScheme
    val name = listOfNotNull(media.title, media.artist).filter { it.isNotBlank() }.joinToString("，")
    val surface = if (compact) Modifier.clip(CircleShape) else Modifier.capsule(scheme.primaryContainer)
    BoxWithConstraints(
        modifier.then(surface).semantics {
            contentDescription = if (name.isBlank()) "打开播放页" else "打开播放页，$name"
            stateDescription = when (track.sample.clock.transport) {
                Transport.PLAYING -> "正在播放"
                Transport.PAUSED -> "已暂停"
                Transport.STOPPED -> "已停止"
                Transport.BUFFERING -> "正在缓冲"
                Transport.UNKNOWN -> "播放状态未知"
            }
        }.combinedClickable(
            role = Role.Button, onLongClickLabel = SettingsAction, onLongClick = onSettings, onClick = onOpen,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val visual = (maxHeight - 12.dp).coerceIn(36.dp, Target)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(Target), contentAlignment = Alignment.Center) {
                val cover = Modifier.size(visual).clip(CircleShape)
                if (artwork != null && !artwork.isRecycled) {
                    Image(artwork.asImageBitmap(), null, cover, contentScale = ContentScale.Crop)
                } else {
                    Canvas(cover.background(scheme.secondaryContainer)) {
                        drawCircle(scheme.onSecondaryContainer, size.width * .29f)
                        drawCircle(scheme.secondaryContainer, size.width * .085f)
                    }
                }
            }
            if (action != null) {
                Spacer(Modifier.width(8.dp))
                // Keep a 48 dp hit box when the 49 dp host row needs a smaller visual disc.
                Box(
                    modifier = Modifier.size(Target).clip(CircleShape)
                        .semantics { contentDescription = if (action == Action.PAUSE) "暂停" else "播放" }
                        .clickable(role = Role.Button) { onAction(track.selection, action, null) }
                        .padding((Target - visual) / 2).background(scheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (action == Action.PLAY) {
                        Icon(Icons.Filled.PlayArrow, null, tint = scheme.onPrimary)
                    } else {
                        Canvas(Modifier.size(24.dp)) {
                            repeat(2) { bar ->
                                val x = (8 + 8 * bar).dp.toPx()
                                drawLine(scheme.onPrimary, Offset(x, 5.dp.toPx()), Offset(x, 19.dp.toPx()), 4.dp.toPx())
                            }
                        }
                    }
                }
            }
        }
        val duration = media.durationMs
        if (duration != null && duration > 0) {
            val color = if (compact) scheme.primary else scheme.onPrimaryContainer
            Canvas(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
                .size(if (action == null) 20.dp else 70.dp, 2.dp)) {
                // Read the clock only while drawing: an advancing track must not recompose the dock.
                val now = position.value?.takeIf { it >= 0 } ?: return@Canvas
                val elapsed = (now.toFloat() / duration).coerceIn(0f, 1f)
                val start = Offset(0f, center.y)
                val end = Offset(size.width, center.y)
                drawLine(color.copy(alpha = .2f), start, end, size.height, StrokeCap.Round)
                if (elapsed > 0f) drawLine(color, start, end.copy(x = end.x * elapsed), size.height, StrokeCap.Round)
            }
        }
    }
}
