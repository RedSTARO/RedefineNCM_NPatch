package com.redstar.redefinencm

import android.app.Activity
import android.app.Application
import android.content.res.Resources
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Bundle
import android.util.Log
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.playback.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.WeakHashMap

internal enum class SurfaceKind { HOME, PLAYER, SETTINGS }

internal const val SUPPORTED_BUILD = 9_006_043L
internal fun surfaceFor(name: String, version: Long): SurfaceKind? {
    if (version != SUPPORTED_BUILD) return null
    return when (name) {
        "$HOST_CODE.activity.MainActivity" -> SurfaceKind.HOME
        "$HOST_CODE.activity.PlayerActivity", "$HOST_CODE.activity.PlayerLandscapeActivity" -> SurfaceKind.PLAYER
        "$HOST_CODE.music.biz.setting.activity.SettingActivity" -> SurfaceKind.SETTINGS
        else -> null
    }
}

internal class Route {
    var playback = false
    var expanded = false
    var settings = false
    var native = false
}

/** The only process-wide playback connection. Never persist state from one process to another. */
internal class HostRuntime(
    private val app: Application,
    private val resources: Resources,
    private val version: Long,
    private val local: ProcessSessions,
) : Application.ActivityLifecycleCallbacks {
    private val lyrics = LyricsRepository()
    private val routes = WeakHashMap<Activity, Route>()
    private val connection = PlaybackConnection { value ->
        if (value == null) token = null
        front?.update(value)
    }
    private var token: MediaSession.Token? = null
    private var front: HostSurface? = null
    private var skipPlayerUntil = 0L
    private val lock = Mutex()

    override fun onActivityResumed(activity: Activity) {
        if (activity.packageName != HOST) return
        stop()
        val kind = surfaceFor(activity.javaClass.name, version) ?: return
        val route = routes.getOrPut(activity) { Route() }
        if (kind == SurfaceKind.PLAYER && android.os.SystemClock.elapsedRealtime() < skipPlayerUntil) {
            route.native = true
            skipPlayerUntil = 0
        }
        if (route.native) return
        val lifecycle = SupervisorJob()
        val scope = CoroutineScope(lifecycle + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, error -> if (lifecycle.isActive) fail(activity, error) })
        try {
            val surface = HostSurface(activity, kind, resources, route, scope, lyrics,
                submit = ::request,
                allowOriginal = { skipPlayerUntil = android.os.SystemClock.elapsedRealtime() + 3_000L },
                onFailure = { if (lifecycle.isActive) fail(activity, it) })
            front = surface
            activity.window.decorView.post {
                if (front !== surface || activity.isFinishing || activity.isDestroyed) return@post
                scope.launch {
                    surface.start()
                    if (kind == SurfaceKind.SETTINGS) return@launch
                    // Initial notification often arrives *after* resume. Keep looking only while
                    // the window is active, at low frequency; callbacks provide normal progress.
                    while (isActive && front === surface) {
                        lock.withLock { reconcile(surface) }
                        delay(if (token == null) 1_700L else 4_000L)
                    }
                }
            }
        } catch (error: Exception) {
            scope.cancel()
            fail(activity, error)
        } catch (error: LinkageError) {
            scope.cancel()
            fail(activity, error)
        }
    }

    private suspend fun reconcile(surface: HostSurface): Boolean {
        val activityToken = surface.activity.mediaController?.sessionToken
        val owned = withContext(Dispatchers.IO) {
            try { discover(app, activityToken, local) } catch (_: RuntimeException) { emptyList() }
        }
        if (front !== surface) return false
        val match = owned.singleOrNull()?.token
        if (match == null) {
            connection.detach()
            return false
        }
        if (match != token) {
            connection.detach()
            val controller = try { MediaController(app, match) } catch (_: RuntimeException) { return false }
            token = match
            connection.attach(AndroidPlaybackPort(controller, verifiedMusicIds = version == SUPPORTED_BUILD))
            if (connection.snapshot == null) token = null
            return false
        }
        return true
    }

    private fun request(key: Selection, action: Action, target: Long?) {
        val surface = front ?: return
        if (key != connection.snapshot?.selection) return
        surface.scope.launch {
            val submitted = lock.withLock {
                reconcile(surface) && connection.request(key, action, target)
            }
            if (submitted) {
                delay(650L)
                if (connection.snapshot?.selection == key) connection.refresh()
            }
        }
    }

    private fun fail(activity: Activity, e: Throwable) {
        Log.w(TAG, "Using native UI: ${e.javaClass.simpleName}")
        if (front?.activity === activity) stop()
    }

    private fun stop() {
        val surface = front ?: return
        front = null
        token = null
        connection.detach()
        surface.close()
    }

    override fun onActivityPaused(activity: Activity) {
        if (front?.activity === activity) stop()
    }
    override fun onActivityDestroyed(activity: Activity) {
        onActivityPaused(activity)
        routes.remove(activity)
    }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = onActivityPaused(activity)
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
