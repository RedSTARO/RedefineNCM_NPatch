package com.redstar.redefinencm

import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test

@Suppress("UNUSED_PARAMETER", "unused")
class EngineChoicesTest {
    private class Scene {
        fun setNeBeautyEnable(on: Boolean) {}
        fun startNeEngine() {}
        fun checkNeLicence() = true
        fun stop() {}
        fun release(all: Boolean) {}
        fun start(source: Scene) {}
        fun start(source: String) {}
        fun cleanupSession(id: String) {}
        fun createSession(id: String, sdk: String, biz: String, engine: Int) {}
        fun setupSession(id: String, channel: String, user: String, anchor: String) {}
        fun joinChannel(id: String, channel: String) {}
        private fun x2(token: Scene) {}
        fun E(listener: Scene, mode: Scene, channel: Scene) {}
        fun n0(type: Int, listener: Scene, channel: Scene) {}
    }

    private class Recorder : SlimGates {
        val disabled = mutableSetOf<Int>()
        val before = mutableMapOf<String, (Any?, List<Any?>) -> Boolean>()
        val overrides = mutableMapOf<String, (Any?, List<Any?>) -> Any?>()
        override fun off(number: Int) = number in disabled
        override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
            if (method.name == "start") assertEquals(Scene::class.java, method.parameterTypes.single())
            before[method.name] = intercept
        }
        override fun override(method: Method, intercept: (Any?, List<Any?>) -> Any?) {
            overrides[method.name] = intercept
        }
    }

    private fun install(missing: String? = null): Recorder {
        val loader = object : ClassLoader() {
            override fun loadClass(name: String): Class<*> {
                if (name == missing) throw NoClassDefFoundError(name)
                check(name.startsWith("com.netease.play.") || name.startsWith("$HOST_CODE.media.record.widget.") ||
                    name in setOf("wm3.g", "fv.c", "fv.f", "fv.s"))
                return Scene::class.java
            }
        }
        return Recorder().also { installEngineChoices(loader, it) }
    }

    @Test fun onlyNewSessionsAreAffectedAndSwitchesAreIndependent() {
        val gates = install()
        val rtc = setOf("start", "createSession", "setupSession", "joinChannel", "x2")
        assertEquals(rtc + setOf("startNeEngine", "n0"), gates.before.keys)
        val image = gates.overrides.getValue("checkNeLicence")
        val camera = gates.before.getValue("startNeEngine")
        gates.disabled.add(52)
        assertEquals(false, image(null, emptyList()))
        assertTrue(camera(null, emptyList()))
        rtc.forEach { assertFalse(gates.before.getValue(it)(null, emptyList())) }
        gates.disabled.remove(52)
        gates.disabled.add(53)
        assertNull(image(null, emptyList()))
        assertFalse(camera(null, emptyList()))
        rtc.forEach { assertTrue(gates.before.getValue(it)(null, emptyList())) }
        val switch = gates.before.getValue("n0")
        for (type in 0..4) assertEquals(type in 2..3, switch(null, listOf(type, null, null)))
        assertFalse(switch(null, emptyList()))
        gates.disabled.clear()
        assertFalse(switch(null, listOf(2, null, null)))
        rtc.forEach { assertFalse(gates.before.getValue(it)(null, emptyList())) }
    }

    @Test fun missingLiveDependencyOnlyDisablesThatScene() {
        val gates = install("com.netease.play.player.agora.b")
        assertFalse("start" in gates.before)
        assertTrue("createSession" in gates.before)
        assertTrue("startNeEngine" in gates.before)
    }
}
