// SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.lyrics

import com.redstar.redefinencm.HostLyricPayload
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRepositoryTest {
    private val official = """{"code":200,"lrc":{"lyric":"[00:01.00]A"}}"""
    private val ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <head><iTunesMetadata><transliterations><transliteration xml:lang="ja-Latn">
            <text for="row"><span begin="1s" end="2s">x</span></text>
          </transliteration></transliterations></iTunesMetadata></head>
          <body><div><p key="row" begin="1s" end="3s">
            <span begin="1s" end="2s">X</span><span begin="2s" end="3s">Y</span>
            <span ttm:role="x-translation">译</span>
            <span ttm:role="x-bg" begin="2s" end="3s">(Z)</span>
          </p></div></body>
        </tt>
    """.trimIndent()

    private suspend fun LyricsRepository.read(
        id: Long? = 1L,
        local: String? = null,
        netease: Boolean = true,
        amll: Boolean = false,
        translated: Boolean = true,
        roman: Boolean = true,
    ) = load(id, local, netease, amll, translated, roman)

    private fun LyricsState.document() = (this as LyricsState.Timed).document

    @Test fun embeddedFormatsWinOverAllNetworkSources() = runBlocking {
        val repo = LyricsRepository { _, _ -> throw AssertionError("unexpected network") }
        val lrc = "\uFEFF[ar:test]\n[00:01:20]A\n[00:01.20](B)\n[00:03.00]C"
        val doc = repo.read(local = lrc, amll = true).document()
        assertEquals(2, doc.groups.size)
        assertEquals(1_200L, doc.lines.first().sourceStartTimeMs)
        assertEquals("B", doc.groups.first().backgroundLine?.mainText)
        assertTrue(doc.lines.last().endTimeMs > 3_000L)

        val yrc = "{\"t\":0,\"c\":[]}\n[5000,800](0,400,0)甲(400,400,0)乙"
        val words = repo.read(id = null, local = yrc).document().lines.single().words
        assertEquals(listOf(5_000L, 5_400L), words.map { it.startTimeMs })
        assertEquals("XY", repo.read(local = ttml, netease = false).document().lines.first().mainText)
        val keyless = "<tt><body><p begin=\"1s\" end=\"2s\">Z</p></body></tt>"
        assertEquals("Z", repo.read(local = keyless).document().lines.single().mainText)
        assertEquals(LyricsState.Plain("A\nB"), repo.read(local = "[ti:test]\nA\r\nB", amll = true))
    }

    @Test fun gatesAreCheckedBeforeCacheAndBeforeNetwork() = runBlocking {
        val calls = mutableListOf<LyricEndpoint>()
        val repo = LyricsRepository { endpoint, _ ->
            calls += endpoint
            if (endpoint == LyricEndpoint.TTML) ttml else official
        }
        for (id in listOf(null, 0L, -1L)) assertEquals(LyricsState.Missing, repo.read(id, amll = true))
        assertEquals("A", repo.read().document().lines.single().mainText)
        assertEquals("XY", repo.read(amll = true).document().lines.first().mainText)
        assertEquals("A", repo.read().document().lines.single().mainText)
        assertEquals(LyricsState.Missing, repo.read(netease = false))
        assertEquals(LyricsState.Plain("local"), repo.read(local = "local", amll = true))
        assertEquals(listOf(LyricEndpoint.NETEASE, LyricEndpoint.TTML), calls)
    }

    @Test fun malformedOrExcessiveLocalInputCannotBecomeRawLyrics() = runBlocking {
        val repo = LyricsRepository { _, _ -> throw AssertionError("unexpected network") }
        assertEquals(LyricsState.Missing, repo.read(null, "content://example.invalid/lyrics"))
        assertEquals(LyricsState.Missing, repo.read(null, "/storage/example.lrc"))
        assertEquals(LyricsState.Failed, repo.read(null, "[1000,500]broken"))
        assertEquals(LyricsState.Failed, repo.read(null, "[00:01]".repeat(65) + "A"))
        assertEquals(LyricsState.Failed, repo.read(null, "<tt><broken>"))
    }

    @Test fun invalidWordTimesAndOversizedSupplementDoNotHideValidLrc() = runBlocking {
        val repo = LyricsRepository { _, _ ->
            """{"code":200,"lrc":{"lyric":"[00:02.00]B"},"yrc":{"lyric":"[70000000,500](0,500,0)A"},
               "tlyric":{"lyric":"[00:02]${"T".repeat(16_384)}"},"romalrc":{"lyric":"[00:02]R"}}"""
        }
        val line = repo.read().document().lines.single()
        assertEquals("B", line.mainText)
        assertNull(line.translatedText)
        assertEquals("R", line.romanText)
    }

    @Test fun displayTogglesRebuildTtmlGroupsWithoutAnotherDisclosure() = runBlocking {
        var calls = 0
        val repo = LyricsRepository { _, _ -> calls++; ttml }
        val hidden = repo.read(netease = false, amll = true, translated = false, roman = false).document()
        assertFalse(hidden.hasTranslatedLyrics)
        assertFalse(hidden.hasRomanLyrics)
        assertNull(hidden.groups.single().mainLine.translatedText)
        assertNull(hidden.groups.single().mainLine.words.first().romanWord)
        val visible = repo.read(amll = true).document().groups.single()
        assertEquals("译", visible.mainLine.translatedText)
        assertEquals("x", visible.mainLine.words.first().romanWord)
        assertEquals("Z", visible.backgroundLine?.mainText)
        assertEquals(1, calls)
    }

    @Test fun neteasePrefersYrcAndAlignsOnlyNearbySupplements() = runBlocking {
        val repo = LyricsRepository { _, _ ->
            """{"code":200,"lrc":{"lyric":"[00:05.00]L"},"yrc":{"lyric":"[5000,800](0,400,0)A(400,400,0)B"},
               "ytlrc":{"lyric":"[00:05:85]T"},"tlyric":{"lyric":"[00:05.00]other"},
               "romalrc":{"lyric":"[00:05.851]R"}}"""
        }
        val doc = repo.read().document()
        assertTrue(doc.hasWordTiming)
        assertEquals("AB", doc.lines.single().mainText)
        assertEquals("T", doc.lines.single().translatedText)
        assertNull(doc.lines.single().romanText)
    }

    @Test fun loadedNativeLyricsAvoidFetchingAndDoNotRequireNetworkOptions() = runBlocking {
        val repo = LyricsRepository { _, _ -> throw AssertionError("unexpected network") }
        val host = HostLyricPayload("[00:05.00]L", "[5000,800](5000,400,0)A(5400,400,0)B",
            "[00:05.00]lrc version", "[00:05.00]host translation", "", "[00:05.00]host roman")
        val line = repo.load(30L, null, false, false, true, false, host).document().lines.single()
        assertEquals("AB", line.mainText)
        assertEquals(listOf(5_000L, 5_400L), line.words.map { it.startTimeMs })
        assertEquals("host translation", line.translatedText)
        assertNull(line.romanText)
        val embedded = repo.load(30L, "[00:05.00]Embedded", true, true, true, false, host)
        assertEquals("Embedded", embedded.document().lines.single().mainText)
        assertEquals(LyricsState.Missing, repo.load(null, null, true, true, true, false, host))
    }

    @Test fun formattedFastHitIsScopedToExactSongSourcesAndDisplayOptions() = runBlocking {
        var calls = 0
        val repo = LyricsRepository { _, _ -> calls++; official }
        val first = repo.read(1L, roman = false)
        assertSame(first, repo.cached(1L, null, true, false, true, false))
        assertSame(first, repo.read(1L, roman = false))
        assertNull(repo.cached(2L, null, true, false, true, false))
        assertNull(repo.cached(null, null, true, false, true, false))
        assertNull(repo.cached(1L, null, false, false, true, false))
        assertNull(repo.cached(1L, "[00:02]local", true, false, true, false))
        assertNull(repo.cached(1L, null, true, true, true, false))
        assertNull(repo.cached(1L, null, true, false, false, false))
        assertEquals(1, calls)
    }

    @Test fun nativeFastHitRequiresTheCurrentBoundPayloadNotJustItsSongId() = runBlocking {
        val repo = LyricsRepository { _, _ -> throw AssertionError("unexpected network") }
        val bound = HostLyricPayload("[00:02]A", "", "", "", "", "")
        val result = repo.load(30L, null, false, false, true, false, bound)
        assertSame(result, repo.cached(30L, null, false, false, true, false, bound.copy()))
        assertNull(repo.cached(30L, null, false, false, true, false))
        assertNull(repo.cached(30L, null, false, false, true, false, bound.copy(lrc = "[00:02]B")))
        assertNull(repo.cached(31L, null, false, false, true, false, bound))
    }

    @Test fun definitiveCommunityMissIsCachedBrieflyWithoutHidingOfficialFallback() = runBlocking {
        var now = 0L
        val calls = mutableListOf<LyricEndpoint>()
        val repo = LyricsRepository(elapsedMs = { now }) { endpoint, _ ->
            calls += endpoint
            if (endpoint == LyricEndpoint.TTML) null else official
        }
        repeat(2) { assertEquals("A", repo.read(amll = true).document().lines.single().mainText) }
        assertEquals(listOf(LyricEndpoint.TTML, LyricEndpoint.NETEASE), calls)
        assertEquals("A", repo.cached(1L, null, true, true, true, true)?.document()?.lines?.single()?.mainText)
        now += 60_000L
        assertNull(repo.cached(1L, null, true, true, true, true))
        assertEquals("A", repo.read(amll = true).document().lines.single().mainText)
        assertEquals(listOf(LyricEndpoint.TTML, LyricEndpoint.NETEASE, LyricEndpoint.TTML), calls)
    }

    @Test fun aSlowCommunityRequestDoesNotBlockAnEnabledOfficialFallbackForItsFullTimeout() = runBlocking {
        withTimeout(2_000L) {
            val stoppedCommunity = CompletableDeferred<Unit>()
            val repo = LyricsRepository(ttmlFallbackWaitMs = 100L) { endpoint, _ ->
                if (endpoint == LyricEndpoint.TTML) {
                    try { awaitCancellation() } finally { stoppedCommunity.complete(Unit) }
                }
                official
            }
            assertEquals("A", repo.read(amll = true).document().lines.single().mainText)
            stoppedCommunity.await()
        }
    }

    @Test fun invalidTtmlFallsBackOnlyWhenPermittedAndDoesNotPoisonRetries() = runBlocking {
        var lookups = 0
        val repo = LyricsRepository { endpoint, _ ->
            when (endpoint) {
                LyricEndpoint.TTML -> when (++lookups) {
                    1 -> "<!DOCTYPE tt><tt/>"
                    2 -> "<tt><body><p key=\"x\">no timing</p></body></tt>"
                    else -> ttml
                }
                else -> official
            }
        }
        assertEquals("A", repo.read(amll = true).document().lines.single().mainText)
        assertEquals(LyricsState.Failed, repo.read(netease = false, amll = true))
        assertEquals("XY", repo.read(amll = true).document().lines.first().mainText)
        assertEquals(3, lookups)
    }

    @Test fun failuresAreRetryableAndRefusalsDoNotTriggerAlternateRoutes() = runBlocking {
        var attempts = 0
        val repo = LyricsRepository { endpoint, _ ->
            assertEquals(LyricEndpoint.NETEASE, endpoint)
            when (++attempts) {
                1 -> throw IOException()
                2 -> "<html/>"
                3 -> """{"code":403}"""
                4 -> """{"code":200,"nolyric":true}"""
                else -> official
            }
        }
        repeat(3) { assertEquals(LyricsState.Failed, repo.read()) }
        assertEquals(LyricsState.Missing, repo.read())
        repeat(2) { assertEquals("A", repo.read().document().lines.single().mainText) }
        assertEquals(5, attempts)
    }

    @Test fun missingV1UsesLegacyLrcAndToleratesBadYrc() = runBlocking {
        val repo = LyricsRepository { endpoint, _ ->
            if (endpoint == LyricEndpoint.NETEASE) null else
                """{"code":200,"yrc":{"lyric":"[4000,100]"},"lrc":{"lyric":"[00:04:10]L"},
                   "tlyric":{"lyric":"[00:04:10]T"},"romalrc":{"lyric":"[00:04.000]R"}}"""
        }
        val line = repo.read().document().lines.single()
        assertEquals(4_100L, line.sourceStartTimeMs)
        assertEquals("T", line.translatedText)
        assertEquals("R", line.romanText)
    }

    @Test fun oneCallerLeavingDoesNotCancelTheOthersRequest() = runBlocking {
        withTimeout(5_000L) {
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<String>()
            val calls = AtomicInteger()
            val repo = LyricsRepository { _, _ ->
                calls.incrementAndGet()
                started.complete(Unit)
                finish.await()
            }
            val first = async { repo.read() }
            started.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { repo.read(roman = false) }
            first.cancelAndJoin()
            assertEquals(LyricsState.Missing, repo.read(netease = false))
            finish.complete(official)
            assertEquals("A", second.await().document().lines.single().mainText)
            assertEquals(1, calls.get())
        }
    }

    @Test fun finalCallerLeavingCancelsWorkAndAllowsImmediateRestart() = runBlocking {
        withTimeout(5_000L) {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val repo = LyricsRepository { _, _ ->
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
                official
            }
            val old = async { repo.read() }
            started.await()
            old.cancelAndJoin()
            assertEquals("A", repo.read().document().lines.single().mainText)
            cancelled.await()
            assertEquals(2, calls.get())
        }
    }

    @Test fun decodedStreamIsBoundedEvenWithoutContentLengthAndRedirectsFail() {
        fun read(code: Int, bytes: Int) = Response.Builder()
            .request(Request.Builder().url("https://example.invalid").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(Buffer().write(ByteArray(bytes)).asResponseBody())
            .build().use { LyricHttp.read(it, LyricEndpoint.TTML) }

        assertThrows(IOException::class.java) { read(302, 1) }
        assertThrows(IOException::class.java) { read(200, MAX_LYRIC_BYTES + 1) }
        assertEquals(MAX_LYRIC_BYTES, read(200, MAX_LYRIC_BYTES)?.length)
        assertNull(read(404, 1))
    }
}
