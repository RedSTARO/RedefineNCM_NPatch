// From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
// Modified 2026-12-16: route both action rows to the host's playback controls.
package com.leejlredstar.redefinencm.kmp.ui.component

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.MediaInfo
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AutoHideMiniPlayerController(
    player: PlatformPlayer,
    lyricArtworkPalette: ContentAccentPalette,
    modifier: Modifier = Modifier,
    initialExpanded: Boolean = true,
    showCollapsedWhenHidden: Boolean = true,
    collapsedHostFillsWidth: Boolean = false,
    autoHideDelayMillis: Long = 3_600L,
    reducedMotion: Boolean = false,
    forceOpaqueSurfaces: Boolean = false,
    externalRevealRequest: Int = 0,
    islandModifier: Modifier = Modifier,
) {
    val nowPlaying = rememberNowPlayingUiState(player)
    val media = nowPlaying.media
    val isPlaying = nowPlaying.isPlaying
    val position = nowPlaying.position
    val timeline = player.timeline
    val hasPosition by remember(timeline) { derivedStateOf { timeline.value != null } }
    val occurrence by player.playbackOccurrence
    val controlsScroll = rememberScrollState()
    var visible by rememberSaveable { mutableStateOf(initialExpanded) }
    var revealRequest by remember { mutableIntStateOf(0) }
    var islandHasFocus by remember { mutableStateOf(false) }
    val islandHasKeyboardFocus = islandHasFocus && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val seekInteractionSource = remember { MutableInteractionSource() }
    val seekDragged by seekInteractionSource.collectIsDraggedAsState()
    val seekPressed by seekInteractionSource.collectIsPressedAsState()
    // A mouse resting on the island keeps it open too, so it does not vanish from under the
    // pointer.
    val islandHoverSource = remember { MutableInteractionSource() }
    val islandHovered by islandHoverSource.collectIsHoveredAsState()

    val hasMedia = nowPlaying.hasMedia
    val totalDuration = nowPlaying.totalDuration
    val progress = nowPlaying.progress
    val accentPalette = lyricArtworkPalette

    fun reveal() {
        visible = true
        revealRequest += 1
    }

    fun collapse() { visible = false }

    LaunchedEffect(externalRevealRequest) {
        if (externalRevealRequest > 0) reveal()
    }

    val accessibility = LocalAccessibilityManager.current
    val delayMillis = autoHideDelayMillis.coerceAtLeast(0L).let { millis ->
        accessibility?.calculateRecommendedTimeoutMillis(
            millis, containsIcons = true, containsText = true, containsControls = true,
        ) ?: millis
    }
    val pinned = rememberAccessibilityEnabled()
    LaunchedEffect(pinned) { if (pinned) reveal() }
    val pauseAutoHide = pinned || islandHovered || islandHasKeyboardFocus || seekDragged || seekPressed || controlsScroll.isScrollInProgress
    LaunchedEffect(visible, revealRequest, pauseAutoHide, delayMillis) {
        if (visible && !pauseAutoHide) {
            delay(delayMillis)
            collapse()
        }
    }

    // Keep the host transparent. An opaque fill in this box shows around the rounded cards
    // inside NativeAmllScreen while AnimatedContent scales between states.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val adaptive = maxHeight < 420.dp || maxWidth < 360.dp
        AnimatedContent(
            targetState = visible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
                .then(islandModifier)
                .hoverable(islandHoverSource)
                .onFocusChanged { islandHasFocus = it.hasFocus }
                .focusGroup(),
            contentAlignment = Alignment.BottomCenter,
            transitionSpec = {
                fullLyricControllerTransform(
                    expanding = targetState,
                    reducedMotion = reducedMotion,
                )
            },
            label = "FullLyricControllerTransform",
        ) { expanded ->
            if (expanded) {
                FullLyricControlConsole(
                    player = player,
                    nowPlaying = nowPlaying,
                    occurrence = occurrence,
                    hasPosition = hasPosition,
                    accentPalette = accentPalette,
                    forceOpaqueSurfaces = forceOpaqueSurfaces,
                    compact = adaptive,
                    seekInteractionSource = seekInteractionSource,
                    modifier = Modifier.verticalScroll(controlsScroll),
                    onReveal = ::reveal,
                    onCollapse = ::collapse,
                    onSeek = { targetPosition ->
                        reveal()
                        player.seekTo(targetPosition)
                    },
                    onPrevious = {
                        reveal()
                        player.seekToPrevious()
                    },
                    onPlayPause = {
                        reveal()
                        player.togglePlayPause()
                    },
                    onNext = {
                        reveal()
                        player.seekToNext()
                    },
                )
            } else if (showCollapsedWhenHidden) {
                CollapsedProgressController(
                    media = media,
                    hasMedia = hasMedia,
                    hasPosition = hasPosition,
                    isPlaying = isPlaying,
                    position = position,
                    totalDuration = totalDuration,
                    progress = progress,
                    accentPalette = accentPalette,
                    forceOpaqueSurface = forceOpaqueSurfaces,
                    onReveal = ::reveal,
                    onTogglePlayPause = if (nowPlaying.canToggle) player::togglePlayPause else null,
                    onPrevious = if (nowPlaying.canPrevious) player::seekToPrevious else null,
                    onNext = if (nowPlaying.canNext) player::seekToNext else null,
                    fillHostWidth = collapsedHostFillsWidth || adaptive,
                    reducedMotion = reducedMotion,
                )
            }
        }
    }
}

