/*
 * Copyright (c) 2026 RedefineNCM KMP contributors.
 * SPDX-License-Identifier: AGPL-3.0-only
 * Source: RedSTARO/RedefineNCM_KMP@8c2cc52, shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/screen/NowPlayingScreen.kt
 * Modified 2026-12-15 for NPatch: use host media, artwork and callbacks instead of KMP services.
 * Modified 2026-12-16: bind native track actions and move settings to the header.
 */
package com.leejlredstar.redefinencm.kmp.ui.screen

import android.graphics.Bitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingToolbarColors
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.rememberReducedMotionEnabled
import com.leejlredstar.redefinencm.kmp.ui.theme.DeclareSystemBarBackground
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.MediaInfo
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveArtwork
import com.leejlredstar.redefinencm.kmp.ui.component.ExpressiveLayout
import com.leejlredstar.redefinencm.kmp.ui.component.NowPlayingUiState
import com.leejlredstar.redefinencm.kmp.ui.component.PlayModeButton
import com.leejlredstar.redefinencm.kmp.ui.component.formatPlaybackClock
import com.leejlredstar.redefinencm.kmp.ui.component.rememberNowPlayingUiState
import com.leejlredstar.redefinencm.kmp.ui.component.rememberSeekDragState
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette
import com.leejlredstar.redefinencm.kmp.ui.theme.rememberArtworkAccent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.material3.Surface
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.sp
import com.leejlredstar.redefinencm.kmp.ui.adaptive.LocalWindowFold
import com.leejlredstar.redefinencm.kmp.ui.amll.AmllArtworkBackdrop
import com.leejlredstar.redefinencm.kmp.ui.amll.LandscapeNowPlayingLyrics
import com.leejlredstar.redefinencm.kmp.ui.amll.amllLyricViewport
import com.leejlredstar.redefinencm.kmp.ui.amll.amllNavigationBarOverlap
import com.leejlredstar.redefinencm.kmp.ui.amll.amllStatusBarOverlap
import com.leejlredstar.redefinencm.kmp.ui.amll.rememberAmllArtworkPalette
import com.leejlredstar.redefinencm.kmp.ui.amll.rememberDisplayedAmllPalette
import com.leejlredstar.redefinencm.kmp.ui.theme.DarkColors
import com.leejlredstar.redefinencm.kmp.ui.theme.buildContentAccentPalette
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackFold
import com.leejlredstar.redefinencm.kmp.ui.component.ReflowEntry
import com.leejlredstar.redefinencm.kmp.ui.component.ReflowProgress
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackPaneArrangement
import com.leejlredstar.redefinencm.kmp.ui.component.PlaybackReflowTarget
import com.leejlredstar.redefinencm.kmp.ui.component.hasExpandedPlaybackWidth
import com.leejlredstar.redefinencm.kmp.ui.component.inPlaybackPane
import com.leejlredstar.redefinencm.kmp.ui.component.isWidePlaybackViewport
import com.leejlredstar.redefinencm.kmp.ui.component.playbackPaneArrangement
import com.leejlredstar.redefinencm.kmp.ui.component.playbackSafeContent
import com.leejlredstar.redefinencm.kmp.ui.component.rememberPlaybackReflow
import com.leejlredstar.redefinencm.kmp.ui.component.placementIn
import com.leejlredstar.redefinencm.kmp.ui.component.reflowPlacement
import com.leejlredstar.redefinencm.kmp.ui.component.reflowScale

