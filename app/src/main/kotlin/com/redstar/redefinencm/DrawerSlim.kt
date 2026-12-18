package com.redstar.redefinencm

import java.lang.reflect.Modifier

private const val SIDEBAR = "$HOST_CODE.music.biz.sidebar"
private const val META = "$HOST_CODE.meta"

internal fun installDrawerSlim(loader: ClassLoader, gates: SlimGates) {
    fun bind(block: () -> Unit) {
        try { block() } catch (_: Exception) { } catch (_: LinkageError) { }
    }
    bind { bindDrawer(loader, gates) }
    bind { bindMineShortcuts(loader, gates) }
    bind { bindMineResources(loader, gates) }
}

private fun Class<*>.instance(name: String, result: Class<*>, vararg args: Class<*>) =
    getDeclaredMethod(name, *args).also {
        require(it.returnType == result && !Modifier.isStatic(it.modifiers))
    }

private enum class Shortcut(val key: String, val label: String, vararg val words: String) {
    Vip("vip", "会员卡片"), Shell("shell", "云贝中心", "云贝中心", "我的云贝"),
    Creator("creator", "创作者中心", "创作者中心"), Artist("artist", "音乐人中心", "音乐人中心"),
    Coupon("coupon", "优惠券", "优惠券"), Shop("shop", "商城", "商城"),
    Ticket("ticket", "演出入口", "演出购票", "演出中心"), Share("share", "分享应用", "邀请好友"),
    Theme("theme", "个性装扮", "个性装扮"), Ring("ring", "彩铃", "彩铃"),
    Game("game", "游戏中心", "游戏中心", "我的游戏"), Karaoke("karaoke", "K 歌", "K歌", "歌房"),
    Live("live", "直播", "直播"), Book("book", "听书", "听书", "有声书"),
    Mlog("mlog", "短视频与 Mlog", "短视频", "Mlog"),
    Podcast("podcast", "播客与电台", "播客", "电台"), Follow("follow", "我的关注", "我的关注"),
    Community("community", "社区动态", "我的动态", "云圈"), SignIn("sign_in", "签到", "签到"),
    Applet("applet", "音乐小程序"),
    Devices("devices", "车载、蓝牙与投屏入口"), Timer("timer", "定时关闭"),
}

private val drawerKinds = mapOf(
    "CLOCK_PLAY" to Shortcut.Timer,
    "VIP" to Shortcut.Vip, "CLOUD_SHELL_CENTER" to Shortcut.Shell, "CREATOR_CENTER" to Shortcut.Creator,
    "TICKET" to Shortcut.Ticket, "STORE" to Shortcut.Shop, "COLOR_RING" to Shortcut.Ring,
    "THEME" to Shortcut.Theme, "DISCOUNT_COUPON" to Shortcut.Coupon, "SHARE_APP" to Shortcut.Share,
)

private val protectedLabels = listOf("隐私", "设置", "登录", "账号", "帐号", "安全", "权限", "青少年",
    "钱包", "支付", "交易", "订单", "已购", "票夹", "退款", "客服", "协议", "消息", "歌单", "收藏", "下载", "云盘")

// Use only a known menu type or a fixed matched word. Never report the supplied text, URL,
// subtitle, personalized recommendation, resource identifier, or any playlist metadata.
private fun SlimGates.dropShortcut(drawer: Boolean, known: Shortcut?, code: String, name: () -> String?): Boolean {
    fun hit(target: Shortcut, evidence: String) = if (drawer)
        blocked("drawer.${target.key}", "侧边栏", target.label, evidence)
    else blocked("mine.${target.key}", "我的", target.label, evidence)
    if (known != null) return hit(known, "入口类型：$code")
    val text = name()?.takeIf { it.length in 1..24 }?.filterNot(Char::isWhitespace) ?: return false
    if (text in setOf("蓝牙设备", "蓝牙连接", "车载模式", "车载音乐", "投屏", "音乐投屏", "连接设备")) {
        return hit(Shortcut.Devices, "设备工具入口")
    }
    if (text == "定时关闭") return hit(Shortcut.Timer, "定时关闭入口")
    if (protectedLabels.any { it in text }) return false
    if (text == "视频") return hit(Shortcut.Mlog, "入口名称：视频")
    for (target in Shortcut.entries) for (word in target.words) {
        if (text.contains(word, ignoreCase = true)) return hit(target, "入口匹配词：$word")
    }
    return false
}

