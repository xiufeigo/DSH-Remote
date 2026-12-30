# Kotlin Native Phase 0 状态记录

> 更新时间：2026-12-29（Round 2 1:1 对齐与真实 `8.138.19.15` 四项硬性门禁已全部通过，见 `scratch/native-1to1-audit-20261229/` 与 `CHANGELOG.md`「待发布」段）
> 分支：`kotlin`  
> 本文记录已经执行的证据，不代表 Gate 0 已全部通过。
>
> **当前交互式状态已继续推进，见 [Kotlin Native 交互式会话垂直切片](kotlin-native-readonly-slice.md) 与 [Native API v1](native-api-v1.md)。下方保留 Phase 0 历史过程；若旧段落写着“无 SSE/无写端点”，以最新交互式文档为准。**

## 已完成的工作包

### 1. 当前 DSH 协议探针

新增：

- `scripts/native-p0-probe.mjs`
- `scripts/native-p0-lib.mjs`
- `scripts/native-p0-selftest.mjs`
- `contracts/v0/protocol-facts.schema.json`
- `contracts/v0/golden/`

已在完全隔离的完整 `@deepseek-ai/dsh@0.3.0-rc.2` 和 `@deepseek-ai/dsh@0.4.0-rc.1` 中验证：

- launch token 认证、匿名 401、unary RPC envelope。
- `/api/remote.mux` 升级和 `$events` ready。
- `session/list`（空临时 home）。
- 显式 `--allow-writes` 下的 `session/create`、`session/follow` 首帧 snapshot、`session/prompt` admission 和 `session/cancel` admission。
- 临时 home 无模型凭据时，真实返回 `MISSING_CREDENTIAL`；没有把它写成模型闭环成功。

新发现的认证会话生命周期差异：

- Direct `/connect` 换取的 API-peer Cookie 与 direct mux socket 生命周期绑定；关闭 mux 后，同一 Cookie 的后续 RPC 实测为 401。
- Gateway 当前通过 root `GET /?token=...` 铸造上游浏览器会话 Cookie；经 Gateway 的 mux 关闭后，后续 `session/list` 仍为 200，第二次 mux 仍为 101 且收到 ready。
- 同次运行的 direct 对照仍为 mux 关闭后 401，且不影响 Gateway 会话。因此原生经 Gateway 重连不能照搬 direct API-peer 的换票逻辑。
- 探针在 direct 后续连接前重新执行 `/connect`；Gateway 则继续复用 `UpstreamSession`。

安全边界：

- 每次运行使用独立临时 `DSH_HOME` / `DSH_REMOTE_HOME` 和随机端口。
- 默认只读，写探针必须显式 `--allow-writes`。
- 子进程剥离模型/API 凭据，不读取真实用户配置。
- 输出不保存原始 token、Cookie、sessionId、正文和真实路径。
- 不连接 18443。

验证：

- `node --test scripts/native-p0-selftest.mjs`：设置隔离 fixture 后 7/7 通过。
- `node --test scripts/native-p0-gateway.test.mjs`：设置隔离完整 0.4 Host 后 1/1 通过；一次测试包含只读与显式写两轮完整 Host + Gateway。
- 所有 8 份 facts golden 通过 Draft 2020-12 schema 校验。
- 经 Gateway 已验证设备 pairing、错误 Origin 403、缺 Cookie 401、同源 RPC、非空会话列表、snapshot、prompt/cancel admission 和 mux 重连。
- DSH 0.4 包声明 Node `^24.22.3`，本机 `24.18.0` 有 engine warning；隔离探针实际通过，但正式 0.4 验收应使用其声明的 Node 版本。

### 2. Native BFF v1 只读原型

新增默认关闭的 Native API：

- `GET /__dsh_remote__/native/v1/hello`
- `GET /__dsh_remote__/native/v1/sessions`
- `GET /__dsh_remote__/native/v1/sessions/{id}/snapshot`
- `packages/gateway/src/native-api.ts`
- `contracts/v1/`
- `docs/native-api-v1.md`
- `scripts/test-native-api.mjs`

当前能力边界：