/**
 * The Now Playing entry page for the host media session.
 *
 * Portrait and constrained windows keep the expressive artwork and transport stack. Wider
 * windows pair a persistent transport deck with the same AMLL viewport used by the dedicated
 * lyrics page, which still opens from the quotation-mark action.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
internal fun NowPlayingScreen(
    onBack: () -> Unit,
    onOpenLyrics: () -> Unit,
    player: PlatformPlayer,
) {
    val nowPlaying = rememberNowPlayingUiState(player)
    val media = nowPlaying.media
    val reducedMotion = !player.motion || rememberReducedMotionEnabled()
    val lyricsEnabled = player.showLyrics && nowPlaying.hasMedia
    val onOpenOriginal = if (player.canOpenOriginal) player::openOriginal else null
    val motionScheme = MaterialTheme.motionScheme

    val artworkAccent = rememberArtworkAccent(
        requestKey = media?.artwork,
        fallback = MaterialTheme.colorScheme.primaryContainer,
        animationSpec = motionScheme.slowEffectsSpec(),
        label = "nowPlayingAccent",
    )
    val palette = artworkAccent.palette
    val extractAccent = artworkAccent.extract
    val controlsScroll = rememberScrollState()

    BoxWithConstraints(Modifier.fillMaxSize().semantics { contentDescription = strings.nowPlaying }) {
        val wideWindow = isWidePlaybackViewport(maxWidth, maxHeight)
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val safeInsets = WindowInsets.playbackSafeContent
        val left = safeInsets.getLeft(density, direction).coerceAtMost(constraints.maxWidth)
        val top = safeInsets.getTop(density).coerceAtMost(constraints.maxHeight)
        val safePane = IntRect(
            left, top,
            (constraints.maxWidth - safeInsets.getRight(density, direction)).coerceAtLeast(left),
            (constraints.maxHeight - safeInsets.getBottom(density)).coerceAtLeast(top),
        )
        val full = IntRect(0, 0, safePane.width, safePane.height)
        val safeOrigin = IntOffset(left, top)
        // The window's own bottom edge. Only the inline landscape lyrics may reach it.
        val bottomInset = (constraints.maxHeight - safePane.bottom).coerceAtLeast(0)
        val fold = LocalWindowFold.current?.let { PlaybackFold(it, safeOrigin) }
        val landscape = if (lyricsEnabled) landscapePlayerPanes(full, density, fold, wideWindow) else null
        val (artPane, controlPane) = nowPlayingPanes(full, density, fold, wideWindow)
        val layout = nowPlayingReflowLayout(full, artPane, controlPane, density)
        val reflow = rememberPlaybackReflow(
            enabled = true,
            target = if (controlPane.isEmpty) null else PlaybackReflowTarget(
                full, fold?.placementIn(full), layout.copy(landscapeLyrics = landscape != null),
                hasExpandedPlaybackWidth(with(density) { full.width.toDp() }),
            ),
            reducedMotion = reducedMotion,
        )
        if (landscape != null) {
            DeclareSystemBarBackground(dark = true)
            val loadedPalette = rememberAmllArtworkPalette(media?.artwork)
            val backdropArtwork = rememberDisplayedAmllPalette(loadedPalette, keepWhileLoading = !reducedMotion)
            val deckAccent = backdropArtwork.accent ?: DarkColors.primaryContainer
            val darkPalette = remember(deckAccent) { buildContentAccentPalette(deckAccent, DarkColors) }
            // The backdrop spans the window. Only the lyrics can extend past the safe panes.
            AmllArtworkBackdrop(
                colors = backdropArtwork.backdrop,
                animate = nowPlaying.isPlaying && loadedPalette?.hasArtwork == true,
                reducedMotion = reducedMotion,
                modifier = Modifier.matchParentSize(),
            )
            val statusBarOverlap = amllStatusBarOverlap(top, density)
            val navigationBarOverlap = amllNavigationBarOverlap(bottomInset, density)
            val lyricViewport = amllLyricViewport(
                landscape.lyrics,
                statusBarOverlap,
                fold,
                navigationBarOverlap,
            )
            LandscapeNowPlayingLayout(
                panes = landscape,
                safeOrigin = safeOrigin,
                lyricViewport = lyricViewport,
                player = player,
                onBack = onBack,
                onOpenLyrics = onOpenLyrics,
                hasMedia = nowPlaying.hasMedia,
                palette = darkPalette,
                artwork = { modifier ->
                    NowPlayingArtwork(
                        player = player,
                        media = media,
                        isPlaying = nowPlaying.isPlaying,
                        palette = darkPalette,
                        reducedMotion = reducedMotion,
                        onArtworkLoaded = extractAccent,
                        onOpenLyrics = onOpenLyrics,
                        modifier = modifier.reflowScale(reflow, start = 0.92f),
                        landscape = true,
                    )
                },
                controls = { scale, short, thumbnail ->
                    LandscapeTrackControls(
                        player = player,
                        state = nowPlaying,
                        scale = scale,
                        short = short,
                        onSeek = { position -> if (player.currentMedia.value?.id == media?.id) player.seekTo(position) },
                        onOpenOriginal = onOpenOriginal,
                        thumbnail = thumbnail,
                        title = { textScale, modifier ->
                            LandscapeTrackTitle(media, reducedMotion, textScale, modifier)
                        },
                    )
                },
                lyrics = { topOverlap, modifier ->
                    LandscapeNowPlayingLyrics(
                        player = player,
                        mediaId = media?.id,
                        androidPresentation = true,
                        reducedMotion = reducedMotion,
                        palette = darkPalette,
                        topOverlap = topOverlap,
                        modifier = modifier,
                    )
                },
            )
        } else {
            DeclareSystemBarBackground(dark = palette.pageStart.luminance() < 0.5f)
            Box(Modifier.matchParentSize().drawWithCache {
                val background = Brush.verticalGradient(listOf(
                    palette.pageStart,
                    palette.pageMiddle,
                    palette.pageEnd,
                ))
                onDrawBehind { drawRect(background) }
            })
            val artwork: @Composable (Modifier) -> Unit = { modifier ->
                NowPlayingArtwork(
                    player = player,
                    media = media,
                    isPlaying = nowPlaying.isPlaying,
                    palette = palette,
                    reducedMotion = reducedMotion,
                    onArtworkLoaded = extractAccent,
                    onOpenLyrics = onOpenLyrics.takeIf { lyricsEnabled },
                    modifier = modifier,
                )
            }
            val header: @Composable (Modifier, Boolean) -> Unit = { modifier, tight ->
                NowPlayingTopBar(
                    palette = palette,
                    onBack = onBack,
                    onSettings = player::openSettings,
                    onOpenOriginal = onOpenOriginal,
                    tight = tight,
                    modifier = modifier,
                )
            }
            val controls: @Composable (Boolean, Boolean, ReflowProgress?) -> Unit = { short, tight, reflow ->
                NowPlayingTitle(
                    media = media,
                    player = player,
                    reducedMotion = reducedMotion,
                    palette = palette,
                    tight = tight,
                )
                Spacer(Modifier.height(if (tight) 4.dp else 20.dp))
                NowPlayingProgress(
                    nowPlaying = nowPlaying,
                    palette = palette,
                    reducedMotion = reducedMotion,
                    onSeek = player::seekTo,
                )
                Spacer(Modifier.height(if (tight) 4.dp else 20.dp))
                if (player.waitingForSession && onOpenOriginal != null) {
                    WaitingForSession(onOpenOriginal, palette.onPageMiddle)
                } else NowPlayingTransport(
                    isPlaying = nowPlaying.isPlaying,
                    canPrevious = nowPlaying.canPrevious,
                    canToggle = nowPlaying.canToggle,
                    canNext = nowPlaying.canNext,
                    compact = short,
                    tight = tight,
                    palette = palette,
                    onPrevious = player::seekToPrevious,
                    onPlayPause = player::togglePlayPause,
                    onNext = player::seekToNext,
                    reflow = reflow,
                )
            }
            val toolbar: @Composable (Boolean) -> Unit = { tight ->
                NowPlayingToolbar(
                    palette = palette,
                    player = player,
                    onLyrics = onOpenLyrics.takeIf { lyricsEnabled },
                    tight = tight,
                )
            }
            if (!controlPane.isEmpty) {
                Box(Modifier.inPlaybackPane(safePane)) {
                    AdaptiveNowPlayingLayout(artPane, controlPane, layout, reflow, controlsScroll, artwork, header, controls, toolbar)
                }
            }
        }
    }
}

internal data class NowPlayingReflowLayout(
    val arrangement: PlaybackPaneArrangement,
    val showInlineArtwork: Boolean,
    val tightControls: Boolean,
    val shortTransport: Boolean,
    val headerInScroll: Boolean,
    val narrowMargins: Boolean,
    val landscapeLyrics: Boolean = false,
)

/** A short control pane scrolls instead of shrinking touch targets or clipping the action row. */
@Composable
private fun AdaptiveNowPlayingLayout(
    artPane: IntRect?,
    controlPane: IntRect,
    layout: NowPlayingReflowLayout,
    reflow: ReflowProgress?,
    scroll: ScrollState,
    artwork: @Composable (Modifier) -> Unit,
    header: @Composable (Modifier, Boolean) -> Unit,
    controls: @Composable (short: Boolean, tight: Boolean, reflow: ReflowProgress?) -> Unit,
    toolbar: @Composable (tight: Boolean) -> Unit,
) {
    if (artPane != null) {
        Box(
            Modifier.inPlaybackPane(artPane).padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            artwork(Modifier.widthIn(max = 520.dp).reflowScale(reflow, start = 0.92f))
        }
    }
    val tight = layout.tightControls
    val sidePadding = if (layout.narrowMargins) 8.dp else ExpressiveLayout.PageHorizontalPadding
    NowPlayingControlsPane(
        modifier = Modifier.inPlaybackPane(controlPane).padding(horizontal = sidePadding),
        tight = tight,
        headerInScroll = layout.headerInScroll,
        scroll = scroll,
        header = header,
        artwork = if (layout.showInlineArtwork) {
            { artwork(Modifier.fillMaxSize().reflowScale(reflow, start = 0.92f)) }
        } else null,
    ) {
        controls(layout.shortTransport, tight, reflow)
        Spacer(Modifier.height(if (tight) 4.dp else 28.dp))
        toolbar(tight)
    }
}

