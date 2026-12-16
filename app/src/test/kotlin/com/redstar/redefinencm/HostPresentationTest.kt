package com.redstar.redefinencm

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ViewFlipper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostPresentationTest {
    class Song(val filterMusicId: Long = 52, val duration: Int = 230_015) {
        val musicName = "Track"
        val singerName = "Singer"
        val albumCoverUrl = "album-$filterMusicId"
        val localAlbumCoverUrl = ""
    }

    object Service {
        var song: Song? = null
        @JvmStatic fun getPlayingMusicInfo() = song
        @JvmStatic fun getPlayingMusicInfoFilterId() = song?.filterMusicId ?: 0L
    }

    fun interface Tick { fun a(position: Int, duration: Int, playing: Boolean) }
    class Timer {
        val listeners = arrayListOf<Tick>()
        fun c(tick: Tick) { listeners.add(tick) }
        fun b(tick: Tick) { listeners.remove(tick) }
        fun fire(ms: Int) = listeners.forEach { it.a(ms, 230_015, true) }
    }

    object Client {
        var song: Song? = null
        var currentTime = 0
        var isPlaying = false
        var timer = Timer()
        @JvmStatic fun q7() = this
        fun h6() = song
        fun w() = timer
    }

    class Hierarchy(var actualImageDrawable: Drawable? = null)
    class Disc(activity: Activity) : ImageView(activity) { val hierarchy = Hierarchy() }
    class Player : Activity() {
        val disc by lazy { Disc(this) }
        val flipper by lazy { ViewFlipper(this).apply { addView(FrameLayout(context).apply { addView(disc) }) } }
        var reads = 0
        fun D4(): ViewFlipper { reads++; return flipper }
    }

    private lateinit var player: Player
    private lateinit var reader: HostPresentation

    @Before fun setup() {
        Service.song = Song()
        Client.song = Song()
        Client.timer = Timer()
        Client.currentTime = 32_107
        Client.isPlaying = true
        player = Robolectric.buildActivity(Player::class.java).setup().get()
        reader = HostPresentation(player, Service::class.java, Client::class.java)
    }

    @Test fun readsExactHostMillisecondsWithoutProjectingTimeOrTouchingArtworkOnTicks() {
        assertEquals(HostPresentation.Sample(52, 32_107, 230_015, true, null, "Track", "Singer"), reader.read())
        Client.currentTime = 15_002
        repeat(3) { assertEquals(15_002L, reader.positionMs(52)) }
        assertEquals(1, player.reads)
        Client.isPlaying = false
        assertEquals(false, reader.read()?.playing)
        Client.currentTime = -1
        assertNull(reader.positionMs(52))
        Client.currentTime = 240_000
        assertNull(reader.read()?.positionMs)
    }

    @Test fun staleUiCannotSupplyPositionOrPlayStateAndServiceIsMandatory() {
        Service.song = Song(71)
        assertNull(reader.positionMs(52))
        assertNull(reader.positionMs(71))
        val sample = checkNotNull(reader.read())
        assertEquals(71L, sample.songId)
        assertNull(sample.playing)
        assertNull(sample.positionMs)
        Service.song = null
        assertNull(reader.read())
        assertNull(HostPresentation(player, null, null).read())
        assertNull(HostPresentation(player, null, null).observePosition { _, _ -> fail() })
    }

    @Test fun acceptsOnlyCompletedMatchingCoverNeverRecyclesTheHostsImage() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        player.disc.hierarchy.actualImageDrawable = BitmapDrawable(player.resources, bitmap)
        assertNull(reader.read()?.artwork)
        player.disc.tag = "album-52"
        assertSame(bitmap, reader.read()?.artwork)
        Service.song = Song(79)
        Client.song = Service.song
        assertNull(reader.read()?.artwork)
        assertFalse(bitmap.isRecycled)
        player.disc.tag = "album-79"
        bitmap.recycle()
        assertNull(reader.read()?.artwork)
    }

    @Test fun observesWithoutChangingOtherListenersAndRejectsLateEvents() {
        val timer = Client.timer
        val other = Tick { _, _, _ -> }
        timer.c(other)
        val events = mutableListOf<Pair<Long, Long>>()
        val connection = checkNotNull(reader.observePosition { song, ms ->
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            events += song to ms
        })
        timer.fire(10_513)
        timer.fire(-1)
        timer.fire(300_000)
        shadowOf(Looper.getMainLooper()).idle()
        timer.fire(11_512)
        Service.song = Song(70)
        shadowOf(Looper.getMainLooper()).idle()
        Client.song = Service.song
        timer.fire(133)
        connection.close()
        connection.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(52L to 10_513L), events)
        assertSame(other, timer.listeners.single())
    }
}
