package com.redstar.redefinencm

import android.app.Activity
import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.material3.Text
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
    @Test fun failingDestroyObserverCannotLeaveATransparentTouchTarget() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val layer = ModuleLayer(activity, activity.resources) { throw it }
        try {
            layer.render { Text("设置") }
            activity.findViewById<FrameLayout>(android.R.id.content).addView(layer.view, -1, 64)
            val failure = IllegalStateException("observer")
            layer.lifecycle.addObserver(LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) throw failure
            })
            assertSame(failure, assertThrows(IllegalStateException::class.java) { layer.close() })
            assertFalse(layer.view.isClickable)
            assertNull(layer.view.parent)
            assertFalse(layer.view.hasComposition)
            layer.close()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun viewOwnersAndComposeArePrivateAndReleasedAcrossForegroundCycles() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val parent = activity.findViewById<FrameLayout>(android.R.id.content)
        val initial = parent.childCount
        val hostOwner = parent.findViewTreeLifecycleOwner()
        repeat(30) {
            val layer = ModuleLayer(activity, activity.resources) { throw it }
            layer.render { Text("测试") }
            parent.addView(layer.view, -1, 64)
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

    @Test fun standaloneSettingsBackDoesNotFinishTheHostActivity() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        var backs = 0
        val window = SettingsWindow(activity, activity.resources, { throw it }) { backs++ }
        window.open { Text("设置") }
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
        val off = Options(false, false, false, false, false, false, false)
        off.save(activity)
        assertEquals(off, Options.load(activity))
        assertNull(surfaceFor(activity)) // An ordinary window has neither player nor settings content.
        Options().save(activity)
        assertEquals(Options(), Options.load(activity))
        controller.pause().stop().destroy()
    }
}
