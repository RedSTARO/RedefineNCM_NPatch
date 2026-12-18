package com.redstar.redefinencm

import android.content.Context
import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test

class GuestChoicesTest {
    class Hint(val code: String)
    class Hints(val hints: List<Hint>)
    class Helper {
        companion object {
            @JvmStatic fun c() = 0L
            @JvmStatic fun d() = 0L
            @JvmStatic fun e(@Suppress("UNUSED_PARAMETER") context: Context) {}
        }
    }

    private class Capture : SlimGates {
        val disabled = mutableSetOf<Int>()
        lateinit var filter: (Any?) -> Any?
        lateinit var skip: (Any?, List<Any?>) -> Boolean
        override fun off(number: Int) = number in disabled
        override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
            assertEquals("e", method.name)
            skip = intercept
        }
        override fun filterResult(method: Method, filter: (Any?) -> Any?) {
            assertEquals("getHints", method.name)
            this.filter = filter
        }
    }

    @Test fun independentChoicesAndRepeatedResume() {
        val capture = Capture()
        val strip = GuestStripState(capture)
        capture.disabled += 13
        assertFalse(strip.hidden())
        assertEquals(true, strip.change(false))
        assertNull(strip.change(false))
        assertEquals(false, strip.change(true))
        assertNull(strip.change(true))
        capture.disabled += 35
        assertEquals(true, strip.change(true))
        assertNull(strip.change(false))
        capture.disabled -= 13
        assertEquals(false, strip.change(false))
        assertEquals(true, strip.change(true))
        capture.disabled.clear()
        assertEquals(false, strip.change(true))
        assertNull(strip.change(false))
    }

    @Test fun bothBlockedBeforeFirstSelection() {
        val capture = Capture()
        capture.disabled += setOf(13, 35)
        val state = GuestStripState(capture)
        assertTrue(state.hidden())
        assertEquals(true, state.change(true))
        assertNull(state.change(false))
    }

    @Test fun onlyNewUserCampaignIsRemovedAndNoLoginRouteIsBound() {
        val capture = Capture()
        val loader = object : ClassLoader() {
            override fun loadClass(name: String) = when (name) {
                "$HOST_CODE.activity.MainActivity" -> throw NoClassDefFoundError()
                "$HOST_CODE.module.hint.meta.Hint" -> Hint::class.java
                "$HOST_CODE.module.hint.meta.HintResource" -> Hints::class.java
                "zh0.h" -> Helper::class.java
                else -> error("Unexpected lookup $name")
            }
        }
        installGuestChoices(loader, capture)
        val security = Hint("security")
        val ad = Hint("home@global_popup@newUserLoginSendVipConvertChannel")
        val original = listOf(security, ad, null, "unknown")
        assertSame(original, capture.filter(original))
        assertFalse(capture.skip(null, emptyList()))
        capture.disabled += 14
        assertTrue(capture.skip(null, emptyList()))
        assertEquals(listOf(security, null, "unknown"), capture.filter(original))
        assertEquals(4, original.size)
        val safe = listOf(security)
        assertSame(safe, capture.filter(safe))
    }
}
