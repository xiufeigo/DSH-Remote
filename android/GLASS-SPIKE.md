# Android 17 液态玻璃独立编译型 PoC（:glass-spike）

本文件记录 `android/glass-core` 共享实现、`android/glass-spike` 独立回归壳、依赖/API 阻塞证据、构建命令和真机验收项。
实现已收口到 `:glass-core`。`:glass-spike` 仍保留原独立 APK（`applicationId=com.xiufeigo.dshremote.glassspike`）作为历史回归入口；后续设备测试统一使用固定包 **`com.xiufeigo.dshremote.debug`**，由 `:app` 的 debug source set 依赖 `:glass-core` 并显式声明 Glass Activity。release / `debugSamePackage` 不包含玻璃代码，旧 `MainActivity` 与默认 WebView 行为不变。

## 1. 模块与隔离边界

| 项 | 值 |
|---|---|
| Gradle 模块 | `:glass-core`（共享实现）+ `:glass-spike`（历史独立 APK 回归壳） |
| 固定设备测试包 | `:app` 独立 debug：`com.xiufeigo.dshremote.debug`，同时声明 Native 与 Glass Activity |
| glass-core namespace | `com.xiufeigo.dshremote.glasscore`（源码包名暂保留 `glassspike` 以避免无谓 churn） |
| 历史独立包 | `com.xiufeigo.dshremote.glassspike`，不再用于后续新测试 |
| compileSdk / minSdk / targetSdk | `36` / `33` / `36` |
| 产物 | `android/build/gradle-spike/glass-spike/outputs/apk/debug/glass-spike-debug-unsigned.apk` |
| 旧 `:app` 产品面 | release / `debugSamePackage` 不依赖 glass-core，Manifest/DEX 无 `glassspike` 类；只有独立 `.debug` 测试包复用共享 Glass 实现，旧 launcher 不变 |

说明：
- 本地 Android SDK 只安装了 `android-26/35/36/36.1`，没有 `android-37`/`37.2` platform；AGP 8.10.1 官方推荐上限 compileSdk 36。因此本 PoC 以 Android 17（API 37）为设计目标，但编译基线为 compileSdk 36、minSdk 33（不做 API 24 玻璃模拟）。
- `android/gradle.properties` 仅把 `android.useAndroidX` 从 `false` 改为 `true` 供 Gradle spike 解析 Compose/Haze；`android/build.ps1` 不读取该文件，`:app` 仍无任何 AndroidX 依赖。
- 版本号、`:app` 的 release/debug 签名与 raw 资源逻辑均未改动；`android/build-gradle-spike.ps1` 未改动。
- `:glass-spike` 历史独立壳的 debug 构建显式 `signingConfig = null`，默认产出 unsigned APK；不得隐式读取或创建用户 `~/.android/debug.keystore`。后续真机验收不再签这个壳，统一使用 `:app` 的固定 isolated debug 构建。

## 2. 工具链与依赖（版本均查 Maven / 官方元数据，不猜）

| 组件 | 版本 | 元数据依据（2026-12-27 查询） |
|---|---|---|
| Gradle | 8.11.1 | 现有本地 wrapper cache |
| JDK | Android Studio JBR 21 | 现有 spike 工具链 |
| AGP | 8.10.1 | 现有 spike 工具链，最高推荐 compileSdk 36 |
| Kotlin / Compose compiler plugin | 2.1.21 / 2.1.21 | 与现有 Kotlin 一致；Compose 插件同版本 |
| `androidx.compose.ui:ui` / `foundation` / `runtime` | 1.11.4 | Google Maven metadata + AAR metadata：`minCompileSdk=35`、`minAndroidGradlePluginVersion=8.6.0`、`kotlin-stdlib 2.1.20` |
| `androidx.activity:activity-compose` | 1.11.0 | Google Maven AAR metadata：`minCompileSdk=36`、`minAGP=8.9.1`；POM `kotlin-stdlib 2.0.21` |
| `dev.chrisbanes.haze:haze-android` | 1.6.10 | Maven Central metadata/POM：`kotlin-stdlib 2.1.0`，CMP `org.jetbrains.compose.ui:ui:1.8.0`（Android 侧解析到 Compose 1.11.4） |
| `junit:junit` | 4.13.2 | Maven Central（JVM 单元测试） |

