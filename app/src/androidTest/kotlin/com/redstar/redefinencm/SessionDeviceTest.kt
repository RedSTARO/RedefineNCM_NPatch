package com.redstar.redefinencm

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.AndroidPlaybackPort
import com.redstar.redefinencm.playback.PlaybackConnection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Real framework callbacks, synthetic metadata only. Never activate the session or request audio focus. */
class SessionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val events = LinkedBlockingQueue<Pair<Action, Long?>>()
    private val updates = LinkedBlockingQueue<TrackSnapshot>()
    private val connection = PlaybackConnection { if (it != null) updates.offer(it) }

    @Test fun controlsAndLyricsRoundTripWithoutNetworkOrAudio() {
        val session = MediaSession(instrumentation.targetContext, "RedefineNCM test")
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        fun state(value: Int, position: Long) = session.setPlaybackState(PlaybackState.Builder()
            .setActions(actions).setState(value, position, 1f).build())
        fun song(id: String) = session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Fixture $id")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 60_000)
            .putString("lyrics", "[00:01.00]First\n[00:04.00]Second\n[00:07.00]Third").build())
        fun next(matches: (TrackSnapshot) -> Boolean): TrackSnapshot {
            // The controller can extrapolate a new position on the validation read before
            // delivery of the command. That is not an acknowledgement from the callback.
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (true) {
                val value = checkNotNull(updates.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                    "No matching controller update"
                }
                if (matches(value)) return value
            }
        }
        fun send(track: TrackSnapshot, action: Action, target: Long? = null): TrackSnapshot {
            instrumentation.runOnMainSync { assertTrue(connection.request(track.selection, action, target)) }
            assertEquals(action to target, events.poll(5, TimeUnit.SECONDS))
            return next { value ->
                when (action) {
                    Action.PLAY -> value.sample.clock.transport == Transport.PLAYING
                    Action.PAUSE -> value.sample.clock.transport == Transport.PAUSED
                    Action.SEEK -> value.sample.clock.positionMs == target
                    Action.PREVIOUS, Action.NEXT -> value.selection != track.selection
                }
            }
        }
        try {
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { events.add(Action.PLAY to null); state(PlaybackState.STATE_PLAYING, 1_000) }
                override fun onPause() { events.add(Action.PAUSE to null); state(PlaybackState.STATE_PAUSED, 2_000) }
                override fun onSeekTo(pos: Long) { events.add(Action.SEEK to pos); state(PlaybackState.STATE_PAUSED, pos) }
                override fun onSkipToNext() { events.add(Action.NEXT to null); song("B") }
                override fun onSkipToPrevious() { events.add(Action.PREVIOUS to null); song("A") }
            }, Handler(Looper.getMainLooper()))
            song("A")
            state(PlaybackState.STATE_PAUSED, 0)
            instrumentation.runOnMainSync { connection.attach(AndroidPlaybackPort(session.controller)) }
            val first = next { it.selection.mediaId == "A" }
            val playing = send(first, Action.PLAY)
            assertEquals(Transport.PLAYING, playing.sample.clock.transport)
            val paused = send(playing, Action.PAUSE)
            assertEquals(Transport.PAUSED, paused.sample.clock.transport)
            val lyrics = runBlocking {
                LyricsRepository { _, _ -> error("Unexpected network request") }.load(null,
                    paused.sample.media?.embeddedLyrics, false, false, true, false) as LyricsState.Timed
            }
            val line = lyrics.document.groups[1].mainLine
            assertEquals("Second", line.mainText)
            val sought = send(paused, Action.SEEK, line.sourceStartTimeMs)
            assertEquals(4_000L, sought.sample.clock.positionMs)
            val other = send(sought, Action.NEXT)
            assertEquals("B", other.selection.mediaId)
            val again = send(other, Action.PREVIOUS)
            assertEquals("A", again.selection.mediaId)
            assertNotEquals(first.selection, again.selection)
            instrumentation.runOnMainSync {
                assertFalse(connection.request(first.selection, Action.SEEK, 7_000))
                repeat(30) {
                    connection.detach()
                    assertNull(connection.snapshot)
                    connection.attach(AndroidPlaybackPort(session.controller))
                    assertEquals("A", connection.snapshot?.selection?.mediaId)
                }
            }
            assertTrue(events.isEmpty())
        } finally {
            instrumentation.runOnMainSync { connection.detach() }
            session.release()
        }
    }
}
