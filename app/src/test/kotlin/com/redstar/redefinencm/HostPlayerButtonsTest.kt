package com.redstar.redefinencm

import android.app.Activity
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.RelativeLayout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import com.leejlredstar.redefinencm.kmp.ui.component.playModeIcon
import com.netease.cloudmusic.meta.MusicInfo
import com.netease.cloudmusic.utils.lw
import com.redstar.redefinencm.lyrics.LyricsRepository
import com.redstar.redefinencm.playback.ClockAnchor
import com.redstar.redefinencm.playback.Media
import com.redstar.redefinencm.playback.Sample
import com.redstar.redefinencm.playback.Selection
import com.redstar.redefinencm.playback.TrackSnapshot
import com.redstar.redefinencm.playback.Transport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mi0.m1
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The fixture deliberately contains NO native buttons, click listeners or transport commands.
 * Only the 9.6.43 business methods can record a call. No real account or network is involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h844dp-port-mdpi")
class HostPlayerButtonsTest {
    class Music(var musicId: Long = 53L, var matchedMusicId: Long = 0L)
    class Operator(var isStar: Boolean = false, var hideLikeAndCountView: Boolean = false)
    class Control(var playMode: Int = 1)
    class Component(var isLikeAnimFinished: Boolean = true)
    class Page {
        val musicInfoState = Music()
        val playerOperatorState = Operator()
        val playerControlState = Control()
    }

    open class Base : Activity() {
        val calls = mutableListOf<String>()
        val song = MusicInfo()
        var currentMusic: MusicInfo? = song
        val page = Page()
        var unavailable = false
        var isNetworkActive = true
        fun k0(): Page = if (unavailable) error("state not ready") else page
        fun showPlayerListDialog() { calls += "queue" }
        fun P3() { calls += "cycle" }
    }

    class Player : Base() {
        val supportFragmentManager = Any()
        fun tb() { calls += "toggle" }
        fun c6() { calls += "previous" }
        fun o3() { calls += "next" }
        private var q1: Any? = null
        val component = Component()
        fun installCommentClickAnalytics() { q1 = Any() }
        fun og() = component
        protected fun tf(source: m1) { calls += "star:${source.name}" }
        fun Zj(lyrics: Boolean) { calls += "comments:$lyrics" }
        fun wf() { calls += "hint" }
    }

    private val owner = Robolectric.buildActivity(Player::class.java).setup().windowFocusChanged(true)
    private val activity = owner.get()
    private val calls = activity.calls
    private val key = Selection(1, 1, "53")
    private val item = TrackSnapshot(key, Sample(Media("53", "测试", "艺人", 65_000L, songId = 53L),
        null, ClockAnchor(12_000L, null, 0f, Transport.PAUSED), emptySet()))
    private val route = Route()
    private var verify: suspend (Selection) -> Boolean = { it == key }
    private var presentation: HostPresentation? = null
    private val surface by lazy {
        HostSurface(activity, SurfaceKind.PLAYER, activity.resources, route,
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            LyricsRepository { _, _ -> error("no network") },
            { throw it }, verifySelection = { verify(it) }, presentation = presentation)
    }
    private val reader = HostPlayerButtons(activity)
    private val root = RelativeLayout(activity).apply {
        id = 0x7f0929e9
        addView(RelativeLayout(activity).apply { id = 0x7f092a36 })
    }
    private val operator = activity.page.playerOperatorState
    private val control = activity.page.playerControlState
    private val flags = activity.song.config
    private fun state() = checkNotNull(reader.read(item))

    @After fun close() {
        lw.debounce = false
        surface.close()
        pm0.c.store = null
        owner.pause().stop().destroy()
    }

