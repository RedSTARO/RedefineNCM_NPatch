// From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.redstar.redefinencm.amll.AmllLyricDocument
import com.redstar.redefinencm.lyrics.LyricsState

internal data class PlaybackLyrics(
    val state: LyricsState,
    val document: AmllLyricDocument,
    val untimedLines: List<String>,
)

private val EmptyPlaybackDocument = AmllLyricDocument(emptyList())

/** Read the already requested lyrics for both the embedded and the full-screen surfaces. */
@Composable
internal fun rememberPlaybackLyrics(player: PlatformPlayer, mediaId: String?): PlaybackLyrics {
    val timeline = player.timeline
    val synchronized by remember(timeline) { derivedStateOf { timeline.value != null } }
    val state = when {
        mediaId == null -> LyricsState.Missing
        mediaId != player.currentMedia.value?.id -> LyricsState.Loading
        else -> player.lyrics
    }
    return remember(mediaId, state, synchronized) {
        // The repository already parsed word timing and attached translations and pronunciation.
        val document = (state as? LyricsState.Timed)?.document ?: EmptyPlaybackDocument
        val untimedLines = when {
            state is LyricsState.Plain -> state.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            !synchronized -> document.lines.map { line ->
                listOfNotNull(line.mainText, line.translatedText, line.romanText)
                    .filter { it.isNotBlank() }.joinToString("\n")
            }
            else -> emptyList()
        }
        PlaybackLyrics(state, document, untimedLines)
    }
}
