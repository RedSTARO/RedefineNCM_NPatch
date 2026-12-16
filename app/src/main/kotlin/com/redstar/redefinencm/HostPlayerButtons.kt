package com.redstar.redefinencm

import android.app.Activity
import android.content.Context
import androidx.annotation.MainThread
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal enum class PageAction { FAVORITE, QUEUE, COMMENTS, MODE }

/** PlayMode values in 9.6.43 are not enum ordinals. Only SHUFFLE lights the KMP shuffle toggle. */
internal enum class PlayMode(val value: Int, val label: String) {
    LIST_LOOP(1, "列表循环"), SHUFFLE(2, "随机播放"), SINGLE_LOOP(3, "单曲循环"),
    AI(4, "心动模式"), FOCUS(5, "专注模式"), SEQUENTIAL(6, "顺序播放"), INFINITE(7, "无限播放");

    companion object {
        fun from(value: Int?) = entries.firstOrNull { it.value == value }
    }
}

/** Only values cross into Compose. Unknown is not an unliked song. */
internal data class PageButtons(
    val selection: Selection,
    val favorite: Boolean?,
    val mode: PlayMode?,
    val canFavorite: Boolean,
    val canOpenQueue: Boolean,
    val canComment: Boolean,
    val canChangeMode: Boolean,
    // When a stopped controller has no metadata the displayed page has its own occurrence.
    val controller: Selection = selection,
    val songId: Long? = null,
) {
    fun allows(action: PageAction) = when (action) {
        PageAction.FAVORITE -> canFavorite && favorite != null
        PageAction.QUEUE -> canOpenQueue
        PageAction.COMMENTS -> canComment
        PageAction.MODE -> canChangeMode && mode != null
    }
}

private inline fun <T> resolve(block: () -> T): T? = try {
    block()
} catch (_: Exception) { null } catch (_: LinkageError) { null }

private fun Class<*>.command(name: String, vararg args: Class<*>): Method =
    getMethod(name, *args).also { check(!Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE) }

private fun Class<*>.hostClass(name: String) = checkNotNull(classLoader).loadClass(name)

/** PlayerActivity$x checks the existing component's animation lock, then enters tf directly.
 * tf owns the login prompt, privilege check, current favorite value and asynchronous result. */
private class FavoriteApi(host: Class<*>) {
    private val component = host.getMethod("og")
    private val finished = component.returnType.getMethod("isLikeAnimFinished")
    private val source = host.hostClass("mi0.m1")
    private val vinyl = source.getField("a").get(null) as Enum<*>
    private val lyric = source.getField("b").get(null) as Enum<*>
    private val toggle = host.getDeclaredMethod("tf", source).apply {
        check(vinyl.name == "Vinyl" && lyric.name == "Lyric" && !Modifier.isStatic(modifiers) && returnType == Void.TYPE)
        isAccessible = true // protected in 9006043
    }

    fun ready(activity: Activity) = component.invoke(activity)?.let { finished.invoke(it) } == true

    fun change(activity: Activity, lyrics: Boolean) {
        toggle.invoke(activity, if (lyrics) lyric else vinyl)
    }
}

/** The only 9.6.43 q1 implementation consumes the action whenever installed. Don't invoke it.
 * Keep the native debounce and third-party song guard before the activity's own comment route. */
private class CommentsApi(host: Class<*>, music: Class<*>) {
    private val intercept = host.getDeclaredField("q1").apply { isAccessible = true }
    private val rapid = host.hostClass("$HOST_CODE.utils.lw").getMethod("a")
    private val thirdParty = host.hostClass("lu0.a").getMethod("d", Context::class.java, music)
    private val show = host.command("Zj", Boolean::class.javaPrimitiveType!!)

    fun available(activity: Activity) = intercept.get(activity) == null

    fun open(activity: Activity, song: Any, lyrics: Boolean) {
        if (rapid.invoke(null) == false && thirdParty.invoke(null, activity, song) == false) {
            show.invoke(activity, lyrics)
        }
    }
}

private class ModeApi(host: Class<*>) {
    // Resolve the pair before changing anything. wf is the post-switch smart-play hint, not a second switch.
    private val cycle = host.command("P3")
    private val hint = host.command("wf")

    fun change(activity: Activity) {
        cycle.invoke(activity)
        hint.invoke(activity)
    }
}

/** 9.6.43 PlayerActivity only. Resolve through the activity's loader, not the module's copy of
 * AndroidX/Kotlin. Cache method handles per activity, never a song, store, component or view. */
internal class HostPlayerButtons(private val activity: Activity) {
    private val api = resolve { Api(activity.javaClass) }

    @MainThread
    fun read(item: TrackSnapshot, controller: Selection = item.selection): PageButtons? =
        resolve { api?.read(activity, item, controller)?.buttons }

