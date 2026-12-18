package com.redstar.redefinencm

import android.app.Activity
import android.widget.SeekBar
import androidx.annotation.MainThread
import com.redstar.redefinencm.playback.Action
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 9.6.43 playback-page business methods. The caller verifies the foreground page and selection.
 * Cache signatures only: the player service and the seek bar can both change on the same page. */
internal class HostTransport(private val activity: Activity) {
    private val host = activity.javaClass
    private val toggle = command("tb") // PlayerActivity.tb -> f9.sb (PLAY check / PAUSE)
    private val previous = command("c6") // -> Gi, including canGoPrevious and listen-together checks
    private val next = command("o3") // -> f9.La, including passOperationCheck
    private val player = attempt { PlayerApi(checkNotNull(host.classLoader)) }
    private val progress = attempt {
        host.getMethod("hg").takeIf {
            !Modifier.isStatic(it.modifiers) && SeekBar::class.java.isAssignableFrom(it.returnType)
        }
    }
    private val seek = attempt {
        host.getDeclaredMethod("qb", SeekBar::class.java).takeIf { it.isCommand() }?.apply { isAccessible = true }
    }

    private fun Method.isCommand() = !Modifier.isStatic(modifiers) && returnType == Void.TYPE
    private fun command(name: String) = attempt { host.getMethod(name).takeIf { it.isCommand() } }

    // Read the exact same state that sb() branches on, not a view tag or a stale UI snapshot.
    private fun toggleAction(): Action? = attempt {
        if (toggle == null) return@attempt null
        when (player?.paused()) {
            true -> Action.PLAY
            false -> Action.PAUSE
            null -> null
        }
    }

    private fun seekBar(): SeekBar? = attempt {
        if (seek == null) return@attempt null
        val bar = progress?.invoke(activity) as? SeekBar ?: return@attempt null
        // f9.a9 sets max to MusicInfo.getDuration(); f9.ka formats its value in milliseconds.
        // Reject an uninitialized (default 100), stale or scaled range instead of clamping a seek.
        bar.takeIf { it.isEnabled && !it.isIndeterminate && it.min == 0 && it.max > 0 && it.max == player?.duration() }
    }

    // The hidden native page can stop drawing progress until the next service tick. Refresh
    // only its presentation when handing it back, never call qb (which would seek the engine).
    @MainThread
    fun restoreProgress(songId: Long, position: Long) {
        attempt {
            val bar = seekBar() ?: return@attempt
            if (position !in 0L..bar.max.toLong()) return@attempt
            val current = host.getMethod("getCurrentMusic")
            val song = current.invoke(activity) ?: return@attempt
            if (current.returnType.getMethod("getFilterMusicId").invoke(song) != songId) return@attempt
            val label = host.superclass!!.getDeclaredMethod("ka", Integer.TYPE).apply { isAccessible = true }
            bar.progress = position.toInt()
            label.invoke(activity, bar.progress)
        }
    }

    @MainThread
    fun supported(): Set<Action> = buildSet {
        toggleAction()?.let { add(it) }
        if (previous != null) add(Action.PREVIOUS)
        if (next != null) add(Action.NEXT)
        if (seekBar() != null) add(Action.SEEK)
    }

    /** True means submitted, not acknowledged. Never replay a call, even on an exception. */
    @MainThread
    fun submit(action: Action, targetMs: Long?): Boolean {
        if ((action == Action.SEEK) != (targetMs != null)) return false
        return attempt {
            if (targetMs != null) {
                val bar = seekBar() ?: return@attempt false
                if (targetMs !in 0L..bar.max.toLong()) return@attempt false
                // qb reads this exact bar and may snap it to a nearby highlight. Preserve the
                // host's audition and operation checks; never dispatch a second seek ourselves.
                bar.progress = targetMs.toInt()
                if (bar.progress.toLong() != targetMs) return@attempt false
                checkNotNull(seek).invoke(activity, bar)
            } else {
                val method = when (action) {
                    Action.PLAY, Action.PAUSE -> toggle?.takeIf { toggleAction() == action }
                    Action.PREVIOUS -> previous
                    Action.NEXT -> next
                    Action.SEEK -> null
                } ?: return@attempt false
                method.invoke(activity)
            }
            true
        } == true
    }

    private class PlayerApi(loader: ClassLoader) {
        private val provider = loader.loadClass("vi0.s")
        private val instance = provider.getField("a").apply {
            require(Modifier.isStatic(modifiers) && type == provider)
        }
        private val current = provider.getMethod("d").apply {
            require(!Modifier.isStatic(modifiers) && returnType.name == "vi0.h")
        }
        private val paused = getter("isPaused", Boolean::class.javaPrimitiveType!!)
        private val duration = getter("getDurationMs", Int::class.javaPrimitiveType!!)

        private fun getter(name: String, type: Class<*>) = attempt {
            current.returnType.getMethod(name).takeIf { !Modifier.isStatic(it.modifiers) && it.returnType == type }
        }

        fun paused() = paused?.invoke(current.invoke(instance.get(null))) as? Boolean
        fun duration() = duration?.invoke(current.invoke(instance.get(null))) as? Int
    }

    private companion object {
        inline fun <T> attempt(read: () -> T): T? = try {
            read()
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
}
