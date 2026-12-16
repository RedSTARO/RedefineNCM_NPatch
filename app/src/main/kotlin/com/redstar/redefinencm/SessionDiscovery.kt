package com.redstar.redefinencm

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Build
import java.util.WeakHashMap
import java.util.concurrent.CancellationException

internal enum class Origin { ACTIVITY, OWN_NOTIFICATION, OWN_PACKAGE, OWN_PROCESS }
internal data class Candidate<T>(val token: T, val owner: String, val origin: Origin)

internal fun <T> ownCandidates(owner: String, sessions: List<Candidate<T>>): List<Candidate<T>> =
    sessions.filter { owner.isNotBlank() && it.owner == owner }.distinctBy { it.token }

// A denied service, incompatible framework method or stale binder affects only that read.
private inline fun <T> available(read: () -> T): T? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: RuntimeException) {
    null
} catch (_: LinkageError) {
    null
}

/** Public sessions in this process only. No strong reference to the service, listener or token. */
internal class ProcessSessions {
    private val sessions = WeakHashMap<MediaSession, Unit>()

    @Synchronized fun update(session: MediaSession, active: Boolean) {
        if (active && available { session.isActive } == true) sessions[session] = Unit else sessions.remove(session)
    }

    @Synchronized fun activeTokens(): List<MediaSession.Token> = sessions.keys.mapNotNull {
        available { if (it.isActive) it.sessionToken else null }
    }
}

internal fun <T : Any> discoverCandidates(
    owner: String,
    activityToken: T?,
    processTokens: () -> List<T>,
    packageTokens: () -> List<T>,
    notificationTokens: () -> List<T>,
    ownerOf: (T) -> String?,
): List<Candidate<T>> {
    val local = available(processTokens).orEmpty()
    val packaged = available(packageTokens).orEmpty()
    val seen = mutableSetOf<T>()
    fun resolve(tokens: List<T>, origin: Origin) = tokens.mapNotNull { token ->
        available {
            if (!seen.add(token)) return@available null
            ownerOf(token)?.let { Candidate(token, it, origin) }
        }
    }

    val owned = ownCandidates(owner,
        resolve(listOfNotNull(activityToken), Origin.ACTIVITY) +
            resolve(local, Origin.OWN_PROCESS) + resolve(packaged, Origin.OWN_PACKAGE)
    )
    // Only a verified result from the package API can replace the notification lookup.
    val candidates = if (owned.any { it.token in packaged }) owned else {
        owned + ownCandidates(owner, resolve(available(notificationTokens).orEmpty(), Origin.OWN_NOTIFICATION))
    }
    // Release can race binder calls. A duplicate from the activity or notification must not
    // resurrect a local session that disappeared while we were checking its owner.
    val active = available(processTokens).orEmpty()
    // Do not elect an old controller while an unexamined local session is starting.
    if (active.any { it !in seen }) return emptyList()
    return candidates.filterNot { it.token in local && it.token !in active }
}

/** Run off the UI thread. No global session enumeration or notification listener permission. */
internal fun discover(
    app: Application, activityToken: MediaSession.Token?, local: ProcessSessions,
): List<Candidate<MediaSession.Token>> = discoverCandidates(
    app.packageName, activityToken, local::activeTokens,
    packageTokens = {
        if (Build.VERSION.SDK_INT >= 37) {
            app.getSystemService(MediaSessionManager::class.java)?.getActiveSessionsForPackage(app.packageName)?.toList().orEmpty()
        } else emptyList()
    },
    notificationTokens = {
        // getActiveNotifications only returns this application's own notifications. Read no text.
        app.getSystemService(NotificationManager::class.java)?.activeNotifications.orEmpty().mapNotNull { posted ->
            available {
                if (posted.packageName != app.packageName) return@available null
                val extras = posted.notification.extras ?: return@available null
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 33) {
                    extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
                } else {
                    extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
                }
            }
        }
    },
    ownerOf = { MediaController(app, it).packageName },
)
