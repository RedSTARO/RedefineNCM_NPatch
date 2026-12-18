// Android adaptation for RedefineNCM_NPatch, 2026-12-14. SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.amll

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AmllLyricViewportRuntimeTest {
    @Test
    fun systemCancelAtTheBottomOfAWideViewportIsNotATap() {
        val start = Offset(580f, 776f)
        val lastPosition = Offset(581f, 770f)
        val cancelled = touchUp(lastPosition).apply { consume() }

        assertEquals(AmllTouchEnd.CANCEL, amllTouchEnd(cancelled, start, false, 10.0))
        assertEquals(AmllTouchEnd.CANCEL, amllTouchEnd(cancelled, start, true, 10.0))
        // The same motion ending in a real up is still an intentional lyric tap.
        assertEquals(AmllTouchEnd.TAP, amllTouchEnd(touchUp(lastPosition), start, false, 10.0))
    }

    @Test
    fun aReleasedSwipeIsADragEvenIfTheLastSampleReturnsToItsStart() {
        val start = Offset(580f, 776f)

        assertEquals(AmllTouchEnd.DRAG, amllTouchEnd(touchUp(Offset(581f, 755f)), start, false, 10.0))
        assertEquals(AmllTouchEnd.DRAG, amllTouchEnd(touchUp(start), start, true, 10.0))
    }

    private fun touchUp(position: Offset) = PointerInputChange(
        id = PointerId(0),
        uptimeMillis = 100L,
        position = position,
        pressed = false,
        previousUptimeMillis = 90L,
        previousPosition = position,
        previousPressed = true,
        isInitiallyConsumed = false,
    )

    @Test
    fun layoutRequestInvalidatesTheMeasureObserverWhenTheEngineFrameDoesNotChange() {
        val runtime = runtimeAt(0L)
        val engine = runtime.engine
        engine.layout(layoutInput())
        repeat(240) {
            engine.update(deltaMs = 16.0)
        }
        runtime.needsLayout = false

        val frameBeforeTimeChange = engine.currentFrame()
        val timeUpdate = engine.setTime(timeMs = 1_000.0)
        assertTrue(timeUpdate.shouldLayout)
        assertEquals(frameBeforeTimeChange, engine.currentFrame())

        assertInvalidatesMeasure(runtime) { runtime.requestLayout() }
    }

    @Test
    fun advancingClockFollowsTheNextLineWithoutTurningOrdinarySamplesIntoSeeks() {
        val runtime = runtimeAt(500L)
        val engine = runtime.engine
        val initialTargets = engine.layout(layoutInput()).groupTargets
        runtime.needsLayout = false

        runtime.updatePosition(950L)
        assertEquals(950L, runtime.wordPositionState.value)
        assertEquals(500L, runtime.inactiveWordPositionMs)
        assertFalse(runtime.needsLayout)

        runtime.updatePosition(1_010L)
        assertTrue(runtime.needsLayout)
        assertFalse(engine.hasPendingSeekLayout)
        assertEquals(1_010L, runtime.inactiveWordPositionMs)
        val followed = engine.layout(layoutInput()).groupTargets
        assertFalse(followed[0].isActive)
        assertTrue(followed[1].isActive)
        assertEquals(initialTargets[0].topPx, followed[1].topPx)
    }

    @Test
    fun delayedPlaybackFrameMovesBothWordsAndLineBeforeTheNextHostCallback() {
        val runtime = runtimeAt(900L)
        val engine = runtime.engine
        engine.layout(layoutInput())
        runtime.needsLayout = false
        val anchor = AmllPlaybackAnchor(950L, 4_000L, 1f, null)
        runtime.presentSample(950L, anchor, 4_030L)
        assertEquals(980L, runtime.wordPositionState.value)
        assertFalse(runtime.needsLayout)
        runtime.presentSample(950L, anchor, 4_060L)
        assertEquals(1_010L, runtime.wordPositionState.value)
        assertTrue(runtime.needsLayout)
        assertTrue(engine.layout(layoutInput()).groupTargets[1].isActive)
        runtime.scrollOffsetPx = -30.0
        runtime.presentSample(1_005L, AmllPlaybackAnchor(1_005L, 4_063L, 1f, null), 4_065L)
        assertEquals(1_010L, runtime.wordPositionState.value)
        assertEquals(-30.0, runtime.scrollOffsetPx)
        assertFalse(engine.hasPendingSeekLayout)
        runtime.presentSample(120L, null, 4_066L)
        assertEquals(120L, runtime.wordPositionState.value)
        assertTrue(engine.hasPendingSeekLayout)
        assertEquals(0.0, runtime.scrollOffsetPx)
    }

    @Test
    fun missingClockHoldsTheLastTimeAndRecoveryResyncsEvenWithinTheSameLine() {
        val runtime = runtimeAt(1_200L)
        val engine = runtime.engine
        engine.layout(layoutInput())
        runtime.needsLayout = false
        runtime.scrollOffsetPx = -60.0
        runtime.updatePosition(1_240L)

        runtime.updatePosition(null)
        assertEquals(1_240.0, engine.timelineState.currentTimeMs)
        assertEquals(1_240L, runtime.wordPositionState.value)
        assertEquals(1_200L, runtime.inactiveWordPositionMs)
        assertEquals(-60.0, runtime.scrollOffsetPx)
        assertFalse(runtime.needsLayout)

        runtime.updatePosition(1_260L)
        assertEquals(1_260.0, engine.timelineState.currentTimeMs)
        assertEquals(1_260L, runtime.wordPositionState.value)
        assertEquals(1_260L, runtime.inactiveWordPositionMs)
        assertTrue(engine.hasPendingSeekLayout)
        assertTrue(runtime.needsLayout)
        assertEquals(0.0, runtime.scrollOffsetPx)
    }

    @Test
    fun backwardAndLargeClockJumpsApplyTheNewSampleAsASeek() {
        val runtime = runtimeAt(1_100L)
        val engine = runtime.engine
        engine.layout(layoutInput())

        runtime.updatePosition(3_100L)
        assertFalse(engine.hasPendingSeekLayout)
        runtime.updatePosition(5_101L)
        assertTrue(engine.hasPendingSeekLayout)
        assertEquals(5_101.0, engine.timelineState.currentTimeMs)
        engine.layout(layoutInput())

        runtime.updatePosition(500L)
        assertTrue(engine.hasPendingSeekLayout)
        assertEquals(500.0, engine.timelineState.currentTimeMs)
        assertEquals(0, engine.timelineState.scrollToIndex)
    }

    @Test
    fun manualScrollGraceExpiryRequestsMeasureAndRecentersEvenWhilePaused() {
        val runtime = runtimeAt(1_200L)
        val engine = runtime.engine
        val paused = layoutInput().copy(isPlaying = false, enableSpring = false)
        val followedTop = engine.layout(paused).groupTargets[1].topPx
        runtime.isScrolled = true
        runtime.scrollOffsetPx = -60.0
        val scrolled = engine.layout(paused.copy(scrollOffsetPx = runtime.scrollOffsetPx))
        assertEquals(followedTop + 60.0, scrolled.groupTargets[1].topPx)
        runtime.needsLayout = false

        assertInvalidatesMeasure(runtime) { runtime.finishScrollGrace() }

        assertFalse(runtime.isScrolled)
        assertEquals(1_200.0, engine.timelineState.currentTimeMs)
        val reset = engine.layout(paused.copy(scrollOffsetPx = runtime.scrollOffsetPx))
        assertEquals(followedTop, reset.groupTargets[1].topPx)
    }

    @Test
    fun disposingARuntimeCancelsItsGraceAndInertiaJobs() {
        val frameClock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = awaitCancellation()
        }
        runBlocking(frameClock) {
            val runtime = runtimeAt(1_200L)
            runtime.beginScrollHandler(this)
            runtime.launchInertia(this, rawInitialSpeedPxPerMs = 0.7)
            val pending = coroutineContext.job.children.toList()
            try {
                yield()
                assertEquals(2, pending.size)
                assertTrue(pending.all { it.isActive })
                runtime.cancelScrollJobs()
                assertTrue(pending.all { it.isCancelled })
            } finally {
                // Also unblock the test if runtime cancellation regresses.
                pending.forEach { it.cancel() }
            }
            pending.joinAll()
        }
    }

    private fun assertInvalidatesMeasure(runtime: AmllViewportRuntime, update: () -> Unit) {
        var measureInvalidations = 0
        val observer = SnapshotStateObserver { callback -> callback() }
        observer.start()
        try {
            observer.observeReads(
                scope = Unit,
                onValueChangedForScope = { measureInvalidations += 1 },
            ) {
                assertFalse(runtime.hasPendingLayoutForMeasure())
            }

            update()
            Snapshot.sendApplyNotifications()

            assertEquals(1, measureInvalidations)
            assertTrue(runtime.hasPendingLayoutForMeasure())
        } finally {
            observer.stop()
        }
    }

    private fun runtimeAt(positionMs: Long) = AmllViewportRuntime(
        engine = AmllPlayerEngine(
            lines = listOf(
                lyricLine(id = "line-0", startTimeMs = 0L, endTimeMs = 1_000L),
                lyricLine(id = "line-1", startTimeMs = 1_000L, endTimeMs = 2_000L),
            ),
            initialTimeMs = positionMs.toDouble(),
        ),
        initialPositionMs = positionMs,
    )

    private fun lyricLine(
        id: String,
        startTimeMs: Long,
        endTimeMs: Long,
    ): AmllLyricLine = AmllLyricLine(
        id = id,
        startTimeMs = startTimeMs,
        endTimeMs = endTimeMs,
        mainText = id,
        words = listOf(
            AmllLyricWord(
                id = "$id-word",
                text = id,
                startTimeMs = startTimeMs,
                endTimeMs = endTimeMs,
            ),
        ),
    )

    private fun layoutInput(): AmllLayoutInput = AmllLayoutInput(
        viewportWidthPx = 1_200.0,
        viewportHeightPx = 800.0,
        groupHeightsPx = listOf(100.0, 100.0),
        interludeDotsWidthPx = 0.0,
        interludeDotsHeightPx = 0.0,
        scrollOffsetPx = 0.0,
        fontSizePx = 48.0,
        bottomLineHeightPx = 0.0,
        hidePassedLines = false,
        isNonDynamic = false,
        enableSpring = true,
        enableScale = true,
        enableBlur = true,
        isUserScrolling = false,
        isCompact = false,
        isPlaying = true,
        sync = true,
        force = false,
        alwaysPostpositionBackground = false,
    )
}
