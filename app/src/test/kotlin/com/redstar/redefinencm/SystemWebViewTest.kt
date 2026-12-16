package com.redstar.redefinencm

import android.content.Context
import android.webkit.WebView
import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemWebViewTest {
    class HostWeb(context: Context) : WebView(context)
    open class StartTask
    class ModeTask : StartTask() { fun init() = Unit }
    class WrongTask : StartTask() { fun init() = true }
    interface Payload
    class Ad : Payload
    class Other : Payload
    class Pool {
        fun b(): HostWeb? = null
        companion object {
            @JvmStatic fun o(context: Context, data: Payload) = Unit
        }
    }
    class UnrelatedPool {
        fun b(): String = ""
        companion object {
            @JvmStatic fun o(context: Context, data: Payload) = Unit
        }
    }

    private val types = mutableMapOf<String, Class<*>>(
        "$HOST_CODE.ui.NeteaseMusicWebView" to HostWeb::class.java,
        "$HOST_CODE.process.task.main.createproxy.PreloadPlayerUiModeWebviewTask" to ModeTask::class.java,
        "$HOST_CODE.process.task.main.AbsMainActivityStartTask" to StartTask::class.java,
        "v40.l0" to Pool::class.java, "o20.g1" to Payload::class.java,
        "$HOST_CODE.module.ad.meta.AdInfo" to Ad::class.java,
    )
    private val hooks = mutableMapOf<Method, (Any?, List<Any?>) -> Boolean>()
    private val seen = mutableListOf<String>()
    private val disabled = mutableSetOf<String>()
    private fun install() {
        val loader = object : ClassLoader() {
            override fun loadClass(name: String) = types[name] ?: throw ClassNotFoundException(name)
        }
        installSystemWebView(loader, object : SlimGates {
            override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
                hooks[method] = intercept
            }
            override fun blocked(id: String, group: String, title: String, evidence: String): Boolean {
                seen += id
                return id in disabled
            }
        })
    }

    @Test fun onlyRealAttemptsRecordAndTheTwoPreloadsAreIndependent() {
        install()
        val init = ModeTask::class.java.getDeclaredMethod("init")
        val ad = Pool::class.java.getDeclaredMethod("o", Context::class.java, Payload::class.java)
        assertEquals(setOf(init, ad), hooks.keys)
        val preload = hooks.getValue(ad)
        val mode = hooks.getValue(init)
        val context = RuntimeEnvironment.getApplication()
        assertFalse(preload(null, listOf(null, Ad())))
        assertFalse(preload(null, listOf(context, Other())))
        assertTrue(seen.isEmpty())
        assertFalse(preload(null, listOf(context, Ad())))
        assertFalse(mode(ModeTask(), emptyList()))
        assertEquals(listOf("web.ad_preload", "web.player_mode_preload"), seen)
        disabled += "web.player_mode_preload"
        assertTrue(mode(ModeTask(), emptyList()))
        assertFalse(preload(null, listOf(context, Ad())))
        disabled.clear()
        disabled += "web.ad_preload"
        assertTrue(preload(null, listOf(context, Ad())))
        assertFalse(mode(ModeTask(), emptyList()))
    }

    @Test fun wrongOrMissingSignaturesDoNotInstallUnrelatedHooks() {
        types["v40.l0"] = UnrelatedPool::class.java
        install()
        assertEquals(listOf("init"), hooks.keys.map { it.name })
        hooks.clear()
        types["$HOST_CODE.process.task.main.createproxy.PreloadPlayerUiModeWebviewTask"] = WrongTask::class.java
        install()
        assertTrue(hooks.isEmpty())
        types.remove("v40.l0")
        types.remove("$HOST_CODE.ui.NeteaseMusicWebView")
        install()
        assertTrue(hooks.isEmpty())
    }
}
