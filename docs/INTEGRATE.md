# 网易云音乐 9.6.43 · 本机集成与复核

只嵌入 `:app`（`com.redstar.redefinencm`），打包脚本不安装到设备。下载件、临时文件及结果放在被 Git 忽略的 `.local/integration/`。输出为 **RedefineNCM**，默认独立安装 ID 为 `com.redstar.redefinencm.music`。集成包使用独立签名，并非网易官方发行。第三方内容的分发需另行授权。

> **流程状态**：2026-12-15 已在 Android 17 ARM64 真机（23116PN5BC）通过冷启动验收的路径是 **NPatch build 876 entry-hook + `--hidelibs --sigbypasslv 4` + `NcmModule` 内置 NIS 兼容钩子**，见下节。本文其余部分从“选择宿主”开始的 `integrate.py`、`pack`、`verify` 和 0.2.0 发布复核属于旧的 NPatch 857 / level 0 流程；该流程仍会被网易易盾在真实宿主上拦截，仅用于审计历史产物，不能作为可启动构建。

## 已验证启动的流程（NPatch build 876 entry-hook）

准备 JDK 21、Android Build Tools 37.0.0 和 NPatch build 876 开发版 JAR。该 JAR 是 7723mod/NPatch commit `624973e` 的构建产物（本次取自 GitHub Actions run `48352968430`；它目前不是公开 Release 资产，需要本地保存 JAR），SHA-256 为 `3131020aa5c78485bf6a6671d2d20d938a82a67b77830583b5a1c0277a46df32`，放到 `.local/integration/jar-v1.1.0-876-release.jar`。若以后公开版本包含相同的 Seccomp 执行路径，需要同步更新脚本中的摘要。

模块和最终 APK 使用同一把签名密钥。先在可信终端设置 `RNCM_STORE_PASS`，不要写入命令或仓库。模块须为 release 构建且非 debuggable；`pack_entry.py` 会核对宿主、NPatch JAR、模块检查和嵌入内容，并要求最终 APK 与模块的签名证书一致。

```text
python tools/pack_entry.py --npatch-jar .local/integration/jar-v1.1.0-876-release.jar --host .local/integration/official.apk --module .local/integration/RedefineNCM-0.2.0-module-release.apk --output .local/integration/RedefineNCM-0.2.0-NCM-9.6.43-arm64-entryhook.apk --keystore .local/signing/release.p12 --alias redefinencm
python tools/check_startup.py -s <ADB序列号>
```

如需用原安装 ID `com.netease.cloudmusic` 测试，给同一打包命令加 `--original-package` 并选择不同的输出文件名。该模式保留宿主原有的 Provider authorities、自定义权限和任务归属；内嵌模块的 ID 不变。冷启动检查也加 `--original-package`，脚本会先区分集成包与未修改的官方版。原包名构建与官方版签名不同，不能覆盖安装或同时安装；若设备上已有官方版，正常卸载会清除其本地数据，请先备份并确认，或继续使用默认共存包。

`pack_entry.py` 重建外层 APK 时保留原版 `androidx.core.app.CoreComponentFactory` 名称，并由 NPatch 的 `classes2.dex` 提供同名 shim；外层只含 NPatch 自己的 `classes.dex` 和 `classes2.dex`，宿主 DEX 从内嵌的已签名 `origin.apk` 加载，因此不再需要 `--injectdex` 和引导辅助类重定位。NPatch 使用 `--sigbypasslv 4 --hidelibs`：Seccomp 会处理原生 raw syscall，使 `libpoison` 读取到原版 APK 的签名块；级别 2/3 分别存在 `getPackageInfo` 钩子缺失或改写 `libnesec` 代码触发额外检测的问题，不能作为这条路径的替代。

`NcmModule` 额外安装以下 9.6.43 兼容钩子。运行时不使用 root，不读取或改写 `/proc/self/mem`，也不加载 `libnesec.so`：

