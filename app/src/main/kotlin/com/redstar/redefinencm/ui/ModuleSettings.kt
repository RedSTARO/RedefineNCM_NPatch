package com.redstar.redefinencm.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.leejlredstar.redefinencm.kmp.ui.theme.RedefineNCMTheme
import com.redstar.redefinencm.Options
import com.redstar.redefinencm.BottomTabs
import com.redstar.redefinencm.SlimStore
import com.redstar.redefinencm.slimChoices
import com.redstar.redefinencm.parentChoice

@Composable
internal fun ModuleTheme(content: @Composable () -> Unit) {
    RedefineNCMTheme(content = content)
}

private class SettingsLayout(
    val dark: Boolean,
    val card: Color,
    val inset: Dp,
    val row: Dp,
    val label: TextStyle,
    val detail: TextStyle,
)

@Composable
internal fun ModuleSettings(
    options: Options,
    onChange: (Options) -> Unit,
    onBack: () -> Unit,
    openOriginal: (() -> Unit)?,
    slim: SlimStore? = null,
    showSlim: Boolean = false,
    openSlim: () -> Unit = {},
    showTabs: Boolean = false,
    openTabs: () -> Unit = {},
) {
    val dark = isSystemInDarkTheme()
    val page = if (dark) Color(0xff0d0d12) else Color(0xfff5f5f7)
    val card = if (dark) Color(0xff1b1b20) else Color.White
    val text = if (dark) Color(0xffe9e9e9) else Color(0xff333333)
    val label = TextStyle(color = text, fontSize = 15.sp)
    val title = label.copy(
        color = if (dark) Color(0xfff3f3f3) else text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Medium,
    )
    val ui = SettingsLayout(
        dark, card,
        inset = 16.dp, row = 48.dp,
        label = label,
        detail = label.copy(fontSize = label.fontSize * (11f / 15f),
            color = if (dark) Color(0xff767679) else Color(0xff808084)),
    )
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(page).windowInsetsPadding(WindowInsets.safeDrawing)) {
        SettingsHeader(title, onBack, when {
            showTabs -> "底栏编辑"
            showSlim -> "网易云精简"
            else -> "RedefineNCM 设置"
        })
        if (showSlim && slim != null) {
            if (showTabs) ui.TabList(slim.bottomTabs) else ui.SlimList(slim, openTabs)
            return@Column
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)
            .padding(horizontal = ui.inset).padding(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (slim != null) {
                val entries by slim.entries.collectAsState()
                Row(ui.group().clickable(role = Role.Button, onClick = openSlim)
                    .heightIn(min = ui.row).padding(horizontal = ui.inset),
                    verticalAlignment = Alignment.CenterVertically) {
                    BasicText("网易云精简", Modifier.weight(1f), style = label)
                    BasicText("已识别 ${entries.size} · 已停用 ${entries.count { it.blocked }}  ›", style = ui.detail)
                }
            }
            ui.Section("播放页") {
                ui.Option("新版播放页", options.player, "关闭后使用网易云音乐原播放页") {
                    onChange(options.copy(player = it))
                }
                ui.Option("播放动效", options.motion, "同时遵循系统的减少动态效果设置") {
                    onChange(options.copy(motion = it))
                }
            }
            ui.Section("歌词") {
                ui.Option("AMLL 歌词", options.lyrics,
                    if (options.player) "支持逐字高亮、点按跳转与横屏双栏" else "需先开启新版播放页", options.player) {
                    onChange(options.copy(lyrics = it))
                }
                val enabled = options.player && options.lyrics
                ui.Option("网易云歌词", options.netease, "向网易云音乐发送歌曲 ID 获取歌词", enabled) {
                    onChange(options.copy(netease = it))
                }
                ui.Option("优先使用社区 TTML", options.ttml,
                    "本地无歌词时查 GitHub AMLL 歌词库，等待过久或未命中时按设置尝试网易云歌词", enabled) {
                    onChange(options.copy(ttml = it))
                }
                ui.Option("译文", options.translations, enabled = enabled) { onChange(options.copy(translations = it)) }
                ui.Option("罗马音", options.roman, enabled = enabled) { onChange(options.copy(roman = it)) }
            }
            BasicText("优先使用内嵌或原播放器已加载的歌词。联网查词不携带账号或登录凭证。长按桌面应用图标，选择「模块设置」即可进入此页。",
                Modifier.padding(horizontal = ui.inset), style = ui.detail)
            if (openOriginal != null) ui.Action("本次使用原播放器", openOriginal)
            ui.Action("恢复播放与歌词默认设置") { onChange(Options()) }
        }
    }
}

