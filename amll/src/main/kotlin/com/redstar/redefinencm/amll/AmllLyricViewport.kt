// Android adaptation for RedefineNCM_NPatch, 2026-12-14. SPDX-License-Identifier: AGPL-3.0-only
/*
 * Native Compose translation of @applemusic-like-lyrics/core 0.5.2:
 * packages/core/src/lyric-player/base/{index,scroll,group}.ts,
 * packages/core/src/lyric-player/dom/{index,lyric-group,interlude-dots}.ts, and
 * packages/core/src/styles/lyric-player.module.css.
 *
 * Modified for RedefineNCM KMP on 2026-07-26.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.amll

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val AmllScrollResetMillis = 5_000L
private const val AmllSeekJumpMillis = 2_000L
private const val AmllMinimumInertiaSpeedPxPerMs = 0.1
private const val AmllStopInertiaSpeedPxPerMs = 0.05
private const val AmllDomTouchClickThresholdCssPx = 10.0
private val AmllCssEase = CubicBezierEasing(0.25f, 0.10f, 0.25f, 1.00f)

internal class AmllViewportRuntime(
    val engine: AmllPlayerEngine,
    initialPositionMs: Long?,
) {
    /** The newest engine frame. Not snapshot state: it is consulted, never observed. */
    var latestFrame: AmllEngineFrame = engine.currentFrame()

    /** Index of the active group, written when it changes. Composition reads this. */
    val activeGroupIndex = mutableStateOf<Int?>(null)

    /** Interlude dots target, written when it changes. Composition reads this. */
    val interludeDotsTarget = mutableStateOf<AmllInterludeDotsTarget?>(null)

    private var previousPositionMs = initialPositionMs
    private var lastSampleMs = initialPositionMs
    private val wordClock = mutableLongStateOf(initialPositionMs ?: 0L)
    val wordPositionState: State<Long> = wordClock
    var inactiveWordPositionMs by mutableLongStateOf(initialPositionMs ?: 0L)
        private set

    private var resetScrollJob: Job? = null
    private var inertiaJob: Job? = null
    var scrollOffsetPx = 0.0
    var scrollMinPx = 0.0
    var scrollMaxPx = 0.0
    var allowScroll = true
    var isScrolled = false
    var isUserScrolling = false
    var needsLayout = true
    var layoutRevision by mutableLongStateOf(0L)
        private set
    private var motionSequence = 0L
    var motionRevision by mutableLongStateOf(0L)
        private set

    fun signalMotion() {
        motionRevision = ++motionSequence
    }
    var syncNextLayout = true
    var forceNextLayout = false
    var hasPerformedInitialLayout = false
    var knownGroupHeightsPx: MutableList<Int?> = mutableListOf()
    var knownGroupWidthsPx: MutableList<Int?> = mutableListOf()
    var renderedGroupHeightsPx: MutableList<Int> = mutableListOf()
    var renderedGroupWidthsPx: MutableList<Int> = mutableListOf()
    var interludeDotsMeasurementAvailable = false
    var lastViewportWidthPx = -1
    var lastViewportHeightPx = -1
    var lastInterludeDotsWidthPx = -1
    var lastInterludeDotsHeightPx = -1
    var lastFontSizePx = Double.NaN
    var lastCompactMode: Boolean? = null
    var lastSpringEnabled: Boolean? = null
    var lastAlwaysPostpositionBackground: Boolean? = null
    var lastVisibleInterludeDotsTarget: AmllInterludeDotsTarget? = null

    /** Drive the line engine and active glyphs together. Do not turn a normal sample that
     * trails the last drawn frame by a few ms into a backwards seek and reset user scrolling. */
    fun presentSample(sampleMs: Long?, anchor: AmllPlaybackAnchor?, now: Long, forceSeek: Boolean = false) {
        val prior = lastSampleMs
        lastSampleMs = sampleMs
        if (anchor == null || sampleMs == null || anchor.positionMs != sampleMs) {
            updatePosition(sampleMs, forceSeek)
            return
        }
        val target = anchor.positionAt(now)
        val continuous = !forceSeek && prior != null && sampleMs >= prior
        val position = if (continuous) maxOf(previousPositionMs ?: target, target) else target
        if (position != previousPositionMs || forceSeek) updatePosition(position, forceSeek)
    }

    fun updatePosition(positionMs: Long?, forceSeek: Boolean = false) {
        val previous = previousPositionMs
        previousPositionMs = positionMs
        // No clock is not the start of the song. Keep the engine and word masks at their last time.
        if (positionMs == null) return
        val isSeek = forceSeek || previous == null || positionMs < previous ||
            positionMs - previous > AmllSeekJumpMillis
        val update = engine.setTime(positionMs.toDouble(), isSeek = isSeek)
        wordClock.longValue = positionMs
        if (update.shouldRefreshInactiveWords) inactiveWordPositionMs = positionMs
        if (update.shouldResetScroll) resetScrollState()
        if (update.shouldLayout) requestLayout()
    }

    fun requestLayout(sync: Boolean = false, force: Boolean = false) {
        needsLayout = true
        syncNextLayout = syncNextLayout || sync
        forceNextLayout = forceNextLayout || force
        layoutRevision += 1L
    }

    /**
     * Read from the Compose measure phase so [requestLayout] schedules a remeasure even when the
     * engine frame is structurally unchanged before the pending layout applies its new targets.
     */
    fun hasPendingLayoutForMeasure(): Boolean {
        @Suppress("UNUSED_EXPRESSION")
        layoutRevision
        return needsLayout
    }

    fun clampScroll() {
        scrollOffsetPx = clampAmllScrollOffsetLikeJs(
            value = scrollOffsetPx,
            minimum = scrollMinPx,
            maximum = scrollMaxPx,
        )
    }

    fun resetScrollState() {
        cancelScrollJobs()
        isScrolled = false
        isUserScrolling = false
        scrollOffsetPx = 0.0
    }

    fun beginScrollHandler(scope: CoroutineScope): Boolean {
        if (!allowScroll) return false
        isScrolled = true
        resetScrollJob?.cancel()
        resetScrollJob = scope.launch {
            delay(AmllScrollResetMillis)
            resetScrollJob = null
            finishScrollGrace()
        }
        return true
    }

    fun finishScrollGrace() {
        if (inertiaJob != null) {
            cancelInertia()
            isUserScrolling = false
        }
        isScrolled = false
        scrollOffsetPx = 0.0
        // Unlike the DOM timeout, explicitly update targets: a paused clock may not tick again.
        requestLayout()
    }

    fun cancelInertia() {
        inertiaJob?.cancel()
        inertiaJob = null
    }

    fun cancelScrollJobs() {
        resetScrollJob?.cancel()
        resetScrollJob = null
        cancelInertia()
    }

    fun launchInertia(scope: CoroutineScope, rawInitialSpeedPxPerMs: Double) {
        cancelInertia()
        val initialSpeed = if (abs(rawInitialSpeedPxPerMs) < AmllMinimumInertiaSpeedPxPerMs) {
            0.0
        } else {
            rawInitialSpeedPxPerMs
        }
        inertiaJob = scope.launch {
            var speed = initialSpeed
            var previousFrameNanos = withFrameNanos { it }
            while (true) {
                val currentFrameNanos = withFrameNanos { it }
                ensureActive()
                val deltaMs = amllFrameDeltaMillis(previousFrameNanos, currentFrameNanos)
                previousFrameNanos = currentFrameNanos
                val step = advanceAmllInertiaFrame(
                    scrollOffsetPx = scrollOffsetPx,
                    speedPxPerMs = speed,
                    deltaMs = deltaMs,
                    minimumPx = scrollMinPx,
                    maximumPx = scrollMaxPx,
                )
                if (step.finished) {
                    isUserScrolling = false
                    inertiaJob = null
                    return@launch
                }
                scrollOffsetPx = step.scrollOffsetPx
                speed = step.speedPxPerMs
                if (step.shouldLayout) requestLayout(sync = true, force = true)
            }
        }
    }

    fun ensureGroupMeasurementSlots(count: Int) {
        if (
            knownGroupHeightsPx.size == count &&
            knownGroupWidthsPx.size == count &&
            renderedGroupHeightsPx.size == count
        ) {
            return
        }
        knownGroupHeightsPx = MutableList(count) { null }
        knownGroupWidthsPx = MutableList(count) { null }
        renderedGroupHeightsPx = MutableList(count) { 0 }
        renderedGroupWidthsPx = MutableList(count) { 0 }
        hasPerformedInitialLayout = false
        interludeDotsMeasurementAvailable = false
    }
}

/**
 * Literal `Math.min(Math.max(x, min), max)` used by AMLL core's `clamp.ts`.
 *
 * Kotlin's `coerceIn` rejects an inverted interval, while JavaScript intentionally returns
 * `max` in that case. A short one-line document routinely has `minOffset > maxOffset`.
 */
internal fun clampAmllScrollOffsetLikeJs(
    value: Double,
    minimum: Double,
    maximum: Double,
): Double = min(max(value, minimum), maximum)

enum class AmllWheelDeltaMode {
    PIXEL,
    LINE,
    PAGE,
}

internal data class AmllWheelTranslation(
    val deltaPx: Double,
    val sync: Boolean,
)