- 在 `Instrumentation.newApplication` 入口取得宿主 ClassLoader。
- 拦截 `com.netease.nis.wrapper.MyJni` 和 `MyApplication` 的 native 方法，跳过 `com.netease.nis.wrapper.o.a(Context, String)` 的原生库加载和 NIS 可选的 bugrpt/plugin 初始化。
- 在 `MyJni.load` 的拦截中于 Java 层创建真实的 `com.netease.cloudmusic.CloudMusicApplication`，写回 `MyApplication.newApp`；在 `MyJni.ra` 的拦截中调用该应用继承链上的 `attachBaseContext`，让 Tinker 正常创建并附加 `MusicApp`。
- 拦截 `com.netease.nis.wrapper.NEDialog` 的 `exitApp`、`showRiskMessage`、`showProbation`、`showDialog` 和 `showToast`，避免网易易盾 Java 层在检测失败后自行关闭应用。

真机验收应看到 `RedefineNCM` 的 `NIS compatibility hooks installed; native disabled`、`Prepared host application: com.netease.cloudmusic.CloudMusicApplication`、`Attached inner application: TinkerApplication`，以及随后 `module=0.2.0 host=9.6.43/9006043 target=33 sdk=37 process64=true framework=NPatch/v1.0.7`。2026-12-15 已在 2608BPX34C 上通过 `python tools/check_startup.py -s <序列号>`；本次测试构建使用调试密钥签名，只用于设备验收。正式 0.2.0 发布包仍使用旧的 857 流程且未重新发布。

## 选择宿主

2026-12-14 核对的包名为 `com.netease.cloudmusic`，版本 **9.6.43 (9006043)**。脚本固定这一版，不随下载地址滚动升级。

