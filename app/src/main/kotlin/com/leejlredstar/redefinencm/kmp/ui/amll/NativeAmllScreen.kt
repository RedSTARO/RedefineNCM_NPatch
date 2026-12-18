/*
 * Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.
 *
 * Native Compose translation/adaptation of Apple Music-like Lyrics and the former
 * RedefineNCM AMLL host.
 *
 * Modified for RedefineNCM KMP on 2026-07-27.
 * From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.waterfall
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.AmllLyricVisualParameters
import com.redstar.redefinencm.amll.calculateAmllLyricVisualParameters
import com.redstar.redefinencm.amll.rememberReducedMotionEnabled
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.component.AutoHideMiniPlayerController
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackFold
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackPaneArrangement
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackReflowTarget
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackViewport
import com.leejlredstar.redefinencm.kmp.ui.component.ReflowEntry
import com.leejlredstar.redefinencm.kmp.ui.component.hasExpandedPlaybackWidth
import com.leejlredstar.redefinencm.kmp.ui.component.inPlaybackPane
import com.leejlredstar.redefinencm.kmp.ui.component.isWidePlaybackViewport
import com.leejlredstar.redefinencm.kmp.ui.component.placementIn
import com.leejlredstar.redefinencm.kmp.ui.component.playbackPaneArrangement
import com.leejlredstar.redefinencm.kmp.ui.component.playbackSafeContent
import com.leejlredstar.redefinencm.kmp.ui.component.reflowPlacement
import com.leejlredstar.redefinencm.kmp.ui.component.rememberPlaybackReflow
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.DarkColors
import com.leejlredstar.redefinencm.kmp.ui.theme.DeclareSystemBarBackground
import com.leejlredstar.redefinencm.kmp.ui.theme.buildContentAccentPalette
import com.redstar.redefinencm.lyrics.LyricsState

private const val AmllControllerAutoHideMillis = 3_600L
private const val AndroidPortraitLyricFontSizeLimitDp = 36f

/** Full-screen lyrics and transport for the host's active playback session. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeAmllScreen(
    onBack: () -> Unit,
    player: PlatformPlayer,
    isActive: Boolean = true,
) {
    val metadata by player.currentMedia
    val (lyricUiState, document, untimedLyricLines) = rememberPlaybackLyrics(player, metadata?.id)
    val lyricCount = untimedLyricLines.size.takeIf { it > 0 } ?: document.groups.size
    val pending = lyricUiState == LyricsState.Loading
    var lastLyricCount by remember { mutableIntStateOf(0) }
    SideEffect { if (!pending) lastLyricCount = lyricCount }

    var controllerRevealRequest by remember { mutableIntStateOf(0) }
    val reducedMotion = !player.motion || rememberReducedMotionEnabled()

    val isPlaying by player.isPlaying
    val loadedArtwork = rememberAmllArtworkPalette(player.artwork)
    // If both inputs are arriving, keep only the old colors, never the old words or cover.
    val artwork = rememberDisplayedAmllPalette(
        loadedArtwork.takeUnless { pending && player.artwork == null }, keepWhileLoading = true,
    )
    val accent by animateColorAsState(
        targetValue = artwork.accent ?: DarkColors.primaryContainer,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "fullLyricArtworkAccent",
    )
    val palette = remember(accent) { buildContentAccentPalette(accent, DarkColors) }
    // The backdrop stays dark under the bars whatever the app theme.
    DeclareSystemBarBackground(dark = true)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = strings.nowPlayingLyrics },
    ) {
        val windowWidth = maxWidth
        val windowHeight = maxHeight
        AmllArtworkBackdrop(
            colors = artwork.backdrop,
            animate = isActive && isPlaying && loadedArtwork?.hasArtwork == true,
            reducedMotion = reducedMotion,
            modifier = Modifier.fillMaxSize(),
        )

        // Keep pane selection and controls in the safe viewport. Only the lyric surface
        // can extend into the transparent status bar; it is still clipped to its own pane.
        val safeInsets = WindowInsets.playbackSafeContent
        PlaybackViewport(
            modifier = Modifier.fillMaxSize(),
            safeInsets = safeInsets,
            clipToSafeInsets = false,
        ) { fold ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val full = IntRect(0, 0, constraints.maxWidth, constraints.maxHeight)
                val untimedLyrics = untimedLyricLines.isNotEmpty()
                val hasLyrics = untimedLyrics || (document.lines.isNotEmpty() && metadata != null)
                val statusBarOverlap = if (hasLyrics) {
                    amllStatusBarOverlap(safeInsets.getTop(density), density)
                } else {
                    0
                }
                // Use lyric groups, not translations/background vocals, to judge the amount of text.
                val (lyricPane, controlsPane) = nativeAmllPanes(
                    full, density, fold, isWidePlaybackViewport(windowWidth, windowHeight),
                    if (pending) lastLyricCount else lyricCount,
                )
                val sharedPane = lyricPane == controlsPane
                val lyricViewport = amllLyricViewport(lyricPane, statusBarOverlap, fold)
                val lyricWidth = with(density) { lyricViewport.width.toDp() }
                val lyricHeight = with(density) { lyricViewport.height.toDp() }
                val controlHeight = with(density) { controlsPane.height.toDp() }
                val expandedWidth = hasExpandedPlaybackWidth(maxWidth)
                val layout = nativeAmllReflowLayout(full, lyricPane, controlsPane, density)
                val shortLyrics = layout.shortLyrics
                // Keep the retry button reachable under large system fonts even on tall narrow panes.
                val scrollPanel = shortLyrics || (!pending && !hasLyrics && (layout.compactIsland || density.fontScale > 1.3f))
                val limitIslandHeight = sharedPane && scrollPanel
                val hasSpace = controlsPane.width > 0 && controlsPane.height > 0
                val reflow = rememberPlaybackReflow(
                    enabled = true,
                    target = if (hasSpace) PlaybackReflowTarget(
                        full, fold?.placementIn(full), layout, expandedWidth,
                    ) else null,
                    reducedMotion = reducedMotion,
                )
                if (!hasSpace) return@BoxWithConstraints
                Box(Modifier.inPlaybackPane(lyricViewport)) {
                    // Only a completed tap on unused background space reveals the controller.
                    // A press may become a lyric drag or trackpad gesture and must not reveal it.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures(onTap = { controllerRevealRequest += 1 })
                    })
                    if (untimedLyrics) {
                        // The list's media key preserves its saveable scroll but cannot reuse the
                        // old song's offset for another song.
                        key(metadata?.id, player.playbackOccurrence.value) {
                            UntimedLyrics(
                                lines = untimedLyricLines,
                                palette = palette,
                                contentPadding = PaddingValues(
                                    start = if (shortLyrics) 20.dp else 32.dp,
                                    end = if (shortLyrics) 20.dp else 32.dp,
                                    // Start below the close button, then allow scrolling behind it.
                                    top = with(density) { (lyricPane.top - lyricViewport.top).toDp() } +
                                        (if (shortLyrics) 52.dp else 120.dp),
                                    bottom = when {
                                        !sharedPane -> 12.dp
                                        shortLyrics -> 76.dp
                                        else -> 200.dp
                                    },
                                ),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else if (document.lines.isNotEmpty() && metadata != null) {
                        val visualParameters = remember(lyricWidth, lyricHeight, windowWidth, windowHeight, reducedMotion) {
                            calculateNativeAmllVisualParameters(
                                viewportWidth = lyricWidth,
                                viewportHeight = lyricHeight,
                                windowWidth = windowWidth,
                                windowHeight = windowHeight,
                                androidPresentation = true,
                                reducedMotion = reducedMotion,
                            )
                        }
                        // Keep this call in place during resizing; AMLL remeasures the active
                        // document without starting a new timeline or clearing its live scroll.
                        PlaybackAmllViewport(
                            document = document,
                            mediaId = metadata!!.id,
                            player = player,
                            parameters = visualParameters,
                            androidPresentation = true,
                            onInteraction = { controllerRevealRequest += 1 },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // Error/empty panels can be taller than a letterboxed or split viewport.
                        // Keep their action above the island and scroll to it instead of clipping it.
                        val overlay = if (scrollPanel) {
                            Modifier.align(Alignment.TopCenter).padding(top = 48.dp)
                                .heightIn(max = (lyricHeight - sharedControllerHeight(lyricHeight) - 48.dp)
                                    .coerceAtLeast(0.dp))
                                .verticalScroll(rememberScrollState())
                        } else {
                            Modifier.align(Alignment.Center)
                        }
                        Box(overlay.widthIn(max = 560.dp).fillMaxWidth()) {
                            LyricStateOverlay(
                                state = lyricUiState,
                                selection = player.selection,
                                hasMedia = metadata != null,
                                onRetry = player::retry,
                            )
                        }
                    }
                }
                Box(Modifier.inPlaybackPane(lyricPane)) {
                    AmllTopActions(
                        onBack = onBack,
                        tint = palette.onQuietContainer,
                        compact = shortLyrics,
                        modifier = Modifier.align(Alignment.TopStart)
                            .reflowPlacement(reflow, ReflowEntry.TowardEndFromStart),
                    )
                }
                Box(Modifier.inPlaybackPane(controlsPane)) {
                    val controlModifier = if (limitIslandHeight) {
                        // On a narrow split, keep space for the lyrics/close action even when the
                        // expanded island needs to scroll all of its controls into view.
                        Modifier.align(Alignment.BottomCenter)
                            .heightIn(max = sharedControllerHeight(controlHeight))
                    } else {
                        Modifier
                    }
                    AutoHideMiniPlayerController(
                        modifier = controlModifier.fillMaxSize(),
                        islandModifier = Modifier.reflowPlacement(reflow, ReflowEntry.TowardTopFromBottom),
                        autoHideDelayMillis = AmllControllerAutoHideMillis,
                        reducedMotion = reducedMotion,
                        externalRevealRequest = controllerRevealRequest,
                        lyricArtworkPalette = palette,
                        player = player,
                    )
                }
            }
        }
    }
}

@Composable
internal fun amllStatusBarOverlap(safeTop: Int, density: Density): Int {
    val topObstructions = WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.waterfall)
    return amllStatusBarOverlap(
        safeTop = safeTop,
        statusBarTop = WindowInsets.statusBars.getTop(density),
        obstructedTop = topObstructions.getTop(density),
    )
}

/** Unreserve only the transparent status bar, not a taller inset or physical obstruction. */
internal fun amllStatusBarOverlap(safeTop: Int, statusBarTop: Int, obstructedTop: Int): Int =
    if (safeTop == statusBarTop) (safeTop - obstructedTop).coerceAtLeast(0) else 0

