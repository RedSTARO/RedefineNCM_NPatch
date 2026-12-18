package com.redstar.redefinencm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 9.6.43: marketing shares netease_music with other notifications. Never mute that channel,
 * PushManager (including LOGIN_PROTECT_CHECK), the music service, or Android's alarm manager. */
internal fun installMarketingChoices(loader: ClassLoader, gates: SlimGates) {
    fun bind(resolve: () -> Method?) {
        try {
            val target = resolve() ?: return
            if (target.returnType == Void.TYPE && Modifier.isPublic(target.modifiers)) {
                gates.before(target) { _, _ -> gates.off(55) }
            }
        } catch (_: ReflectiveOperationException) {
            // Each path is optional, including the two different local push implementations.
        } catch (_: LinkageError) {
        } catch (_: SecurityException) { }
    }

    // classes18: LocalPushConfig.initRemoteLocalPush reads networkThrottle#localPush and
    // registers its config receiver. Leave reset, cancellation and ordinary clock alarms intact.
    val context = Context::class.java
    val local = "$HOST_CODE.module.alarmclock.localpush"
    bind {
        val config = loader.loadClass("q50.b")
        val init = config.getDeclaredMethod("a", context)
        if (Modifier.isStatic(init.modifiers) || config.getDeclaredMethod("b").returnType != Boolean::class.javaPrimitiveType ||
            config.getDeclaredMethod("c").returnType != Void.TYPE) return@bind null
        init
    }
    // A config refresh may already be running. Stop scheduling, not q50.a.c (which also
    // cancels stale alarms), and handle LocalPushForOnce alarms scheduled before the toggle.
    bind {
        val schedule = loader.loadClass("q50.a").getDeclaredMethod("g", context, loader.loadClass("$local.LocalPushMeta"))
        if (!Modifier.isStatic(schedule.modifiers)) return@bind null
        schedule
    }
    bind {
        val receiver = loader.loadClass("$local.LocalPushAlarmAlertBroadcastReceiver")
        if (!BroadcastReceiver::class.java.isAssignableFrom(receiver)) return@bind null
        receiver.getDeclaredMethod("onReceive", context, Intent::class.java)
    }
    // classes5: this handler posts only the background re-engagement experiment
    // (push#localPushContent, “你喜欢的歌曲新上榜啦！”), not media controls or playback.
    bind {
        val task = loader.loadClass("o62.d")
        val start = task.getDeclaredMethod("e")
        if (Modifier.isStatic(start.modifiers) || task.getDeclaredMethod("c").returnType !=
            loader.loadClass("$HOST_CODE.notification.localpush.background.BackgroundPlaybackPushExperiment")) return@bind null
        start
    }
}