/**
 * Keep the complete control deck in view. Measure it at its real width (including font scale
 * and wrapped toolbar), then give the cover the remaining height. Only a pane too
 * short for the controls themselves needs to scroll.
 */
@Composable
private fun NowPlayingControlsPane(
    modifier: Modifier,
    tight: Boolean,
    headerInScroll: Boolean,
    scroll: ScrollState,
    header: @Composable (Modifier, Boolean) -> Unit,
    artwork: (@Composable () -> Unit)?,
    controls: @Composable () -> Unit,
) {
    Column(modifier) {
        if (!headerInScroll) header(Modifier, tight)
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val availableHeight = constraints.maxHeight
            val verticalPadding = if (tight) 4.dp else 16.dp
            val panelModifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(scroll)
            val deck: @Composable () -> Unit = {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = verticalPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (headerInScroll) header(Modifier, true)
                    controls()
                }
            }
            if (artwork == null) {
                Box(panelModifier) { deck() }
            } else {
                Layout(
                    modifier = panelModifier,
                    content = {
                        Box { artwork() }
                        deck()
                    },
                ) { (cover, transport), bounds ->
                    val width = bounds.maxWidth
                    val measuredControls = transport.measure(Constraints.fixedWidth(width))
                    val gap = 12.dp.roundToPx()
                    val coverSize = stackedPlayerArtworkSize(width, availableHeight, measuredControls.height, gap)
                    val measuredCover = if (coverSize > 0) cover.measure(Constraints.fixed(coverSize, coverSize)) else null
                    val controlsTop = if (measuredCover != null) coverSize + gap else 0
                    layout(width, controlsTop + measuredControls.height) {
                        measuredCover?.placeRelative((width - coverSize) / 2, 0)
                        measuredControls.placeRelative(0, controlsTop)
                    }
                }
            }
        }
    }
}