/**
 * Direct translation of the two `WheelEvent.deltaMode` branches in
 * `attachPlayerScrollHandlers`.
 */
internal fun translateAmllWheelDelta(
    deltaY: Double,
    mode: AmllWheelDeltaMode,
): AmllWheelTranslation = when (mode) {
    AmllWheelDeltaMode.PIXEL -> AmllWheelTranslation(
        deltaPx = deltaY,
        sync = true,
    )
    AmllWheelDeltaMode.LINE,
    AmllWheelDeltaMode.PAGE,
    -> AmllWheelTranslation(
        deltaPx = deltaY * 50.0,
        sync = false,
    )
}

/**
 * The DOM implementation compares each final screen-axis displacement independently with `< 10`.
 * It intentionally does not use total path length or Euclidean distance.
 */
internal fun isAmllTouchClickCandidate(
    start: Offset,
    end: Offset,
    thresholdPx: Double,
): Boolean =
    abs((end.x - start.x).toDouble()) < thresholdPx &&
        abs((end.y - start.y).toDouble()) < thresholdPx

internal fun hasAmllPointerExceededTapThreshold(
    alreadyExceeded: Boolean,
    start: Offset,
    current: Offset,
    thresholdPx: Double,
): Boolean =
    alreadyExceeded ||
        !isAmllTouchClickCandidate(
            start = start,
            end = current,
            thresholdPx = thresholdPx,
        )

internal enum class AmllTouchEnd {
    CANCEL,
    TAP,
    DRAG,
}

internal fun amllTouchEnd(
    change: PointerInputChange,
    start: Offset,
    exceededTapThreshold: Boolean,
    thresholdPx: Double,
): AmllTouchEnd? = when {
    // Compose represents ACTION_CANCEL as an already consumed up at the last known position.
    // The system can take over a home swipe before the app sees any movement past tap slop.
    change.isConsumed -> AmllTouchEnd.CANCEL
    !change.changedToUp() -> null
    hasAmllPointerExceededTapThreshold(exceededTapThreshold, start, change.position, thresholdPx) ->
        AmllTouchEnd.DRAG
    else -> AmllTouchEnd.TAP
}

internal fun computeAmllTouchScrollOffset(
    startScrollOffsetPx: Double,
    startTouchYPx: Double,
    currentTouchYPx: Double,
    minimumPx: Double,
    maximumPx: Double,
): Double = clampAmllScrollOffsetLikeJs(
    value = startScrollOffsetPx - (currentTouchYPx - startTouchYPx),
    minimum = minimumPx,
    maximum = maximumPx,
)

internal data class AmllInertiaFrameResult(
    val scrollOffsetPx: Double,
    val speedPxPerMs: Double,
    val shouldLayout: Boolean,
    val finished: Boolean,
)

internal fun amllFrameDeltaMillis(
    previousFrameNanos: Long,
    currentFrameNanos: Long,
): Double {
    if (currentFrameNanos <= previousFrameNanos) return 0.0
    return (currentFrameNanos - previousFrameNanos) / 1_000_000.0
}

/**
 * One requestAnimationFrame step from `attachPlayerScrollHandlers`.
 */
internal fun advanceAmllInertiaFrame(
    scrollOffsetPx: Double,
    speedPxPerMs: Double,
    deltaMs: Double,
    minimumPx: Double,
    maximumPx: Double,
): AmllInertiaFrameResult {
    if (deltaMs <= 0.0 || deltaMs > 100.0) {
        return AmllInertiaFrameResult(
            scrollOffsetPx = scrollOffsetPx,
            speedPxPerMs = speedPxPerMs,
            shouldLayout = false,
            finished = false,
        )
    }
    if (abs(speedPxPerMs) <= AmllStopInertiaSpeedPxPerMs) {
        return AmllInertiaFrameResult(
            scrollOffsetPx = scrollOffsetPx,
            speedPxPerMs = speedPxPerMs,
            shouldLayout = false,
            finished = true,
        )
    }
    return AmllInertiaFrameResult(
        scrollOffsetPx = clampAmllScrollOffsetLikeJs(
            value = scrollOffsetPx - speedPxPerMs * deltaMs,
            minimum = minimumPx,
            maximum = maximumPx,
        ),
        speedPxPerMs = speedPxPerMs * 0.95.pow(deltaMs / 16.0),
        shouldLayout = true,
        finished = false,
    )
}

/**
 * Compose has no lyric-line DOM nodes for `document.elementFromPoint()`. In CanvasKit,
 * `elementFromPoint()` returns the one app canvas rather than a rendered lyric wrapper. This
 * resolves the topmost rendered Compose lyric wrapper at the released pointer position; later
 * siblings win, matching normal DOM paint order.
 */
internal fun pickAmllTouchClickGroupIndex(
    position: Offset,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    groupTopsPx: List<Double>,
    groupHeightsPx: List<Int>,
): Int? {
    val xPx = position.x.toDouble()
    val yPx = position.y.toDouble()
    if (
        xPx < 0.0 ||
        yPx < 0.0 ||
        xPx >= viewportWidthPx.toDouble() ||
        yPx >= viewportHeightPx.toDouble()
    ) {
        return null
    }
    val lastIndex = min(groupTopsPx.lastIndex, groupHeightsPx.lastIndex)
    for (index in lastIndex downTo 0) {
        val top = roundToAmllPrecision(groupTopsPx[index], scale = 10.0)
        val bottom = top + groupHeightsPx[index]
        if (yPx >= top && yPx < bottom) return index
    }
    return null
}

/**
 * Resolves the DOM-style roving lyric focus.
 *
 * `tagRenderedLyricLines()` gives the first active line `tabIndex=0` until the user owns a
 * concrete lyric-line focus. Once keyboard focus is inside the lyric player, playback advancing
 * must not move that focus out from under the user.
 */
internal fun resolveAmllRovingKeyboardIndex(
    groupCount: Int,
    currentIndex: Int,
    activeIndex: Int?,
    retainCurrentFocus: Boolean,
): Int {
    if (groupCount <= 0) return 0
    if (retainCurrentFocus) return currentIndex.coerceIn(0, groupCount - 1)
    return activeIndex
        ?.takeIf { it in 0 until groupCount }
        ?: 0
}

internal fun moveAmllRovingKeyboardIndex(
    groupCount: Int,
    currentIndex: Int,
    activeIndex: Int?,
    retainCurrentFocus: Boolean,
    delta: Int,
): Int {
    if (groupCount <= 0) return 0
    return (
        resolveAmllRovingKeyboardIndex(
            groupCount = groupCount,
            currentIndex = currentIndex,
            activeIndex = activeIndex,
            retainCurrentFocus = retainCurrentFocus,
        ) + delta
        ).coerceIn(0, groupCount - 1)
}

/**
 * Chooses the only lyric group that participates in Compose focus traversal.
 *
 * A requested destination must win while its `FocusRequester` is waiting for recomposition; an
 * already focused line wins over playback progression; otherwise this follows AMLL's active-line
 * `tabIndex=0` rule.
 */
internal fun resolveAmllRovingFocusTargetIndex(
    groupCount: Int,
    keyboardIndex: Int,
    focusedIndex: Int?,
    pendingFocusIndex: Int?,
    activeIndex: Int?,
): Int = resolveAmllRovingKeyboardIndex(
    groupCount = groupCount,
    currentIndex = pendingFocusIndex ?: focusedIndex ?: keyboardIndex,
    activeIndex = activeIndex,
    retainCurrentFocus = focusedIndex != null || pendingFocusIndex != null,
)

/** Host-supplied wording keeps the renderer independent of the app's language selection. */
data class AmllLyricAccessibilityLabels(
    val lyrics: String = "Lyrics",
    val currentLyric: String = "Current lyric",
    val seekToLyric: String = "Seek to this lyric",
    val translation: (String) -> String = { "Translation: $it" },
    val pronunciation: (String) -> String = { "Pronunciation: $it" },
    val backingVocal: (String) -> String = { "Backing vocal: $it" },
    val currentAnnouncement: (String) -> String = { "Current lyric: $it" },
)

internal fun amllLyricGroupAccessibilityLabel(
    group: AmllLyricGroup,
    labels: AmllLyricAccessibilityLabels,
    backgroundFirst: Boolean = group.isBackgroundFirst,
): String {
    fun AmllLyricLine.readableText(): String = buildList {
        mainText.trim().takeIf(String::isNotEmpty)?.let(::add)
        translatedText?.trim()?.takeIf(String::isNotEmpty)?.let { add(labels.translation(it)) }
        val pronunciation = romanText?.trim()?.takeIf(String::isNotEmpty) ?: words
            .mapNotNull { word ->
                word.romanWord?.trim()?.takeIf(String::isNotEmpty) ?: word.ruby
                    .joinToString("") { it.text }.trim().takeIf(String::isNotEmpty)
            }
            .joinToString(" ")
        if (pronunciation.isNotEmpty()) add(labels.pronunciation(pronunciation))
    }.joinToString("\n")

    val main = group.mainLine.readableText()
    val background = group.backgroundLine?.readableText()
        ?.takeIf(String::isNotEmpty)?.let(labels.backingVocal)
    val lines = if (backgroundFirst) listOfNotNull(background, main) else listOfNotNull(main, background)
    return lines.filter(String::isNotEmpty).joinToString("\n").ifEmpty { labels.seekToLyric }
}