@Composable
private fun SettingsHeader(title: TextStyle, onBack: () -> Unit, name: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart).size(48.dp).clickable(role = Role.Button, onClick = onBack)
            .semantics { contentDescription = "返回" }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(24.dp)) {
                val corner = Offset(7.dp.toPx(), center.y)
                for (y in listOf(5.5.dp, 18.5.dp)) {
                    drawLine(title.color, corner, Offset(14.dp.toPx(), y.toPx()), 1.7.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        BasicText(name, Modifier.padding(horizontal = 48.dp).semantics { heading() },
            style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SettingsLayout.SlimList(store: SlimStore, openTabs: () -> Unit) {
    val observed by store.entries.collectAsState()
    val disabled by store.disabledChoices.collectAsState()
    val entries = remember(observed, disabled) {
        val fixed = if (store.hardSlim) emptyList() else slimChoices.map { it.row(it.number in disabled) }
        fixed + observed.map { it.copy(group = "细项 · ${it.group}") }
    }
    var query by remember { mutableStateOf("") }
    var disabledOnly by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val groups = remember(entries, query, disabledOnly) {
        entries.filter { (!disabledOnly || it.blocked) && it.matches(query) }.groupBy { it.group }
    }
    LaunchedEffect(query, disabledOnly) { list.scrollToItem(0) }
    val caption = detail.copy(fontSize = 13.sp, color = if (dark) Color(0xffb8b8be) else Color(0xff616169))
    val ui = this
    LazyColumn(Modifier.fillMaxWidth().imePadding().padding(horizontal = inset), state = list,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item("tabs") {
            val editor by store.bottomTabs.editor.collectAsState()
            val summary = when {
                editor.pending -> "重启后生效"
                editor.tabs.isEmpty() -> "等待识别"
                editor.rule.allowList -> "白名单 · 保留 ${editor.preview.size} 项"
                else -> "黑名单 · 移除 ${editor.tabs.size - editor.preview.size} 项"
            }
            Row(ui.group().clickable(role = Role.Button, onClick = openTabs).heightIn(min = row)
                .padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                BasicText("底栏编辑", Modifier.weight(1f), style = label)
                BasicText("$summary  ›", style = caption)
            }
        }
        item("intro") {
            if (store.hardSlim) BasicText("本版本固定移除已适配的广告、短视频及直播推荐入口，重置不会恢复这些项目。",
                Modifier.padding(vertical = 6.dp), style = caption)
            BasicText("开启允许加载，关闭拦截对应入口。整页数据仍可能下载。已打开的页面请重新进入；导航和启动任务需重启。细项和底栏编辑可进一步限制已开启的功能。",
                Modifier.padding(vertical = 6.dp), style = caption)
        }
        if (entries.isEmpty()) {
            item("empty") {
                BasicText("暂无匹配项。浏览首页、侧栏或搜索页后再回来。只列出实际命中的功能，不收集搜索词和歌曲内容。",
                    ui.group().padding(inset), style = label)
            }
        } else {
            item("search") {
                Row(ui.group().padding(start = inset), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(query, { query = it.take(80) },
                        Modifier.weight(1f).heightIn(min = row).semantics { contentDescription = "搜索精简项目" },
                        textStyle = label, singleLine = true, cursorBrush = SolidColor(label.color),
                        decorationBox = { input ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) BasicText("搜索名称、匹配词或标识", style = caption)
                                input()
                            }
                        })
                    if (query.isNotEmpty()) Box(Modifier.clickable(role = Role.Button) { query = "" }
                        .size(48.dp), contentAlignment = Alignment.Center) { BasicText("清除", style = caption) }
                }
            }
            item("filter") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("共 ${entries.size} 项 · 已停用 ${entries.count { it.blocked }}", Modifier.weight(1f), style = caption)
                    Box(Modifier.clickable(role = Role.Button) { disabledOnly = !disabledOnly }.heightIn(min = row),
                        contentAlignment = Alignment.Center) {
                        BasicText(if (disabledOnly) "显示全部" else "只看已停用", style = label)
                    }
                }
            }
            if (groups.isEmpty()) item("no-results") { BasicText("没有符合条件的项目", style = caption) }
            groups.forEach { (group, rows) ->
                item("group:$group") {
                    BasicText(group, Modifier.padding(top = 10.dp, bottom = 4.dp).semantics { heading() }, style = caption)
                }
                items(rows, key = { "rule:${it.id}" }) { entry ->
                    Box(ui.group()) {
                        val status = if (entry.seen) "本次命中" else "历史命中"
                        val parent = parentChoice(entry.id)
                        val summary = when {
                            entry.id.startsWith("choice.") -> entry.evidence.ifEmpty { "重新进入页面后生效" }
                            parent in disabled -> "受第 $parent 项限制，开启该项后生效"
                            else -> "$status · ${entry.stage}\n${entry.evidence}\n${entry.id}"
                        }
                        ui.Option(entry.title, !entry.blocked, summary,
                            summaryStyle = caption) { allow -> store.setBlocked(entry.id, !allow) }
                    }
                }
            }
            if (entries.any { it.blocked }) item("reset") {
                if (!confirmReset) ui.Action("恢复精简列表（不含底栏）") { confirmReset = true }
                else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.Action("确认允许所有项目加载") { store.reset(); confirmReset = false; disabledOnly = false }
                    ui.Action("取消") { confirmReset = false }
                }
            }
        }
    }
}