未采用/被阻塞的版本：
- Compose 1.12.1：AAR metadata `minCompileSdk=37`、`minAGP=9.1.0`；
- Compose 1.13.1：`minCompileSdk=37.1`、`minAGP=9.1.0`；
- Compose 1.14.0-alpha01/02/03（含“backdrop API”所在的 1.14 alpha 线）：`minCompileSdk=37`、`minCompileMinorSdk=2`、`minAGP=9.4.0`（1.14.0-alpha03 的 `ui-android` AAR metadata 实测）；
- Haze 1.7.x/2.x：POM 要求 Compose 1.12/1.13 与 Kotlin 2.2/2.3/2.4，受 SDK/AGP/Kotlin 2.1.21 阻断。

### 2.1 Compose 1.14 alpha / Android 17 SDK 阻塞的精确错误

实际把 `composeVersion` 临时切到 `1.14.0-alpha03` 后运行 `:glass-spike:compileDebugKotlin`，在 `:glass-spike:checkDebugAarMetadata` 失败（随后已切回 1.11.4）：

```text
Execution failed for task ':glass-spike:checkDebugAarMetadata'.
> A failure occurred while executing com.android.build.gradle.internal.tasks.CheckAarMetadataWorkAction
   > 18 issues were found when checking AAR metadata:

     Dependency 'androidx.compose.ui:ui-android:1.14.0-alpha03' requires libraries and applications that
     depend on it to compile against version 37 or later of the Android APIs.
     :glass-spike is currently compiled against android-36.
     Also, the maximum recommended compile SDK version for Android Gradle plugin 8.10.1 is 36.
     Recommended action: Update this project's version of the Android Gradle plugin to one that supports 37,
     then update this project to use compileSdk of at least 37.

     Dependency 'androidx.compose.ui:ui-android:1.14.0-alpha03' requires Android Gradle plugin 9.4.0 or higher.
     This build currently uses Android Gradle plugin 8.10.1.
```

另外 `androidx.core:core:1.20.0-rc01`（1.14 alpha 传递依赖）同样要求 AGP 9.1.0+；本地也没有 `android-37`/`android-37.2` platform。

**退路（本 PoC 采用）**：不依赖 Compose 1.14 alpha backdrop API，改用可编译的**真实背景采样方案**：
- 用 Haze 1.6.10 的 `hazeSource` 把背景内容记录到独立 `GraphicsLayer`（真实背景像素，不是半透明渐变）；
- G1 用该背景层的 `RenderEffect` 模糊结果；
- G2 把该背景层绘制到专用镜头图层，用自研 AGSL `RuntimeShader` + `RenderEffect` 做真实背景采样、边缘折射、轻微色散和动态高光。

Android 17 QPR2（API 37.2）新增的原生 `RenderNode.setBackdropRenderEffect` **仅作为可选未来路径**：compileSdk 36 的 `android.jar` 中不存在该方法（javap 验证只有 `setRenderEffect`），运行时也不假定设备是 QPR2；G2 走 API 33+ 的 `RuntimeShader`/`RenderEffect` 路径即可工作。

## 3. 实现

核心代码在 `android/glass-core/src/main/kotlin/com/xiufeigo/dshremote/glassspike/`：

