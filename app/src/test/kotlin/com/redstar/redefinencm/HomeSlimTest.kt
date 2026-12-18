package com.redstar.redefinencm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeSlimTest {
    private class Gates(vararg val disabled: String) : SlimGates {
        val hits = mutableListOf<String>()
        val evidence = mutableListOf<String>()

        override fun blocked(id: String, group: String, title: String, evidence: String): Boolean {
            hits += id
            this.evidence += evidence
            assertEquals("首页推荐", group)
            assertTrue(id.matches(Regex("home\\.[a-z0-9_.]+")))
            assertTrue(evidence.length in 1..120)
            return id in disabled
        }
    }

    private fun card(type: String, code: String = "") = JSONObject().put("showType", type).put("blockCode", code)

    @Test fun observeOnlyByDefaultWithoutReplacingThePageOrStoringUserData() {
        val array = JSONArray().put(card("HOMEPAGE_SLIDE_LISTEN_LIVE"))
            .put(card("HOMEPAGE_LOCAL_CUSTOM_RN").put("blockName", "private 直播推荐"))
            .put(card("HOMEPAGE_LOCAL_CUSTOM_RN").put("uiElement", JSONObject()
                .put("mainTitle", JSONObject().put("title", "private 热门话题"))))
            .put(card("HOMEPAGE_PERSONAL_MLOG_PRIVATE"))
        val gates = Gates()
        assertNull(filteredHomeArgs(listOf(array, true), gates))
        assertEquals(listOf("home.live", "home.live", "home.topic", "home.mlog"), gates.hits)
        assertTrue(gates.evidence.none { it.contains("private", ignoreCase = true) })
        assertTrue(gates.evidence.any { "直播" in it })
    }

    @Test fun removesOnlyOptedOutCardsBeforeConversionWithoutMutatingTheSourceOrFlag() {
        val music = card("HOMEPAGE_SLIDE_PLAYLIST").put("blockName", "直播")
        val podcast = card("SLIDE_MUSICPODCAST_VOICE")
        val circle = card("HOMEPAGE_SLIDE_CIRCLE_SMALL")
        val original = JSONArray().put(music).put(card("BANNER")).put(podcast).put(JSONObject.NULL)
            .put(card("HOMEPAGE_LOCAL_CUSTOM_RN", "HOMPAGE_BLOCK_VIP_RCMD")).put(circle)
        val gates = Gates("home.banner", "home.vip")
        val args = checkNotNull(filteredHomeArgs(listOf(original, false), gates))
        assertEquals(6, original.length())
        assertEquals(false, args[1])
        val kept = args[0] as JSONArray
        assertEquals(4, kept.length())
        assertSame(music, kept.get(0))
        assertSame(podcast, kept.get(1))
        assertTrue(kept.isNull(2))
        assertSame(circle, kept.get(3))
        assertEquals(listOf("home.banner", "home.podcast", "home.vip", "home.circle"), gates.hits)
    }

    @Test fun ignoresResourceContentsAndNeverFiltersShortcutsOrMusicOnTitleHints() {
        val unknown = card("HOMEPAGE_LOCAL_CUSTOM_RN").put("creatives", JSONArray().put(JSONObject()
            .put("title", "直播").put("user", "会员福利")))
        val source = JSONArray().put(unknown).put(card("DRAGON_BALL").put("blockName", "商城"))
            .put(card("new", "HOMEPAGE_BLOCK_SCENE_SONG_3").put("blockName", "直播"))
            .put(card("HOMEPAGE_SLIDE_TOPLIST").put("blockName", "播客"))
            .put(card("custom").put("blockName", "直播歌单"))
            .put(JSONObject().put("blockCode", "HOMEPAGE_BLOCK_LISTEN_LIVE"))
        val gates = Gates("home.live", "home.vip", "home.shop", "home.podcast")
        assertNull(filteredHomeArgs(listOf(source, false), gates))
        assertTrue(gates.hits.isEmpty())
    }

    @Test fun mediaFeedVariantsKeepMusicAndSocialCards() {
        val circle = card("HOMEPAGE_BLOCK_CIRCLE")
        val music = card("HOMEPAGE_SLIDE_PLAYLIST").put("blockName", "Mlog")
        val source = JSONArray().put(card("HOMEPAGE_BLOCK_SHORT_VIDEO")).put(circle)
            .put(card("HOMEPAGE_LOCAL_CUSTOM_RN").put("blockName", "精选 MLOG"))
            .put(card("HOMEPAGE_BLOCK_LOOK_LIVE")).put(music)
        val args = checkNotNull(filteredHomeArgs(listOf(source, true), Gates("home.mlog", "home.live")))
        val kept = args[0] as JSONArray
        assertEquals(2, kept.length())
        assertSame(circle, kept.get(0))
        assertSame(music, kept.get(1))
    }

    @Test fun combinedAndStandalonePodcastBookAndVoiceCardsUseIndependentFlags() {
        val source = JSONArray().put(card("SLIDE_PODCAST_VOICE_MORE_TAB"))
            .put(card("HOMEPAGE_LOCAL_CUSTOM_RN").put("blockName", "听书精选"))
            .put(card("SLIDE_VOICE_LIST")).put(card("HOMEPAGE_PODCAST24"))
        val gates = Gates("home.podcast_books", "home.book", "home.voice", "home.podcast")
        val args = checkNotNull(filteredHomeArgs(listOf(source, true), gates))
        assertEquals(0, (args[0] as JSONArray).length())
        assertEquals(listOf("home.podcast_books", "home.book", "home.voice", "home.podcast"), gates.hits)
        assertNull(filteredHomeArgs(listOf(source, 1), gates))
        assertNull(filteredHomeArgs(listOf(42, true), gates))
        assertNull(filteredHomeArgs(emptyList(), gates))
    }
}
