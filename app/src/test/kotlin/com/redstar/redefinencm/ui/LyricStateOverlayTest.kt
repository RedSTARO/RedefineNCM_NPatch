package com.redstar.redefinencm.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.leejlredstar.redefinencm.kmp.ui.amll.LyricStateOverlay
import com.leejlredstar.redefinencm.kmp.ui.amll.LyricWaitHintDelayMs
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Selection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-mdpi")
class LyricStateOverlayTest {
    @get:Rule val compose = playerComposeTestRule()

    @Test fun shortSwitchesStayQuietAndTheWaitHintDoesNotCarryToAnotherOccurrence() {
        val current = mutableStateOf<Pair<Selection, LyricsState>>(Selection(1, 1, "A") to LyricsState.Loading)
        var retries = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                val (selection, state) = current.value
                LyricStateOverlay(state, selection, true) { retries++ }
            }
        }
        val hint = compose.onNodeWithText("正在加载歌词…")
        val missing = compose.onNodeWithText("暂无歌词")
        fun update(occurrence: Long, id: String, state: LyricsState) {
            compose.runOnUiThread {
                Snapshot.withMutableSnapshot { current.value = Selection(1, occurrence, id) to state }
            }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.advanceTimeBy(LyricWaitHintDelayMs - 300)
        hint.assertDoesNotExist()
        missing.assertDoesNotExist()
        // Another selection invalidates the first wait, even while both states are Loading.
        update(2, "B", LyricsState.Loading)
        compose.mainClock.advanceTimeBy(500)
        hint.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(LyricWaitHintDelayMs)
        hint.assertIsDisplayed()
        update(3, "A", LyricsState.Loading)
        hint.assertDoesNotExist()
        update(3, "A", LyricsState.Failed)
        compose.mainClock.autoAdvance = true
        hint.assertDoesNotExist()
        compose.onNodeWithText("重试").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        update(3, "A", LyricsState.Missing)
        missing.assertIsDisplayed()
    }
}
