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

// Android grants the renamed application its own UID. Its classes still come from the original APK.
internal const val HOST = "com.redstar.redefinencm.music"
internal const val HOST_CODE = "com.netease.cloudmusic"
internal const val TAG = "RedefineNCM"

internal fun inScope(process: String?, packageName: String, firstPackage: Boolean) =
    firstPackage && process == HOST && packageName == HOST

class NcmModule : XposedModule() {
    private var process: String? = null
    private var registered = false
    private var installed = false
    private val local = ProcessSessions()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        if (!param.isSystemServer) process = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (registered || !inScope(process, param.packageName, param.isFirstPackage)) return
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

    private fun install() {
        val method = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        hook(method).intercept { chain ->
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
