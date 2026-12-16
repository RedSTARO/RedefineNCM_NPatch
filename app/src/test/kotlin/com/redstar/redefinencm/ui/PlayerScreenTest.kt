// SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.accessibility.AccessibilityManager
import com.leejlredstar.redefinencm.kmp.ui.theme.RedefineNCMTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import com.redstar.redefinencm.amll.buildAmllLyricDocument
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.ClockAnchor
import com.redstar.redefinencm.playback.Media
import com.redstar.redefinencm.playback.Sample
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-port-mdpi")
class PlayerScreenTest {
    @get:Rule val compose = playerComposeTestRule()

    private val selection = Selection(7L, 23L, "session-item")
    private val track = mutableStateOf(
        TrackSnapshot(
            selection,
            Sample(
                Media(selection.mediaId, "Night Crossing", "Northbound", 125_000L, true),
                queueItemId = 11L,
                clock = ClockAnchor(35_000L, 123L, 1f, Transport.PLAYING),
                advertised = Action.entries.toSet(),
            ),
        ),
    )
    private val time = mutableStateOf<Long?>(35_000L)
    private val full = mutableStateOf(false)
    private val words = mutableStateOf<LyricsState>(
        LyricsState.Timed(
            buildAmllLyricDocument(
                lyricMap = emptyMap(), wordLines = emptyList(),
                rawYrc = "[28000,4000](28000,2000,0)First (30000,2000,0)light\n" +
                    "[32000,4000](32000,2000,0)Second (34000,2000,0)line\n" +
                    "[36000,4000](36000,2000,0)Third (38000,2000,0)line\n" +
                    "[40000,4000](40000,2000,0)Fourth (42000,2000,0)line",
            ),
        ),
    )
    private val actions = mutableListOf<Triple<Selection, Action, Long?>>()
    private lateinit var view: View
    private var closed = false
    private var retries = 0
    private var settings = false

