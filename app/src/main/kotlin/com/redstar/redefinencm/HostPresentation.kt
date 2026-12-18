package com.redstar.redefinencm

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ViewFlipper
import com.redstar.redefinencm.playback.Selection
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

private inline fun <T> hostValue(block: () -> T): T? = try {
    block()
} catch (_: Exception) { null } catch (_: LinkageError) { null }

/** Read-only 9.6.43 player presentation. Access on the main thread, like the host's own timer. */
internal class HostPresentation(
    private val activity: Activity,
    service: Class<*>? = hostValue { activity.javaClass.classLoader!!.loadClass("$HOST_CODE.service.MainProcessPlayService") },
    client: Class<*>? = hostValue { activity.javaClass.classLoader!!.loadClass("$HOST_CODE.utils.wj") },
    lyricClock: Class<*>? = hostValue { activity.javaClass.classLoader!!.loadClass("$HOST_CODE.module.lyric.j") },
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
    private val binding by lazy(LazyThreadSafetyMode.NONE) {
        hostValue { if (service != null && current != null) PageBinding(activity.javaClass, service, current.returnType) else null }
    }
    private var bound: Selection? = null

    // A merged-service player can update the shared store without delivering event 51 to
    // this activity. Use the page's own typed receiver, never write its currentMusic field.
    fun bindIfMissing(selection: Selection, sample: Sample) {
        if (bound == selection || selection.session <= 0 || sample.playing == null) return
        val position = sample.positionMs ?: return
        val length = sample.durationMs ?: return
        if (position !in 0L..length || length !in 1L..Int.MAX_VALUE.toLong()) return
        hostValue {
            val api = binding ?: return@hostValue
            val song = current?.invoke(null) ?: return@hostValue
            if (id?.invoke(song) != sample.songId || uiId() != sample.songId || currentId?.invoke(null) != sample.songId) return@hostValue
            if (api.hasSong(activity, sample.songId)) {
                bound = selection
                return@hostValue
            }
            if (!api.matchesStore(activity, song, sample.songId)) return@hostValue
            val event = api.event(song, position.toInt(), length.toInt())
            if (currentId.invoke(null) != sample.songId || uiId() != sample.songId) return@hostValue
            bound = selection
            api.deliver(activity, event)
        }
    }

    private class PageBinding(host: Class<*>, service: Class<*>, music: Class<*>) {
        private val page = host.getMethod("getCurrentMusic")
        private val filterId = music.getMethod("getFilterMusicId")
        private val program = music.getMethod("isRawBizTypeProgram")
        private val state = host.getMethod("k0")
        private val info = state.returnType.getMethod("getMusicInfoState")
        private val matchedId = info.returnType.getMethod("getMatchedMusicId")
        private val musicId = info.returnType.getMethod("getMusicId")
        private val downloaded = host.classLoader!!.loadClass("jo0.j").getMethod("Q0", music)
        private val paused = service.getMethod("isPlayingPausedByUserOrStopped")
        private val playing = service.getMethod("isRealPlaying")
        private val playType = service.getMethod("getPlayType")
        private val receive = host.superclass!!.getDeclaredMethod("onTypedMusicInfo", Integer.TYPE, Integer.TYPE, Any::class.java).apply {
            require(declaringClass.name == "$HOST_CODE.activity.f9" && returnType == Void.TYPE)
            isAccessible = true
        }

        fun hasSong(activity: Activity, id: Long) = page.invoke(activity)?.let { filterId.invoke(it) } == id

        fun matchesStore(activity: Activity, song: Any, id: Long): Boolean {
            if (program.invoke(song) != false) return false
            val item = info.invoke(state.invoke(activity)) ?: return false
            val matched = matchedId.invoke(item) as Long
            return (if (matched > 0) matched else musicId.invoke(item)) == id
        }

        fun event(song: Any, ms: Int, length: Int) = arrayOf(song, ms, length, downloaded.invoke(null, song),
            paused.invoke(null) == false, playing.invoke(null), SystemClock.elapsedRealtime())

        fun deliver(activity: Activity, event: Array<Any?>) {
            receive.invoke(activity, 0, playType.invoke(null), event)
        }
    }
    private val lyricTicks by lazy(LazyThreadSafetyMode.NONE) { hostValue { lyricClock?.let(::LyricTicks) } }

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

    /** NetEase's song-keyed lyric updater receives the active clock from the UI timer or
     * directly from the service in the merged-process configuration. No audio lock or timer changes. */
    fun observeLyricPosition(songId: Long, onPosition: (Long) -> Unit): AutoCloseable? =
        observeLyricClock(songId) { ms, _, _ -> onPosition(ms) }

    fun observeLyricClock(songId: Long, onPosition: (Long, Long, Float) -> Unit): AutoCloseable? = hostValue {
        if (songId <= 0 || currentId == null || Looper.myLooper() !== Looper.getMainLooper()) return null
        lyricTicks?.listen(songId) { ms, sampledAt, speed ->
            if (currentId.invoke(null) == songId) onPosition(ms, sampledAt, speed)
        }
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

    private class LyricTicks(type: Class<*>) {
        private val callbackType = type.classLoader!!.loadClass("${type.name}\$a").also { check(it.isInterface) }
        private val instance = type.getMethod("c").also {
            check(Modifier.isStatic(it.modifiers) && it.returnType == type)
        }
        private val add = type.getMethod("b", java.lang.Long.TYPE, callbackType).also {
            check(!Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
        }
        private val remove = type.getMethod("h", callbackType).also {
            check(!Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
        }
        private val tick = callbackType.getMethod("onLrcTimerUpdate", Integer.TYPE, java.lang.Long.TYPE,
            java.lang.Long.TYPE).also { check(it.returnType == Void.TYPE) }
        // 9.6.43 j.k(IJJF) stores rate before posting to main. j.d() only reads that field.
        private val rate = hostValue { type.getMethod("d").takeIf {
            it.returnType == java.lang.Float.TYPE && !Modifier.isStatic(it.modifiers)
        } }

        fun listen(songId: Long, onPosition: (Long, Long, Float) -> Unit): AutoCloseable? {
            val source = instance.invoke(null) ?: return null
            val main = Looper.getMainLooper()
            var callback: ((Long, Long, Float) -> Unit)? = onPosition
            var lastSampleAt = SystemClock.uptimeMillis()
            // The upstream updater keeps weak listeners and delivers this overload on main.
            val listener = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { proxy, method, args ->
                when (method.name) {
                    "equals" -> proxy === args?.firstOrNull()
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "RedefineNCM.LyricPosition"
                    else -> {
                        if (method == tick && Looper.myLooper() === main && callback != null) hostValue {
                            val ms = args!![0] as Int
                            val sampledAt = args[2] as Long
                            if (ms >= 0 && args[1] == songId && sampledAt >= lastSampleAt) {
                                lastSampleAt = sampledAt
                                val speed = hostValue { rate?.invoke(source) as? Float } ?: 1f
                                callback?.invoke(ms.toLong(), sampledAt, speed)
                            }
                        }
                        null
                    }
                }
            }
            add.invoke(source, songId, listener)
            return AutoCloseable {
                if (callback != null) {
                    callback = null
                    hostValue { remove.invoke(source, listener) }
                }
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