internal fun shouldShowAmllFocusOutline(
    renderedIndex: Int,
    focusedIndex: Int?,
    focusVisible: Boolean,
): Boolean = focusVisible && renderedIndex == focusedIndex

/**
 * The scrolling lyric list.
 *
 * [positionState] is the live playback clock in milliseconds, or null when unavailable.
 * [onSeek] receives the start time of a line the user clicked, tapped, or activated from the
 * keyboard. [onInteraction] is the host's cue to show its controls; it fires for a click or tap on
 * the space between lines and for keyboard input, never for a seek: choosing a line is an action
 * on the song, not a request for the console.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AmllLyricViewport(
    document: AmllLyricDocument,
    mediaId: String,
    positionState: State<Long?>,
    isPlaying: Boolean,
    parameters: AmllLyricVisualParameters,
    androidPresentation: Boolean,
    onSeek: (mediaId: String, positionMs: Long) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    alwaysPostpositionBackground: Boolean = false,
    accessibility: AmllLyricAccessibilityLabels = AmllLyricAccessibilityLabels(),
    seekEnabled: Boolean = true,
) {
    val canSeek by rememberUpdatedState(seekEnabled)
    val submitSeek by rememberUpdatedState(onSeek)
    val density = LocalDensity.current
    /*
     * Compose documents scrollDelta as platform-specific wheel ticks. Native targets therefore map
     * to AMLL's non-pixel branch. Web installs [amllPlatformEvents] before CanvasKit so the browser
     * path receives the real DOM PIXEL/LINE/PAGE value. This remains the fallback for a browser
     * event emitted before its canvas/viewport bounds are available.
     */
    val composeWheelDeltaMode = remember { amllComposeWheelDeltaMode() }
    val touchClickThresholdPx = with(density) {
        (AmllDomTouchClickThresholdCssPx.dp).toPx().toDouble()
    }
    val runtime = remember(document, mediaId, alwaysPostpositionBackground) {
        val initialPositionMs = Snapshot.withoutReadObservation { positionState.value }
        val engine = AmllPlayerEngine(
            initialAlwaysPostpositionBackground = alwaysPostpositionBackground,
        ).also {
            it.setGroups(
                groups = document.groups,
                initialTimeMs = initialPositionMs?.toDouble() ?: 0.0,
                // Core computes this over every optimized line before grouping can replace BG rows.
                isNonDynamic = document.lines.all { line -> line.words.size <= 1 },
            )
        }
        AmllViewportRuntime(engine, initialPositionMs)
    }
    val engine = runtime.engine
    val hasDuetLine = remember(document.lines) { document.lines.any(AmllLyricLine::isDuet) }
    val hoverTracker = remember(document.groups) { AmllHoverTracker() }
    val blurEffects = remember { AmllBlurEffectCache() }
    val groupPresentations = remember(
        document.groups,
        alwaysPostpositionBackground,
        parameters.springEnabled,
    ) {
        document.groups.mapIndexed { index, group ->
            AmllGroupPresentationState(
                index = index,
                initial = amllFallbackGroupFrame(
                    index = index,
                    shouldBackgroundBeFirst =
                        !alwaysPostpositionBackground && group.isBackgroundFirst,
                    springEnabled = parameters.springEnabled,
                ),
            )
        }
    }

    /**
     * `renderStyles()` for every group: push the engine frame into per-group state, writing
     * only what changed. Runs once per frame from the frame loop, never from composition.
     */
    fun publishFrame(newFrame: AmllEngineFrame) {
        runtime.latestFrame = newFrame
        val viewportHeightPx = runtime.lastViewportHeightPx.toDouble()
        val overscanPx = engine.layoutState.overscanPx
        val heights = runtime.renderedGroupHeightsPx
        groupPresentations.forEachIndexed { index, presentation ->
            val groupFrame = newFrame.groups.getOrNull(index) ?: return@forEachIndexed
            presentation.update(
                frame = groupFrame,
                placed = isAmllGroupWithinOverscan(
                    topPx = roundToAmllPrecision(groupFrame.topPx, scale = 10.0),
                    heightPx = (heights.getOrNull(index) ?: 0).toDouble(),
                    viewportHeightPx = viewportHeightPx,
                    overscanPx = overscanPx,
                ),
            )
        }
        val activeIndex = newFrame.groups.indexOfFirst { it.isActive }.takeIf { it >= 0 }
        if (runtime.activeGroupIndex.value != activeIndex) {
            runtime.activeGroupIndex.value = activeIndex
        }
        if (runtime.interludeDotsTarget.value != newFrame.interludeDotsTarget) {
            runtime.interludeDotsTarget.value = newFrame.interludeDotsTarget
        }
        /*
         * ResizeObserver: a detached DOM group reports no size until it first enters the overscan
         * band, and the base layout keeps using viewportHeight / 5 for it until then. The spring
         * scroll is what carries groups into the band, so this check has to run per frame — the
         * measure pass no longer does, and registering late would move every line below the
         * group on the next layout.
         */
        if (runtime.hasPerformedInitialLayout) {
            var sizesRegistered = false
            newFrame.groups.forEachIndexed { index, groupFrame ->
                if (runtime.knownGroupHeightsPx.getOrNull(index) != null) return@forEachIndexed
                val renderedHeight = heights.getOrNull(index) ?: return@forEachIndexed
                if (renderedHeight <= 0) return@forEachIndexed
                val inSight = groupFrame.topPx <= viewportHeightPx + overscanPx &&
                    groupFrame.topPx >= -overscanPx
                if (inSight) {
                    runtime.knownGroupHeightsPx[index] = renderedHeight
                    runtime.knownGroupWidthsPx[index] = runtime.renderedGroupWidthsPx.getOrNull(index)
                    sizesRegistered = true
                }
            }
            if (sizesRegistered) runtime.requestLayout(sync = true, force = false)
        }
    }
    var keyboardIndex by remember(document.groups) { mutableIntStateOf(0) }
    var focusedKeyboardIndex by remember(document.groups) { mutableStateOf<Int?>(null) }
    var pendingKeyboardFocusIndex by remember(document.groups) { mutableStateOf<Int?>(null) }
    var pendingFocusVisible by remember(document.groups) { mutableStateOf<Boolean?>(null) }
    var keyboardFocusVisible by remember(document.groups) { mutableStateOf(false) }
    val keyboardFocusRequesters = remember(document.groups) {
        List(document.groups.size) { FocusRequester() }
    }
    val viewportHoverSource = remember { MutableInteractionSource() }
    val isViewportHovered by viewportHoverSource.collectIsHoveredAsState()
    val scope = rememberCoroutineScope()
    var isPageVisible by remember(runtime) { mutableStateOf(true) }
    var pageResyncRevision by remember(runtime) { mutableLongStateOf(0L) }

    DisposableEffect(runtime) {
        onDispose { runtime.cancelScrollJobs() }
    }

    fun requestGroupFocus(
        target: Int,
        showFocusOutline: Boolean,
    ) {
        if (document.groups.isEmpty()) return
        val boundedTarget = target.coerceIn(document.groups.indices)
        keyboardIndex = boundedTarget
        if (boundedTarget == focusedKeyboardIndex) {
            pendingKeyboardFocusIndex = null
            pendingFocusVisible = null
            keyboardFocusVisible = showFocusOutline
        } else {
            pendingKeyboardFocusIndex = boundedTarget
            pendingFocusVisible = showFocusOutline
        }
    }

    fun clickGroup(
        index: Int,
        requestPointerFocus: Boolean,
    ) {
        if (!canSeek) return
        val line = document.groups.getOrNull(index)?.mainLine ?: return
        if (requestPointerFocus) {
            // A non-null tabindex makes the old DOM line click-focusable even when its value is -1.
            // Pointer focus does not match :focus-visible, so keep the real focus without a ring.
            requestGroupFocus(target = index, showFocusOutline = false)
        }
        submitSeek(mediaId, line.sourceStartTimeMs)
        runtime.resetScrollState()
        runtime.requestLayout(sync = true)
    }

    LaunchedEffect(runtime, positionState, isPlaying, isPageVisible) {
        var appliedPageResync = 0L
        snapshotFlow {
            val anchor = if (isPlaying && isPageVisible) (positionState as? AmllPlaybackClock)?.anchor else null
            Triple(positionState.value, anchor, pageResyncRevision)
        }.collectLatest { (position, anchor, resync) ->
            var now = SystemClock.uptimeMillis()
            runtime.presentSample(position, anchor, now, forceSeek = resync != appliedPageResync)
            appliedPageResync = resync
            // Only the visible lyric viewport requests display frames. Stop on pause, seek,
            // a replacement sample or a short gap. Never poll the player from a frame.
            while (anchor != null && anchor.needsFrame(now)) {
                withFrameNanos {
                    now = SystemClock.uptimeMillis()
                    runtime.presentSample(position, anchor, now)
                }
            }
        }
    }

    LaunchedEffect(engine, isPlaying) {
        if (engine.setPlaying(isPlaying)) runtime.requestLayout()
    }

    // A layout (including a paused seek/resize) or page visibility can wake the springs.
    // Once nothing is moving, wait for such an event instead of requesting idle display frames.
    LaunchedEffect(runtime, groupPresentations) {
        snapshotFlow { runtime.motionRevision to isPageVisible }.collectLatest { (_, visible) ->
            publishFrame(engine.currentFrame())
            if (!engine.needsFrame(visible)) return@collectLatest
            var previousFrameNanos = withFrameNanos { it }
            while (engine.needsFrame(visible)) {
                val currentFrameNanos = withFrameNanos { it }
                val deltaMs = amllFrameDeltaMillis(previousFrameNanos, currentFrameNanos)
                previousFrameNanos = currentFrameNanos
                publishFrame(engine.update(deltaMs = deltaMs, isPageVisible = visible))
                if (hoverTracker.hoveredIndex.value != null) {
                    hoverTracker.reconcile(
                        viewportWidthPx = runtime.lastViewportWidthPx,
                        viewportHeightPx = runtime.lastViewportHeightPx,
                        groupTopsPx = runtime.latestFrame.groups.map { it.topPx },
                        groupHeightsPx = runtime.renderedGroupHeightsPx,
                    )
                }
            }
        }
    }

    fun moveKeyboardFocus(target: Int) {
        if (document.groups.isEmpty()) return
        requestGroupFocus(target = target, showFocusOutline = true)
        // player.html only moves the roving tabindex and calls focus(). It does not mutate
        // AMLL's private scrollOffset, so keyboard navigation must not invent a second timeline.
        onInteraction()
    }

    val activeKeyboardIndex by runtime.activeGroupIndex
    val interludeDotsTarget by runtime.interludeDotsTarget
    val resolvedKeyboardIndex = resolveAmllRovingFocusTargetIndex(
        groupCount = document.groups.size,
        keyboardIndex = keyboardIndex,
        focusedIndex = focusedKeyboardIndex,
        pendingFocusIndex = pendingKeyboardFocusIndex,
        activeIndex = activeKeyboardIndex,
    )
    LaunchedEffect(
        document.groups,
        activeKeyboardIndex,
        focusedKeyboardIndex,
        pendingKeyboardFocusIndex,
    ) {
        if (focusedKeyboardIndex == null && pendingKeyboardFocusIndex == null) {
            keyboardIndex = resolvedKeyboardIndex
        }
    }
    LaunchedEffect(
        keyboardFocusRequesters,
        pendingKeyboardFocusIndex,
    ) {
        val target = pendingKeyboardFocusIndex ?: return@LaunchedEffect
        if (target !in keyboardFocusRequesters.indices) {
            pendingKeyboardFocusIndex = null
            pendingFocusVisible = null
            return@LaunchedEffect
        }
        if (!keyboardFocusRequesters[target].requestFocus()) {
            pendingKeyboardFocusIndex = null
            pendingFocusVisible = null
            keyboardIndex = resolveAmllRovingKeyboardIndex(
                groupCount = document.groups.size,
                currentIndex = keyboardIndex,
                activeIndex = activeKeyboardIndex,
                retainCurrentFocus = focusedKeyboardIndex != null,
            )
        }
    }

    val rootModifier = modifier
        .amllPlatformEvents(
            onWheel = { deltaY, mode ->
                // A DOM wheel listener on the original lyric element does not receive events
                // whose topmost target belongs to an overlay sibling. Compose has one canvas,
                // so its hit-tested hover state is the available equivalent gate.
                if (!isViewportHovered || !runtime.beginScrollHandler(scope)) {
                    false
                } else {
                    val translated = translateAmllWheelDelta(
                        deltaY = deltaY,
                        mode = mode,
                    )
                    runtime.scrollOffsetPx += translated.deltaPx
                    runtime.clampScroll()
                    runtime.requestLayout(sync = translated.sync)
                    true
                }
            },
            onPageVisibilityChanged = { visible, forceResync ->
                isPageVisible = visible
                if (visible && forceResync) {
                    // Reapply the current clock sample as a seek without a separate stale sample.
                    pageResyncRevision += 1L
                }
            },
        )
        .clipToBounds()
        .then(
            if (androidPresentation) {
                Modifier
            } else {
                // Core applies `mix-blend-mode: plus-lighter` to the complete lyric player.
                // player.html explicitly overrides that declaration to `normal !important`
                // only on Android. Isolating the viewport into one offscreen layer makes the
                // Compose blend happen once after all glyphs, shadows, masks, and interlude
                // dots have been composed, matching the CSS group-compositing boundary.
                Modifier.graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    blendMode = BlendMode.Plus
                }
            },
        )
        .hoverable(viewportHoverSource)
        .pointerInput(runtime, onInteraction, touchClickThresholdPx) {
            var activePointerId: PointerId? = null
            var startPointerPosition = Offset.Zero
            var pressedOnLine = false
            var exceededTapThreshold = false

            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (activePointerId == null) {
                        val down = event.changes.firstOrNull { change ->
                            change.type != PointerType.Touch &&
                                change.pressed &&
                                !change.previousPressed
                        }
                        if (down != null) {
                            activePointerId = down.id
                            startPointerPosition = down.position
                            // A click that lands on a line is a seek, handled by the line
                            // itself; only a click on the space between lines is an
                            // interaction with the page.
                            pressedOnLine = pickAmllTouchClickGroupIndex(
                                position = down.position,
                                viewportWidthPx = runtime.lastViewportWidthPx,
                                viewportHeightPx = runtime.lastViewportHeightPx,
                                groupTopsPx = runtime.latestFrame.groups.map { it.topPx },
                                groupHeightsPx = runtime.renderedGroupHeightsPx,
                            ) != null
                            exceededTapThreshold = false
                        }
                        continue
                    }

                    val change = event.changes.firstOrNull { it.id == activePointerId }
                        ?: continue
                    exceededTapThreshold = hasAmllPointerExceededTapThreshold(
                        alreadyExceeded = exceededTapThreshold,
                        start = startPointerPosition,
                        current = change.position,
                        thresholdPx = touchClickThresholdPx,
                    )
                    if (!change.pressed && change.previousPressed) {
                        if (!exceededTapThreshold && !pressedOnLine) {
                            onInteraction()
                        }
                        activePointerId = null
                    }
                }
            }
        }
        .pointerInput(runtime, composeWheelDeltaMode) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    if (!runtime.beginScrollHandler(scope)) continue
                    val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    val translated = translateAmllWheelDelta(
                        deltaY = deltaY.toDouble(),
                        mode = composeWheelDeltaMode,
                    )
                    runtime.scrollOffsetPx += translated.deltaPx
                    runtime.clampScroll()
                    runtime.requestLayout(sync = translated.sync)
                    event.changes.forEach { it.consume() }
                }
            }
        }
        .pointerInput(runtime, touchClickThresholdPx) {
            var activeTouchId: PointerId? = null
            var startScrollOffsetPx = 0.0
            var startTouchPosition = Offset.Zero
            var lastMoveYPx = 0.0
            var lastMoveTimeMs = 0L
            var scrollSpeedPxPerMs = 0.0
            var exceededTapThreshold = false

            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (activeTouchId == null) {
                        val down = event.changes.firstOrNull { change ->
                            change.type == PointerType.Touch && change.changedToDown()
                        }
                        if (down != null && runtime.beginScrollHandler(scope)) {
                            activeTouchId = down.id
                            runtime.cancelInertia()
                            runtime.isUserScrolling = true
                            startScrollOffsetPx = runtime.scrollOffsetPx
                            startTouchPosition = down.position
                            lastMoveYPx = down.position.y.toDouble()
                            lastMoveTimeMs = down.uptimeMillis
                            scrollSpeedPxPerMs = 0.0
                            exceededTapThreshold = false
                            down.consume()
                            runtime.requestLayout(sync = true, force = true)
                        }
                        continue
                    }

                    val change = event.changes.firstOrNull { it.id == activeTouchId }
                        ?: continue
                    val end = amllTouchEnd(
                        change = change,
                        start = startTouchPosition,
                        exceededTapThreshold = exceededTapThreshold,
                        thresholdPx = touchClickThresholdPx,
                    )
                    if (end != null) {
                        activeTouchId = null
                        if (end == AmllTouchEnd.CANCEL || !runtime.beginScrollHandler(scope)) {
                            runtime.isUserScrolling = false
                            runtime.requestLayout(sync = true, force = true)
                        } else {
                            change.consume()
                            if (end == AmllTouchEnd.TAP) {
                                val clickedIndex = pickAmllTouchClickGroupIndex(
                                    position = change.position,
                                    viewportWidthPx = runtime.lastViewportWidthPx,
                                    viewportHeightPx = runtime.lastViewportHeightPx,
                                    groupTopsPx = runtime.engine.currentFrame().groups.map {
                                        it.topPx
                                    },
                                    groupHeightsPx = runtime.renderedGroupHeightsPx,
                                )
                                runtime.isUserScrolling = false
                                if (clickedIndex != null) {
                                    clickGroup(clickedIndex, requestPointerFocus = true)
                                } else {
                                    onInteraction()
                                }
                            } else {
                                runtime.launchInertia(scope, scrollSpeedPxPerMs)
                            }
                        }
                        continue
                    }
                    if (event.type == PointerEventType.Move && change.pressed) {
                        exceededTapThreshold = hasAmllPointerExceededTapThreshold(
                            alreadyExceeded = exceededTapThreshold,
                            start = startTouchPosition,
                            current = change.position,
                            thresholdPx = touchClickThresholdPx,
                        )
                        if (runtime.beginScrollHandler(scope)) {
                            change.consume()
                            val currentY = change.position.y.toDouble()
                            runtime.scrollOffsetPx = computeAmllTouchScrollOffset(
                                startScrollOffsetPx = startScrollOffsetPx,
                                startTouchYPx = startTouchPosition.y.toDouble(),
                                currentTouchYPx = currentY,
                                minimumPx = runtime.scrollMinPx,
                                maximumPx = runtime.scrollMaxPx,
                            )
                            val deltaMs = change.uptimeMillis - lastMoveTimeMs
                            if (deltaMs > 0L) {
                                scrollSpeedPxPerMs =
                                    (currentY - lastMoveYPx) / deltaMs.toDouble()
                            }
                            lastMoveYPx = currentY
                            lastMoveTimeMs = change.uptimeMillis
                            runtime.requestLayout(sync = true, force = true)
                        }
                    }
                }
            }
        }
        .pointerInput(runtime) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.type != PointerType.Touch }
                        ?: continue
                    when (event.type) {
                        PointerEventType.Exit -> hoverTracker.onPointerExited()
                        PointerEventType.Enter, PointerEventType.Move -> {
                            // Compose re-sends the resting position after every relayout — one
                            // event per frame while the springs run. Nothing moved; skip the
                            // hit test.
                            if (pointer.position == hoverTracker.pointerPosition) continue
                            hoverTracker.onPointerMoved(
                                position = pointer.position,
                                index = pickAmllTouchClickGroupIndex(
                                    position = pointer.position,
                                    viewportWidthPx = runtime.lastViewportWidthPx,
                                    viewportHeightPx = runtime.lastViewportHeightPx,
                                    groupTopsPx = runtime.latestFrame.groups.map { it.topPx },
                                    groupHeightsPx = runtime.renderedGroupHeightsPx,
                                ),
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }
        .semantics { contentDescription = accessibility.lyrics }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) {
                // player.html's capture listener reveals controls for every keydown.
                onInteraction()
            }
            if (event.type != KeyEventType.KeyDown || document.groups.isEmpty()) {
                return@onPreviewKeyEvent false
            }
            when (event.key) {
                Key.DirectionUp -> {
                    moveKeyboardFocus(
                        moveAmllRovingKeyboardIndex(
                            groupCount = document.groups.size,
                            currentIndex = focusedKeyboardIndex ?: keyboardIndex,
                            activeIndex = activeKeyboardIndex,
                            retainCurrentFocus = focusedKeyboardIndex != null,
                            delta = -1,
                        ),
                    )
                    true
                }
                Key.DirectionDown -> {
                    moveKeyboardFocus(
                        moveAmllRovingKeyboardIndex(
                            groupCount = document.groups.size,
                            currentIndex = focusedKeyboardIndex ?: keyboardIndex,
                            activeIndex = activeKeyboardIndex,
                            retainCurrentFocus = focusedKeyboardIndex != null,
                            delta = 1,
                        ),
                    )
                    true
                }
                Key.MoveHome -> {
                    moveKeyboardFocus(0)
                    true
                }
                Key.MoveEnd -> {
                    moveKeyboardFocus(document.groups.lastIndex)
                    true
                }
                Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                    focusedKeyboardIndex?.let { focusedIndex ->
                        clickGroup(focusedIndex, requestPointerFocus = false)
                        true
                    } ?: false
                }
                else -> false
            }
        }

    Layout(
        modifier = rootModifier,
        content = {
            /*
             * LyricPlayerBase appends interludeDots before lyric groups. Positioned siblings with
             * no explicit z-index paint in DOM order, so groups must remain above the dots where
             * their boxes overlap.
             */
            AmllInterludeDotsVisual(
                target = interludeDotsTarget,
                isPlaying = isPlaying,
                baseFontSizeDp = parameters.baseFontSizeSp,
                transitionDurationMs = parameters.transitionDurationMs,
            )
            document.groups.forEachIndexed { index, group ->
                AmllLyricGroupContent(
                    group = group,
                    presentation = groupPresentations[index],
                    blurEffects = blurEffects,
                    positionState = runtime.wordPositionState,
                    inactiveWordPositionMs = runtime.inactiveWordPositionMs,
                    isPlaying = isPlaying,
                    parameters = parameters,
                    androidPresentation = androidPresentation,
                    alwaysPostpositionBackground = alwaysPostpositionBackground,
                    isNonDynamic = engine.isNonDynamic,
                    hasDuetLine = hasDuetLine,
                    viewportHovered = isViewportHovered,
                    focusRequester = keyboardFocusRequesters[index],
                    canFocus = resolvedKeyboardIndex == index,
                    keyboardFocused = shouldShowAmllFocusOutline(
                        renderedIndex = index,
                        focusedIndex = focusedKeyboardIndex,
                        focusVisible = keyboardFocusVisible,
                    ),
                    // Joined from every word of the group; the viewport body recomposes on
                    // each active-line change, which must not rebuild 70 strings.
                    accessibility = accessibility,
                    accessibilityLabel = remember(group, accessibility, alwaysPostpositionBackground) {
                        amllLyricGroupAccessibilityLabel(
                            group = group,
                            labels = accessibility,
                            backgroundFirst = group.isBackgroundFirst && !alwaysPostpositionBackground,
                        )
                    },
                    onFocusChanged = { isFocused ->
                        if (isFocused) {
                            focusedKeyboardIndex = index
                            keyboardIndex = index
                            keyboardFocusVisible = pendingFocusVisible ?: true
                            pendingKeyboardFocusIndex = null
                            pendingFocusVisible = null
                        } else if (focusedKeyboardIndex == index) {
                            focusedKeyboardIndex = null
                            keyboardFocusVisible = false
                            if (pendingKeyboardFocusIndex == null) {
                                keyboardIndex = resolveAmllRovingKeyboardIndex(
                                    groupCount = document.groups.size,
                                    currentIndex = keyboardIndex,
                                    activeIndex = activeKeyboardIndex,
                                    retainCurrentFocus = false,
                                )
                            }
                        }
                    },
                    gestureKey = runtime,
                    seekEnabled = seekEnabled,
                    onClick = {
                        clickGroup(index, requestPointerFocus = true)
                    },
                )
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth.coerceAtLeast(constraints.minWidth)
        val height = constraints.maxHeight.coerceAtLeast(constraints.minHeight)
        runtime.ensureGroupMeasurementSlots(document.groups.size)
        val dotMeasurable = measurables.first()
        val groupMeasurables = measurables.drop(1)
        val groupPlaceables = groupMeasurables.map { measurable ->
            measurable.measure(
                Constraints(
                    minWidth = width,
                    maxWidth = width,
                    minHeight = 0,
                    // DOM lyric wrappers use fit-content and are not capped to one viewport.
                    maxHeight = Constraints.Infinity,
                ),
            )
        }
        groupPlaceables.forEachIndexed { index, placeable ->
            runtime.renderedGroupHeightsPx[index] = placeable.height
            runtime.renderedGroupWidthsPx[index] = placeable.width
        }
        val dotPlaceable = dotMeasurable.measure(
            Constraints(minWidth = 0, maxWidth = width, minHeight = 0, maxHeight = height),
        )
        if (runtime.hasPerformedInitialLayout && !runtime.interludeDotsMeasurementAvailable) {
            // ResizeObserver publishes the always-mounted dots after the first fallback layout.
            runtime.interludeDotsMeasurementAvailable = true
            runtime.requestLayout(sync = true, force = false)
        }

        val fontSizePx = with(density) { parameters.baseFontSizeSp.dp.toPx() }.toDouble()
        val compactMode = parameters.viewportClass != AmllLyricViewportClass.WIDE
        val rootOrDotsChanged =
            runtime.lastViewportWidthPx != width ||
                runtime.lastViewportHeightPx != height ||
                runtime.lastInterludeDotsWidthPx != dotPlaceable.width ||
                runtime.lastInterludeDotsHeightPx != dotPlaceable.height ||
                runtime.lastFontSizePx != fontSizePx ||
                runtime.lastCompactMode != compactMode ||
                runtime.lastSpringEnabled != parameters.springEnabled ||
                runtime.lastAlwaysPostpositionBackground != alwaysPostpositionBackground
        if (rootOrDotsChanged) {
            runtime.lastViewportWidthPx = width
            runtime.lastViewportHeightPx = height
            runtime.lastInterludeDotsWidthPx = dotPlaceable.width
            runtime.lastInterludeDotsHeightPx = dotPlaceable.height
            runtime.lastFontSizePx = fontSizePx
            runtime.lastCompactMode = compactMode
            runtime.lastSpringEnabled = parameters.springEnabled
            runtime.lastAlwaysPostpositionBackground = alwaysPostpositionBackground
            runtime.requestLayout(sync = true, force = false)
        }

        /*
         * DOM groups are detached outside overscan. Their WeakMap size is absent until they first
         * enter sight, so the base layout keeps using viewportHeight / 5. Compose must not leak its
         * eager measurement into that initial trajectory.
         */
        if (runtime.hasPerformedInitialLayout) {
            val overscanPx = engine.layoutState.overscanPx
            groupPlaceables.forEachIndexed { index, placeable ->
                val knownHeight = runtime.knownGroupHeightsPx[index]
                val heightForSight = knownHeight ?: 0
                val topPx = runtime.latestFrame.groups.getOrNull(index)?.topPx ?: 0.0
                val isInSight =
                    topPx <= height + heightForSight + overscanPx &&
                        topPx >= -heightForSight - overscanPx
                if (knownHeight == null && isInSight) {
                    runtime.knownGroupHeightsPx[index] = placeable.height
                    runtime.knownGroupWidthsPx[index] = placeable.width
                    runtime.requestLayout(sync = true, force = false)
                } else if (
                    knownHeight != null &&
                    (
                        knownHeight != placeable.height ||
                            runtime.knownGroupWidthsPx[index] != placeable.width
                        )
                ) {
                    runtime.knownGroupHeightsPx[index] = placeable.height
                    runtime.knownGroupWidthsPx[index] = placeable.width
                    runtime.requestLayout(sync = true, force = false)
                }
            }
        }

        var localFrame = runtime.latestFrame
        if (runtime.hasPendingLayoutForMeasure()) {
            val result = engine.layout(
                AmllLayoutInput(
                    viewportWidthPx = width.toDouble(),
                    viewportHeightPx = height.toDouble(),
                    groupHeightsPx = runtime.knownGroupHeightsPx.map { it?.toDouble() },
                    interludeDotsWidthPx = if (runtime.interludeDotsMeasurementAvailable) {
                        dotPlaceable.width.toDouble()
                    } else {
                        0.0
                    },
                    interludeDotsHeightPx = if (runtime.interludeDotsMeasurementAvailable) {
                        dotPlaceable.height.toDouble()
                    } else {
                        0.0
                    },
                    scrollOffsetPx = runtime.scrollOffsetPx,
                    fontSizePx = fontSizePx,
                    bottomLineHeightPx = 0.0,
                    hidePassedLines = false,
                    isNonDynamic = engine.isNonDynamic,
                    enableSpring = parameters.springEnabled,
                    enableScale = true,
                    enableBlur = true,
                    isUserScrolling = runtime.isUserScrolling,
                    // Core checks window.innerWidth, not the width of a split lyric pane.
                    isCompact = compactMode,
                    isPlaying = isPlaying,
                    sync = runtime.syncNextLayout,
                    // `setEnableSpring(false)` snaps Spring values through the separate
                    // `!enableSpring` branch; it does not set calcLayout's `force` argument.
                    force = runtime.forceNextLayout,
                    alwaysPostpositionBackground = alwaysPostpositionBackground,
                ),
            )
            runtime.scrollMinPx = result.scrollMinOffsetPx
            runtime.scrollMaxPx = result.scrollMaxOffsetPx
            runtime.needsLayout = false
            runtime.syncNextLayout = false
            runtime.forceNextLayout = false
            runtime.hasPerformedInitialLayout = true
            localFrame = engine.currentFrame()
            runtime.latestFrame = localFrame
            runtime.signalMotion()
        }

        layout(width, height) {
            val dotsTarget = localFrame.interludeDotsTarget?.also {
                runtime.lastVisibleInterludeDotsTarget = it
            } ?: runtime.lastVisibleInterludeDotsTarget
            if (dotsTarget != null) {
                // InterludeDots.setTransform serializes both axes with toFixed(2).
                val x = roundToAmllPrecision(dotsTarget.xPx, scale = 100.0)
                val y = roundToAmllPrecision(dotsTarget.yPx, scale = 100.0)
                val integralX = floor(x).toInt()
                val integralY = floor(y).toInt()
                // Core writes a physical CSS `left`, independent of the host locale direction.
                dotPlaceable.placeWithLayer(integralX, integralY) {
                    translationX = (x - integralX).toFloat()
                    translationY = (y - integralY).toFloat()
                }
            } else {
                dotPlaceable.place(0, height + dotPlaceable.height)
            }
            // Every group sits at the origin. Its own layer carries the spring-driven Y and
            // whether it is drawn at all, so a frame touches layer properties, never this layout.
            groupPlaceables.forEach { placeable -> placeable.placeRelative(0, 0) }
        }
    }

    activeKeyboardIndex?.takeIf { isPlaying }?.let { activeGroupIndex ->
        document.groups.getOrNull(activeGroupIndex)?.let { group ->
            val announcement = amllLyricGroupAccessibilityLabel(
                group, accessibility, group.isBackgroundFirst && !alwaysPostpositionBackground,
            )
            Box(
                modifier = Modifier
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(1, 1))
                        layout(1, 1) { placeable.place(IntOffset.Zero) }
                    }
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = accessibility.currentAnnouncement(announcement)
                    },
            )
        }
    }
}