@Composable
internal fun amllNavigationBarOverlap(safeBottom: Int, density: Density): Int {
    val bottomObstructions = WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.waterfall)
    return amllNavigationBarOverlap(
        safeBottom = safeBottom,
        // A gesture handle is a transparent navigation bar too; an IME or a caption is not.
        chromeBottom = WindowInsets.navigationBars.union(WindowInsets.systemGestures).getBottom(density),
        obstructedBottom = bottomObstructions.getBottom(density),
    )
}

/** Unreserve only the transparent navigation bar, not a taller inset or physical obstruction. */
internal fun amllNavigationBarOverlap(safeBottom: Int, chromeBottom: Int, obstructedBottom: Int): Int =
    if (safeBottom == chromeBottom) (safeBottom - obstructedBottom).coerceAtLeast(0) else 0

/**
 * Give a lyric pane the window edges behind the transparent system bars. A pane that starts
 * below another one does not reach back through the separating fold to the window edge.
 */
internal fun amllLyricViewport(
    pane: IntRect,
    statusBarOverlap: Int,
    fold: PlaybackFold?,
    navigationBarOverlap: Int = 0,
): IntRect {
    if (pane.isEmpty) return pane
    val top = if (pane.top == 0 && statusBarOverlap > 0) {
        val desiredTop = -statusBarOverlap
        fold?.unobstructedTop(pane, desiredTop) ?: desiredTop
    } else {
        pane.top
    }
    return pane.copy(top = top, bottom = pane.bottom + navigationBarOverlap)
}

