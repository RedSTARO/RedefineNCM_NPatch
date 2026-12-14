# 网易云音乐 9.6.43 · 本机集成与复核

只嵌入 `:app`（`com.redstar.redefinencm`），不安装到设备。下载件、临时文件及结果放在被 Git 忽略的 `.local/integration/`。输出为 **RedefineNCM**，独立安装 ID `com.redstar.redefinencm.music`。该版本由项目独立签名，并非网易官方发行。第三方内容的分发需另行授权。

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

## 验证已发布的安装包（无需密钥）

把 Release 附件放入 `.local/integration/`，先对照[版本摘要](M0.md#本次官网集成复核)检查整包 SHA-256，再提取内嵌模块并复核。不要用 Debug 模块代替。

```powershell
python tools/integrate.py fetch --source official
$apk = '.local/integration/RedefineNCM-0.2.0-NCM-9.6.43-arm64.apk'
if ((Get-FileHash $apk).Hash -ne '9543b6aed29ec4708348cffc8c0c893011d102b9f845bf04fe8c098ebc06d363') { throw 'APK digest mismatch' }
python -c "import sys,zipfile,pathlib; path=pathlib.Path(sys.argv[1]); data=zipfile.ZipFile(path).read('assets/npatch/modules/com.redstar.redefinencm.apk'); path.with_name('RedefineNCM-0.2.0-module-release.apk').open('xb').write(data)" $apk
python tools/integrate.py verify --source official
```

## 从源码自行集成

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

- 核对 CLI 哈希与参数，验证原 APK 签名、版本和渠道。[模块检查](../tools/check_module.py) 覆盖实际模块 DEX、API 102 入口、协程服务、ARM64 路径库及静态作用域。模块类与加载器类有重名就停止；模块与集成包须由同一证书签发。
- NPatch `--embed` 设置 `--newpackage com.redstar.redefinencm.music`、`--name RedefineNCM` 和 `--sigbypasslv 0`。不改版本码、targetSdk 和调试标记。NPatch 将最低版本提高到 API 28；该 JAR 内原生库为 AArch64，目标是 **Android 9+ 的 64 位 ARM 进程**，不能从宿主的双 ABI 推断 32 位可用。
- 中间包只在临时目录使用。正式包由 [Coexist.java](../tools/Coexist.java) 重建：分离自定义权限声明与引用，调整任务归属和桌面图标别名，保留原始类名以及指向内嵌原件的 ZIP 链接。最终使用传入的独立密钥重新签名，原件和密钥库只读。
- 结果须通过 `apksigner verify`，且签发者与网易证书不同。逐项比较宿主清单、NPatch 配置、引导资源、内嵌原包字节与唯一模块的 SHA-256。脚本最后输出结果路径及摘要。**静态通过不代表实际启动、播放或界面回退已验证。**
