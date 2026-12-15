package com.redstar.redefinencm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.*
import com.redstar.redefinencm.ui.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

/** A foreground activity owns exactly one set of views, gestures, artwork and lyric jobs. */
internal class HostSurface(
    val activity: Activity,
    private val kind: SurfaceKind,
    private val resources: Resources,
    private val route: Route,
    val scope: CoroutineScope,
    private val lyrics: LyricsRepository,
    private val submit: (Selection, Action, Long?) -> Unit,
    private val allowOriginal: () -> Unit,
    private val onFailure: (Throwable) -> Unit,
) : AutoCloseable {
    private val decor = activity.window.decorView as FrameLayout
    private val bars = HostBars(activity)
    private var dock: ModuleLayer? = null
    private var entry: ModuleLayer? = null
    private var panel: PlayerWindow? = null
    private var priorOrientation: Int? = null
    private var closed = false
    private var options by mutableStateOf(Options.load(activity))
    private var tabs by mutableStateOf(emptyList<DockTab>())
    private var showMini by mutableStateOf(false)
    private var track by mutableStateOf<TrackSnapshot?>(null)
    private var cover by mutableStateOf<Bitmap?>(null)
    private var reading: Job? = null
    private var settings by mutableStateOf(route.settings)
    private var expanded by mutableStateOf(route.expanded)
    private var retry by mutableIntStateOf(0)
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener { refreshDock() }
    private val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused && panel == null && !route.native && (settings ||
                (route.playback && options.player && track?.sample?.media != null))) openPanel()
        refreshDock()
    }
    private val dp get() = decor.resources.displayMetrics.density

    fun start() {
        if (closed) return
        if (kind == SurfaceKind.PLAYER && options.player) route.playback = true
        decor.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        if (kind != SurfaceKind.PLAYER) {
            decor.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
            scope.launch {
                while (isActive) {
                    refreshDock()
                    delay(850)
                }
            }
        }
        if (settings) openPanel()
    }

    fun update(value: TrackSnapshot?) {
        if (closed) return
        val previous = track
        val song = value?.sample?.media
        track = value
        if (previous?.selection != value?.selection || previous?.sample?.media?.artwork !== song?.artwork ||
            previous?.sample?.media?.artworkUri != song?.artworkUri) {
            reading?.cancel()
            if (value?.selection != previous?.selection || song?.hasArtwork != true) cover = null
            if (song?.hasArtwork == true) {
                reading = scope.launch {
                    val result = loadCover(activity.applicationContext, song)
                    if (value.selection == track?.selection && isActive) cover = result
                }
            }
        }
        if (song == null && !settings) {
            if (kind == SurfaceKind.HOME && previous?.sample?.media != null) {
                route.playback = false
                full(false)
            }
            closePanel()
        } else if (route.playback && options.player && !route.native && song != null) {
            openPanel()
        }
        refreshDock()
    }

    private fun unsafeToCover(): Boolean {
        if (!decor.isAttachedToWindow || !decor.hasWindowFocus() || activity.isFinishing ||
            activity.isDestroyed || activity.isInPictureInPictureMode || activity.currentFocus?.onCheckIsTextEditor() == true) return true
        val insets = decor.rootWindowInsets ?: return true
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 30) insets.isVisible(WindowInsets.Type.ime())
        else insets.systemWindowInsetBottom - insets.stableInsetBottom > 80 * dp
    }

    private fun refreshDock() {
        if (closed || kind == SurfaceKind.PLAYER) return
        guarded {
            if (panel != null || unsafeToCover()) return@guarded removeDock()
            if (kind == SurfaceKind.SETTINGS) return@guarded showEntry()
            val candidates = bars.scan()
            tabs = if (options.navigation) candidates else emptyList()
            showMini = options.mini && bars.hasMini && track?.sample?.media != null &&
                (options.player || bars.canOpenNative)
            if (tabs.isEmpty() && !showMini) {
                removeBars()
                return@guarded showEntry()
            }
            removeEntry()
            val layer = dock ?: ModuleLayer(activity, resources, onFailure).also { new ->
                dock = new
                new.render {
                    val item = if (showMini) track else null
                    BrowseDock(tabs, item, cover, position(item, false),
                        onTab = { key -> guarded { bars.select(key); refreshDock() } },
                        onOpen = ::openPlayer, onAction = submit, onSettings = ::openSettings,
                        modifier = Modifier.fillMaxSize())
                }
            }
            val height = (if (tabs.isNotEmpty()) bars.navigationHeightPx else 0) +
                (if (showMini) bars.miniHeightPx else 0)
            val bottom = bars.bottomOffsetPx(navigation = tabs.isNotEmpty())
            // Lay out the replacement before withdrawing the native click targets.
            layer.dock(decor, ViewGroup.LayoutParams.MATCH_PARENT, height, bottom)
            if (layer.view.isAttachedToWindow && layer.view.hasComposition) {
                bars.replace(tabs.isNotEmpty(), showMini)
            }
        }
    }

    private fun showEntry() {
        // Leave room for the native navigation and mini player even when scanning failed.
        val margin = if (kind == SurfaceKind.HOME) 120 else 16
        @Suppress("DEPRECATION")
        val bottom = (decor.rootWindowInsets?.stableInsetBottom ?: 0) + (margin * dp).roundToInt()
        val layer = entry ?: ModuleLayer(activity, resources, onFailure).also { new ->
            entry = new
            new.render { SettingsEntry(::openSettings) }
        }
        layer.dock(decor, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            bottom, (16 * dp).roundToInt())
    }

    private fun removeEntry() {
        val layer = entry ?: return
        entry = null
        layer.close()
    }

    private fun removeDock() {
        removeEntry()
        removeBars()
    }

    private fun removeBars() {
        bars.restore()
        val layer = dock ?: return
        dock = null
        layer.close()
    }

    private fun openPlayer() = guarded {
        if (!options.player) {
            bars.openNativePlayer()
        } else if (track?.sample?.media != null) {
            route.playback = true
            openPanel()
        }
    }

    private fun openSettings() {
        if (closed) return
        route.settings = true
        settings = true
        openPanel()
    }

    private fun openPanel() = guarded {
        if (panel != null || activity.isFinishing || activity.isDestroyed || activity.isInPictureInPictureMode ||
            !decor.isAttachedToWindow || !decor.hasWindowFocus()) return@guarded
        val window = PlayerWindow(activity, resources, onFailure, ::back)
        panel = window
        window.open { Content(window) }
        removeDock()
        if (route.playback && priorOrientation == null && !activity.isInMultiWindowMode &&
            activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
            priorOrientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        }
    }

    @Composable
    private fun Content(window: PlayerWindow) {
        val item = track
        val prefs = options
        val light = !isSystemInDarkTheme()
        if (settings) {
            SideEffect { window.bars(light) }
            ModuleSettings(prefs, onChange = {
                options = it
                it.save(activity)
                if (!it.lyrics) full(false)
            }, onBack = ::back,
                openOriginal = if (kind == SurfaceKind.PLAYER || (route.playback && bars.canOpenNative)) ::original else null)
        } else if (item != null && item.sample.media != null) {
            val song = checkNotNull(item.sample.media)
            val time = position(item, true)
            val state = key(item.selection, song.songId, song.embeddedLyrics, prefs.lyrics,
                prefs.netease, prefs.ttml, prefs.translations, prefs.roman, retry) {
                produceState<LyricsState>(if (prefs.lyrics) LyricsState.Loading else LyricsState.Missing) {
                    if (!prefs.lyrics) return@produceState
                    value = try {
                        lyrics.load(song.songId, song.embeddedLyrics, prefs.netease, prefs.ttml, prefs.translations, prefs.roman)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { LyricsState.Failed }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val darkBackdrop = prefs.lyrics && (expanded || isWidePlayer(maxWidth, maxHeight))
                SideEffect { window.bars(light && !darkBackdrop) }
                PlayerScreen(item, cover, state.value, time, expanded, prefs.motion, prefs.lyrics,
                    onFullLyrics = ::full, onClose = ::back, onSettings = ::openSettings,
                    onRetry = { retry++ }, onAction = submit)
            }
        }
    }

    @Composable
    private fun position(item: TrackSnapshot?, smooth: Boolean): State<Long?> {
        val clock = item?.sample?.clock
        val duration = item?.sample?.media?.durationMs
        fun now() = clock?.positionAt(SystemClock.elapsedRealtime(), duration, true)
        return key(item?.selection, clock, duration) {
            produceState(now()) {
                if (clock == null || !clock.canAdvance(SystemClock.elapsedRealtime())) return@produceState
                while (isActive && (duration == null || value != duration)) {
                    if (smooth) withFrameNanos { } else delay(240)
                    value = now()
                }
            }
        }
    }

    private fun full(show: Boolean) {
        expanded = show
        route.expanded = show
    }

    private fun original() = guarded {
        route.playback = false
        route.settings = false
        settings = false
        full(false)
        if (kind == SurfaceKind.PLAYER) route.native = true else allowOriginal()
        closePanel()
        if (kind == SurfaceKind.HOME) bars.openNativePlayer()
    }

    private fun back() = guarded {
        if (settings) {
            settings = false
            route.settings = false
            if (route.playback && options.player && track?.sample?.media != null) return@guarded
            route.playback = false
            full(false)
        } else if (expanded) {
            full(false)
            return@guarded
        } else {
            route.playback = false
            if (kind == SurfaceKind.PLAYER) {
                activity.finish()
                return@guarded
            }
        }
        closePanel()
        refreshDock()
    }

    private fun closePanel() {
        val window = panel ?: return
        panel = null
        try {
            window.close()
        } finally {
            priorOrientation?.let { orientation ->
                priorOrientation = null
                if (activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_USER) activity.requestedOrientation = orientation
            }
        }
    }

    private inline fun guarded(action: () -> Unit) {
        if (closed) return
        try { action() } catch (e: Exception) { onFailure(e) } catch (e: LinkageError) { onFailure(e) }
    }

    override fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        decor.viewTreeObserver.takeIf { it.isAlive }?.apply {
            removeOnGlobalLayoutListener(globalLayout)
            removeOnWindowFocusChangeListener(focus)
        }
        runCatching { removeDock() }
        runCatching { closePanel() }
    }
}
