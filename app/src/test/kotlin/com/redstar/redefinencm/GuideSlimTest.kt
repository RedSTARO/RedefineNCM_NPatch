package com.redstar.redefinencm

import android.content.Context
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@Suppress("UNUSED_PARAMETER")
class GuideSlimTest {
    class Hint(val template: Template?)
    class Template(view: String, val templateType: String = "2") {
        val extraJSON = JSONObject().put("viewType", view)
    }
    class Dispatch {
        fun w(context: Context, scene: String, hints: ArrayList<Hint>, ref: WeakReference<*>,
              first: Boolean, second: Boolean, source: String) = hints
    }
    class Comments { fun w() = true }
    class AdView
    class Manager { fun setExtraParams(view: AdView, parameters: String?) {} }
    class BarMeta
    class Bar {
        fun initSearchDataFromCacheByHost() {}
        fun checkIfRefresh(meta: BarMeta?) {}
        fun refreshHotSearchDataFromApi() = BarMeta()
    }
    class Suggestions { var keywords: List<String> = listOf("old") }
    object Request {
        @JvmStatic fun c(query: String?, count: Int?, type: String?, last: String?) = Suggestions()
    }
    private val aliases = mapOf(
        "Hint" to Hint::class.java, "HintTemplate" to Template::class.java, "n" to Dispatch::class.java,
        "PlayerCommentGuideController" to Comments::class.java, "RNSearchAdView" to AdView::class.java,
        "RNSearchAdViewManger" to Manager::class.java, "SearchBar" to Bar::class.java,
        "SearchBarMeta" to BarMeta::class.java, "SearchGuideArray" to Suggestions::class.java,
        "b" to Request::class.java,
    )
    private class Probe : SlimGates {
        val disabled = mutableSetOf<String>()
        val seen = mutableSetOf<String>()
        val before = mutableMapOf<String, (Any?, List<Any?>) -> Boolean>()
        val overrideCalls = mutableMapOf<String, (Any?, List<Any?>) -> Any?>()
        lateinit var filter: (Any?, List<Any?>) -> List<Any?>?
        override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
            before[method.name] = intercept
        }
        override fun override(method: Method, intercept: (Any?, List<Any?>) -> Any?) {
            overrideCalls[method.name] = intercept
        }
        override fun replaceArgs(method: Method, intercept: (Any?, List<Any?>) -> List<Any?>?) {
            filter = intercept
        }
        override fun blocked(id: String, group: String, title: String, evidence: String): Boolean {
            assertFalse(evidence.contains("personal"))
            seen.add(id)
            return id in disabled
        }
    }
    private fun install(classes: Map<String, Class<*>> = aliases): Probe {
        val loader = object : ClassLoader() {
            override fun loadClass(name: String): Class<*> =
                classes[name.substringAfterLast('.')] ?: throw ClassNotFoundException(name)
        }
        return Probe().also { installGuideSlim(loader, it) }
    }

    @Test fun filterOnlyExactCustomTemplatesBeforeMergingWithoutMutatingHostData() {
        val gates = install()
        val keep = listOf(Hint(null), Hint(Template("PlayerAIDJSwitchView")),
            Hint(Template("PlayerShareBubbleView", "1")), Hint(Template("personal")),
            Hint(Template("NormalToast")), Hint(Template("PlayerTopRightDSLBubbleView")))
        val share = Hint(Template("PlayerShareBubbleView"))
        val source = ArrayList(keep).apply { add(1, share); add(share) }
        val args = listOf(null, "personal", source, null, false, false, "personal")
        assertNull(gates.filter(null, args))
        assertEquals(setOf("player.share_bubble", "player.top_right_bubble"), gates.seen)
        gates.disabled += "player.share_bubble"
        assertEquals(keep, gates.filter(null, args)!![2])
        assertEquals(keep.size + 2, source.size)
        assertEquals(emptyList<Hint>(), gates.filter(null, listOf(null, null, arrayListOf(share)))!![2])
        gates.disabled.clear()
        assertNull(gates.filter(null, args))
    }

    @Test fun independentSearchAndCommentActionsStillWorkWithoutHintClasses() {
        val gates = install(aliases - "Hint")
        val bind = gates.before.getValue("setExtraParams")
        val comments = gates.overrideCalls.getValue("w")
        val words = gates.overrideCalls.getValue("c")
        assertNull(words(null, listOf("personal")))
        assertNull(comments(null, emptyList()))
        assertFalse(bind(null, listOf(AdView(), "personal")))
        gates.disabled += setOf("search.start_ad", "player.comment_guide", "search.bar_keyword")
        assertFalse(bind(null, listOf(AdView(), null)))
        assertTrue(bind(null, listOf(AdView(), "personal")))
        assertEquals(false, comments(null, emptyList()))
        assertTrue(gates.before.getValue("checkIfRefresh")(null, listOf(null)))
        assertTrue(gates.before.getValue("initSearchDataFromCacheByHost")(null, emptyList()))
        assertNull(words(null, listOf("personal")))
        gates.disabled += "search.keyword_list"
        val first = words(null, emptyList()) as Suggestions
        assertTrue(first.keywords.isEmpty())
        assertNotSame(first, words(null, emptyList()))
    }
}
