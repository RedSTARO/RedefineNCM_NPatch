package com.redstar.redefinencm

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h720dp-port-mdpi")
class HostBarsTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    class ModelRow(activity: Activity) : LinearLayout(activity) {
        var position: Int? = null
        fun getTabCount() = childCount
        fun getSelectedTabPosition() = checkNotNull(position)
    }
    private val row = ModelRow(activity).apply { id = 0x7f09062a }
    private val mini = FrameLayout(activity).apply { id = 0x7f092127 }
    private val binding = HostBars(activity, row.javaClass.name, mini.javaClass.name)
    private val overlay = FrameLayout(activity).apply { id = 0x7f091fd5 }
    private var clicked = -1

    private fun install() {
        val drawer = FrameLayout(activity).apply { id = 0x7f091fcf }
        val content = FrameLayout(activity).apply { id = 0x7f091fd3 }
        val main = RelativeLayout(activity).apply { id = 0x7f091fd1 }
        drawer.addView(content)
        content.addView(main)
        main.addView(row, RelativeLayout.LayoutParams(-1, 54).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) })
        val stack = LinearLayout(activity).apply { id = 0x7f092128 }
        main.addView(stack, RelativeLayout.LayoutParams(-1, 49).apply { addRule(RelativeLayout.ABOVE, row.id) })
        stack.addView(mini, -1, 49)
        mini.addView(View(activity), -1, -1)
        main.addView(overlay, -1, -1)
        repeat(4) { i ->
            row.addView(TextView(activity).apply {
                text = "item $i"
                setOnClickListener { clicked = i }
                isSelected = i == 0
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        activity.setContentView(drawer)
        val decor = activity.window.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, 360, 680)
    }

    @Test fun usesPublicModelPositionWithoutViewSelectedState() {
        install()
        row.getChildAt(0).isSelected = false
        row.position = 2
        assertEquals("item 2", binding.scan().single { it.selected }.label)
        row.position = -1
        assertTrue(binding.scan().isEmpty())
    }

    @Test fun rebindsWhileHiddenAndRestoresAccessibility() {
        install()
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        val tabs = binding.scan()
        assertEquals(4, tabs.size)
        assertTrue(tabs.first().selected)
        assertTrue(binding.hasMini)
        val offset = binding.bottomOffsetPx(navigation = true)
        assertEquals(offset + 54, binding.bottomOffsetPx(navigation = false))
        binding.replace(false, true)
        assertEquals(offset + 54, binding.bottomOffsetPx(navigation = false))
        assertEquals(1f, row.alpha)
        assertEquals(0f, mini.alpha)
        binding.replace(true, true)
        assertEquals(offset, binding.bottomOffsetPx(navigation = true))
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, row.importantForAccessibility)
        binding.select(tabs[2].key)
        assertEquals(2, clicked)
        assertFalse(binding.openNativePlayer())
        mini.setOnClickListener { clicked = 10 }
        assertTrue(binding.openNativePlayer())
        assertEquals(10, clicked)
        binding.restore()
        assertEquals(1f, mini.alpha)
        assertEquals(1f, row.alpha)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, row.importantForAccessibility)
    }

    @Test fun ambiguousSelectionAndChangedHierarchyRevertWithoutClicking() {
        install()
        val first = binding.scan().first()
        binding.replace(true, true)
        row.getChildAt(1).isSelected = true
        binding.select(first.key)
        assertEquals(-1, clicked)
        assertEquals(1f, row.alpha)
        overlay.id = View.NO_ID
        assertTrue(binding.scan().isEmpty())
        assertFalse(binding.supported)
        assertEquals(1f, mini.alpha)
    }

    @Test fun identicalLabelsDoNotOverrideMissingHostClass() {
        install()
        val production = HostBars(activity)
        assertTrue(production.scan().isEmpty())
        production.replace(true, true)
        assertEquals(1f, row.alpha)
        assertEquals(1f, mini.alpha)
    }
}