internal data class AmllReflowLayout(
    val arrangement: PlaybackPaneArrangement,
    val shortLyrics: Boolean,
    val compactIsland: Boolean,
)

internal fun nativeAmllReflowLayout(
    full: IntRect,
    lyricPane: IntRect,
    controlsPane: IntRect,
    density: Density,
): AmllReflowLayout = with(density) {
    AmllReflowLayout(
        arrangement = playbackPaneArrangement(full, lyricPane, controlsPane),
        shortLyrics = lyricPane.height.toDp() < 420.dp || lyricPane != controlsPane,
        compactIsland = controlsPane.height.toDp() < 420.dp || controlsPane.width.toDp() < 360.dp,
    )
}

internal fun nativeAmllPanes(
    full: IntRect,
    density: Density,
    fold: PlaybackFold?,
    wideWindow: Boolean,
    lyricCount: Int,
): Pair<IntRect, IntRect> = with(density) {
    val placement = fold?.placementIn(full)
    // A pane should have room for a verse. A status panel or isolated line doesn't warrant one.
    val usefulLyrics = lyricCount >= 4
    if (placement != null) {
        val folded = placement.split
        if (usefulLyrics && folded != null &&
            folded.first.width.toDp() >= 320.dp && folded.first.height.toDp() >= 420.dp &&
            folded.second.width.toDp() >= 340.dp && folded.second.height.toDp() >= 420.dp
        ) {
            return folded.first to folded.second
        }
        return placement.single to placement.single
    }
    if (usefulLyrics && wideWindow && full.width.toDp() >= 720.dp && full.height.toDp() in 224.dp..<420.dp) {
        val split = (full.width * 0.53f).toInt()
        IntRect(0, 0, split, full.height) to IntRect(split, 0, full.width, full.height)
    } else {
        full to full
    }
}

