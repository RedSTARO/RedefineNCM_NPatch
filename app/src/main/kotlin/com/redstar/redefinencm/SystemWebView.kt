package com.redstar.redefinencm

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

// Match explicit host components only. Resolving the target class here can itself fail when
// its superclass or a field type has been stripped. Leave implicit and external intents alone.
private fun Intent.isStrippedActivity(owner: String): Boolean {
    val target = component ?: return false
    if (target.packageName != owner) return false
    val name = target.className
    return name.startsWith("$HOST_CODE.music.biz.mlog.") ||
        name.startsWith("$HOST_CODE.music.biz.mlogproduct.") ||
        name.startsWith("$HOST_CODE.music.biz.mlogdetail.") ||
        name.startsWith("$HOST_CODE.module.ad.") ||
        name.startsWith("com.netease.play.webview.") || when (name) {
            "$HOST_CODE.activity.AdActionClientInfoActivity",
            "$HOST_CODE.activity.LoadingAdActivity",
            "$HOST_CODE.activity.MLogAggregationMusicActivity",
            "$HOST_CODE.activity.KtvRoomBrowserActivity",
            "$HOST_CODE.activity.MainWebContainerActivity",
            "$HOST_CODE.activity.StudyRoomMainWebActivity",
            "$HOST_CODE.activity.ThemeColorTopBarBrowserActivity",
            "$HOST_CODE.activity.EmbedBrowserActivity",
            "$HOST_CODE.activity.BP_EmbedBrowserActivity",
            "$HOST_CODE.activity.MainProcessEmbedBrowserActivity",
            "$HOST_CODE.activity.MainProcessAdEmbedBrowserActivity",
            "$HOST_CODE.activity.MainProcessWebActivity",
            "$HOST_CODE.activity.TransparentBrowserActivity",
            "$HOST_CODE.activity.TransparentMakePicBrowserActivity",
            "$HOST_CODE.music_biz_mus_yb.YbWebActivity",
            "$HOST_CODE.music_biz_mus_yb.YbWeb2Activity",
            "com.netease.play.livepage.competition.airtask.TransparentWebViewActivity" -> true
            else -> false
        }
}

internal fun installHardWebLaunchGuard(owner: String, register: (Method, XposedInterface.Hooker) -> Unit) {
    installLaunchGuard(register) { it.isStrippedActivity(owner) }
}

internal fun installLaunchGuard(register: (Method, XposedInterface.Hooker) -> Unit, block: (Intent) -> Boolean) {
    for (method in Instrumentation::class.java.declaredMethods) {
        if (method.name != "execStartActivity" || method.returnType != Instrumentation.ActivityResult::class.java) continue
        val types = method.parameterTypes
        val index = types.indexOf(Intent::class.java)
        if (index < 0 || types.getOrNull(index + 1) != Int::class.javaPrimitiveType) continue
        register(method) { chain ->
            val intent = chain.getArg(index) as? Intent
            val cancel = try { intent != null && block(intent) } catch (_: RuntimeException) { false }
                catch (_: LinkageError) { false }
            if (!cancel) chain.proceed()
            else if ((chain.getArg(index + 1) as Int) >= 0) Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            else null
        }
    }
}

// Never depend on NeteaseMusicWebView being present in the stripped APK. Keep the data
// directory suffix task and the pool's bookkeeping; n(String) is the speculative load itself.
internal fun installHardWebPreloads(loader: ClassLoader, gates: SlimGates) {
    installPoolPreloads(loader, gates) { true }
    webSignature {
        val name = "PreloadPlayerUiModeWebviewTask"
        val task = loader.loadClass("$HOST_CODE.process.task.main.createproxy.$name")
        val init = task.getDeclaredMethod("init")
        if (task.superclass?.name == "$HOST_CODE.process.task.main.AbsMainActivityStartTask" &&
            init.returnType == Void.TYPE && !Modifier.isStatic(init.modifiers)) gates.before(init) { _, _ -> true }
    }
    webSignature {
        val input = loader.loadClass("o20.g1")
        val preload = loader.loadClass("v40.l0").getDeclaredMethod("o", Context::class.java, input)
        if (input.isInterface && Modifier.isStatic(preload.modifiers) && preload.returnType == Void.TYPE) {
            gates.before(preload) { _, _ -> true }
        }
    }
}

