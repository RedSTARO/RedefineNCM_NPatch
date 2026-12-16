package com.redstar.redefinencm

import android.app.Activity
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("unused", "UNUSED_PARAMETER")
class PromoSlimTest {
    private class Host {
        fun a0() {}
        private fun O(first: Boolean) {}
        private fun d0(request: Boolean, slogan: Boolean, next: Boolean) {}
        private fun V(request: Boolean, slogan: Boolean) {}
        private fun X(request: Boolean, slogan: Boolean) {}
        fun I(activity: Activity) {}
        fun M() {}
        private fun J(activity: Activity) {}
        fun g0() {}
        private fun P() = false
        private fun t() {}
        fun onSearchDestroy() {}
        fun d(query: String) {}
        companion object {
            @JvmStatic fun B1() = false
            @JvmStatic fun C1() = false
            @JvmStatic fun j(activity: Activity) {}
            @JvmStatic fun m(activity: Activity) {}
        }
    }

    private class Changed {
        fun onSearchDestroy() {}
        fun d(query: String) = true
    }

    private class Capture : SlimGates {
        val ids = mutableListOf<String>()
        var off: String? = null
        val skips = mutableMapOf<String, (Any?, List<Any?>) -> Boolean>()
        val edits = mutableMapOf<String, (Any?, List<Any?>) -> List<Any?>?>()
        override fun blocked(id: String, group: String, title: String, evidence: String): Boolean {
            assertTrue(id.matches(Regex("promo\\.[a-z0-9_.]+")))
            assertTrue(evidence.length in 1..120)
            assertFalse("secret" in "$group$title$evidence$id")
            ids += id
            return id == off
        }
        override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
            skips[method.name] = intercept
        }
        override fun replaceArgs(method: Method, intercept: (Any?, List<Any?>) -> List<Any?>?) {
            edits[method.name] = intercept
        }
    }

    private fun install(changed: Boolean = false): Capture {
        val loader = object : ClassLoader() {
            override fun loadClass(name: String): Class<*> = when (name.removePrefix("com.netease.cloudmusic.")) {
                "module.ad.LoadingAdManager\$LoadingManager" -> if (changed) throw NoClassDefFoundError() else Host::class.java
                "module.ad.LoadingAdManager", "module.ad.b", "music.base.bridge.ad.a" -> Host::class.java
                "music.biz.search.manager.SearchAdManager" -> if (changed) Changed::class.java else Host::class.java
                else -> throw ClassNotFoundException(name)
            }
        }
        return Capture().also { installPromoSlim(loader, it) }
    }

    @Test fun onlyModifyColdRequestsAndPreserveBothSloganChoices() {
        val capture = install()
        assertEquals(setOf("V", "X"), capture.edits.keys)
        for (edit in capture.edits.values) {
            capture.off = null
            assertNull(edit(null, listOf(true, false)))
            capture.off = "promo.cold_request"
            capture.ids.clear()
            assertNull(edit(null, listOf(false, true)))
            assertNull(edit(null, listOf(true, null)))
            assertTrue(capture.ids.isEmpty())
            for (wait in listOf(true, false)) assertEquals(listOf(false, wait), edit(null, listOf(true, wait)))
        }
    }

    @Test fun optInIsIndependentAndNoQueryIsRecorded() {
        val capture = install()
        assertTrue(capture.ids.isEmpty())
        assertEquals(setOf("t", "J", "d", "j", "m"), capture.skips.keys)
        for ((name, skip) in capture.skips) {
            assertFalse(skip(null, listOf("secret")))
            capture.off = "promo.search_dialog"
            assertEquals(name == "d", skip(null, listOf("secret")))
            capture.off = null
        }
        assertEquals(5, capture.ids.distinct().size)
    }

    @Test fun missingManagerOrChangedReturnTypeDoesNotSuppressTheOtherBindings() {
        val capture = install(changed = true)
        assertTrue(capture.edits.isEmpty())
        assertEquals(setOf("t", "J", "j", "m"), capture.skips.keys)
    }
}
