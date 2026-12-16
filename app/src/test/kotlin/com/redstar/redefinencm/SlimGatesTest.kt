package com.redstar.redefinencm

import android.app.Activity
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.redstar.redefinencm.ui.ModuleSettings
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h844dp-port-mdpi")
class SlimGatesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = SlimStore(context)
    private val hooks = mutableMapOf<String, XposedInterface.Hooker>()
    private val gates = HookGates(store) { method, hook -> hooks[method.name] = hook }

    class Host {
        fun load() = Unit
        fun request(show: Boolean, text: String) = if (show) text else ""
        fun enabled() = true
        fun list() = listOf("music", "video")
    }

    private fun invoke(name: String, args: List<Any?> = emptyList(), body: (List<Any?>) -> Any?): Any? {
        val type = XposedInterface.Chain::class.java
        val chain = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, params ->
            when (method.name) {
                "getArgs" -> args
                "getThisObject" -> null
                "proceed" -> body((params?.singleOrNull() as? Array<*>)?.toList() ?: args)
                else -> error(method.name)
            }
        } as XposedInterface.Chain
        return hooks.getValue(name).intercept(chain)
    }

    @Test fun switchesPersistSeparatelyAndHistoryIsNotPresentedAsFresh() {
        assertTrue(store.entries.value.isEmpty())
        fun hit(target: SlimStore) = target.record("home.live", "首页", "直播推荐", "模块：HOME_LIVE")
        assertFalse(hit(store))
        store.setBlocked("home.live", true)
        assertTrue(hit(store))
        assertFalse(store.record("home.video", "首页", "视频", "视频推荐"))
        assertFalse(store.record("home.bad/id", "首页", "坏键", "x"))
        val restarted = SlimStore(context)
        assertEquals(2, restarted.entries.value.size)
        assertFalse(restarted.entries.value.any { it.seen })
        assertTrue(hit(restarted))
        val entry = restarted.entries.value.single { it.seen }
        assertTrue(entry.matches("直播 home-live"))
        assertFalse(entry.matches("视频"))
        restarted.reset()
        assertFalse(hit(SlimStore(context)))
    }

    @Test fun skipsBeforeLoadNotAfterAndDoesNotReplayExceptions() {
        gates.before(Host::class.java.getMethod("load")) { _, _ -> gates.blocked("home.live", "首页", "直播", "LIVE") }
        var calls = 0
        fun run() = invoke("load") { calls++; null }
        run()
        store.setBlocked("home.live", true)
        run()
        assertEquals(1, calls)
        store.setBlocked("home.live", false)
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invoke("load") { calls++; throw failure }
        })
        assertEquals(2, calls)
    }

    @Test fun signatureAndFailureGuardsPreserveOriginalCall() {
        val host = Host::class.java
        gates.override(host.getMethod("enabled")) { _, _ -> false }
        assertEquals(false, invoke("enabled") { error("should not run") })
        var replacement: List<Any?>? = listOf(false, "music")
        gates.replaceArgs(host.getMethod("request", Boolean::class.javaPrimitiveType, String::class.java)) { _, _ -> replacement }
        val args = listOf(true, "music")
        assertEquals(replacement, invoke("request", args) { it })
        replacement = listOf("wrong", "music")
        assertSame(args, invoke("request", args) { it })
        gates.filterResult(host.getMethod("list")) { error("bad adapter") }
        val data = Host().list()
        assertSame(data, invoke("list") { data })
    }

    @Test fun settingsRowHasASingleSwitchAndUpdatesTheActualGate() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup().windowFocusChanged(true)
        val activity = owner.get()
        store.record("home.live", "首页", "直播推荐", "模块：LIVE")
        val layer = ModuleLayer(activity, activity.resources) { throw it }
        try {
            layer.render { ModuleSettings(Options(), {}, {}, null, slim = store, showSlim = true) }
            activity.setContentView(layer.view)
            val compose = layer.view
            fun size(px: Int) = android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY)
            compose.measure(size(390), size(844))
            compose.layout(0, 0, 390, 844)
            val tree = (compose.getChildAt(0) as RootForTest).semanticsOwner.rootSemanticsNode
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val row = nodes(tree).single { it.config.getOrNull(SemanticsProperties.ToggleableState) != null }
            assertTrue(row.config[SemanticsActions.OnClick].action!!.invoke())
            assertTrue(store.record("home.live", "首页", "直播推荐", "模块：LIVE"))
        } finally { layer.close(); owner.pause().stop().destroy() }
    }
}
