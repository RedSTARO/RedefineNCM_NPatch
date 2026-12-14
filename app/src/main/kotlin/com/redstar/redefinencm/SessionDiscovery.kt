package com.redstar.redefinencm

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Build
import java.util.WeakHashMap

internal enum class Origin { ACTIVITY, OWN_NOTIFICATION, OWN_PACKAGE, OWN_PROCESS }
internal data class Candidate<T>(val token: T, val owner: String, val origin: Origin)

internal fun <T> ownCandidates(sessions: List<Candidate<T>>): List<Candidate<T>> =
    sessions.filter { it.owner == HOST }.distinctBy { it.token }

/** Public sessions in this process only. No strong reference to the service, listener or token. */
internal class ProcessSessions {
    private val sessions = WeakHashMap<MediaSession, Unit>()

    @Synchronized fun update(session: MediaSession, active: Boolean) {
        if (active && session.isActive) sessions[session] = Unit else sessions.remove(session)
    }

    @Synchronized fun activeTokens(): List<MediaSession.Token> = sessions.keys.mapNotNull {
        if (it.isActive) it.sessionToken else null
    }
}

/** Run off the UI thread. No global session enumeration or notification listener permission. */
internal fun discover(
    app: Application, activityToken: MediaSession.Token?, local: ProcessSessions,
): List<Candidate<MediaSession.Token>> {
    val candidates = linkedMapOf<MediaSession.Token, Origin>()
    if (activityToken != null) candidates[activityToken] = Origin.ACTIVITY
    local.activeTokens().forEach { candidates.putIfAbsent(it, Origin.OWN_PROCESS) }
    if (Build.VERSION.SDK_INT >= 37) {
        val manager = app.getSystemService(MediaSessionManager::class.java)
        manager?.getActiveSessionsForPackage(HOST)?.forEach { candidates.putIfAbsent(it, Origin.OWN_PACKAGE) }
    }
    if (Build.VERSION.SDK_INT < 37 || candidates.isEmpty()) {
        val manager = app.getSystemService(NotificationManager::class.java)
        // getActiveNotifications only returns this application's own notifications. Read no text.
        manager?.activeNotifications?.forEach { posted ->
            if (posted.packageName != HOST) return@forEach
            val extras = posted.notification.extras ?: return@forEach
            @Suppress("DEPRECATION")
            val token = if (Build.VERSION.SDK_INT >= 33) {
                extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            } else {
                extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
            }
            if (token != null) candidates.putIfAbsent(token, Origin.OWN_NOTIFICATION)
        }
    }
    return ownCandidates(candidates.mapNotNull { (token, origin) ->
        val owner = MediaController(app, token).packageName ?: return@mapNotNull null
        Candidate(token, owner, origin)
    })
}
