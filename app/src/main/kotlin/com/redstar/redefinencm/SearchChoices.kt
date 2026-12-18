package com.redstar.redefinencm

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.util.WeakHashMap
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject

private const val SEARCH = "com.netease.cloudmusic.music.biz.search."
private const val DISCOVERY = "com.netease.cloudmusic.discovery.view."

// MixSearchFragment$i and assets/mix_search_first_cache.json. The Luna parser is shared with
// the music and recommendation pages; do not classify by generic DSL style or display text.
internal fun blockedMixSearchCard(block: JSONObject, gates: SlimGates): Boolean =
    when (block.opt("positionCode")) {
        "PAGE_RECOMMEND_SEARCH_TOP_BANNER" -> gates.off(20)
        "PAGE_RECOMMEND_DRAGON_BALL_SELECTED_RCMD", "PAGE_RECOMMEND_MORE_RCMD" -> gates.off(22)
        else -> false
    }

private inline fun searchBinding(block: () -> Unit) {
    try { block() } catch (_: ReflectiveOperationException) { } catch (_: LinkageError) { }
}

internal fun installSearchChoices(loader: ClassLoader, gates: SlimGates) {
    // DiscoverySearchBar is separate from the legacy SearchBar bound in GuideSlim. Let the
    // host's invalid-guide branch clear both the displayed hint and the on-click search target.
    searchBinding {
        val bar = loader.loadClass(DISCOVERY + "widget.DiscoverySearchBar")
        val guide = loader.loadClass("com.netease.cloudmusic.meta.SearchGuide")
        val empty = guide.getConstructor()
        val refresh = bar.getDeclaredMethod("b2", guide, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE,
            loader.loadClass("kotlin.jvm.functions.Function0"))
        if (refresh.returnType == Void.TYPE) gates.replaceArgs(refresh) { _, args ->
            if (!gates.off(21) || !guide.isInstance(args.firstOrNull())) null
            else args.toMutableList().apply { this[0] = empty.newInstance() }
        }
    }
    searchBinding {
        val bar = loader.loadClass(DISCOVERY + "widget.DiscoverySearchBar")
        val scan = bar.getDeclaredMethod("defaultSpotAsScan")
        val fallback = bar.getDeclaredMethod("V1")
        if (scan.returnType == java.lang.Boolean.TYPE && fallback.returnType == Void.TYPE) {
            gates.override(scan) { _, _ -> if (gates.off(25)) false else null }
            gates.before(fallback) { _, _ -> gates.off(25) }
        }
    }
    searchBinding {
        val owner = loader.loadClass(DISCOVERY + "newframework.delegate.MixSearchCommonDelegate")
        val icon = owner.getDeclaredField("u")
        if (icon.type.name != "com.netease.cloudmusic.theme.ui.CommonBarIconView") return@searchBinding
        icon.isAccessible = true
        // v0 creates the icon; c0 restores it on animation cancellation. Leave all host fields
        // initialized for later theme/padding updates, suppress only the recognition animation.
        for (method in listOf(owner.getDeclaredMethod("v0", Context::class.java), owner.getDeclaredMethod("c0"))) {
            if (method.returnType == Void.TYPE) gates.after(method) { receiver, _ ->
                if (gates.off(26)) (icon.get(receiver) as? View)?.visibility = View.GONE
            }
        }
        gates.before(owner.getDeclaredMethod("f0")) { _, _ -> gates.off(26) }
    }
    searchBinding {
        // Both the RN launch flag and the searchKeywordHistoryNew bridge read through H9.
        // Don't clear existing history or substitute an empty list for the persistence layer.
        val read = loader.loadClass(SEARCH + "activity.SearchActivity").getDeclaredMethod("H9")
        if (read.returnType == List::class.java && Modifier.isStatic(read.modifiers)) {
            gates.override(read) { _, _ -> if (gates.off(23)) ArrayList<Any>() else null }
        }
    }
    searchBinding {
        val save = loader.loadClass("yo1.e").getDeclaredMethod("g", loader.loadClass(SEARCH + "meta.SearchHistory"))
        if (save.returnType == Void.TYPE) gates.before(save) { _, _ -> gates.off(23) }
    }
    searchBinding {
        val parser = loader.loadClass("ln1.c")
        val string = String::class.java
        val parse = parser.getDeclaredMethod("b", JSONArray::class.java, string, string, string)
        if (parse.returnType == List::class.java && !Modifier.isStatic(parse.modifiers)) {
            gates.replaceArgs(parse) { _, args -> filteredSearchResults(args, gates) }
        }
    }
    searchBinding { bindResultTabs(loader, gates) }
    searchBinding {
        val scroll = loader.loadClass("com.facebook.react.views.scroll.ReactHorizontalScrollView")
        val layout = scroll.getDeclaredMethod("onLayout", java.lang.Boolean.TYPE, Integer.TYPE,
            Integer.TYPE, Integer.TYPE, Integer.TYPE)
        val folded = WeakHashMap<View, Int>()
        gates.after(layout) { receiver, _ ->
            val view = receiver as? ViewGroup ?: return@after
            val off = gates.off(24)
            if (!off && folded.isEmpty()) return@after
            val row = view.getChildAt(0) as? ViewGroup ?: return@after
            if (row.javaClass.simpleName != "ReactHorizontalScrollContainerView") return@after
            filterHotRank(row, off, folded)
        }
    }
}