| `--source` | 下载依据及输入名 | 已核对的范围 |
| --- | --- | --- |
| `official`（默认） | [网易下载中心](https://music.163.com/st/download) → [Android 最新版](https://music.163.com/api/android/download/latest2) → HTTP 302 [官网 3264 包](https://d1.music.126.net/dmusic/NeteaseCloudMusic_Music_official_9.6.43.261210174633_3264.apk) → `official.apk` | CDN 连接重置时，使用[网易 NOS 公开对象存储的同路径文件](https://nos.netease.com/dmusic/NeteaseCloudMusic_Music_official_9.6.43.261210174633_3264.apk)，207,972,437 字节。|
| `store`（显式选择） | [360 手机助手 · 杭州乐读科技有限公司](https://m.app.so.com/detail/index?id=223472) → 商店下发的 `s.shouji.qihucdn.com` 地址 → `netease.apk` | 2026-12-11 10:58:10 更新；[小米](https://m.app.mi.com/details?id=com.netease.cloudmusic) 与 [PP 助手](https://m.pp.cn/detail.html?appid=293217) 同日报同版。实测 207,972,432 字节，v1/v2 有效，minSdk 23、targetSdk 33，`arm64-v8a` 和 `armeabi-v7a`。|

官网原包实测 v1/v2 签名有效，唯一签发证书与商店样本一致；minSdk 23、targetSdk 33，含 `arm64-v8a`、`armeabi-v7a`。两个样本中的 14,570 个 `.dex`、`.so`、`.xml`、`.arsc` 条目逐字节相同，但**整包不同**。脚本不自动切换渠道，按所选渠道核对整包 SHA-256。官网版的摘要来自上述网易 NOS 对象的完整 HTTPS 响应。

| SHA-256 对象 | 值 |
| --- | --- |
| 网易原签证书（SDK `apksigner` 实测，和[历史证书记录](https://www.oritrans.cn/apps/posts/113.html)交叉核对） | `54254d2be09daef48dedc2b4a4f497d153e14ed9d70814fc9c360ee9240827f7` |
| 上述网易官网渠道 APK 文件 | `4740f70fa2fa0c48641bf727fb1db530312292a8316f981132d8a185a041954b` |
| 上述 360 渠道 APK 文件 | `f252da4ee8c24c09a35d985ca3c9c566919d20575cf52715df81822ccd5d9c4b` |
| [7723mod/NPatch 最新稳定版](https://github.com/7723mod/NPatch/releases/latest)当时指向 [v1.1.0 build 857](https://github.com/7723mod/NPatch/releases/tag/v1.1.0)；[CLI JAR](https://github.com/7723mod/NPatch/releases/download/v1.1.0/jar-v1.1.0-857-release.jar) 与 [GitHub 发布摘要](https://github.com/7723mod/NPatch/releases/expanded_assets/v1.1.0)一致 | `903f5899f710fe920d2a48035f91d0b2a1f86eee86fcff53618ea9f9bd0b6a3d` |

## 从仓库根目录操作

1. 准备 Python 3.11+（只用标准库）、Android SDK Build Tools 37.0.0（`.local/sdk` 或 `ANDROID_HOME`）。按[构建说明](../README.md#构建和本机集成)编译 `:app:assembleRelease` 和 `:app:assembleDebug`。脚本不调用 Gradle。
2. NPatch 发行 JAR 的 class 版本是 65。准备含 `java`、`javac` 和 `keytool` 的 **JDK 21**。放在 `.local/integration/jdk21/` 或设置 `JAVA21_HOME`；Gradle 仍使用 JDK 17。本机使用 [Temurin 21.0.13.1+2 Windows x64 JDK](https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip)，SHA-256 `bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2`。
3. 只有 `fetch` 联网。若官网 CDN 连接失败，改用 `python tools/integrate.py fetch --source official --nos`。已有输入只复核，不覆盖。也可把下载件分别命名为 `official.apk`、`npatch.jar` 放进 `.local/integration/`。`inspect` 只读复核宿主和 CLI。
4. `fetch` 也会从 Maven Central 下载 `dexlib2-2.5.2.jar` 和 `guava-33.4.6-jre.jar`，两者只供本机打包使用。离线打包时放到同一目录。脚本核对两个工具和生成的引导 DEX 的 SHA-256，`verify` 不需要这两个工具。

## 验证历史发布包（旧 NPatch 857 流程，无需密钥）

> **历史 857 流程**：以下 `integrate.py`、`pack` 和 `verify` 针对 NPatch 857、level 0 与 `--injectdex` 引导器。该流程在 9.6.43 上会被网易易盾拦截（`EXIT_SELF 28` 等），只用于复核历史发布包，不能作为可启动构建；已验证流程见本文开头的 876 entry-hook 章节。`--injectdex` 会让引导器与宿主的短类名 `a` 至 `i` 共用类路径，历史调试中用 [RelocateBootstrap](../tools/RelocateBootstrap.java) 隔离引导辅助类，但仍未解决启动问题。

把 Release 附件放入 `.local/integration/`，先对照[版本摘要](M0.md#本次官网集成复核)检查整包 SHA-256，再提取内嵌模块并复核。不要用 Debug 模块代替。

```powershell
python tools/integrate.py fetch --source official
$apk = '.local/integration/RedefineNCM-0.2.0-NCM-9.6.43-arm64.apk'
if ((Get-FileHash $apk).Hash -ne '9543b6aed29ec4708348cffc8c0c893011d102b9f845bf04fe8c098ebc06d363') { throw 'APK digest mismatch' }
python -c "import sys,zipfile,pathlib; path=pathlib.Path(sys.argv[1]); data=zipfile.ZipFile(path).read('assets/npatch/modules/com.redstar.redefinencm.apk'); path.with_name('RedefineNCM-0.2.0-module-release.apk').open('xb').write(data)" $apk
python tools/integrate.py verify --source official
```

## 从源码自行集成

> 本节命令属于旧的 NPatch 857 发布流程；验证启动请使用开头的 `pack_entry.py`。

使用自己的 PKCS12 密钥库（示例别名 `redefinencm`，私钥和库口令相同），在可信终端通过凭据管理工具临时设置 `RNCM_STORE_PASS`，不要把口令写入命令或仓库。`JAVA_HOME` 指向 JDK 17，`ANDROID_HOME` 指向 SDK。请在与上述成品验证分开的干净目录运行。

```powershell
python tools/integrate.py fetch --source official
$key = '.local/signing/release.p12'
$module = '.local/integration/RedefineNCM-0.2.0-module-release.apk'
$cer = '.local/integration/signer.cer'
try {
    & "$env:JAVA_HOME/bin/keytool.exe" -exportcert -keystore $key -alias redefinencm -storepass:env RNCM_STORE_PASS -file $cer
    if ($LASTEXITCODE) { throw 'Certificate export failed' }
    $cert = (Get-FileHash $cer).Hash
    & "$env:JAVA_HOME/bin/java.exe" -jar "$env:ANDROID_HOME/build-tools/37.0.0/lib/apksigner.jar" sign `
        --ks $key --ks-key-alias redefinencm --ks-pass env:RNCM_STORE_PASS --key-pass env:RNCM_STORE_PASS `
        --v4-signing-enabled false --out $module app/build/outputs/apk/release/app-release-unsigned.apk
    if ($LASTEXITCODE) { throw 'Module signing failed' }
    python tools/integrate.py pack --keystore $key --cert-sha256 $cert
    if ($LASTEXITCODE) { throw 'Integration failed' }
} finally { $env:RNCM_STORE_PASS = $null }
python tools/integrate.py verify --cert-sha256 $cert
```

`pack` 默认拒绝覆盖，传入 `--overwrite` 才在新产物通过校验后替换已有结果。`--source store` 使用单独的 `-store-arm64.apk` 输出。`pack` 和 `verify` 必须使用同一份签名模块；如使用其它文件名，两次均传 `--module`。验证公开附件时不要用 `--cert-sha256` 改写预置的发布证书指纹。

## 通过条件

以下条件是旧 `integrate.py`（NPatch 857 / level 0）的静态检查；已验证的 876 entry-hook 流程由 `pack_entry.py` 检查宿主、NPatch JAR、模块、嵌入内容、签名和原始入口工厂。

- 核对 CLI 哈希与参数，验证原 APK 签名、版本和渠道。[模块检查](../tools/check_module.py) 覆盖实际模块 DEX、API 102 入口、协程服务、ARM64 路径库及作用域元数据。当前 UI 使用动态作用域，不再附带固定包名列表，这不改变集成工具对宿主输入的校验。模块类与加载器类有重名就停止；模块与集成包须由同一证书签发。
- NPatch `--embed` 设置 `--newpackage com.redstar.redefinencm.music`、`--name RedefineNCM` 和 `--sigbypasslv 0`。不改版本码、targetSdk 和调试标记。NPatch 将最低版本提高到 API 28；该 JAR 内原生库为 AArch64，目标是 **Android 9+ 的 64 位 ARM 进程**，不能从宿主的双 ABI 推断 32 位可用。
- 中间包只在临时目录使用。正式包由 [Coexist.java](../tools/Coexist.java) 重建：分离自定义权限声明与引用，调整任务归属和桌面图标别名，保留原始类名以及指向内嵌原件的 ZIP 链接。最终使用传入的独立密钥重新签名，原件和密钥库只读。
- 结果须通过 `apksigner verify`，且签发者与网易证书不同。逐项比较宿主清单、NPatch 配置、引导资源、内嵌原包字节与唯一模块的 SHA-256。脚本最后输出结果路径及摘要。**静态通过不代表实际启动、播放或界面回退已验证。**

## 真机冷启动检查

在已安装集成版的解锁设备上运行 `python tools/check_startup.py -s <ADB序列号>`。脚本强停并从当前桌面别名启动集成包，不安装、卸载或清数据。它要求主进程持续存活 10 秒、窗口有焦点，且本次 PID 有对应模块和宿主版本的 NPatch 初始化记录。系统权限弹窗会导致焦点条件不满足，需手动处理后重试。通过仅代表启动检查成功，不代替播放功能验收。
