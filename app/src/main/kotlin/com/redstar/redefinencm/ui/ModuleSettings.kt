package com.redstar.redefinencm.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.Options

private val Night = darkColorScheme(
    primary = Color(0xFFF8E8D0), onPrimary = Color(0xFF352817),
    primaryContainer = Color(0xFF584333), onPrimaryContainer = Color(0xFFFFEAD3),
    secondaryContainer = Color(0xFF50433C), onSecondaryContainer = Color(0xFFF2E3DA),
    background = Color(0xFF121213), surface = Color(0xFF121213),
    surfaceContainer = Color(0xFF212021), surfaceContainerHigh = Color(0xFF2C2A2A),
    onSurface = Color(0xFFFFF9F2), onSurfaceVariant = Color(0xFFD4CBC2),
)
private val Day = lightColorScheme(
    primary = Color(0xFF79452D), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8), onPrimaryContainer = Color(0xFF321809),
    secondaryContainer = Color(0xFFF1DFD5), onSecondaryContainer = Color(0xFF463429),
    background = Color(0xFFFFF9F6), surface = Color(0xFFFFF9F6),
    surfaceContainer = Color(0xFFF5EDE8), surfaceContainerHigh = Color(0xFFFFEFEB),
    onSurface = Color(0xFF221E1C), onSurfaceVariant = Color(0xFF554C46),
)

@Composable
internal fun ModuleTheme(content: @Composable () -> Unit) {
    MaterialTheme(if (isSystemInDarkTheme()) Night else Day, content = content)
}

@Composable
internal fun SettingsEntry(onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
        text = { Text("RedefineNCM 设置") },
    )
}

@Composable
internal fun ModuleSettings(
    options: Options,
    onChange: (Options) -> Unit,
    onBack: () -> Unit,
    openOriginal: (() -> Unit)?,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                Text("RedefineNCM", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { onChange(Options()) }) { Text("恢复默认") }
            }
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                if (openOriginal != null) {
                    FilledTonalButton(onClick = openOriginal, modifier = Modifier.fillMaxWidth()) {
                        Text("本次使用原播放器")
                    }
                }
                Section("浏览与播放") {
                    Option("悬浮导航", options.navigation, "保留原有标签、角标和点击行为") {
                        onChange(options.copy(navigation = it))
                    }
                    Option("迷你播放器", options.mini, "长按封面可打开设置") { onChange(options.copy(mini = it)) }
                    Option("新版播放页", options.player, "关闭后继续使用网易云音乐原播放页") {
                        onChange(options.copy(player = it))
                    }
                    Option("播放动效", options.motion, "同时遵循系统的减少动态效果设置") {
                        onChange(options.copy(motion = it))
                    }
                }
                Section("歌词") {
                    Option("AMLL 歌词", options.lyrics, "支持逐字高亮、点按跳转与横屏双栏", options.player) {
                        onChange(options.copy(lyrics = it))
                    }
                    val enabled = options.lyrics && options.player
                    Option("网易云歌词", options.netease, "按歌曲 ID 匿名获取逐字或逐行歌词", enabled) {
                        onChange(options.copy(netease = it))
                    }
                    Option("优先使用社区 TTML", options.ttml, "开启后向 GitHub 上的 AMLL 歌词库发送歌曲 ID；未命中再尝试网易云", enabled) {
                        onChange(options.copy(ttml = it))
                    }
                    Option("译文", options.translations, enabled = enabled) { onChange(options.copy(translations = it)) }
                    Option("罗马音", options.roman, enabled = enabled) { onChange(options.copy(roman = it)) }
                }
                Text("优先读取播放会话的内嵌歌词。联网查词不携带账号或登录凭证。即使关闭所有界面，也可以在网易云设置页重新打开此面板。",
                    modifier = Modifier.padding(16.dp, 18.dp, 16.dp, 32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(content = content)
    }
}

@Composable
private fun Option(title: String, value: Boolean, summary: String? = null, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
        .toggleable(value, enabled, Role.Switch, onValueChange = change).padding(18.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .5f))
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, null, enabled = enabled)
    }
}
