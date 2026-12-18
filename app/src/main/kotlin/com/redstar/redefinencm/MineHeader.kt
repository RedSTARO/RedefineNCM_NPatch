package com.redstar.redefinencm

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import kotlin.math.roundToInt

/** The 9.6.43 Mine proxy embeds React Native. Yoga owns the actual bounds and the nested
 * pagers/FlashList own the scroll range. Move existing hit targets, not the RN surface. */
internal class MineHeader(private val proxy: ViewGroup, private val off: (Int) -> Boolean) : WidePage, ViewTreeObserver.OnScrollChangedListener {
    private var parts: MineParts? = null
    private val choices = MineChoices(off)
    private var bannerHeight = 0
    private var listening = false
    private var collapse = 0
    private var reduction = 0
    private var lastScroll = -1
    private val moves = mutableMapOf<View, Pair<Float, Float>>()
    private var observing = false
    private var scheduled = false
    private val refresh = Runnable {
        scheduled = false
        if (observing && proxy.isAttachedToWindow) try { update() } catch (_: RuntimeException) { clear() }
    }
    // React Native can replace its children without a global Android layout pass.
    fun onBatch() {
        if (!scheduled && observing && proxy.isAttachedToWindow) scheduled = proxy.post(refresh)
    }

    override fun update() {
        val header = parts?.takeIf { it.valid(proxy) } ?: run {
            clear()
            observing = true
            MineParts.find(proxy)?.also { parts = it } ?: return
        }
        observing = true
        val adjustments = choices.update(header)
        val plan = when {
            adjustments.hideProfile -> ProfilePlan(header.profile.height - header.bar.height - proxy.dp(12), emptyMap())
            off(29) && header.guest -> guestPlan(header.profile, header.bar.height)
            off(29) -> profilePlan(header.profile, header.bar.height)
            else -> null
        } ?: ProfilePlan(0, emptyMap())
        collapse = header.body.bottom - header.scroll.height
        bannerHeight = adjustments.bannerHeight.coerceAtMost(collapse.coerceAtLeast(0))
        reduction = minOf(plan.reduction.coerceAtLeast(0) + bannerHeight, collapse)
        if (reduction <= 0) return resetPositions()
        // RN may swap the badge/profile nodes without recreating the header.
        val iterator = moves.iterator()
        while (iterator.hasNext()) {
            val (view, shift) = iterator.next()
            if (view !== header.cover && view !== header.tabs && view !== header.body && view !== header.info && view !in plan.positions) {
                restore(view, shift)
                iterator.remove()
            }
        }
        if (!listening) {
            proxy.viewTreeObserver.addOnScrollChangedListener(this)
            listening = true
        }
        for ((child, shift) in plan.positions) move(child, shift.first, shift.second)
        lastScroll = -1
        onScrollChanged()
    }

    override fun onScrollChanged() {
        val header = parts ?: return
        if (!listening || collapse <= 0) return
        val scroll = header.scroll.scrollY.coerceIn(0, collapse)
        if (lastScroll == scroll) return
        lastScroll = scroll
        // Reduce the offset as the native app bar collapses. At the end
        // the pager starts at its exact original sticky position, with no bottom gap.
        val y = -(reduction * (1f - scroll.toFloat() / collapse)).roundToInt()
        move(header.cover, 0, y)
        move(header.info, 0, bannerHeight)
        move(header.tabs, 0, y)
        move(header.body, 0, y)
    }

    private fun move(view: View, dx: Int, dy: Int) {
        val old = moves[view]
        if (view.translationX != (old?.first ?: 0f) || view.translationY != (old?.second ?: 0f)) return
        if (view.translationX == dx.toFloat() && view.translationY == dy.toFloat()) return
        view.translationX = dx.toFloat()
        view.translationY = dy.toFloat()
        moves[view] = view.translationX to view.translationY
    }

    override fun pause() {
        observing = false
        if (scheduled) proxy.removeCallbacks(refresh)
        scheduled = false
        if (listening) proxy.viewTreeObserver.takeIf { it.isAlive }?.removeOnScrollChangedListener(this)
        listening = false
    }

    private fun restore(view: View, shift: Pair<Float, Float>) {
        if (view.translationX == shift.first) view.translationX = 0f
        if (view.translationY == shift.second) view.translationY = 0f
    }

    private fun resetPositions() {
        if (listening) proxy.viewTreeObserver.takeIf { it.isAlive }?.removeOnScrollChangedListener(this)
        listening = false
        for ((view, shift) in moves) restore(view, shift)
        moves.clear()
    }

    override fun clear() {
        pause()
        resetPositions()
        choices.clear()
        parts = null
    }
}

