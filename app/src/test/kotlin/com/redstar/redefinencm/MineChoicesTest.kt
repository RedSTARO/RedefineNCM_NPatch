package com.redstar.redefinencm

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
class MineChoicesTest {
    private val app = RuntimeEnvironment.getApplication()
    private fun FrameLayout.child(x: Int, y: Int, w: Int, h: Int) = FrameLayout(app).also {
        addView(it)
        it.layout(x, y, x + w, y + h)
    }
    private fun FrameLayout.label(value: String) = addView(TextView(app).apply { text = value })

    @Test fun guestHeaderPreservesBothClickableNodes() {
        val profile = FrameLayout(app).apply { layout(0, 0, 410, 265) }
        val avatar = profile.child(165, 116, 80, 80).apply { isClickable = true }
        val login = profile.child(161, 215, 89, 26).apply { isClickable = true }
        val plan = requireNotNull(guestPlan(profile, 100))
        val x = avatar.left + plan.positions.getValue(avatar).first
        assertTrue(plan.reduction > 0)
        assertTrue(x + avatar.width < login.left + plan.positions.getValue(login).first)
        assertTrue(avatar.top + plan.positions.getValue(avatar).second - plan.reduction >= 100)
        login.isClickable = false
        assertNull(guestPlan(profile, 100))
    }

    @Test fun rnGuestChevronIsNotPartOfAnAccountName() {
        val profile = FrameLayout(app)
        profile.child(0, 0, 80, 80)
        val caption = TextView(app)
        profile.child(0, 81, 100, 30).addView(caption)
        val parts = MineParts(profile, profile, profile, profile, profile, profile, profile)
        for (value in listOf("立即登录", "立即登录0", "立即登录\uFFFC")) {
            caption.text = value
            assertTrue(parts.guest)
        }
        caption.text = "立即登录123"
        assertFalse(parts.guest)
    }

    @Test fun shortcutsAreExactAndIndependent() {
        assertEquals(30, mineShortcutChoice("会员"))
        assertEquals(31, mineShortcutChoice("装扮"))
        assertEquals(36, mineShortcutChoice("最近"))
        assertEquals(37, mineShortcutChoice("本地"))
        assertEquals(41, mineShortcutChoice("云盘"))
        assertNull(mineShortcutChoice("我的会员订单"))
        assertNull(mineShortcutChoice("最近听过的歌单"))
    }

    @Test fun guestRowsKeepNativeIndicesAndRestoreTranslations() {
        val list = FrameLayout(app)
        val likes = list.child(0, 0, 410, 68)
        likes.child(0, 0, 410, 68).label("我喜欢的音乐")
        val rank = list.child(0, 68, 410, 68)
        rank.child(0, 0, 410, 68).apply {
            label("听歌排行")
            repeat(3) { addView(View(app)) }
        }
        val create = list.child(0, 136, 410, 68)
        val row = create.child(0, 0, 410, 68).apply {
            addView(View(app)); label("新建歌单")
        }
        val badge = row.child(145, 25, 26, 12)
        val rules = MineChoices { it == 38 || it == 42 }
        rules.cells(list, guest = false)
        assertEquals(View.VISIBLE, likes.visibility)
        assertEquals(View.GONE, badge.visibility)
        rules.cells(list, guest = true)
        assertEquals(View.GONE, likes.visibility)
        assertEquals(-68f, rank.translationY)
        assertEquals(-68f, create.translationY)
        assertSame(create, list.getChildAt(2))
        rules.clear()
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals(View.VISIBLE, likes.visibility)
        assertEquals(0f, create.translationY)
    }
}
