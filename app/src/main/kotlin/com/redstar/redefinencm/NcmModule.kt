package com.redstar.redefinencm

import android.app.Application
import android.app.Instrumentation
import android.media.session.MediaSession
import android.os.Build
import android.os.Process
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.error.XposedFrameworkError
import java.io.File
import java.io.RandomAccessFile

// Android grants the renamed application its own UID. Its classes still come from the original APK.
internal const val HOST = "com.redstar.redefinencm.music"
internal const val HOST_CODE = "com.netease.cloudmusic"
internal const val TAG = "RedefineNCM"

// 9.6.43 libnesec copies this instruction sequence into an anonymous page and runs it as the
// process-exit thunk (both synchronously and as a delayed watchdog thread). Returning directly
// from the copied entry avoids the exit without changing the rest of the protected library.
private const val LIB_NESEC_EXIT_TEMPLATE_OFFSET = 0x1e4c6L
private val LIB_NESEC_EXIT_TEMPLATE_PREFIX = byteArrayOf(
    0xff.toByte(), 0x83.toByte(), 0x00, 0xd1.toByte(), 0xfe.toByte(), 0x03, 0x00, 0xf9.toByte()
)
private val RETURN_INSTRUCTION = byteArrayOf(0xc0.toByte(), 0x03, 0x5f, 0xd6.toByte())

internal fun inScope(process: String?, packageName: String, firstPackage: Boolean) =
    firstPackage && process == HOST && packageName == HOST