internal class MineParts(
    val scroll: ViewGroup, val cover: ViewGroup, val tabs: ViewGroup, val body: ViewGroup,
    val profile: ViewGroup, val bar: ViewGroup, val info: ViewGroup,
) {
    val guest: Boolean get() {
        if (profile.childCount != 2) return false
        // RN uses a single '0' placeholder for the inline chevron on 9.6.43.
        val caption = profile.group(1)?.mineTitle() ?: return false
        if (caption == "立即登录0") return true
        return caption.startsWith("立即登录") && caption.drop(4).all {
            it.isWhitespace() || it in "\uFFFC\u200B\uFEFF›>\u00a0" || it.category == CharCategory.PRIVATE_USE
        }
    }
    fun valid(proxy: ViewGroup): Boolean = scroll.isAttachedToWindow && profile.isAttachedToWindow &&
        profile.parent === info && info.parent === cover && info.group(0) === profile &&
        cover.parent === scroll.getChildAt(0) && tabs.parent === cover.parent && body.parent === cover.parent &&
        cover.width == proxy.width && bar.parent === scroll.parent && body.top == tabs.bottom && tabs.top == cover.bottom

    companion object {
        fun find(proxy: ViewGroup): MineParts? {
            val content = proxy.direct(0x7f09304b)?.direct(0x7f09303f) ?: return null
            var group = content.group(0) ?: return null
            // Only follow the single-child root chain, never descend into the playlists.
            repeat(9) {
                val first = group.group(0) ?: return null
                if (first.javaClass.simpleName == "ReactScrollView") {
                    val bar = group.group(1) ?: return null
                    val stack = first.group(0) ?: return null
                    val base = if (stack.group(0)?.javaClass?.simpleName == "NMLoadingLottieView") 1 else 0
                    if (stack.childCount != 3 + base) return null
                    val cover = stack.group(base) ?: return null
                    val tabs = stack.group(base + 1) ?: return null
                    val body = stack.group(base + 2) ?: return null
                    if (tabs.javaClass.simpleName !in setOf("ReactHorizontalScrollView", "ReactViewGroup") ||
                        body.group(0)?.javaClass?.simpleName != "NestedScrollableHost") return null
                    val last = cover.group(cover.childCount - 1) ?: return null
                    val info = if (last.javaClass.simpleName == "RNCMaskedView") cover.group(cover.childCount - 2) ?: return null else last
                    val profile = info.group(0) ?: return null
                    val shortcuts = info.group(1) ?: return null
                    if (profile.bottom != shortcuts.top || shortcuts.height !in proxy.dp(28)..proxy.dp(72) ||
                        profile.width != proxy.width || bar.height !in proxy.dp(42)..proxy.dp(145)) return null
                    return MineParts(first, cover, tabs, body, profile, bar, info).takeIf { it.valid(proxy) }
                }
                if (group.childCount != 1) return null
                group = first
            }
            return null
        }
    }
}

internal data class ProfilePlan(val reduction: Int, val positions: Map<View, Pair<Int, Int>>)

internal fun guestPlan(profile: ViewGroup, toolbar: Int): ProfilePlan? {
    val avatar = profile.group(0) ?: return null
    val login = profile.group(1) ?: return null
    val gap = profile.dp(16)
    if (!avatar.isClickable || !login.isClickable || avatar.width != avatar.height ||
        avatar.width !in profile.dp(56)..profile.dp(104) || login.top < avatar.bottom ||
        avatar.width + login.width + 3 * gap > profile.width) return null
    val height = maxOf(avatar.height, login.height)
    val top = profile.height - gap - height
    val x = (profile.width - avatar.width - login.width - gap) / 2
    val reduction = top - toolbar - profile.dp(10)
    if (reduction <= 0) return null
    return ProfilePlan(reduction, mapOf(
        avatar to (x - avatar.left to top + (height - avatar.height) / 2 - avatar.top),
        login to (x + avatar.width + gap - login.left to top + (height - login.height) / 2 - login.top),
    ))
}

/** Keep each native text/badge group intact. Lay the avatar beside identity, and the social
 * counters on the trailing side if they fit, otherwise as a third line below the name. */
internal fun profilePlan(profile: ViewGroup, toolbar: Int): ProfilePlan? {
    if (profile.childCount !in 4..16 || profile.layoutDirection != View.LAYOUT_DIRECTION_LTR) return null
    val avatar = profile.group(0) ?: return null
    if (avatar.width !in profile.dp(56)..profile.dp(104) || avatar.width != avatar.height ||
        !avatar.isClickable || avatar.top < toolbar) return null
    val details = mutableListOf<View>()
    val counters = mutableListOf<View>()
    for (index in 1 until profile.childCount) {
        val child = profile.getChildAt(index)
        if (child.visibility != View.VISIBLE || child.width == 0 || child.height == 0) continue
        if (child.top < avatar.bottom || child.bottom > profile.height) return null
        if (profile.height - child.bottom <= profile.dp(26)) counters += child else details += child
    }
    if (details.isEmpty() || counters.size < 2) return null
    val margin = profile.dp(20)
    val gap = profile.dp(16)
    val nameX = margin + avatar.width + gap
    val nameWidth = details.maxOf { it.right } - details.minOf { it.left }
    val statsWidth = counters.maxOf { it.right } - counters.minOf { it.left }
    val statsX = profile.width - margin - statsWidth
    val inline = nameX + nameWidth + gap <= statsX
    if (nameX + maxOf(nameWidth, statsWidth) > profile.width - margin) return null
    val top = details.minOf { it.top }
    val bottom = if (inline) details.maxOf { it.bottom } else counters.maxOf { it.bottom }
    val height = maxOf(avatar.height, bottom - top)
    val center = profile.height - gap - height / 2
    val reduction = center - height / 2 - toolbar - profile.dp(10)
    if (reduction <= 0) return null
    val positions = mutableMapOf<View, Pair<Int, Int>>()
    positions[avatar] = margin - avatar.left to center - avatar.height / 2 - avatar.top
    val dy = center - (top + bottom) / 2
    val dx = nameX - details.minOf { it.left }
    for (view in details) positions[view] = dx to dy
    val socialY = if (inline) center - (counters.minOf { it.top } + counters.maxOf { it.bottom }) / 2 else dy
    val socialX = (if (inline) statsX else nameX) - counters.minOf { it.left }
    for (view in counters) positions[view] = socialX to socialY
    return ProfilePlan(reduction, positions)
}
