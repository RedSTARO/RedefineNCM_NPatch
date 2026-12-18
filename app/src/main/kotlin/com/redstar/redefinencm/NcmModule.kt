package com.redstar.redefinencm

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.pm.PackageManager
import android.media.session.MediaSession
import android.os.Build
import android.os.Process
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.error.XposedFrameworkError

// These IDs and the build number bound startup compatibility, not UI or session discovery.
internal const val HOST = "com.redstar.redefinencm.music"
internal const val SUPPORTED_BUILD = 9_006_043L
internal const val HOST_CODE = "com.netease.cloudmusic"
internal const val TAG = "RedefineNCM"

internal fun inScope(process: String?, packageName: String, firstPackage: Boolean, mainProcess: String? = null) =
    firstPackage && packageName.isNotBlank() && process == (mainProcess?.takeIf { it.isNotBlank() } ?: packageName)

// A matching process alone is not sufficient: do not hook unrelated applications. Resolve
// signatures without initializing the host service or invoking any of its business methods.
private fun hasPlaybackApi(loader: ClassLoader): Boolean {
    val service = loader.loadClass("$HOST_CODE.service.MainProcessPlayService")
    val current = service.getMethod("getPlayingMusicInfo")
    return java.lang.reflect.Modifier.isStatic(current.modifiers) &&
        current.returnType.getMethod("getFilterMusicId").returnType == Long::class.javaPrimitiveType
}

class NcmModule : XposedModule() {
    private var process: String? = null
    private var registered = false
    private var installed = false
    private var slimStore: SlimStore? = null
    private var hostHooked = false
    private val local = ProcessSessions()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        if (!param.isSystemServer) process = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (registered || process == null || !param.isFirstPackage) return
        val owner = param.packageName
        val info = optional("Application identity") { param.applicationInfo } ?: return
        if (info.packageName != owner || !inScope(process, owner, true, info.processName)) return
        val loader = optional("Host loader") { param.classLoader } ?: return
        // Some builds only expose the application or the native UI before Application.onCreate.
        if (optional("Playback API") { hasPlaybackApi(loader) } != true &&
            optional("Music application") {
                Application::class.java.isAssignableFrom(loader.loadClass("$HOST_CODE.CloudMusicApplication"))
            } != true && optional("Native playback UI") {
                android.view.ViewGroup::class.java.isAssignableFrom(loader.loadClass("$HOST_CODE.ui.PlayerContainerRelativeLayout")) &&
                    android.widget.TextView::class.java.isAssignableFrom(loader.loadClass("$HOST_CODE.ui.PlayerPageMarqueeTextView"))
            } != true) return
        if (process == owner && (owner == HOST || owner == HOST_CODE)) optional("NIS compatibility") {
            if (owner == HOST || frameworkName == "NPatch") hookNewApplication(owner)
        }
        if (BuildConfig.HARD_SLIM) optional("Stripped activities") {
            installHardWebLaunchGuard(owner) { method, interceptor ->
                optional("Activity launch guard") { hook(method).intercept(interceptor) }
            }
        }
        optional("Application lifecycle") { install(owner) }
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

