package com.redstar.redefinencm

import android.app.Activity
import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.material3.Text
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModuleLayerTest {
    @Test fun viewOwnersAndComposeArePrivateAndReleasedAcrossForegroundCycles() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val parent = activity.window.decorView as FrameLayout
        val initial = parent.childCount
        val hostOwner = parent.findViewTreeLifecycleOwner()
        repeat(30) {
            val layer = ModuleLayer(activity, activity.resources) { throw it }
            layer.render { Text("测试") }
            layer.dock(parent, -1, 64, 23)
            assertSame(layer, layer.view.findViewTreeLifecycleOwner())
            assertSame(layer, layer.view.findViewTreeSavedStateRegistryOwner())
            assertSame(hostOwner, parent.findViewTreeLifecycleOwner())
            assertTrue(layer.view.hasComposition)
            assertEquals(initial + 1, parent.childCount)
            layer.close()
            layer.close()
            assertEquals(Lifecycle.State.DESTROYED, layer.lifecycle.currentState)
            assertFalse(layer.view.hasComposition)
            assertEquals(initial, parent.childCount)
        }
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    @Test fun dialogBackBelongsToThePlayerNotToTheCoveredActivity() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        var backs = 0
        val window = PlayerWindow(activity, activity.resources, { throw it }) { backs++ }
        window.open { Text("播放页") }
        window.bars(false)
        window.cancel()
        assertEquals(1, backs)
        assertTrue(window.isShowing)
        assertFalse(activity.isFinishing)
        window.close()
        assertFalse(window.isShowing)
        controller.pause().stop().destroy()
    }

    @Test fun allFeaturesCanBeRestoredFromNativeSettings() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val off = Options(false, false, false, false, false, false, false, false, false)
        off.save(activity)
        assertEquals(off, Options.load(activity))
        assertEquals(SurfaceKind.SETTINGS, surfaceFor("$HOST_CODE.music.biz.setting.activity.SettingActivity", SUPPORTED_BUILD))
        assertEquals(SurfaceKind.PLAYER, surfaceFor("$HOST_CODE.activity.PlayerLandscapeActivity", SUPPORTED_BUILD))
        assertNull(surfaceFor("$HOST_CODE.activity.PlayerChildActivity", SUPPORTED_BUILD))
        assertNull(surfaceFor("$HOST_CODE.activity.MainActivity", SUPPORTED_BUILD - 1))
        Options().save(activity)
        assertEquals(Options(), Options.load(activity))
        controller.pause().stop().destroy()
    }
}