- `hello` 返回 API 版本、能力表、上游会话状态和 `fallbackToWebView=true`。
- `sessions` 复用 `UpstreamSession` 与回环 Header 规则，调用真实 wire 的 `session/list`，输出白名单 DTO；0.4 实测标准标题仅从 `projections.values.title` 提取为可选 `title`（1–256 字符），不透传 projections 包装或顶层伪字段。
- `sessions/{id}/snapshot` 通过上游 remote.mux `session/follow` 只取首个 snapshot；白名单输出用户/助手/系统 notice 文本、seq/timestamp/status、cursor/hasMore 与截断诊断。严格 id；最多 100 条、单条 16K、总文本 128K，不保证完整历史，不透传 tools/审批/隐藏指令/reasoning。
- 默认关闭返回 404；开启后未认证 401，跨站写 403，同源写 405。
- 没有事件 Hub、SSE、ack/resume、实时 token delta 或生产写端点。
- 上游响应有总超时和 1MB 大小上限，日志只记固定错误码。

验证：

- `pnpm test:native-api`：9/9 通过。
- 完整 DSH 0.4 Host + Gateway 的 BFF `hello/sessions/snapshot` live 集成：1/1 通过，覆盖真实标题、snapshot 白名单、设备认证和 Native 写端点持续拒绝。
- 默认关闭下旧 health/admin/pair 和透明 `/api` 回归通过。
- 类型、Edge、路由、会话和安全回归均通过。

### 3. Gradle / Kotlin 构建骨架

新增：

- `android/settings.gradle.kts`
- `android/build.gradle.kts`
- `android/gradle.properties`
- `android/app/build.gradle.kts`
- `android/build-gradle-spike.ps1`
- `android/GRADLE-SPIKE.md`
- `android/app/src/main/kotlin/top/d1studio/dshremote/GradleSpikeProbe.kt`

实际构建通过：

- `assembleRelease`
- `assembleDebug`
- `assembleDebugSamePackage`

已验证：

- 现有全部 Java 源和 Kotlin 探针共同编译、打包。
- `compileSdk=36`、`minSdk=24`、`targetSdk=35`。
- `versionCode=9050203`，版本来自 `scripts/version.mjs check`。
- 独立 debug 包、same-package debug 和 release 变体语义。
- `libfrpc.so` 打入 APK，`extractNativeLibs=true`。
- `mobile.js` / `dsh_sw.js` 构建期同步。
- 默认 unsigned，不读取或修改真实签名密钥。
- 输出在 `android/build/gradle-spike/dist/`，不覆盖旧 APK。

旧 `android/build.ps1` 和 Java 业务源未改。

### 4. 当前视觉 token 基线

新增：

- `scripts/extract-design-tokens.mjs`
- `design/tokens.snapshot.json`
- `design/README.md`

结果：

- 746 条确定性 token/常量记录。
- 18 处 `diverged`、6 个疑似死 token、7 条双源重叠规则。
- 基线明确为当前 Android Harness + Kimi，不包含旧浏览器悬浮鲸鱼路径。
- 玻璃 OFF/ON、手机/平板、深浅色和 S01–S13 截图矩阵已定义。

验证：

- `node scripts/extract-design-tokens.mjs --check` 通过。
- 重复生成 SHA-256 一致。
- 现有 `scripts/test-kimi-ui.mjs` Chrome/CDP smoke 通过。
- 未覆盖入库 fixture PNG。

### 5. Android 17 GlassSurface 独立 PoC

新增共享 `:glass-core`、历史回归壳 `:glass-spike` 与 `android/GLASS-SPIKE.md`：

- 后续设备测试固定使用 `top.d1studio.dshremote.debug`，Native 与 Glass Activity 同包；`:glass-spike` 仅保留历史独立包回归，不再新增 applicationId。
- G0：纯色；G1：Haze 捕获真实背景 `GraphicsLayer` + `RenderEffect` 模糊；G2：真实背景采样 + 自研 AGSL 边缘折射、轻微色散和动态高光。
- 前景内容在效果层之后绘制，不使用 `Modifier.blur` 模糊自身文字；无背景源或 GPU API 不足时回退纯色。
- Demo 含 240 项长列表、顶栏、Composer、G0/G1/G2 与场景切换。
- Choreographer benchmark 仅作为真机 smoke 入口；正式性能门禁仍需 Macrobenchmark/Perfetto/功耗数据。
- 当前 Compose 1.11.4 + Haze 1.6.10 是受本机 compileSdk/AGP 约束的可构建组合；Compose 1.14 alpha 的精确 AAR metadata 阻塞已记录，没有强行引入。
- debug 构建显式 `signingConfig=null`，产物为 `glass-spike-debug-unsigned.apk`；真机安装必须另用显式隔离测试密钥，不使用默认用户 debug key 或发布 key。

