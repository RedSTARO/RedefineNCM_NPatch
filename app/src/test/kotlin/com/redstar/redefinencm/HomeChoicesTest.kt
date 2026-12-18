package com.redstar.redefinencm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeChoicesTest {
    private class Flags(vararg val off: Int) : SlimGates {
        override fun off(number: Int) = number in off
    }

    @Test fun nativeTabsPreserveIdentityAndDoNotOverrideUnrecognizedRoutes() {
        val rows = listOf(DiscoveryChoice("fastPlay", "心动", "native"), DiscoveryChoice("rcmd", "推荐", "native"),
            DiscoveryChoice("year", "年报十周年", "rn"), DiscoveryChoice("music", "音乐", "native"),
            DiscoveryChoice("podcast", "播客", "native"), DiscoveryChoice("vBook", "听书", "rn"),
            DiscoveryChoice("event", "活动", "h5"), DiscoveryChoice("unknown", "新栏目", "rn"))
        assertSame(rows, filterDiscoveryTabs(rows, Flags()) { it })
        val result = filterDiscoveryTabs(rows, Flags(1, 3, 6, 7)) { it }
        assertEquals(listOf(rows[1], rows[3], rows[7]), result)
        assertSame(rows[1], result.first())
        assertEquals(8, rows.size)
        assertEquals(listOf(rows[1], rows[7]), filterDiscoveryTabs(rows, Flags(1, 2, 3, 5, 6, 7)) { it })
        assertSame(rows, filterDiscoveryTabs(rows, Flags(1)) { if (it.code == "music") null else it })
        val secondary = rows.takeLast(4)
        assertSame(secondary, filterDiscoveryTabs(secondary, Flags(3, 6, 7)) { it })
    }

    @Test fun mixedCarouselDropsOnlyDisabledTilesAndLeavesCacheUntouched() {
        val titles = listOf("榜单推荐", "每日推荐", "相似艺人漫游", "未知")
        val tiles = JSONArray().also { a -> titles.forEach { a.put(JSONObject().put("title", it)) } }
        val group = JSONObject().put("resources", tiles).put("title", "每日推荐")
        val daily = JSONObject().put("positionCode", "PAGE_RECOMMEND_DAILY_RECOMMEND")
            .put("dslData", JSONObject().put("blockResource", group))
        val page = JSONObject().put("blocks", JSONArray().put(daily)).put("cursor", 7)
        val args = listOf(page, true)
        assertNull(filteredMixArgs(args, Flags()))
        for ((index, number) in listOf(9, 8, 10).withIndex()) {
            val changed = checkNotNull(filteredMixArgs(args, Flags(number)))
            assertEquals(true, changed[1])
            val copy = changed[0] as JSONObject
            assertEquals(7, copy.getInt("cursor"))
            val kept = copy.getJSONArray("blocks").getJSONObject(0).getJSONObject("dslData")
                .getJSONObject("blockResource").getJSONArray("resources")
            assertEquals(titles.filterIndexed { i, _ -> i != index },
                (0 until kept.length()).map { kept.getJSONObject(it).getString("title") })
            assertSame(tiles.get(3), kept.get(2))
            assertEquals(4, tiles.length())
        }
    }

    @Test fun liveDailyTilesMatchBusinessTypesWithoutRemovingOtherDailyContent() {
        val models = listOf("hot_song_board", "daily_song_rec", "artist_fm", "fm", "tag_daily_rec")
        val tiles = JSONArray().apply { models.forEach { put(JSONObject().put("moduleType", it)) } }
        val block = JSONObject().put("positionCode", "PAGE_RECOMMEND_DAILY_RECOMMEND")
            .put("dslData", JSONObject().put("blockResource", JSONObject().put("resources", tiles)))
        val args = listOf(JSONObject().put("blocks", JSONArray().put(block)), false)
        val page = filteredMixArgs(args, Flags(8, 9, 10))!![0] as JSONObject
        val kept = page.getJSONArray("blocks").getJSONObject(0).getJSONObject("dslData")
            .getJSONObject("blockResource").getJSONArray("resources")
        assertEquals(2, kept.length())
        assertSame(tiles.get(3), kept.get(0))
        assertSame(tiles.get(4), kept.get(1))
        assertNull(filteredMixArgs(args, Flags()))
    }

    @Test fun liveLunaBlocksUsePositionEvenWhenDslModuleKeysChange() {
        val positions = mapOf(9 to "RANK", 11 to "SPECIAL_CLOUD_VILLAGE_PLAYLIST", 12 to "ALL_LISTEN",
            54 to "PODCAST_AUDIO_BOOK")
        val blocks = JSONArray()
        for (position in positions.values) blocks.put(JSONObject().put("positionCode", "PAGE_RECOMMEND_$position")
            .put("dslData", JSONObject().put("dslShowTitle", true)))
        val args = listOf(JSONObject().put("blocks", blocks), false)
        for ((choice, position) in positions) {
            val page = filteredMixArgs(args, Flags(choice))!![0] as JSONObject
            val kept = page.getJSONArray("blocks")
            assertEquals(3, kept.length())
            assertFalse((0 until kept.length()).any { kept.getJSONObject(it).getString("positionCode") == "PAGE_RECOMMEND_$position" })
        }
        assertNull(filteredMixArgs(args, Flags()))
        assertEquals(4, blocks.length())
    }

    @Test fun sectionRulesWorkForBothParsersButIgnoreTracksAndOtherPages() {
        val playlist = JSONObject().put("showType", "HOMEPAGE_SLIDE_PLAYLIST").put("blockCode", "HOMEPAGE_BLOCK_PLAYLIST_RCMD")
        val legacy = JSONArray().put(playlist)
        assertNull(filteredHomeArgs(listOf(legacy, false), Flags(12)))
        assertEquals(0, (filteredHomeArgs(listOf(legacy, false), Flags(11))!![0] as JSONArray).length())
        fun block(code: String, title: String) = JSONObject().put("positionCode", code)
            .put("dslData", JSONObject().put("title", title))
        val other = block("OTHER", "新村民都爱听")
        val blocks = JSONArray().put(block("PAGE_RECOMMEND_TEST", "新村民都爱听"))
            .put(block("PAGE_RECOMMEND_TEST", "云村推荐歌单")).put(other).put(JSONObject.NULL)
        val args = listOf(JSONObject().put("blocks", blocks), false)
        val result = (filteredMixArgs(args, Flags(11, 12))!![0] as JSONObject).getJSONArray("blocks")
        assertSame(other, result.get(0))
        assertTrue(result.isNull(1))
        assertEquals(4, blocks.length())
        assertNull(filteredMixArgs(listOf(JSONObject(), 42), Flags(12)))
    }
}