| 文件 | 内容 |
|---|---|
| `GlassMode.kt` | 统一 `GlassMode`：`G0` 纯色、`G1` 真实背景模糊、`G2` 真实背景采样 + AGSL 边缘折射/动态高光；`resolve(hasBackdrop, sdkInt)` 在缺背景或 API 不足时退到 G0，不用渐变伪装 |
| `GlassTokens.kt` | 颜色/圆角/模糊/折射/色散/高光参数与 API 级别常量（37.2 仅作注释级可选路径） |
| `GlassBackdrop.kt` | `GlassBackdropState`（封装 HazeState）、`rememberGlassBackdropState()`、`Modifier.glassBackdropSource(state)` |
| `GlassSurface.kt` | 统一 `GlassSurface(...)` composable API：按解析后的模式绘制 G0/G1/G2，并保证前景内容始终在效果层之外绘制 |
| `GlassAgsSource.kt` | G2 AGSL 源码与 uniform 名称（纯 Kotlin，JVM 可测）；`uniform shader content` 接收真实背景层 |
| `GlassLensEffect.kt` | Android API 33+ 工厂：设置 uniform，`RenderEffect.createRuntimeShaderEffect(shader, "content")`，并与 `createBlurEffect` 链式组合 |
| `GlassLens.kt` | G2 自定义 `Modifier.Node`：找到重叠最大的背景 `HazeArea.contentLayer`，复用专用 `GraphicsLayer` 录制背景，缓存 `RuntimeShader`/`RenderEffect`，每帧只更新 `highlightPhase` uniform，再 `drawContent()` 画清晰前景 |
| `benchmark/GlassBenchmark.kt` | 纯 Kotlin 的 benchmark 请求解析与帧统计（avgFps、p50/p90/p99/max、jank 阈值 25ms=1.5×60Hz 预算） |
| `benchmark/GlassBenchmarkRunner.kt` | Choreographer vsync 采样入口（预热 300ms 后采样指定毫秒数） |
| `demo/GlassDemo.kt` | Demo：240 项长列表 + 彩色渐变/圆形背景 + 顶栏 + Composer + G0/G1/G2/场景切换 + Shimmer 开关 + Benchmark 按钮/结果显示；Activity 支持 adb intent 自动跑 benchmark |

模式语义：
- **G0**：`clip(shape).background(solidColor)`，不采样背景、不透明纯色，前景清晰。
- **G1**：背景通过 `hazeSource` 录制到独立 `GraphicsLayer`，`hazeEffect(state = ..., blurRadius = 22.dp)` 用 `RenderEffect.createBlurEffect` 对**背景层**模糊，再叠加玻璃 tint；本 surface 的文本/输入框在该效果之后绘制，**未使用 `Modifier.blur`**，因此不会模糊自身文字。
- **G2**：背景仍来自同一真实 `GraphicsLayer`；专用镜头图层录制背景 + 底部兜底色，应用缓存的 AGSL `RuntimeShader`：
  - `sdRoundBox` 求圆角矩形内距离与法线；
  - 边缘带 `edgeBand` 内沿法线向**内侧**偏移采样实现边缘折射（避免读出捕获层边界）；
  - 边缘 R/B 通道做 ±`dispersion` 采样实现轻微色散；
  - `highlightPhase` 驱动旋转光源的 rim 镜面高光 + 对角扫光 sheen；
  - 用 `tintColor/tintAlpha` 混色；前景 `drawContent()` 在镜头图层 `drawLayer` 之后绘制，保持清晰。
- **缓存/分配**：`RuntimeShader`、`RenderEffect`、镜头 `GraphicsLayer`（`rememberGraphicsLayer()`）都缓存复用，仅在尺寸/参数变化时重建 effect；高光时间通过 state 在 draw 阶段读取，只触发重绘不触发重组；每帧只更新一个 float uniform；`findSourceArea` 用索引循环不创建集合。
- **失败兜底**：无 backdrop、API < 31/33 时解析为 G0 纯色；AGSL 编译/创建异常被捕获、记录一次 `GlassSpike` tag 日志并退到已绘制的纯色兜底（不会冒充满血玻璃，也不会崩溃）。

## 4. Demo 与 Benchmark 入口

Demo 默认展示 240 项长列表（彩色渐变卡片 + 渐变背景 + 装饰圆）作为**背景源**，顶栏与底部 Composer 是 `GlassSurface`（分别对应 G0/G1/G2），前景文字/输入框清晰。控制条可切换 G0/G1/G2、场景 `topbar`/`composer`/`both`、Shimmer 开关，并触发 5 秒 Benchmark（自动滚动列表）。

Benchmark 入口（需真机 + adb）：
```powershell
# 普通启动
adb shell am start -n com.xiufeigo.dshremote.debug/com.xiufeigo.dshremote.glassspike.demo.GlassDemoActivity

# 自动跑 5 秒 benchmark（G2 / both，结果同时打印到 logcat 和屏幕）
adb shell am start -n com.xiufeigo.dshremote.debug/com.xiufeigo.dshremote.glassspike.demo.GlassDemoActivity `
  --ez glass_auto_benchmark true `
  --es glass_mode G2 `
  --es glass_scenario both `
  --ei glass_benchmark_ms 5000
adb logcat -s GlassSpikeBenchmark GlassSpike

# 其他模式/场景
adb shell am start -n com.xiufeigo.dshremote.debug/com.xiufeigo.dshremote.glassspike.demo.GlassDemoActivity `
  --ez glass_auto_benchmark true --es glass_mode G1 --es glass_scenario topbar