验证：

- `:glass-spike:assembleDebug`：通过。
- `:glass-spike:testDebugUnitTest`：12/12 通过。
- `:app:assembleDebug`：通过；固定 debug 包含 Glass，release / `debugSamePackage` 无玻璃代码。
- unsigned 产物经 `apksigner` 确认无签名；重新构建未再更新用户默认 debug keystore。
- Android 17 / API 37 真机已验证 AGSL 编译、Haze 运行、真实背景采样、文字输入和前后台恢复，首轮 smoke 通过。
- 固定包 `top.d1studio.dshremote.debug` 内 Glass Activity 复测 G2/both：120.00 avg FPS、p99 8.33ms、0 个 >25ms jank。
- 固定 isolated 测试签名连续两次构建证书 SHA-256 与 keystore 时间戳不变；后续不再随机抽签或换测试 applicationId。
- 120Hz 下 G0/G1/G2 × 3 场景共 9 组、每组 5 秒：118.6–119.8 avg FPS，逐组数据见 `android/GLASS-SPIKE.md`；这只是 Choreographer smoke，不代表 Macrobenchmark/Perfetto/功耗门禁通过。

### 6. Kotlin / Compose 原生只读会话列表与快照切片

新增 `android/app/src/debug/kotlin/top/d1studio/dshremote/nativeui/`、`src/testDebug/`、`scripts/native-android-fixture.mjs` 和 `docs/kotlin-native-readonly-slice.md`：

- OkHttp 顺序消费 Native `hello → sessions`，详情按严格 id 请求 `sessions/{id}/snapshot`；StateFlow/generation 管理列表与时间线的加载、刷新和错误状态。
- 仅独立 `.debug` 包显式开启；release / `debugSamePackage` 不包含 Activity、Compose 或 OkHttp，旧 launcher/WebView 不变。
- 根 HTTPS、显式 SHA-256 pin、仅 `dr_device_*` Cookie、禁止重定向/自动重试、15 秒调用上限与 1MB 响应上限。
- 无参数入口只读当前 debug App 的 `ProfileStore` / `CookieManager` / `CertPin`，系统 CA 优先、已存 pin 回退；adb 显式夹具仍用于负例，正式 release 不包含该入口。

Android 17 真机实测：

- 通过临时假 DSH + 真实 Gateway + `adb reverse` 加载 3 条真实 BFF 会话，标准标题和工作区回退正确。
- 搜索、正确配置恢复通过；错误 pin 返回 `certificate-untrusted`，错误 Cookie 返回 `unauthenticated`。
- 无活动服务器返回 `no-active-server`；经真实 App 存储 seed 后，第二次无 adb Cookie 参数启动恢复快照成功。
- 时间线真机覆盖用户/助手/系统 notice、interrupted、cursor/hasMore、空状态、刷新、系统 Back、未知会话和非法 id；内部 record/reasoning/tool/隐藏指令不进入 UI。
- 修复 Activity 销毁在主线程关闭 TLS 连接池导致的 `NetworkOnMainThreadException`，改为取消请求后 OkHttp 后台关闭；列表/详情/配置错误页 WebView 回退通过。
- 推荐 `run-as` 私有文件 seed 并即删，adb 命令不带 Cookie；实测文件模式列表→详情成功，adbd Cookie 命中数不增加，应用日志无 Cookie。
- Native UI JVM 测试 9/9 通过；三 APK 变体构建及 release / same-package Manifest/DEX 隔离检查通过。

## 已接入仓库入口

`package.json` 新增：

```text
pnpm test:native-p0
pnpm test:native-p0-gateway
pnpm test:native-api
pnpm test:design-tokens
```

CI 的隔离测试任务已加入 `test:native-p0`、`test:native-api` 与 `test:design-tokens`。协议 fixture 集成臂在未提供 `NATIVE_P0_HOST_FIXTURE` 时明确 skip；golden、脱敏和 CLI 安全测试仍执行。`test:native-p0-gateway` 需要额外提供隔离完整 0.4 Host（`NATIVE_P0_HOST_FULL_04`），目前作为手动/专用集成门禁，不在普通 CI 中假跳过冒充通过。

