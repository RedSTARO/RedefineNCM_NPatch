package com.redstar.redefinencm

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ViewFlipper
import java.lang.reflect.Proxy

private inline fun <T> hostValue(block: () -> T): T? = try {
    block()
} catch (_: Exception) { null } catch (_: LinkageError) { null }

/** Read-only 9.6.43 player presentation. Access on the main thread, like the host's own timer. */
internal class HostPresentation(
    private val activity: Activity,
    service: Class<*>? = hostValue { activity.javaClass.classLoader!!.loadClass("$HOST_CODE.service.MainProcessPlayService") },
    client: Class<*>? = hostValue { activity.javaClass.classLoader!!.loadClass("$HOST_CODE.utils.wj") },
) {
    /** Artwork is borrowed from the host. Copy it before retaining it; never recycle the original. */
    data class Sample(
        val songId: Long,
        val positionMs: Long?,
        val durationMs: Long?,
        val playing: Boolean?,
        val artwork: Bitmap?,
        val title: String? = null,
        val artist: String? = null,
    )

    private val current = hostValue { service?.getMethod("getPlayingMusicInfo") }
    private val id = hostValue { current?.returnType?.getMethod("getFilterMusicId") }
    private val currentId = hostValue { service?.getMethod("getPlayingMusicInfoFilterId") }
    private val duration = hostValue { current?.returnType?.getMethod("getDuration") }
    private val name = hostValue { current?.returnType?.getMethod("getMusicName") }
    private val singer = hostValue { current?.returnType?.getMethod("getSingerName") }
    private val player = hostValue { client?.getMethod("q7")?.invoke(null) }
    private val uiMusic = hostValue { client?.getMethod("h6") }
    private val time = hostValue { client?.getMethod("getCurrentTime") }
    private val playing = hostValue { client?.getMethod("isPlaying") }
    private val timer = hostValue { client?.getMethod("w") }
    private val cover = hostValue { current?.let { Cover(activity.javaClass, it.returnType) } }

    fun read(): Sample? = hostValue {
        val song = current?.invoke(null) ?: return null
        val key = id?.invoke(song) as? Long ?: return null
        if (key <= 0) return null
        val length = hostValue { (duration?.invoke(song) as? Int)?.toLong() }?.takeIf { it > 0 }
        val matches = uiId() == key
        val position = if (matches) timerPosition()?.takeIf { length == null || it <= length } else null
        val active = if (matches) hostValue { playing?.invoke(player) as? Boolean } else null
        val bitmap = hostValue { cover?.read(activity, song) }
        val title = hostValue { name?.invoke(song) as? String }
        val artist = hostValue { singer?.invoke(song) as? String }
        if (currentId?.invoke(null) != key) return null
        Sample(key, position, length, active, bitmap, title, artist)
    }

    private fun uiId() = hostValue { uiMusic?.invoke(player)?.let { id?.invoke(it) as? Long } }

    // wj.getCurrentTime reads MainProgressPlayerTimer.f, also used by NetEase's lyric UI.
    // The similarly named static service method can take a native player lock instead.
    private fun timerPosition() = hostValue { (time?.invoke(player) as? Int)?.toLong() }?.takeIf { it >= 0 }

    fun positionMs(songId: Long): Long? = hostValue {
        if (songId <= 0 || uiId() != songId) return null
        timerPosition()?.takeIf { currentId?.invoke(null) == songId }
    }

    /** mi0.q.c adds a listener, b removes only that listener. Never start or change the timer. */
    fun observePosition(onPosition: (Long, Long) -> Unit): AutoCloseable? = hostValue {
        if (Looper.myLooper() !== Looper.getMainLooper()) return null
        val getter = timer ?: return null
        val source = getter.invoke(player) ?: return null
        val add = getter.returnType.methods.single { it.name == "c" && it.parameterCount == 1 }
        val type = add.parameterTypes.single()
        val remove = getter.returnType.getMethod("b", type)
        val tick = type.getMethod("a", Integer.TYPE, Integer.TYPE, java.lang.Boolean.TYPE)
        val main = Handler(Looper.getMainLooper())
        var callback: ((Long, Long) -> Unit)? = onPosition
        val listener = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "RedefineNCM.Position"
                else -> {
                    if (method == tick && Looper.myLooper() === main.looper && callback != null) hostValue dispatch@{
                        val ms = args!![0] as Int
                        val total = args[1] as Int
                        val key = uiId() ?: return@dispatch
                        if (ms >= 0 && (total <= 0 || ms <= total) && key > 0 && currentId?.invoke(null) == key) {
                            // Do not invoke consumers while the host is iterating its ArrayList.
                            main.post {
                                hostValue {
                                    if (callback != null && uiId() == key && currentId.invoke(null) == key) {
                                        callback?.invoke(key, ms.toLong())
                                    }
                                }
                            }
                        }
                    }
                    null
                }
            }
        }
        add.invoke(source, listener)
        AutoCloseable {
            if (callback != null) {
                callback = null
                hostValue { remove.invoke(source, listener) }
            }
        }
    }

    private class Cover(host: Class<*>, music: Class<*>) {
        private val disc = host.getMethod("D4")
        private val album = music.getMethod("getAlbumCoverUrl")
        private val local = music.getMethod("getLocalAlbumCoverUrl")
        private val normalize by lazy { host.classLoader!!.loadClass("lg2.c").getMethod("d", String::class.java) }

        fun read(activity: Activity, song: Any): Bitmap? {
            // PlayerActivity.a9/Lb → nj: only the current disc, never preloaded siblings.
            val page = (disc.invoke(activity) as? ViewFlipper)?.currentView as? ViewGroup ?: return null
            val image = page.getChildAt(0) as? ImageView ?: return null
            val tag = image.tag as? String ?: return null
            if (tag.isBlank()) return null
            // PlayerActivity$i0 sets this exact key on final bitmap delivery and clears it on
            // failure. A previous song's artwork can remain visible while the next is loading.
            val remote = (album.invoke(song) as? String).orEmpty()
            val path = (local.invoke(song) as? String).orEmpty()
            val key = if (path.isEmpty()) remote else remote + (normalize.invoke(null, path) as String)
            if (tag != key) return null
            val hierarchy = image.javaClass.getMethod("getHierarchy").invoke(image) ?: return null
            val actual = hierarchy.javaClass.getMethod("getActualImageDrawable").invoke(hierarchy) ?: return null
            val bitmap = when {
                actual is BitmapDrawable -> actual.bitmap
                actual.javaClass.name == "com.facebook.drawee.drawable.RoundedBitmapDrawable" ->
                    actual.javaClass.getDeclaredField("mBitmap").apply { isAccessible = true }.get(actual) as? Bitmap
                else -> null // Do not capture a placeholder, the player background or a video frame.
            }
            return bitmap?.takeUnless { it.isRecycled }
        }
    }
}
