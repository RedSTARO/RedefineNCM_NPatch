package com.redstar.redefinencm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import kotlin.math.roundToInt

// 9.6.43: only inspect the outer pager's attached pages. Never resize the fragment,
// ViewPager2 page frame, navigation bar or mini player.
private const val MAIN_PAGER = 0x7f091fd4
private const val MAIN_LIST = 0x7f091ff1
private const val DISCOVERY_LAYOUT = 0x7f090f34
private const val DISCOVERY_TABS = 0x7f094924
private const val DISCOVERY_FLOOR = 0x7f091063
private const val FEED = 0x7f092156
private const val MINE_PROXY = 0x7f0924a4

internal class MainPages(private val activity: Activity, private val slim: SlimStore? = null) : ViewTreeObserver.OnGlobalLayoutListener {
    private val decor = activity.window.decorView
    private var list: ViewGroup? = null
    private val pages = mutableMapOf<ViewGroup, WidePage>()
    var resumed = false
        private set
    private var orientationChecked = false

    fun resume() {
        pause()
        resumed = true
        orientationChecked = false
        decor.viewTreeObserver.addOnGlobalLayoutListener(this)
        if (decor.isAttachedToWindow) onGlobalLayout()
    }

    fun pause() {
        resumed = false
        decor.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        pages.values.forEach { it.pause() }
    }

    fun close() {
        pause()
        clearPages()
        list = null
    }

    private fun clearPages() {
        pages.values.forEach { it.clear() }
        pages.clear()
    }

    override fun onGlobalLayout() {
        if (!resumed) return
        try {
            val rows = list?.takeIf { it.isAttachedToWindow } ?: run {
                clearPages()
                val pager = decor.findViewById<View>(MAIN_PAGER) as? ViewGroup ?: return
                if (pager.javaClass.name != "androidx.viewpager2.widget.ViewPager2") return
                val child = pager.getChildAt(0) as? ViewGroup ?: return
                if (child.id != MAIN_LIST) return
                list = child
                child
            }
            if (!orientationChecked && !activity.isInMultiWindowMode) {
                orientationChecked = true
                if (activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
                }
            }
            val wide = useWideLayout(rows.width, decor.height, rows.resources.displayMetrics.density)
            val mine = slim?.disabledChoices?.value?.any { it in 29..43 && it != 35 || it == 54 } == true
            if (!wide && !mine) {
                if (pages.isNotEmpty()) clearPages()
                return
            }
            val iterator = pages.iterator()
            while (iterator.hasNext()) {
                val (root, page) = iterator.next()
                if ((root.parent as? View)?.parent !== rows || !(if (root.id == MINE_PROXY) mine else wide)) {
                    page.clear()
                    iterator.remove()
                }
            }
            for (i in 0 until rows.childCount) {
                val frame = rows.getChildAt(i) as? FrameLayout ?: continue
                if (frame.childCount != 1) continue
                val root = frame.group(0) ?: continue
                if (if (root.id == MINE_PROXY) !mine else !wide) continue
                val page = pages[root] ?: identify(root)?.also { pages[root] = it } ?: continue
                page.update()
            }
        } catch (_: RuntimeException) {
            close()
        }
    }

    private fun identify(root: ViewGroup): WidePage? {
        if (root.id == MINE_PROXY) return slim?.let { store ->
            MineHeader(root, store::off).also { store.minePage = java.lang.ref.WeakReference(it) }
        }
        if (root.direct(DISCOVERY_FLOOR) == null) return null
        val container = root.direct(DISCOVERY_LAYOUT) ?: root.direct(DISCOVERY_TABS) ?: return null
        val feed = container.findViewById<View>(FEED) as? ViewGroup ?: return null
        if (feed.javaClass.simpleName != "MixContainerRecyclerView") return null
        return HomeRecommendations(feed)
    }
}

internal interface WidePage {
    fun update()
    fun pause()
    fun clear()
}

internal fun useWideLayout(width: Int, height: Int, density: Float) =
    height > 0 && (width >= 600 * density || width > height && width >= 520 * density)

internal fun View.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
internal fun ViewGroup.group(index: Int) = getChildAt(index) as? ViewGroup
internal fun ViewGroup.direct(id: Int): ViewGroup? {
    for (i in 0 until childCount) if (getChildAt(i).id == id) return group(i)
    return null
}
