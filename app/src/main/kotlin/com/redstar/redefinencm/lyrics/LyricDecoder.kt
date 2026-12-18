/*
 * Adapted from RedSTARO/RedefineNCM_KMP (LyricResolver.kt, PlaybackLyrics.kt).
 * Uses RedSTARO/AMLL_Jetpack_Compose's original parsers, optimizer and groups.
 * Modified for the NPatch host, 2026-12-14.
 * Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.lyrics

import com.redstar.redefinencm.HostLyricPayload
import com.redstar.redefinencm.amll.AMLL_SUPPLEMENT_TOLERANCE_MS
import com.redstar.redefinencm.amll.buildAmllLyricDocument
import com.redstar.redefinencm.amll.lyric.LyricParser
import com.redstar.redefinencm.amll.lyric.LyricParser.WordLine
import com.redstar.redefinencm.amll.lyric.TtmlLyricParser
import com.redstar.redefinencm.amll.lyric.hasPrimaryTimedLine
import java.util.TreeMap
import kotlin.math.abs
import org.json.JSONObject

internal object LyricDecoder {
    private val metadata = Regex("""\[[a-zA-Z]+:[^\]]*]""")
    private val timeTag = Regex("""^\[\d[\d:.]*]""")
    private val wordTag = Regex("""^\[\d+,\d+]""")
    private val reference = Regex("""^(?:[a-zA-Z][\w+.-]*:)?/""")
    private val paragraph = Regex("""(<(?:[\w.-]+:)?p)(?=[\s>])([^<>]*>)""")
    private val key = Regex("""(?:\s|:)key\s*=""")

    fun embedded(raw: String): LyricsState {
        val text = raw.trim { it == '\uFEFF' || it.isWhitespace() }
        if (text.isEmpty()) return LyricsState.Missing
        // Some metadata providers put a file/URI reference in a lyric field, not its contents.
        if ('\n' !in text && reference.containsMatchIn(text)) return LyricsState.Missing
        if (text.startsWith('<')) {
            // AMLL uses itunes:key to link the head sidecars and skips keyless paragraphs.
            // Local standards-only TTML need not have that extension; supply local identities.
            val keyed = paragraph.replace(text) { tag ->
                if (key.containsMatchIn(tag.value)) tag.value
                else "${tag.groupValues[1]} key=\"embedded-${tag.range.first}\"${tag.groupValues[2]}"
            }
            return ttml(keyed)
        }
        return backend(lrc = text, yrc = text, supplement = null)
    }

    fun ttml(text: String): LyricsState.Timed {
        val lines = TtmlLyricParser.parse(text)
        require(lines.hasPrimaryTimedLine() && lines.any {
            !it.isBackground && it.text.isNotBlank() && it.endTimeMs > it.startTimeMs
        })
        return timed(lines)
    }

    /** null means the endpoint succeeded but carried no primary payload; try the legacy route. */
    fun netease(text: String): LyricsState? {
        val json = JSONObject(text)
        require(json.optInt("code") == 200)
        if (json.optBoolean("nolyric") || json.optBoolean("uncollected")) return LyricsState.Missing
        val yrc = json.lyric("yrc")
        val lrc = json.lyric("lrc")
        if (yrc.isBlank() && lrc.isBlank()) return null
        return backend(lrc, yrc) { json.lyric(it) }
    }

    /** Reuse the native view's already loaded strings without re-encoding them as JSON. */
    fun host(payload: HostLyricPayload): LyricsState = backend(payload.lrc, payload.yrc) { name ->
        when (name) {
            "tlyric" -> payload.lrcTranslation
            "ytlrc" -> payload.yrcTranslation
            "romalrc" -> payload.lrcRoman
            "yromalrc" -> payload.yrcRoman
            else -> ""
        }
    }

    private fun JSONObject.lyric(name: String): String {
        return optJSONObject(name)?.opt("lyric") as? String ?: ""
    }

    private fun backend(lrc: String, yrc: String, supplement: ((String) -> String)?): LyricsState {
        val wordSource = if (supplement == null) cleanLines(yrc) else cleanOptional(yrc)
        val words = if (wordSource.isEmpty()) emptyList() else LyricParser.parseYrc(wordSource)
        val useWords = words.hasPrimaryTimedLine() && validTimeline(words) &&
            words.any { line -> line.words.any { it.endTimeMs > it.startTimeMs } }
        val lineSource = when {
            useWords -> ""
            supplement == null -> wordSource
            else -> cleanLines(lrc)
        }
        val lines = if (useWords) words else parseLrc(lineSource)
        if (!lines.hasPrimaryTimedLine()) {
            // Keep unsynced text and background-only LRC readable. Do not display broken YRC
            // markers, XML/HTML error pages or NetEase's JSON credit records as song text.
            val plain = lineSource.lineSequence()
                .filterNot { wordTag.containsMatchIn(it) || it.startsWith('<') }
                .map { it.replaceFirst(timeTag, "").trim() }
                .filter(String::isNotEmpty)
                .joinToString("\n")
            return when {
                plain.isNotEmpty() -> LyricsState.Plain(plain)
                (supplement != null && yrc.isNotBlank()) || wordSource.lineSequence().any { wordTag.containsMatchIn(it) } ->
                    LyricsState.Failed
                else -> LyricsState.Missing
            }
        }
        if (supplement == null) return timed(lines)
        val translations = supplements(supplement, "tlyric", "ytlrc".takeIf { useWords })
        val romans = supplements(supplement, "romalrc", "yromalrc".takeIf { useWords })
        return timed(lines.map { line ->
            line.copy(
                translatedLyric = translations.nearest(line.startTimeMs),
                romanLyric = romans.nearest(line.startTimeMs),
            )
        })
    }

    // A malformed optional source must not hide an otherwise usable main lyric.
    private fun cleanOptional(raw: String): String = try {
        cleanLines(raw)
    } catch (_: IllegalArgumentException) {
        ""
    }

    // Apply limits before the AMLL regex parser expands repeated timestamps. TTML has its own
    // bounded XML reader, depth, element and syllable limits and does not pass through here.
    private fun cleanLines(raw: String): String {
        var rows = 0
        var expandedChars = 0
        var markers = 0
        return raw.lineSequence()
            .map { it.trim { ch -> ch == '\uFEFF' || ch.isWhitespace() } }
            .filterNot { it.isEmpty() || it.startsWith('{') || metadata.matches(it) }
            .onEach { line ->
                val tags = line.count { it == '[' }.coerceAtLeast(1)
                require(line.length <= 16_384 && tags <= 64)
                rows += tags
                expandedChars += line.length * tags
                markers += line.count { it == '(' }
                require(rows <= 4_096 && expandedChars <= 1024 * 1024 && markers <= 24_000)
            }
            .joinToString("\n")
    }

    private fun parseLrc(text: String): List<WordLine> {
        val lines = LyricParser.parseLrcLines(text, colonCentiseconds = true)
        val last = lines.lastOrNull() ?: return lines
        if (last.endTimeMs != LyricParser.MAX_LRC_TIMESTAMP_MS) return lines
        // LRC has no final boundary. Keep AMLL's open end on the single word too, otherwise
        // resetLineTimestamps would make the final line disappear at its own start time.
        val word = last.words.single().copy(endTimeMs = last.endTimeMs, exactEndTimeMs = last.exactEndTimeMs)
        return lines.dropLast(1) + last.copy(words = listOf(word))
    }

    private fun supplements(get: (String) -> String, fallback: String, preferred: String?): TreeMap<Long, String> {
        val result = TreeMap<Long, String>()
        for (name in listOfNotNull(preferred, fallback)) {
            val raw = cleanOptional(get(name))
            if (raw.isEmpty()) continue
            val lines = parseLrc(raw).ifEmpty { LyricParser.parseYrc(raw) }
            if (!validTimeline(lines) || lines.groupingBy { it.startTimeMs }.eachCount().values.any { it > 64 }) continue
            LyricParser.toLineLyricMap(lines).forEach { (time, value) ->
                if (time != null && !value.isNullOrBlank()) result[time] = value
            }
            if (result.isNotEmpty()) break
        }
        return result
    }

    private fun TreeMap<Long, String>.nearest(time: Long): String =
        listOfNotNull(floorEntry(time), ceilingEntry(time))
            .minByOrNull { abs(it.key - time) }
            ?.takeIf { abs(it.key - time) <= AMLL_SUPPLEMENT_TOLERANCE_MS }
            ?.value.orEmpty()

    private fun validTimeline(lines: List<WordLine>): Boolean =
        lines.size <= 4_096 && lines.sumOf { it.words.size } <= 24_000 && lines.all { line ->
            line.startTimeMs in 0..LyricParser.MAX_LRC_TIMESTAMP_MS &&
                line.endTimeMs in line.startTimeMs..LyricParser.MAX_LRC_TIMESTAMP_MS &&
                line.words.all { it.startTimeMs >= 0 && it.endTimeMs in it.startTimeMs..LyricParser.MAX_LRC_TIMESTAMP_MS }
        }

    private fun timed(lines: List<WordLine>): LyricsState.Timed {
        require(validTimeline(lines))
        return LyricsState.Timed(
            buildAmllLyricDocument(
                lyricMap = emptyMap(),
                wordLines = lines,
                showTranslated = true,
                showRoman = true,
            ),
        )
    }
}