    // Run synchronously on Main after the controller recheck. No listener, synthetic input, or
    // fallback dispatch on failure: a method that threw may already have performed its action.
    @MainThread
    fun request(item: TrackSnapshot, expected: PageButtons, action: PageAction, lyrics: Boolean): Boolean {
        val methods = api ?: return false
        if (item.selection != expected.selection || !expected.allows(action)) return false
        val live = resolve { methods.read(activity, item, expected.controller) } ?: return false
        if (live.buttons != expected) return false
        when (action) {
            PageAction.FAVORITE -> checkNotNull(methods.favorite).change(activity, lyrics)
            PageAction.QUEUE -> checkNotNull(methods.queue).invoke(activity)
            PageAction.COMMENTS -> checkNotNull(methods.comments).open(activity, checkNotNull(live.song), lyrics)
            PageAction.MODE -> checkNotNull(methods.mode).change(activity)
        }
        return true // submitted, not acknowledged
    }

    private class Live(val song: Any?, val buttons: PageButtons)

    private class Api(host: Class<*>) {
        private val current = host.getMethod("getCurrentMusic")
        private val currentId = current.returnType.getMethod("getFilterMusicId")
        private val page = host.getMethod("k0")
        private val music = page.returnType.getMethod("getMusicInfoState")
        private val musicId = music.returnType.getMethod("getMusicId")
        private val matchedId = music.returnType.getMethod("getMatchedMusicId")
        private val operator = page.returnType.getMethod("getPlayerOperatorState")
        private val star = operator.returnType.getMethod("isStar")
        private val hidden = operator.returnType.getMethod("getHideLikeAndCountView")
        private val control = page.returnType.getMethod("getPlayerControlState")
        private val playMode = control.returnType.getMethod("getPlayMode")
        private val online = host.getMethod("isNetworkActive")
        private val config = host.hostClass("$HOST_CODE.meta.AttachResourceKt")
            .getMethod("getConfig", current.returnType)
        private val hideActions = config.returnType.getMethod("getOperatorHide")
        private val hideStar = config.returnType.getMethod("getStarHide")
        private val hideComments = config.returnType.getMethod("getCommitHide")
        private val disableList = config.returnType.getMethod("getDisableOpenPlayList")

        // One unavailable feature must not make the others depend on a particular button plugin.
        val favorite = resolve { FavoriteApi(host) }
        val comments = resolve { CommentsApi(host, current.returnType) }
        val queue = resolve { host.command("showPlayerListDialog") } // PlayerActivity.l3 → za.showPlayerListDialog
        val mode = resolve { ModeApi(host) }

        fun read(activity: Activity, item: TrackSnapshot, controller: Selection): Live? {
            val media = item.sample.media ?: return null
            val local = item.selection.session < 0
            if (controller.session <= 0 || item.selection.mediaId != media.id) return null
            if (local) {
                if (controller.mediaId != null || media.id != null || media.songId != null) return null
            } else if (item.selection != controller) return null
            val song = current.invoke(activity)
            val state = page.invoke(activity) ?: return null
            val info = music.invoke(state) ?: return null
            // Same precedence as MusicInfo.getFilterMusicId(). The store can trail a track change.
            val matched = matchedId.invoke(info) as Long
            val storeId = if (matched > 0) matched else musicId.invoke(info) as Long
            // A page-only snapshot contains no lookup key. The activity and its store must
            // independently name the same song; never infer it from the displayed labels.
            val hostId = song?.let { currentId.invoke(it) as Long }
            val id = (if (local) hostId else media.songId)?.takeIf { it > 0 }
            if (song != null && (id == null || hostId != id || storeId != id)) return null
            if (song == null && id != null && storeId > 0 && id != storeId) return null

            // On a cold start the mini bar may have metadata but PlayerActivity.currentMusic is
            // still null. 9.6.43 getConfig(null) returns NO_ATTACH_RESOURCE_CONFIG. Queue and mode
            // have their own host guards; never treat the empty page's star as a real song state.
            val flags = config.invoke(null, song) ?: return null
            val value = PlayMode.from(control.invoke(state)?.let { playMode.invoke(it) as? Int })
            val canOpenQueue = queue != null && disableList.invoke(flags) == false
            val canChangeMode = value != null && mode != null
            val actionsVisible = song != null && hideActions.invoke(flags) == false
            val connected = actionsVisible && online.invoke(activity) == true
            val op = if (song != null) operator.invoke(state) else null
            val liked = if (op != null && hidden.invoke(op) == false) star.invoke(op) as? Boolean else null
            return Live(song, PageButtons(item.selection, liked, value,
                canFavorite = liked != null && connected && hideStar.invoke(flags) == false &&
                    favorite?.ready(activity) == true,
                canOpenQueue = canOpenQueue,
                canComment = connected && hideComments.invoke(flags) == false &&
                    comments?.available(activity) == true,
                canChangeMode = canChangeMode,
                controller = controller, songId = hostId,
            ))
        }
    }
}
