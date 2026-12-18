package com.redstar.redefinencm

/** Stable numbers from the 9.6.43 audit. Never use list position as a persisted key. */
internal data class SlimChoice(val number: Int, val title: String, val note: String = "") {
    val id = "choice.${number.toString().padStart(2, '0')}"
    val group = when (number) {
        in 1..14 -> "首页"
        in 15..19 -> "导航与社区"
        in 20..28 -> "搜索"
        in 29..43 -> "我的"
        in 44..55 -> "业务与推广"
        else -> "音乐工具"
    }
    fun row(blocked: Boolean) = SlimItem(id, group, "${id.takeLast(2)}  $title", note, blocked, false)
}

internal val slimChoices = listOf(
    SlimChoice(1, "心动"), SlimChoice(2, "推荐"), SlimChoice(3, "年报等限时活动标签"),
    SlimChoice(4, "活动背景"), SlimChoice(5, "音乐频道"), SlimChoice(6, "播客频道"),
    SlimChoice(7, "听书频道"), SlimChoice(8, "每日推荐"), SlimChoice(9, "榜单推荐"),
    SlimChoice(10, "相似艺人漫游"), SlimChoice(11, "推荐歌单"), SlimChoice(12, "新村民都爱听"),
    SlimChoice(13, "游客登录提示条", "首页和搜索等页面；我的页面见 35"),
    SlimChoice(14, "新用户登录领会员弹窗", "不影响主动登录"),
    SlimChoice(15, "底栏 · 笔记", "重启后生效"), SlimChoice(16, "短视频与 Mlog"),
    SlimChoice(17, "直播、语音直播和派对"), SlimChoice(18, "社区动态与发布"),
    SlimChoice(19, "底栏 · 搜索", "重启后生效，不影响首页搜索按钮"),
    SlimChoice(20, "搜索活动海报"), SlimChoice(21, "搜索框动态推荐词"),
    SlimChoice(22, "搜索推荐卡片"), SlimChoice(23, "搜索历史", "关闭展示不清空历史"),
    SlimChoice(24, "热搜榜"), SlimChoice(25, "扫一扫"), SlimChoice(26, "听歌识曲"),
    SlimChoice(27, "视频、笔记与直播结果"), SlimChoice(28, "单曲、歌手、专辑与歌单结果"),
    SlimChoice(29, "大头像背景", "关闭后使用紧凑布局"), SlimChoice(30, "会员快捷入口"),
    SlimChoice(31, "装扮快捷入口"), SlimChoice(32, "会员推广横幅"), SlimChoice(33, "播客标签"),
    SlimChoice(34, "笔记标签"), SlimChoice(35, "我的 · 游客登录提示条"),
    SlimChoice(36, "最近播放"), SlimChoice(37, "本地音乐与下载"), SlimChoice(38, "我喜欢的音乐"),
    SlimChoice(39, "听歌排行"), SlimChoice(40, "创建、收藏与导入歌单"), SlimChoice(41, "私人云盘"),
    SlimChoice(42, "上新标识与营销红点"), SlimChoice(43, "账户登录入口", "仅控制入口，不退出账号"),
    SlimChoice(44, "内置网页与预热", "保留验证、登录与支付所需的独立页面"),
    SlimChoice(45, "广告与商业推广", "含开屏、预取、搜索推广和广告彩蛋；重启后完整生效"),
    SlimChoice(46, "激励广告入口", "关闭不授予任何奖励"), SlimChoice(47, "K 歌和歌房"),
    SlimChoice(48, "游戏中心和音乐小程序"), SlimChoice(49, "商城与商品推荐"),
    SlimChoice(50, "个性装扮与皮肤商城"), SlimChoice(51, "视频拍摄、剪辑和发布"),
    SlimChoice(52, "美颜与视频特效"), SlimChoice(53, "直播音视频引擎"),
    SlimChoice(54, "播客与有声书业务"), SlimChoice(55, "营销推送与活动通知"),
    SlimChoice(56, "音乐评论", "关闭后不能打开歌曲评论页"), SlimChoice(57, "MV"), SlimChoice(58, "一起听"),
    SlimChoice(59, "音效、均衡器与音质入口"), SlimChoice(60, "定时关闭、车载、蓝牙与投屏入口"),
)

/** Existing per-placement rules remain independently editable when the parent is allowed. */
internal fun parentChoice(id: String): Int? = when (id) {
    "home.mlog", "home.video", "drawer.mlog", "mine.mlog" -> 16
    "player.live_bubble", "home.live", "home.artist_live", "drawer.live", "mine.live",
    "mine.video_live", "mine.audio_live", "mine.party_live" -> 17
    "drawer.community", "mine.community" -> 18
    "search.bar_keyword", "search.keyword_list" -> 21
    "mine.vip" -> 30
    "mine.theme" -> 31
    "mine.vip_banner" -> 32
    "web.player_mode_preload", "web.pool_preload" -> 44
    "web.ad_preload", "search.start_ad", "player.ad_bubble", "home.banner", "home.promotion", "mine.banner" -> 45
    "drawer.karaoke", "mine.karaoke", "home.karaoke" -> 47
    "home.game", "drawer.game", "mine.game", "drawer.applet", "mine.applet" -> 48
    "drawer.shop", "mine.shop" -> 49
    "drawer.theme" -> 50
    "drawer.podcast", "drawer.book", "mine.podcast", "mine.book", "home.podcast" -> 54
    "player.comment_guide" -> 56
    "drawer.devices", "drawer.timer", "mine.devices", "mine.timer" -> 60
    else -> if (id.startsWith("promo.")) 45 else null
}
