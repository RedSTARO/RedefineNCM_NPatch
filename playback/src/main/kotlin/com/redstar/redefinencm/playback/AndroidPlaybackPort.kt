package com.redstar.redefinencm.playback

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import java.net.URI

/** Only the platform controller crosses the host/module class loader boundary. */
class AndroidPlaybackPort(
    private val controller: MediaController,
    private val verifiedMusicIds: Boolean = false,
) : PlaybackPort {
    private var callback: MediaController.Callback? = null

    override fun listen(onChange: (stateOnly: Boolean) -> Unit, onDestroyed: () -> Unit) {
        check(callback == null)
        val listener = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = onChange(false)
            override fun onPlaybackStateChanged(state: PlaybackState?) = onChange(true)
            override fun onSessionDestroyed() = onDestroyed()
        }
        callback = listener
        controller.registerCallback(listener, Handler(Looper.getMainLooper()))
    }

    override fun release() {
        val listener = callback ?: return
        callback = null
        controller.unregisterCallback(listener)
    }

    override fun read(previousForStateUpdate: Sample?): Sample {
        val state = controller.playbackState
        val queueId = state?.activeQueueItemId?.takeUnless { it == MediaSession.QueueItem.UNKNOWN_ID.toLong() }
        // A Binder read of metadata can return another copy of the cover on every position tick.
        // A queue transition, metadata event or control validation must still read the real media.
        val unchanged = previousForStateUpdate?.takeIf { it.queueItemId == queueId }?.media
        return Sample(
            media = unchanged ?: controller.metadata?.toMedia(verifiedMusicIds),
            queueItemId = queueId,
            clock = ClockAnchor(
                positionMs = state?.position?.takeIf { it >= 0 },
                sampledAtMs = state?.lastPositionUpdateTime?.takeIf { it > 0 },
                speed = state?.playbackSpeed ?: 0f,
                transport = when (state?.state) {
                    PlaybackState.STATE_PLAYING -> Transport.PLAYING
                    PlaybackState.STATE_PAUSED -> Transport.PAUSED
                    PlaybackState.STATE_STOPPED -> Transport.STOPPED
                    PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> Transport.BUFFERING
                    else -> Transport.UNKNOWN
                },
            ),
            advertised = decodeActions(state?.actions ?: 0L),
        )
    }

    override fun send(action: Action, targetMs: Long?) {
        val controls = controller.transportControls
        when (action) {
            Action.PLAY -> controls.play()
            Action.PAUSE -> controls.pause()
            Action.PREVIOUS -> controls.skipToPrevious()
            Action.NEXT -> controls.skipToNext()
            Action.SEEK -> controls.seekTo(requireNotNull(targetMs))
        }
    }
}

internal fun decodeActions(bits: Long): Set<Action> = buildSet {
    // PLAY_PAUSE by itself advertises a toggle, not support for the explicit commands.
    if (bits and PlaybackState.ACTION_PLAY != 0L) add(Action.PLAY)
    if (bits and PlaybackState.ACTION_PAUSE != 0L) add(Action.PAUSE)
    if (bits and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) add(Action.PREVIOUS)
    if (bits and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) add(Action.NEXT)
    if (bits and PlaybackState.ACTION_SEEK_TO != 0L) add(Action.SEEK)
}

internal fun MediaMetadata.toMedia(verifiedMusicIds: Boolean = false): Media? {
    fun text(key: String, limit: Int = 4096) = runCatching { getText(key) }
        .getOrNull()?.takeIf { it.length in 1..limit && it.isNotBlank() }?.toString()
    val opaque = text(MediaMetadata.METADATA_KEY_MEDIA_ID)
    val uri = text(MediaMetadata.METADATA_KEY_MEDIA_URI)
    val title = text(MediaMetadata.METADATA_KEY_TITLE) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    if (opaque == null && title == null && uri == null) return null
    val artist = text(MediaMetadata.METADATA_KEY_ARTIST) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
    val album = text(MediaMetadata.METADATA_KEY_ALBUM)
    val duration = getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 }
    // 9.6.43 publishes MusicInfo.getFilterMusicId() in MEDIA_ID. Do not apply that
    // convention to another host build, a local path, or a conflicting song URI.
    val numeric = opaque?.takeIf { verifiedMusicIds && numericId.matches(it) &&
        (uri == null || songFromUri(uri) != null) }?.toLongOrNull()
    val bitmap = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON).firstNotNullOfOrNull { key ->
        runCatching { getBitmap(key) }.getOrNull()?.takeUnless { it.isRecycled }
    }
    val cover = text(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: text(MediaMetadata.METADATA_KEY_ART_URI)
        ?: text(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
    // Composite fallback is only an in-process change detector, never a network key.
    val fallback = if (title != null && artist != null && duration != null) {
        listOf(title, artist, album.orEmpty(), duration.toString()).joinToString("") { "${it.length}:$it" }
    } else null
    return Media(
        id = opaque ?: uri?.let { "uri:$it" } ?: fallback?.let { "local:$it" },
        title = title,
        artist = artist, album = album, durationMs = duration,
        hasArtwork = bitmap != null || cover != null, artwork = bitmap, artworkUri = cover,
        songId = (listOfNotNull(uri, opaque).mapNotNull(::songFromUri) + listOfNotNull(numeric))
            .distinct().singleOrNull(),
        embeddedLyrics = listOf("android.media.metadata.LYRICS", "lyrics", "lyric", "lrc")
            .firstNotNullOfOrNull { text(it, 512 * 1024) }
            // Singular LYRIC is frequently a file reference for the system lock screen.
            // Never open, send, or display a path supplied in that field.
            ?: text("android.media.metadata.LYRIC", 512 * 1024)?.takeIf {
                it.contains('\n') && it.trimStart().startsWith('[')
            },
    )
}

private val numericId = Regex("[1-9][0-9]{0,18}")

internal fun songFromUri(value: String): Long? {
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.rawUserInfo != null || uri.port != -1 || uri.rawFragment != null) return null
    val id = when {
        uri.scheme == "orpheus" && uri.rawAuthority == "song" -> uri.rawPath.removePrefix("/")
        uri.scheme == "https" && uri.rawAuthority in setOf("music.163.com", "y.music.163.com") &&
            uri.rawPath in setOf("/song", "/m/song") -> uri.rawQuery?.split('&')
                ?.singleOrNull { it.startsWith("id=") }?.removePrefix("id=")
        else -> null
    }
    return id?.takeIf(numericId::matches)?.toLongOrNull()
}
