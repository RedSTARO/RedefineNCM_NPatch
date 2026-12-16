package com.redstar.redefinencm

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.netease.cloudmusic.ui.GlobalFloatingContainer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerSlotTest {
    class Player : Activity() {
        var callback: OnBackInvokedCallback? = null
        private val dispatcher = object : OnBackInvokedDispatcher {
            override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
                check(this@Player.callback == null)
                this@Player.callback = callback
            }

            override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
                check(this@Player.callback === callback)
                this@Player.callback = null
            }
        }

        override fun getOnBackInvokedDispatcher(): OnBackInvokedDispatcher = dispatcher
    }

    private fun fixture(test: (Player, FrameLayout, RelativeLayout) -> Unit) {
        val controller = Robolectric.buildActivity(Player::class.java).setup().windowFocusChanged(true)
        val activity = controller.get()
        try {
            val root = RelativeLayout(activity).apply {
                id = 0x7f0929e9
                addView(RelativeLayout(activity).apply { id = 0x7f092a36 })
            }
            activity.setContentView(root, FrameLayout.LayoutParams(-1, -1).apply { leftMargin = 12 })
            test(activity, checkNotNull(activity.findViewById<FrameLayout>(android.R.id.content)), root)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun singleContentChildIsSwitchedInPlaceWithoutDetachingMetadataOrOpeningWindows() =
        fixture { activity, parent, root ->
            val dialog = ShadowDialog.getLatestDialog()
            val original = root.layoutParams
            val child = root.getChildAt(0)
            val decor = activity.window.decorView as ViewGroup
            val before = decor.childCount
            val insets = checkNotNull(activity.window.insetsController)
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val flags = insets.systemBarsAppearance and mask
            var detaches = 0
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) { detaches++ }
            })
            repeat(3) {
                val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
                assertTrue(slot.open {})
                assertTrue(slot.open { error("duplicate composition") })
                assertEquals(2, parent.childCount)
                val frame = parent.getChildAt(0) as FrameLayout
                val view = frame.getChildAt(0) as ComposeView
                assertEquals(12, (frame.layoutParams as FrameLayout.LayoutParams).leftMargin)
                assertTrue(view.hasComposition)
                assertEquals(before, decor.childCount)
                assertSame(dialog, ShadowDialog.getLatestDialog())
                assertSame(root, parent.getChildAt(1))
                assertSame(child, activity.findViewById<View>(child.id))
                assertEquals(View.INVISIBLE, root.visibility)
                assertEquals(1f, root.alpha, 0f)
                assertFalse(child.isShown)
                slot.bars(true)
                slot.bars(false)
                slot.close()
                slot.close()
                assertEquals(flags, insets.systemBarsAppearance and mask)
                assertFalse(view.hasComposition)
                assertNull(frame.parent)
                assertNull(activity.callback)
                assertEquals(1, parent.childCount)
                assertSame(root, parent.getChildAt(0))
                assertSame(original, root.layoutParams)
                assertTrue(child.isShown)
                assertEquals(0, detaches)
            }
        }

    @Test fun restoredInsetsStayInsideThePlayerAndDoNotConsumeHostInsets() = fixture { activity, parent, _ ->
        val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
        assertTrue(slot.open {})
        val frame = parent.getChildAt(0) as FrameLayout
        val delivered = mutableListOf<WindowInsets>()
        frame.getChildAt(0).setOnApplyWindowInsetsListener { _, insets ->
            delivered += insets
            WindowInsets.CONSUMED
        }
        val decor = activity.window.decorView
        val width = decor.width
        val height = decor.height
        assertTrue(width > 0 && height > 0)
        frame.layout(0, 0, width, height)
        val incoming = WindowInsets.Builder().build()
        assertSame(incoming, frame.dispatchApplyWindowInsets(incoming))
        assertTrue(delivered.isNotEmpty())
        val count = delivered.size
        assertSame(incoming, frame.dispatchApplyWindowInsets(incoming))
        assertEquals(count, delivered.size)
        assertSame(frame, parent.getChildAt(0))
        slot.close()
    }

    @Test fun backUsesActiveSlotOnlyAndCancelledOrUnrelatedKeysNeverNavigate() = fixture { activity, parent, _ ->
        var backs = 0
        val slot = PlayerSlot(activity, activity.resources, { throw it }) { backs++ }
        assertTrue(slot.open {})
        val callback = checkNotNull(activity.callback)
        val frame = parent.getChildAt(0)
        callback.onBackInvoked()
        assertEquals(1, backs)
        assertTrue(frame.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertTrue(frame.dispatchKeyEvent(KeyEvent.changeFlags(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK),
            KeyEvent.FLAG_CANCELED)))
        frame.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        frame.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, backs)
        assertTrue(frame.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertTrue(frame.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        assertEquals(2, backs)
        assertFalse(activity.isFinishing)
        slot.close()
        callback.onBackInvoked()
        assertEquals(2, backs)
        assertNull(activity.callback)
    }

    @Test fun unrecognisedAndAmbiguousPlayerTreesAreNeverHidden() = fixture { activity, parent, root ->
        val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
        root.id = View.NO_ID
        assertFalse(slot.open {})
        root.id = 0x7f0929e9
        root.getChildAt(0).id = View.NO_ID
        assertFalse(slot.open {})
        root.getChildAt(0).id = 0x7f092a36
        parent.addView(View(activity))
        assertFalse(slot.open {})
        slot.close()
        assertNull(activity.callback)
        assertTrue(root.isShown)
        assertEquals(2, parent.childCount)
        assertSame(root, parent.getChildAt(0))
    }

    @Test fun inactiveHostFloatingContainerKeepsItsPlaceAboveThePlayer() = fixture { activity, parent, root ->
        val floating = GlobalFloatingContainer(activity).apply { visibility = View.GONE }
        parent.addView(floating)
        val params = floating.layoutParams
        val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
        assertTrue(slot.open {})
        assertEquals(View.INVISIBLE, root.visibility)
        assertEquals(3, parent.childCount)
        assertSame(floating, parent.getChildAt(2))
        assertEquals(View.GONE, floating.visibility)
        floating.visibility = View.VISIBLE
        slot.close()
        assertTrue(root.isShown)
        assertSame(root, parent.getChildAt(0))
        assertSame(floating, parent.getChildAt(1))
        assertTrue(floating.isShown)
        assertSame(params, floating.layoutParams)
    }

    @Test fun activeOrUnrecognisedSiblingsPreventReplacement() = fixture { activity, parent, root ->
        val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
        val floating = GlobalFloatingContainer(activity)
        parent.addView(floating)
        assertFalse(slot.open {})
        floating.visibility = View.GONE
        parent.addView(FrameLayout(activity).apply { visibility = View.GONE })
        assertFalse(slot.open {})
        parent.removeView(floating)
        assertFalse(slot.open {})
        assertTrue(root.isShown)
        assertNull(activity.callback)
        slot.close()
    }

    @Test fun brokenCompositionTeardownStillRestoresNativeAndReleasesBack() = fixture { activity, parent, root ->
        val slot = PlayerSlot(activity, activity.resources, { throw it }, {})
        assertTrue(slot.open {})
        val frame = parent.getChildAt(0) as FrameLayout
        val view = frame.getChildAt(0) as ComposeView
        val owner = checkNotNull(view.findViewTreeLifecycleOwner())
        owner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) error("teardown failure")
        })
        assertThrows(IllegalStateException::class.java) { slot.close() }
        assertEquals(1, parent.childCount)
        assertTrue(root.isShown)
        assertNull(activity.callback)
        assertNull(frame.parent)
        assertFalse(view.hasComposition)
        slot.close()
    }
}
