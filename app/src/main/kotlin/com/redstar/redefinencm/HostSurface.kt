package com.redstar.redefinencm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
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
import kotlinx.coroutines.flow.collectLatest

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
    private val buttons by lazy(LazyThreadSafetyMode.NONE) { HostPlayerButtons(activity, slim) }
    private val native by lazy(LazyThreadSafetyMode.NONE) { presentation ?: HostPresentation(activity) }
    private val nativeLyrics by lazy(LazyThreadSafetyMode.NONE) { HostLyrics(activity) }
    private val transport by lazy(LazyThreadSafetyMode.NONE) { HostTransport(activity) }
    private var metadata by mutableStateOf<TrackSnapshot?>(null)
    private var originalCover: Bitmap? = null
    private var focused by mutableStateOf(decor.hasWindowFocus())
    private var buttonState by mutableStateOf<PageButtons?>(null)
    private var checking: Job? = null
    private var buttonRefresh: Job? = null
    private var modeObserver: AutoCloseable? = null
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
    private var seekRefresh by mutableIntStateOf(0)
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
        if (source != null && (panel as? PlayerSlot)?.activeSongPage == true && !settings && focused) {
            native.bindIfMissing(raw.selection, source)
        }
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
        val last = track?.takeIf { it.selection == raw.selection && it.sample.media?.songId == song.songId }
            ?.sample?.clock
        // A confirmed native lyric tick can be available even when the separate UI timer is idle.
        // Keep that availability for the same verified song. This anchor is not replayed as live time.
        val duration = song.durationMs
        val position = if (source == null) null else pausedPosition(raw, state, duration) ?: last?.positionMs?.takeIf {
            duration == null || it <= duration
        } ?: source.positionMs
        val clock = ClockAnchor(position, null, 0f, state)
        val next = raw.copy(sample = raw.sample.copy(media = song, clock = clock, advertised = supported))
        display(next, source?.artwork)
    }

    private fun HostPresentation.Sample.matches(media: Media): Boolean {
        return songId > 0 && (media.songId ?: media.candidateSongId) == songId
    }

    private fun pausedPosition(raw: TrackSnapshot, state: Transport, duration: Long?): Long? {
        if (state != Transport.PAUSED || raw.sample.clock.transport != Transport.PAUSED || duration == null) return null
        return raw.sample.clock.positionMs?.takeIf { it in 0L..duration }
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
            if (panel == null) openPanel() else if (previous != value || !sessionSeen) refreshButtons()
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
            if (transport.submit(action, target) && action == Action.SEEK) seekRefresh++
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
            buttonState?.stillAllows(expected, action) == true &&
            (panel as? PlayerSlot)?.activeSongPage == true && !unsafeToCover()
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
                if (submitted && (action == PageAction.FAVORITE || action == PageAction.MODE && modeObserver == null)) {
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
            modeObserver = buttons.observeMode { guarded { refreshButtons() } }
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
        // Keep the last real sample across settings/focus changes, but only collect while visible.
        val time = item?.let { position(it, !settings && focused) }
        val words = if (item != null && item.sample.media != null) lyricState(item, prefs, !settings)
            else LyricsState.Missing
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
        } else if (item != null && item.sample.media != null && time != null) {
            val backgrounds = remember { SystemBarBackgrounds() }
            val lightBars = backgrounds.darkest?.not() ?: light
            SideEffect { setBars(lightBars) }
            CompositionLocalProvider(LocalSystemBarBackgrounds provides backgrounds) {
                val bound = buttonState
                val fromLyrics = expanded
                PlayerScreen(item, cover, words, time, fromLyrics, prefs.motion, prefs.lyrics,
                    onFullLyrics = ::full, onClose = ::back, onSettings = ::openSettings,
                    onRetry = { retry++ }, onAction = ::requestTransport,
                    onOriginal = ::original, buttons = bound,
                    onPageAction = { action -> if (bound != null) requestButton(bound, action, fromLyrics) })
            }
        }
    }

    @Composable
    private fun lyricState(item: TrackSnapshot, prefs: Options, visible: Boolean): LyricsState {
        if (!prefs.lyrics || item.selection.session <= 0) return LyricsState.Missing
        val song = item.sample.media ?: return LyricsState.Missing
        return key(item.selection, song.songId, song.embeddedLyrics,
            prefs.netease, prefs.ttml, prefs.translations, prefs.roman, retry) {
            val bound = remember { song.songId?.let(nativeLyrics::read) }
            var loaded by remember {
                mutableStateOf(lyrics.cached(song.songId, song.embeddedLyrics, prefs.netease,
                    prefs.ttml, prefs.translations, prefs.roman, host = bound) ?: LyricsState.Loading)
            }
            LaunchedEffect(visible) {
                // Returning from module settings doesn't reload a result for this same selection
                // and source policy. A request still in flight is canceled while settings is open.
                if (!visible || loaded != LyricsState.Loading) return@LaunchedEffect
                loaded = try {
                    // Metadata can precede the verified song object. Don't flash “no lyrics”
                    // on that gap, and don't use a candidate ID for a cache or network lookup.
                    if (song.songId == null && song.candidateSongId != null && song.embeddedLyrics.isNullOrEmpty()) {
                        delay(750L)
                    }
                    lyrics.load(song.songId, song.embeddedLyrics, prefs.netease, prefs.ttml,
                        prefs.translations, prefs.roman, host = bound ?: song.songId?.let(nativeLyrics::read))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { LyricsState.Failed }
            }
            loaded
        }
    }

    @Composable
    private fun position(item: TrackSnapshot, visible: Boolean): State<Long?> {
        val owner = LocalLifecycleOwner.current
        val song = item.sample.media
        // A candidate is just a subscription key. Both native sources check the playing ID
        // before returning any time, and only refreshPresentation can grant network access.
        val id = song?.songId ?: song?.candidateSongId
        val initial = item.sample.clock.positionMs
        if (id == null || item.selection.session <= 0) return rememberUpdatedState(initial)
        val selection = item.selection
        return key(selection, id) {
            val timeline = remember { HostPosition(initial, song?.durationMs) }
            LaunchedEffect(owner, visible) {
                if (!visible) return@LaunchedEffect
                fun current() = track?.takeIf {
                    needsSession && focused && !settings && it.selection == selection &&
                        (it.sample.media?.songId ?: it.sample.media?.candidateSongId) == id
                }
                fun publish(ms: Long, fromLyrics: Boolean, pausedSeek: Boolean = false,
                    sampledAt: Long? = null, speed: Float = 1f) {
                    val live = current() ?: return
                    val duration = live.sample.media?.durationMs
                    if (ms < 0 || (duration != null && ms > duration)) return
                    val first = timeline.time.value == null
                    val now = SystemClock.uptimeMillis()
                    if (fromLyrics) timeline.lyricTick(ms, now, sampledAt ?: now, speed)
                    else timeline.uiTick(ms, now, pausedSeek)
                    // Update the snapshot only when timing has become available, so the seek
                    // capability can recover without rebuilding the player on every lyric tick.
                    val observed = timeline.time.value ?: return
                    if (first && live.sample.media?.songId == null) refreshPresentation()
                    val checked = current() ?: return
                    if (checked.sample.media?.songId == id && checked.sample.clock.positionMs == null) {
                        track = checked.copy(sample = checked.sample.copy(clock =
                            checked.sample.clock.copy(positionMs = observed)))
                    }
                }
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    val lyricListener = native.observeLyricClock(id) { ms, at, speed ->
                        publish(ms, fromLyrics = true, sampledAt = at, speed = speed)
                    }
                    val uiListener = native.observePosition { songId, ms ->
                        if (songId == id) publish(ms, fromLyrics = false)
                    }
                    try {
                        var lastSeek = seekRefresh
                        snapshotFlow {
                            val sessionState = metadata?.sample?.clock?.transport
                            val playing = (sessionState == Transport.PLAYING ||
                                track?.sample?.clock?.transport == Transport.PLAYING) && sessionState != Transport.BUFFERING
                            // An existing layout/session refresh can find the timer after the
                            // initial paused probes stopped. Re-read it, never replay its anchor.
                            Triple(playing, seekRefresh, track?.sample?.clock?.positionMs)
                        }.collectLatest { (playing, seek, _) ->
                            timeline.setPlaying(playing)
                            val pausedSeek = !playing && seek != lastSeek
                            if (seek != lastSeek) timeline.seekStarted(SystemClock.uptimeMillis())
                            lastSeek = seek
                            val paused = metadata?.takeIf { it.selection == selection }?.let { raw ->
                                val sample = current()?.sample ?: return@let null
                                pausedPosition(raw, sample.clock.transport, sample.media?.durationMs)
                            }
                            if (!playing && !pausedSeek && paused != null) {
                                timeline.lyricTick(paused, SystemClock.uptimeMillis())
                                return@collectLatest
                            }
                            var probes = 0
                            var unchanged = 0
                            while (current() != null && (playing || probes++ < 3)) {
                                val wait = timeline.lyricFreshFor(SystemClock.uptimeMillis())
                                // Normally the native song-keyed callbacks deliver the high-rate
                                // clock. Only supplement the older/coarse timer while they are idle.
                                if (wait == 0L || !playing) {
                                    val before = timeline.time.value
                                    native.positionMs(id)?.let { publish(it, fromLyrics = false, pausedSeek = pausedSeek) }
                                    unchanged = if (timeline.time.value != before) 0 else (unchanged + 1).coerceAtMost(3)
                                }
                                delay(when {
                                    !playing -> 150L
                                    wait > 0 -> wait
                                    unchanged >= 3 -> 250L
                                    else -> 50L
                                })
                            }
                        }
                    } finally {
                        timeline.setPlaying(false)
                        uiListener?.close()
                        lyricListener?.close()
                    }
                }
            }
            timeline.time
        }
    }

    private fun full(show: Boolean) {
        if (show != expanded) checking?.cancel()
        expanded = show
        route.expanded = show
    }

    private fun original() = guarded {
        if ((panel as? PlayerSlot)?.activeSongPage == true) {
            track?.sample?.media?.songId?.let { id ->
                native.positionMs(id)?.let { tick ->
                    val item = track ?: return@let
                    val paused = metadata?.takeIf { it.selection == item.selection }?.let { raw ->
                        pausedPosition(raw, item.sample.clock.transport, item.sample.media?.durationMs)
                    }
                    transport.restoreProgress(id, paused ?: tick)
                }
            }
        }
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
        modeObserver?.close()
        modeObserver = null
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
