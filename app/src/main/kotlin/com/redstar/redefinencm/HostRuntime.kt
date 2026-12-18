package com.redstar.redefinencm

import android.app.Activity
import android.app.Application
import android.content.res.Resources
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Bundle
import android.util.Log
import android.view.ViewTreeObserver
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.playback.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.WeakHashMap

internal enum class SurfaceKind { PLAYER, SETTINGS }

internal fun surfaceFor(activity: Activity): SurfaceKind? = when {
    playerRoot(activity) != null -> SurfaceKind.PLAYER
    else -> null
}

internal class Route {
    var playback = false
    var expanded = false
    var settings = false
    var slimSettings = false
    var tabEditor = false
    var native = false
}

/** The only process-wide playback connection. Never persist state from one process to another. */
internal class HostRuntime(
    private var app: Application,
    private val resources: Resources,
    private val local: ProcessSessions,
    private val slim: SlimStore? = null,
) : Application.ActivityLifecycleCallbacks {
    private val ownerPackage = app.packageName
    private var pending: LayoutProbe? = null
    private val lyrics = LyricsRepository()
    private val routes = WeakHashMap<Activity, Route>()
    private val mainPages = mutableMapOf<Activity, MainPages>()
    private val connection = PlaybackConnection { value ->
        if (value == null) token = null
        front?.update(value)
    }
    private var token: MediaSession.Token? = null
    private var front: HostSurface? = null
    private val lock = Mutex()

    fun onInstrumentedResume(activity: Activity) {
        if (activity.packageName != ownerPackage || activity.isFinishing || activity.isDestroyed) return
        val owner = activity.application ?: return
        if (owner === app) return // Normal dispatch already handled this, including native-only routes.
        owner.registerActivityLifecycleCallbacks(this)
        app.unregisterActivityLifecycleCallbacks(this)
        app = owner
        Log.i(TAG, "Following foreground Application")
        // Registration during resume misses this event; subsequent events go through the owner.
        onActivityResumed(activity)
    }

    fun receive(activity: Activity, intent: android.content.Intent?) {
        if (activity.packageName != ownerPackage || !SettingsShortcut.consume(intent, ownerPackage)) return
        routes.getOrPut(activity) { Route() }.apply {
            settings = true; slimSettings = false; tabEditor = false; native = false
        }
        if (pending?.activity === activity || front?.activity === activity || mainPages[activity]?.resumed == true) {
            mainPages[activity]?.pause()
            stop()
            activity.window.decorView.post {
                if (!activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()) onActivityResumed(activity)
            }
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity.packageName != ownerPackage || front?.activity === activity || pending?.activity === activity) return
        stop()
        if (routes[activity]?.native == true || activity.isFinishing || activity.isDestroyed) return
        try {
            receive(activity, activity.intent)
            // The launcher aliases all instantiate MainActivity. Keep its page geometry
            // across pauses (including the player and the settings shortcut).
            val main = activity.javaClass.name == "$HOST_CODE.activity.MainActivity"
            if (main) mainPages.getOrPut(activity) { MainPages(activity, slim) }.resume()
            if (routes[activity]?.let { it.settings && !it.playback } == true) {
                mount(activity, SurfaceKind.SETTINGS)
                return
            }
            if (main) return
            pending = LayoutProbe(activity)
            pending?.start()
        } catch (error: Exception) {
            fail(activity, error)
        } catch (error: LinkageError) {
            fail(activity, error)
        }
    }

    // A resumed Activity often still has an empty content frame.
    private inner class LayoutProbe(val activity: Activity) : ViewTreeObserver.OnGlobalLayoutListener, Runnable {
        private val decor = activity.window.decorView

        fun start() {
            decor.viewTreeObserver.addOnGlobalLayoutListener(this)
            if (decor.isAttachedToWindow) run() else decor.post(this)
        }

        override fun run() = onGlobalLayout()

        override fun onGlobalLayout() {
            if (pending !== this) return
            if (activity.isFinishing || activity.isDestroyed) return stop()
            try {
                val kind = surfaceFor(activity) ?: return
                close()
                mount(activity, kind)
            } catch (error: Exception) {
                fail(activity, error)
            } catch (error: LinkageError) {
                fail(activity, error)
            }
        }

        fun close() {
            pending = null
            decor.removeCallbacks(this)
            decor.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        }
    }

    private fun mount(activity: Activity, kind: SurfaceKind) {
        Log.i(TAG, "Resumed $kind")
        val route = routes.getOrPut(activity) { Route() }
        val surface = createSurface(activity, kind, route)
        front = surface
        surface.scope.launch {
            if (!surface.start() || kind == SurfaceKind.SETTINGS) return@launch
            var initial = 0
            while (isActive && front === surface) {
                if (!surface.needsSession) {
                    connection.detach()
                    break
                }
                lock.withLock { reconcile(surface) }
                val ready = connection.snapshot?.sample?.media != null
                surface.discovered()
                // The first controller or its metadata can arrive just after resume.
                // Retry only this short start-up gap, not ordinary playback progress.
                delay(when {
                    ready -> 4_000L
                    initial < 4 -> 100L shl initial++
                    else -> 1_700L
                })
            }
        }
    }

    private fun createSurface(activity: Activity, kind: SurfaceKind, route: Route): HostSurface {
        val lifecycle = SupervisorJob()
        val scope = CoroutineScope(lifecycle + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, error -> if (lifecycle.isActive) fail(activity, error) })
        return HostSurface(activity, kind, resources, route, scope, lyrics,
            onFailure = { if (lifecycle.isActive) fail(activity, it) },
            verifySelection = { key -> verifySelection(activity, key) }, slim = slim)
    }

    // Page actions aren't MediaController commands, but must honor the same token and
    // occurrence checks, including a metadata change still waiting in the callback queue.
    private suspend fun verifySelection(activity: Activity, key: Selection): Boolean = lock.withLock {
        val surface = front ?: return@withLock false
        if (surface.activity !== activity || connection.snapshot?.selection != key || !reconcile(surface)) {
            return@withLock false
        }
        connection.refresh()
        connection.snapshot?.selection == key
    }

    private suspend fun reconcile(surface: HostSurface): Boolean {
        val activityToken = try { surface.activity.mediaController?.sessionToken } catch (_: RuntimeException) { null }
        val owner = app
        val owned = withContext(Dispatchers.IO) { discover(owner, activityToken, local) }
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
            connection.attach(AndroidPlaybackPort(controller, metadataOnly = true))
            Log.d(TAG, "Session attached: media=${connection.snapshot?.sample?.media != null}")
            if (connection.snapshot == null) token = null
            return false
        }
        if (connection.snapshot?.sample?.media == null) connection.refresh()
        return token == match
    }

    fun artworkReady(activity: Activity) {
        front?.takeIf { it.activity === activity && it.needsSession }?.discovered()
    }

    private fun fail(activity: Activity, e: Throwable) {
        // Never include exception messages, URIs, or host metadata in diagnostics.
        val where = e.stackTrace.take(5).joinToString(" <- ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
        Log.w(TAG, "Using native UI: ${e.javaClass.simpleName} at $where")
        onActivityPaused(activity)
    }

    private fun stop() {
        pending?.close()
        val surface = front ?: return
        front = null
        token = null
        connection.detach()
        surface.close()
    }

    override fun onActivityPaused(activity: Activity) {
        mainPages[activity]?.pause()
        if (front?.activity === activity || pending?.activity === activity) stop()
    }
    override fun onActivityDestroyed(activity: Activity) {
        onActivityPaused(activity)
        mainPages.remove(activity)?.close()
        routes.remove(activity)
    }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = onActivityPaused(activity)
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