@Composable
private fun SettingsLayout.TabList(store: BottomTabs) {
    val model by store.editor.collectAsState()
    val allow = model.rule.allowList
    val caption = detail.copy(fontSize = 13.sp, color = if (dark) Color(0xffb8b8be) else Color(0xff616169))
    val ui = this
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = inset)
        .padding(top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(ui.group().selectableGroup().padding(4.dp)) {
            for (mode in listOf(false, true)) {
                val selected = mode == allow
                val highlight = if (dark) Color(0xff4a3439) else Color(0xffffe9e9)
                Box(Modifier.weight(1f).clip(RoundedCornerShape(5.dp))
                    .background(if (selected) highlight else Color.Transparent)
                    .selectable(selected, enabled = model.tabs.isNotEmpty(), role = Role.RadioButton) { store.mode(mode) }
                    .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    val name = if (mode) "白名单" else "黑名单"
                    BasicText(if (selected) "✓  $name" else name, style = label.copy(
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal))
                }
            }
        }
        BasicText(if (allow) "勾选要保留的标签。以后新增的标签默认不显示。"
            else "勾选要移除的标签。以后新增的标签默认显示。", style = caption)
        if (model.tabs.isNotEmpty()) {
            ui.Section(if (allow) "选择要保留的标签" else "选择要移除的标签") {
                for (tab in model.tabs) {
                    val checked = if (tab.required) allow else tab.id in model.rule.selected
                    val locked = model.locked(tab)
                    Row(Modifier.fillMaxWidth().toggleable(checked, !locked, Role.Checkbox) { store.select(tab.id, it) }
                        .heightIn(min = row).padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val duplicate = model.tabs.count { it.label == tab.label } > 1
                        BasicText(if (duplicate) "${tab.label} · ${tab.id}" else tab.label, Modifier.weight(1f), style = label)
                        if (locked) BasicText(if (tab.required) "原生必留" else "至少保留一项", style = caption)
                        Canvas(Modifier.size(22.dp)) {
                            val edge = if (locked) caption.color.copy(alpha = .45f) else caption.color
                            val fill = if (dark) Color(0xffc9474e) else Color(0xffbe2935)
                            val r = size.minDimension / 2
                            drawCircle(if (checked) fill else edge)
                            if (!checked) drawCircle(card, r - 1.5.dp.toPx()) else {
                                val mid = Offset(.85f*r, 1.35f*r)
                                drawLine(Color.White, Offset(.5f*r, r), mid, 2.dp.toPx(), StrokeCap.Round)
                                drawLine(Color.White, mid, Offset(1.52f*r, .68f*r), 2.dp.toPx(), StrokeCap.Round)
                            }
                        }
                    }
                }
            }
            ui.Section("底栏预览 · ${model.preview.size} 项") {
                BasicText(model.preview.joinToString("   /   ") { it.label }, Modifier.padding(inset), style = label)
            }
            val status = when {
                model.fallback -> "当前规则没有留下任何标签，暂时显示原底栏。请重新选择。"
                model.pending -> "已保存。完全退出并重启网易云音乐后生效。"
                !model.detected -> "显示上次识别的标签。打开首页后会自动更新。"
                else -> "切换模式会保留当前显示结果。设置自动保存，重启应用后生效。"
            }
            BasicText(status, style = caption)
        } else {
            BasicText("尚未识别原生底栏。请先打开首页，再返回这里。如果仍为空，当前底栏结构可能尚未适配。",
                ui.group().padding(inset), style = label)
        }
        if (allow || model.rule.selected.isNotEmpty()) ui.Action(if (store.hardSlim) "恢复精简版默认底栏" else "恢复原生底栏") { store.reset() }
    }
}

