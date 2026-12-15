package com.redstar.redefinencm

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowApplication

/** Exercise the real API 102 entry and callbacks, replacing only native hook dispatch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NcmModuleTest {
    private val hooks = mutableMapOf<String, XposedInterface.Hooker>()
    private val application = RuntimeEnvironment.getApplication()
    private val host = object : Application() {
        var registrations = 0
        init { attachBaseContext(application) }
        override fun getPackageName() = HOST
        override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
            assertTrue(callback is HostRuntime)
            registrations++
        }
    }

    private inline fun <reified T> dispatch(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun load(version: Long = SUPPORTED_BUILD, failLocal: Boolean = false) {
        ShadowApplication.setProcessName(HOST)
        shadowOf(application.packageManager).installPackage(PackageInfo().apply {
            packageName = HOST
            longVersionCode = version
            applicationInfo = ApplicationInfo(application.applicationInfo).also { it.packageName = HOST }
        })
        val module = NcmModule()
        module.attachFramework(dispatch<XposedInterface> { name, args ->
            when (name) {
                "getModuleApplicationInfo" -> application.applicationInfo
                "getFrameworkName", "getFrameworkVersion" -> "test"
                "hook" -> {
                    val target = (args.single() as Method).name
                    dispatch<XposedInterface.HookBuilder> { action, params ->
                        check(action == "intercept")
                        if (failLocal && target == "setActive") throw HookFailedError("unavailable")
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
                "getProcessName" -> HOST
                else -> error(name)
            }
        })
        repeat(2) {
            module.onPackageReady(dispatch<XposedModuleInterface.PackageReadyParam> { name, _ ->
                when (name) {
                    "getPackageName" -> HOST
                    "isFirstPackage" -> true
                    else -> error(name)
                }
            })
        }
    }

    private fun create(proceed: () -> Any?) = hooks.getValue("callApplicationOnCreate").intercept(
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
            assertEquals(setOf("newApplication", "callApplicationOnCreate", "release", "setActive"), hooks.keys)
            assertEquals(0, host.registrations)
            result
        })
        assertEquals(1, calls)
        assertEquals(1, host.registrations)
        create { null }
        assertEquals(1, host.registrations)
    }

    @Test fun hookErrorRollsBackLocalObserversButDoesNotPreventStartup() {
        load(failLocal = true)
        var calls = 0
        create { calls++; null }
        assertEquals(1, calls)
        assertEquals(setOf("newApplication", "callApplicationOnCreate"), hooks.keys)
        assertEquals(1, host.registrations)
    }

    @Test fun unsupportedVersionDoesNotObserveOrMount() {
        load(SUPPORTED_BUILD + 1)
        assertEquals(42, create { 42 })
        assertEquals(setOf("newApplication", "callApplicationOnCreate"), hooks.keys)
        assertEquals(0, host.registrations)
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
