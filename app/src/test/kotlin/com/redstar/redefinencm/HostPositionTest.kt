package com.redstar.redefinencm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostPositionTest {
    @Test fun compensateOnlyTheActiveLyricPresentationAndNeverTheMountOrSeekTime() {
        val timeline = HostPosition(8_000L, durationMs = 10_000L)
        timeline.setPlaying(true)
        assertNull(timeline.anchor)
        timeline.lyricTick(8_100L, now = 1_080L, sampledAt = 1_000L, speed = 1.5f)
        val anchor = checkNotNull(timeline.anchor)
        assertEquals(8_220L, anchor.positionAt(1_080L))
        assertEquals(8_250L, anchor.positionAt(1_100L))
        assertTrue(anchor.needsFrame(1_100L))
        assertFalse(anchor.needsFrame(1_250L))
        assertEquals(8_475L, anchor.positionAt(2_000L))
        assertEquals(8_100L, timeline.time.value)
        timeline.setPlaying(false)
        assertNull(timeline.anchor)
        timeline.setPlaying(true)
        assertNull(timeline.anchor)
        timeline.lyricTick(9_940L, now = 2_300L, sampledAt = 2_250L, speed = 2f)
        assertEquals(10_000L, timeline.anchor?.positionAt(2_300L))
        assertFalse(checkNotNull(timeline.anchor).needsFrame(2_300L))
    }

    @Test fun lateLyricsCannotUndoSeekOrPreventFallbackAfterAStall() {
        val timeline = HostPosition(2_000L)
        timeline.setPlaying(true)
        timeline.lyricTick(3_000L, now = 1_150L, sampledAt = 1_000L)
        assertEquals(100L, timeline.lyricFreshFor(1_150L))
        timeline.uiTick(3_250L, now = 1_250L)
        assertEquals(3_250L, timeline.time.value)
        timeline.seekStarted(1_281L)
        assertNull(timeline.anchor)
        timeline.lyricTick(3_270L, now = 1_315L, sampledAt = 1_270L)
        assertEquals(3_250L, timeline.time.value)
        timeline.lyricTick(480L, now = 1_331L, sampledAt = 1_320L)
        assertEquals(480L, timeline.time.value)
        assertNull(timeline.anchor)
        timeline.lyricTick(500L, now = 1_350L, speed = Float.NaN)
        assertNull(timeline.anchor)
        timeline.lyricTick(510L, now = 1_351L)
        timeline.lyricTick(510L, now = 1_400L)
        assertNull(timeline.anchor)
    }

    @Test fun lyricClockFollowsEvenWhenUiTimerHasNotStarted() {
        val timeline = HostPosition(null)
        assertNull(timeline.time.value)
        timeline.lyricTick(4_500L, 1_000)
        timeline.uiTick(0L, 1_070)
        timeline.lyricTick(5_200L, 1_700)
        assertEquals(5_200L, timeline.time.value)
        // A focus return or pause must not replay the fallback timer's old value.
        timeline.uiTick(0L, 3_000)
        assertEquals(5_200L, timeline.time.value)
    }

    @Test fun acceptsAnObservedPausedSeekAndMovingFallbackWhenLyricTicksStop() {
        val timeline = HostPosition(1_000L)
        timeline.lyricTick(8_000L, 2_000)
        timeline.uiTick(6_000L, 2_100)
        assertEquals(8_000L, timeline.time.value)
        timeline.uiTick(4_103L, 2_200, pausedSeek = true)
        assertEquals(4_103L, timeline.time.value)
        assertEquals(0L, timeline.lyricFreshFor(3_100))
        timeline.uiTick(4_203L, 3_100)
        assertEquals(4_203L, timeline.time.value)
    }
}
