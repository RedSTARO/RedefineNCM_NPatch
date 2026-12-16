package com.redstar.redefinencm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.leejlredstar.redefinencm.kmp.ui.theme.LocalSystemBarBackgrounds
import com.leejlredstar.redefinencm.kmp.ui.theme.SystemBarBackgrounds
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.*
import com.redstar.redefinencm.ui.*
import kotlinx.coroutines.*

/** A foreground activity owns exactly one set of views, gestures, artwork and lyric jobs. */
internal class HostSurface(
    val activity: Activity,
    private val kind: SurfaceKind,
    private val resources: Resources,
    private val route: Route,
    val scope: CoroutineScope,
    private val lyrics: LyricsRepository,
    private val onFailure: (Throwable) -> Unit,
    private val songPage: HostSong? = if (kind == SurfaceKind.PLAYER) HostSong(activity.window.decorView) else null,
    private val verifySelection: suspend (Selection) -> Boolean = { false },
    presentation: HostPresentation? = null,
    private val slim: SlimStore? = null,
) : AutoCloseable {
    private val decor = activity.window.decorView as FrameLayout
    private var panel: AutoCloseable? = null
    private val buttons by lazy(LazyThreadSafetyMode.NONE) { HostPlayerButtons(activity) }
    private val native by lazy(LazyThreadSafetyMode.NONE) { presentation ?: HostPresentation(activity) }
    private val transport by lazy(LazyThreadSafetyMode.NONE) { HostTransport(activity) }
    private var metadata: TrackSnapshot? = null
    private var originalCover: Bitmap? = null
    private var focused by mutableStateOf(decor.hasWindowFocus())
    private var buttonState by mutableStateOf<PageButtons?>(null)
    private var checking: Job? = null
    private var buttonRefresh: Job? = null
    private var priorOrientation: Int? = null
    private var closed = false
    private var options by mutableStateOf(Options())
    private var active = false
    private var sessionSeen = false
    private var emptyController: Selection? = null
    private var discoveryComplete = false
    private var track by mutableStateOf<TrackSnapshot?>(null)
    private var cover by mutableStateOf<Bitmap?>(null)
    private var reading: Job? = null
    private var settings by mutableStateOf(route.settings)
    private var slimSettings by mutableStateOf(route.slimSettings && slim != null)
    private var tabEditor by mutableStateOf(route.tabEditor && slimSettings)
    private var expanded by mutableStateOf(route.expanded)
    private var retry by mutableIntStateOf(0)
    private val afterFocus = Runnable { if (active && !closed && decor.hasWindowFocus()) tryPlayer() }
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener {
        if (kind == SurfaceKind.PLAYER) tryPlayer() else if (settings && panel == null) openPanel()
    }
    private val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        this.focused = focused
        if (focused) {
            if (kind == SurfaceKind.PLAYER) {
                tryPlayer()
                if (panel == null && route.playback) decor.postOnAnimation(afterFocus)
            }
            if (settings && panel == null) openPanel()
        } else checking?.cancel()
    }
    private val dp get() = decor.resources.displayMetrics.density
    val needsSession get() = active && kind == SurfaceKind.PLAYER && options.player && !route.native && route.playback

    fun start(): Boolean {
        if (closed || active) return false
        active = true
        options = Options.load(activity)
        discoveryComplete = false
        if (kind == SurfaceKind.PLAYER) route.playback = options.player && !route.native
        decor.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        decor.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
        if (settings && !route.native) openPanel()
        return active
    }

    fun update(value: TrackSnapshot?) {
        if (!needsSession) return
        // STOPPED can still be an attached, uniquely owned controller. Keep its generation
        // separate from HostSong's local selection. It grants no transport or lyrics access.
        emptyController = value?.takeIf { it.sample.media == null &&
            (it.sample.clock.transport == Transport.STOPPED || it.sample.clock.transport == Transport.UNKNOWN)
        }?.selection
        if (value?.sample?.media != null) sessionSeen = true
        else if (!sessionSeen) return tryPlayer()
        metadata = value
        refreshPresentation()
    }

    // Even a missing token or unchanged snapshot must advance the initial mount. Once a
    // controller has supplied real metadata, losing it restores the native player.
    fun discovered() {
        if (!needsSession) return
        discoveryComplete = true
        tryPlayer()
    }

    private fun tryPlayer() {
        if (!needsSession) return
        if (unsafeToCover()) return
        if (sessionSeen) {
            refreshPresentation()
            if (panel != null) refreshButtons()
            return
        }
        if (discoveryComplete) {
            val local = songPage?.read()
            if (local !== track) return display(local)
            if (panel != null) return refreshButtons()
        }
        if (track?.sample?.media != null || settings) openPanel()
    }

    // Only bind an opaque numeric MEDIA_ID when the native engine independently confirms it.
    // Keep the original observation so a delayed host update never borrows the previous song.
    private fun refreshPresentation() {
        val raw = metadata
        val media = raw?.sample?.media
        if (media == null) return display(null)
        val source = native.read()?.takeIf { it.matches(media) }
        val supported = if (source?.playing != null) transport.supported() else emptySet()
        val state = when {
            Action.PAUSE in supported -> Transport.PLAYING
            Action.PLAY in supported -> Transport.PAUSED
            source?.playing == true -> Transport.PLAYING
            source?.playing == false -> Transport.PAUSED
            else -> Transport.UNKNOWN
        }
        val song = media.copy(songId = source?.songId ?: media.songId,
            durationMs = source?.durationMs ?: media.durationMs)
        // Don't recompose the entire deck on each native layout/tick. The renderer observes
        // the timer independently; only a state or timing-availability change needs a new clock.
        val last = track?.takeIf { it.selection == raw.selection }?.sample?.clock
        val clock = last?.takeIf { state == it.transport && state == Transport.PLAYING &&
            (it.positionMs != null) == (source?.positionMs != null) }
            ?: ClockAnchor(source?.positionMs, null, 0f, state)
        val next = raw.copy(sample = raw.sample.copy(media = song, clock = clock, advertised = supported))
        display(next, source?.artwork)
    }

    private fun HostPresentation.Sample.matches(media: Media): Boolean {
        return songId > 0 && (media.songId ?: media.candidateSongId) == songId
    }

    private fun display(value: TrackSnapshot?, bitmap: Bitmap? = null) {
        val previous = track
        val song = value?.sample?.media
        track = value
        if (previous?.selection != value?.selection) clearButtons()
        if (previous?.selection != value?.selection || originalCover !== bitmap) {
            reading?.cancel()
            originalCover = bitmap
            cover = null
            if (bitmap != null && value != null) {
                reading = scope.launch {
                    val result = copyCover(bitmap)
                    if (value.selection == track?.selection && originalCover === bitmap && isActive) {
                        if (result != null && native.read()?.artwork === bitmap) cover = result
                        else originalCover = null
                    }
                }
            }
        }
        if (song == null && !settings) {
            closePanel()
        } else if (needsSession && song != null) {
            if (panel == null) openPanel() else if (previous?.selection != value.selection || !sessionSeen) refreshButtons()
        }
    }

    private fun requestTransport(key: Selection, action: Action, target: Long?) {
        val lyricsPage = expanded
        fun current() = needsSession && !settings && lyricsPage == expanded && !unsafeToCover() &&
            (panel as? PlayerSlot)?.activeSongPage == true && key == track?.selection &&
            track?.accepts(action, target) == true
        if (checking?.isActive == true || !current()) return
        checking = scope.launch {
            if (!verifySelection(key) || !current()) return@launch
            // Re-read the host on this main-thread turn. Never replay a failed business call.
            refreshPresentation()
            if (!current()) return@launch
            transport.submit(action, target)
            if (needsSession && key == track?.selection && !unsafeToCover()) refreshPresentation()
        }
    }

    private fun clearButtons() {
        checking?.cancel()
        checking = null
        buttonRefresh?.cancel()
        buttonRefresh = null
        buttonState = null
    }

    private fun readButtons(): PageButtons? {
        val item = track ?: return null
        val controller = if (sessionSeen) item.selection else emptyController ?: return null
        return buttons.read(item, controller)
    }

    private fun refreshButtons() {
        buttonState = if (needsSession && !settings && (panel as? PlayerSlot)?.activeSongPage == true) {
            readButtons()
        } else null
    }

    private fun requestButton(expected: PageButtons, action: PageAction, fromLyrics: Boolean) {
        val key = expected.selection
        fun current() = needsSession && !settings && fromLyrics == expanded && key == track?.selection &&
            expected == buttonState && (panel as? PlayerSlot)?.activeSongPage == true && !unsafeToCover()
        if (!expected.allows(action) || checking?.isActive == true || !current()) return
        checking = scope.launch {
            if (!verifySelection(expected.controller) || !current()) return@launch
            if (key.session < 0 && (expected.controller != emptyController || songPage?.read()?.selection != key)) {
                tryPlayer()
                return@launch
            }
            val item = track ?: return@launch
            guarded {
                // The host can update the store while session discovery is in flight. Re-read it
                // inside request, on this same main-thread turn, before entering a business method.
                val submitted = buttons.request(item, expected, action, fromLyrics)
                if (!needsSession || key != track?.selection) return@guarded
                refreshButtons()
                if (submitted && (action == PageAction.FAVORITE || action == PageAction.MODE)) {
                    // Asynchronous store changes may not request layout. Bound this follow-up
                    // to one gesture; normal resync uses existing layout/focus/session events.
                    buttonRefresh?.cancel()
                    buttonRefresh = scope.launch {
                        for (wait in listOf(100L, 350L, 900L)) {
                            delay(wait)
                            if (!needsSession || key != track?.selection || settings) break
                            refreshButtons()
                        }
                    }
                }
            }
        }
    }

    private fun unsafeToCover(): Boolean {
        if (!decor.isAttachedToWindow || !decor.hasWindowFocus() || activity.isFinishing ||
            activity.isDestroyed || activity.isInPictureInPictureMode || activity.currentFocus?.onCheckIsTextEditor() == true) return true
        val insets = decor.rootWindowInsets ?: return true
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 30) insets.isVisible(WindowInsets.Type.ime())
        else insets.systemWindowInsetBottom - insets.stableInsetBottom > 80 * dp
    }

    private fun openSettings() {
        if (closed) return
        clearButtons()
        route.settings = true
        settings = true
        openPanel()
    }

    private fun openPanel() = guarded {
        if (!active || route.native || panel != null || unsafeToCover()) return@guarded
        if (kind == SurfaceKind.PLAYER) {
            if (!route.playback || !options.player) return@guarded
            val slot = PlayerSlot(activity, resources, onFailure, ::back)
            if (!slot.open(onSongReady = {
                // Populate the first composition as well as later session/focus updates.
                if (!settings) buttonState = readButtons()
            }) { Content(slot::bars) }) return@guarded
            panel = slot
            Log.d(TAG, "Player mounted in place: session=$sessionSeen")
        } else {
            if (!settings) return@guarded
            val window = SettingsWindow(activity, resources, onFailure, ::back)
            panel = window
            window.open { Content(window::bars) }
        }
        if (route.playback && priorOrientation == null && !activity.isInMultiWindowMode &&
            activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
            priorOrientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        }
    }

    @Composable
    private fun Content(setBars: (Boolean) -> Unit) {
        val item = track
        val prefs = options
        val light = !isSystemInDarkTheme()
        if (settings) {
            SideEffect { setBars(light) }
            ModuleSettings(prefs, onChange = {
                options = it
                it.save(activity)
                if (!it.lyrics) full(false)
            }, onBack = ::back, slim = slim, showSlim = slimSettings,
                openSlim = { route.slimSettings = true; slimSettings = true },
                showTabs = tabEditor, openTabs = { route.tabEditor = true; tabEditor = true },
                openOriginal = if (kind == SurfaceKind.PLAYER) ::original else null)
        } else if (item != null && item.sample.media != null) {
            val song = checkNotNull(item.sample.media)
            val time = position(item)
            val state = key(item.selection, song.songId, song.embeddedLyrics, prefs.lyrics,
                prefs.netease, prefs.ttml, prefs.translations, prefs.roman, retry) {
                produceState<LyricsState>(if (prefs.lyrics) LyricsState.Loading else LyricsState.Missing) {
                    if (!prefs.lyrics || item.selection.session < 0) {
                        value = LyricsState.Missing
                        return@produceState
                    }
                    value = try {
                        lyrics.load(song.songId, song.embeddedLyrics, prefs.netease, prefs.ttml, prefs.translations, prefs.roman)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { LyricsState.Failed }
                }
            }
            val backgrounds = remember { SystemBarBackgrounds() }
            val lightBars = backgrounds.darkest?.not() ?: light
            SideEffect { setBars(lightBars) }
            CompositionLocalProvider(LocalSystemBarBackgrounds provides backgrounds) {
                val bound = buttonState
                val fromLyrics = expanded
                PlayerScreen(item, cover, state.value, time, fromLyrics, prefs.motion, prefs.lyrics,
                    onFullLyrics = ::full, onClose = ::back, onSettings = ::openSettings,
                    onRetry = { retry++ }, onAction = ::requestTransport,
                    onOriginal = ::original, buttons = bound,
                    onPageAction = { action -> if (bound != null) requestButton(bound, action, fromLyrics) })
            }
        }
    }

    @Composable
    private fun position(item: TrackSnapshot): State<Long?> {
        val owner = LocalLifecycleOwner.current
        val song = item.sample.media
        val id = song?.songId
        val duration = song?.durationMs
        val playing = item.sample.clock.transport == Transport.PLAYING
        val initial = item.sample.clock.positionMs
        val visible = focused
        return key(item.selection, id, duration) {
            produceState(initial, owner, visible, playing, initial) {
                value = initial
                if (!visible || id == null || item.selection.session < 0) return@produceState
                fun readTime() = native.positionMs(id)?.takeIf { duration == null || it <= duration }
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    val listener = native.observePosition { songId, _ ->
                        if (songId == id && track?.selection == item.selection) value = readTime()
                    }
                    try {
                        // The public tick is coarse. Read the same timer's millisecond field for
                        // smooth lyrics; never advance it ourselves or acquire the native audio lock.
                        do {
                            value = readTime()
                            if (!playing) awaitCancellation()
                            delay(50L)
                        } while (isActive)
                    } finally { listener?.close() }
                }
            }
        }
    }

    private fun full(show: Boolean) {
        if (show != expanded) checking?.cancel()
        expanded = show
        route.expanded = show
    }

    private fun original() = guarded {
        route.playback = false
        route.slimSettings = false
        slimSettings = false
        route.tabEditor = false
        tabEditor = false
        route.settings = false
        settings = false
        full(false)
        route.native = true
        closePanel()
    }

    private fun back() = guarded {
        if (settings && tabEditor) {
            route.tabEditor = false
            tabEditor = false
            return@guarded
        }
        if (settings && slimSettings) {
            route.slimSettings = false
            slimSettings = false
            return@guarded
        }
        if (settings) {
            settings = false
            route.settings = false
            if (route.playback && options.player && track?.sample?.media != null) {
                refreshButtons()
                return@guarded
            }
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
    }

    private fun closePanel() {
        val window = panel ?: return
        panel = null
        clearButtons()
        reading?.cancel()
        originalCover = null
        cover = null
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
        active = false
        scope.cancel()
        decor.removeCallbacks(afterFocus)
        decor.viewTreeObserver.takeIf { it.isAlive }?.apply {
            removeOnGlobalLayoutListener(globalLayout)
            removeOnWindowFocusChangeListener(focus)
        }
        runCatching { closePanel() }
    }
}
