# RedefineNCM_NPatch · 网易云音乐界面设计与开发计划

**独立 Android 模块 · 设计稿 v0.1 · 2026-12-14**  
目标：在保留网易云音乐原有音频播放、队列和系统媒体控制的前提下，提供悬浮导航、迷你播放条、Material 3 Expressive 正在播放页和原生 AMLL 歌词页。本文是实现与验收依据，不代表已完成真机适配。

## 1. 用户会看到什么

在浏览页，导航和播放是两个独立入口。点迷你播放条的封面或空白打开 Now Playing，点播放键只切换播放状态。竖屏先看封面与控制，点引号按钮看逐字歌词；宽横屏直接左右并排。返回时按原路径逐层收起，保留当前歌、当前标签和列表位置。

```text
浏览页（悬浮导航 + MiniPlayer）
  └─ 点播放条 ─→ Now Playing ── 引号 ─→ 全屏歌词
       ↑              │  ↑                │
       └──── 返回 ────┘  └───── 返回 ─────┘
```

首次交付只改这条路径。不重做登录、搜索、推荐、下载或音频服务；通知、锁屏、耳机控制仍由宿主负责。没有可用的播放连接时保留原生播放器入口。

## 2. 以 RedefineNCM_KMP 的实际实现为基准

已核对 [RedefineNCM_KMP](https://github.com/RedSTARO/RedefineNCM_KMP) 的 README、构建设置及下列 Kotlin 源文件。**Now Playing 不是 AMLL 渲染器本身**：前者承载播放与页面导航，后者只负责歌词。下表是上游事实与本模块取舍，不是网易云客户端的内部结构。

| 上游代码 | 已核对的设计 | 本模块取舍 |
|---|---|---|
| [App.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/App.kt) | `HorizontalFloatingToolbar`、`ExpressiveNavToggle`；另有紧凑 Dock 和侧栏。`NowPlaying`、`FullLyric` 是不同目的地 | 复用布局规则，不复制 KMP 的业务标签或全局导航栈 |
| [MiniNowPlayingBar.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/component/MiniNowPlayingBar.kt) | 116 × 60 dp 胶囊、48 dp 圆封面、48 dp 播放键、70 × 2 dp 进度线 | 以实测空间为准，不强塞长歌名；无媒体不显示 |
| [NowPlayingScreen.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/screen/NowPlayingScreen.kt) | 封面取色、波形进度、播放控制、歌词入口；宽屏调用 `LandscapeNowPlayingLyrics` | 提取无业务依赖的展示层；不另起音频引擎 |
| [NativeAmllScreen.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/amll/NativeAmllScreen.kt) | `rememberPlaybackLyrics`、`PlaybackAmllViewport`、无时间轴文本及状态层 | 两个歌词视口共用一份歌词文档、播放时钟和请求 |
| [AutoHideMiniPlayerController.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/component/AutoHideMiniPlayerController.kt) | 全屏歌词控制岛默认 3,600 ms 自动收起 | 点歌词行只跳转，点空白才唤出控制岛；无障碍聚焦期间不自动收起 |
| [AmllArtworkBackdrop.kt](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/shared/src/commonMain/kotlin/com/leejlredstar/redefinencm/kmp/ui/amll/AmllArtworkBackdrop.kt) | 封面调色和柔边色块背景 | 首版先实现静态取色；漂移、动态封面延后，禁止重复解码 |

**依赖纠正。** 上游 [.gitmodules](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/.gitmodules) 和 [settings.gradle.kts](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/settings.gradle.kts) 指向 [AMLL_Jetpack_Compose](https://github.com/RedSTARO/AMLL_Jetpack_Compose)，通过 `includeBuild` 替换 `com.leejlredstar.amll:amll-compose`。这是复合构建坐标，不假设 Maven Central 已发布；不将未核实的 `AMLL_KMP` 当作该库别名。

**不能直接把 `:shared` 塞进模块。** 上游两个页面默认通过 `koinInject()` 取得 `NowPlayingViewModel` 和 `PlatformPlayer`，还依赖主题、资源与平台实现。先将页面拆成显式传参的内容组件，用模拟数据独立运行；仅在本工程引入歌词引擎和必要资源。不启动上游全局 Koin、数据库、账号协议、下载器或播放上报。

## 3. 浏览页与播放页交互规格

| 条件 | 导航与播放入口 | 内容与退出行为 |
|---|---|---|
| 常规竖屏 | 圆角悬浮工具栏，选中项用实色形状和文字共同表达；迷你播放条独立靠末端 | 以实际占用区域给列表末项、提示条留空间；不重复补系统边距 |
| 短屏、分屏或大字体放不下 | 单个紧凑 Dock，保留一个直达播放页的入口 | 不再叠第二个播放条；必要时恢复原导航 |
| 宽且高的浏览窗口 | 宿主已有侧栏时沿用，避免底栏和侧栏并存 | 旋转、折叠或拖动分屏后保留标签及滚动位置 |
| 键盘、弹层、详情等非主导航场景 | 让出输入区，服从宿主是否显示导航的决定 | 不拦截弹层返回；关闭输入法后按最新状态恢复 |
| 竖屏 Now Playing | 封面、标题/艺人、波形进度、上一首/播放/下一首、歌词入口 | 不显示浏览底栏或迷你条；收起回原页面，不暂停 |
| 宽横屏 Now Playing | 左侧常驻播放控件，右侧内嵌歌词，背景铺满 | 避开挖孔与铰链；空间不足回退单列。不重新请求歌词 |
| 全屏歌词 | 逐字高亮、控制岛、关闭按钮 | 返回先回 Now Playing；连续点击入口不叠多层页面 |

首版优先对齐 Material 3 Expressive 的形状、选中态和动效。玻璃折射不是上游必要行为；没有稳定背景采样时使用不透明主题色。减少动态效果时停掉背景漂移和大幅转场，保留歌词定位。

## 4. 模块边界与播放契约

本仓库有自己的 Gradle Wrapper、模块 ID、签名、版本、配置和 CI；单独克隆可构建，不引用任何同级工程。建议先用以下逻辑分层，不必为每个包创建 Gradle 子项目。以下名称是拟定接口。

```text
:app        Android 模块入口、版本能力检查、生命周期、独立设置
:playback   播放快照、控制请求、歌词来源、时钟；不暴露 AndroidX UI 对象
:ui         悬浮导航 / MiniPlayer / NowPlaying / Lyrics / 主题
:demo       模拟播放源、歌词样本、横竖屏预览、性能基准；不随模块打包
AMLL_Jetpack_Compose/    固定提交的独立子模块，仅接入歌词库
```

| 契约 | 最低输入或动作 | 不可用时 |
|---|---|---|
| `NavigationState` | 稳定标签 ID、顺序、选中项、角标、可见性、原导航动作 | 映射不全则保留原栏，不能按文字或固定下标猜测 |
| `TrackSnapshot` | 媒体标识、播放实例序号、歌名、艺人、封面、时长、支持的命令 | 媒体标识不是可信网易云数字 ID 时禁用外部精确查词 |
| `ClockAnchor` | 位置、单调时钟时间戳、速度、播放/暂停/缓冲状态 | 时长未知则不显示百分比，不允许拖动 |
| `PlaybackActions` | 播放、暂停、上一首、下一首、跳转；队列入口可选 | 只显示能执行的命令，处理结果以实际回传为准 |
| `LyricsState` | 加载、带时间轴、纯文本、无歌词、失败可重试 | 歌词失败不阻断切歌或播放；不显示上一首歌词 |

### 先验证，再替换

1. 在获授权的目标版本上核实可用媒体会话是否提供标题、位置、状态、可用命令及稳定曲目 ID。媒体会话不保证提供网易云歌曲 ID、逐字歌词或完整队列。第一轮只验证读状态和控制回传。
2. 用 `(mediaId, occurrence)` 标记一次选曲。A → B → A 时，第一次 A 的慢请求不得覆盖第二次 A；封面、歌词、背景均遵循该规则。暂停恢复和拖动不生成新的选曲实例。
3. 仅在播放且页面可见时，按 `锚点位置 + 单调时间差 × 倍速` 推算歌词时间。暂停和缓冲冻结；跳转、恢复前台、变速后重新校准。进度帧只驱动歌词和进度条，不让整个页面逐帧重组。
4. 首版优先使用可合法获取的现有歌词或本地样本。可选 AMLL TTML 只按可信歌曲 ID 查询，单独无凭证客户端，不发送账号信息。无精确 ID 不模糊匹配；失败回退到可用歌词或空态。
5. 一次只持有一个可见播放层。页面离开即停止帧回调，销毁时释放 Composition、监听和图片任务。仅在 UI 就绪且可返回时隐藏旧控件；失败恢复原入口，不影响声音。

## 5. 构建、配置与发布

- 目标运行时为 NPatch + 标准 libxposed API 102。先用 Manager 模式迭代，再用 Integrated 模式验证无管理器运行。框架版本、宿主版本与 ABI 均需记录，不能从框架支持范围推断宿主已兼容。
- 把导航、迷你条、Now Playing、AMLL 和背景动效做成可独立关闭的选项。集成模式下提供模块内设置入口及恢复默认功能，不依赖另装设置 APK；远程配置不假定跨宿主共享。
- 先验证 Compose、Lifecycle、SavedState、字体与资源加载。上游 [版本目录](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/gradle/libs.versions.toml) 的 Kotlin 2.4.0、Compose Multiplatform 1.11.1 是参考，不是本模块已验证的锁定版本。
- CI 固定引擎提交，执行 `:amll-compose:jvmTest`（引擎目录内）、本模块状态机测试和 Demo 截图测试。模块发布物拟为 `RedefineNCM_NPatch-<version>.apk`，附源码版本、引擎提交、校验值和兼容表。
- 上游应用和歌词引擎声明 AGPL-3.0-only。复用代码时保留许可证与出处，发布前核对完整对应源码、修改说明和分发义务。仅发布有权分发的模块，不打包第三方客户端。重签名测试包未必能覆盖原安装，先备份测试数据。

## 6. 里程碑和验收

| 阶段 | 交付物 | 通过条件 |
|---|---|---|
| M0 可行性 | 一份实际版本记录、最小 UI 与播放能力报告 | 记录宿主版本/渠道、系统、ABI、NPatch、媒体字段及指令实测；不满足条件的功能明确降级 |
| M1 浏览 | 悬浮导航与 MiniPlayer | 切标签、回首页、重选、键盘、分屏、无歌曲均正常；按钮一次点击只执行一个动作 |
| M2 播放 | 竖屏 Now Playing 与回退 | 拖动、切歌、暂停、蓝牙及锁屏恢复后状态一致；无第二路音频；返回保留列表位置 |
| M3 歌词 | 全屏歌词、横屏双栏、取色背景 | 用合成时间轴验证逐字定位；A→B→A、断网、纯文本、无歌词、变速和旋转不串曲、不重复请求 |
| M4 独立运行 | 集成模式回归报告 | 无管理器冷启动、进程重建后设置保持；连续进出 30 次无重复监听；后台不持续渲染，关闭模块 UI 后恢复原界面 |

**首个阻塞项：** 选定一版网易云 Android 客户端并验证播放信息与控制能力。未取得真实样本前，不写死宿主类名、资源 ID、标签数或最低兼容版本。

参考：[AMLL 宿主映射](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/docs/AMLL_NATIVE_TRANSLATION.md) · [自适应测试](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/docs/ANDROID_ADAPTIVE_QA.md) · [第三方声明](https://github.com/RedSTARO/RedefineNCM_KMP/blob/HEAD/THIRD_PARTY_NOTICES.md) · [NPatch 集成与本地模式](https://npatch.nkbe.top/guide/modes.html) · [NPatch 构建说明](https://npatch.nkbe.top/guide/usage.html) · [libxposed API](https://github.com/libxposed/api)
