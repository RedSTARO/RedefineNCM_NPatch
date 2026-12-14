package com.redstar.redefinencm.playback

/** Implementations deliver callbacks serially on the same thread as the caller. */
interface PlaybackPort {
    /** Only state notifications may reuse media. Explicit refreshes always read the full session. */
    fun read(previousForStateUpdate: Sample? = null): Sample
    fun listen(onChange: (stateOnly: Boolean) -> Unit, onDestroyed: () -> Unit)
    fun release()
    fun send(action: Action, targetMs: Long?)
}

/** One foreground connection. A command is a request, never a predicted state change. */
class PlaybackConnection(private val onChanged: (TrackSnapshot?) -> Unit) {
    private var port: PlaybackPort? = null
    private var session = 0L
    private var occurrence = 0L
    private var lastQueueId: Long? = null
    var snapshot: TrackSnapshot? = null
        private set

    fun attach(source: PlaybackPort) {
        detach()
        val generation = ++session
        occurrence = 0
        port = source
        try {
            source.listen(
                onChange = { stateOnly -> if (session == generation) update(stateOnly) },
                onDestroyed = { if (session == generation) detach() },
            )
        } catch (_: RuntimeException) {
            detach()
            return
        }
        refresh()
    }

    fun detach() {
        val old = port ?: return
        ++session // Invalidate callbacks before unregistering, even if unregister fails.
        port = null
        lastQueueId = null
        snapshot = null
        try {
            old.release()
        } catch (_: RuntimeException) {
            // A dead host process may already have torn down the binder.
        }
        onChanged(null)
    }

    fun refresh() = update(stateOnly = false)

    private fun update(stateOnly: Boolean) {
        val source = port ?: return
        val previous = snapshot?.sample
        val sample = try {
            source.read(if (stateOnly) previous else null)
        } catch (_: RuntimeException) {
            detach()
            return
        }
        if (sample == previous) return
        val queueChanged = lastQueueId != null && sample.queueItemId != null && lastQueueId != sample.queueItemId
        val mediaChanged = previous?.media?.id != sample.media?.id ||
            previous?.media?.songId != sample.media?.songId ||
            (sample.media?.id == null && previous?.media?.title != sample.media?.title) ||
            (previous?.media == null) != (sample.media == null)
        if (previous == null || queueChanged || mediaChanged) occurrence++
        if (sample.queueItemId != null || mediaChanged) lastQueueId = sample.queueItemId
        snapshot = TrackSnapshot(Selection(session, occurrence, sample.media?.id), sample)
        onChanged(snapshot)
    }

    /** True means submitted, not acknowledged. Recheck in case the view or a drag is stale. */
    fun request(selection: Selection, action: Action, targetMs: Long? = null): Boolean {
        if (selection != snapshot?.selection) return false
        refresh()
        val current = snapshot ?: return false
        if (selection != current.selection || !current.accepts(action, targetMs)) return false
        val source = port ?: return false
        return try {
            source.send(action, targetMs)
            true
        } catch (_: RuntimeException) {
            detach()
            false
        }
    }
}