## 回归验证

- `pnpm typecheck`：通过。
- `pnpm smoke`：21/21 通过。
- `android/test-cache-session.ps1`：通过。
- 协议自测：7/7 通过。
- Gateway 完整 0.4 Host 集成：1/1 通过（含只读与显式写两轮）。
- Native BFF 只读 API：9/9 通过；完整 0.4 Host live BFF 集成：1/1 通过。
- Native UI JVM 测试：9/9 通过；三变体构建与旧变体 Manifest/DEX 隔离检查通过。
- Android 17 原生列表/快照真机：搜索、错误 pin/Cookie、现有 App 存储恢复、三类时间线、空状态、返回销毁与 WebView 回退通过。
- GlassSurface JVM 单测：12/12 通过；独立 Demo 与旧 `:app` 构建均通过。
- `pnpm smoke:edge`：22/22 通过。
- `pnpm test:routes`：23/23 通过。
- `pnpm test:session`：21/21 通过。
- `pnpm test:security`：23/23 通过。
- 视觉 token 确定性检查：通过。
- `git diff --check`：通过。

## Gate 0 当前状态

| 项目 | 状态 | 说明 |
|---|---|---|
| DSH 0.3/0.4 认证、list、mux、events | 通过 | 两个完整隔离宿主版本实测 |
| 0.3/0.4 create/follow/prompt/cancel admission | 通过 | 仅隔离临时数据，显式写开关 |
| 真实模型回合与流式语义 | 通过（Suite D） | 隔离 `0.4.0-rc.1` Host + `commandcode/deepseek/deepseek-v4.1-flash`（工作区 `DSH 临时会话`）实测通过流式代码回复与真实 shell 工具执行（`02`–`04` 截图，无 `MISSING_CREDENTIAL`） |
| approval/user-questions waterfall 闭环 | fixture 通过；真实模型未触发审批 | Suite A-focus 已通过交互审批 + 4 题 Plan Review；Suite D 真实模型在 `workspace-write` 下执行 `echo DSH_REAL_TOOL_VERIFIED` 未触发弹窗（`approvalSeen: false`） |
| DSH 0.4.0-rc.1 矩阵 | 通过（有 engine warning） | 隔离安装实测；正式验收需 Node ^24.22.3 |
| Host 经 Gateway 的端到端契约 | 通过 | pairing/Origin/TLS/list/mux/follow/prompt/cancel |
| Native BFF 只读 + 显式写 + SSE/历史/审批切片 | 通过（默认关闭，写独立开关） | 假上游 20/20 + 完整 0.4 Host live；含工作区文件与 Host 设置深页；无 ack/resume/token delta；真实审批场景待验 |
| Kotlin/Compose 原生列表、丰富时间线与交互 | release/独立 debug 真机通过 | prompt/cancel、SSE、历史、工具/Thinking、审批 fixture、真实 frpc、追问与默认 launcher 已通过 |
| Web 与 Native 并发、审批一致性 | 并发同步已通过 | Suite D 经 `POST /__dsh_remote__/native/v1/sessions/:id/prompts`（HTTP 200）与 SSE 实时同步 `CONCURRENT_SYNC_OK` 并成功交接真实 `0.4.0-rc.1` WebView（3 轮 4 步同会话）；真实模型审批触发待后续有需要时单独造只读/高危命令复测 |
| Gradle/Kotlin 构建 | 通过 | 三变体实际构建 |
| 真机签名覆盖升级与 frpc 启动 | 通过 | 固定 debug 同包同证书覆盖通过；打包 frpc 0.61.1 真机可执行；平板与 AVD 真实 STCP 已通过 |
| 当前视觉 token | 通过 | 静态 Kimi 生效路径 |
| Native 视觉与官方 Harness `0.4.0-rc.1` 一致 | Kotlin-first + 直连无 BFF + 逐级返回 + 三栏缩放/二三级菜单已验收 | 在 Suites A+focus/B/C/D 基础上，已落地 Kotlin-first 根启动、直连 DSH `/api/*` + `/api/remote.mux`（含 0.4 `tool-call` 富化与 404 回退）、逐级 `BackHandler` 返回栈、官方 `columns.ts` 三栏缩放与宽度持久化（`DshTabletColumns.kt`）、静止透明拖拽胶囊、右栏扁平 `FileTree` + 全屏切换、二/三级模型与推理等级下钻菜单、`G0` 实色菜单防透字、权限/宿主设置/通知/服务器编辑中文化及凭据掩码；`--strict-literals` **46 文件 0/0/0/0**，JUnit **106/106**，DEX 隔离全为 `0`。真机 `top.d1studio.dshremote.debug`（`scratch/native-real-acceptance-20261229/`，`01`–`18`）已验证真实 `8.138.19.15`（315 会话）与 Gate 6 默认网关（`nativeApi.enabled=false` HTTP 404）**4/4**；待收口：`top.d1studio.dshremote` 正式签名包未覆盖（`DSH_RELEASE=1` 延后）、显式 WebView `04a` 会话恢复未命中且首次返回先收右栏、`通知` 页 1 处系统投递状态词 `Allowed` |
| 真实 Android 截图矩阵 | 平板全量已实测（含真实 `8.138.19.15` 与 Gate 6） | Xiaomi `25091RP04C`（API 37，2136×3200，DPR 2.2）已补齐双栏工作台、真实 STCP `frpc`、SV-03 双侧拖拽、真实软键盘 IME 抬升（`1135px`）、审批 + 4 题 Plan Review、Room 离线缓存、吊销设备/证书恢复、S13 G0/G1/G2 对比、S06 200-tick 优化前后对照、Suite D 真实模型截图，以及 2026-12-29 桌面图标冷启动真实 `8.138.19.15` 全套（`01`、`02`、`02b`、`03`、`04a`/`04b`、`05a`/`05b`、`06a`/`06b`、`07`）与 Gate 6 无 BFF 真实模型 `08-gate6-default-gw-real-model.png`（均经 `read_file` 肉眼复核） |
| Android 17 Glass G0/G1/G2 | 已集成 Native 并完成平板 S13 实测（`release` DEX 零 demo） | `:glass-core` `GlassSurface` 已接入 TopBar/Composer/Menu/Settings/悬浮回底/Toast（默认 `G0` OFF）；`GlassDemo.kt` 迁出 `:glass-core` 至 `android/glass-spike/`，`release` DEX `GlassDemoActivity=0`。Android 17 80 条消息滚动（Round 2 复测）`G0/G1/G2` 几何偏移 **0px**、`agslFailCount=0`，Light G2 `886` 帧/`0` jank/`p99 22ms`、Dark G2 `914` 帧/`0` jank/`p99 24ms`；长时热稳定/功耗/Perfetto SQL 归因与 Android 13/16 矩阵按当前范围保留后续 |

