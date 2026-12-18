package com.redstar.redefinencm

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.view.ViewTreeObserver

/** Pair only the adjacent quick-card carousel and three-song carousel. The host RecyclerView
 * still owns both holders, their scroll position, item count, recycling and touch dispatch. */
internal class HomeRecommendations(private val feed: ViewGroup) : WidePage,
    ViewTreeObserver.OnScrollChangedListener, View.OnAttachStateChangeListener {
    private var pair: RecommendationPair? = null
    private var listening = false
    private var firstVisible: View? = null

    override fun update() {
        if (!listening) {
            feed.viewTreeObserver.addOnScrollChangedListener(this)
            listening = true
        }
        val current = pair
        if (current != null) {
            if (current.matches(feed)) {
                current.fitCarousels()
                return
            }
            release()
        }
        firstVisible = feed.getChildAt(0)
        for (i in 0 until feed.childCount - 1) {
            val cards = feed.group(i) ?: continue
            val songs = feed.group(i + 1) ?: continue
            val carousel = cards.carousel() ?: continue
            if (carousel.top != 0 || carousel.height !in feed.dp(120)..feed.dp(230)) continue
            val tile = carousel.group(0) ?: continue
            if (tile.width !in feed.dp(96)..feed.dp(180) || tile.height < tile.width) continue
            val tracks = songs.carousel() ?: continue
            if (tracks.top !in feed.dp(28)..feed.dp(64)) continue
            val column = tracks.group(0) ?: continue
            val list = column.group(0)?.group(0) ?: continue
            if (list.javaClass.simpleName != "GXScrollView" || list.childCount != 3 ||
                list.getChildAt(1).top <= list.getChildAt(0).top) continue
            val layout = RecommendationPair.create(feed, cards, songs, carousel, tracks, column.width) ?: continue
            pair = layout
            cards.addOnAttachStateChangeListener(this)
            songs.addOnAttachStateChangeListener(this)
            layout.apply()
            return
        }
    }

    private fun ViewGroup.carousel(): ViewGroup? {
        if (javaClass.simpleName != "DSLWrapperViewV2") return null
        val block = group(0)?.group(0) ?: return null
        for (i in 0 until block.childCount) {
            val child = block.group(i) ?: continue
            if (child.javaClass.simpleName == "GXScrollView") return child
        }
        return null
    }

    // Rows can re-enter the viewport during scroll without a window layout. On an
    // ordinary scroll, both holders are already known and there is no work to do.
    override fun onScrollChanged() {
        if (listening && pair == null && firstVisible !== feed.getChildAt(0)) update()
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = release()

    private fun release() {
        val old = pair ?: return
        pair = null
        firstVisible = null
        old.cards.removeOnAttachStateChangeListener(this)
        old.songs.removeOnAttachStateChangeListener(this)
        old.restore()
    }

    override fun pause() {
        if (listening) feed.viewTreeObserver.takeIf { it.isAlive }?.removeOnScrollChangedListener(this)
        listening = false
    }

    override fun clear() {
        pause()
        release()
        firstVisible = null
    }
}

internal class RecommendationPair private constructor(
    val cards: View, val songs: View, private val width: Int, private val split: Int,
    private val carousel: View, private val tracks: View,
) {
    private val rise = cards.height
    private val songHeight = songs.height
    private val cardBounds = Rect(0, 0, split, rise)
    private val songBounds = Rect(0, 0, width - split, songHeight)

    companion object {
        fun create(
            feed: ViewGroup, cards: View, songs: View, carousel: View, tracks: View, columnWidth: Int,
        ): RecommendationPair? {
            val a = cards.layoutParams as? MarginLayoutParams ?: return null
            val b = songs.layoutParams as? MarginLayoutParams ?: return null
            val width = feed.width
            if (feed.layoutDirection != View.LAYOUT_DIRECTION_LTR || cards.width != width || songs.width != width ||
                a.leftMargin != 0 || a.rightMargin != 0 || b.leftMargin != 0 || b.rightMargin != 0 ||
                b.topMargin != 0 || b.isMarginRelative || a.isMarginRelative || cards.bottom != songs.top ||
                cards.clipBounds != null || songs.clipBounds != null ||
                columnWidth !in feed.dp(235)..feed.dp(400) || cards.height !in 1 until songs.height) return null
            // Reserve a complete song column. Larger windows can show more than one.
            val right = minOf(width - feed.dp(190), maxOf(width / 2, columnWidth + feed.dp(10)))
            if (right < columnWidth || width - right < feed.dp(190)) return null
            return RecommendationPair(cards, songs, width, width - right, carousel, tracks)
        }
    }

    fun matches(feed: ViewGroup) = feed.width == width && cards.parent === feed && songs.parent === feed &&
        cards.height == rise && songs.height == songHeight &&
        carousel.parent != null && tracks.parent != null &&
        feed.indexOfChild(songs) == feed.indexOfChild(cards) + 1

    fun apply() {
        val a = cards.layoutParams as MarginLayoutParams
        val b = songs.layoutParams as MarginLayoutParams
        a.rightMargin = width - split
        b.leftMargin = split
        // The two cells occupy one row in the linear layout manager. Its decorated
        // extent ends at the taller cell's bottom, so later cards move up as well.
        b.topMargin = -rise
        cards.clipBounds = cardBounds
        songs.clipBounds = songBounds
        fitCarousels()
        cards.requestLayout()
        songs.requestLayout()
    }

    // GaiaX computes its own item widths from the window, not the RecyclerView holder.
    // Give each inner horizontal list its real viewport so even the last item can scroll in.
    fun fitCarousels() {
        carousel.viewport(split)
        tracks.viewport(width - split)
    }

    private fun View.viewport(target: Int) {
        if (width == target || height <= 0) return
        measure(View.MeasureSpec.makeMeasureSpec(target, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        layout(left, top, left + target, bottom)
    }

    fun restore() {
        val a = cards.layoutParams as? MarginLayoutParams
        val b = songs.layoutParams as? MarginLayoutParams
        if (cards.clipBounds == cardBounds) cards.clipBounds = null
        if (songs.clipBounds == songBounds) songs.clipBounds = null
        if (a?.rightMargin == width - split) {
            a.rightMargin = 0
            cards.requestLayout()
        }
        if (b != null && b.leftMargin == split && b.topMargin == -rise) {
            b.leftMargin = 0
            b.topMargin = 0
            songs.requestLayout()
        }
        // A holder can detach in the middle of RecyclerView's layout. Its next measurement
        // will restore the full-width carousel; never re-enter a detached holder's layout.
        if (carousel.isAttachedToWindow && carousel.width == split) carousel.viewport(width)
        if (tracks.isAttachedToWindow && tracks.width == width - split) tracks.viewport(width)
    }
}