/**
 * Numeric counterpart of the CSS values emitted through `Number.toFixed()`.
 *
 * `kotlin.math.round` uses ties-to-even, while ECMAScript `toFixed()` rounds a mathematical
 * half away from zero (before the source number's ordinary binary-representation effects).
 */
internal fun roundToAmllPrecision(value: Double, scale: Double): Double {
    if (!value.isFinite()) return value
    val scaled = value * scale
    val rounded = if (scaled >= 0.0) {
        floor(scaled + 0.5)
    } else {
        ceil(scaled - 0.5)
    }
    return rounded / scale
}

@Composable
private fun AmllLyricGroupContent(
    group: AmllLyricGroup,
    presentation: AmllGroupPresentationState,
    blurEffects: AmllBlurEffectCache,
    positionState: State<Long>,
    inactiveWordPositionMs: Long,
    isPlaying: Boolean,
    parameters: AmllLyricVisualParameters,
    androidPresentation: Boolean,
    alwaysPostpositionBackground: Boolean,
    isNonDynamic: Boolean,
    hasDuetLine: Boolean,
    viewportHovered: Boolean,
    focusRequester: FocusRequester,
    canFocus: Boolean,
    keyboardFocused: Boolean,
    accessibility: AmllLyricAccessibilityLabels,
    accessibilityLabel: String,
    onFocusChanged: (Boolean) -> Unit,
    gestureKey: AmllViewportRuntime,
    seekEnabled: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val baseFontSizeDp = parameters.baseFontSizeSp
    val isActive by presentation.isActive
    val renderMode by presentation.renderMode
    val animateMaskAlpha by presentation.animateMaskAlpha
    val opacityTarget by presentation.opacity
    val blurTarget by presentation.blurPx
    var pressed by remember { mutableStateOf(false) }
    val wrapperHorizontalPadding = when {
        // This host override appears after core's <=500px rule and therefore wins on Android.
        androidPresentation -> (baseFontSizeDp * 0.75f).dp
        else -> parameters.horizontalPaddingDp.dp
    }
    val wrapperVerticalPadding = (baseFontSizeDp * 0.4f).dp
    val gapPx = with(density) { (baseFontSizeDp * 0.3f).dp.roundToPx() }
    val shouldBackgroundBeFirst =
        !alwaysPostpositionBackground && group.isBackgroundFirst
    val shape = RoundedCornerShape((baseFontSizeDp * 0.25f).dp)
    val transitionSpec: FiniteAnimationSpec<Float> =
        if (parameters.transitionDurationMs == 0) {
        snap()
    } else {
        tween(parameters.transitionDurationMs, easing = AmllCssEase)
    }
    // The CSS transitions on opacity / filter / background-color. Their targets change only
    // when the engine lays out; the animated values are read from draw-phase blocks below.
    val renderedOpacity = animateFloatAsState(
        targetValue = opacityTarget.toFloat().coerceIn(0f, 1f),
        animationSpec = transitionSpec,
        label = "amll-group-opacity-${group.id}",
    )
    val renderedBlurPx = animateFloatAsState(
        targetValue = if (viewportHovered) 0f else blurTarget.toFloat(),
        animationSpec = transitionSpec,
        label = "amll-group-blur-${group.id}",
    )
    val renderedBackgroundWrapperOpacity = animateFloatAsState(
        targetValue = if (isActive || !isPlaying) 1f else 0f,
        animationSpec = if (parameters.transitionDurationMs == 0) {
            snap()
        } else {
            tween(300, easing = AmllCssEase)
        },
        label = "amll-background-wrapper-opacity-${group.id}",
    )
    val wrapperModifier = Modifier
        .fillMaxWidth()
        // LyricLineGroup detaches its node outside the overscan band. Skipping drawContent here
        // skips the layer below it, so an off-screen group costs neither a draw nor a blur pass.
        .drawWithContent { if (presentation.placed.value) drawContent() }
        // Android may allocate the alpha saveLayer at the original, untranslated bounds.
        // Move the parent first so the child blends the blurred glyphs at their visible Y.
        .graphicsLayer {
            translationY = roundToAmllPrecision(presentation.topPx.doubleValue, scale = 10.0)
                .toFloat()
            clip = false
        }
        .graphicsLayer {
            alpha = renderedOpacity.value
            // CSS `blur(Npx)` uses logical CSS pixels. Compose dp is the corresponding logical
            // unit; converting N from device px first made Native blur too weak on HiDPI screens.
            renderEffect = blurEffects.effectFor(renderedBlurPx.value.dp.toPx())
            clip = false
        }
        .drawWithContent {
            drawContent()
            if (keyboardFocused) {
                val strokeWidth = 3.dp.toPx()
                val outlineOffset = 2.dp.toPx()
                val pathExpansion = outlineOffset + strokeWidth / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = Offset(-pathExpansion, -pathExpansion),
                    size = Size(
                        width = size.width + pathExpansion * 2f,
                        height = size.height + pathExpansion * 2f,
                    ),
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
            }
        }
        .pointerInput(gestureKey, group.id, seekEnabled) {
            if (!seekEnabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    pressed = true
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                    }
                },
                onTap = { onClick() },
            )
        }
        .focusProperties { this.canFocus = canFocus }
        .focusRequester(focusRequester)
        .onFocusChanged { state -> onFocusChanged(state.isFocused) }
        .focusable()
        .semantics {
            contentDescription = accessibilityLabel
            selected = isActive
            if (isActive) stateDescription = accessibility.currentLyric
            if (seekEnabled) {
                role = Role.Button
                onClick(label = accessibility.seekToLyric) {
                    onClick()
                    true
                }
            }
        }
        .padding(
            horizontal = wrapperHorizontalPadding,
            vertical = wrapperVerticalPadding,
        )

    Layout(
        modifier = wrapperModifier,
        content = {
            AmllLyricLineContent(
                line = group.mainLine,
                positionState = positionState,
                inactiveWordPositionMs = inactiveWordPositionMs,
                active = renderMode == AmllLineRenderMode.GRADIENT,
                maskScale = presentation.mainScale,
                maskRenderMode = renderMode,
                animateMaskAlpha = animateMaskAlpha,
                baseFontSizeDp = baseFontSizeDp,
                androidPresentation = androidPresentation,
                isNonDynamic = isNonDynamic,
                hasDuetLine = hasDuetLine,
                effectiveDuet = group.mainLine.isDuet,
                isBackgroundLine = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val scale = roundToAmllPrecision(
                                value = presentation.mainScale.doubleValue,
                                scale = 10_000.0,
                            ).toFloat()
                            scaleX = scale
                            scaleY = scale
                        transformOrigin = if (group.mainLine.isDuet) {
                            TransformOrigin(1f, 0.5f)
                        } else {
                            TransformOrigin(0f, 0.5f)
                        }
                    },
            )
            group.backgroundLine?.let { backgroundLine ->
                /*
                 * Core has two distinct transform nodes:
                 *   bgWrapper: translateY(slide%) scale(0.8..1), origin at the wrapper edge
                 *   lyricBgLine: scale(lineSpring), origin at the line's horizontal edge/center Y
                 * Multiplying both scales into one layer changes the translation and Y pivot while either
                 * spring is moving, so preserve the DOM nesting literally.
                 */
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        // `.bgWrapper` has z-index:-1, including while its slide overlaps main.
                        .zIndex(-1f)
                        .graphicsLayer {
                            val slideYPercent = presentation.backgroundSlideYPercent.doubleValue
                            val wrapperScale = roundToAmllPrecision(
                                value = presentation.backgroundWrapperScale.doubleValue,
                                scale = 1_000.0,
                            ).toFloat()
                            val serializedSlide = roundToAmllPrecision(
                                value = slideYPercent,
                                scale = 10.0,
                            ).toFloat()
                            val backgroundWrapperHidden = isAmllBackgroundWrapperHidden(
                                slideYPercent = slideYPercent,
                                isActive = presentation.isActive.value,
                                shouldBackgroundBeFirst = shouldBackgroundBeFirst,
                            )
                            scaleX = wrapperScale
                            scaleY = wrapperScale
                            alpha = if (backgroundWrapperHidden) {
                                0f
                            } else {
                                parameters.backgroundLineOpacity *
                                    renderedBackgroundWrapperOpacity.value
                            }
                            translationY = size.height * serializedSlide / 100f
                            transformOrigin = when {
                                group.mainLine.isDuet && shouldBackgroundBeFirst ->
                                    TransformOrigin(1f, 1f)
                                group.mainLine.isDuet -> TransformOrigin(1f, 0f)
                                shouldBackgroundBeFirst -> TransformOrigin(0f, 1f)
                                else -> TransformOrigin(0f, 0f)
                            }
                        },
                ) {
                    AmllLyricLineContent(
                        line = backgroundLine,
                        positionState = positionState,
                        inactiveWordPositionMs = inactiveWordPositionMs,
                        active = renderMode == AmllLineRenderMode.GRADIENT,
                        maskScale = presentation.backgroundScale,
                        maskRenderMode = renderMode,
                        animateMaskAlpha = animateMaskAlpha,
                        baseFontSizeDp = max(baseFontSizeDp * 0.7f, 10f),
                        androidPresentation = androidPresentation,
                        isNonDynamic = isNonDynamic,
                        hasDuetLine = hasDuetLine,
                        // LyricLineGroup.addBgLine() mirrors the main line's duet class.
                        effectiveDuet = group.mainLine.isDuet,
                        isBackgroundLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val lineScale = roundToAmllPrecision(
                                    value = presentation.backgroundScale.doubleValue,
                                    scale = 10_000.0,
                                ).toFloat()
                                scaleX = lineScale
                                scaleY = lineScale
                                transformOrigin = if (group.mainLine.isDuet) {
                                    TransformOrigin(1f, 0.5f)
                                } else {
                                    TransformOrigin(0f, 0.5f)
                                }
                            },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val main = measurables.first().measure(constraints)
        val postpositionIsActive = presentation.isActive.value || !isPlaying
        val inactivePostpositionInsetPx = if (
            !shouldBackgroundBeFirst && !postpositionIsActive
        ) {
            with(density) { wrapperHorizontalPadding.roundToPx() }
        } else {
            0
        }
        val backgroundWidth =
            (constraints.maxWidth - inactivePostpositionInsetPx * 2).coerceAtLeast(0)
        val background = measurables.getOrNull(1)?.measure(
            constraints.copy(
                minWidth = backgroundWidth,
                maxWidth = backgroundWidth,
                minHeight = 0,
            ),
        )
        val activeProgress =
            (1.0 - abs(presentation.backgroundSlideYPercent.doubleValue) / 80.0).coerceIn(0.0, 1.0)
        val postpositionBackgroundInFlow =
            background != null && !shouldBackgroundBeFirst && postpositionIsActive
        val measuredHeight = when {
            background == null -> main.height
            shouldBackgroundBeFirst ->
                main.height + gapPx + (background.height * activeProgress).roundToInt()
            postpositionBackgroundInFlow -> main.height + gapPx + background.height
            else -> main.height
        }
        layout(constraints.maxWidth, measuredHeight) {
            if (background == null) {
                main.placeRelative(0, 0)
            } else if (shouldBackgroundBeFirst) {
                val visibleBackgroundHeight = (background.height * activeProgress).roundToInt()
                background.placeRelative(0, visibleBackgroundHeight - background.height)
                main.placeRelative(0, visibleBackgroundHeight + gapPx)
            } else {
                main.placeRelative(0, 0)
                background.placeRelative(
                    inactivePostpositionInsetPx,
                    if (postpositionBackgroundInFlow) main.height + gapPx else main.height,
                )
            }
        }
    }
}

