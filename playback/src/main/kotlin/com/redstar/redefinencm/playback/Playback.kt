package com.redstar.redefinencm.playback

enum class Transport { PLAYING, PAUSED, BUFFERING, STOPPED, UNKNOWN }
enum class Action { PLAY, PAUSE, PREVIOUS, NEXT, SEEK }

/** All timestamps are in SystemClock.elapsedRealtime() milliseconds, never wall time. */
data class ClockAnchor(
    val positionMs: Long?,
    val sampledAtMs: Long?,
    val speed: Float,
    val transport: Transport,
) {
    fun canAdvance(nowMs: Long): Boolean = transport == Transport.PLAYING &&
        positionMs != null && positionMs >= 0 && sampledAtMs != null && sampledAtMs in 1..nowMs &&
        speed.isFinite() && speed > 0

    fun positionAt(nowMs: Long, durationMs: Long?, visible: Boolean): Long? {
        val start = positionMs?.takeIf { it >= 0 } ?: return null
        val position = if (visible && canAdvance(nowMs)) {
            (start + (nowMs - checkNotNull(sampledAtMs)) * speed.toDouble()).toLong()
        } else start
        return position.coerceAtMost(durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }
}

/** A host media ID is opaque. Even an all-digit value is not a verified lyrics lookup key. */
data class Media(
    val id: String?,
    val title: String?,
    val artist: String?,
    val durationMs: Long?,
    val hasArtwork: Boolean = false,
    val songId: Long? = null,
    val embeddedLyrics: String? = null,
    val artwork: android.graphics.Bitmap? = null,
    val artworkUri: String? = null,
    val album: String? = null,
    // An opaque numeric ID is only a candidate. A conflicting URI rules it out entirely.
    val candidateSongId: Long? = null,
)

data class Sample(
    val media: Media?,
    val queueItemId: Long?,
    val clock: ClockAnchor,
    val advertised: Set<Action>,
)

/** Valid only for the lifetime of one PlaybackConnection. Never persist or reuse across processes. */
data class Selection(val session: Long, val occurrence: Long, val mediaId: String?)

data class TrackSnapshot(val selection: Selection, val sample: Sample) {
    val commands: Set<Action> = with(sample) {
        if (media == null || (media.id == null && queueItemId == null)) return@with emptySet()
        advertised.filterTo(mutableSetOf()) { action ->
            when (action) {
                Action.PLAY -> clock.transport == Transport.PAUSED || clock.transport == Transport.STOPPED
                Action.PAUSE -> clock.transport == Transport.PLAYING
                Action.SEEK -> (media.durationMs ?: 0) > 0 && (clock.positionMs ?: -1) >= 0 &&
                    (clock.transport == Transport.PLAYING || clock.transport == Transport.PAUSED)
                Action.PREVIOUS, Action.NEXT -> clock.transport != Transport.UNKNOWN
            }
        }
    }

    fun accepts(action: Action, targetMs: Long?): Boolean {
        if (action !in commands) return false
        if (action != Action.SEEK) return targetMs == null
        val duration = sample.media?.durationMs ?: return false
        return targetMs != null && targetMs in 0..duration
    }
}
