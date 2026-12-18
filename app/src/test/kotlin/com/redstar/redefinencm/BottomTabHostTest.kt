package com.redstar.redefinencm

import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BottomTabHostTest {
    class Item(val tabCode: String, val tabTitle: String)
    @Suppress("UNUSED_PARAMETER")
    class Navigation {
        fun A(dark: Boolean) = Unit
        fun r(index: Int) = ""
        fun v(code: String) = -1
        fun w() = emptyArray<String>()
        fun z(items: List<Item>, dark: Boolean) = Unit
    }

    private val app = RuntimeEnvironment.getApplication()
    private val main = Item("main", "首页")
    private val live = Item("look", "直播")
    private val mine = Item("mine", "我的")
    private val full = listOf(main, live, mine)
    private fun bind(tabs: BottomTabs, nav: Class<*> = Navigation::class.java): ((List<Any?>) -> List<Any?>?)? {
        val loader = object : ClassLoader() {
            override fun loadClass(name: String) = when (name) {
                "$HOST_CODE.module.main.navigation.meta.BottomTabInfoVO" -> Item::class.java
                "hg0.p\$a" -> nav
                else -> throw ClassNotFoundException(name)
            }
        }
        var callback: ((List<Any?>) -> List<Any?>?)? = null
        installBottomTabs(loader, object : SlimGates {
            override fun replaceArgs(method: Method, intercept: (Any?, List<Any?>) -> List<Any?>?) {
                assertEquals("z", method.name)
                assertNull(callback)
                callback = { intercept(Navigation(), it) }
            }
        }, tabs)
        return callback
    }

    @Test fun filtersBeforeIndexingAndUsesFreshRowsWithoutChangingCachedList() {
        val initial = BottomTabs(app, hardSlim = false)
        val first = bind(initial)!!
        assertNull(first(listOf(full, true)))
        initial.select("look", true)
        assertNull(first(listOf(full, true)))
        val restarted = BottomTabs(app, hardSlim = false)
        val update = bind(restarted)!!
        val args = update(listOf(full, true))!!
        assertEquals(true, args[1])
        assertEquals(listOf(main, mine), args[0])
        assertEquals(3, full.size)
        val fresh = Item("mine", "我的音乐")
        val changed = update(listOf(listOf(main, live, fresh), false))!!
        assertSame(fresh, (changed[0] as ArrayList<*>)[1])
        assertEquals(false, changed[1])
        assertEquals(listOf("首页", "直播", "我的音乐"), restarted.editor.value.tabs.map { it.label })
    }

    @Test fun fixedExclusionsPrecedeIndexingAndSurviveAllowListAndReset() {
        val social = Item("social", "社区")
        val source = listOf(main, live, social, Item("explore", "短视频"), mine)
        val normal = BottomTabs(app, hardSlim = false)
        assertNull(bind(normal)!!(listOf(source, false)))
        normal.mode(true)
        val slim = BottomTabs(app, hardSlim = true)
        assertEquals(listOf("main", "social", "mine"), slim.editor.value.tabs.map { it.id })
        val apply = bind(slim)!!
        assertEquals(listOf(main, social, mine), apply(listOf(source, true))!![0])
        slim.reset()
        val restart = bind(BottomTabs(app, hardSlim = true))!!
        assertEquals(listOf(main, mine), restart(listOf(full + Item("mlog", "新内容"), false))!![0])
        assertNull(restart(listOf(full + Item("unknown", "短视频"), false)))
    }

    @Test fun unrelatedOrInvalidModelsLeaveCurrentChoicesIntact() {
        val tabs = BottomTabs(app, hardSlim = false)
        assertNull(bind(tabs, Item::class.java))
        val apply = bind(tabs)!!
        assertNull(apply(listOf(full, false)))
        val previous = tabs.editor.value
        for (rows in listOf(listOf(main, live), listOf(live, mine), full + live,
            full + Item("unknown", "其他"), full + Any(), full + full)) {
            assertNull(apply(listOf(rows, true)))
            assertEquals(previous, tabs.editor.value)
        }
    }
}
