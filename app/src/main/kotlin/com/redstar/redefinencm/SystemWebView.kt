package com.redstar.redefinencm

import android.content.Context
import android.webkit.WebView
import java.lang.reflect.Modifier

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
