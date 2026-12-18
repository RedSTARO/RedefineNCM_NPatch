# RedefineNCM_NPatch

**0.2.0 · 网易云音乐 Android 播放界面模块**。面向 [网易官网](https://music.163.com/st/download) 2026-12-14 提供的 **9.6.43（9006043）**，通过 NPatch Integrated / libxposed API 102 加载。首页导航和播放条使用网易云原版，只在打开播放 Activity 后切换到 KMP 播放页与歌词。音频、队列、通知、锁屏、蓝牙和账号仍由网易云音乐管理。

[v0.2.0 集成版（旧构建）](https://github.com/RedSTARO/RedefineNCM_NPatch/releases/tag/v0.2.0) · **Android 9+，ARM64**。桌面名称为 **RedefineNCM**，安装 ID 为 `com.redstar.redefinencm.music`。这是非官方重签版本，按独立安装设计，不覆盖原版，也不继承原版的账号或数据。无需另装模块或 NPatch 管理器。**旧发布包启动闪退，尚未重新发布。开发构建在不同 Android 17 ARM64 设备上的启动结果不一致**，见[设备记录](docs/M0.md)与[本机集成](docs/INTEGRATE.md)。

Gradle 构建的是内嵌模块 `com.redstar.redefinencm`，没有桌面启动器、独立播放器或内置曲目。集成工具另行生成上述安装包。

**当前源码直接编译 [RedefineNCM_KMP 播放 UI](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp)**。宿主仍提供浏览页内容和真实标签，不是把 KMP 独立客户端整体嵌入。早期手写界面的测试与本次移植分开记录，详见[真机记录](docs/M0.md#前台界面与会话实测)。

## 使用路径

- **浏览页**：底部导航、播放条、独立的播放和队列按钮均由网易云绘制和处理，点击、长按、无障碍和标签选中状态不经模块。
- **折叠屏与横屏**：主界面跟随系统旋转偏好。窗口宽度达到 600dp（横屏 520dp）时，首页把相邻的快捷推荐卡与三首歌曲推荐排成左右两栏，仍可分别横滑；「我的」把头像放到资料左侧，关注等统计移到右侧或昵称下方，快捷入口和歌单随之上移。两个页面均保持全宽。窄屏、空间不足或无法识别的卡片和资料模板沿用原排版。不更改系统旋转开关，不检测实体铰链位置。
- **正在播放**：点原生播放条的封面或歌曲信息，仍由网易云打开播放 Activity。新版只替换这个 Activity 中的播放内容，不另开播放窗口；「本次使用原播放器」只还原当前页面。
- **播放控制**：竖屏显示网易云当前唱片封面、曲名、艺人、波形进度与播放按钮。点封面或引号进入全屏歌词。宽横屏同屏显示播放控制和歌词。播放、暂停、切歌、进度松手及点行跳转调用宿主播放页业务函数；接口或歌曲无法核实时不发送指令。
- **四个歌曲操作**：歌词控制岛从左到右为 **喜欢、播放队列、评论、播放模式**。竖屏播放页的爱心在曲名旁，其他三项在下方；横屏双栏的模式和爱心在播放控制两侧，队列和评论在右下。爱心跟随网易云的喜欢状态，只有随机播放时随机图标高亮。每次按下模式键只切换一次，下一种模式和提示由网易云决定。
- **歌词**：AMLL 渲染逐字或逐行时间轴，支持合唱、和声、间奏、平滑滚动、译文及罗马音。点有时间轴的行跳转；空白处唤出控制岛，通常 3.6 秒后收起。返回先退出歌词，再退出播放页。无时间基准时展示可滚动的文本，不模拟播放位置。
- **设置**：更新后先启动一次应用，再长按桌面的 **RedefineNCM** 图标 → **模块设置**。使用系统动态快捷方式，桌面需支持显示该项。关闭新版播放页后仍可使用。原生设置列表不再插入模块入口；新版播放页齿轮及横屏更多菜单仍可进入。

## 网易云精简（开发构建）

从 **RedefineNCM 设置 → 网易云精简** 进入。默认构建预置 [01–60 项开关](app/src/main/kotlin/com/redstar/redefinencm/SlimChoices.kt)，按首页、导航与社区、搜索、我的、业务与推广、音乐工具分组，可直接搜索编号。另有随使用出现的细项。开启表示允许加载（默认），关闭表示停用已适配入口。细项、底栏编辑和上级开关同时允许时入口才可用。已创建的页面需重新加载，导航和启动任务需重启应用。精简列表、底栏编辑、播放与歌词设置分别重置。可逆版不要使用 `-PhardSlim=true` 或 `--hard-slim`，已从安装包物理删除的功能无法靠设置恢复。

- 可搜索名称、类型标识、匹配词，也可只看已停用项。“本次命中”表示本进程观察到调用，不代表已展示或请求成功；“历史命中”不保证当前版本仍支持。只在宿主本地保存功能标识、固定文案或预定义短词及选择，不记录用户输入、原始响应、歌曲名或网页 URL。
- [发现页](app/src/main/kotlin/com/redstar/redefinencm/HomeSlim.kt) 在原生卡片解析及任务调度前过滤，优先匹配类型，未知类型只核对有限的栏目标题词。商业推广与网页预热按独立业务入口处理，不拦截公共网络接口。混合响应的下载、已调度的任务、其他进程和早于 Application.onCreate 的调用不受保证。精简不删除 APK 里的类，不阻止用于识别签名的类解析。
- [侧栏和我的](app/src/main/kotlin/com/redstar/redefinencm/DrawerSlim.kt) 过滤展示列表或快捷入口模型，保留原始偏好及歌单；[我的 RN 页面](app/src/main/kotlin/com/redstar/redefinencm/MineChoices.kt) 在原布局上处理，38、39 仅匹配已确认的游客列表，避免误删同名用户歌单。[搜索](app/src/main/kotlin/com/redstar/redefinencm/SearchChoices.kt) 区分搜索框、热搜榜、历史与结果；23 关闭时不显示历史且不新增记录，不清空已有历史。[商业推广](app/src/main/kotlin/com/redstar/redefinencm/PromoSlim.kt) 分开控制冷启动请求、预取、返回前台广告、搜索推广与两种首页广告彩蛋。
- [业务开关](app/src/main/kotlin/com/redstar/redefinencm/BusinessChoices.kt) 针对同包明确的页面跳转，不禁用共享 RN 容器、系统功能或整个 SDK。44 保留登录、验证、支付、隐私等必要网页；52、53 仅停用已识别的美颜与直播会话入口；55 不拦截厂商代发通知；60 不会禁用系统蓝牙。动态下发的其他入口可能不在规则内。
- 官网 9.6.43 的 `NeteaseMusicWebView`、`LollipopFixedWebView` 直接继承系统 `android.webkit.WebView`，没有再打包一个可移除的网页内核。[网页预热](app/src/main/kotlin/com/redstar/redefinencm/SystemWebView.kt) 分别控制播放模式与广告落地页的预热入口，不替换网页业务桥或修改系统 WebView 设置。

### 底栏编辑

长按应用图标 → 模块设置 → 网易云精简 → **底栏编辑**。按宿主实际给出的顺序列出标签，未识别到时请先打开首页。默认黑名单为空，保留原生底栏。黑名单勾选移除项，新标签默认显示；白名单勾选保留项，新标签默认不显示。切换模式时按当前标签转换选择，预览保留项。9.6.43 的原生底栏要求 `main` 和 `mine` 同时存在，两项不可移除。

自动保存，完全退出并重启应用后生效，避免同一进程内导航和页面索引使用不同名单。选择「恢复原生底栏」后重启可撤销。仅改变底栏入口，不删除业务数据，也不禁止从其他入口访问对应功能。

## 与上游的对应关系

| 源码 | 本工程实现 |
|---|---|
| [RedefineNCM_KMP 8c2cc52](https://github.com/RedSTARO/RedefineNCM_KMP/tree/8c2cc52c9f6f945b81a0add0782a288f32aba30d) 的 `App.kt` | 只接入播放路由；没有首页替换组件。 |
| `ui/screen`、`ui/amll`、`ui/component`、`ui/theme`、`ui/icon` | [播放路由](app/src/main/kotlin/com/redstar/redefinencm/ui/PlayerScreen.kt) 直接调用 [NowPlayingScreen](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp/ui/screen/NowPlayingScreen.kt) 和 [NativeAmllScreen](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp/ui/amll/NativeAmllScreen.kt)，使用原版横屏布局、[控制岛](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp/ui/component/AutoHideMiniPlayerController.kt)、取色背景和 Expressive 主题。 |
| [AMLL_Jetpack_Compose e838864](https://github.com/RedSTARO/AMLL_Jetpack_Compose/tree/e838864fffeb29793b3d63b9096efc8d39d26b4a)（与上述 KMP 的 gitlink 一致） | [:amll](amll/UPSTREAM.md) 直接编译移植的 Android 源码和上游测试。保留解析、分组、弹簧、逐字遮罩、手势、键盘和无障碍逻辑。背景复用宿主唱片封面的软件副本，不独立加载视频或网络图片。 |

上游文件保留原包名。[会话适配器](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp/player/PlatformPlayer.kt) 用宿主快照、位图和命令代替 Koin、Coil 和独立音频服务。[四个歌曲操作](app/src/main/kotlin/com/redstar/redefinencm/HostPlayerButtons.kt) 直接调用网易云 `PlayerActivity` 的业务函数，读取当前歌曲页的喜欢状态和播放模式，不查找原按钮、不转发点击、不另建队列。登录、权限和歌曲限制仍由网易云处理。无法核实会话、曲目或方法签名时禁用对应操作，可切回原播放器。未接入百科、动态视频封面、独立音量与跨曲混音。

有上游仓库时可执行 `python3 tools/check_kmp_ui.py ../RedefineNCM_KMP`，按固定提交核对每个文件；追加 `--diff ui/screen/NowPlayingScreen.kt` 可看逐行改动。五个通用布局与进度文件严格按字节校验。正常构建不依赖邻接目录。

## 宿主与数据边界

- [:app](app/src/main/kotlin/com/redstar/redefinencm/NcmModule.kt) 按宿主声明的主进程、网易云类与方法签名识别应用，按实际布局识别播放页、设置页，不再用固定安装包名、版本号或 Activity 名决定 UI 是否运行。未知页面不挂载。历史启动兼容代码及集成工具仍只面向已核实的目标，**不表示其他版本已兼容**。
- [:playback](playback/src/main/kotlin/com/redstar/redefinencm/playback/PlaybackConnection.kt) 只连接归属明确、去重后唯一的宿主 `MediaController`。集成界面仅观察会话、选曲和元数据，不通过它发指令、取图或推算时间。[播放适配](app/src/main/kotlin/com/redstar/redefinencm/HostTransport.kt) 复核当前选曲、业务能力、原生进度条与跳转范围，失败不补发。
- [封面与进度](app/src/main/kotlin/com/redstar/redefinencm/HostPresentation.kt) 核对宿主播放服务、歌曲和唱片封面键，只复制已加载的 Fresco 实图。进度条和 AMLL 共用按歌曲订阅的网易云原生歌词时钟；回调不可用时补读原生播放进度，读不到新位置则降频。暂停时的补读有次数上限，失焦或离开播放界面即释放订阅。封面未就绪使用占位图，时间不可用时不模拟推进。
- **会话未就绪**：从原生播放条进入后，若能严格识别歌曲页，先显示该页的曲名、艺人和时间。没有会话时只读；已连接但还没有媒体信息时，不发播放命令、不联网查词。队列和模式按宿主页面状态独立判断；喜欢、评论还要求网易云页面和状态库确认同一首歌，不按标题猜 ID。可选择原播放器；会话就绪后直接更新原页面。曾提供媒体信息的会话丢失时恢复原生界面。
- [歌词仓库](app/src/main/kotlin/com/redstar/redefinencm/lyrics/LyricsRepository.kt) 优先解析内嵌歌词，再尝试复用原播放器已加载、与当前歌曲一致的时间轴；不会强行唤起原播放器的歌词加载器。只有可信歌曲 ID 才可联网。默认开启网易公开歌词接口和译文，关闭社区 TTML 与罗马音。社区源优先查 GitHub 上的 [AMLL TTML 库](https://github.com/amll-dev/amll-ttml-db)；也开启网易云源时，社区请求未命中、失败或等待超过 1.5 秒即按设置回退，不同时向两边发送。两个联网开关均关闭时，仅使用可用的本地歌词。
- 联网请求不携带宿主 Cookie、凭证或歌名，不跟随重定向，不写磁盘歌词缓存。限制单次响应大小，合并并发请求，内存缓存最近 6 份成功结果；社区 404 短暂缓存 60 秒，其余失败可立即重试。不会按歌词字段中的文件路径读取文件。模块自身不声明 Android 权限；运行时使用宿主已有的网络能力。

## 构建和本机集成

无需同级工程或 Git 子模块。使用 JDK 17、Android SDK Platform 37.0、Build Tools 37.0.0、Python 3.11+。配置 `JAVA_HOME` 和 `ANDROID_HOME`；首次运行须下载 Gradle 和 Robolectric 依赖。Gradle 9.4.1、AGP 9.2.1 由工程指定。

```powershell
./gradlew.bat clean testDebugUnitTest lintDebug :app:assembleDebug :app:assembleRelease
$env:Path = "$env:ANDROID_HOME\build-tools\37.0.0;$env:Path"
python tools/check_module.py app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Linux/macOS 使用 `sh gradlew` 并相应设置 `PATH`。Release 启用 R8 和资源裁剪，默认未签名。测试渲染图由 Robolectric 生成在 `app/build/reports/screenshots/`，使用测试输入。CI 只编译模块和验证测试，不下载或上传网易云客户端。

仅在缺少 Robolectric 原生库的 Linux ARM64 上，可运行 `sh gradlew -I tools/arm-jvm-tests.gradle testDebugUnitTest` 验证非原生绘制用例。该命令排除了 `PlayerScreenTest` 的原生 Compose 绘制测试，不替代默认全量验证。

可选真机回归：在专用测试设备上运行 `sh gradlew :app:connectedDebugAndroidTest`。此任务会安装调试模块和测试 APK，并可能在结束时卸载它们，勿在需要保留同包名安装的设备上直接执行。测试使用不激活的系统媒体会话与内嵌歌词，在私有显示上验证播放页、歌词控制岛、横屏双栏、四键回调和点行跳转，不镜像手机屏幕、不改变旋转设置、不请求音频焦点，不需要安装集成版。集成版另在真实首页运行 `python3 tools/check_dock.py -s <序列号> --native --require-mini` 检查原生导航与播放条。

按[官网原包校验与集成说明](docs/INTEGRATE.md)准备 JDK 21、NPatch build 876 开发版 JAR 和自己的签名密钥。`python tools/pack_entry.py` 生成已验证的 entry-hook 集成包，`python tools/check_startup.py -s <序列号>` 在解锁设备上做冷启动验收。旧的 NPatch 857 `integrate.py` 流程仅保留用于复核历史发布包，不能解决真实宿主启动问题。不会执行设备安装、改动登录或付费流程。

## 许可证

模块源码按 [AGPL-3.0-only](LICENSE) 提供；见[来源与修改说明](THIRD_PARTY_NOTICES.md)。此许可不授予分发网易云音乐、歌曲、封面或歌词的权利。第三方客户端、集成 APK 和密钥均不纳入 Git 源码树。
