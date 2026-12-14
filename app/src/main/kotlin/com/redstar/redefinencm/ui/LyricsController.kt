/*
 * Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.
 * Adapted from RedSTARO/RedefineNCM_KMP: NativeAmllScreen and AutoHideMiniPlayerController.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import kotlinx.coroutines.delay

private const val IslandTimeoutMs = 3_600L

@Composable
internal fun FullLyricsScreen(
    player: PlayerPlayback,
    lyrics: LyricsState,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    var revealed by remember { mutableStateOf(true) }
    var revealGeneration by remember { mutableIntStateOf(0) }
    val reveal = remember {
        {
            revealed = true
            revealGeneration += 1
        }
    }
    val pinned = rememberAccessibilityEnabled()
    var held by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val keyboardFocus = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val scroll = rememberScrollState()
    val paused = pinned || keyboardFocus || held || hovered || scroll.isScrollInProgress
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        IslandTimeoutMs, containsControls = true, containsIcons = true, containsText = true,
    ) ?: IslandTimeoutMs
    LaunchedEffect(pinned) { if (pinned) reveal() }
    LaunchedEffect(revealed, paused, revealGeneration, timeout) {
        if (revealed && !paused) {
            delay(timeout)
            revealed = false
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        val limit = (maxHeight * .48f).coerceAtLeast(48.dp)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.KeyboardArrowDown, "收起歌词", Modifier.size(32.dp), tint = player.colors.ink)
                }
            }
            // Reserving the island's measured bounds keeps lyrics, scroll targets and retry
            // actions reachable on short screens, even with the console permanently pinned.
            LyricsPane(player, lyrics, onRetry, Modifier.weight(1f).fillMaxWidth(), onInteraction = reveal)
            AnimatedContent(
                targetState = revealed,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    .widthIn(max = 620.dp).heightIn(max = limit)
                    .onFocusChanged { focused = it.hasFocus }.focusGroup().hoverable(hover)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            held = true
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                } while (event.changes.any { it.pressed })
                            } finally {
                                held = false
                                revealGeneration += 1
                            }
                        }
                    },
                contentAlignment = Alignment.BottomCenter,
                transitionSpec = {
                    if (player.motion) {
                        val pivot = TransformOrigin(.5f, 1f)
                        (fadeIn(tween(160)) + scaleIn(initialScale = .86f, transformOrigin = pivot)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(targetScale = .86f, transformOrigin = pivot))
                    } else {
                        (EnterTransition.None togetherWith ExitTransition.None).using(null)
                    }
                },
                label = "lyricsController",
            ) { expanded ->
                if (expanded) {
                    Surface(
                        color = player.colors.island,
                        contentColor = player.colors.ink,
                        shape = RoundedCornerShape(28.dp),
                    ) {
                        BoxWithConstraints(Modifier.fillMaxWidth().verticalScroll(scroll).padding(12.dp)) {
                            val inline = maxWidth >= 308.dp
                            Column {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    PlayerArtwork(player, Modifier.size(48.dp), small = true)
                                    Spacer(Modifier.width(12.dp))
                                    PlayerTitle(player, compact = true, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { revealed = false }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Filled.KeyboardArrowDown, "收起播放控制")
                                    }
                                }
                                if (inline && player.snapshot.commands.any { it != Action.SEEK }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TransportProgress(player, Modifier.weight(1f))
                                        Spacer(Modifier.width(12.dp))
                                        TransportButtons(player, compact = true, modifier = Modifier.width(168.dp))
                                    }
                                } else {
                                    TransportProgress(player)
                                    TransportButtons(player, compact = true)
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        onClick = reveal,
                        modifier = Modifier.widthIn(max = 368.dp).fillMaxWidth(.82f).heightIn(min = 48.dp)
                            .semantics { role = Role.Button; contentDescription = "展开播放控制" },
                        shape = CircleShape,
                        color = player.colors.quiet,
                        contentColor = player.colors.ink,
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = player.title ?: player.artist ?: "播放控制",
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
                            )
                            Icon(Icons.Filled.KeyboardArrowUp, null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberAccessibilityEnabled(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var enabled by remember(manager) { mutableStateOf(manager?.isEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityStateChangeListener { enabled = it }
        manager?.addAccessibilityStateChangeListener(listener)
        enabled = manager?.isEnabled == true
        onDispose { manager?.removeAccessibilityStateChangeListener(listener) }
    }
    return enabled
}
