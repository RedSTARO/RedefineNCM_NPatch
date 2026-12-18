package com.redstar.redefinencm

import android.view.View
import android.view.ViewGroup
import android.widget.TextView

internal fun mineShortcutChoice(label: String?): Int? = when (label) {
    "会员", "会员中心", "黑胶会员" -> 30
    "装扮", "个性装扮" -> 31
    "最近", "最近播放" -> 36
    "本地", "本地音乐", "下载", "本地和下载", "本地与下载" -> 37
    "云盘", "私人云盘", "音乐云盘" -> 41
    else -> null
}

internal fun ViewGroup.mineTitle(): String? {
    for (i in 0 until minOf(childCount, 8)) {
        val text = (getChildAt(i) as? TextView)?.text ?: continue
        if (text.length in 1..24) return text.toString().trim()
    }
    return null
}

internal data class MineAdjustments(val bannerHeight: Int, val hideProfile: Boolean)

/** RN owns the children, including their Yoga bounds and virtualized row indices. Never remove
 * a child, replace a listener or persist any labels. Restore only the changes we still own. */
internal class MineChoices(private val off: (Int) -> Boolean) {
    private val hidden = mutableSetOf<View>()
    private val shifted = mutableMapOf<View, Pair<Int, Int>>()
    private val activeHidden = mutableSetOf<View>()
    private val activeMoves = mutableSetOf<View>()
    private var lockedPager: ViewGroup? = null
    private var lockedMusic: ViewGroup? = null

    fun update(parts: MineParts): MineAdjustments {
        activeHidden.clear()
        activeMoves.clear()
        val guest = parts.guest
        val hideProfile = guest && off(43)
        if (hideProfile) hide(parts.profile)
        val banner = parts.cover.group(parts.cover.childCount - 1)
        val height = parts.cover.height - parts.info.bottom
        val hideBanner = off(32) && banner != null && banner.javaClass.simpleName == "RNCMaskedView" &&
            banner.top == parts.info.bottom && height in banner.dp(20)..banner.dp(80) &&
            banner.group(1)?.group(0)?.mineTitle()?.let { "VIP" in it.uppercase() || "会员" in it || "黑胶" in it } == true
        if (hideBanner) hide(requireNotNull(banner))
        parts.info.group(1)?.group(0)?.let(::shortcuts)
        val pager = parts.body.group(0)?.group(0)
        if (pager?.javaClass?.simpleName == "ViewPager2") {
            try { tabs(parts.tabs, pager) } catch (_: ReflectiveOperationException) { unlock() }
            if ((38..40).any(off) || off(42)) musicList(pager, guest) else unlockMusic()
        } else { unlock(); unlockMusic() }
        if (off(42)) {
            val toolbar = parts.bar.group(1)
            // The second toolbar button is the multi-create '+'; ignore message badges.
            if (toolbar?.childCount == 4) toolbar.group(1)?.let { button ->
                if (button.childCount == 2) button.getChildAt(1)?.let { dot ->
                    if (dot.width in 1..dot.dp(8) && dot.width == dot.height && dot.left >= button.width / 2 && !dot.isClickable) hide(dot)
                }
            }
        }
        restoreUnused()
        return MineAdjustments(if (hideBanner) height else 0, hideProfile)
    }

    private fun shortcuts(row: ViewGroup) {
        if (row.childCount !in 2..10) return
        val remaining = mutableListOf<View>()
        for (i in 0 until row.childCount) {
            val cell = row.group(i) ?: continue
            if (mineShortcutChoice(cell.mineTitle())?.let(off) == true) hide(cell) else remaining.add(cell)
        }
        if (remaining.size == row.childCount || remaining.isEmpty()) return
        val free = row.width - remaining.sumOf { it.width }
        if (free < 0) return
        val gap = free / (remaining.size + 1)
        var left = gap
        for (view in remaining) {
            move(view, left - view.left, 0)
            left += view.width + gap
        }
    }

    private fun tabs(tabs: ViewGroup, pager: ViewGroup) {
        val podcast = off(33) || off(54)
        val note = off(34)
        if (!podcast && !note) return unlock()
        val strip = if (tabs.javaClass.simpleName == "ReactHorizontalScrollView") tabs.group(0)?.group(0) else tabs
        if (strip == null || strip.childCount !in 3..8) return unlock()
        val items = (0 until strip.childCount).mapNotNull { i ->
            val item = strip.group(i)?.takeIf { it.isClickable } ?: return@mapNotNull null
            val text = item.group(0)?.group(0)?.mineTitle() ?: return@mapNotNull null
            item to text
        }
        if (items.firstOrNull()?.second != "音乐") return unlock()
        val folded = items.filter { (_, label) -> label == "播客" && podcast || label == "笔记" && note }
        if (folded.isEmpty()) return unlock()
        // The RN pager must keep its indices. Disable swipes only while a destination is missing;
        // normal tab clicks still call RN's setCurrentItem on the original index.
        if (lockedPager !== pager) {
            unlock()
            val type = pager.javaClass
            val current = type.getMethod("getCurrentItem").invoke(pager) as Int
            if (items.getOrNull(current)?.let { it in folded } == true) {
                type.getMethod("setCurrentItem", Integer.TYPE, java.lang.Boolean.TYPE).invoke(pager, 0, false)
            }
            if (type.getMethod("isUserInputEnabled").invoke(pager) == true) {
                type.getMethod("setUserInputEnabled", java.lang.Boolean.TYPE).invoke(pager, false)
                lockedPager = pager
            }
        }
        folded.forEach { hide(it.first) }
        val remaining = items.filterNot { it in folded }
        if (remaining.size == 1) {
            val music = remaining.single().first
            move(music, (strip.width - music.width) / 2 - music.left, 0)
            // RN animates the underline separately at the original position.
            strip.group(strip.childCount - 1)?.takeIf { !it.isClickable && it.height <= it.dp(4) }?.let(::hide)
        }
    }