// 9.6.43: sidebar.account.m$a.q builds j(200, rows). Only the UI response is filtered;
// MainDrawerDynamicConfig also backs the user's menu preferences and must not be changed.
private fun bindDrawer(loader: ClassLoader, gates: SlimGates) {
    val item = loader.loadClass("$SIDEBAR.account.AccountItem")
    val kind = item.instance("getEnumType", loader.loadClass("$SIDEBAR.ui.MainDrawer\$DrawerItemEnum"))
    val group = item.instance("getGroup", Integer.TYPE)
    val data = item.instance("getData", Any::class.java)
    val dynamic = loader.loadClass("$SIDEBAR.account.MainDrawerDynamicItem")
    val entry = loader.loadClass("$SIDEBAR.account.Entry").instance("getEntry", dynamic)
    val name = dynamic.instance("getName", String::class.java)
    val response = loader.loadClass("$SIDEBAR.account.j")
    response.instance("getCode", Integer.TYPE)
    gates.filterResult(response.instance("getData", List::class.java)) { result ->
        val rows = result as? List<*> ?: return@filterResult result
        if (rows.isEmpty() || !rows.all(item::isInstance)) return@filterResult result
        var header: Any? = null
        val kept = rows.filterNotTo(ArrayList()) { row ->
            val type = (kind.invoke(row) as? Enum<*>)?.name ?: return@filterNotTo false
            // Both the business group (1) and the privacy group (3) use DYNAMIC_ITEM.
            if (type == "GROUP" && group.invoke(row) == 1) header = row
            val target = drawerKinds[type]
            if (target == null && (type != "DYNAMIC_ITEM" || group.invoke(row) != 1)) return@filterNotTo false
            gates.dropShortcut(true, target, type) {
                val value = data.invoke(row)?.takeIf(entry.declaringClass::isInstance)
                value?.let { entry.invoke(it) }?.let { name.invoke(it) as? String }
            }
        }
        if (kept.size == rows.size) return@filterResult result
        if (header != null && kept.none { it !== header && group.invoke(it) == 1 }) kept.removeAll { it === header }
        kept.ifEmpty { rows }
    }
}

