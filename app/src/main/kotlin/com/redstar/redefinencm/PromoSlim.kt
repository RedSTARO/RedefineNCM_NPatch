package com.redstar.redefinencm

import android.app.Activity
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Bind only dedicated commercial requests, never the common network client or startup task runner. */
internal fun installPromoSlim(loader: ClassLoader, gates: SlimGates) {
    val flag = java.lang.Boolean.TYPE
    val activity = Activity::class.java
    fun bind(path: String, install: (Class<*>) -> Unit) {
        try {
            install(loader.loadClass("$HOST_CODE.$path"))
        } catch (_: Exception) {
            // A moved/changed manager must not disable the other independent features.
        } catch (_: LinkageError) { }
    }
    fun Method.skip(id: String, title: String, evidence: String) {
        gates.before(this) { _, _ -> gates.blocked("promo.$id", "商业推广", title, evidence) }
    }

    // 9.6.43: both cold startup variants take (shouldRequestLoadingAd, shouldWaitSlogan).
    // Preserve the native no-ad branch, navigation and the original wait flag. Do not skip
    // AdColdBootEntranceTask or LoadingManager.a0(), which also perform non-ad startup work.
    bind("module.ad.LoadingAdManager\$LoadingManager") { manager ->
        manager.entry("a0")
        manager.entry("O", flag, hidden = true)
        manager.entry("d0", flag, flag, flag, hidden = true)
        val paths = listOf("V", "X").map { manager.entry(it, flag, flag, hidden = true) }
        for (path in paths) gates.replaceArgs(path) { _, args ->
            if (args.size == 2 && args[0] == true && args[1] is Boolean &&
                gates.blocked("promo.cold_request", "商业推广", "冷启动开屏广告请求",
                    "LoadingManager.V/X · shouldRequestLoadingAd")) listOf(false, args[1]) else null
        }
    }
    // Leave the startup framework's registration and lifecycle observers alone. t only
    // schedules prefetchAdByOkHttp. An attach-time request may have run before installation.
    bind("module.ad.b") { manager ->
        manager.entry("g0")
        val check = manager.getDeclaredMethod("P")
        require(Modifier.isPrivate(check.modifiers) && !Modifier.isStatic(check.modifiers) && check.returnType == flag)
        manager.entry("t", hidden = true).skip("cold_prefetch", "开屏广告提前预取",
            "AdPreRequestTask · g0 → t · prefetchAdByOkHttp")
    }
    bind("module.ad.LoadingAdManager") { manager ->
        manager.entry("I", activity)
        manager.entry("M")
        // J is reached only after the foreground checks. I also clears flags, so let it run.
        manager.entry("J", activity, hidden = true).skip("warm_splash", "返回前台开屏广告",
            "LoadingAdManager.J · showAdIfAppForeground · warm_reboot")
    }
    bind("music.biz.search.manager.SearchAdManager") { manager ->
        manager.entry("onSearchDestroy")
        // SearchAdManager$a requests only meta.Ad, placement 0x2bf26. Never inspect the query.
        manager.entry("d", String::class.java).skip("search_dialog", "搜索推广弹窗",
            "SearchAdManager.d · 0x2bf26")
    }
    // Both the initial task and the late MainActivity.U5 callback use these two private-to-ad
    // bridge operations. The no-ad state setters and common bridge dispatch remain untouched.
    bind("music.base.bridge.ad.a") { bridge ->
        val full = bridge.entry("j", activity, static = true)
        val spin = bridge.entry("m", activity, static = true)
        for (name in listOf("B1", "C1")) {
            val reset = bridge.getDeclaredMethod(name)
            require(Modifier.isStatic(reset.modifiers) && reset.returnType == flag)
        }
        full.skip("full_egg", "首页联动广告彩蛋", "LinkAdTask · action_check_ad_full_egg_state")
        spin.skip("rotate_gallery", "首页旋转广告彩蛋", "AdRotateGalleryTask · action_check_ad_rotate_gallery")
    }
}

private fun Class<*>.entry(name: String, vararg args: Class<*>, static: Boolean = false,
                           hidden: Boolean = false): Method = getDeclaredMethod(name, *args).also {
    val mods = it.modifiers
    require(it.returnType == Void.TYPE && Modifier.isStatic(mods) == static &&
        (if (hidden) Modifier.isPrivate(mods) else Modifier.isPublic(mods)) &&
        !Modifier.isNative(mods) && !Modifier.isAbstract(mods))
}