private fun SettingsLayout.group() = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(card)

@Composable
private fun SettingsLayout.Section(title: String, content: @Composable () -> Unit) {
    Column(group()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = inset),
            contentAlignment = Alignment.CenterStart) {
            BasicText(title, Modifier.semantics { heading() },
                style = detail.copy(color = if (dark) Color(0xff8d8d90) else Color(0xff77777a)))
        }
        Spacer(Modifier.fillMaxWidth().height(with(LocalDensity.current) { 1.toDp() })
            .background(if (dark) Color(0xff323237) else Color(0xffededf0)))
        content()
    }
}

@Composable
private fun SettingsLayout.Action(label: String, onClick: () -> Unit) {
    Box(group().clickable(role = Role.Button, onClick = onClick).heightIn(min = row),
        contentAlignment = Alignment.Center) { BasicText(label, style = this@Action.label) }
}

@Composable
private fun SettingsLayout.Option(
    title: String, value: Boolean, summary: String? = null, enabled: Boolean = true,
    summaryStyle: TextStyle = detail, change: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, Role.Switch, onValueChange = change)
        .heightIn(min = if (summary == null) row else row + 22.dp).padding(start = inset, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            // In a two-line row the summary is centred at the single-line row boundary.
            val overlap = if (summary == null) 0.dp else 7.dp
            Box(Modifier.heightIn(min = row - overlap).padding(top = 6.dp + overlap, bottom = 6.dp),
                contentAlignment = Alignment.CenterStart) {
                BasicText(title, style = if (enabled) label else label.copy(color = label.color.copy(alpha = .4f)))
            }
            if (summary != null) {
                BasicText(summary, Modifier.padding(bottom = 15.dp), style = summaryStyle)
            }
        }
        HostSwitch(value, enabled, dark)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext?.activity()
    else -> null
}

// Only the detached switch is reused. Never bind a host settings row or its preference listeners.
@android.annotation.SuppressLint("ResourceType") // IDs in the 9.6.43 host resource table, not module R.
private fun hostControl(activity: Activity): CompoundButton? = runCatching {
    val layout = activity.layoutInflater.inflate(0x7f0c061a, null, false) as LinearLayout
    val control = checkNotNull(layout.findViewById<CompoundButton>(0x7f0932d1))
    check(control.javaClass.name == "com.netease.cloudmusic.theme.ui.CustomThemeSwitch")
    (control.parent as ViewGroup).removeView(control)
    control
}.getOrNull()

private class SwitchIndicator(context: Context, activity: Activity?, dark: Boolean) : FrameLayout(context) {
    val control = (activity?.let(::hostControl) ?: Switch(context)).apply {
        setOnCheckedChangeListener(null)
        setOnClickListener(null)
        setOnLongClickListener(null)
        isClickable = false
        isLongClickable = false
        isFocusable = false
        isSaveEnabled = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        id = View.NO_ID
        visibility = View.VISIBLE
        background = null
        setPadding(0, 0, 0, 0)
        // SwitchCompat is loaded by the host, not by the module. Use only its public drawable API.
        val track = ColorStateList(arrayOf(
            intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_checked), intArrayOf(),
        ), intArrayOf(0x4deb4d44, 0xffeb4d44.toInt(), if (dark) 0xff141416.toInt() else 0xffcecece.toInt()))
        val thumb = ColorStateList.valueOf(if (dark) 0xffe4e4e4.toInt() else 0xffffffff.toInt())
        if (this is Switch) {
            trackTintList = track
            thumbTintList = thumb
        } else {
            runCatching { (javaClass.getMethod("getTrackDrawable").invoke(this) as Drawable).mutate().setTintList(track) }
            runCatching { javaClass.getMethod("setThumbTintList", ColorStateList::class.java).invoke(this, thumb) }
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(control, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    // The entire Compose row is the only touch target and the only accessibility switch.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
}

@Composable
private fun HostSwitch(value: Boolean, enabled: Boolean, dark: Boolean) {
    val host = LocalView.current.context.activity()
    androidx.compose.runtime.key(host, dark) {
        AndroidView(
            factory = { SwitchIndicator(it, host, dark) },
            modifier = Modifier.size(52.dp, 32.dp),
            update = {
                it.control.isEnabled = enabled
                if (it.control.isChecked != value) it.control.isChecked = value
            },
        )
    }
}