/**
 * Whether a group at [topPx] intersects the viewport extended by [overscanPx] on both ends —
 * the band inside which `LyricLineGroup` keeps its DOM node attached. Groups outside it are not
 * placed, so Compose neither draws them nor renders their blur layers.
 */
internal fun isAmllGroupWithinOverscan(
    topPx: Double,
    heightPx: Double,
    viewportHeightPx: Double,
    overscanPx: Double,
): Boolean = topPx <= viewportHeightPx + overscanPx && topPx + heightPx >= -overscanPx

/**
 * `LyricLineGroup.renderStyles()` compares the serialized one-decimal slide against ±80.0 before
 * applying `.bgWrapperHidden`.
 */
internal fun isAmllBackgroundWrapperHidden(
    slideYPercent: Double,
    isActive: Boolean,
    shouldBackgroundBeFirst: Boolean,
): Boolean {
    if (isActive) return false
    val serializedSlide = roundToAmllPrecision(slideYPercent, scale = 10.0)
    val hiddenTarget = if (shouldBackgroundBeFirst) 80.0 else -80.0
    return serializedSlide == hiddenTarget
}

@Composable
private fun AmllLyricLineContent(
    line: AmllLyricLine,
    positionState: State<Long>,
    inactiveWordPositionMs: Long,
    active: Boolean,
    maskScale: State<Double>,
    maskRenderMode: AmllLineRenderMode,
    animateMaskAlpha: Boolean,
    baseFontSizeDp: Float,
    androidPresentation: Boolean,
    isNonDynamic: Boolean,
    hasDuetLine: Boolean,
    effectiveDuet: Boolean,
    isBackgroundLine: Boolean,
    modifier: Modifier,
) {
    // Core uses the physical CSS values `text-align:right` / `text-align:start`.
    val textAlign = if (effectiveDuet) TextAlign.Right else TextAlign.Start
    // `.lyricLine` has margin:-.2em/padding:.2em, so its default net layout inset is zero.
    // Android changes only the padding to .42em, leaving a visible .22em on each edge.
    // Background lines add another .2em on each edge through main-line 1.2em/-1em.
    val netVerticalInsetDp =
        (if (androidPresentation) baseFontSizeDp * 0.22f else 0f) +
            (if (isBackgroundLine) baseFontSizeDp * 0.2f else 0f)

    Layout(
        modifier = modifier,
        content = {
            Column(
                modifier = Modifier.padding(vertical = netVerticalInsetDp.dp),
            ) {
                AmllTimedWordLine(
                    line = line,
                    positionState = positionState,
                    inactiveWordPositionMs = inactiveWordPositionMs,
                    active = active,
                    baseFontSizeSp = baseFontSizeDp,
                    androidPresentation = androidPresentation,
                    isNonDynamic = isNonDynamic,
                    maskScale = maskScale,
                    maskRenderMode = maskRenderMode,
                    animateMaskAlpha = animateMaskAlpha,
                    modifier = Modifier.fillMaxWidth(),
                )
                line.translatedText?.takeIf(String::isNotBlank)?.let { translated ->
                    AmllSubLine(translated, baseFontSizeDp, textAlign)
                }
                line.romanText?.takeIf(String::isNotBlank)?.let { roman ->
                    AmllSubLine(roman, baseFontSizeDp, textAlign)
                }
            }
        },
    ) { measurables, constraints ->
        val horizontalInset = if (hasDuetLine) {
            (constraints.maxWidth * 0.15f).roundToInt()
        } else {
            0
        }
        val contentWidth = (constraints.maxWidth - horizontalInset).coerceAtLeast(0)
        val child = measurables.single().measure(
            constraints.copy(
                minWidth = contentWidth,
                maxWidth = contentWidth,
                minHeight = 0,
            ),
        )
        layout(constraints.maxWidth, child.height) {
            // `.hasDuetLine .lyricDuetLine` uses physical `padding-left:15%`.
            child.place(if (effectiveDuet) horizontalInset else 0, 0)
        }
    }
}

