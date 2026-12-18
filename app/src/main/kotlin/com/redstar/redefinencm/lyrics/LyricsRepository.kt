/*
 * Source policy adapted from RedSTARO/RedefineNCM_KMP, LyricResolver.kt and
 * LyricSourceMode.kt. Modified for the NPatch host, 2026-12-14.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.lyrics

import com.redstar.redefinencm.HostLyricPayload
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
    private val ttmlFallbackWaitMs: Long = 1_500L,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val fetch: suspend (LyricEndpoint, Long) -> String? = LyricHttp::get,
) {
    private sealed interface Input {
        data class Embedded(val text: String) : Input
        data class Host(val id: Long, val payload: HostLyricPayload) : Input
        data class Ttml(val id: Long) : Input
        data class NetEase(val id: Long) : Input
    }

    private class Flight(val task: Deferred<LyricsState>) {
        var waiters = 0
    }

    private data class Display(val translated: Boolean, val roman: Boolean)

    private class Cached(val source: LyricsState) {
        // Keep at most one derived variant so changing display options cannot grow the cache.
        var variant: Pair<Display, LyricsState.Timed>? = null

        fun formatted(display: Display): LyricsState? = when {
            source is LyricsState.Plain || display.translated && display.roman -> source
            else -> variant?.takeIf { it.first == display }?.second
        }
    }

    private val workers = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val flights = mutableMapOf<Input, Flight>()
    private val cache = LinkedHashMap<Input, Cached>(8, 0.75f, true)
    // A TTML 404 is common and definitive for a short time. Keep it apart from successful
    // lyrics, and never cache timeouts, malformed responses or other retryable errors here.
    private val ttmlMisses = LinkedHashMap<Input.Ttml, Long>(16, 0.75f, true)

    /** Read an already formatted hit without dispatching work. Never skip an untried source. */
    fun cached(
        songId: Long?,
        embedded: String?,
        allowNetease: Boolean,
        allowTtml: Boolean,
        translated: Boolean,
        roman: Boolean,
        host: HostLyricPayload? = null,
    ): LyricsState? = synchronized(flights) {
        val display = Display(translated, roman)
        for (input in inputs(songId, embedded, allowNetease, allowTtml, host)) {
            cache[input]?.let { return it.formatted(display) }
            if (input !is Input.Ttml || !hasTtmlMiss(input)) return null
        }
        null
    }

    /** [songId] must be a confirmed NetEase ID; no title or other matching hints are accepted. */
    suspend fun load(
        songId: Long?,
        embedded: String?,
        allowNetease: Boolean,
        allowTtml: Boolean,
        translated: Boolean,
        roman: Boolean,
        host: HostLyricPayload? = null,
    ): LyricsState {
        currentCoroutineContext().ensureActive()
        var failed = embedded != null && embedded.length > MAX_LYRIC_BYTES
        val display = Display(translated, roman)
        for (input in inputs(songId, embedded, allowNetease, allowTtml, host)) {
            currentCoroutineContext().ensureActive()
            val state = if (input is Input.Ttml && allowNetease) {
                // Respect source priority, but don't add the full community timeout to every
                // slow fallback. No parallel disclosure; TTML-only keeps its normal deadline.
                withTimeoutOrNull(ttmlFallbackWaitMs) { shared(input) } ?: LyricsState.Failed
            } else shared(input)
            when (state) {
                is LyricsState.Timed -> return format(input, state, display)
                is LyricsState.Plain -> return state
                LyricsState.Failed -> failed = true
                else -> Unit
            }
        }
        return if (failed) LyricsState.Failed else LyricsState.Missing
    }

    // Filter *before* touching the cache. A hit cannot enable another source or bypass priority.
    private fun inputs(songId: Long?, embedded: String?, allowNetease: Boolean, allowTtml: Boolean,
        host: HostLyricPayload?) = buildList {
        if (!embedded.isNullOrEmpty() && embedded.length <= MAX_LYRIC_BYTES) add(Input.Embedded(embedded))
        if (songId != null && songId > 0) {
            if (host != null) add(Input.Host(songId, host))
            if (allowTtml) add(Input.Ttml(songId))
            if (allowNetease) add(Input.NetEase(songId))
        }
    }

    private suspend fun format(input: Input, value: LyricsState.Timed, display: Display): LyricsState {
        synchronized(flights) { cache[input]?.takeIf { it.source === value }?.formatted(display) }?.let { return it }
        val result = withContext(Dispatchers.Default) { value.forDisplay(display.translated, display.roman) }
        synchronized(flights) {
            cache[input]?.takeIf { it.source === value }?.variant = display to result
        }
        return result
    }

    // Call under the same lock as reads/writes to both LRU maps.
    private fun hasTtmlMiss(input: Input.Ttml): Boolean {
        val expires = ttmlMisses[input] ?: return false
        if (elapsedMs() < expires) return true
        ttmlMisses.remove(input)
        return false
    }

    private suspend fun shared(input: Input): LyricsState {
        val flight = synchronized(flights) {
            cache[input]?.let { return it.source }
            if (input is Input.Ttml && hasTtmlMiss(input)) return LyricsState.Missing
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
                        cache[input] = Cached(result)
                        if (cache.size > 6) cache.remove(cache.keys.first())
                    } else if (input is Input.Ttml && result == LyricsState.Missing) {
                        ttmlMisses[input] = elapsedMs() + 60_000L
                        if (ttmlMisses.size > 24) ttmlMisses.remove(ttmlMisses.keys.first())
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
            is Input.Host -> LyricDecoder.host(input.payload).let {
                // Only an actual timeline beats an explicitly enabled network source.
                if (it is LyricsState.Timed) it else LyricsState.Missing
            }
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
    if ((translated || !document.hasTranslatedLyrics) && (roman || !document.hasRomanLyrics)) return this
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
