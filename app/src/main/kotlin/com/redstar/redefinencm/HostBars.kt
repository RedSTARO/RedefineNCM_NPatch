package com.redstar.redefinencm

import android.app.Activity
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.annotation.IdRes
import com.redstar.redefinencm.ui.DockTab
import kotlin.math.abs

// Host id resources from 9006043, not R.id values from the module's resource table.
@SuppressLint("ResourceType") @IdRes private const val HOST_DRAWER = 0x7f091fcf
@SuppressLint("ResourceType") @IdRes private const val HOST_DISC = 0x7f092139

/** Main-thread binding to the 9.6.43 res/layout/bzi.xml hierarchy. Never search by label. */
internal class HostBars internal constructor(
    activity: Activity,
    private val navClass: String,
    private val miniClass: String
) {
    constructor(activity: Activity) : this(activity,
        "com.netease.cloudmusic.theme.ui.NavigationTabLayout",
        "com.netease.cloudmusic.module.minibar.widget.MiniBarContainer")

    private val decor = activity.window.decorView
    private val density = decor.resources.displayMetrics.density
    private var nav: ViewGroup? = null
    private var player: ViewGroup? = null
    private val hidden = mutableMapOf<View, Int>()
    private var actions = emptyMap<Int, View>()
    private val icons = mutableMapOf<ImageView, Bitmap>()
    private var offset = 0
    val supported get() = nav != null
    val hasMini get() = player != null
    val navigationHeightPx get() = nav?.height ?: 0
    val miniHeightPx get() = player?.height ?: 0
    fun bottomOffsetPx(navigation: Boolean) = offset + if (navigation) 0 else navigationHeightPx
    // cn0/cn1/cn3 bind the original click to the disc flipper, not its parent.
    private fun nativeTarget(): View? {
        val container = player ?: return null
        val disc = container.findViewById<View>(HOST_DISC)
        if (disc != null) return disc.takeIf {
            it.javaClass.name == "com.netease.cloudmusic.module.minibar.widget.myflipper.MiniPlayerDiscViewFlipper" &&
                it.stable() && it.actionable() && !it.bounds().isEmpty
        }
        return container.takeIf { it.isShown && it.actionable() }
    }
    val canOpenNative get() = nativeTarget() != null

    private fun View.actionable() = isEnabled && isClickable && hasOnClickListeners()
    private fun ViewGroup.children() = List(childCount) { getChildAt(it) }
    private fun ViewGroup.direct(id: Int) = children().singleOrNull { it.id == id }
    private fun View.bounds() = Rect().also { getGlobalVisibleRect(it) }
    private fun View.stable() = isShown && (alpha == 1f || (alpha == 0f && this in hidden))
    private fun View.bar(frame: Rect, expected: Int): Rect? {
        if (!stable() || abs(height - expected * density) > 2 * density) return null
        return bounds().takeIf { it.left == frame.left && it.right == frame.right && it.height() == height }
    }

    private fun bind(): Boolean {
        val drawer = decor.findViewById<ViewGroup>(HOST_DRAWER) ?: return false
        val content = drawer.direct(0x7f091fd3) as? ViewGroup ?: return false
        val main = content.direct(0x7f091fd1) as? RelativeLayout ?: return false
        val row = main.direct(0x7f09062a) as? ViewGroup ?: return false
        if (row.javaClass.name != navClass || !main.stable() || !content.stable() || !drawer.stable()) return false
        val frame = decor.bounds()
        val rect = row.bar(frame, 54) ?: return false
        val gap = frame.bottom - rect.bottom
        if (gap < 0 || gap > 80 * density) return false
        val stack = main.direct(0x7f092128) as? LinearLayout ?: return false
        val mini = stack.direct(0x7f092127) as? ViewGroup ?: return false
        if (mini.javaClass.name != miniClass) return false
        val area = Rect(rect).apply { top -= stack.height }
        // The slide-out drawer and the last full-screen frame can cover either target.
        val overlay = main.direct(0x7f091fd5) as? ViewGroup ?: return false
        if (drawer.direct(0x7f091fdb)?.let { it.isShown && Rect.intersects(area, it.bounds()) } == true ||
            overlay.children().any { it.isShown && Rect.intersects(area, it.bounds()) }) return false
        nav = row
        offset = gap
        player = mini.takeIf {
            stack.stable() && stack.height == mini.height && mini.bar(frame, 49)?.bottom == rect.top &&
                mini.children().any { child -> child.isShown && child.alpha > 0 && child.width > 0 && child.height > 0 }
        }
        return true
    }

    fun scan(): List<DockTab> = runCatching {
        if (!bind()) {
            reset()
            emptyList()
        } else {
            val row = checkNotNull(nav)
            val items = tabs(row)
            actions = items.associate { it.first.key to it.second }
            icons.entries.removeAll { entry -> items.none { it.first.icon === entry.value } }
            hidden.keys.toList().forEach { if ((it !== row || items.isEmpty()) && it !== player) show(it) }
            items.map { it.first }
        }
    }.getOrElse { reset(); emptyList() }

    private fun reset() {
        restore()
        actions = emptyMap()
        icons.clear()
        nav = null
        player = null
        offset = 0
    }

    // Only accept a complete, non-overlapping row of independent original click targets.
    private fun tabs(row: ViewGroup): List<Pair<DockTab, View>> {
        val nodes = mutableListOf<View>()
        fun collect(view: View, depth: Int) {
            if (!view.isShown || view.alpha == 0f && view !== row) return
            require(depth <= 10 && nodes.size < 160)
            nodes += view
            if (view is ViewGroup) view.children().forEach { collect(it, depth + 1) }
        }
        collect(row, 0)
        val targets = nodes.filter { it !== row && it.isClickable }.sortedBy { it.bounds().left }
        if (targets.size !in 3..7 || targets.any { !it.actionable() }) return emptyList()
        // NavigationTabLayout updates a model, not necessarily View.isSelected. Only use
        // its public position when the direct child order maps one-to-one to that model.
        val selectedIndex = runCatching {
            val count = row.javaClass.getMethod("getTabCount").invoke(row) as Int
            val position = row.javaClass.getMethod("getSelectedTabPosition").invoke(row) as Int
            if (count != targets.size || count != row.childCount || position !in targets.indices) return emptyList()
            position
        }.getOrNull()
        val width = row.width.toFloat() / targets.size
        val left = row.bounds().left
        val result = targets.mapIndexed { index, target ->
            val box = target.bounds()
            if (abs(box.left - left - index * width) > width * .15f ||
                abs(box.right - left - (index + 1) * width) > width * .15f || box.height() < row.height * .65f)
                return emptyList()
            val parts = nodes.dropWhile { it !== target }.takeWhile { it.inside(target) }
            val badges = parts.filter { it.javaClass.simpleName.endsWith("MessageBubbleView") ||
                (it !== target && it.width in 1..(10 * density).toInt() && it.height == it.width &&
                    (it.background != null || it is ImageView && it.drawable != null)) }
            if (badges.size > 1) return emptyList()
            val badge = badges.singleOrNull()?.let { (it as? TextView)?.text?.toString().orEmpty() }
            val labels = (parts - badges.toSet()).filterIsInstance<TextView>().map { it.text.toString().trim() }
                .filter { it.isNotEmpty() }
            if (labels.size > 1) return emptyList()
            val label = labels.singleOrNull() ?: target.contentDescription?.toString()?.trim().orEmpty()
            if (label.isBlank()) return emptyList()
            val selected = if (selectedIndex != null) {
                if (row.children().count { child -> targets.any { it.inside(child) } } != targets.size) return emptyList()
                target.inside(row.getChildAt(selectedIndex))
            } else parts.any { it.isSelected || it.isActivated || (it is Checkable && it.isChecked) }
            val icon = parts.filterIsInstance<ImageView>().filter { it.drawable != null && it !in badges }
                .maxByOrNull { it.width * it.height }?.snapshot()
            DockTab(System.identityHashCode(target), label, selected, icon, badge) to target
        }
        if (result.count { it.first.selected } != 1 || result.distinctBy { it.first.key }.size != result.size)
            return emptyList()
        return result
    }

    private fun View.inside(root: View): Boolean {
        var v: View? = this
        while (v != null && v !== root) v = v.parent as? View
        return v === root
    }

    private fun ImageView.snapshot(): Bitmap? = runCatching {
        if (width !in 1..256 || height !in 1..256) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        icons[this]?.takeIf { it.sameAs(bitmap) } ?: bitmap.also { icons[this] = it }
    }.getOrNull()

    fun select(key: Int) {
        val target = actions[key] ?: return
        scan()
        if (actions[key] === target) target.performClick()
    }

    fun openNativePlayer(): Boolean {
        val original = nativeTarget() ?: return false
        scan()
        return nativeTarget() === original && original.performClick()
    }

    // Keep original layout constraints, selected states and listeners intact. The replacement
    // must consume input across its exact rectangle and supply its own accessibility nodes.
    fun replace(navigation: Boolean, mini: Boolean) {
        val hideNav = navigation && actions.isNotEmpty()
        nav?.let { if (hideNav) hide(it) else show(it) }
        player?.let { if (mini) hide(it) else show(it) }
    }

    private fun hide(view: View) {
        if (view !in hidden) hidden[view] = view.importantForAccessibility
        if (view.alpha != 0f) view.alpha = 0f
        if (view.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun show(view: View) {
        val previous = hidden.remove(view) ?: return
        if (view.alpha == 0f) view.alpha = 1f
        if (view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
            view.importantForAccessibility = previous
    }

    fun restore() {
        hidden.keys.toList().forEach(::show)
    }
}