@Composable
private fun AmllSubLine(
    text: String,
    baseFontSizeDp: Float,
    textAlign: TextAlign,
) {
    val density = LocalDensity.current
    val sizeDp = max(baseFontSizeDp * 0.5f, 10f)
    val fontSize = with(density) { sizeDp.dp.toSp() }
    val lineHeight = with(density) { (sizeDp * 1.5f).dp.toSp() }
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFFE1E1E1),
        fontSize = fontSize,
        fontWeight = FontWeight.Normal,
        lineHeight = lineHeight,
        textAlign = textAlign,
    )
}

@Composable
private fun AmllInterludeDotsVisual(
    target: AmllInterludeDotsTarget?,
    isPlaying: Boolean,
    baseFontSizeDp: Float,
    transitionDurationMs: Int,
) {
    val density = LocalDensity.current
    val visualRuntime = remember { AmllInterludeVisualRuntime() }
    if (visualRuntime.target != target) {
        /*
         * InterludeDots.setInterlude() resets its private clock to startTime but deliberately leaves
         * the last inline transform/dot opacity untouched until the next rAF update.
         */
        visualRuntime.setInterlude(target)
    }
    LaunchedEffect(visualRuntime, target, isPlaying) {
        if (!isPlaying || target == null) return@LaunchedEffect
        var previousFrameNanos = withFrameNanos { it }
        while (true) {
            val currentFrameNanos = withFrameNanos { it }
            val deltaMs = amllFrameDeltaMillis(
                previousFrameNanos = previousFrameNanos,
                currentFrameNanos = currentFrameNanos,
            )
            previousFrameNanos = currentFrameNanos
            visualRuntime.update(deltaMs)
        }
    }
    val visual = visualRuntime.visual
    val wrapperOpacity by animateFloatAsState(
        targetValue = if (target == null) 0f else 1f,
        animationSpec = if (transitionDurationMs == 0) {
            snap()
        } else {
            tween(250, easing = AmllCssEase)
        },
        label = "amll-interlude-enabled-opacity",
    )

    Layout(
        modifier = Modifier
            .graphicsLayer {
                // globalOpacity is already multiplied into each dot exactly once.
                alpha = wrapperOpacity
                scaleX = visual.scale.toFloat()
                scaleY = visual.scale.toFloat()
                transformOrigin = TransformOrigin.Center
            },
        content = {
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .graphicsLayer { alpha = visual.dotAlphas[index].toFloat() }
                        .background(Color.White, CircleShape),
                )
            }
        },
    ) { measurables, constraints ->
        val fontSizePx = with(density) { baseFontSizeDp.dp.toPx() }
        val oneViewportHeightPercent = constraints.maxHeight * 0.01f
        val dotSizePx = oneViewportHeightPercent
            .coerceIn(fontSizePx * 0.5f, fontSizePx * 3f)
            .roundToInt()
            .coerceAtLeast(1)
        val gapPx = (fontSizePx * 0.25f).roundToInt()
        val paddingHorizontalPx = (fontSizePx * 0.75f).roundToInt()
        // CSS percentage padding, including the vertical axis, resolves against containing width.
        val paddingVerticalPx = (constraints.maxWidth * 0.025f).roundToInt()
        val marginRightPx = with(density) { 4.dp.roundToPx() }
        val widthPx = paddingHorizontalPx * 2 +
            dotSizePx * 3 +
            marginRightPx * 3 +
            gapPx * 2
        val heightPx = paddingVerticalPx * 2 + dotSizePx
        val placeables = measurables.map {
            it.measure(Constraints.fixed(dotSizePx, dotSizePx))
        }
        layout(widthPx, heightPx) {
            var x = paddingHorizontalPx
            placeables.forEach { placeable ->
                placeable.place(x, paddingVerticalPx)
                x += dotSizePx + marginRightPx + gapPx
            }
        }
    }
}

