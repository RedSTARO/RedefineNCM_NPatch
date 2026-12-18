package com.leejlredstar.redefinencm.kmp.player

import android.graphics.Bitmap
import androidx.compose.runtime.*
import com.redstar.redefinencm.PageAction
import com.redstar.redefinencm.PageButtons
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.*

/** Read-only presentation adapter. The host, not the KMP player service, owns playback. */
internal class PlatformPlayer(
    private val snapshot: TrackSnapshot,
    val artwork: Bitmap?,
    val timeline: State<Long?>,
    val lyrics: LyricsState,
    val motion: Boolean,
    val showLyrics: Boolean,
    private val onSettings: () -> Unit,
    private val onOriginal: (() -> Unit)?,
    private val onRetry: () -> Unit,
    buttons: PageButtons?,
    private val pageAction: (PageAction) -> Unit,
    private val dispatch: (Selection, Action, Long?) -> Unit,
) {
    val selection = snapshot.selection
    val clock = snapshot.sample.clock
    val currentMedia: State<MediaInfo?> = mutableStateOf(snapshot.sample.media?.let { media ->
        MediaInfo(id = media.id.orEmpty(), title = media.title.orEmpty(), artist = media.artist.orEmpty(),
            albumTitle = media.album.orEmpty(), duration = media.durationMs ?: 0,
            artwork = artwork)
    })
    val playbackOccurrence: State<Long> = mutableStateOf(snapshot.selection.occurrence)
    val isPlaying: State<Boolean> = mutableStateOf(clock.transport == Transport.PLAYING)
    val duration: State<Long> = mutableStateOf(currentMedia.value?.duration ?: 0L)
    val position = derivedStateOf { timeline.value ?: 0L }
    val canSeek by derivedStateOf { Action.SEEK in snapshot.commands && timeline.value != null }
    val canPrevious = Action.PREVIOUS in snapshot.commands
    val canNext = Action.NEXT in snapshot.commands
    private val toggle = if (isPlaying.value) Action.PAUSE else Action.PLAY
    val canToggle = toggle in snapshot.commands
    val canOpenOriginal = onOriginal != null
    val waitingForSession = snapshot.selection.session < 0
    private val controls = buttons?.takeIf { it.selection == snapshot.selection && it.controller.session > 0 }
    val isFavorite = controls?.favorite == true
    val canFavorite = controls?.allows(PageAction.FAVORITE) == true
    val canOpenQueue = controls?.allows(PageAction.QUEUE) == true
    val canComment = controls?.allows(PageAction.COMMENTS) == true
    val canChangeMode = controls?.allows(PageAction.MODE) == true
    val canOpenShuffleSettings = controls?.allows(PageAction.SHUFFLE_SETTINGS) == true
    val playMode = controls?.mode

    fun favorite() { if (canFavorite) pageAction(PageAction.FAVORITE) }
    fun openQueue() { if (canOpenQueue) pageAction(PageAction.QUEUE) }
    fun openComments() { if (canComment) pageAction(PageAction.COMMENTS) }
    fun changeMode() { if (canChangeMode) pageAction(PageAction.MODE) }
    fun openShuffleSettings() { if (canOpenShuffleSettings) pageAction(PageAction.SHUFFLE_SETTINGS) }

    fun togglePlayPause() = send(toggle)
    fun seekToPrevious() = send(Action.PREVIOUS)
    fun seekToNext() = send(Action.NEXT)
    fun seekTo(position: Long) = send(Action.SEEK, position)
    fun openSettings() = onSettings()
    fun openOriginal() { onOriginal?.invoke() }
    fun retry() = onRetry()

    private fun send(action: Action, target: Long? = null) {
        if (snapshot.accepts(action, target) && (action != Action.SEEK || canSeek)) {
            dispatch(snapshot.selection, action, target)
        }
    }
}

@Composable
internal fun rememberHostPlayer(
    snapshot: TrackSnapshot,
    artwork: Bitmap?,
    position: State<Long?>,
    onAction: (Selection, Action, Long?) -> Unit,
    lyrics: LyricsState = LyricsState.Missing,
    motion: Boolean = true,
    showLyrics: Boolean = false,
    onSettings: () -> Unit = {},
    onOriginal: (() -> Unit)? = null,
    onRetry: () -> Unit = {},
    buttons: PageButtons? = null,
    onPageAction: (PageAction) -> Unit = {},
): PlatformPlayer {
    val latest by rememberUpdatedState(snapshot)
    val submit by rememberUpdatedState(onAction)
    return remember(snapshot, artwork, position, lyrics, motion, showLyrics, onSettings, onOriginal, onRetry,
        buttons, onPageAction) {
        PlatformPlayer(snapshot, artwork?.takeUnless { it.isRecycled }, position, lyrics, motion, showLyrics,
            onSettings, onOriginal, { if (snapshot.selection == latest.selection) onRetry() }, buttons, { action ->
                if (snapshot.selection == latest.selection) onPageAction(action)
            }) { selection, action, target ->
            if (selection == latest.selection && latest.accepts(action, target)) submit(selection, action, target)
        }
    }
}