    private fun render(
        dark: Boolean = false,
        fontScale: Float = 1f,
        motion: Boolean = false,
        showLyrics: Boolean = true,
        cover: Bitmap? = null,
    ) {
        compose.setContent {
            val host = LocalView.current
            SideEffect { view = host }
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                RedefineNCMTheme(darkTheme = dark) {
                    PlayerScreen(
                        snapshot = track.value, artwork = cover, lyrics = words.value, position = time,
                        fullLyrics = full.value, motion = motion, showLyrics = showLyrics,
                        onFullLyrics = { full.value = it }, onClose = { closed = true },
                        onSettings = { settings = true }, onRetry = { retries++ },
                        onAction = { key, action, target -> actions += Triple(key, action, target) },
                    )
                }
            }
        }
    }

    @Test fun portraitOpensWordsReturnsToDeckAndOnlySendsAdvertisedActions() {
        render(cover = syntheticCover(), motion = true)
        compose.onNodeWithContentDescription("正在播放歌词").assertDoesNotExist()
        compose.onNodeWithText("Night Crossing").assertIsDisplayed()
        compose.onNodeWithContentDescription("Night Crossing 的封面").assertIsDisplayed()
        compose.onNodeWithContentDescription("播放").assertDoesNotExist()
        for (label in listOf("喜欢", "随机播放", "播放队列", "评论")) {
            compose.onNodeWithContentDescription(label).assertIsNotEnabled()
        }
        screenshot("player-portrait")
        compose.onNodeWithContentDescription("暂停").performClick()
        compose.onNodeWithContentDescription("歌词").performClick()
        compose.onNodeWithContentDescription("正在播放歌词").assertIsDisplayed()
        compose.onNodeWithContentDescription("歌词").assertIsDisplayed()
        compose.onNodeWithContentDescription("收起歌词").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithContentDescription("收起播放页").performClick()
        compose.runOnIdle {
            assertTrue(settings && closed && !full.value)
            assertEquals(listOf(Triple(selection, Action.PAUSE, null)), actions)
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w900dp-h430dp-land-mdpi")
    fun landscapeRendersAmllRightOfTheOnlyTransportAndSeeksToSourceTime() {
        render(dark = true, cover = syntheticCover())
        val art = compose.onNodeWithContentDescription("Night Crossing 的封面").assertIsDisplayed().fetchSemanticsNode()
        val lyrics = compose.onNodeWithContentDescription("歌词").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(art.boundsInRoot.right <= lyrics.boundsInRoot.left)
        compose.onAllNodesWithContentDescription("暂停").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("播放进度").assertCountEquals(1)
        compose.onNodeWithContentDescription("收起播放控制").assertDoesNotExist()
        screenshot("player-landscape")
        compose.onNodeWithContentDescription("Third line").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithContentDescription("下一首").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(selection, Action.SEEK, 36_000L), Triple(selection, Action.NEXT, null)), actions)
        }
    }

    @Test fun progressDragCommitsOneSeekOnRelease() {
        render()
        compose.onNodeWithContentDescription("播放进度").performTouchInput {
            swipe(Offset(width * .28f, centerY), Offset(width * .8f, centerY), durationMillis = 320)
        }
        compose.runOnIdle {
            val (key, action, target) = actions.single()
            assertEquals(selection, key)
            assertEquals(Action.SEEK, action)
            assertTrue(checkNotNull(target) in 91_000L..109_000L)
        }
    }

    @Test fun staleTransportCannotActOnTheNextOccurrenceOfTheSameMediaId() {
        render()
        val stale = compose.onNodeWithContentDescription("下一首").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action!!
        val next = selection.copy(occurrence = selection.occurrence + 1)
        compose.runOnIdle { track.value = track.value.copy(selection = next) }
        compose.runOnIdle { stale() }
        compose.onNodeWithContentDescription("下一首").performClick()
        compose.runOnIdle { assertEquals(Triple(next, Action.NEXT, null), actions.single()) }
    }

    @Test fun collapsedIslandStaysCollapsedAfterLineTapAndReopensFromBlankSpace() {
        full.value = true
        render(cover = syntheticCover())
        compose.onNodeWithContentDescription("收起播放控制").assertIsDisplayed()
        screenshot("player-full-lyrics")
        compose.mainClock.advanceTimeBy(3_800L)
        val island = compose.onNodeWithContentDescription("Night Crossing，播放控制").assertIsDisplayed()
        assertEquals("展开播放控制", island.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        compose.onNodeWithContentDescription("Third line").performTouchInput { click() }
        compose.onNodeWithContentDescription("收起播放控制").assertDoesNotExist()
        compose.runOnIdle { assertEquals(Triple(selection, Action.SEEK, 36_000L), actions.single()) }
        compose.onNodeWithContentDescription("歌词").performTouchInput { click(Offset(centerX, height - 2f)) }
        compose.onNodeWithContentDescription("收起播放控制").assertIsDisplayed()
    }

    @Test fun accessibilityPinsIslandAndUnseekableLinesHaveNoAction() {
        val manager = checkNotNull(RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java))
        shadowOf(manager).setEnabled(true)
        track.value = track.value.copy(sample = track.value.sample.copy(advertised = setOf(Action.PAUSE)))
        full.value = true
        render()
        compose.mainClock.advanceTimeBy(5_000L)
        compose.onNodeWithContentDescription("暂停").assertIsDisplayed()
        compose.onNodeWithContentDescription("播放进度").assertDoesNotExist()
        compose.onNodeWithContentDescription("Third line").assertHasNoClickAction().performTouchInput { click() }
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test @Config(sdk = [35], qualifiers = "w300dp-h480dp-port-mdpi")
    fun narrowLargeTypeStillAllowsRetryAndTransportWithoutAnInventedPosition() {
        words.value = LyricsState.Failed
        time.value = null
        render(dark = true, fontScale = 2f)
        compose.onNodeWithContentDescription("播放进度").assertIsNotEnabled()
        compose.onNodeWithContentDescription("歌词").performScrollTo().performClick()
        compose.onNodeWithText("重试").performScrollTo().performClick()
        compose.onNodeWithContentDescription("下一首").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(Triple(selection, Action.NEXT, null), actions.single())
            words.value = LyricsState.Missing
        }
        compose.onNodeWithText("暂无歌词").assertIsDisplayed()
    }

    @Test @Config(sdk = [35], qualifiers = "w720dp-h340dp-land-mdpi")
    fun failedWidePaneRetriesWithoutDroppingCommandsThenShowsPlainText() {
        words.value = LyricsState.Failed
        render()
        compose.onNodeWithText("重试").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("上一首").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(Action.PREVIOUS, actions.single().second)
            words.value = LyricsState.Plain("Plain words\nNext line")
        }
        compose.onNodeWithText("Plain words").assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithContentDescription("歌词").assertDoesNotExist()
    }

    @Test fun disablingLyricsRemovesBothEntryPointsAndMissingCommands() {
        track.value = track.value.copy(sample = track.value.sample.copy(advertised = emptySet()))
        full.value = true
        render(showLyrics = false, cover = syntheticCover())
        for (label in listOf("打开歌词", "歌词", "正在播放歌词", "播放")) {
            compose.onNodeWithContentDescription(label).assertDoesNotExist()
        }
        for (label in listOf("暂停", "下一首", "上一首", "播放进度")) {
            compose.onNodeWithContentDescription(label).assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("Night Crossing 的封面").assertHasNoClickAction()
        compose.onNodeWithContentDescription("收起播放页").assertIsDisplayed()
    }

    private fun screenshot(name: String) {
        val image = compose.runOnIdle {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val output = File("build/reports/screenshots/$name.png")
        checkNotNull(output.parentFile).mkdirs()
        output.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        if (name != "player-portrait") {
            val current = compose.onNodeWithContentDescription("Second line").assertIsDisplayed().fetchSemanticsNode()
            val box = current.boundsInRoot
            val white = (box.top.toInt() until box.bottom.toInt()).sumOf { y ->
                (box.left.toInt() until box.right.toInt()).count { x -> Color.green(image.getPixel(x, y)) > 165 }
            }
            assertTrue("AMLL active line must be drawn ($white bright pixels, $box)", white > 50)
        }
    }

    private fun syntheticCover(): Bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            90f, 0f, 350f, 480f, Color.rgb(27, 36, 73), Color.rgb(14, 130, 145), Shader.TileMode.CLAMP,
        )
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = Color.rgb(255, 208, 131)
        canvas.drawCircle(289f, 181f, 77f, paint)
        paint.color = Color.rgb(19, 61, 79)
        canvas.drawCircle(60f, 630f, 380f, paint)
        paint.color = Color.rgb(15, 45, 66)
        canvas.drawCircle(475f, 572f, 300f, paint)
    }
}