## 下一步

可继续自动推进：

1. 视觉对齐（`docs/kotlin-native-visual-alignment.md`）：**D1（保留特化层）、D2（跟进 `0.4.0-rc.1.1` / `versionCode 12060101`）与 D3（`D3-01..D3-03` 等价实现登记）均已结项**，V0/V1/V1.5/V6 与平板 Suites A+focus/B/C/D 全部实测留证。
2. WebView 同会话恢复、普通工作区文件、通知/离线/连接恢复与通用 Host 设置深页已完成；插件自定义设置、终端和 Office 保留页面级兼容岛。
3. 已实现模型/权限、附件上传、图片预览/保存、Markdown/TeX、远程目录与持久化 outbox；继续真实模型、Web/Native 并发和审批/追问一致性夹具。
4. Room 可重建读模型缓存已完成；继续插件自定义 Host 工作流，不能用通用 schema 表单冒充账户/提供方专用交互。
5. 对 GlassSurface 采集 Macrobenchmark、长时热稳定与功耗，完成 S01–S13 真机截图矩阵；短时 FPS smoke 不等于性能门禁。
6. release 默认 Native 门闩与 WebView 防回弹已通过；继续验证真实模型场景下的 Native ↔ WebView 并发与回退一致性。

需要外部条件：

- Android 13 / 16 补充设备与 TalkBack 人工朗读（用户已接受当前仅以 Android 17 平板结项）。
- 正式发布签名 `DSH_RELEASE=1`（用户已延后）及私有普通附件按 `attachmentId` 下载上游 RPC（用户已接受）。
- 隔离真实模型 E2E 已通过 Suite D（`commandcode/deepseek/deepseek-v4.1-flash`，工作区 `DSH 临时会话`，临时副本跑完即删，未写入或打印凭据）。
