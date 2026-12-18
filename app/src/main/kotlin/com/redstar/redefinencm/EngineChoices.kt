package com.redstar.redefinencm

import java.lang.reflect.Modifier

/** 9.6.43: gate new sessions at their feature owners, never the shared mic factory or JNI. */
internal fun installEngineChoices(loader: ClassLoader, gates: SlimGates) {
    fun bind(name: String, install: (Class<*>) -> Unit) {
        try {
            install(loader.loadClass(name))
        } catch (_: ReflectiveOperationException) {
            // A missing optional scene does not affect other scenes.
        } catch (_: SecurityException) { } catch (_: LinkageError) { }
    }
    fun Class<*>.entry(name: String, vararg types: Class<*>, result: Class<*> = Void.TYPE,
                       hidden: Boolean = false) = getDeclaredMethod(name, *types).also {
        val flags = it.modifiers
        if (it.returnType != result || Modifier.isStatic(flags) || Modifier.isNative(flags) ||
            Modifier.isAbstract(flags) || !(if (hidden) Modifier.isPrivate(flags) else Modifier.isPublic(flags))) {
            throw NoSuchMethodException(name)
        }
    }

    // classes17: both views start with neModelEnable=false. The camera prepares the model
    // separately; the image editor copies the assets and starts the engine in checkNeLicence.
    // Decline initialization; never forge success, touch global flags or interrupt a render.
    val widgets = "$HOST_CODE.media.record.widget"
    bind("$widgets.MediaCameraView") { camera ->
        camera.entry("setNeBeautyEnable", java.lang.Boolean.TYPE)
        gates.before(camera.entry("startNeEngine")) { _, _ -> gates.off(52) }
    }
    bind("$widgets.MediaImageView") { image ->
        image.entry("setNeBeautyEnable", java.lang.Boolean.TYPE)
        gates.override(image.entry("checkNeLicence", result = java.lang.Boolean.TYPE)) { _, _ ->
            if (gates.off(52)) false else null
        }
    }

    // classes11: only the typed live RTC player start, not its bridge overload or stop/release.
    val agora = "com.netease.play.player.agora"
    bind("$agora.AgoraPlayer") { player ->
        player.entry("stop")
        player.entry("release", java.lang.Boolean.TYPE)
        gates.before(player.entry("start", loader.loadClass("$agora.b"))) { _, _ -> gates.off(53) }
    }
    bind("com.netease.play.rnlive.module.LookRTCPushPlayerModule") { push ->
        val text = String::class.java
        push.entry("cleanupSession", text)
        val create = push.entry("createSession", text, text, text, Integer.TYPE)
        val setup = push.entry("setupSession", text, text, text, text)
        val join = push.entry("joinChannel", text, text)
        for (method in listOf(create, setup, join)) gates.before(method) { _, _ -> gates.off(53) }
    }
    // classes10: PK acquires the mic and joins in x2. LivePushStreamManager.n0 switches
    // engines before E initializes RTC. Skip only its two RTC cases, not normal push/teardown.
    val pk = "com.netease.play.livepage.multiplepk"
    bind("$pk.w") { manager ->
        val start = manager.entry("x2", loader.loadClass("$pk.MultipleRtcToken"), hidden = true)
        gates.before(start) { _, _ -> gates.off(53) }
    }
    bind("wm3.g") { manager ->
        val listener = loader.loadClass("fv.s")
        val channel = loader.loadClass("fv.c")
        manager.entry("E", listener, loader.loadClass("fv.f"), channel)
        val switch = manager.entry("n0", Integer.TYPE, listener, channel)
        gates.before(switch) { _, args ->
            args.size == 3 && (args[0] == 2 || args[0] == 3) && gates.off(53)
        }
    }
}