// RN renders multiple charts in one scroller. Only collapse the named chart, not adjacent
// music charts. Use the verified title path, never a song name or a search-history string.
internal fun filterHotRank(row: ViewGroup, off: Boolean, folded: MutableMap<View, Int>) {
    if (row.childCount !in 1..32) return
    for (index in 0 until row.childCount) {
        val chart = row.getChildAt(index) as? ViewGroup ?: continue
        val header = chart.getChildAt(0) as? ViewGroup
        val title = (header?.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? TextView
        if (off && header?.isClickable == true && title?.text?.toString() == "热搜榜") {
            if (chart.visibility != View.GONE) {
                folded[chart] = chart.visibility
                chart.visibility = View.GONE
            }
        } else folded.remove(chart)?.let { if (chart.visibility == View.GONE) chart.visibility = it }
    }
}

// ln1.c.b forwards each block to ln1.b$a.c. Do not inspect the query, trace IDs or resources.
internal fun filteredSearchResults(args: List<Any?>, gates: SlimGates): List<Any?>? {
    val source = args.firstOrNull() as? JSONArray ?: return null
    val media = gates.off(27)
    val music = gates.off(28)
    if (!media && !music) return null
    var output: JSONArray? = null
    for (i in 0 until source.length()) {
        val drop = when (source.optJSONObject(i)?.opt("blockCode")) {
            "search_block_video", "search_block_live", "search_block_mlog", "search_block_note" -> media
            "search_block_song", "search_block_song_rec", "search_block_hot_result_related_resources_song",
            "search_block_album", "search_block_artist", "search_block_artist_card", "search_block_artist_rec",
            "search_block_playlist", "search_block_local_song", "search_block_local_album", "search_block_local_playlist" -> music
            else -> false
        }
        if (drop) {
            if (output == null) output = JSONArray().also { copy -> for (j in 0 until i) copy.put(source.opt(j)) }
        } else output?.put(source.opt(i))
    }
    return output?.let { kept -> args.toMutableList().apply { this[0] = kept } }
}

private fun bindResultTabs(loader: ClassLoader, gates: SlimGates) {
    val path = SEARCH + "result.home.SearchResultPageTab"
    val page = loader.loadClass(path)
    val tab = loader.loadClass("$path\$TabType")
    val group = loader.loadClass("$path\$c")
    val type = tab.getDeclaredMethod("getTabType")
    val title = tab.getDeclaredMethod("getTabName")
    val all = page.getDeclaredMethod("f")
    if (all.returnType != List::class.java || type.returnType != Integer.TYPE || title.returnType != String::class.java) return
    // f() returns the same private ArrayList used for labels, indices and pager fragments.
    // Filter after local, explicit and remote writers, before the pager observes the new model.
    for (writer in listOf(page.getDeclaredMethod("j", group, Integer.TYPE, IntArray::class.java),
            page.getDeclaredMethod("p", group, Integer.TYPE), page.getDeclaredMethod("x", List::class.java, Integer.TYPE))) {
        if (writer.returnType != Void.TYPE || Modifier.isStatic(writer.modifiers)) continue
        gates.after(writer) { receiver, _ ->
            val media = gates.off(27)
            val music = gates.off(28)
            if (!media && !music) return@after
            val tabs = all.invoke(receiver) as? ArrayList<*> ?: return@after
            if (tabs.size !in 2..64) return@after
            val drop = ArrayList<Int>()
            for ((index, item) in tabs.withIndex()) {
                if (!tab.isInstance(item)) return@after
                val hide = when (type.invoke(item)) {
                    1014 -> media
                    1, 1019, 10, 100, 1000 -> music
                    1018 -> false // 综合
                    else -> media && when (title.invoke(item)) {
                        "短视频", "视频", "直播", "笔记", "Mlog" -> true
                        else -> false
                    }
                }
                if (hide) drop.add(index)
            }
            // A dedicated, single-purpose search must never be left without a page.
            if (drop.size < tabs.size) for (i in drop.indices.reversed()) tabs.removeAt(drop[i])
        }
    }
}
