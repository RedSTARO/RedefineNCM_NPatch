/*
 * Source policy adapted from RedSTARO/RedefineNCM_KMP, LyricResolver.kt and
 * LyricSourceMode.kt. Modified for the NPatch host, 2026-12-14.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.lyrics

import com.redstar.redefinencm.amll.AmllLyricDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface LyricsState {
    data object Loading : LyricsState
    data object Missing : LyricsState
    data object Failed : LyricsState
    data class Plain(val text: String) : LyricsState
    data class Timed(val document: AmllLyricDocument) : LyricsState
}

/** One instance per player. Neither the cache nor the shared work holds a caller's scope or UI. */
internal class LyricsRepository(
    private val fetch: suspend (LyricEndpoint, Long) -> String? = LyricHttp::get,
) {
    private sealed interface Input {
        data class Embedded(val text: String) : Input
        data class Ttml(val id: Long) : Input
        data class NetEase(val id: Long) : Input
    }

    private class Flight(val task: Deferred<LyricsState>) {
        var waiters = 0
    }

    private val workers = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val flights = mutableMapOf<Input, Flight>()
    private val cache = LinkedHashMap<Input, LyricsState>(8, 0.75f, true)

    /** [songId] must be a confirmed NetEase ID; no title or other matching hints are accepted. */
    suspend fun load(
        songId: Long?,
        embedded: String?,
        allowNetease: Boolean,
        allowTtml: Boolean,
        translated: Boolean,
        roman: Boolean,
    ): LyricsState {
        currentCoroutineContext().ensureActive()
        var failed = embedded != null && embedded.length > MAX_LYRIC_BYTES
        // Filter *before* touching either map. A cached fallback is not a TTML hit, and a change
        // to display options can reuse the same underlying song without another disclosure.
        val inputs = buildList {
            if (!failed && !embedded.isNullOrEmpty()) add(Input.Embedded(embedded))
            if (songId != null && songId > 0) {
                if (allowTtml) add(Input.Ttml(songId))
                if (allowNetease) add(Input.NetEase(songId))
            }
        }
        for (input in inputs) {
            currentCoroutineContext().ensureActive()
            when (val state = shared(input)) {
                is LyricsState.Timed -> return withContext(Dispatchers.Default) {
                    state.forDisplay(translated, roman)
                }
                is LyricsState.Plain -> return state
                LyricsState.Failed -> failed = true
                else -> Unit
            }
        }
        return if (failed) LyricsState.Failed else LyricsState.Missing
    }

    private suspend fun shared(input: Input): LyricsState {
        val flight = synchronized(flights) {
            cache[input]?.let { return it }
            flights.getOrPut(input) {
                Flight(workers.async(start = CoroutineStart.LAZY) { resolve(input) })
            }.also { it.waiters++ }
        }
        try {
            val result = flight.task.await()
            currentCoroutineContext().ensureActive()
            synchronized(flights) {
                // Publish once. A retry after a failed result must start a fresh flight even if
                // another dispatcher has not yet resumed the previous request's last waiter.
                if (flights[input] === flight) {
                    flights.remove(input)
                    if (result is LyricsState.Timed || result is LyricsState.Plain) {
                        cache[input] = result
                        if (cache.size > 6) cache.remove(cache.keys.first())
                    }
                }
            }
            return result
        } finally {
            // The last departing caller removes the entry before cancelling. A new request can
            // start immediately, and a late callback on the old job can no longer write the cache.
            val last = synchronized(flights) {
                --flight.waiters == 0 && flights.remove(input, flight)
            }
            if (last) flight.task.cancel()
        }
    }

    private suspend fun resolve(input: Input): LyricsState = try {
        when (input) {
            is Input.Embedded -> LyricDecoder.embedded(input.text)
            is Input.Ttml -> withTimeoutOrNull(3_000L) {
                val body = fetch(LyricEndpoint.TTML, input.id) ?: return@withTimeoutOrNull LyricsState.Missing
                currentCoroutineContext().ensureActive()
                LyricDecoder.ttml(body)
            } ?: LyricsState.Failed
            is Input.NetEase -> withTimeoutOrNull(6_000L) {
                val body = fetch(LyricEndpoint.NETEASE, input.id)
                currentCoroutineContext().ensureActive()
                // Only a missing v1 route or a successful but empty payload selects the older
                // endpoint. Never make a second request on rejection, throttling or I/O failure.
                body?.let(LyricDecoder::netease)?.let { return@withTimeoutOrNull it }
                currentCoroutineContext().ensureActive()
                fetch(LyricEndpoint.NETEASE_LRC, input.id)?.let(LyricDecoder::netease)
                    ?: LyricsState.Missing
            } ?: LyricsState.Failed
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // HTTP/JSON/XML errors may embed the URL, song ID or body. Do not log or expose them.
        LyricsState.Failed
    } catch (_: StackOverflowError) {
        // Android's recursive JSONTokener has no nesting limit even on a size-limited response.
        LyricsState.Failed
    }
}

private fun LyricsState.Timed.forDisplay(translated: Boolean, roman: Boolean): LyricsState.Timed {
    if (translated && roman) return this
    val lines = document.lines.map { line ->
        line.copy(
            translatedText = line.translatedText.takeIf { translated },
            romanText = line.romanText.takeIf { roman },
            words = if (roman) line.words else line.words.map { it.copy(romanWord = null) },
        )
    }
    // Rebuild groups too: document.copy(lines = ...) would retain the unfiltered main/BG lines.
    return LyricsState.Timed(AmllLyricDocument(lines))
}
