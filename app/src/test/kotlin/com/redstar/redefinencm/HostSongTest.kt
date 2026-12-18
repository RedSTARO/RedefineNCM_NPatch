package com.redstar.redefinencm

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.AndroidPlaybackPort
import com.redstar.redefinencm.playback.ClockAnchor
import com.redstar.redefinencm.playback.PlaybackConnection
import com.redstar.redefinencm.playback.Sample
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostSongTest {
    private val owner = Robolectric.buildActivity(HostPlayerButtonsTest.Player::class.java).setup()
    private val activity = owner.get()
    private val decor = activity.window.decorView
    private val root = RelativeLayout(activity).apply { id = 0x7f0929e9 }
    private val player = RelativeLayout(activity).apply { id = 0x7f092a36 }
    private val controls = LinearLayout(activity).apply { id = 0x7f0929fb; orientation = LinearLayout.VERTICAL }
    private val info = FrameLayout(activity).apply { id = 0x7f0923c9 }
    private val authors = LinearLayout(activity).apply { id = 0x7f090421 }
    private val seek = FrameLayout(activity).apply { id = 0x7f0929b5 }
    private val title = TextView(activity).apply { id = 0x7f093484; text = " 12345 " }
    private val artist = TextView(activity).apply { id = 0x7f09041c; text = "演唱者" }
    private val current = TextView(activity).apply { id = 0x7f090dcf; text = "01:03" }
    private val total = TextView(activity).apply { id = 0x7f094bf8; text = "04:26" }
    private val podcast = FrameLayout(activity).apply { id = 0x7f092ad5; visibility = View.GONE }
    private fun reader() = HostSong(decor, root.javaClass.name, title.javaClass.name, current.javaClass.name)
    private val song = reader()

    init {
        activity.setContentView(root)
        root.addView(player)
        root.addView(podcast)
        player.addView(controls)
        controls.addView(info, -1, 168)
        controls.addView(seek, -1, 79)
        info.addView(title, 339, 60)
        info.addView(authors, FrameLayout.LayoutParams(337, 89).apply { topMargin = 79 })
        authors.addView(artist, 148, 49)
        seek.addView(current, 66, 29)
        seek.addView(total, FrameLayout.LayoutParams(66, 29).apply { leftMargin = 940 })
        decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, 1080, 2400)
    }

    @Test fun snapshotIsLocalDoesNotAdvanceAndCannotAdvertiseOrSendCommands() {
        var clicked = false
        controls.setOnClickListener { clicked = true }
        val first = checkNotNull(song.read())
        val sample = first.sample
        val media = checkNotNull(sample.media)
        assertEquals("12345", media.title)
        assertEquals("演唱者", media.artist)
        assertEquals(266_000L, media.durationMs)
        assertEquals(63_000L, sample.clock.positionAt(1_000_000L, media.durationMs, true))
        assertEquals(Transport.UNKNOWN, sample.clock.transport)
        assertNull(media.id)
        assertNull(media.songId)
        assertNull(media.artworkUri)
        assertNull(media.embeddedLyrics)
        assertNull(sample.queueItemId)
        assertNull(first.selection.mediaId)
        assertTrue(first.selection.session < 0)
        assertTrue(sample.advertised.isEmpty())
        assertTrue(first.commands.isEmpty())
        for (action in Action.entries) assertFalse(first.accepts(action, if (action == Action.SEEK) 0L else null))
        assertFalse(clicked)
        assertTrue(controls.hasOnClickListeners())
        assertSame(first, song.read())
        assertNotEquals(first.selection.session, checkNotNull(reader().read()).selection.session)
    }

    @Test fun progressKeepsSelectionButSongChangesAndReentryDoNotReuseIt() {
        val start = checkNotNull(song.read())
        root.visibility = View.INVISIBLE // replaced by PlayerSlot
        current.text = "01:04"
        val tick = checkNotNull(song.read())
        assertEquals(start.selection, tick.selection)
        assertEquals(64_000L, tick.sample.clock.positionMs)
        title.text = "下一首"
        val next = checkNotNull(song.read())
        assertEquals(start.selection.occurrence + 1, next.selection.occurrence)
        artist.text = "另一位演唱者"
        val other = checkNotNull(song.read())
        assertEquals(next.selection.occurrence + 1, other.selection.occurrence)
        title.text = " "
        assertNull(song.read())
        title.text = "下一首"
        assertTrue(checkNotNull(song.read()).selection.occurrence > other.selection.occurrence)
    }

    @Test fun invalidTimesNeverYieldInventedDurationOrPosition() {
        total.text = "00:00"
        current.text = "--:--"
        val missing = checkNotNull(song.read()).sample
        assertNull(missing.media?.durationMs)
        assertNull(missing.clock.positionMs)
        total.text = "01:01"
        for (value in listOf("01:02", "00:60", "-0:01", "1:2", "123456:10")) {
            current.text = value
            assertNull(checkNotNull(song.read()).sample.clock.positionMs)
        }
    }

    @Test fun sameIdsOnPodcastOrWrongBranchNeverSupplyMetadata() {
        assertNull(HostSong(decor).read()) // wrong host classes
        assertNotNull(song.read())
        podcast.visibility = View.VISIBLE
        assertNull(song.read())
        podcast.visibility = View.GONE
        controls.visibility = View.INVISIBLE
        assertNull(song.read())
        controls.visibility = View.VISIBLE
        authors.removeView(artist)
        info.addView(artist)
        assertNull(song.read())
    }

    @Test fun invisibleOrAmbiguousControlGroupsDoNotSupplyLabels() {
        assertNotNull(song.read())
        info.alpha = 0f
        assertNull(song.read())
        info.alpha = 1f
        assertNotNull(song.read())
        val duplicate = FrameLayout(activity).apply { id = info.id }
        controls.addView(duplicate)
        duplicate.layout(0, 0, 339, 168)
        assertNull(song.read())
        controls.removeView(duplicate)
        assertNotNull(song.read())
    }

    @Test fun ambiguousOrDetachedPageDoesNotRetainLastTrack() {
        assertNotNull(song.read())
        val duplicate = TextView(activity).apply { id = title.id; text = "其他" }
        info.addView(duplicate)
        duplicate.layout(0, 0, 50, 25)
        assertNull(song.read())
        info.removeView(duplicate)
        assertNotNull(song.read())
        (root.parent as ViewGroup).removeView(root)
        assertNull(song.read())
    }

    private fun surface(route: Route, verify: suspend (Selection) -> Boolean = { false }) =
        HostSurface(activity, SurfaceKind.PLAYER, activity.resources,
        route, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        LyricsRepository { _, _ -> error("No remote requests for a page without an ID") },
        { throw it },
        songPage = song, verifySelection = verify)

    @Test @Config(qualifiers = "zh-rCN-w375dp-h812dp-port-mdpi")
    fun stoppedControllerVerifiesItsOwnGenerationAndTheLocalOccurrenceBeforeOpeningQueue() {
        owner.windowFocusChanged(true)
        Options(player = true, motion = false).save(activity)
        val controller = Selection(4, 7, null)
        val stopped = TrackSnapshot(controller, Sample(null, null, ClockAnchor(null, null, 0f, Transport.STOPPED), emptySet()))
        val checked = mutableListOf<Selection>()
        val surface = surface(Route()) { checked += it; it == controller }
        try {
            surface.start()
            surface.update(stopped)
            surface.discovered()
            val slot = (root.parent as FrameLayout).getChildAt(0) as FrameLayout
            slot.measure(View.MeasureSpec.makeMeasureSpec(375, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(812, View.MeasureSpec.EXACTLY))
            slot.layout(0, 0, 375, 812)
            val compose = slot.getChildAt(0) as ComposeView
            val tree = (compose.getChildAt(0) as RootForTest).semanticsOwner.rootSemanticsNode
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val queue = nodes(tree).single {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("播放队列") == true
            }
            assertFalse(SemanticsProperties.Disabled in queue.config)
            val open = checkNotNull(queue.config[SemanticsActions.OnClick].action)
            open()
            assertEquals(listOf(controller), checked)
            assertEquals(listOf("queue"), activity.calls)
            title.text = "下一首"
            open() // the text changed before a layout callback, even though the token did not
            assertEquals(listOf(controller, controller), checked)
            surface.update(null)
            open()
            assertEquals(listOf("queue"), activity.calls)
        } finally { surface.close() }
    }

    @Test fun nativeMiniEntryWithoutTokenWaitsForLayoutAndUpgradesInTheSameActivity() {
        owner.windowFocusChanged(true)
        val parent = root.parent as ViewGroup
        val session = MediaSession(activity, "fixture")
        Options(player = true).save(activity)
        val surface = surface(Route())
        val connection = PlaybackConnection(surface::update)
        try {
            artist.visibility = View.INVISIBLE
            surface.start()
            surface.discovered()
            assertTrue(root.isShown)
            artist.visibility = View.VISIBLE
            decor.viewTreeObserver.dispatchOnGlobalLayout()
            assertEquals(View.INVISIBLE, root.visibility)
            val slot = parent.getChildAt(0)
            assertTrue(slot.isShown)
            assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
            connection.attach(AndroidPlaybackPort(session.controller, true))
            assertNull(connection.snapshot?.sample?.media)
            surface.discovered()
            assertSame(slot, parent.getChildAt(0))
            shadowOf(session.controller).setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "测试")
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "local").build())
            // No metadata callback: an explicit refresh must pick up the change.
            connection.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(connection.snapshot?.sample?.media)
            assertSame(slot, parent.getChildAt(0))
            assertEquals(2, parent.childCount)
            connection.detach()
            surface.discovered()
            assertEquals(1, parent.childCount)
            assertTrue(root.isShown)
        } finally {
            connection.detach()
            surface.close()
            session.release()
        }
    }

    @Test fun explicitNativeAndDisabledPlayerAreNeverOverriddenByFocusOrRetry() {
        for (native in listOf(true, false)) {
            Options(player = native).save(activity)
            val surface = surface(Route().apply { this.native = native })
            try {
                surface.start()
                owner.windowFocusChanged(false)
                surface.discovered()
                owner.windowFocusChanged(true)
                decor.viewTreeObserver.dispatchOnGlobalLayout()
                assertFalse(surface.needsSession)
                assertTrue(root.isShown)
                assertEquals(1, (root.parent as ViewGroup).childCount)
            } finally { surface.close() }
        }
    }

    @Test fun backFromReadOnlyPlaybackFinishesOnlyTheCurrentPlayer() {
        Options(player = true).save(activity)
        owner.windowFocusChanged(true)
        val route = Route()
        val surface = surface(route)
        val parent = root.parent as ViewGroup
        try {
            surface.start()
            surface.discovered()
            val player = parent.getChildAt(0)
            assertNotSame(root, player)
            assertFalse(activity.isFinishing)
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                assertTrue(player.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_BACK)))
            }
            assertTrue(activity.isFinishing)
            assertFalse(route.native)
            assertFalse(surface.needsSession)
            surface.discovered()
            assertSame(player, parent.getChildAt(0))
            assertEquals(2, parent.childCount)
        } finally { surface.close() }
        assertSame(root, parent.getChildAt(0))
        assertEquals(1, parent.childCount)
    }

    @Test @Config(qualifiers = "zh-rCN-w375dp-h812dp-port-mdpi")
    fun composeOriginalActionDoesNotSuppressAnImmediateNewEntry() {
        Options(player = true, motion = false).save(activity)
        owner.windowFocusChanged(true)
        val parent = root.parent as ViewGroup
        val route = Route()
        val surface = surface(route)
        try {
            surface.start()
            surface.discovered()
            val slot = parent.getChildAt(0) as FrameLayout
            // Lay out one frame without running the host's animation clock to idle.
            slot.measure(View.MeasureSpec.makeMeasureSpec(375, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(812, View.MeasureSpec.EXACTLY))
            slot.layout(0, 0, 375, 812)
            val compose = slot.getChildAt(0) as ComposeView
            val tree = (compose.getChildAt(0) as RootForTest).semanticsOwner.rootSemanticsNode
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val visible = nodes(tree)
            fun text(label: String) = visible.single { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            }
            assertFalse(text("等待网易云连接播放控制").boundsInRoot.isEmpty)
            assertFalse(visible.any { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "播放" || it == "暂停" } == true
            })
            val click = text("本次使用原播放器").config[SemanticsActions.OnClick]
            assertTrue(click.action?.invoke() == true)
            assertTrue(route.native)
            assertTrue(root.isShown)
            assertFalse(activity.isFinishing)
            assertFalse(surface.needsSession)
            surface.discovered()
            assertEquals(1, parent.childCount)
        } finally { surface.close() }
        // The next player Activity has its own route, even within the same frame.
        val next = surface(Route())
        try {
            next.start()
            next.discovered()
            assertEquals(View.INVISIBLE, root.visibility)
            assertEquals(2, parent.childCount)
        } finally { next.close() }
    }
}