private fun installPoolPreloads(loader: ClassLoader, gates: SlimGates, blocked: () -> Boolean) {
    webSignature {
        val task = loader.loadClass("$HOST_CODE.process.task.main.createproxy.WebPoolInitTask")
        val init = task.getDeclaredMethod("init")
        if (task.superclass?.name == "$HOST_CODE.process.task.main.AbsMainActivityStartTask" &&
            init.returnType == Void.TYPE && !Modifier.isStatic(init.modifiers)) gates.before(init) { _, _ -> blocked() }
    }
    webSignature {
        val pool = loader.loadClass("$HOST_CODE.core.webview.WebPoolManager")
        val load = pool.getDeclaredMethod("n", String::class.java)
        if (load.returnType == Boolean::class.javaPrimitiveType && Modifier.isPrivate(load.modifiers) &&
            !Modifier.isStatic(load.modifiers)) gates.override(load) { _, _ -> if (blocked()) false else null }
    }
}

/**
 * Official 9.6.43 (APK SHA-256 4740f70fa2fa0c48641bf727fb1db530312292a8316f981132d8a185a041954b):
 * classes6 NeteaseMusicWebView and classes16 LollipopFixedWebView call android.webkit.WebView
 * constructors directly. Even classes20 BrowserPreService$a.a() creates NeteaseMusicWebView for
 * WebPoolManager. There is no alternate kernel to switch here. Keep the host subclass, clients,
 * bridge, data directory, resource compatibility code and all on-demand page creation intact.
 */
internal fun installSystemWebView(loader: ClassLoader, gates: SlimGates) {
    val web = webSignature { loader.loadClass("$HOST_CODE.ui.NeteaseMusicWebView") } ?: return
    if (web.superclass != WebView::class.java) return
    installPoolPreloads(loader, gates) {
        gates.blocked("web.pool_preload", "网页预热", "网页池预加载", "WebPoolInitTask · WebPoolManager.n")
    }

    // classes20: init schedules idle_task_player_mode_webview. Its lambda dispatches
    // PRE_LOAD_PLAYER_UI_MODE_WEBVIEW through mi0.r0.F1 (classes19), not the real page route.
    webSignature {
        val task = loader.loadClass("$HOST_CODE.process.task.main.createproxy.PreloadPlayerUiModeWebviewTask")
        val base = loader.loadClass("$HOST_CODE.process.task.main.AbsMainActivityStartTask")
        val init = task.getDeclaredMethod("init")
        if (task.superclass == base && init.returnType == Void.TYPE && Modifier.isPublic(init.modifiers) &&
            !Modifier.isStatic(init.modifiers)) {
            gates.before(init) { _, _ ->
                gates.blocked("web.player_mode_preload", "网页预热", "播放模式网页预热",
                    "PreloadPlayerUiModeWebviewTask.init · idle_task_player_mode_webview")
            }
        }
    }

    // classes16 LoadingAdFragment.Ud -> classes18 v40.l0.o: checks AdInfo, config
    // ad#enableAdWebViewPreload and the URL before scheduling a speculative WebView. Gate only
    // that entry, not the shared config getter, the pool acquisition or the ad display itself.
    webSignature {
        val pool = loader.loadClass("v40.l0")
        val input = loader.loadClass("o20.g1")
        val ad = loader.loadClass("$HOST_CODE.module.ad.meta.AdInfo")
        val preload = pool.getDeclaredMethod("o", Context::class.java, input)
        val acquire = pool.getDeclaredMethod("b")
        if (input.isInterface && input.isAssignableFrom(ad) && acquire.returnType == web &&
            !Modifier.isStatic(acquire.modifiers) && preload.returnType == Void.TYPE &&
            Modifier.isPublic(preload.modifiers) && Modifier.isStatic(preload.modifiers)) {
            gates.before(preload) { _, args ->
                args.getOrNull(0) is Context && ad.isInstance(args.getOrNull(1)) &&
                    gates.blocked("web.ad_preload", "网页预热", "广告落地页预热",
                        "LoadingAdFragment.Ud → v40.l0.o · ad#enableAdWebViewPreload")
            }
        }
    }
}

private inline fun <T> webSignature(block: () -> T): T? = try {
    block()
} catch (_: ReflectiveOperationException) { null }
catch (_: SecurityException) { null }
catch (_: LinkageError) { null }