// Filter only the presentation model, not MyMusicDragonBallArea.getDragonBalls(): the repository
// mutates the latter during initialization, and uses the complete list for customization.
private fun bindMineShortcuts(loader: ClassLoader, gates: SlimGates) {
    val model = loader.loadClass("ui2.g")
    val list = List::class.java
    val area = loader.loadClass("$META.MyMusicDragonBallArea")
    val ball = loader.loadClass("$META.MyMusicDragonBall")
    val primary = loader.loadClass("$META.PrimaryEntrance")
    val constructor = area.getConstructor(list, list, ball, primary, Integer.TYPE)
    val balls = area.instance("getDragonBalls", list)
    val resources = area.instance("getResourceData", list)
    val add = area.instance("getAddMiniProgram", ball)
    val entrance = area.instance("getPrimaryEntrance", primary)
    val hide = area.instance("getHideAppSize", Integer.TYPE)
    val code = ball.instance("getCode", String::class.java)
    val name = ball.instance("getName", String::class.java)

    fun project(value: Any?): Any? {
        if (!area.isInstance(value)) return value
        val source = balls.invoke(value) as? List<*> ?: return value
        val kept = source.filterNotTo(ArrayList()) { row ->
            if (!ball.isInstance(row)) return@filterNotTo false
            val type = code.invoke(row) as? String ?: return@filterNotTo false
            val target = when (type) {
                "BOUGHT", "SUBSCRIBE_PRAISE" -> return@filterNotTo false
                "PRIVATE_CLOUD", "CLOUDSONG" -> return@filterNotTo gates.off(41)
                "LOCAL_MUSIC", "DOWNLOAD" -> return@filterNotTo gates.off(37)
                "RECENT_PLAY" -> return@filterNotTo gates.off(36)
                "VIP" -> Shortcut.Vip
                "THEME" -> Shortcut.Theme
                "DJ" -> Shortcut.Podcast
                "MLOG", "SHORT_VIDEO" -> Shortcut.Mlog
                "FOLLOW" -> Shortcut.Follow
                "MUSIC_APPLET" -> Shortcut.Applet
                else -> null
            }
            val title = if (target == null) name.invoke(row) as? String else null
            mineShortcutChoice(title)?.let { gates.off(it) } == true ||
                gates.dropShortcut(false, target, type) { title }
        }
        if (kept.size == source.size || kept.isEmpty()) return value
        return constructor.newInstance(kept, resources.invoke(value), add.invoke(value), entrance.invoke(value), hide.invoke(value))
    }

    // M1 hands N1 only header modules, *before* adding playlist rows. s3 is the independent refresh.
    val array = ArrayList::class.java
    model.instance("M1", array, loader.loadClass("cd2.d"))
    gates.replaceArgs(model.instance("N1", array, array)) { _, args ->
        val rows = args.singleOrNull() as? ArrayList<*> ?: return@replaceArgs null
        val index = rows.indexOfFirst(area::isInstance)
        if (index < 0) return@replaceArgs null
        val next = project(rows[index])
        if (next === rows[index]) null else listOf(ArrayList<Any?>(rows).apply { set(index, next) })
    }
    gates.replaceArgs(model.instance("s3", Void.TYPE, area)) { _, args ->
        val original = args.singleOrNull()
        val next = project(original)
        if (next === original) null else listOf(next)
    }
}

private fun bindMineResources(loader: ClassLoader, gates: SlimGates) {
    val model = loader.loadClass("ui2.g")
    val wrapper = loader.loadClass("$META.MyResourceDataList")
    val bean = loader.loadClass("$META.MyMusicResourceBean")
    val type = bean.instance("getResourceType", String::class.java)
    val resources = wrapper.instance("getResourceData", List::class.java)
    val constructor = wrapper.getConstructor(List::class.java)
    model.instance("u2", wrapper)
    // B3 publishes to both V3 and V4. Publish an empty wrapper when necessary so the host
    // clears the previous banner; returning early would leave a stale card visible.
    gates.replaceArgs(model.instance("B3", Void.TYPE, wrapper)) { _, args ->
        val value = args.singleOrNull()?.takeIf(wrapper::isInstance) ?: return@replaceArgs null
        val source = resources.invoke(value) as? List<*> ?: return@replaceArgs null
        val kept = source.filterNotTo(ArrayList()) { row ->
            if (!bean.isInstance(row)) return@filterNotTo false
            val kind = type.invoke(row) as? String ?: return@filterNotTo false
            fun hit(key: String, title: String) = gates.blocked("mine.$key", "我的", title, "资源类型：$kind")
            when (kind) {
                "MINE_BANNER_ADVERTISEMENT" -> hit("banner", "横幅广告")
                "memberBanner" -> hit("vip_banner", "会员推广横幅")
                "lookLive" -> hit("video_live", "视频直播推荐")
                "mlog", "shortVideo" -> hit("mlog", "短视频与 Mlog")
                "listenLive" -> hit("audio_live", "音频直播推荐")
                "partyLive" -> hit("party_live", "派对直播推荐")
                else -> false
            }
        }
        if (kept.size == source.size) null else listOf(constructor.newInstance(kept))
    }
}