    private fun hookNewApplication(owner: String) {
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
                        val context = chain.getArg(method.parameterCount - 1) as? Context
                        if (loader != null && context?.packageName == owner) {
                            val originalId = owner == HOST_CODE
                            val flags = if (originalId) PackageManager.GET_META_DATA else 0
                            val info = context.packageManager.getPackageInfo(owner, flags)
                            // The same ID may belong to an unmodified installation. Only use its
                            // startup compatibility path when the installed manifest is patched.
                            if (info.longVersionCode == SUPPORTED_BUILD &&
                                (!originalId || !info.applicationInfo?.metaData?.getString("npatch").isNullOrBlank())) {
                                hookHostSecurity(loader)
                            }
                        }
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
            val nisApplication = Class.forName("com.netease.nis.wrapper.MyApplication", false, loader)
            var hooked = 0
            for (type in listOf(jni, nisApplication)) {
                for (method in type.declaredMethods) {
                    if (!java.lang.reflect.Modifier.isNative(method.modifiers)) continue
                    try {
                        hook(method).intercept { chain ->
                            Log.d(TAG, "Bypassed NIS JNI ${type.simpleName}.${method.name}")
                            when {
                                method.name == "cl" -> chain.getArg(0)
                                method.name == "load" -> {
                                    prepareHostApplication(loader, nisApplication)
                                    true
                                }
                                method.name == "ra" -> {
                                    val context = chain.getArg(0) as? Context
                                    val application = chain.getArg(1) as? Application
                                    if (context != null && application != null) {
                                        attachInnerApplication(context, application)
                                        true
                                    } else false
                                }
                                method.returnType == Boolean::class.javaPrimitiveType -> false
                                method.returnType == String::class.java -> ""
                                else -> null
                            }
                        }
                        hooked++
                    } catch (error: Throwable) {
                        Log.w(TAG, "NIS JNI hook unavailable: ${type.simpleName}.${method.name}")
                    }
                }
            }
            check(hooked == 15) { "Incomplete NIS JNI hooks" }
            // Do not load libnesec at all; loading it can start its watchdog. This is the
            // method used by MyApplication before MyJni.load, not a root operation.
            val loaderClass = Class.forName("com.netease.nis.wrapper.o", false, loader)
            val loadLibrary = loaderClass.getDeclaredMethod("a", Context::class.java, String::class.java)
            hook(loadLibrary).intercept { chain ->
                Log.d(TAG, "Bypassed NIS native library load")
                null
            }
            // Skip the optional NIS bug-report/plugin block in MyApplication.attachBaseContext.
            val pluginBlock = jni.getDeclaredMethod("a", Context::class.java)
            hook(pluginBlock).intercept { chain ->
                Log.d(TAG, "Bypassed NIS optional plugin initialization")
                false
            }
            Log.i(TAG, "NIS compatibility hooks installed; native disabled")
        } catch (error: Throwable) {
            Log.w(TAG, "NIS JNI hook unavailable: ${error.javaClass.simpleName}")
        }
    }

    // The NIS native load() normally installs the real Tinker Application. Creating it
    // here in Java keeps the host startup path while never loading libnesec or its checks.
    private fun prepareHostApplication(loader: ClassLoader, nisApplication: Class<*>) {
        val type = Class.forName("com.netease.cloudmusic.CloudMusicApplication", false, loader)
        val host = type.getDeclaredConstructor().newInstance() as Application
        val field = nisApplication.getDeclaredField("newApp")
        field.isAccessible = true
        field.set(null, host)
        Log.d(TAG, "Prepared host application: ${type.name}")
    }

    // MyApplication creates the real MusicApp in attachBaseContext; without the native
    // NIS ra() call it must still receive the framework base context before providers start.
    private fun attachInnerApplication(context: Context, application: Application) {
        var type: Class<*>? = application.javaClass
        var method: java.lang.reflect.Method? = null
        while (type != null && method == null) {
            method = type.declaredMethods.firstOrNull {
                it.name == "attachBaseContext" && it.parameterTypes.contentEquals(arrayOf(Context::class.java))
            }
            type = type.superclass
        }
        checkNotNull(method) { "No attachBaseContext on ${application.javaClass.simpleName}" }
        method.isAccessible = true
        try {
            method.invoke(application, context)
        } catch (error: java.lang.reflect.InvocationTargetException) {
            throw error.targetException
        }
        Log.d(TAG, "Attached inner application: ${method.declaringClass.simpleName}")
    }

    private fun install(owner: String) {
        val method = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        hook(method).intercept { chain ->
            Log.d(TAG, "Application creation callback entered")
            val app = chain.getArg(0) as? Application
            val info = optional("Host version") {
                if (!installed && app != null && app.packageName == owner && Application.getProcessName() == process) {
                    app.packageManager.getPackageInfo(owner, 0).takeIf { it.packageName == owner }
                } else null
            }
            // The service can activate the session inside Application.onCreate. Observe the
            // public lifecycle before it runs; don't rely on media notification visibility.
            if (info != null && app != null) {
                optional("Local sessions") { observeLocalSessions() }
                if (slimStore == null) optional("Feature settings") {
                    val store = SlimStore(app)
                    slimStore = store
                    val gates = HookGates(store) { method, interceptor -> hook(method).intercept(interceptor) }
                    val loader = app.classLoader
                    optional("Home features") { installHomeSlim(loader, gates) }
                    optional("Bottom tabs") { installBottomTabs(loader, gates, store.bottomTabs) }
                    optional("Drawer features") { installDrawerSlim(loader, gates) }
                    optional("Player and search features") { installGuideSlim(loader, gates) }
                    optional("Promotions") { installPromoSlim(loader, gates) }
                    if (!store.hardSlim) {
                        optional("Business routes") {
                            installBusinessChoices(owner, store) { method, interceptor ->
                                optional("Business launch guard") { hook(method).intercept(interceptor) }
                            }
                        }
                        optional("Home choices") { installHomeChoices(loader, gates) }
                        optional("Guest choices") { installGuestChoices(loader, gates) }
                        optional("Mine RN batches") {
                            val batch = loader.loadClass("com.facebook.react.uimanager.UIViewOperationQueue\$3")
                            batch.getDeclaredField("val\$batchedOperations")
                            gates.after(batch.getDeclaredMethod("run")) { _, _ -> store.minePage?.get()?.onBatch() }
                        }
                        optional("Search choices") { installSearchChoices(loader, gates) }
                        optional("Engine choices") { installEngineChoices(loader, gates) }
                        optional("Marketing choices") { installMarketingChoices(loader, gates) }
                    }
                    optional("Web preloading") {
                        if (BuildConfig.HARD_SLIM) installHardWebPreloads(loader, gates)
                        else installSystemWebView(loader, gates)
                    }
                }
            }
            // Never swallow the host's own failure or invoke the original method twice.
            val result = chain.proceed()
            if (info != null && app != null && !installed) {
                optional("Module UI") {
                    val resources = app.packageManager.getResourcesForApplication(moduleApplicationInfo)
                    check(resources.getResourcePackageName(R.string.module_description) == BuildConfig.APPLICATION_ID)
                    val runtime = HostRuntime(app, resources, local, slimStore)
                    optional("Player artwork") {
                        // The native disc receives its final image asynchronously. Its isolated
                        // drawable invalidation need not cause a layout or a metadata callback.
                        val callback = app.classLoader.loadClass("$HOST_CODE.activity.PlayerActivity\$i0")
                        val ownerField = callback.getDeclaredField("g").apply { isAccessible = true }
                        val delivered = callback.declaredMethods.single {
                            it.name == "onSafeFinalBitmapSet" && it.parameterTypes.firstOrNull() == android.graphics.Bitmap::class.java
                        }
                        hook(delivered).intercept { call ->
                            val result = call.proceed()
                            optional("Player artwork delivery") {
                                val ownerActivity = ownerField.get(call.thisObject) as? Activity
                                ownerActivity?.window?.decorView?.post { runtime.artworkReady(ownerActivity) }
                            }
                            result
                        }
                    }
                    app.registerActivityLifecycleCallbacks(runtime)
                    // The bootstrap Application can be replaced before the first Activity. The
                    // callbacks we just registered then belong to an Application with no windows.
                    optional("Activity lifecycle") { observeResumes(runtime) }
                    optional("Settings shortcut") {
                        val delivery = Instrumentation::class.java.getMethod("callActivityOnNewIntent",
                            Activity::class.java, android.content.Intent::class.java)
                        hook(delivery).intercept { event ->
                            optional("Shortcut delivery") {
                                val activity = event.getArg(0) as? Activity
                                if (activity != null) runtime.receive(activity, event.getArg(1) as? android.content.Intent)
                            }
                            event.proceed()
                        }
                        SettingsShortcut.publish(app)
                    }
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

    private fun observeResumes(runtime: HostRuntime) {
        val method = Instrumentation::class.java.getMethod("callActivityOnResume", Activity::class.java)
        hook(method).intercept { chain ->
            val result = chain.proceed()
            optional("Activity resume") {
                (chain.getArg(0) as? Activity)?.let(runtime::onInstrumentedResume)
            }
            result
        }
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
