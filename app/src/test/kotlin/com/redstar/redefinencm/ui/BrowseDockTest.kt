// SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.playback.Action
import com.redstar.redefinencm.playback.ClockAnchor
import com.redstar.redefinencm.playback.Media
import com.redstar.redefinencm.playback.Sample
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w375dp-h812dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowseDockTest {
    @get:Rule val compose = playerComposeTestRule()
    private lateinit var root: View
    private val selected = mutableListOf<Int>()
    private val actions = mutableListOf<Triple<Selection, Action, Long?>>()
    private var opened = 0
    private var settings = 0
    private val position = mutableStateOf<Long?>(48_000L)
    private val selection = Selection(17, 9, "track")
    private val track = mutableStateOf<TrackSnapshot?>(
        TrackSnapshot(
            selection,
            Sample(
                Media("track", "远行", "林间", 120_000L, true), null,
                ClockAnchor(48_000L, null, 1f, Transport.PAUSED), setOf(Action.PLAY, Action.PAUSE),
            ),
        ),
    )

    @Test fun floatingPillsKeepHostIdentityBadgesAndSeparateTouchActions() {
        render(tabs())
        val current = node("发现").assertIsSelected().assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        val inbox = node("消息，12").assertIsNotSelected().assertIsDisplayed()
        node("我的，有新消息").assertIsDisplayed()
        val mini = node("打开播放页，远行，林间").assertWidthIsEqualTo(116.dp).assertHeightIsEqualTo(60.dp)
        val play = node("播放").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        screenshot("dock-portrait")
        play.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(Triple(selection, Action.PLAY, null)), actions)
            assertEquals(0, opened)
        }
        mini.performTouchInput { click(Offset(width * .25f, center.y)) }
        mini.performTouchInput { click() } // Gap between cover and transport.
        current.performClick()
        inbox.performTouchInput { click() }
        inbox.performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(listOf(73, 904), selected)
            assertEquals(2, opened)
            assertEquals(1, settings)
            assertEquals(1, actions.size)
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w840dp-h400dp-land-night-xhdpi")
    fun wideShortWindowShowsEveryTabAndSendsOnlyCurrentCommand() {
        val item = checkNotNull(track.value)
        val playing = item.copy(sample = item.sample.copy(clock = item.sample.clock.copy(transport = Transport.PLAYING)))
        track.value = playing
        render(tabs())
        node("消息，12").assertIsDisplayed().assertWidthIsAtLeast(80.dp)
        node("播放").assertDoesNotExist()
        screenshot("dock-landscape-night")
        node("暂停").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(selection, Action.PAUSE, null)), actions)
            track.value = playing.copy(sample = playing.sample.copy(advertised = setOf(Action.PLAY)))
        }
        node("暂停").assertDoesNotExist()
        node("播放").assertDoesNotExist()
        node("打开播放页，远行，林间").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(1, actions.size)
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w280dp-h480dp-port-night-xhdpi", fontScale = 2f)
    fun narrowLargeTypeKeepsPlayerPinnedAndScrollsHostTabs() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val more = DockTab(195, "较长的播客名称", false, null)
        render(tabs() + listOf(DockTab(82, "本地", false, null), more), 68.dp)
        node("发现").assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val mini = node("打开播放页，远行，林间").assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        screenshot("dock-compact")
        node(more.label).performScrollTo().assertIsDisplayed().performTouchInput { click() }
        mini.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(195), selected)
            assertEquals(1, opened)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun miniOnlyMaintainsSettingsWithoutTriggeringOpenOrPlayback() {
        render(emptyList(), 49.dp)
        val cover = node("打开播放页，远行，林间").assertHeightIsAtLeast(48.dp)
        val longClick = cover.fetchSemanticsNode().config[SemanticsActions.OnLongClick]
        assertEquals("打开模块设置", longClick.label)
        node("播放").assertHeightIsAtLeast(48.dp)
        screenshot("dock-mini-only")
        cover.performTouchInput { longClick(Offset(width * .25f, center.y)) }
        compose.runOnIdle {
            assertEquals(1, settings)
            assertEquals(0, opened)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun noTrackLeavesOnlyNavigation() {
        track.value = null
        render(tabs(), 54.dp)
        compose.onNodeWithContentDescription("打开播放页", substring = true).assertDoesNotExist()
        node("播放").assertDoesNotExist()
        node("发现").assertHeightIsAtLeast(48.dp).assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(listOf(73), selected) }
        screenshot("dock-tabs-only")
    }

    private fun node(label: String) = compose.onNodeWithContentDescription(label)

    private fun render(tabs: List<DockTab>, height: Dp = 103.dp) {
        val artwork = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        Canvas(artwork).apply {
            drawColor(Color.rgb(121, 166, 191))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(255, 222, 152)
            drawCircle(57f, 37f, 18f, paint)
            paint.color = Color.rgb(47, 86, 121)
            drawCircle(23f, 120f, 67f, paint)
        }
        compose.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            ModuleTheme {
                Box(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surface).testTag("slot")) {
                    BrowseDock(tabs, track.value, artwork, position, { selected += it }, { opened++ },
                        { id, action, target -> actions += Triple(id, action, target) }, { settings++ }, Modifier.fillMaxSize())
                }
            }
        }
    }

    private fun tabs(): List<DockTab> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        fun icon(draw: Canvas.() -> Unit) = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also {
            Canvas(it).draw()
        }
        val library = icon { for (y in 8..36 step 14) drawRoundRect(6f, y.toFloat(), 42f, y + 5f, 2f, 2f, paint) }
        val messages = icon { drawRoundRect(4f, 7f, 44f, 36f, 10f, 10f, paint); drawRect(10f, 25f, 18f, 42f, paint) }
        val account = icon { drawCircle(24f, 14f, 9f, paint); drawRoundRect(7f, 27f, 41f, 43f, 8f, 8f, paint) }
        return listOf(
            DockTab(73, "发现", true, null), DockTab(12, "歌单", false, library),
            DockTab(904, "消息", false, messages, "12"), DockTab(6, "我的", false, account, ""),
        )
    }

    private fun screenshot(name: String) {
        val bounds = compose.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        val image = compose.runOnIdle {
            Bitmap.createBitmap(bounds.width.roundToInt(), bounds.height.roundToInt(), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.translate(-bounds.left, -bounds.top)
                root.draw(canvas)
            }
        }
        val y = image.height / 2
        assertTrue((1 until image.width).any { image.getPixel(it, y) != image.getPixel(0, y) })
        val output = File("build/reports/screenshots").apply { mkdirs() }
        File(output, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
