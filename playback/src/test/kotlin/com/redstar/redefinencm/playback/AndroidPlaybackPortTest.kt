package com.redstar.redefinencm.playback

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class AndroidPlaybackPortTest {
    @Test fun usesPositiveIdsOnlyForTheKnownContractAndIgnoresVendorPaths() {
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "2643172813")
            .putString("android.media.metadata.LYRIC", "/storage/lyrics/a.lrc")
        assertNull(builder.build().toMedia()?.songId)
        assertEquals(2643172813L, builder.build().toMedia()?.candidateSongId)
        assertEquals(2643172813L, builder.build().toMedia(true)?.songId)
        assertNull(builder.build().toMedia(true)?.embeddedLyrics)
        builder.putString(MediaMetadata.METADATA_KEY_MEDIA_URI, "orpheus://song/1212")
        assertNull(builder.build().toMedia(true)?.songId)
        assertNull(builder.build().toMedia()?.candidateSongId)
        assertNull(builder.build().toMedia()?.songId)
        builder.putString(MediaMetadata.METADATA_KEY_MEDIA_URI, "file:///Music/song.mp3")
        assertNull(builder.build().toMedia(true)?.songId)
    }

    @Test fun metadataWithoutIdCanControlButNeverEnablesRemoteLookups() {
        val builder = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "A")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "B").putLong(MediaMetadata.METADATA_KEY_DURATION, 12_000)
        val first = checkNotNull(builder.build().toMedia(true))
        assertNotNull(first.id)
        assertNull(first.songId)
        builder.putString(MediaMetadata.METADATA_KEY_ARTIST, "C")
        assertNotEquals(first.id, builder.build().toMedia(true)?.id)
    }

    @Test fun metadataObserverExcludesSessionArtworkClockAndCommands() {
        val session = MediaSession(RuntimeEnvironment.getApplication(), "observer")
        try {
            val controller = session.controller
            shadowOf(controller).setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "123")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,
                    android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888))
                .putString(MediaMetadata.METADATA_KEY_ART_URI, "content://media/example").build())
            shadowOf(controller).setPlaybackState(PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 15_000, 1f).setActions(PlaybackState.ACTION_PAUSE).build())
            val port = AndroidPlaybackPort(controller, metadataOnly = true)
            val sample = port.read()
            assertEquals("123", sample.media?.id)
            assertNull(sample.media?.artwork)
            assertNull(sample.media?.artworkUri)
            assertNull(sample.clock.positionMs)
            assertTrue(sample.advertised.isEmpty())
            assertThrows(IllegalStateException::class.java) { port.send(Action.PAUSE, null) }
            shadowOf(controller).setPlaybackState(PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 42_539, 1f).setActions(PlaybackState.ACTION_PLAY).build())
            val paused = port.read()
            assertEquals(42_539L, paused.clock.positionMs)
            assertNull(paused.clock.sampledAtMs)
            assertTrue(paused.advertised.isEmpty())
            assertThrows(IllegalStateException::class.java) { port.send(Action.PLAY, null) }
        } finally { session.release() }
    }

    @Test fun ticksShareMetadataButQueueChangesAndRequestsReadThrough() {
        val session = MediaSession(RuntimeEnvironment.getApplication(), "updates")
        val controller = session.controller
        val host = shadowOf(controller)
        val connection = PlaybackConnection { }
        fun song(id: String) = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,
                android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)).build()
        fun state(queue: Long, ms: Long) = PlaybackState.Builder().setActiveQueueItemId(queue)
            .setState(PlaybackState.STATE_PAUSED, ms, 1f).setActions(PlaybackState.ACTION_PLAY).build()
        fun publish(next: PlaybackState) {
            host.setPlaybackState(next)
            host.executeOnPlaybackStateChanged(next)
            shadowOf(Looper.getMainLooper()).idle()
        }
        try {
            host.setMetadata(song("A"))
            host.setPlaybackState(state(1, 100))
            connection.attach(AndroidPlaybackPort(controller))
            val first = checkNotNull(connection.snapshot)
            host.setMetadata(song("A"))
            publish(state(1, 200))
            assertSame(first.sample.media, connection.snapshot?.sample?.media)
            assertEquals(200L, connection.snapshot?.sample?.clock?.positionMs)
            host.setMetadata(song("B"))
            assertFalse(connection.request(first.selection, Action.PLAY))
            assertEquals("B", connection.snapshot?.selection?.mediaId)
            host.setMetadata(song("C"))
            publish(state(2, 300))
            assertEquals("C", connection.snapshot?.selection?.mediaId)
            val last = song("D")
            host.setMetadata(last)
            host.executeOnMetadataChanged(last)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("D", connection.snapshot?.selection?.mediaId)
        } finally {
            connection.detach()
            session.release()
        }
    }

    @Test fun observesPlatformMetadataPlaybackAndSessionDestruction() {
        val session = MediaSession(RuntimeEnvironment.getApplication(), "test")
        val controller = session.controller
        val host = shadowOf(controller)
        val connection = PlaybackConnection { }
        try {
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "opaque:1")
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, "test-title")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "test-artist")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 70_000)
                .build()
            val playing = PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 4_000, 1.5f, 3_000)
                .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO)
                .build()
            host.setMetadata(metadata)
            host.setPlaybackState(playing)
            connection.attach(AndroidPlaybackPort(controller))
            assertEquals(1, host.callbacks.size)
            val snapshot = checkNotNull(connection.snapshot)
            assertEquals(Media("opaque:1", "test-title", "test-artist", 70_000), snapshot.sample.media)
            assertNull(snapshot.sample.queueItemId)
            assertEquals(setOf(Action.PAUSE, Action.SEEK), snapshot.commands)
            assertEquals(5_500L, snapshot.sample.clock.positionAt(4_000, 70_000, true))

            val paused = PlaybackState.Builder(playing)
                .setState(PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f, 4_000)
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_SEEK_TO).build()
            host.setPlaybackState(paused)
            host.executeOnPlaybackStateChanged(paused)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(snapshot.selection, connection.snapshot?.selection)
            assertEquals(setOf(Action.PLAY), connection.snapshot?.commands)
            assertNull(connection.snapshot?.sample?.clock?.positionMs)

            host.executeOnSessionDestroyed()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(connection.snapshot)
            assertTrue(host.callbacks.isEmpty())
        } finally {
            connection.detach()
            session.release()
        }
    }
}
