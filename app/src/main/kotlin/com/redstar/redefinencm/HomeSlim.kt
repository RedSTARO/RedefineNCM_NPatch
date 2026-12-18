package com.redstar.redefinencm

import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject

/** DiscoveryBlockData.fromJson passes only its `blocks` array here, before the host schedules
 * one Future per card. Do not change the response, the cached array, pagination or tab data. */
internal fun installHomeSlim(loader: ClassLoader, gates: SlimGates) {
    val parse = try {
        val parser = loader.loadClass("tl.o")
        val block = loader.loadClass("$HOST_CODE.discovery.data.meta.block.DiscoveryBlock")
        val one = parser.getDeclaredMethod("m", JSONObject::class.java, java.lang.Boolean.TYPE)
        if (one.returnType != block || Modifier.isStatic(one.modifiers)) return
        parser.getDeclaredMethod("n", JSONArray::class.java, java.lang.Boolean.TYPE).also {
            if (it.returnType != List::class.java || Modifier.isStatic(it.modifiers)) return
        }
    } catch (_: ReflectiveOperationException) { return } catch (_: LinkageError) { return }
    gates.replaceArgs(parse) { _, args -> filteredHomeArgs(args, gates) }
}

// Identifiers are DiscoveryBlock constants, including the original HOMPAGE spelling. Neither
// the server's free-form strings nor any contents of creatives/resources leave this classifier.
private enum class HomeCard(val key: String, val label: String, vararg val types: String) {
    Banner("banner", "首页轮播图", "HOMEPAGE_BANNER", "BANNER"),
    Promotion("promotion", "商业推广卡片", "HOMEPAGE_OCPC_BLOCK"),
    Vip("vip", "会员推荐卡片", "HOMPAGE_BLOCK_VIP_RCMD", "HOMEPAGE_BLOCK_VIP_RCMD"),
    VipSongs("vip_songs", "会员歌曲推荐", "HOMPAGE_VIP_SONG_RCMD", "HOMEPAGE_VIP_SONG_RCMD"),
    Live("live", "直播推荐", "HOMEPAGE_BLOCK_LISTEN_LIVE", "HOMEPAGE_FIXED_LISTEN_LIVE", "HOMEPAGE_SLIDE_LISTEN_LIVE"),
    ArtistLive("artist_live", "音乐人直播卡片", "MUSICIAN_REVISIT"),
    Video("video", "视频歌单", "HOMEPAGE_BLOCK_VIDEO_PLAYLIST"),
    Mlog("mlog", "短视频与 Mlog", "HOMEPAGE_MUSIC_MLOG", "HOMEPAGE_BLOCK_MLOG", "BIG_CARD_MLOG",
        "HOMEPAGE_FIXED_MLOG", "HOMEPAGE_SLIDE_MLOG", "HOMEPAGE_SLIDE_PLAYABLE_MLOG"),
    Podcast("podcast", "播客推荐", "HOMEPAGE_PODCAST24", "SLIDE_MUSICPODCAST_VOICE"),
    Audio("voice", "声音节目推荐", "HOMEPAGE_VOICELIST_RCMD", "DOUBLE_RCMDLIKE_VOICELIST",
        "SLIDE_HOT_VOICE_LIST", "SLIDE_RCMDLIKE_VOICELIST", "SLIDE_VOICE_LIST"),
    Book("book", "听书推荐"),
    Mixed("podcast_books", "播客与听书合并卡片", "SLIDE_PODCAST_VOICE_MORE_TAB", "ESE_NEW_SLIDE_PODCAST_VOICE_MORE_TAB"),
    Theater("theater", "剧场推荐", "HOMEPAGE_BLOCK_THEATER"),
    Opera("comic_opera", "相声曲艺推荐", "HOMEPAGE_BLOCK_COMIC_OPERA"),
    Topic("topic", "热门话题", "HOT_TOPIC"),
    Circle("circle", "社区圈子", "HOMEPAGE_BLOCK_CIRCLE", "HOMEPAGE_SLIDE_CIRCLE", "HOMEPAGE_SLIDE_CIRCLE_SMALL"),
    Club("club", "语音房推荐", "HOMEPAGE_BLOCK_CLUB_HOUSE", "SLIDE_CLUB_HOUSE"),
    Karaoke("karaoke", "K 歌房推荐", "HOMEPAGE_BLOCK_FUN_CLUB", "HOMEPAGE_SLIDE_FUN_CLUB"),
    Fortune("fortune", "运势与占卜", "HOMEPAGE_BLOCK_LOOK_DIVINATION", "HOMEPAGE_MUSIC_EVENT_DIVINATION"),
    Survey("survey", "首页调研问卷", "HOMEPAGE_RESEARCH"),
    Welcome("welcome", "新用户欢迎卡片", "HOMEPAGE_NEW_USER_WELCOME"),
    Import("import_guide", "歌单导入引导", "HOMEPAGE_BLOCK_PLAYLIST_IMPORT_GUIDE", "HOMEPAGE_PLAYLIST_IMPORT_GUIDE"),
    Star("star_guide", "喜欢歌曲引导", "HOMEPAGE_STAR_SONG_GUIDE"),
    AiDj("aidj", "AI DJ 推荐卡片", "HOMEPAGE_BLOCK_AIDJ"),
    Store("shop", "商城推荐"),
    Games("game", "游戏推广"),
}