    private fun unlock() {
        val pager = lockedPager ?: return
        lockedPager = null
        runCatching { pager.javaClass.getMethod("setUserInputEnabled", java.lang.Boolean.TYPE).invoke(pager, true) }
    }

    private fun unlockMusic() {
        val pager = lockedMusic ?: return
        lockedMusic = null
        runCatching { pager.javaClass.getMethod("setUserInputEnabled", java.lang.Boolean.TYPE).invoke(pager, true) }
    }

    private fun collectionTabs(strip: ViewGroup?, pager: ViewGroup) {
        if (!off(40) || strip == null || strip.childCount !in 2..8 || pager.javaClass.simpleName != "ViewPager2") return unlockMusic()
        val recent = strip.group(0)?.group(0)?.group(0)?.mineTitle()
        if (recent != "近期" && recent != "最近") return unlockMusic()
        val targets = (1 until strip.childCount).mapNotNull { index ->
            val item = strip.group(index) ?: return@mapNotNull null
            when (item.group(0)?.group(0)?.mineTitle()) {
                "创建", "收藏" -> item
                else -> null
            }
        }
        if (targets.isEmpty()) return unlockMusic()
        if (lockedMusic !== pager) {
            unlockMusic()
            val type = pager.javaClass
            val current = type.getMethod("getCurrentItem").invoke(pager) as Int
            if (current in 1 until strip.childCount && strip.group(current)?.let { it in targets } == true) {
                type.getMethod("setCurrentItem", Integer.TYPE, java.lang.Boolean.TYPE).invoke(pager, 0, false)
            }
            if (type.getMethod("isUserInputEnabled").invoke(pager) == true) {
                type.getMethod("setUserInputEnabled", java.lang.Boolean.TYPE).invoke(pager, false)
                lockedMusic = pager
            }
        }
        targets.forEach(::hide)
    }

    private fun musicList(pager: ViewGroup, guest: Boolean) {
        // Follow only the selected music page, then the nested recent/created pager. Never
        // match a playlist name in another tab or iterate the full scrolling hierarchy.
        val music = pager.group(0)?.group(0)?.group(0)?.group(0)?.group(0)?.group(1) ?: return
        if (music.group(0)?.javaClass?.simpleName != "ReactHorizontalScrollView") return
        val nested = music.group(1)?.takeIf { it.javaClass.simpleName == "NestedScrollableHost" }?.group(0) ?: return
        try { collectionTabs(music.group(0)?.group(0)?.group(0), nested) } catch (_: ReflectiveOperationException) { unlockMusic() }
        val scroll = nested.group(0)?.group(0)?.group(0)?.group(0)?.group(0)?.group(0) ?: return
        val list = scroll.group(0)?.group(0)?.takeIf { it.javaClass.simpleName == "AutoLayoutView" } ?: return
        cells(list, guest)
    }

    internal fun cells(list: ViewGroup, guest: Boolean) {
        var removed = 0
        var bottom = 0
        for (i in 0 until minOf(32, list.childCount)) {
            val cell = list.group(i) ?: continue
            val row = cell.group(0) ?: continue
            val label = row.mineTitle()
            // Only the guest list has a stable first pair. User-created playlists can have
            // identical titles, so do not apply these two aliases to an arbitrary scrolled row.
            val number = when (label) {
                "我喜欢的音乐" -> if (guest && i == 0 && cell.top == 0) 38 else null
                "听歌排行" -> if (guest && i <= 1 && row.childCount >= 4) 39 else null
                "新建歌单", "创建歌单" -> if (row.childCount == 3 && row.getChildAt(1) is TextView && row.getChildAt(2) !is TextView) 40 else null
                "导入外部歌单" -> if ((row.getChildAt(2) as? TextView)?.text?.contains("其他APP") == true) 40 else null
                else -> null
            }
            if (off(42) && number == 40 && row.getChildAt(1) is TextView) {
                row.getChildAt(2)?.takeIf { it !is TextView && it.width in 1..it.dp(40) && it.height in 1..it.dp(24) }?.let(::hide)
            }
            if (cell.top != bottom) removed = 0
            bottom = cell.bottom
            if (number != null && off(number)) {
                hide(cell)
                removed += cell.height
            } else if (removed > 0) move(cell, 0, -removed)
        }
    }

    private fun hide(view: View) {
        if (view.visibility == View.VISIBLE) {
            hidden.add(view)
            view.visibility = View.GONE
        }
        if (view in hidden) activeHidden.add(view)
    }

    private fun move(view: View, x: Int, y: Int) {
        val old = shifted[view]
        if (view.translationX != (old?.first ?: 0).toFloat() || view.translationY != (old?.second ?: 0).toFloat()) return
        activeMoves.add(view)
        if (old?.first == x && old.second == y) return
        view.translationX = x.toFloat()
        view.translationY = y.toFloat()
        shifted[view] = x to y
    }

    private fun restoreUnused() {
        hidden.removeAll { view ->
            if (view in activeHidden) return@removeAll false
            if (view.visibility == View.GONE) view.visibility = View.VISIBLE
            true
        }
        shifted.entries.removeAll { (view, by) ->
            if (view in activeMoves) return@removeAll false
            if (view.translationX == by.first.toFloat()) view.translationX = 0f
            if (view.translationY == by.second.toFloat()) view.translationY = 0f
            true
        }
    }

    fun clear() {
        activeHidden.clear()
        activeMoves.clear()
        restoreUnused()
        unlock()
        unlockMusic()
    }
}
