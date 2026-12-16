package com.redstar.redefinencm

import android.app.Activity
import android.widget.SeekBar
import com.redstar.redefinencm.playback.Action
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vi0.s

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostTransportTest {
    class Player : Activity() {
        val calls = mutableListOf<String>()
        var bar: SeekBar? = null
        var failAfterNext = false
        fun tb() { calls += if (s.a.d().isPaused) "play" else "pause" }
        fun c6() { calls += "previous" }
        fun o3() {
            calls += "next"
            if (failAfterNext) error("already sent")
        }
        fun hg(): SeekBar? = bar
        protected fun qb(value: SeekBar) {
            check(value === bar)
            calls += "seek:${value.progress}"
        }
    }

    class Incompatible : Activity() {
        fun tb() = true
        fun c6(arg: Boolean) = arg
        fun hg() = "not a seek bar"
        protected fun qb(value: SeekBar) = value.progress
        companion object { @JvmStatic fun o3() = Unit }
    }

    private val owner = Robolectric.buildActivity(Player::class.java).setup()
    private val page = owner.get()
    private val transport = HostTransport(page)
    private val service = s.a.d()
    private val bar = SeekBar(page).apply { max = 65_000; page.bar = this }

    @After fun close() {
        service.isPaused = true
        service.durationMs = 65_000
        owner.pause().stop().destroy()
    }

    @Test fun toggleDirectionIsCheckedAgainAtSubmission() {
        service.isPaused = true
        assertEquals(setOf(Action.PLAY, Action.PREVIOUS, Action.NEXT, Action.SEEK), transport.supported())
        assertTrue(transport.submit(Action.PLAY, null))
        service.isPaused = false
        assertFalse(transport.submit(Action.PLAY, null))
        assertTrue(Action.PAUSE in transport.supported())
        assertTrue(transport.submit(Action.PAUSE, null))
        service.isPaused = true
        assertFalse(transport.submit(Action.PAUSE, null))
        assertEquals(listOf("play", "pause"), page.calls)
    }

    @Test fun directCallsAreNotReplayedAfterFailure() {
        assertTrue(transport.submit(Action.PREVIOUS, null))
        assertTrue(transport.submit(Action.NEXT, null))
        page.failAfterNext = true
        assertFalse(transport.submit(Action.NEXT, null))
        assertEquals(listOf("previous", "next", "next"), page.calls)
    }

    @Test fun seekUsesLiveBarAndExactMilliseconds() {
        assertTrue(transport.submit(Action.SEEK, 12_345L))
        page.bar = SeekBar(page).apply { max = 65_000 }
        assertTrue(transport.submit(Action.SEEK, 65_000L))
        assertTrue(transport.submit(Action.SEEK, 0L))
        assertEquals(12_345, bar.progress)
        assertEquals(listOf("seek:12345", "seek:65000", "seek:0"), page.calls)
    }

    @Test fun invalidTargetsAndUnavailableControlsDoNotChangeProgress() {
        bar.progress = 123
        for (action in Action.entries - Action.SEEK) assertFalse(transport.submit(action, 0L))
        for (target in listOf(null, -1L, 65_001L, Long.MAX_VALUE)) assertFalse(transport.submit(Action.SEEK, target))
        fun unavailable() {
            assertFalse(Action.SEEK in transport.supported())
            assertFalse(transport.submit(Action.SEEK, 22L))
        }
        service.durationMs = 70_000
        unavailable()
        service.durationMs = bar.max
        bar.isEnabled = false
        unavailable()
        bar.isEnabled = true
        page.bar = null
        unavailable()
        assertEquals(123, bar.progress)
        assertTrue(page.calls.isEmpty())
    }

    @Test fun unrelatedSignaturesFailClosed() {
        val other = Robolectric.buildActivity(Incompatible::class.java).setup()
        try {
            val incompatible = HostTransport(other.get())
            assertTrue(incompatible.supported().isEmpty())
            for (action in Action.entries) assertFalse(incompatible.submit(action, if (action == Action.SEEK) 0L else null))
        } finally {
            other.pause().stop().destroy()
        }
    }
}
