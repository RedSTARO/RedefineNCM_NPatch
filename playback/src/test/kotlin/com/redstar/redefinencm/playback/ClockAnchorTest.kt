package com.redstar.redefinencm.playback

import org.junit.Assert.*
import org.junit.Test

class ClockAnchorTest {
    private val playing = ClockAnchor(2_000, 1_000, 1.5f, Transport.PLAYING)

    @Test fun usesSourceTimestampWithSpeedAndClampsOnlyKnownDuration() {
        assertEquals(4_250L, playing.positionAt(2_500, null, true))
        assertEquals(3_000L, playing.positionAt(2_500, 3_000, true))
        assertEquals(4_250L, playing.positionAt(2_500, -1, true))
        assertEquals(Long.MAX_VALUE, playing.positionAt(Long.MAX_VALUE, null, true))
    }

    @Test fun hiddenPausedAndBufferingDoNotAdvance() {
        assertEquals(2_000L, playing.positionAt(9_000, null, false))
        for (state in Transport.entries - Transport.PLAYING) {
            assertEquals(2_000L, playing.copy(transport = state).positionAt(9_000, null, true))
        }
    }

    @Test fun invalidSamplesNeverStartAnInventedTimeline() {
        for (position in listOf(-1L, null)) {
            assertNull(playing.copy(positionMs = position).positionAt(2_500, null, true))
        }
        for (time in listOf(null, 0L, -1L, 2_501L)) {
            assertEquals(2_000L, playing.copy(sampledAtMs = time).positionAt(2_500, null, true))
        }
        for (speed in listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f, 0f)) {
            assertEquals(2_000L, playing.copy(speed = speed).positionAt(2_500, null, true))
        }
    }
}
