# AMLL Android 源码移植

来源：[AMLL_Jetpack_Compose e838864](https://github.com/RedSTARO/AMLL_Jetpack_Compose/tree/e838864fffeb29793b3d63b9096efc8d39d26b4a/amll-compose/src)，与 [RedefineNCM_KMP 8c2cc52](https://github.com/RedSTARO/RedefineNCM_KMP/tree/8c2cc52c9f6f945b81a0add0782a288f32aba30d) 固定的 gitlink 相同。保留 [上游符号映射](https://github.com/RedSTARO/AMLL_Jetpack_Compose/blob/e838864fffeb29793b3d63b9096efc8d39d26b4a/docs/AMLL_NATIVE_TRANSLATION.md)、[版权说明](../THIRD_PARTY_NOTICES.md) 和 [AGPL-3.0-only](../LICENSE)。

2026-12-14 的 Android 改动：

1. 从 `amll-compose/src` 导入 `commonMain`、`androidMain` 及全部 `commonTest`，统一包名 `com.redstar.redefinencm.amll`。直接编译 Android 实现，去掉仅含 `expect` 声明的三份文件及平台分词对象的占位声明，保留 Android ICU、Java 回退、动效偏好、滚轮和模糊支持。
2. 保留行分组、字形切分、逐词遮罩、弹簧、间奏、合唱、手势、键盘定位、LRC/YRC/TTML 解析和投影。视口增加 `seekEnabled`，宿主不允许跳转时不声明可点击语义，已挂载手势读取最新控制能力。
3. 背景输入复用播放页的同一份软件位图（现取自宿主唱片），去掉 Coil URI 请求和视频入口，保留 Android 的扩展裁剪、饱和度、预模糊缓存、低版本多次下采样、亮度和遮罩。不创建另一路媒体播放。
4. 改用 AndroidX Compose 和 Android library 构建，xmlutil 固定 `0.91.3`。从仓库根目录运行 `./gradlew :amll:testDebugUnitTest` 可执行 12 组上游测试。更新时同时核对 KMP 的 gitlink、上游 notices 及该目录下的 Android 差异。
5. Android 视口把行位移放在外层，透明度和模糊放在内层，避免屏幕外的原始行坐标使 `saveLayer` 提前裁剪当前行。[播放页绘制测试](../app/src/test/kotlin/com/redstar/redefinencm/ui/PlayerScreenTest.kt) 在歌词区域检查当前行的亮像素，防止只验证语义节点存在、实际没有字形。平台事件桥改为 `Modifier` 扩展，两个渲染入口的 `modifier` 调整为第一个可选参数。

2026-12-16：视口统一消费可空的实时播放位置，同一次观测处理跳转和高亮，不把缺失样本当作回到零。手动滑动的恢复计时到点后主动重排，暂停时不依赖下一次播放回调。释放视口时取消本曲的滚动计时与惯性任务。
