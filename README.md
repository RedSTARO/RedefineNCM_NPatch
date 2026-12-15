# RedefineNCM_NPatch

**0.2.0 · 网易云音乐 Android 播放界面模块**。面向 [网易官网](https://music.163.com/st/download) 2026-12-14 提供的 **9.6.43（9006043）**，通过 NPatch Integrated / libxposed API 102 加载。导航、迷你播放器、播放页和歌词在宿主前台窗口内显示。音频、队列、通知、锁屏、蓝牙和账号仍由网易云音乐管理。

[v0.2.0 集成版（旧构建）](https://github.com/RedSTARO/RedefineNCM_NPatch/releases/tag/v0.2.0) · **Android 9+，ARM64**。桌面名称为 **RedefineNCM**，安装 ID 为 `com.redstar.redefinencm.music`。这是非官方重签版本，按独立安装设计，不覆盖原版，也不继承原版的账号或数据。无需另装模块或 NPatch 管理器。**已发布包使用旧 NPatch 857 流程，启动闪退；当前源码使用 NPatch build 876 entry-hook 流程，已在 Android 17 ARM64 真机通过冷启动并显示首启界面，但正式发布包尚未重建**，见[设备记录](docs/M0.md)与[本机集成](docs/INTEGRATE.md)。

Gradle 构建的是内嵌模块 `com.redstar.redefinencm`，没有桌面启动器、独立播放器或内置曲目。集成工具另行生成上述安装包。

## 使用路径

- **浏览页**：在主页识别原有导航和播放条的实际位置，读取标签、选中项、图标和角标。点击标签调用原有动作，保留宿主页面栈。点击迷你播放器封面或空白打开播放页；播放键只发送一次播放或暂停请求。窄屏优先保留触控区域，可水平滚动浏览导航项。
- **正在播放**：竖屏显示会话封面、曲名、艺人、专辑、波形进度与可用的播放按钮。点封面或引号进入全屏歌词。宽横屏同屏显示播放控制和歌词。拖动进度在松手时提交，结果以会话回传为准。
- **歌词**：AMLL 渲染逐字或逐行时间轴，支持合唱、和声、间奏、平滑滚动、译文及罗马音。点有时间轴的行跳转；空白处唤出控制岛，通常 3.6 秒后收起。返回先退出歌词，再退出播放页。无时间基准时展示可滚动的文本，不模拟播放位置。
- **设置**：长按模块导航或迷你封面、点播放页齿轮，或从网易云设置页右下角打开。导航、迷你播放器、新版播放页、动效、AMLL、网易查词、优先社区 TTML、译文、罗马音可分别设置。支持「恢复默认」和在存在原入口时「本次使用原播放器」。即使关闭全部替换项，原设置页仍保留入口。

## 与上游的对应关系

| 源码 | 本工程实现 |
|---|---|
| [RedefineNCM_KMP 8c2cc52](https://github.com/RedSTARO/RedefineNCM_KMP/tree/8c2cc52c9f6f945b81a0add0782a288f32aba30d) 的 `App.kt`、`MiniNowPlayingBar.kt` | [BrowseDock](app/src/main/kotlin/com/redstar/redefinencm/ui/BrowseDock.kt) 与 [HostBars](app/src/main/kotlin/com/redstar/redefinencm/HostBars.kt) 适配主页现有的导航区和播放条，不复制上游的业务标签。 |
| `NowPlayingScreen.kt`、`NativeAmllScreen.kt`、`AutoHideMiniPlayerController.kt`、`AmllArtworkBackdrop.kt` | [播放页](app/src/main/kotlin/com/redstar/redefinencm/ui/PlayerScreen.kt)、[歌词视口](app/src/main/kotlin/com/redstar/redefinencm/ui/LyricsPane.kt)和[控制岛](app/src/main/kotlin/com/redstar/redefinencm/ui/LyricsController.kt)以会话快照为输入，不引入上游的全局依赖注入、数据库或第二个音频引擎。 |
| [AMLL_Jetpack_Compose e838864](https://github.com/RedSTARO/AMLL_Jetpack_Compose/tree/e838864fffeb29793b3d63b9096efc8d39d26b4a)（与上述 KMP 的 gitlink 一致） | [:amll](amll/UPSTREAM.md) 直接编译移植的 Android 源码和上游测试。保留解析、分组、弹簧、逐字遮罩、手势、键盘和无障碍逻辑。背景使用会话封面的软件位图，不再独立加载视频或网络图片。 |

## 宿主与数据边界

- [:app](app/src/main/kotlin/com/redstar/redefinencm/NcmModule.kt) 只在 `com.redstar.redefinencm.music` 的主进程和上述版本启用。宿主类仍归属 `com.netease.cloudmusic`，不能混用两种标识。限定主页、两个播放 Activity 及设置页。布局识别不完整时不替换相应控件；输入法、抽屉或覆盖层出现时让出底栏。前台结束即撤销监听、移除界面并恢复原控件。
- [:playback](playback/src/main/kotlin/com/redstar/redefinencm/playback/PlaybackConnection.kt) 只连接归属明确、去重后唯一的宿主 `MediaController`。没有可用会话时保留原生播放入口。控制前复核会话、选曲、命令能力及跳转范围。用单调时钟和播放倍速校准进度，暂停或缓冲时不继续推算。
- [歌词仓库](app/src/main/kotlin/com/redstar/redefinencm/lyrics/LyricsRepository.kt) 优先解析内嵌歌词。只有可信歌曲 ID 才可联网。默认开启网易公开歌词接口和译文，关闭社区 TTML 与罗马音。开启社区源后，先向 GitHub 上的 [AMLL TTML 库](https://github.com/amll-dev/amll-ttml-db) 发送该 ID，再按设置回退。两个联网开关都关掉可只用会话内容。
- 联网请求不携带宿主 Cookie、凭证或歌名，不跟随重定向，不写磁盘歌词缓存。限制单次响应大小，合并并发请求，仅缓存最近 6 份成功结果。不会按歌词字段中的文件路径读取文件。模块自身不声明 Android 权限；运行时使用宿主已有的网络能力。

## 构建和本机集成

无需同级工程或 Git 子模块。使用 JDK 17、Android SDK Platform 37.0、Build Tools 37.0.0、Python 3.11+。配置 `JAVA_HOME` 和 `ANDROID_HOME`；首次运行须下载 Gradle 和 Robolectric 依赖。Gradle 9.4.1、AGP 9.2.1 由工程指定。

```powershell
./gradlew.bat clean testDebugUnitTest lintDebug :app:assembleDebug :app:assembleRelease
$env:Path = "$env:ANDROID_HOME\build-tools\37.0.0;$env:Path"
python tools/check_module.py app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Linux/macOS 使用 `sh gradlew` 并相应设置 `PATH`。Release 启用 R8 和资源裁剪，默认未签名。测试渲染图由 Robolectric 生成在 `app/build/reports/screenshots/`，使用测试输入。CI 只编译模块和验证测试，不下载或上传网易云客户端。

按[官网原包校验与集成说明](docs/INTEGRATE.md)准备 JDK 21、NPatch build 876 开发版 JAR 和自己的签名密钥。`python tools/pack_entry.py` 生成已验证的 entry-hook 集成包，`python tools/check_startup.py -s <序列号>` 在解锁设备上做冷启动验收。旧的 NPatch 857 `integrate.py` 流程仅保留用于复核历史发布包，不能解决真实宿主启动问题。不会执行设备安装、改动登录或付费流程。

## 许可证

模块源码按 [AGPL-3.0-only](LICENSE) 提供；见[来源与修改说明](THIRD_PARTY_NOTICES.md)。此许可不授予分发网易云音乐、歌曲、封面或歌词的权利。第三方客户端、集成 APK 和密钥均不纳入 Git 源码树。