// Keep NPatch's user-controlled dismissal when an Android accessibility service is active.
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

private fun fullLyricControllerTransform(
    expanding: Boolean,
    reducedMotion: Boolean,
): ContentTransform {
    if (reducedMotion) {
        return ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = ExitTransition.None,
            sizeTransform = null,
        )
    }

    val bottomCenter = TransformOrigin(pivotFractionX = 0.5f, pivotFractionY = 1f)
    val enterScale = if (expanding) 0.58f else 1.04f
    val exitScale = if (expanding) 1.04f else 0.58f

    return (
        fadeIn(
            animationSpec = tween(
                durationMillis = 140,
                delayMillis = if (expanding) 36 else 72,
                easing = LinearOutSlowInEasing,
            ),
        ) + scaleIn(
            initialScale = enterScale,
            transformOrigin = bottomCenter,
            animationSpec = tween(ExpressiveMotion.LongMillis, easing = FastOutSlowInEasing),
        )
        ) togetherWith (
        fadeOut(
            animationSpec = tween(
                durationMillis = if (expanding) 110 else 150,
                easing = LinearOutSlowInEasing,
            ),
        ) + scaleOut(
            targetScale = exitScale,
            transformOrigin = bottomCenter,
            animationSpec = tween(ExpressiveMotion.EmphasizedMillis, easing = FastOutSlowInEasing),
        )
        )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FullLyricControlConsole(
    player: PlatformPlayer,
    nowPlaying: NowPlayingUiState,
    occurrence: Long,
    hasPosition: Boolean,
    accentPalette: ContentAccentPalette,
    forceOpaqueSurfaces: Boolean,
    compact: Boolean,
    seekInteractionSource: MutableInteractionSource,
    modifier: Modifier,
    onReveal: () -> Unit,
    onCollapse: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ExpandedPlaybackCard(
            nowPlaying = nowPlaying,
            occurrence = occurrence,
            hasPosition = hasPosition,
            accentPalette = accentPalette,
            forceOpaqueSurface = forceOpaqueSurfaces,
            compact = compact,
            seekInteractionSource = seekInteractionSource,
            onReveal = onReveal,
            onCollapse = onCollapse,
            onSeek = onSeek,
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
        )
        val isFavorite = player.isFavorite
        val shuffleEnabled = player.shuffleEnabled
        val modeLabel = player.playModeLabel ?: strings.shuffle
        // Both island layouts restart the idle timer, but only the host changes the state.
        val onFavorite: (Boolean) -> Unit = { onReveal(); player.favorite() }
        val onQueue = { onReveal(); player.openQueue() }
        val onComments = { onReveal(); player.openComments() }
        val onShuffle: (Boolean) -> Unit = { onReveal(); player.changeMode() }
        val actionContainer = accentPalette.quietContainer.copy(
            alpha = if (forceOpaqueSurfaces) 1f else 0.94f,
        )
        // Disabled controls must dim from the dark island's foreground, not the app theme.
        val disabledActionInk = accentPalette.onQuietContainer.copy(alpha = 0.38f)
        val toggleContainer = if (compact) Color.Transparent else actionContainer
        val toggleColors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = toggleContainer,
            contentColor = accentPalette.onQuietContainer,
            disabledContainerColor = toggleContainer,
            disabledContentColor = disabledActionInk,
            checkedContainerColor = accentPalette.container,
            checkedContentColor = accentPalette.onContainer,
        )
        if (compact) {
            val actionColors = IconButtonDefaults.iconButtonColors(
                contentColor = accentPalette.onQuietContainer,
                disabledContentColor = disabledActionInk,
            )
            Surface(
                modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 620.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = actionContainer,
                contentColor = accentPalette.onQuietContainer,
            ) {
                FlowRow(horizontalArrangement = Arrangement.SpaceEvenly) {
                    FilledIconToggleButton(
                        checked = isFavorite,
                        onCheckedChange = onFavorite,
                        enabled = player.canFavorite,
                        modifier = Modifier.size(48.dp),
                        colors = toggleColors,
                    ) {
                        Icon(
                            if (isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                            contentDescription = if (isFavorite) strings.liked else strings.like,
                        )
                    }
                    IconButton(
                        onClick = onQueue,
                        enabled = player.canOpenQueue,
                        modifier = Modifier.size(48.dp),
                        colors = actionColors,
                    ) {
                        Icon(AppIcons.QueueMusic, contentDescription = strings.queue)
                    }
                    IconButton(
                        onClick = onComments,
                        enabled = player.canComment,
                        modifier = Modifier.size(48.dp),
                        colors = actionColors,
                    ) {
                        Icon(AppIcons.Comment, contentDescription = strings.comments)
                    }
                    FilledIconToggleButton(
                        checked = shuffleEnabled,
                        onCheckedChange = onShuffle,
                        enabled = player.canChangeMode,
                        modifier = Modifier.size(48.dp),
                        colors = toggleColors,
                    ) {
                        Icon(if (shuffleEnabled) AppIcons.ShuffleOn else AppIcons.Shuffle, modeLabel)
                    }
                }
            }
            return@Column
        }
        // The original connecting ends and press motion, in the quieter lyrics palette.
        val favoriteInteraction = remember { MutableInteractionSource() }
        val queueInteraction = remember { MutableInteractionSource() }
        val commentsInteraction = remember { MutableInteractionSource() }
        val shuffleInteraction = remember { MutableInteractionSource() }
        val actionColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = actionContainer,
            contentColor = accentPalette.onQuietContainer,
            disabledContainerColor = actionContainer,
            disabledContentColor = disabledActionInk,
        )
        // The overload with overflow builds its own buttons with global theme colors.
        // Keep the lyric palette by supplying these four buttons directly.
        @Suppress("DEPRECATION")
        ButtonGroup(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            // The inner corners of a connected group: small, so the joins read as one strip.
            val joinShape = RoundedCornerShape(8.dp)
            FilledIconToggleButton(
                checked = isFavorite,
                onCheckedChange = onFavorite,
                enabled = player.canFavorite,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .animateWidth(favoriteInteraction),
                shape = ButtonGroupDefaults.connectedLeadingButtonShape,
                interactionSource = favoriteInteraction,
                colors = toggleColors,
            ) {
                Icon(
                    imageVector = if (isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                    contentDescription = if (isFavorite) strings.liked else strings.like,
                )
            }
            FilledTonalIconButton(
                onClick = onQueue,
                enabled = player.canOpenQueue,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .animateWidth(queueInteraction),
                shape = joinShape,
                interactionSource = queueInteraction,
                colors = actionColors,
            ) {
                Icon(AppIcons.QueueMusic, contentDescription = strings.queue)
            }
            FilledTonalIconButton(
                onClick = onComments,
                enabled = player.canComment,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .animateWidth(commentsInteraction),
                shape = joinShape,
                interactionSource = commentsInteraction,
                colors = actionColors,
            ) {
                Icon(AppIcons.Comment, contentDescription = strings.comments)
            }
            FilledIconToggleButton(
                checked = shuffleEnabled,
                onCheckedChange = onShuffle,
                enabled = player.canChangeMode,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .animateWidth(shuffleInteraction),
                shape = ButtonGroupDefaults.connectedTrailingButtonShape,
                interactionSource = shuffleInteraction,
                colors = toggleColors,
            ) {
                Icon(
                    imageVector = if (shuffleEnabled) AppIcons.ShuffleOn else AppIcons.Shuffle,
                    contentDescription = modeLabel,
                )
            }
        }
    }
}