    private fun mount(lyrics: Boolean = false): List<SemanticsNode> {
        Options(motion = false, netease = false).save(activity)
        activity.setContentView(root)
        route.expanded = lyrics
        surface.start()
        surface.update(item)
        assertEquals(View.INVISIBLE, root.visibility)
        assertTrue(root.isAttachedToWindow)
        assertTrue(calls.isEmpty())
        val slot = (root.parent as FrameLayout).getChildAt(0) as FrameLayout
        val metrics = activity.resources.displayMetrics
        fun spec(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        // As in HostSongTest, lay out a real first frame without idling the animation clock.
        slot.measure(spec(metrics.widthPixels), spec(metrics.heightPixels))
        slot.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        val compose = slot.getChildAt(0) as ComposeView
        val tree = (compose.getChildAt(0) as RootForTest).semanticsOwner.rootSemanticsNode
        fun visit(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::visit)
        return visit(tree)
    }

    private fun List<SemanticsNode>.node(label: String) = single {
        it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
    }
    private fun List<SemanticsNode>.action(label: String): () -> Boolean {
        val node = node(label)
        assertFalse("$label has no hit area", node.boundsInRoot.isEmpty)
        assertFalse("$label disabled", SemanticsProperties.Disabled in node.config)
        return checkNotNull(node.config[SemanticsActions.OnClick].action)
    }

    private fun checkDeck() {
        val nodes = mount()
        assertEquals(ToggleableState.Off, nodes.node("喜欢").config[SemanticsProperties.ToggleableState])
        assertEquals(Role.Button, nodes.node("列表循环").config[SemanticsProperties.Role])
        assertNull(nodes.node("列表循环").config.getOrNull(SemanticsProperties.ToggleableState))
        assertEquals("切换播放模式", nodes.node("列表循环").config[SemanticsActions.OnClick].label)
        assertNull(nodes.node("列表循环").config.getOrNull(SemanticsActions.OnLongClick))
        for (label in listOf("喜欢", "播放队列", "评论", "列表循环")) nodes.action(label)()
        assertEquals(listOf("star:Vinyl", "queue", "comments:false", "cycle", "hint"), calls)
        assertEquals(false, state().favorite)
        assertEquals(PlayMode.LIST_LOOP, state().mode)
        assertFalse(route.native || route.settings)
    }

    @Test fun portraitUsesBusinessMethodsWithoutButtonViewsOrOptimisticState() = checkDeck()

    @Test fun transportUsesNativeFunctionsEvenWhenSessionOffersNoCommandsAndRejectsLateActions() {
        val song = HostPresentationTest.Song(53, 65_000)
        HostPresentationTest.Service.song = song
        HostPresentationTest.Client.song = song
        HostPresentationTest.Client.currentTime = 7_001
        HostPresentationTest.Client.isPlaying = false
        vi0.s.a.d().isPaused = true
        presentation = HostPresentation(activity, HostPresentationTest.Service::class.java,
            HostPresentationTest.Client::class.java)
        val nodes = mount()
        nodes.action("播放")()
        nodes.action("上一首")()
        nodes.action("下一首")()
        assertEquals(listOf("toggle", "previous", "next"), calls)
        val gate = CompletableDeferred<Boolean>()
        verify = { gate.await() }
        nodes.action("下一首")()
        HostPresentationTest.Service.song = HostPresentationTest.Song(54)
        gate.complete(true)
        assertEquals(3, calls.size)
    }

    @Test @Config(qualifiers = "zh-rCN-w900dp-h430dp-land-mdpi")
    fun landscapeKeepsAllFourActionsIndependentOfTransport() = checkDeck()

    private fun checkShuffleDeck() {
        control.playMode = PlayMode.SHUFFLE.value
        val nodes = mount()
        val longPress = nodes.node("随机播放").config[SemanticsActions.OnLongClick]
        assertEquals("打开随机播放设置", longPress.label)
        checkNotNull(longPress.action)()
        assertEquals(listOf("shuffle-settings"), calls)
        nodes.action("随机播放")()
        assertEquals(listOf("shuffle-settings", "cycle", "hint"), calls)
        assertFalse(route.native || route.settings)
    }

    @Test fun shuffleLongPressOpensOnlyTheHostSheet() = checkShuffleDeck()

    @Test @Config(qualifiers = "zh-rCN-w900dp-h430dp-land-mdpi")
    fun landscapeShuffleLongPressOpensOnlyTheHostSheet() = checkShuffleDeck()

    @Test fun shuffleSettingsRequireLiveShuffleAndTheSameOccurrence() {
        for (mode in PlayMode.entries) {
            control.playMode = mode.value
            assertEquals(mode == PlayMode.SHUFFLE, state().allows(PageAction.SHUFFLE_SETTINGS))
        }
        control.playMode = PlayMode.SHUFFLE.value
        val expected = state()
        assertFalse(reader.request(item.copy(selection = key.copy(occurrence = 2)), expected, PageAction.SHUFFLE_SETTINGS, false))
        control.playMode = PlayMode.LIST_LOOP.value
        assertFalse(reader.request(item, expected, PageAction.SHUFFLE_SETTINGS, false))
        assertFalse(reader.request(item, state(), PageAction.SHUFFLE_SETTINGS, false))
        assertTrue(calls.isEmpty())
    }

    private fun checkIsland() {
        operator.isStar = true
        control.playMode = 2
        val nodes = mount(lyrics = true)
        val labels = listOf("已喜欢", "播放队列", "评论", "随机播放")
        val bounds = labels.map { nodes.node(it).boundsInRoot }
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left && a.center.y == b.center.y })
        assertEquals(ToggleableState.On, nodes.node("已喜欢").config[SemanticsProperties.ToggleableState])
        assertEquals(Role.Button, nodes.node("随机播放").config[SemanticsProperties.Role])
        checkNotNull(nodes.node("随机播放").config[SemanticsActions.OnLongClick].action)()
        assertEquals(listOf("shuffle-settings"), calls)
        calls.clear()
        labels.forEach { nodes.action(it)() }
        assertEquals(listOf("star:Lyric", "queue", "comments:true", "cycle", "hint"), calls)
        assertTrue(route.expanded)
    }

    @Test fun lyricsIslandUsesKmpOrderAndLyricSourceArguments() = checkIsland()

    @Test @Config(qualifiers = "zh-rCN-w320dp-h680dp-port-mdpi")
    fun compactLyricsIslandUsesTheSameOrderAndActions() = checkIsland()

    @Test fun displayedControlsFollowTheStoreAndResourceRulesInsteadOfLocalToggles() {
        val initial = state()
        assertEquals(PageButtons(key, false, PlayMode.LIST_LOOP, true, true, true, true, songId = 53L), initial)
        for ((i, mode) in PlayMode.entries.withIndex()) {
            control.playMode = i + 1
            assertEquals(mode, state().mode)
        }
        control.playMode = 1
        operator.isStar = true
        assertFalse(reader.request(item, initial, PageAction.FAVORITE, false))
        assertEquals(true, state().favorite)
        val updated = state()
        activity.component.isLikeAnimFinished = false
        assertFalse(reader.request(item, updated, PageAction.FAVORITE, false))
        assertFalse(state().canFavorite)
        activity.component.isLikeAnimFinished = true
        activity.isNetworkActive = false
        assertFalse(state().canFavorite || state().canComment)
        assertTrue(state().canChangeMode && state().canOpenQueue)
        activity.isNetworkActive = true
        flags.disableOpenPlayList = true
        flags.starHide = true
        flags.commitHide = true
        assertFalse(state().canOpenQueue || state().canFavorite || state().canComment)
        assertTrue(state().canChangeMode)
        assertFalse(reader.request(item, updated, PageAction.QUEUE, false))
        assertTrue(calls.isEmpty())
    }

    @Test fun everyKnownModeHasItsOwnVectorSilhouette() {
        val vectors = PlayMode.entries.map(::playModeIcon)
        assertEquals(PlayMode.entries.size, vectors.map { it.root }.distinct().size)
        assertEquals("Repeat", playModeIcon(PlayMode.LIST_LOOP).name)
        assertEquals("RepeatOne", playModeIcon(PlayMode.SINGLE_LOOP).name)
        assertEquals("Shuffle", playModeIcon(PlayMode.SHUFFLE).name)
        assertEquals("Infinite", playModeIcon(PlayMode.INFINITE).name)
    }

    @Test fun modeObservationIsPostedDeduplicatedAndRemovedOnClose() {
        val store = object : wc2.l {
            val observers = mutableListOf<(Any) -> Unit>()
            override fun a(listener: (Any) -> Unit) { observers += listener }
            override fun b(listener: (Any) -> Unit) { observers.remove(listener) }
            override fun k0(): Any = activity.page
            fun commit(value: Int) {
                control.playMode = value
                observers.forEach { it(k0()) }
            }
        }
        pm0.c.store = store
        val commits = mutableListOf<PlayMode?>()
        val observer = checkNotNull(reader.observeMode { commits += state().mode })
        val main = shadowOf(Looper.getMainLooper())
        store.commit(PlayMode.LIST_LOOP.value)
        main.idle()
        assertTrue(commits.isEmpty())
        store.commit(PlayMode.SHUFFLE.value)
        store.commit(PlayMode.SINGLE_LOOP.value)
        assertTrue("Do not run under the store's read lock", commits.isEmpty())
        main.idle()
        assertEquals(listOf(PlayMode.SINGLE_LOOP), commits)
        store.commit(PlayMode.INFINITE.value)
        observer.close()
        observer.close()
        main.idle()
        assertEquals(listOf(PlayMode.SINGLE_LOOP), commits)
        assertTrue(store.observers.isEmpty())
    }

    @Test fun commentDebounceAndThirdPartyInterceptionStayInForce() {
        val expected = state()
        fun request() = reader.request(item, expected, PageAction.COMMENTS, false)
        lw.debounce = true
        assertFalse(request())
        lw.debounce = false
        activity.song.intercepted = true
        assertFalse(request())
        assertTrue(calls.isEmpty())
    }

    @Test fun nativeCommentClickAnalyticsDoesNotDisableVinylComments() {
        activity.installCommentClickAnalytics()
        mount().action("评论")()
        assertEquals(listOf("comments:false"), calls)
    }

    @Test fun nativeCommentClickAnalyticsDoesNotDisableLyricComments() {
        activity.installCommentClickAnalytics()
        mount(lyrics = true).action("评论")()
        assertEquals(listOf("comments:true"), calls)
    }

    @Test fun commentClickSurvivesAnUnrelatedModeAndFavoriteUpdateDuringVerification() {
        val comment = mount().action("评论")
        val gate = CompletableDeferred<Boolean>()
        verify = { gate.await() }
        comment()
        operator.isStar = true
        control.playMode = PlayMode.SINGLE_LOOP.value
        surface.discovered() // publish the unrelated state changes before verification completes
        gate.complete(true)
        assertEquals(listOf("comments:false"), calls)
    }

    @Test fun commentClickRechecksNativeVisibilityEvenBeforeUiRefresh() {
        val expected = state()
        operator.isStar = true
        control.playMode = PlayMode.SINGLE_LOOP.value
        assertTrue(reader.request(item, expected, PageAction.COMMENTS, false))
        flags.commitHide = true
        assertFalse(reader.request(item, expected, PageAction.COMMENTS, false))
        assertEquals(listOf("comments:false"), calls)
    }

    @Test fun musicCommentChoiceStillBlocksDisplayAndInFlightClick() {
        val slim = SlimStore(activity)
        val guarded = HostPlayerButtons(activity, slim)
        val expected = checkNotNull(guarded.read(item))
        assertTrue(expected.canComment)
        slim.setChoice(56, true)
        val blocked = checkNotNull(guarded.read(item))
        assertFalse(blocked.canComment)
        assertTrue(blocked.canOpenQueue)
        assertFalse(guarded.request(item, expected, PageAction.COMMENTS, false))
        assertTrue(calls.isEmpty())
        slim.setChoice(56, false)
        assertTrue(guarded.request(item, expected, PageAction.COMMENTS, false))
        assertEquals(listOf("comments:false"), calls)
    }

    @Test fun incompleteModeApiDoesNotPartiallySwitchOrDisableQueue() {
        val other = Robolectric.buildActivity(Base::class.java).setup()
        try {
            val api = HostPlayerButtons(other.get())
            val buttons = checkNotNull(api.read(item))
            assertFalse(buttons.canChangeMode || buttons.canFavorite || buttons.canComment)
            assertFalse(api.request(item, buttons, PageAction.MODE, false))
            assertTrue(api.request(item, buttons, PageAction.QUEUE, false))
            assertEquals(listOf("queue"), other.get().calls)
        } finally { other.pause().stop().destroy() }
    }

    @Test fun coldSessionExposesQueueAndModeWithoutTreatingMetadataAsTheCurrentSong() {
        val full = state()
        activity.currentMusic = null
        activity.page.musicInfoState.musicId = 0
        val empty = state()
        assertEquals(PageButtons(key, null, PlayMode.LIST_LOOP, false, true, false, true), empty)
        assertFalse(reader.request(item, full, PageAction.FAVORITE, false))
        assertFalse(reader.request(item, empty, PageAction.COMMENTS, false))
        assertTrue(reader.request(item, empty, PageAction.QUEUE, false))
        assertTrue(reader.request(item, empty, PageAction.MODE, false))
        assertEquals(listOf("queue", "cycle", "hint"), calls)
        val unsynced = item.copy(sample = item.sample.copy(media = item.sample.media!!.copy(songId = null)))
        assertEquals(empty, reader.read(unsynced))
        activity.page.musicInfoState.musicId = 17
        assertNull(reader.read(item))
        activity.currentMusic = activity.song
        activity.page.musicInfoState.musicId = 53
        assertEquals(full, state())
        assertFalse(reader.request(item, empty, PageAction.MODE, false))
    }

    @Test fun stoppedControllerNeedsBothPageIdsAndNeverBindsTheDisplayedTitleAsAnId() {
        val page = item.copy(selection = Selection(-1, 1, null), sample = item.sample.copy(
            media = Media(null, "12345", "艺人", 65_000)))
        val stopped = Selection(4, 2, null)
        assertNull(reader.read(page))
        assertNull(reader.read(page, key))
        val bound = checkNotNull(reader.read(page, stopped))
        assertEquals(53L, bound.songId)
        assertEquals(stopped, bound.controller)
        assertTrue(bound.canFavorite && bound.canOpenQueue && bound.canChangeMode && bound.canComment)
        assertTrue(reader.request(page, bound, PageAction.QUEUE, false))
        activity.song.filterMusicId = 27
        assertNull(reader.read(page, stopped))
        activity.page.musicInfoState.musicId = 27
        assertFalse(reader.request(page, bound, PageAction.FAVORITE, false))
        assertEquals(27L, reader.read(page, stopped)?.songId)
        activity.currentMusic = null
        val empty = checkNotNull(reader.read(page, stopped))
        assertFalse(empty.canFavorite || empty.canComment)
        assertTrue(empty.canOpenQueue && empty.canChangeMode)
        assertEquals(listOf("queue"), calls)
    }

    @Test fun rejectUnknownStatesAndMismatchedActivityReduxAndControllerIds() {
        val music = activity.page.musicInfoState
        music.musicId = 17
        assertNull(reader.read(item))
        music.matchedMusicId = 53
        assertTrue(state().canFavorite)
        activity.song.filterMusicId = 17
        assertNull(reader.read(item))
        activity.song.filterMusicId = 53
        operator.hideLikeAndCountView = true
        control.playMode = 99
        val buttons = state()
        assertNull(buttons.favorite)
        assertNull(buttons.mode)
        assertFalse(buttons.canFavorite || buttons.canChangeMode)
        assertTrue(buttons.canOpenQueue && buttons.canComment)
        assertNull(reader.read(item.copy(selection = key.copy(session = -1))))
        assertNull(reader.read(item.copy(sample = item.sample.copy(media = item.sample.media!!.copy(songId = null)))))
        activity.unavailable = true
        assertNull(reader.read(item))
        assertTrue(calls.isEmpty())
    }

    @Test fun noCallAfterPodcastSwitchOrStaleStoreDuringControllerCheck() {
        val nodes = mount()
        val podcast = FrameLayout(activity).apply { id = 0x7f092ad5 }
        root.addView(podcast)
        nodes.action("播放队列")()
        podcast.visibility = View.GONE
        val gate = CompletableDeferred<Boolean>()
        verify = { gate.await() }
        nodes.action("喜欢")()
        operator.isStar = true // would now undo an external change
        gate.complete(true)
        assertTrue(calls.isEmpty())
    }

    @Test fun callbacksCannotOutliveTheFocusOrOccurrenceEvenWhenTheIdReturns() {
        val nodes = mount()
        owner.windowFocusChanged(false)
        nodes.action("播放队列")()
        owner.windowFocusChanged(true)
        val old = nodes.action("评论")
        verify = { true }
        surface.update(item.copy(selection = Selection(1, 2, "54"), sample = item.sample.copy(
            media = item.sample.media!!.copy(id = "54", songId = 54))))
        surface.update(item.copy(selection = key.copy(occurrence = 3)))
        old()
        surface.update(null)
        old()
        assertTrue(root.isShown)
        assertTrue(calls.isEmpty())
    }

    @Test fun sessionRecheckAndPendingActionAreCancelledOnClose() {
        val nodes = mount()
        verify = { false }
        nodes.action("播放队列")()
        val gate = CompletableDeferred<Boolean>()
        var started = false
        verify = { started = true; gate.await() }
        nodes.action("喜欢")()
        assertTrue(started)
        surface.close()
        gate.complete(true)
        assertTrue(calls.isEmpty())
        assertTrue(root.isShown)
    }
}