```
结果日志格式：`glass_bench mode=G2 scenario=both frames=... avgFps=... p50Ms=... p90Ms=... p99Ms=... maxMs=... jankFrames=... jankRate=...`。

### 4.1 Android 17 真机首轮结果（2026-12-28）

设备：`25091RP04C`，Android 17 / API 37，当前渲染刷新率 120Hz。APK 使用临时隔离测试证书 `CN=DSH Remote Glass Isolated Test` 签名，未使用默认 debug key 或发布 key；独立包与正式 `com.xiufeigo.dshremote` 同时存在。

| 模式 | 场景 | avg FPS | p50 | p99 | max | >25ms jank |
|---|---|---:|---:|---:|---:|---:|
| G0 | topbar | 119.80 | 8.33ms | 8.33ms | 16.67ms | 0 |
| G0 | composer | 119.20 | 8.33ms | 8.33ms | 16.67ms | 0 |
| G0 | both | 119.60 | 8.33ms | 8.33ms | 25.00ms | 1/598 |
| G1 | topbar | 119.20 | 8.33ms | 8.33ms | 16.67ms | 0 |
| G1 | composer | 119.20 | 8.33ms | 8.33ms | 16.67ms | 0 |
| G1 | both | 118.80 | 8.33ms | 16.67ms | 16.67ms | 0 |
| G2 | topbar | 119.20 | 8.33ms | 8.33ms | 25.00ms | 1/596 |
| G2 | composer | 119.20 | 8.33ms | 8.33ms | 16.67ms | 0 |
| G2 | both | 118.60 | 8.33ms | 16.67ms | 16.67ms | 0 |

真机截图确认 G0 为纯色，G1/G2 均采样实时背景，G2 AGSL 编译和动态高光运行成功，前景文字保持清晰。文字输入、Home 后恢复原 Activity/进程及 Haze 层均通过首轮 smoke；未出现应用崩溃或 `AGSL RuntimeShader compile failed`。截图、逐组日志和 `gfxinfo framestats` 位于未入库的 `scratch/glass-device-20261228-100955/`。

这些数字只是每组 5 秒的 Choreographer smoke，不是 Macrobenchmark/Perfetto/功耗门禁结论；25ms 阈值也不是 120Hz 的完整 missed-vsync 指标。Android 13/16 矩阵、长时间热稳定、GPU/功耗与正式性能预算仍未验收。

固定包 `com.xiufeigo.dshremote.debug` 后续复测 G2/both 10 秒：120.00 avg FPS，p50/p90/p99 均 8.33ms，0 个 >25ms jank。已用 Perfetto v54 采集 `linux.ftrace`（gfx/view/am/wm/sf + sched/frequency）和 `android.surfaceflinger.frametimeline`，有效 trace 位于 `scratch/perfetto-fixed-debug-20261228/dshr-fixed-g2-v2.perfetto-trace`（63,840,781 bytes，SHA-256 `0FCBEEB9D9145CC6FD0C1820F5E8868AFFAD3A522FD48B0F52EA13D42491F850`）。trace 已落盘但尚未用 Trace Processor 做 SQL/帧时间线归因，仍不作功耗或正式性能门禁结论。

## 5. 构建与测试命令（已实际执行）

使用与 `build-gradle-spike.ps1` 相同的隔离 Gradle home / JBR 21 / SDK 环境：

```powershell
$env:GRADLE_USER_HOME = Join-Path $env:TEMP "dsh-remote-gradle-spike\gradle-home"
if (-not $env:GRADLE_RO_DEP_CACHE) {
  $env:GRADLE_RO_DEP_CACHE = Join-Path $env:USERPROFILE ".gradle\caches"
}
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_SDK_ROOT = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$env:ANDROID_HOME = $env:ANDROID_SDK_ROOT
$gradle = Join-Path $env:USERPROFILE ".gradle\wrapper\dists\gradle-8.11.1-bin\bpt9gzteqjrbo1mjrsomdt32c\gradle-8.11.1\bin\gradle.bat"

