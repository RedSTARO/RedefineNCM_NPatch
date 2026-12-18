package com.redstar.redefinencm.amll

import androidx.compose.runtime.State

/** [value] is always the last confirmed position. Only lyric rendering uses the optional
 * snapshot-backed [anchor]; transport, scrubbing and user actions must use the original time. */
interface AmllPlaybackClock : State<Long?> {
    val anchor: AmllPlaybackAnchor?
}

/** Native samples use Android uptime, not wall time or elapsedRealtime. Stop after a short
 * gap rather than letting a buffering, detached or stalled player keep singing on its own. */
data class AmllPlaybackAnchor(
    val positionMs: Long,
    val sampledAtMs: Long,
    val speed: Float,
    val durationMs: Long?,
) {
    fun positionAt(uptimeMs: Long): Long {
        val age = (uptimeMs - sampledAtMs).coerceIn(0L, MAX_GAP_MS)
        val limit = durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE
        return (positionMs + age * speed.toDouble()).toLong().coerceAtMost(limit)
    }

    fun needsFrame(uptimeMs: Long): Boolean = uptimeMs - sampledAtMs < MAX_GAP_MS &&
        (durationMs == null || durationMs <= 0 || positionAt(uptimeMs) < durationMs)

    companion object {
        const val MAX_GAP_MS = 250L
    }
}
