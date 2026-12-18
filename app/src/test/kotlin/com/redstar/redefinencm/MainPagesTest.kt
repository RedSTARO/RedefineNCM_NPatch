package com.redstar.redefinencm

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
class MainPagesTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test fun viewportRatherThanDeviceType() {
        assertFalse(useWideLayout(375, 820, 1f))
        assertFalse(useWideLayout(1080, 2100, 3f))
        assertTrue(useWideLayout(1672, 2364, 2.75f))
        assertTrue(useWideLayout(2364, 1672, 2.75f))
        assertTrue(useWideLayout(560, 340, 1f))
        assertFalse(useWideLayout(360, 300, 1f))
    }

    @Test fun rowsShareSpaceAndRecycleAtOriginalBounds() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val feed = FrameLayout(context).apply { layout(0, 0, 608, 720) }
        controller.get().setContentView(feed)
        fun row(top: Int, height: Int) = FrameLayout(context).also {
            feed.addView(it, -1, -2)
            it.layout(0, top, 608, top + height)
        }
        val a = row(57, 206)
        val b = row(263, 247)
        val quick = View(context).also { a.addView(it); it.layout(0, 0, 608, 176) }
        val songs = View(context).also { b.addView(it); it.layout(0, 42, 608, 228) }
        val pair = requireNotNull(RecommendationPair.create(feed, a, b, quick, songs, 329))
        pair.apply()
        val first = a.layoutParams as FrameLayout.LayoutParams
        val second = b.layoutParams as FrameLayout.LayoutParams
        assertEquals(quick.width, second.leftMargin)
        assertEquals(608, songs.width + quick.width)
        assertTrue(songs.width >= 329)
        assertEquals(a.top, b.top + second.topMargin)
        assertEquals(608, feed.width)
        assertTrue(pair.matches(feed))
        pair.restore()
        assertEquals(0, first.rightMargin)
        assertEquals(0, second.leftMargin)
        assertEquals(0, second.topMargin)
        assertNull(a.clipBounds)
        assertNull(b.clipBounds)
        assertEquals(608, quick.width)
        assertEquals(608, songs.width)
        second.leftMargin = 9
        assertNull(RecommendationPair.create(feed, a, b, quick, songs, 329))
        controller.pause().stop().destroy()
    }

    @Test fun profileUsesAvailableRoomAndPreservesBadgeAndStatsGrouping() {
        val profile = FrameLayout(context).apply { layout(0, 0, 608, 320) }
        fun child(x: Int, y: Int, w: Int, h: Int) = FrameLayout(context).also {
            profile.addView(it)
            it.layout(x, y, x + w, y + h)
            it.isClickable = true
        }
        val avatar = child(264, 119, 80, 80)
        val name = child(193, 217, 165, 26)
        val badge = child(363, 222, 52, 16)
        val left = child(200, 284, 40, 16)
        val right = child(350, 284, 58, 16)
        val plan = requireNotNull(profilePlan(profile, 103))
        fun x(v: View) = v.left + plan.positions.getValue(v).first
        fun y(v: View) = v.top + plan.positions.getValue(v).second - plan.reduction
        assertTrue(plan.reduction >= 90)
        assertTrue(y(avatar) >= 103)
        assertTrue(x(avatar) + avatar.width < x(name))
        assertEquals(badge.left - name.left, x(badge) - x(name))
        assertTrue(x(badge) + badge.width < x(left))
        assertEquals(left.top - right.top, y(left) - y(right))
        assertTrue(x(right) + right.width <= profile.width)
        // Keep the child bounds assigned by Yoga, not FrameLayout's default onLayout.
        profile.right = 530
        val compact = requireNotNull(profilePlan(profile, 103))
        assertTrue(left.top + compact.positions.getValue(left).second >= name.bottom + compact.positions.getValue(name).second)
        avatar.isClickable = false
        assertNull(profilePlan(profile, 103))
    }
}