internal data class AmllInterludeVisual(
    val scale: Double,
    val dotAlphas: List<Double>,
)

private class AmllInterludeVisualRuntime {
    var target: AmllInterludeDotsTarget? = null
        private set
    private var currentTimeMs = 0.0
    var visual by mutableStateOf(
        AmllInterludeVisual(0.0, listOf(0.0, 0.0, 0.0)),
    )
        private set

    fun setInterlude(newTarget: AmllInterludeDotsTarget?) {
        target = newTarget
        currentTimeMs = newTarget?.startTimeMs ?: 0.0
    }

    fun update(deltaMs: Double) {
        val currentTarget = target ?: return
        currentTimeMs += deltaMs
        visual = computeAmllInterludeVisual(currentTarget, currentTimeMs)
    }
}

internal fun computeAmllInterludeVisual(
    target: AmllInterludeDotsTarget?,
    nowMs: Double,
): AmllInterludeVisual {
    if (target == null) {
        return AmllInterludeVisual(0.0, listOf(0.0, 0.0, 0.0))
    }
    val interludeDuration = target.endTimeMs - target.startTimeMs
    val currentDuration = max(0.0, nowMs - target.startTimeMs)
    if (interludeDuration <= 0.0 || currentDuration > interludeDuration) {
        return AmllInterludeVisual(0.0, listOf(0.0, 0.0, 0.0))
    }
    val breatheDuration = interludeDuration / ceil(interludeDuration / 1_500.0)
    var scale = sin(1.5 * PI - (currentDuration / breatheDuration) * 2.0) / 20.0 + 1.0
    var globalOpacity = 1.0
    if (currentDuration < 2_000.0) {
        scale *= easeOutExpo(currentDuration / 2_000.0)
    }
    if (currentDuration < 500.0) {
        globalOpacity = 0.0
    } else if (currentDuration < 1_000.0) {
        globalOpacity *= (currentDuration - 500.0) / 500.0
    }
    val remaining = interludeDuration - currentDuration
    if (remaining < 750.0) {
        scale *= 1.0 - easeInOutBack((750.0 - remaining) / 750.0 / 2.0)
    }
    if (remaining < 375.0) {
        globalOpacity *= (remaining / 375.0).coerceIn(0.0, 1.0)
    }
    val dotsDuration = max(0.0, interludeDuration - 750.0)
    fun dotOpacity(offset: Double): Double {
        if (dotsDuration <= 0.0) return 1.0
        return max(
            0.25,
            (((currentDuration - offset) * 3.0) / dotsDuration) * 0.75,
        ).coerceAtMost(1.0)
    }
    return AmllInterludeVisual(
        scale = max(0.0, scale) * 0.7,
        dotAlphas = listOf(
            (globalOpacity * dotOpacity(0.0)).coerceIn(0.0, 1.0),
            (globalOpacity * dotOpacity(dotsDuration / 3.0)).coerceIn(0.0, 1.0),
            (globalOpacity * dotOpacity(dotsDuration / 3.0 * 2.0)).coerceIn(0.0, 1.0),
        ),
    )
}

private fun easeInOutBack(value: Double): Double {
    val x = value.coerceIn(0.0, 1.0)
    val c1 = 1.70158
    val c2 = c1 * 1.525
    return if (x < 0.5) {
        ((2.0 * x).pow(2.0) * ((c2 + 1.0) * 2.0 * x - c2)) / 2.0
    } else {
        ((2.0 * x - 2.0).pow(2.0) * ((c2 + 1.0) * (x * 2.0 - 2.0) + c2) + 2.0) /
            2.0
    }
}

private fun easeOutExpo(value: Double): Double {
    val x = value.coerceIn(0.0, 1.0)
    return if (x == 1.0) 1.0 else 1.0 - 2.0.pow(-10.0 * x)
}