private fun sharedControllerHeight(height: Dp): Dp = minOf(height, maxOf(96.dp, height * 0.58f))

internal fun calculateNativeAmllVisualParameters(
    viewportWidth: Dp,
    viewportHeight: Dp,
    windowHeight: Dp,
    androidPresentation: Boolean,
    reducedMotion: Boolean,
    windowWidth: Dp = viewportWidth,
): AmllLyricVisualParameters {
    // Insets and a separated playback pane may have a different aspect ratio than the
    // window. Classify the full window, then lay out the lyrics in the actual viewport.
    val fontSizeLimitDp = if (androidPresentation && windowWidth <= windowHeight) {
        AndroidPortraitLyricFontSizeLimitDp
    } else {
        Float.POSITIVE_INFINITY
    }
    return calculateAmllLyricVisualParameters(
        viewportWidthDp = viewportWidth.value,
        viewportHeightDp = viewportHeight.value,
        reducedMotion = reducedMotion,
        maxBaseFontSizeDp = fontSizeLimitDp,
    )
}

@Composable
private fun AmllTopActions(
    onBack: () -> Unit,
    tint: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .statusBarsPadding()
            .padding(top = if (compact) 0.dp else 18.dp),
    ) {
        // Down, not back: the lyrics are the player opened up, and this puts them away with the
        // same gesture and the same glyph as the Now Playing page it returns to. Nothing behind
        // it: the artwork under the lyrics is blurred and darkened, so a filled circle would be
        // one more shape on a page whose whole point is the words.
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = if (compact) 8.dp else 18.dp)
                .size(48.dp)
                .semantics { contentDescription = strings.closeLyrics },
        ) {
            Icon(
                imageVector = AppIcons.KeyboardArrowDown,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