private val homeTypes = buildMap {
    for (card in HomeCard.entries) for (type in card.types) put(type, card)
}

private val protectedHomeTypes = listOf("PLAYLIST", "SONG", "MUSIC_CALENDAR", "TOPLIST", "DRAGON_BALL",
    "BLOCK_BALL", "PLAYABLE_RESOURCE", "STYLE_RCMD", "ARTIST_NEW", "QUICK_FLASH_FM")
private val homeTypeHints = mapOf("LISTEN_LIVE" to HomeCard.Live, "MLOG" to HomeCard.Mlog,
    "SHORT_VIDEO" to HomeCard.Mlog, "SHORTVIDEO" to HomeCard.Mlog, "LOOK_LIVE" to HomeCard.Live,
    "PODCAST" to HomeCard.Podcast, "VOICELIST" to HomeCard.Audio, "FUN_CLUB" to HomeCard.Karaoke,
    "HOT_TOPIC" to HomeCard.Topic, "DIVINATION" to HomeCard.Fortune, "CLUB_HOUSE" to HomeCard.Club)
private val homeTitleHints = mapOf("直播" to HomeCard.Live, "短视频" to HomeCard.Mlog,
    "有声书" to HomeCard.Book, "听书" to HomeCard.Book, "播客" to HomeCard.Podcast,
    "热门话题" to HomeCard.Topic, "云圈" to HomeCard.Circle, "歌房" to HomeCard.Karaoke,
    "语音房" to HomeCard.Club, "广播剧" to HomeCard.Theater, "今日运势" to HomeCard.Fortune,
    "商城" to HomeCard.Store, "游戏中心" to HomeCard.Games, "会员福利" to HomeCard.Vip,
    "开通会员" to HomeCard.Vip, "调研问卷" to HomeCard.Survey)

private fun JSONObject.blockedHomeCard(gates: SlimGates): Boolean {
    fun hit(card: HomeCard, evidence: String) = gates.blocked("home.${card.key}", "首页推荐", card.label, evidence)
    fun type(key: String) = (opt(key) as? String)?.takeIf { it.length in 1..80 }?.uppercase().orEmpty()
    val style = type("showType")
    if (style.isBlank()) return false // Same prerequisite as the host's single-block parser.
    if (blockedHomeSection(gates)) return true
    val identifiers = listOf(type("blockCode"), type("blockId"), style)
    for (id in identifiers) {
        homeTypes[id]?.let { return hit(it, "模块类型：$id") }
        if (protectedHomeTypes.any { it in id }) return false
    }
    for (id in identifiers) {
        if (!id.startsWith("HOMEPAGE_")) continue
        for ((hint, card) in homeTypeHints) {
            if ("_${hint}_" in "${id}_") return hit(card, "模块类型包含：$hint")
        }
    }
    // Custom RN cards may not publish a stable block code. Match short section headings only;
    // never traverse a resource, listen record, subtitle or personalized recommendation reason.
    val heading = optJSONObject("uiElement")?.optJSONObject("mainTitle")?.opt("title")
    for (text in listOf(opt("blockName"), heading)) {
        if (text !is String || text.length !in 1..32) continue
        if ("歌单" in text || "歌曲" in text || "新歌" in text || "专辑" in text || "排行榜" in text) return false
        if (text.contains("Mlog", ignoreCase = true)) return hit(HomeCard.Mlog, "栏目匹配词：Mlog")
        for ((word, card) in homeTitleHints) {
            if (word in text) return hit(card, "栏目匹配词：$word")
        }
    }
    return false
}

internal fun filteredHomeArgs(args: List<Any?>, gates: SlimGates): List<Any?>? {
    if (args.size != 2 || args[1] !is Boolean) return null
    val source = args[0] as? JSONArray ?: return null
    var kept: JSONArray? = null
    for (i in 0 until source.length()) {
        val block = source.opt(i)
        if ((block as? JSONObject)?.blockedHomeCard(gates) == true) {
            if (kept == null) kept = JSONArray().also { copy ->
                for (j in 0 until i) copy.put(source.opt(j))
            }
        } else kept?.put(block)
    }
    return kept?.let { listOf(it, args[1]) }
}