class NcmModule : XposedModule() {
    private var process: String? = null
    private var registered = false
    private var installed = false
    private var hostHooked = false
    private val local = ProcessSessions()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        if (!param.isSystemServer) process = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (registered || !inScope(process, param.packageName, param.isFirstPackage)) return
        optional("NIS compatibility") { hookNewApplication() }
        optional("Application lifecycle") { install() }
    }

    // API 102 reports registration failures as Error, not Exception. Only isolate failures in
    // our code. The host method and its exceptions always pass through exactly once.
    private inline fun <T> optional(operation: String, block: () -> T): T? {
        return try {
            block()
        } catch (error: Throwable) {
            if (error !is Exception && error !is LinkageError && error !is XposedFrameworkError) throw error
            Log.w(TAG, "$operation unavailable: ${error.javaClass.simpleName}")
            null
        }
    }

    private fun hookNewApplication() {
        val candidates = Instrumentation::class.java.methods
            .filter { it.name == "newApplication" }
        // LoadedApk calls this overload on Android; keep the other overload as a fallback.
        val methods = candidates.filter { it.parameterTypes.firstOrNull() == ClassLoader::class.java }
            .ifEmpty { candidates }
        for (method in methods) {
            try {
                hook(method).intercept { chain ->
                    try {
                        val loader = when (val first = chain.getArg(0)) {
                            is ClassLoader -> first
                            is Class<*> -> first.classLoader
                            else -> null
                        }
                        if (loader != null) hookHostSecurity(loader)
                    } catch (error: Throwable) {
                        Log.w(TAG, "NIS host lookup failed: ${error.javaClass.simpleName}")
                    }
                    chain.proceed()
                }
            } catch (error: Throwable) {
                Log.w(TAG, "newApplication hook unavailable: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun hookHostSecurity(loader: ClassLoader) {
        if (hostHooked) return
        hostHooked = true
        try {
            val dialog = Class.forName("com.netease.nis.wrapper.NEDialog", false, loader)
            for (method in dialog.declaredMethods) {
                if (method.name !in setOf("exitApp", "showRiskMessage", "showProbation", "showDialog", "showToast")) {
                    continue
                }
                try {
                    hook(method).intercept { chain ->
                        Log.d(TAG, "Suppressed NIS dialog exit: ${method.name}")
                        if (method.name == "exitApp") true else null
                    }
                } catch (error: Throwable) {
                    Log.w(TAG, "NIS dialog hook unavailable: ${method.name}")
                }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "NIS dialog class unavailable: ${error.javaClass.simpleName}")
        }
        try {
            val jni = Class.forName("com.netease.nis.wrapper.MyJni", false, loader)
            val load = jni.getDeclaredMethod("load", Application::class.java, String::class.java)
            hook(load).intercept { chain ->
                neutralizeLibnesecExitTemplate()
                chain.proceed()
            }
            Log.i(TAG, "NIS compatibility hooks installed")
        } catch (error: Throwable) {
            Log.w(TAG, "NIS JNI hook unavailable: ${error.javaClass.simpleName}")
        }
    }

    private fun neutralizeLibnesecExitTemplate() {
        try {
            var base = 0L
            for (line in File("/proc/self/maps").readLines()) {
                if (!line.contains("libnesec.so") || !line.contains("r-xp")) continue
                val parts = line.split(Regex("\\s+"))
                if (parts.size >= 3 && parts[2] == "00000000") {
                    base = parts[0].substringBefore("-").toLong(16)
                    break
                }
            }
            if (base == 0L) {
                Log.w(TAG, "NIS exit template mapping not found")
                return
            }
            val address = base + LIB_NESEC_EXIT_TEMPLATE_OFFSET
            RandomAccessFile("/proc/self/mem", "rw").use { memory ->
                memory.seek(address)
                val current = ByteArray(LIB_NESEC_EXIT_TEMPLATE_PREFIX.size)
                memory.readFully(current)
                if (!current.contentEquals(LIB_NESEC_EXIT_TEMPLATE_PREFIX)) {
                    Log.w(TAG, "Unexpected NIS exit template; not patched")
                    return
                }
                memory.seek(address)
                memory.write(RETURN_INSTRUCTION)
                Log.i(TAG, "NIS exit template neutralized")
            }
        } catch (error: Throwable) {
            Log.w(TAG, "NIS exit template patch failed: ${error.javaClass.simpleName}")
        }
    }

    private fun install() {
        val method = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        hook(method).intercept { chain ->
            Log.d(TAG, "Application creation callback entered")
            val app = chain.getArg(0) as? Application
            val info = optional("Host version") {
                if (!installed && app != null && app.packageName == HOST && Application.getProcessName() == HOST) {
                    app.packageManager.getPackageInfo(HOST, 0).takeIf { it.longVersionCode == SUPPORTED_BUILD }
                } else null
            }
            // The service can activate the session inside Application.onCreate. Observe the
            // public lifecycle before it runs; don't rely on media notification visibility.
            if (info != null) optional("Local sessions") { observeLocalSessions() }
            // Never swallow the host's own failure or invoke the original method twice.
            val result = chain.proceed()
            if (info != null && app != null && !installed) {
                optional("Module UI") {
                    val resources = app.packageManager.getResourcesForApplication(moduleApplicationInfo)
                    check(resources.getResourcePackageName(R.string.module_description) == BuildConfig.APPLICATION_ID)
                    app.registerActivityLifecycleCallbacks(HostRuntime(app, resources, info.longVersionCode, local))
                    installed = true
                    Log.i(TAG, "module=${BuildConfig.VERSION_NAME} host=${info.versionName}/${info.longVersionCode} " +
                        "target=${app.applicationInfo.targetSdkVersion} sdk=${Build.VERSION.SDK_INT} " +
                        "process64=${Process.is64Bit()} framework=$frameworkName/$frameworkVersion")
                }
            }
            result
        }
        registered = true
        Log.d(TAG, "Application lifecycle observer registered")
    }

    private fun observeLocalSessions() {
        val type = MediaSession::class.java
        val release = hook(type.getMethod("release")).intercept { chain ->
            val result = chain.proceed()
            optional("Session removal") { (chain.thisObject as? MediaSession)?.let { local.update(it, false) } }
            result
        }
        try {
            hook(type.getMethod("setActive", Boolean::class.javaPrimitiveType)).intercept { chain ->
                val result = chain.proceed()
                optional("Session state") {
                    (chain.thisObject as? MediaSession)?.let { local.update(it, it.isActive) }
                }
                result
            }
        } catch (error: Throwable) {
            release.unhook()
            throw error
        }
    }
}
