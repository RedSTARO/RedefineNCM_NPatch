package com.redstar.redefinencm

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.FrameLayout
import android.widget.RelativeLayout
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowApplication

/** Exercise the real API 102 entry and callbacks, replacing only native hook dispatch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NcmModuleTest {
    private val hooks = mutableMapOf<Method, XposedInterface.Hooker>()
    private fun hook(name: String) = hooks.entries.single { it.key.name == name }.value

    // API 35 has three execStartActivity overloads. Require each once, while still
    // checking the exact set and count of lifecycle and session observers.
    private fun assertHooks(vararg observers: String, launchGuard: Boolean = true) {
        val launches = hooks.keys.filter { it.name == "execStartActivity" }.toSet()
        val expected = if (launchGuard) Instrumentation::class.java.declaredMethods
            .filter { it.name == "execStartActivity" }.toSet() else emptySet()
        assertEquals(expected, launches)
        assertEquals(observers.sorted(), (hooks.keys - launches).map { it.name }.sorted())
    }
    private val application = RuntimeEnvironment.getApplication()
    private var owner = HOST
    private val host = object : Application() {
        var registrations = 0
        var removals = 0
        init { attachBaseContext(application) }
        override fun getPackageName() = owner
        override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
            assertTrue(callback is HostRuntime)
            registrations++
        }
        override fun unregisterActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
            assertTrue(callback is HostRuntime)
            removals++
        }
    }

    class ForegroundActivity : Activity() {
        override fun getPackageName() = HOST
    }

    class Music {
        fun getFilterMusicId(): Long = error("Signature lookup must not invoke the model")
    }

    object Service {
        @JvmStatic fun getPlayingMusicInfo(): Music = error("Signature lookup must not invoke playback")
    }

    private inline fun <reified T> dispatch(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun load(version: Long = SUPPORTED_BUILD, failLocal: Boolean = false,
                     mainProcess: String = owner, process: String = mainProcess, playbackApi: Boolean = true,
                     framework: String = "test") {
        val loader = object : ClassLoader(NcmModuleTest::class.java.classLoader) {
            override fun loadClass(name: String): Class<*> {
                if (name == "$HOST_CODE.service.MainProcessPlayService") {
                    if (!playbackApi) throw ClassNotFoundException(name)
                    return Service::class.java
                }
                return super.loadClass(name)
            }
        }
        ShadowApplication.setProcessName(process)
        val declared = ApplicationInfo(application.applicationInfo).also {
            it.packageName = owner
            it.processName = mainProcess
        }
        shadowOf(application.packageManager).installPackage(PackageInfo().apply {
            packageName = owner
            longVersionCode = version
            applicationInfo = declared
        })
        val module = NcmModule()
        module.attachFramework(dispatch<XposedInterface> { name, args ->
            when (name) {
                "getModuleApplicationInfo" -> application.applicationInfo
                "getFrameworkName" -> framework
                "getFrameworkVersion" -> "test"
                "hook" -> {
                    val target = args.single() as Method
                    dispatch<XposedInterface.HookBuilder> { action, params ->
                        check(action == "intercept")
                        if (failLocal && target.name == "setActive") throw HookFailedError("unavailable")
                        assertNull(hooks.put(target, params.single() as XposedInterface.Hooker))
                        dispatch<XposedInterface.HookHandle> { event, _ ->
                            check(event == "unhook")
                            hooks.remove(target)
                            null
                        }
                    }
                }
                else -> error(name)
            }
        }, {})
        module.onModuleLoaded(dispatch<XposedModuleInterface.ModuleLoadedParam> { name, _ ->
            when (name) {
                "isSystemServer" -> false
                "getProcessName" -> process
                else -> error(name)
            }
        })
        repeat(2) {
            module.onPackageReady(dispatch<XposedModuleInterface.PackageReadyParam> { name, _ ->
                when (name) {
                    "getPackageName" -> owner
                    "getApplicationInfo" -> declared
                    "getClassLoader" -> loader
                    "isFirstPackage" -> true
                    else -> error(name)
                }
            })
        }
    }

    private fun create(proceed: () -> Any?) = hook("callApplicationOnCreate").intercept(
        dispatch<XposedInterface.Chain> { action, args ->
            when (action) {
                "getArg" -> { assertEquals(0, args.single()); host }
                "proceed" -> proceed()
                else -> error(action)
            }
        }
    )

    @Test fun installsSessionObserversBeforeCreateAndRuntimeOnceAfterSuccess() {
        load()
        var calls = 0
        val result = Any()
        assertSame(result, create {
            calls++
            assertHooks("newApplication", "callApplicationOnCreate", "release", "setActive")
            assertEquals(0, host.registrations)
            result
        })
        assertEquals(1, calls)
        assertEquals(1, host.registrations)
        assertHooks("newApplication", "callApplicationOnCreate", "release", "setActive",
            "callActivityOnResume", "callActivityOnNewIntent")
        create { null }
        assertEquals(1, host.registrations)
    }

    @Test fun hookErrorRollsBackLocalObserversButDoesNotPreventStartup() {
        load(failLocal = true)
        var calls = 0
        create { calls++; null }
        assertEquals(1, calls)
        assertHooks("newApplication", "callApplicationOnCreate", "callActivityOnResume", "callActivityOnNewIntent")
        assertEquals(1, host.registrations)
    }

    @Test fun followsTheActualApplicationOnlyAfterResumeAndOnlyOnce() {
        load()
        create { null }
        val controller = Robolectric.buildActivity(ForegroundActivity::class.java).setup()
        try {
            val activity = controller.get()
            val result = Any()
            var calls = 0
            fun resume(proceed: () -> Any?) = hook("callActivityOnResume").intercept(
                dispatch<XposedInterface.Chain> { action, args ->
                    when (action) {
                        "getArg" -> { assertEquals(0, args.single()); activity }
                        "proceed" -> { calls++; proceed() }
                        else -> error(action)
                    }
                }
            )
            val failure = IllegalStateException("activity error")
            assertSame(failure, assertThrows(IllegalStateException::class.java) { resume { throw failure } })
            assertEquals(0, host.removals)
            repeat(2) { assertSame(result, resume { result }) }
            assertEquals(3, calls)
            assertEquals(1, host.removals)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun anotherVersionCanObserveTheUiWithoutAssumingItsLayout() {
        load(SUPPORTED_BUILD + 1)
        assertEquals(42, create { 42 })
        assertHooks("newApplication", "callApplicationOnCreate", "release", "setActive",
            "callActivityOnResume", "callActivityOnNewIntent")
        assertEquals(1, host.registrations)
    }

    @Test fun renamedApplicationWithDeclaredMainProcessOnlyGetsUiAndMediaObservers() {
        owner = "example.music"
        load(88L, mainProcess = "example.player")
        assertHooks("callApplicationOnCreate", launchGuard = BuildConfig.HARD_SLIM)
        create { null }
        assertHooks("callApplicationOnCreate", "callActivityOnResume", "callActivityOnNewIntent", "release", "setActive")
        assertEquals(1, host.registrations)
    }

    @Test fun originalPackageCanRegisterStartupCompatibilityInNPatch() {
        owner = HOST_CODE
        load(framework = "NPatch")
        assertHooks("newApplication", "callApplicationOnCreate", launchGuard = BuildConfig.HARD_SLIM)
    }

    @Test fun originalPackageUnderAnotherFrameworkOnlyGetsUiAndMediaObservers() {
        owner = HOST_CODE
        load()
        assertHooks("callApplicationOnCreate", launchGuard = BuildConfig.HARD_SLIM)
    }

    @Test fun secondaryProcessRegistersNothing() {
        load(process = "$HOST:secondary")
        assertTrue(hooks.isEmpty())
    }

    @Test fun unrelatedApplicationEvenWithMatchingPackageRegistersNothing() {
        load(playbackApi = false)
        assertTrue(hooks.isEmpty())
    }

    @Test fun delayedStandalonePlayerOnlyMountsOnTheResumedWindow() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().windowFocusChanged(true)
        val activity = controller.get()
        val runtime = HostRuntime(application, activity.resources, ProcessSessions())
        // No media discovery even if the layout becomes a player later in this test.
        Options(player = false).save(activity)
        val front = HostRuntime::class.java.getDeclaredField("front").apply { isAccessible = true }
        val content = FrameLayout(activity)
        val root = RelativeLayout(activity).apply {
            id = 0x7f0929e9
            addView(RelativeLayout(activity).apply { id = 0x7f092a36 })
        }
        try {
            content.addView(root)
            activity.setContentView(content)
            runtime.onActivityResumed(activity)
            assertNull(surfaceFor(activity))
            assertNull(front.get(runtime))
            runtime.onActivityPaused(activity)
            content.removeView(root)
            activity.setContentView(root)
            activity.window.decorView.viewTreeObserver.dispatchOnGlobalLayout()
            assertNull(front.get(runtime))
            activity.setContentView(content)
            runtime.onActivityResumed(activity)
            assertNull(front.get(runtime))
            activity.setContentView(root)
            activity.window.decorView.viewTreeObserver.dispatchOnGlobalLayout()
            assertEquals(SurfaceKind.PLAYER, surfaceFor(activity))
            assertFalse((front.get(runtime) as HostSurface).needsSession)
        } finally {
            runtime.onActivityDestroyed(activity)
            Options().save(activity)
            controller.pause().stop().destroy()
        }
    }

    @Test fun applicationFailureIsNotSwallowedOrRetried() {
        load()
        val failure = IllegalStateException("host")
        var calls = 0
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            create { calls++; throw failure }
        })
        assertEquals(1, calls)
        assertEquals(0, host.registrations)
    }
}
