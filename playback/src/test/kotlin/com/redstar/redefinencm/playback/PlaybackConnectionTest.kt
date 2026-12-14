package com.redstar.redefinencm.playback

import android.media.session.PlaybackState
import org.junit.Assert.*
import org.junit.Test

class PlaybackConnectionTest {
    private val media = Media("A", "a", "artist", 10_000)
    private val paused = ClockAnchor(100, 200, 1f, Transport.PAUSED)
    private val first = Sample(media, 1, paused, Action.entries.toSet())
    private val source = FakePort(first)
    private val history = mutableListOf<TrackSnapshot?>()
    private val connection = PlaybackConnection { history += it }.apply { attach(source) }
    private val selection get() = checkNotNull(connection.snapshot).selection

    @Test fun submittingDoesNotPredictOrRepeatPlayback() {
        val key = selection
        assertTrue(connection.request(key, Action.PLAY))
        assertEquals(listOf(Action.PLAY to null), source.sent)
        assertEquals(1, history.size)
        assertFalse(connection.request(key, Action.PAUSE))
        source.emit(first.copy(clock = paused.copy(transport = Transport.PLAYING)))
        assertEquals(key, selection)
        assertEquals(Transport.PLAYING, history.last()?.sample?.clock?.transport)
        assertFalse(connection.request(key, Action.PLAY))
        assertTrue(connection.request(key, Action.PAUSE))
        assertEquals(2, source.sent.size)
    }

    @Test fun abaAndAdjacentDuplicateRejectOldResults() {
        val a = selection
        source.emit(first.copy(media = media.copy(id = "B")))
        source.emit(first)
        assertEquals(a.occurrence + 2, selection.occurrence)
        assertFalse(connection.request(a, Action.NEXT))
        val again = selection
        source.emit(first.copy(queueItemId = 2))
        assertEquals(again.occurrence + 1, selection.occurrence)
        assertFalse(connection.request(again, Action.SEEK, 200))
        assertTrue(source.sent.isEmpty())
    }

    @Test fun seeksReplaysAndMetadataEditsDoNotInventNewSelections() {
        val key = selection
        assertTrue(connection.request(key, Action.SEEK, 9_000))
        assertEquals(100L, history.last()?.sample?.clock?.positionMs)
        source.emit(first.copy(clock = paused.copy(positionMs = 9_000)))
        source.emit(first.copy(clock = paused.copy(positionMs = 0)))
        source.emit(first.copy(media = media.copy(title = "better metadata")))
        assertEquals(key, selection)
        assertEquals(listOf(Action.SEEK to 9_000L), source.sent)
    }

    @Test fun dragRereadsHostBeforeSendingEvenWithoutCallback() {
        val key = selection
        source.current = first.copy(media = media.copy(id = "B"))
        assertFalse(connection.request(key, Action.SEEK, 3_000))
        assertTrue(source.sent.isEmpty())
        assertEquals("B", selection.mediaId)
        source.current = source.current.copy(advertised = emptySet())
        assertFalse(connection.request(selection, Action.NEXT))
    }

    @Test fun lostOrReplacedSessionIgnoresLateCallbacksAndNeverReplaysRequests() {
        val old = selection
        assertTrue(connection.request(old, Action.NEXT))
        source.destroyed()
        assertNull(connection.snapshot)
        val fresh = FakePort(first)
        connection.attach(fresh)
        val key = selection
        assertNotEquals(old, key)
        source.emit(first.copy(media = media.copy(id = "B")))
        source.destroyed()
        assertEquals(key, selection)
        assertFalse(connection.request(old, Action.NEXT))
        assertTrue(fresh.sent.isEmpty())
        connection.detach()
        connection.detach()
        assertEquals(1, source.released)
        assertEquals(1, fresh.released)
    }

    @Test fun repeatedForegroundSessionsKeepExactlyOneSubscription() {
        connection.detach()
        repeat(30) {
            connection.attach(source)
            assertEquals(1, source.registered - source.released)
            connection.detach()
            assertEquals(source.registered, source.released)
            assertNull(connection.snapshot)
        }
    }

    @Test fun unknownDurationOrPositionBlocksSeekButNotPlay() {
        for (sample in listOf(first.copy(media = media.copy(durationMs = null)),
            first.copy(media = media.copy(durationMs = 0)), first.copy(clock = paused.copy(positionMs = null)))) {
            source.emit(sample)
            assertFalse(connection.request(selection, Action.SEEK, 0))
            assertTrue(connection.request(selection, Action.PLAY))
        }
        source.emit(first)
        for (target in listOf(null, -1L, 10_001L)) assertFalse(connection.request(selection, Action.SEEK, target))
        assertFalse(connection.request(selection, Action.NEXT, 5))
        assertTrue(connection.request(selection, Action.SEEK, 10_000))
    }

    @Test fun noMediaOrNoIdentityIsReadOnly() {
        source.emit(first.copy(media = null))
        assertTrue(connection.snapshot!!.commands.isEmpty())
        source.emit(first.copy(media = media.copy(id = null), queueItemId = null))
        assertFalse(connection.request(selection, Action.PLAY))
        source.emit(first.copy(media = media.copy(id = null)))
        assertTrue(connection.request(selection, Action.PLAY))
    }

    @Test fun portFailuresFailClosedWithoutRetryingCommands() {
        source.failSend = true
        assertFalse(connection.request(selection, Action.NEXT))
        assertNull(connection.snapshot)
        assertEquals(1, source.released)
        connection.attach(FakePort(first).apply { failRead = true })
        assertNull(connection.snapshot)
        assertEquals(1, source.sent.size)
    }

    @Test fun mapsOnlyExplicitlyAdvertisedAndroidActions() {
        assertEquals(emptySet<Action>(), decodeActions(PlaybackState.ACTION_PLAY_PAUSE))
        val flags = PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SEEK_TO
        assertEquals(setOf(Action.PAUSE, Action.NEXT, Action.SEEK), decodeActions(flags))
    }

    private class FakePort(var current: Sample) : PlaybackPort {
        var failRead = false
        var failSend = false
        var registered = 0
        var released = 0
        val sent = mutableListOf<Pair<Action, Long?>>()
        lateinit var destroyed: () -> Unit
        lateinit var changed: (Boolean) -> Unit
        override fun read(previousForStateUpdate: Sample?): Sample {
            check(!failRead)
            return current
        }
        override fun listen(onChange: (stateOnly: Boolean) -> Unit, onDestroyed: () -> Unit) {
            registered++
            destroyed = onDestroyed
            changed = onChange
        }
        override fun release() { released++ }
        override fun send(action: Action, targetMs: Long?) {
            sent += action to targetMs
            check(!failSend)
        }
        fun emit(value: Sample) {
            current = value
            changed(false)
        }
    }
}
