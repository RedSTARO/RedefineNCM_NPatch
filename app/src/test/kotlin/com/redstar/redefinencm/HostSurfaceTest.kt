package com.redstar.redefinencm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.RelativeLayout
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.AndroidPlaybackPort
import com.redstar.redefinencm.playback.PlaybackConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w375dp-h812dp-port-mdpi")
class HostSurfaceTest {
    @Test fun disabledPlayerAndUnrelatedReactScreensLeaveNoOverlay() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup().windowFocusChanged(true)
        val activity = owner.get()
        val parent = activity.window.decorView as FrameLayout
        val before = parent.childCount
        fun checkLayers(kind: SurfaceKind, expected: Int) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val surface = HostSurface(activity, kind, activity.resources, Route(), scope,
                LyricsRepository { _, _ -> error("No external requests") },
                { throw it })
            try {
                surface.start()
                surface.update(null)
                assertEquals(before + expected, parent.childCount)
                owner.windowFocusChanged(false)
                assertEquals(before, parent.childCount)
                owner.windowFocusChanged(true)
                assertEquals(before + expected, parent.childCount)
            } finally { surface.close() }
            assertEquals(before, parent.childCount)
        }
        try {
            Options(player = false).save(activity)
            checkLayers(SurfaceKind.PLAYER, 0)
            checkLayers(SurfaceKind.SETTINGS, 0)
        } finally { owner.pause().stop().destroy() }
    }

    @Test fun observesOnlyActiveLocalSessionsAndDropsReleasedTokens() {
        val sessions = ProcessSessions()
        val session = MediaSession(RuntimeEnvironment.getApplication(), "local")
        try {
            assertTrue(sessions.activeTokens().isEmpty())
            session.isActive = true
            repeat(2) { sessions.update(session, true) }
            assertEquals(listOf(session.sessionToken), sessions.activeTokens())
            session.isActive = false
            assertTrue(sessions.activeTokens().isEmpty())
            sessions.update(session, false)
            session.isActive = true
            sessions.update(session, true)
            sessions.update(session, false)
            assertTrue(sessions.activeTokens().isEmpty())
        } finally { session.release() }
    }

    @Test fun delayedWindowFocusMountsOnePanelAndSessionLossRestoresNativePlayer() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup().windowFocusChanged(false)
        val activity = owner.get()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        val root = RelativeLayout(activity).apply {
            id = 0x7f0929e9
            addView(RelativeLayout(activity).apply { id = 0x7f092a36 })
        }
        activity.setContentView(root)
        val content = activity.findViewById<FrameLayout>(android.R.id.content)
        val session = MediaSession(activity, "local")
        val host = shadowOf(session.controller)
        val route = Route().apply { expanded = true }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val surface = HostSurface(activity, SurfaceKind.PLAYER, activity.resources, route, scope,
            LyricsRepository { _, _ -> error("No external requests") },
            { throw it })
        val connection = PlaybackConnection(surface::update)
        try {
            Options(netease = false).save(activity)
            host.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "测试")
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "local")
                .putString("lyrics", "[00:01.00]一\n[00:04.00]二").build())
            host.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, 1500, 1f)
                .setActions(PlaybackState.ACTION_PLAY).build())
            surface.start()
            connection.attach(AndroidPlaybackPort(session.controller, true))
            assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
            assertTrue(root.isShown)
            owner.windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idle()
            val slot = content.getChildAt(0)
            assertEquals(View.INVISIBLE, root.visibility)
            assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, activity.requestedOrientation)
            connection.refresh()
            assertSame(slot, content.getChildAt(0))
            slot.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            slot.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            assertFalse(route.expanded)
            assertTrue(slot.isShown)
            host.executeOnSessionDestroyed()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(slot.parent)
            assertTrue(root.isShown)
            assertFalse(activity.isFinishing)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, activity.requestedOrientation)
            assertTrue(host.callbacks.isEmpty())
        } finally {
            connection.detach()
            surface.close()
            assertFalse(scope.isActive)
            session.release()
            owner.pause().stop().destroy()
        }
    }

    @Test fun androidParserProjectsTtmlOnWorkerWithoutHostXmlServices() = runBlocking {
        val xml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s" end="4s">
            <span begin="1s" end="2s">歌</span><span begin="2s" end="4s">词</span>
            </p></div></body></tt>"""
        val repo = LyricsRepository { _, _ -> error("No network") }
        val result = repo.load(null, xml, false, false, true, false) as LyricsState.Timed
        val line = result.document.groups.single().mainLine
        assertEquals("歌词", line.mainText.trim())
        assertEquals(1000L, line.sourceStartTimeMs)
        assertEquals(2, line.words.count { it.text.isNotBlank() })
    }
}
