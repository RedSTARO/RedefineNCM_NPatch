package com.redstar.redefinencm

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostLyricsTest {
    class MusicInfo(val filterMusicId: Long)
    enum class LyricState { Lyric_Showing, Lyric_Loading, Lyric_Reset }

    class RawData(
        var musicId: Long = 52L,
        var lrc: String? = "[00:07.00]line",
        var yrc: String? = "[7000,800](7000,800,0)line",
        var lrcTranslateLyric: String? = "[00:07.00]lrc translation",
        var yrcTranslateLyric: String? = "[00:07.00]yrc translation",
        var lrcRomeLyric: String? = "[00:07.00]lrc roman",
        var yrcRomeLyric: String? = "[00:07.00]yrc roman",
    )

    class LyricInfo(var rawData: RawData?, var musicId: Long = 52L, var isUnScrolling: Boolean = false)

    open class CommonLyric(@JvmField protected val mLyricInfo: LyricInfo, var musicId: Long = mLyricInfo.musicId) {
        private var offsetTime: Long = 0L
        var userLyricOffsetTime: Long = 0L
        fun offset(value: Long) { offsetTime = value }
    }

    class PlayerLyric(info: LyricInfo) : CommonLyric(info)

    open class LyricView(activity: Activity) : View(activity) {
        var lyric: CommonLyric? = null
        var lyricInfo: LyricInfo? = null
        var lrcState = LyricState.Lyric_Showing
    }

    class PlayerLyricView(activity: Activity) : LyricView(activity)

    class Player : Activity() {
        @Suppress("unused") // Read through the same exact field signature as the host.
        private var C2: LyricView? = null
        var currentMusic: MusicInfo? = MusicInfo(52L)
        fun setView(view: LyricView?) { C2 = view }
    }

    private val owner = Robolectric.buildActivity(Player::class.java).setup()
    private val activity = owner.get()
    private val root = FrameLayout(activity)
    private val data = RawData()
    private val info = LyricInfo(data)
    private val bound = PlayerLyric(info)
    private val view = PlayerLyricView(activity).apply {
        lyric = bound
        lyricInfo = info
    }
    private val types = HostLyrics.Types(Player::class.java, LyricView::class.java, MusicInfo::class.java,
        LyricInfo::class.java, LyricState::class.java, RawData::class.java, CommonLyric::class.java,
        PlayerLyricView::class.java, PlayerLyric::class.java)
    private val reader = HostLyrics(activity, types)

    init {
        activity.setContentView(root)
        root.addView(view)
        activity.setView(view)
    }

    @After fun close() {
        owner.pause().stop().destroy()
    }

    @Test fun readsAlreadyBoundYrcAndSidecarsEvenWhenTheOriginalRootIsHidden() {
        root.visibility = View.INVISIBLE // PlayerSlot leaves the original tree attached.
        assertTrue(view.isAttachedToWindow)
        data.lrc = null // A loaded YRC-only track is still a source.
        val value = reader.read(52L)
        assertEquals(HostLyricPayload("", data.yrc!!, data.lrcTranslateLyric!!, data.yrcTranslateLyric!!,
            data.lrcRomeLyric!!, data.yrcRomeLyric!!), value)
        data.yrc = "[3000,100](3000,100,0)updated"
        assertEquals("[7000,800](7000,800,0)line", value?.yrc)
        assertEquals(data.yrc, reader.read(52L)?.yrc)
    }

    @Test fun rejectsMissingOrStalePageAndModelIdentities() {
        assertNull(reader.read(0L))
        assertNull(reader.read(53L))
        activity.currentMusic = null
        assertNull(reader.read(52L))
        activity.currentMusic = MusicInfo(53L)
        assertNull(reader.read(52L))
        activity.currentMusic = MusicInfo(52L)
        bound.musicId = 53L
        assertNull(reader.read(52L))
        bound.musicId = 52L
        info.musicId = 53L
        assertNull(reader.read(52L))
        info.musicId = 52L
        data.musicId = 53L
        assertNull(reader.read(52L))
        data.musicId = 52L
        view.lyricInfo = LyricInfo(data) // A new load for the same ID has not bound yet.
        assertNull(reader.read(52L))
        view.lyricInfo = info
        assertNotNull(reader.read(52L))
    }

    @Test fun onlyUsesTheCurrentAttachedViewAndIgnoresUnreadyOrUnsupportedHostState() {
        assertNotNull(reader.read(52L))
        assertNull(HostLyrics(activity).read(52L)) // Not the exact production class.
        assertNull(HostLyrics(activity, types.copy(raw = String::class.java)).read(52L)) // Wrong signature.
        for (state in listOf(LyricState.Lyric_Loading, LyricState.Lyric_Reset)) {
            view.lrcState = state
            assertNull(reader.read(52L))
        }
        view.lrcState = LyricState.Lyric_Showing
        view.lyric = null
        assertNull(reader.read(52L))
        view.lyric = bound
        info.isUnScrolling = true
        assertNull(reader.read(52L))
        info.isUnScrolling = false
        activity.setView(null)
        assertNull(reader.read(52L))
        activity.setView(view)
        root.removeView(view)
        assertNull(reader.read(52L))
        root.addView(view)
        assertNotNull(reader.read(52L))
        activity.finish()
        assertNull(reader.read(52L))
    }

    @Test fun rejectsNonzeroEffectiveOffsetAndMissingOrOversizePayloads() {
        bound.offset(150L)
        assertNull(reader.read(52L))
        bound.userLyricOffsetTime = -150L
        assertNotNull(reader.read(52L))
        bound.offset(0L)
        assertNull(reader.read(52L))
        bound.userLyricOffsetTime = 0L
        info.rawData = null
        assertNull(reader.read(52L))
        info.rawData = data
        data.yrc = null
        assertNotNull(reader.read(52L)) // Ordinary line-timed LRC.
        data.lrc = "   "
        assertNull(reader.read(52L)) // Supplements alone are not a primary lyric.
        data.lrc = "[00:07.00]line"
        data.yrcRomeLyric = "a".repeat(512 * 1024)
        assertNull(reader.read(52L)) // Total size, including optional strings, is bounded.
    }

    @Test fun failsClosedOffTheMainThread() {
        val read = FutureTask { reader.read(52L) }
        Thread(read).start()
        assertNull(read.get(5L, TimeUnit.SECONDS))
    }
}