# glass 模块编译 + JVM 单测
& $gradle -p android --console=plain --no-daemon :glass-spike:assembleDebug :glass-spike:testDebugUnitTest

# 旧 APK 回归（不改默认行为）
& $gradle -p android --console=plain --no-daemon :app:assembleDebug

# 既有 spike wrapper 仍可单独用于 :app（未改动）
pwsh -File android\build-gradle-spike.ps1 -Variant all
```

本次实测结果（2026-12-27）：
- `:glass-spike:assembleDebug` 成功，产出 `android/build/gradle-spike/glass-spike/outputs/apk/debug/glass-spike-debug-unsigned.apk`（约 23 MB debug）。
- `:glass-spike:testDebugUnitTest` 成功：12 个测试全部通过（`GlassModeTest` 4、`GlassAgsSourceTest` 4、`GlassBenchmarkTest` 4），报告在 `android/build/gradle-spike/glass-spike/test-results/testDebugUnitTest/`。
- `:app:assembleDebug` 成功；固定测试包 `com.xiufeigo.dshremote.debug` 包含 Glass Activity，并已实测同包 G2/both 120.00 FPS、p99 8.33ms。release / `debugSamePackage` 仍无 `glassspike` 类，旧产品面不受影响。
- 临时切到 Compose 1.14.0-alpha03 的失败证据见第 2.1 节（已恢复 1.11.4 并重新构建通过）。

## 6. 待真机验收项（未通过前不得宣称效果/性能通过）

1. **安装与启动**：运行 `pwsh -File android\build-gradle-spike.ps1 -Variant debug -SigningMode isolated`，再 `adb install -r android\build\gradle-spike\dist\dsh-remote-debug.apk`。固定包 `com.xiufeigo.dshremote.debug` 和固定 scratch-only 证书复用；正式 `com.xiufeigo.dshremote` 不受影响，不再为 Glass 生成新 applicationId 或随机密钥。
2. **G0/G1/G2 视觉效果**：
   - G0 纯色且无可读性回归；
   - G1 背景确实模糊（滚动列表时透过顶栏/Composer 看到实时模糊背景），前景文字/输入框无模糊；
   - G2 背景采样 + 边缘折射/色散可见、Shimmer 动态高光平滑移动，前景文字/输入框清晰；
   - 验证 AGSL 在真机 `RuntimeShader` 编译成功（logcat 无 `AGSL RuntimeShader compile failed`）。
3. **Haze 1.6.10 与 Compose 1.11.4 运行时二进制兼容**：本环境无设备且无 Robolectric 渲染，编译/单测未验证真机运行；需真机检查 `hazeSource`/`hazeEffect` 捕获、滚动、Activity stop/resume（Haze 层释放）是否正常。
4. **Benchmark 帧率/功耗**：按第 4 节命令分别跑 G0/G1/G2 × `topbar`/`composer`/`both`，记录平均 fps、p50/p90/p99、jank rate；配合 `dumpsys batterystats`/Perfetto/`adb shell dumpsys gfxinfo com.xiufeigo.dshremote.glassspike` 记录功耗与 GPU 占用；确认无每帧分配/GC 抖动（`adb shell dumpsys meminfo`、profiler）。
5. **设备/系统矩阵**：Android 13（API 33，AGSL 最低线）、Android 16（API 36）与 Android 17（API 37）真机；API 37.2/QPR2 仅作为可选验证，不作为依赖前提。
6. **交互与边界**：横竖屏/不同屏幕密度/刘海与手势条、长列表快速滚动、Composer 输入法弹起、动态高光关闭时的静态稳定性、主题对比度可读性。
7. **若未来升级 SDK/AGP 到支持 compileSdk 37/37.2 + AGP 9.x**：再单独评估 Compose 1.14 alpha backdrop API / `RenderNode.setBackdropRenderEffect`，与本 PoC 做同条件对比；当前不引入 alpha 依赖。

## 7. 换行与仓库约束

新增文件（`android/glass-spike/**`、`android/GLASS-SPIKE.md`）以及修改的 Gradle spike 文件保持 CRLF；所有改动只在 `android/**`，未修改现有 Java 业务源、`android/build.ps1`、`packages/`、`contracts/`、`design/`、`docs/`，未提交。