@Composable
private fun ExpandedPlaybackCard(
    nowPlaying: NowPlayingUiState,
    occurrence: Long,
    hasPosition: Boolean,
    accentPalette: ContentAccentPalette,
    forceOpaqueSurface: Boolean,
    compact: Boolean,
    seekInteractionSource: MutableInteractionSource,
    onReveal: () -> Unit,
    onCollapse: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val media = nowPlaying.media
    val hasMedia = nowPlaying.hasMedia
    val totalDuration = nowPlaying.totalDuration
    val seek = rememberSeekDragState(occurrence to media?.id)
    val displayPosition = seek.positionFor(nowPlaying.position, totalDuration)
    val playbackTimeLabel = remember(
        hasMedia,
        displayPosition.coerceAtLeast(0L) / 1_000L,
        totalDuration.coerceAtLeast(0L) / 1_000L,
    ) {
        if (hasMedia) {
            "${formatPlaybackDuration(displayPosition)} / ${formatPlaybackDuration(totalDuration)}"
        } else {
            "0:00 / 0:00"
        }
    }
    val clock: @Composable () -> Unit = {
        if (hasPosition) Text(
            text = playbackTimeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = accentPalette.secondaryOnContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val seekBar: @Composable () -> Unit = {
        if (nowPlaying.canSeek) PlaybackSeekBar(
            state = seek,
            progress = nowPlaying.progress,
            totalDuration = totalDuration,
            enabled = totalDuration > 0L,
            accentPalette = accentPalette,
            onSeek = onSeek,
            onInteractionStart = onReveal,
            interactionSource = seekInteractionSource,
            modifier = Modifier.fillMaxWidth().height(48.dp)
                .semantics { contentDescription = strings.playbackPosition },
        )
    }
    val transport: @Composable () -> Unit = {
        IslandTransportButtons(nowPlaying, accentPalette, onPrevious, onPlayPause, onNext)
    }
    val titleRow: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = media?.title?.takeIf { it.isNotBlank() } ?: strings.notPlaying,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = media?.artist?.takeIf { it.isNotBlank() } ?: strings.chooseSongToPlay,
                        style = MaterialTheme.typography.labelMedium,
                        color = accentPalette.secondaryOnContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onCollapse, modifier = Modifier.size(48.dp)) {
                Icon(AppIcons.KeyboardArrowDown, contentDescription = strings.collapsePlaybackControls)
            }
        }
    }
    Surface(
        modifier = Modifier
            .padding(horizontal = if (compact) 8.dp else 16.dp, vertical = if (compact) 4.dp else 8.dp)
            .widthIn(max = 620.dp)
            .fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = accentPalette.container.copy(alpha = if (forceOpaqueSurface) 1f else 0.94f),
        contentColor = accentPalette.onContainer,
        tonalElevation = 0.dp,
    ) {
        if (compact) {
            BoxWithConstraints(Modifier.padding(horizontal = 8.dp)) {
                val inlineTransport = maxWidth >= 312.dp
                Column {
                    titleRow()
                    if (inlineTransport) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                seekBar()
                                clock()
                            }
                            Spacer(Modifier.width(8.dp))
                            transport()
                        }
                    } else {
                        seekBar()
                        clock()
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { transport() }
                    }
                }
            }
        } else {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val artwork = media?.artwork
                if (artwork != null && !artwork.isRecycled) {
                    Image(
                        bitmap = remember(artwork) { artwork.asImageBitmap() },
                        contentDescription = strings.coverOf(media.title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(72.dp).clip(MaterialTheme.shapes.large),
                    )
                } else {
                    Surface(
                        modifier = Modifier.size(72.dp),
                        shape = MaterialTheme.shapes.large,
                        color = accentPalette.quietContainer,
                        contentColor = accentPalette.onQuietContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(AppIcons.MusicNote, contentDescription = null, modifier = Modifier.size(32.dp))
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    titleRow()
                    seekBar()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f, fill = false)) { clock() }
                        transport()
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandTransportButtons(
    nowPlaying: NowPlayingUiState,
    accentPalette: ContentAccentPalette,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val isPlaying = nowPlaying.isPlaying
    FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)) {
        if (nowPlaying.canPrevious) IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
            Icon(AppIcons.SkipPrevious, contentDescription = strings.previous)
        }
        if (nowPlaying.canToggle) FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = accentPalette.accent,
                contentColor = accentPalette.onAccent,
                disabledContainerColor = accentPalette.accent.copy(alpha = 0.12f),
                disabledContentColor = accentPalette.onAccent.copy(alpha = 0.38f),
            ),
        ) {
            Icon(
                imageVector = if (isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = if (isPlaying) strings.pause else strings.play,
            )
        }
        if (nowPlaying.canNext) IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
            Icon(AppIcons.SkipNext, contentDescription = strings.next)
        }
    }
}

