package com.redstar.redefinencm

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.redstar.redefinencm.amll.AmllPlaybackAnchor
import com.redstar.redefinencm.amll.AmllPlaybackClock

/** One confirmed selection. Never project the initial/cached position or change the transport clock. */
internal class HostPosition(initial: Long?, private val durationMs: Long? = null) : AmllPlaybackClock {
    val time: State<Long?> get() = this
    override var value by mutableStateOf(initial)
        private set
    override var anchor by mutableStateOf<AmllPlaybackAnchor?>(null)
        private set
    private var lastUi = initial
    private var lastLyricTick: Long? = null
    private var acceptFrom = 0L
    private var advancing = false

    fun setPlaying(playing: Boolean) {
        advancing = playing
        if (!playing) anchor = null
    }

    fun seekStarted(now: Long) {
        acceptFrom = now
        lastLyricTick = null
        anchor = null
    }

    fun lyricTick(ms: Long, now: Long, sampledAt: Long = now, speed: Float = 1f) {
        if (sampledAt < acceptFrom || sampledAt > now) return
        acceptFrom = sampledAt
        lastLyricTick = sampledAt
        publish(ms, sampledAt, speed)
    }

    private fun publish(ms: Long, sampledAt: Long, speed: Float) {
        // Repeated samples signal no progress. A seek must also land exactly on its first sample.
        val previous = value
        val moving = previous == null || ms > previous
        anchor = if (advancing && moving && speed.isFinite() && speed > 0f && speed <= 4f) {
            AmllPlaybackAnchor(ms, sampledAt, speed, durationMs)
        } else null
        value = ms
    }

    fun uiTick(ms: Long, now: Long, pausedSeek: Boolean = false) {
        // Both timers may be active. Do not let an older UI field overwrite the lyric clock,
        // including an unchanged UI value observed after pause/focus return.
        if (ms == lastUi) return
        lastUi = ms
        if (pausedSeek || lyricFreshFor(now) == 0L) {
            if (pausedSeek) seekStarted(now)
            publish(ms, now, if (pausedSeek) 0f else 1f)
        }
    }

    fun lyricFreshFor(now: Long): Long = lastLyricTick?.let {
        (AmllPlaybackAnchor.MAX_GAP_MS - (now - it)).coerceAtLeast(0L)
    } ?: 0L
}