internal fun Density.stackedPlayerArtworkSize(
    availableWidth: Int,
    availableHeight: Int,
    controlsHeight: Int,
    gap: Int,
): Int = minOf(availableWidth, availableHeight - controlsHeight - gap, 420.dp.roundToPx())
    .takeIf { it >= 64.dp.roundToPx() } ?: 0

internal fun nowPlayingReflowLayout(
    full: IntRect,
    artPane: IntRect?,
    controlPane: IntRect,
    density: Density,
): NowPlayingReflowLayout = with(density) {
    val height = controlPane.height.toDp()
    val width = controlPane.width.toDp()
    NowPlayingReflowLayout(
        arrangement = playbackPaneArrangement(full, controlPane, artPane),
        showInlineArtwork = artPane == null && height >= 400.dp,
        tightControls = height < 420.dp || width < 340.dp,
        shortTransport = height < 600.dp,
        headerInScroll = height < 144.dp,
        narrowMargins = width < 320.dp,
    )
}

internal fun nowPlayingPanes(
    full: IntRect,
    density: Density,
    fold: PlaybackFold?,
    wideWindow: Boolean,
): Pair<IntRect?, IntRect> = with(density) {
    val placement = fold?.placementIn(full)
    if (placement != null) {
        val folded = placement.split
        // Give the artwork its own pane only when the control pane can show a complete player.
        if (folded != null && folded.first.width.toDp() >= 192.dp && folded.first.height.toDp() >= 192.dp &&
            folded.second.width.toDp() >= 320.dp && folded.second.height.toDp() >= 420.dp
        ) {
            return folded.first to folded.second
        }
        return null to placement.single
    }
    val short = full.height.toDp() < 420.dp
    // The overall aspect ratio already rules out near-square and portrait windows. Budget
    // the two panes from usable width instead of requiring another expanded-width breakpoint
    // after the landscape gesture insets have been taken out.
    if (wideWindow && full.height.toDp() >= 192.dp && full.width.toDp() >= (if (short) 560.dp else 720.dp)) {
        val split = (full.width * 0.42f).toInt()
        IntRect(0, 0, split, full.height) to IntRect(split, 0, full.width, full.height)
    } else {
        null to full
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingTopBar(
    palette: ContentAccentPalette,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onOpenOriginal: (() -> Unit)?,
    tight: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (tight) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CollapsePlayerButton(onClick = onBack, palette = palette, tight = tight)
        val actionSize = if (tight) {
            Modifier.size(ExpressiveLayout.MinimumTouchTarget)
        } else {
            Modifier.size(IconButtonDefaults.mediumContainerSize())
        }
        // Balance the second trailing action when there is space to keep the title centred.
        if (!tight && onOpenOriginal != null && LocalDensity.current.fontScale <= 1.3f) Spacer(actionSize)
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = strings.nowPlaying,
                style = MaterialTheme.typography.labelLarge,
                color = palette.onPageStart,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val actionColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = Color.Transparent,
            contentColor = palette.secondaryOnPageStart,
        )
        FlowRow(horizontalArrangement = Arrangement.End) {
            FilledTonalIconButton(
                onClick = onSettings,
                shapes = IconButtonDefaults.shapes(),
                modifier = actionSize,
                colors = actionColors,
            ) {
                Icon(imageVector = AppIcons.Settings, contentDescription = strings.settings)
            }
            if (onOpenOriginal != null) FilledTonalIconButton(
                onClick = onOpenOriginal,
                shapes = IconButtonDefaults.shapes(),
                modifier = actionSize,
                colors = actionColors,
            ) {
                Icon(imageVector = AppIcons.OpenInNew, contentDescription = strings.openOriginal)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollapsePlayerButton(
    onClick: () -> Unit,
    palette: ContentAccentPalette,
    tight: Boolean,
    modifier: Modifier = Modifier,
) {
    val buttonSize = if (tight) {
        Modifier.size(ExpressiveLayout.MinimumTouchTarget)
    } else {
        Modifier.size(IconButtonDefaults.mediumContainerSize())
    }
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier
            .then(buttonSize)
            .semantics { contentDescription = strings.collapsePlayer },
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = palette.quietContainer,
            contentColor = palette.onQuietContainer,
        ),
    ) {
        Icon(
            imageVector = AppIcons.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
        )
    }
}

/**
 * The artwork. Tapped: opens the lyrics. Held: the frame blooms into a cookie
 * (`ExpressiveArtwork`'s press morph). Paused: it settles to 86%, Apple Music's cue that
 * nothing is moving.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingArtwork(
    player: PlatformPlayer,
    media: MediaInfo?,
    isPlaying: Boolean,
    palette: ContentAccentPalette,
    reducedMotion: Boolean,
    onArtworkLoaded: (Bitmap) -> Unit,
    onOpenLyrics: (() -> Unit)?,
    modifier: Modifier = Modifier,
    landscape: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val controls by rememberUpdatedState(player)
    val restingScale = when {
        isPlaying || media == null || (landscape && reducedMotion) -> 1f
        landscape -> 0.96f
        else -> 0.86f
    }
    val scale by animateFloatAsState(
        targetValue = restingScale,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "nowPlayingArtworkScale",
    )
    val frameShape = if (landscape) RoundedCornerShape(6.dp) else MaterialTheme.shapes.extraLarge
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .dropShadow(
                shape = frameShape,
                shadow = Shadow(
                    radius = 36.dp,
                    color = lerp(Color.Black, palette.accent, 0.25f),
                    spread = 0.dp,
                    offset = DpOffset(x = 0.dp, y = 18.dp),
                    alpha = 0.32f,
                ),
            )
            .pointerInput(player.playbackOccurrence.value, media?.id, player.canNext, player.canPrevious) {
                if (!player.canNext && !player.canPrevious) return@pointerInput
                val threshold = 56.dp.toPx().coerceAtMost(size.width * .3f)
                var delta = 0f
                detectHorizontalDragGestures(
                    onDragStart = { delta = 0f },
                    onHorizontalDrag = { change, distance -> delta += distance; change.consume() },
                    onDragEnd = {
                        when {
                            delta < -threshold && controls.canNext -> controls.seekToNext()
                            delta > threshold && controls.canPrevious -> controls.seekToPrevious()
                        }
                    },
                )
            }
            .then(if (onOpenLyrics == null) Modifier else Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = strings.openLyrics,
                onClick = onOpenLyrics,
            )),
    ) {
        ExpressiveArtwork(
            model = media?.artwork,
            contentDescription = media?.title?.let { strings.artworkOf(it) },
            modifier = Modifier.matchParentSize(),
            shape = frameShape,
            containerColor = palette.quietContainer,
            contentColor = palette.onQuietContainer,
            pressInteractionSource = interactionSource.takeUnless { landscape },
            onImageLoaded = onArtworkLoaded,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingTitle(
    media: MediaInfo?,
    player: PlatformPlayer,
    reducedMotion: Boolean,
    palette: ContentAccentPalette,
    tight: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The words change at the swap; they cross-fade there rather than cut.
        Crossfade(
            targetState = media,
            animationSpec = if (reducedMotion) snap() else tween(TITLE_CROSSFADE_MILLIS),
            label = "nowPlayingTitle",
            modifier = Modifier.weight(1f),
        ) { track ->
            Column {
                Text(
                    text = track?.title?.takeIf(String::isNotBlank) ?: strings.notPlaying,
                    style = if (tight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    color = palette.onPageMiddle,
                    maxLines = 1,
                    overflow = if (reducedMotion) TextOverflow.Ellipsis else TextOverflow.Clip,
                    modifier = if (reducedMotion) Modifier else Modifier.basicMarquee(),
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NowPlayingCredits(
                        artist = track?.artist,
                        color = palette.secondaryOnPageMiddle,
                        reducedMotion = reducedMotion,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        FilledIconToggleButton(
            checked = player.isFavorite,
            onCheckedChange = { player.favorite() },
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = if (tight) Modifier.size(48.dp) else Modifier.size(IconButtonDefaults.mediumContainerSize()),
            enabled = player.canFavorite,
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = palette.quietContainer,
                contentColor = palette.onQuietContainer,
                disabledContainerColor = palette.quietContainer.copy(alpha = 0.60f),
                disabledContentColor = palette.onQuietContainer.copy(alpha = 0.38f),
                checkedContainerColor = palette.container,
                checkedContentColor = palette.onContainer,
            ),
        ) {
            Icon(
                imageVector = if (player.isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                contentDescription = if (player.isFavorite) strings.liked else strings.like,
                modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun LandscapeTrackTitle(media: MediaInfo?, reducedMotion: Boolean, scale: Float, modifier: Modifier) {
    Crossfade(
        targetState = media?.let { Triple(it.id, it.title, it.artist) },
        modifier = modifier,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "landscapeTrackTitle",
    ) { track ->
        Column {
            Text(
                text = track?.second?.takeIf(String::isNotBlank) ?: strings.notPlaying,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = (20f * scale).sp, lineHeight = (24f * scale).sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = if (reducedMotion) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = if (reducedMotion) Modifier else Modifier.basicMarquee(),
            )
            val secondary = Color.White.copy(alpha = 0.78f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                NowPlayingCredits(
                    artist = track?.third,
                    color = secondary,
                    reducedMotion = reducedMotion,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (16f * scale).sp, lineHeight = (20f * scale).sp, letterSpacing = 0.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun NowPlayingCredits(
    artist: String?,
    color: Color,
    reducedMotion: Boolean,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    Box {
        Text(
            text = artist?.takeIf(String::isNotBlank) ?: strings.pickSongToStart,
            style = style,
            color = color,
            maxLines = 1,
            overflow = if (reducedMotion) TextOverflow.Ellipsis else TextOverflow.Clip,
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .then(if (reducedMotion) Modifier else Modifier.basicMarquee()),
        )
    }
}

/**
 * A seekable slider whose track is the expressive wavy indicator: it ripples while audio is
 * moving and lies flat while paused or being dragged, so the wave itself reads as playback.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingProgress(
    nowPlaying: NowPlayingUiState,
    palette: ContentAccentPalette,
    reducedMotion: Boolean,
    onSeek: (Long) -> Unit,
) {
    val seek = rememberSeekDragState(nowPlaying.media?.id)
    val totalDuration = nowPlaying.totalDuration
    val seekable = nowPlaying.canSeek && totalDuration > 0L
    val sliderValue = seek.progressFor(nowPlaying.progress)
    val displayPosition = seek.positionFor(nowPlaying.safePosition, totalDuration)
    val amplitude by animateFloatAsState(
        targetValue = if (nowPlaying.isPlaying && !seek.isDragging && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "nowPlayingWaveAmplitude",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val thumbColors = SliderDefaults.colors(
        thumbColor = palette.onPageMiddle,
        disabledThumbColor = palette.secondaryOnPageMiddle,
    )

    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = sliderValue,
            onValueChange = seek::preview,
            onValueChangeFinished = { seek.commit(totalDuration)?.let(onSeek) },
            enabled = seekable,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .semantics { contentDescription = strings.playbackPosition },
            thumb = {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    colors = thumbColors,
                    enabled = seekable,
                )
            },
            track = { state ->
                LinearWavyProgressIndicator(
                    progress = { state.value },
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.accent,
                    trackColor = palette.onPageMiddle.copy(alpha = 0.24f),
                    amplitude = { amplitude },
                )
            },
        )
        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                val clockStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(
                    text = formatPlaybackClock(displayPosition),
                    style = clockStyle,
                    color = palette.onPageMiddle,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatPlaybackClock(totalDuration),
                    style = clockStyle,
                    color = palette.secondaryOnPageMiddle,
                )
            }
        }
    }
}

@Composable
internal fun WaitingForSession(onOpenOriginal: () -> Unit, color: Color) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(strings.waitingForSession, style = MaterialTheme.typography.bodyMedium, color = color)
        FilledTonalButton(onClick = onOpenOriginal) { Text(strings.openOriginal) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingTransport(
    isPlaying: Boolean,
    canPrevious: Boolean,
    canToggle: Boolean,
    canNext: Boolean,
    compact: Boolean,
    tight: Boolean,
    palette: ContentAccentPalette,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    reflow: ReflowProgress?,
) {
    val tonalColors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = palette.quietContainer,
        contentColor = palette.onQuietContainer,
        disabledContainerColor = palette.quietContainer.copy(alpha = 0.60f),
        disabledContentColor = palette.onQuietContainer.copy(alpha = 0.38f),
    )
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val metrics = nowPlayingTransportMetrics(constraints.maxWidth, density, compact, tight)
        val fits = metrics.fits(constraints.maxWidth, density)
        val buttons: @Composable () -> Unit = {
            FilledTonalIconButton(
                onClick = onPrevious,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(metrics.skip),
                enabled = canPrevious,
                colors = tonalColors,
            ) {
                Icon(
                    imageVector = AppIcons.SkipPrevious,
                    contentDescription = strings.previous,
                    modifier = Modifier.size(metrics.skipIcon),
                )
            }
            // The wide extra-large toggle: round while paused, squarer while playing, and it morphs
            // through the press. This is the M3 Expressive media play/pause affordance.
            FilledIconToggleButton(
                checked = isPlaying,
                onCheckedChange = { onPlayPause() },
                shapes = IconButtonDefaults.toggleableShapes(),
                modifier = Modifier.size(metrics.play),
                enabled = canToggle,
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                    checkedContainerColor = palette.accent,
                    checkedContentColor = palette.onAccent,
                    disabledContainerColor = palette.accent.copy(alpha = 0.12f),
                    disabledContentColor = palette.onAccent.copy(alpha = 0.38f),
                ),
            ) {
                Icon(
                    imageVector = if (isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                    contentDescription = if (isPlaying) strings.pause else strings.play,
                    modifier = Modifier.size(metrics.playIcon),
                )
            }
            FilledTonalIconButton(
                onClick = onNext,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(metrics.skip),
                enabled = canNext,
                colors = tonalColors,
            ) {
                Icon(
                    imageVector = AppIcons.SkipNext,
                    contentDescription = strings.next,
                    modifier = Modifier.size(metrics.skipIcon),
                )
            }
        }
        val entry = Modifier.reflowPlacement(reflow, ReflowEntry.TowardEndFromCenter)
        if (fits) {
            Row(
                modifier = entry,
                horizontalArrangement = Arrangement.spacedBy(metrics.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) { buttons() }
        } else {
            // Truly tiny windows stack the whole group instead of orphaning one button.
            Column(
                modifier = entry,
                verticalArrangement = Arrangement.spacedBy(metrics.gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { buttons() }
        }
    }
}

internal data class NowPlayingTransportMetrics(
    val skip: DpSize,
    val play: DpSize,
    val skipIcon: Dp,
    val playIcon: Dp,
    val gap: Dp,
) {
    fun fits(widthPx: Int, density: Density): Boolean = with(density) {
        skip.width.roundToPx() * 2 + play.width.roundToPx() + gap.roundToPx() * 2 <= widthPx
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun nowPlayingTransportMetrics(
    widthPx: Int,
    density: Density,
    compact: Boolean,
    tight: Boolean,
): NowPlayingTransportMetrics {
    val wide = IconButtonDefaults.IconButtonWidthOption.Wide
    val roomy = NowPlayingTransportMetrics(
        IconButtonDefaults.largeContainerSize(), IconButtonDefaults.extraLargeContainerSize(wide),
        IconButtonDefaults.largeIconSize, IconButtonDefaults.extraLargeIconSize, 16.dp,
    )
    val standard = NowPlayingTransportMetrics(
        IconButtonDefaults.mediumContainerSize(), IconButtonDefaults.largeContainerSize(wide),
        IconButtonDefaults.mediumIconSize, IconButtonDefaults.largeIconSize, 16.dp,
    )
    return when {
        !compact && !tight && roomy.fits(widthPx, density) -> roomy
        !tight && standard.fits(widthPx, density) -> standard
        else -> NowPlayingTransportMetrics(DpSize(48.dp, 48.dp), DpSize(60.dp, 48.dp), 24.dp, 32.dp, 4.dp)
    }
}

/**
 * The floating toolbar. Its action button is the quotation-mark lyrics button, the same
 * place Apple Music keeps its lyrics control; the body carries the host actions.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingToolbar(
    palette: ContentAccentPalette,
    player: PlatformPlayer,
    onLyrics: (() -> Unit)?,
    tight: Boolean,
) {
    val actions: @Composable () -> Unit = {
        val disabledInk = palette.onQuietContainer.copy(alpha = 0.38f)
        val actionColors = IconButtonDefaults.iconButtonColors(
            contentColor = palette.onQuietContainer,
            disabledContentColor = disabledInk,
        )
        val actionSize = Modifier.size(ExpressiveLayout.MinimumTouchTarget)
        PlayModeButton(
            player = player,
            modifier = actionSize,
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = palette.onQuietContainer,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = disabledInk,
                checkedContainerColor = palette.container,
                checkedContentColor = palette.onContainer,
            ),
        )
        IconButton(
            onClick = player::openQueue,
            modifier = actionSize,
            shapes = IconButtonDefaults.shapes(),
            enabled = player.canOpenQueue,
            colors = actionColors,
        ) {
            Icon(imageVector = AppIcons.QueueMusic, contentDescription = strings.queue)
        }
        IconButton(
            onClick = player::openComments,
            modifier = actionSize,
            shapes = IconButtonDefaults.shapes(),
            enabled = player.canComment,
            colors = actionColors,
        ) {
            Icon(imageVector = AppIcons.Comment, contentDescription = strings.comments)
        }
    }
    if (tight) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.quietContainer,
            contentColor = palette.onQuietContainer,
        ) {
            FlowRow(horizontalArrangement = Arrangement.Center) {
                actions()
                if (onLyrics != null) FilledIconButton(
                    onClick = onLyrics,
                    modifier = Modifier.size(ExpressiveLayout.MinimumTouchTarget),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = palette.container,
                        contentColor = palette.onContainer,
                    ),
                ) {
                    Icon(AppIcons.FormatQuote, contentDescription = strings.lyrics)
                }
            }
        }
        return
    }
    if (onLyrics == null) {
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = palette.quietContainer,
                toolbarContentColor = palette.onQuietContainer,
            ),
        ) { actions() }
        return
    }
    HorizontalFloatingToolbar(
        expanded = true,
        floatingActionButton = {
            // The toolbar's fabContainerColor below does not reach this button: the FAB reads its
            // own containerColor default (tertiaryContainer), so the artwork accent is passed here.
            FloatingToolbarDefaults.VibrantFloatingActionButton(
                onClick = onLyrics,
                modifier = Modifier.semantics { contentDescription = strings.lyrics },
                containerColor = palette.container,
                contentColor = palette.onContainer,
            ) {
                Icon(imageVector = AppIcons.FormatQuote, contentDescription = null)
            }
        },
        colors = FloatingToolbarColors(
            toolbarContainerColor = palette.quietContainer,
            toolbarContentColor = palette.onQuietContainer,
            fabContainerColor = palette.container,
            fabContentColor = palette.onContainer,
        ),
        content = { actions() },
    )
}

private const val TITLE_CROSSFADE_MILLIS = 480