@Composable
private fun CollapsedProgressController(
    media: MediaInfo?,
    hasMedia: Boolean,
    hasPosition: Boolean,
    isPlaying: Boolean,
    position: Long,
    totalDuration: Long,
    progress: Float,
    accentPalette: ContentAccentPalette,
    forceOpaqueSurface: Boolean,
    onReveal: () -> Unit,
    onTogglePlayPause: (() -> Unit)?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    fillHostWidth: Boolean,
    reducedMotion: Boolean,
) {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    val toggle by rememberUpdatedState(onTogglePlayPause)
    val dragThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    var dragOffsetPx by remember { mutableStateOf(0f) }
    var pressed by remember { mutableStateOf(false) }
    val dragFraction = (dragOffsetPx / dragThresholdPx).coerceIn(-1f, 1f)
    val animatedOffset by animateFloatAsState(
        targetValue = dragOffsetPx.coerceIn(-dragThresholdPx, dragThresholdPx) * 0.30f,
        animationSpec = if (reducedMotion) snap() else spring(),
        label = "collapsedControllerDragOffset",
    )
    val animatedScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.965f
            dragOffsetPx != 0f -> 1f + abs(dragFraction) * 0.045f
            else -> 1f
        },
        animationSpec = if (reducedMotion) snap() else spring(),
        label = "collapsedControllerScale",
    )
    val swipeLabel = when {
        onNext != null && dragOffsetPx <= -dragThresholdPx * 0.38f -> strings.releaseForNextSong
        onPrevious != null && dragOffsetPx >= dragThresholdPx * 0.38f -> strings.releaseForPreviousSong
        else -> null
    }
    val swipeAlpha by animateFloatAsState(
        targetValue = abs(dragFraction).coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(ExpressiveMotion.FastMillis, easing = LinearOutSlowInEasing)
        },
        label = "collapsedControllerSwipeAlpha",
    )
    val widthModifier = if (fillHostWidth) {
        Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
    } else {
        Modifier
            .padding(horizontal = 24.dp)
            .widthIn(min = 220.dp, max = 420.dp)
            .fillMaxWidth(0.72f)
    }

    Surface(
        modifier = widthModifier
            .heightIn(min = ExpressiveLayout.MinimumTouchTarget)
            .graphicsLayer {
                translationX = animatedOffset
                scaleX = animatedScale
                scaleY = animatedScale
            }
            .pointerInput(hasMedia, dragThresholdPx) {
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        totalDrag = 0f
                        dragOffsetPx = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        totalDrag += dragAmount
                        dragOffsetPx = totalDrag.coerceIn(
                            if (next != null) -dragThresholdPx * 1.25f else 0f,
                            if (previous != null) dragThresholdPx * 1.25f else 0f,
                        )
                        change.consume()
                    },
                    onDragEnd = {
                        when {
                            totalDrag <= -dragThresholdPx -> next?.invoke()
                            totalDrag >= dragThresholdPx -> previous?.invoke()
                        }
                        dragOffsetPx = 0f
                    },
                    onDragCancel = {
                        totalDrag = 0f
                        dragOffsetPx = 0f
                    },
                )
            }
            .pointerInput(hasMedia, onTogglePlayPause != null) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onReveal() },
                    onDoubleTap = if (onTogglePlayPause == null) null else { _ -> toggle?.invoke() },
                )
            }
            .onKeyEvent { event ->
                if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar) {
                    if (event.type == KeyEventType.KeyUp) onReveal()
                    true
                } else {
                    false
                }
            }
            .focusable()
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (hasMedia) {
                    strings.playbackControlsFor(media?.title ?: strings.currentSong)
                } else {
                    strings.noSongPlaying
                }
                onClick(label = strings.expandPlaybackControls) {
                    onReveal()
                    true
                }
                if (hasMedia) {
                    customActions = buildList {
                        if (onTogglePlayPause != null) add(CustomAccessibilityAction(if (isPlaying) strings.pause else strings.play) {
                            onTogglePlayPause()
                            true
                        })
                        if (onPrevious != null) add(CustomAccessibilityAction(strings.previous) {
                            onPrevious()
                            true
                        })
                        if (onNext != null) add(CustomAccessibilityAction(strings.next) {
                            onNext()
                            true
                        })
                    }
                }
            },
        shape = CircleShape,
        color = accentPalette.quietContainer.copy(
            alpha = if (forceOpaqueSurface) 1f else 0.90f + swipeAlpha * 0.10f,
        ),
        contentColor = accentPalette.onQuietContainer,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val playbackTimeLabel = remember(
                    swipeLabel,
                    hasMedia,
                    position.coerceAtLeast(0L) / 1_000L,
                    totalDuration.coerceAtLeast(0L) / 1_000L,
                ) {
                    swipeLabel ?: if (hasMedia) {
                        "${formatPlaybackDuration(position)} / ${formatPlaybackDuration(totalDuration)}"
                    } else {
                        "0:00 / 0:00"
                    }
                }
                Text(
                    text = media?.title?.takeIf { it.isNotBlank() } ?: strings.notPlaying,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (swipeLabel != null || hasPosition) Text(
                    text = playbackTimeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (swipeLabel != null) {
                        accentPalette.onQuietContainer
                    } else {
                        accentPalette.secondaryOnQuietContainer
                    },
                    modifier = Modifier.padding(start = 10.dp),
                    maxLines = 1,
                )
            }
            if (hasPosition && totalDuration > 0L) ExpressiveWavyProgress(
                progress = { progress },
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth(),
                color = accentPalette.accent,
                trackColor = accentPalette.onQuietContainer.copy(alpha = 0.24f),
            )
        }
    }
}
