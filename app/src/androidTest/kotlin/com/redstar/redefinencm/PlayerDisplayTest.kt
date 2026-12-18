package com.redstar.redefinencm

import android.app.Presentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.lyrics.LyricsState
import com.redstar.redefinencm.playback.*
import com.redstar.redefinencm.ui.ModuleTheme
import com.redstar.redefinencm.ui.ModuleSettings
import com.redstar.redefinencm.ui.PlayerScreen
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Private, own-content-only display. Never mirror the phone or alter the user's rotation lock. */
class PlayerDisplayTest {
    private class Owner : SavedStateRegistryOwner {
        override val lifecycle = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performAttach()
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
    }

    @Test fun widePlayerShowsOneTransportAndTapsTheSourceTimestamp() = checkPlayer(900, 430)

    @Test fun portraitDeckAndLyricsShareFourSongActions() = checkPlayer(390, 844)

    @Test fun slimEntryFiltersOnlyChosenCardAndRestoresAfterBack() = checkPlayer(390, 844, true)

    private fun checkPlayer(width: Int, height: Int, slimTest: Boolean = false) {
        val portrait = height > width
        val expanded = mutableStateOf(false)
        val settings = LinkedBlockingQueue<Boolean>()
        val nativeRequested = LinkedBlockingQueue<Boolean>()
        val artwork = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(90f, 0f, 350f, 480f, 0xff1b2449.toInt(), 0xff0e8291.toInt(), Shader.TileMode.CLAMP)
            canvas.drawPaint(paint)
            paint.shader = null
            paint.color = 0xffffd083.toInt()
            canvas.drawCircle(289f, 181f, 77f, paint)
            paint.color = 0xff133d4f.toInt()
            canvas.drawCircle(60f, 630f, 380f, paint)
            paint.color = 0xff0f2d42.toInt()
            canvas.drawCircle(475f, 572f, 300f, paint)
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val isolated = object : android.content.ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("device-test-$name", mode)
        }
        val slim = if (slimTest) SlimStore(isolated) else null
        val opened = mutableStateOf(false)
        val editing = mutableStateOf(false)
        val navigation = listOf(BottomTab("main", "首页"), BottomTab("look", "直播"), BottomTab("mine", "我的"))
        slim?.bottomTabs?.apply {
            reset()
            filter(navigation) { it as BottomTab }
        }
        fun cards(store: SlimStore): Int {
            val gates = object : SlimGates {
                override fun blocked(id: String, group: String, title: String, evidence: String) =
                    store.record(id, group, title, evidence)
            }
            val data = JSONArray().put(JSONObject().put("showType", "custom").put("blockName", "精选直播推荐"))
                .put(JSONObject().put("showType", "HOMEPAGE_SLIDE_PLAYLIST"))
            val result = filteredHomeArgs(listOf(data, true), gates)?.first() as? JSONArray ?: data
            assertEquals("HOMEPAGE_SLIDE_PLAYLIST", result.getJSONObject(result.length()-1).getString("showType"))
            return result.length()
        }
        if (slim != null) { slim.reset(); assertEquals(2, cards(slim)) }
        val selection = Selection(1, 1, "test")
        val sample = Sample(Media("test", "Night Crossing", "Northbound", 60_000), 1,
            ClockAnchor(6_000, SystemClock.elapsedRealtime(), 1f, Transport.PAUSED), Action.entries.toSet())
        val track = TrackSnapshot(selection, sample)
        val displayed = mutableStateOf(track)
        val buttons = mutableStateOf(PageButtons(selection, false, PlayMode.LIST_LOOP, true, true, true, true))
        val taps = LinkedBlockingQueue<PageAction>()
        val position = mutableStateOf<Long?>(6_000)
        val lyrics = runBlocking {
            LyricsRepository { _, _ -> error("No network") }.load(null,
                "[00:01.00]渡口的灯亮了\n[00:04.00]风从水面吹来\n[00:07.00]船向北方开\n[00:10.00]月亮落在身后",
                false, false, false, false) as LyricsState.Timed
        }
        val events = LinkedBlockingQueue<Triple<Selection, Action, Long?>>()
        val manager = checkNotNull(app.getSystemService(DisplayManager::class.java))
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).use { sink ->
            sink.setOnImageAvailableListener({ it.acquireLatestImage()?.close() },
                android.os.Handler(app.mainLooper))
            val display = checkNotNull(manager.createVirtualDisplay("Player UI test", width, height, 160,
                sink.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION))
            var window: Presentation? = null
            var owner: Owner? = null
            lateinit var view: ComposeView
            try {
                instrumentation.runOnMainSync {
                    val panel = Presentation(app, display.display)
                    window = panel
                    val lifecycle = Owner()
                    owner = lifecycle
                    view = ComposeView(panel.context).apply {
                        setViewTreeLifecycleOwner(lifecycle)
                        setViewTreeSavedStateRegistryOwner(lifecycle)
                        setContent {
                            ModuleTheme {
                                if (slim != null) {
                                    ModuleSettings(Options(), {}, {
                                        if (editing.value) editing.value = false else opened.value = false
                                    }, null, slim = slim, showSlim = opened.value, openSlim = { opened.value = true },
                                        showTabs = editing.value, openTabs = { editing.value = true })
                                    return@ModuleTheme
                                }
                                val submit = { key: Selection, action: Action, target: Long? ->
                                    events.add(Triple(key, action, target)); Unit
                                }
                                PlayerScreen(displayed.value, artwork, lyrics, position, expanded.value, false, true,
                                    { expanded.value = it }, { fail("Unexpected close") }, { settings.add(true) }, {}, submit,
                                    onOriginal = { nativeRequested.add(true) }, buttons = buttons.value,
                                    onPageAction = { taps.add(it) })
                            }
                        }
                    }
                    panel.setContentView(view)
                    panel.show()
                }
                val boxes = mutableMapOf<String, MutableList<Rect>>()
                val activeLyrics = mutableMapOf<String, Rect>()
                fun visit(node: SemanticsNode) {
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach {
                        val label = it.removeSuffix("（已静音）")
                        val bounds = node.boundsInRoot
                        if (!bounds.isEmpty) {
                            boxes.getOrPut(label) { mutableListOf() }.add(bounds)
                            if (node.config.getOrNull(SemanticsProperties.Selected) == true) activeLyrics[label] = bounds
                        }
                    }
                    node.config.getOrNull(SemanticsProperties.Text)?.forEach {
                        if (slimTest && !node.boundsInRoot.isEmpty) {
                            boxes.getOrPut(it.text) { mutableListOf() }.add(node.boundsInRoot)
                        }
                        if (it.text == "本次使用原播放器" && !node.boundsInRoot.isEmpty) {
                            boxes.getOrPut("原生回退按钮") { mutableListOf() }.add(node.boundsInRoot)
                        }
                    }
                    node.children.forEach(::visit)
                }
                fun snapshot() = instrumentation.runOnMainSync {
                    boxes.clear()
                    activeLyrics.clear()
                    val root = view.getChildAt(0) as? RootForTest
                    root?.semanticsOwner?.unmergedRootSemanticsNode?.let(::visit)
                }
                fun await(vararg labels: String) {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    while (SystemClock.uptimeMillis() < deadline) {
                        snapshot()
                        if (labels.all { it in boxes }) return
                        SystemClock.sleep(50)
                    }
                    fail("Missing ${labels.toList()} in ${view.width}x${view.height}: $boxes")
                }
                fun single(label: String) = checkNotNull(boxes[label]?.singleOrNull()) {
                    "Expected a single $label in ${view.width}x${view.height}: $boxes"
                }
                fun awaitActiveLine(line: String): Rect {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    while (SystemClock.uptimeMillis() < deadline) {
                        snapshot()
                        activeLyrics[line]?.let { return it }
                        SystemClock.sleep(50)
                    }
                    throw AssertionError("Expected active line $line in ${width}x$height: $activeLyrics")
                }
                fun checkLiveLyrics() {
                    val originalCenter = awaitActiveLine("风从水面吹来").center.y
                    val thirdBefore = single("船向北方开").center.y
                    // Cross the boundary on an ordinary forward tick, not a synthetic seek.
                    instrumentation.runOnMainSync { position.value = 7_150L }
                    val thirdAfter = awaitActiveLine("船向北方开").center.y
                    assertTrue("Playback progress must scroll the next line into place", thirdAfter < thirdBefore)
                    assertEquals(originalCenter, thirdAfter, 2f)
                    instrumentation.runOnMainSync { position.value = 6_050L }
                    assertEquals(originalCenter, awaitActiveLine("风从水面吹来").center.y, 2f)
                    assertTrue(events.isEmpty()) // A host time update never dispatches transport.
                }
                fun tap(label: String, longPress: Boolean = false) {
                    val point = single(label).center
                    val down = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        if (longPress && action == MotionEvent.ACTION_UP) {
                            // Wait for the long-press handler before releasing the physical gesture.
                            assertEquals(PageAction.SHUFFLE_SETTINGS, taps.poll(5, TimeUnit.SECONDS))
                        }
                        instrumentation.runOnMainSync {
                            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
                            try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                        }
                    }
                    // The player may be animating indefinitely. Each caller awaits the specific
                    // callback or next semantic state with a timeout instead of global idleness.
                }
                fun capture(name: String) {
                    if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
                    // Only this test-owned window with local fixtures, never the physical display.
                    SystemClock.sleep(500)
                    val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val result = LinkedBlockingQueue<Int>()
                    PixelCopy.request(checkNotNull(window?.window), image, { result.add(it) }, android.os.Handler(app.mainLooper))
                    assertEquals(PixelCopy.SUCCESS, result.poll(3, TimeUnit.SECONDS))
                    File(app.cacheDir, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
                fun checkActions(island: Boolean) {
                    val labels = listOf("喜欢", "播放队列", "评论", "列表循环")
                    await(*labels.toTypedArray())
                    if (island) assertTrue(labels.map(::single).zipWithNext().all { (a, b) -> a.right <= b.left })
                    labels.zip(PageAction.entries).forEach { (label, expected) ->
                        tap(label)
                        assertEquals(expected, taps.poll(3, TimeUnit.SECONDS))
                    }
                    assertTrue(taps.isEmpty() && events.isEmpty())
                    instrumentation.runOnMainSync {
                        buttons.value = buttons.value.copy(favorite = true, mode = PlayMode.SHUFFLE,
                            canOpenShuffleSettings = true)
                    }
                    await("已喜欢", "随机播放")
                    tap("随机播放", longPress = true)
                    assertTrue("release must not cycle mode", taps.isEmpty())
                    tap("随机播放")
                    assertEquals(PageAction.MODE, taps.poll(3, TimeUnit.SECONDS))
                    assertTrue(taps.isEmpty() && events.isEmpty())
                }
                if (slim != null) {
                    await("网易云精简", "新版播放页")
                    tap("网易云精简")
                    await("底栏编辑", "只看已停用")
                    tap("底栏编辑")
                    await("选择要移除的标签", "直播", "白名单")
                    tap("直播")
                    await("底栏预览 · 2 项")
                    tap("白名单")
                    await("选择要保留的标签", "底栏预览 · 2 项")
                    assertEquals(listOf(navigation.first(), navigation.last()),
                        BottomTabs(isolated).filter(navigation) { it as BottomTab })
                    capture("bottom-tabs")
                    tap("恢复原生底栏")
                    await("选择要移除的标签", "底栏预览 · 3 项")
                    tap("返回")
                    await("直播推荐", "只看已停用")
                    tap("直播推荐")
                    await("已识别 1 · 已停用 1")
                    assertEquals(1, cards(SlimStore(isolated)))
                    capture("slim-settings")
                    tap("返回")
                    await("新版播放页", "网易云精简")
                    tap("网易云精简")
                    await("直播推荐", "已识别 1 · 已停用 1")
                    tap("直播推荐")
                    await("已识别 1 · 已停用 0")
                    assertEquals(2, cards(SlimStore(isolated)))
                    return
                }
                if (portrait) {
                    await("正在播放", "播放进度", "歌词", "播放")
                    capture("deck")
                    tap("播放")
                    assertEquals(Triple(selection, Action.PLAY, null), events.poll(3, TimeUnit.SECONDS))
                    tap("歌词")
                    await("正在播放歌词", "收起歌词", "收起播放控制", "风从水面吹来")
                    checkLiveLyrics()
                    checkActions(island = true)
                    capture("lyrics")
                    tap("收起歌词")
                    await("收起播放页", "设置", "已喜欢", "随机播放")
                    tap("随机播放", longPress = true)
                    assertTrue(taps.isEmpty() && events.isEmpty())
                    tap("设置")
                    assertTrue(settings.poll(3, TimeUnit.SECONDS) == true)
                } else {
                    await("船向北方开", "播放进度")
                    val pane = single("歌词")
                    assertTrue(single("播放").right <= pane.left)
                    assertTrue(single("播放进度").right <= pane.left)
                    assertTrue(pane.contains(single("船向北方开").center))
                    checkLiveLyrics()
                    checkActions(island = false)
                    capture("wide")
                    tap("船向北方开")
                    assertEquals(Triple(selection, Action.SEEK, 7_000L), events.poll(3, TimeUnit.SECONDS))
                }
                assertTrue(events.isEmpty())
                assertTrue(nativeRequested.isEmpty())
                val page = Selection(-1, 1, null)
                val playingButtons = buttons.value
                instrumentation.runOnMainSync {
                    displayed.value = TrackSnapshot(page, Sample(
                        Media(null, "测试歌曲", "测试艺人", 60_000), null,
                        ClockAnchor(4_500, null, 0f, Transport.UNKNOWN), emptySet()))
                }
                await("原生回退按钮")
                assertFalse("播放" in boxes || "暂停" in boxes)
                instrumentation.runOnMainSync {
                    buttons.value = PageButtons(page, null, PlayMode.LIST_LOOP, false, true, false, true,
                        controller = Selection(2, 1, null))
                }
                await("原生回退按钮", "播放队列", "列表循环", "喜欢", "评论")
                if (!portrait) {
                    assertTrue(single("列表循环").right <= single("原生回退按钮").left)
                    assertTrue(single("喜欢").left >= single("原生回退按钮").right)
                }
                tap("播放队列")
                assertEquals(PageAction.QUEUE, taps.poll(3, TimeUnit.SECONDS))
                tap("列表循环")
                assertEquals(PageAction.MODE, taps.poll(3, TimeUnit.SECONDS))
                tap("原生回退按钮")
                assertTrue(nativeRequested.poll(3, TimeUnit.SECONDS) == true)
                instrumentation.runOnMainSync {
                    displayed.value = track
                    buttons.value = playingButtons
                }
                await("播放", "播放进度")
                assertFalse("原生回退按钮" in boxes)
                assertTrue(events.isEmpty())
            } finally {
                try {
                    instrumentation.runOnMainSync {
                        window?.dismiss()
                        owner?.lifecycle?.currentState = Lifecycle.State.DESTROYED
                    }
                } finally { display.release(); slim?.reset(); slim?.bottomTabs?.reset() }
            }
        }
    }
}
