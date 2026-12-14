// Android adaptation for RedefineNCM_NPatch, 2026-12-14. SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.amll.lyric

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricParserTest {
    @Test
    fun yrcKeepsLiteralParenthesesBetweenNumericMarkers() {
        val line = LyricParser.parseYrc("[1000,600](1000,300,0)Hold (on) (1300,300)me (again)").single()
        assertEquals(listOf("Hold (on) ", "me (again)"), line.words.map { it.text })
        assertEquals(listOf(1000L, 1300L), line.words.map { it.startTimeMs })
    }


    @Test
    fun parseYrcMatchesBridgeWordTimingAndRelativeStartRules() {
        val lines = LyricParser.parseYrc(
            """
            [1000,1500](1000,500,0)hello(1500,0,0) (2000,500,0)world
            [3000,800](0,400,0)next(400,400,0)line
            """.trimIndent(),
        )

        assertEquals(2, lines.size)
        assertEquals(1000L, lines[0].startTimeMs)
        assertEquals("hello world", lines[0].text)
        assertEquals(1500L, lines[0].words[1].startTimeMs)
        assertEquals(1500L, lines[0].words[1].endTimeMs)
        assertEquals(3000L, lines[1].startTimeMs)
        assertEquals(3400L, lines[1].words[1].startTimeMs)
        assertFalse(lines.any { it.isBackground })
        assertFalse(lines.any { it.isDuet })
    }

    @Test
    fun parseYrcClampsOnlyLineEndAgainstNextLine() {
        val lines = LyricParser.parseYrc(
            """
            [1000,5000](1000,6000,0)long
            [3000,500](3000,500,0)next
            """.trimIndent(),
        )

        assertEquals(3000L, lines[0].endTimeMs)
        assertEquals(7000L, lines[0].words.single().endTimeMs)
        assertEquals(3500L, lines[1].endTimeMs)
    }

    @Test
    fun parseLrcLinesRetainsRepeatedTimestampsAndBackgroundRoles() {
        val lines = LyricParser.parseLrcLines(
            """
            [ar:artist]
            [00:01.000][00:02]main
            [00:01.000](echo)
            [00:03.250]（中文和声）
            """.trimIndent(),
        )

        assertEquals(4, lines.size)
        assertEquals(listOf(1000L, 1000L, 2000L, 3250L), lines.map { it.startTimeMs })
        assertEquals(listOf("main", "echo", "main", "中文和声"), lines.map { it.text })
        assertEquals(listOf(false, true, false, true), lines.map { it.isBackground })
        assertEquals(1000L, lines[0].endTimeMs)
        assertEquals(2000L, lines[1].endTimeMs)
        assertEquals(3250L, lines[2].endTimeMs)
        assertEquals(LyricParser.MAX_LRC_TIMESTAMP_MS, lines[3].endTimeMs)
    }

    @Test
    fun legacyMapAdapterDocumentsItsDuplicateCollapse() {
        val map = LyricParser.parse(
            """
            [00:01.000]main
            [00:01.000](echo)
            """.trimIndent(),
        )

        assertEquals(1, map.size)
        assertEquals("main\n（echo）", map[1000L])
    }

    @Test
    fun yrcCanFallbackToLineLyricMapAndThreeDigitLrcText() {
        val lines = LyricParser.parseYrc("[1200,600](1200,300,0)a(1500,300,0)b")

        assertEquals("ab", LyricParser.toLineLyricMap(lines)[1200L])
        assertEquals("[00:01.200]ab", LyricParser.toLrcText(lines))
    }

    @Test
    fun neteaseLrcAcceptsColonCentisecondsAlongsideStandardTags() {
        val lines = LyricParser.parseLrcLines(
            """
            {"t":0,"c":[{"tx":"credit"}]}
            [00:03.00]dotted credit
            [00:07:60][00:12.290]first
            [00:59:99](echo)
            [01:00:05]next minute
            [02:12:05]last line
            [1:02:03.004]explicit hours
            """.trimIndent(),
            colonCentiseconds = true,
        )

        assertEquals(
            listOf(3_000L, 7_600L, 12_290L, 59_990L, 60_050L, 132_050L, 3_723_004L),
            lines.map { it.startTimeMs },
        )
        assertEquals(
            listOf("dotted credit", "first", "first", "echo", "next minute", "last line", "explicit hours"),
            lines.map { it.text },
        )
        assertTrue(lines[3].isBackground)
        assertEquals(60_050L, lines[3].words.single().endTimeMs)
        // The ambiguous form still means hours:minutes:seconds in the default parser.
        assertEquals(3_605_000L, LyricParser.parseLrcLines("[01:00:05]hours").single().startTimeMs)
    }

    @Test
    fun lrcSupportsMoreThanTwoTimeComponentsAndSkipsMalformedTimestamps() {
        val lines = LyricParser.parseLrcLines(
            """
            [1:02:03.004]long
            [00:]invalid
            []invalid
            """.trimIndent(),
        )

        assertEquals(1, lines.size)
        assertEquals(3_723_004L, lines.single().startTimeMs)
        assertTrue(lines.single().text == "long")
    }
}
