# Kotlin Native 接手开发必读清单

> 生成日期：2026-12-28 ｜ 分支 `kotlin` ｜ HEAD `8b34a31`
> 适用范围：接手 DSH-Remote 的 Kotlin/Compose 原生前端与 Native BFF 后续开发。
> 结论：先读「最小开工组合」就能动手；动协议 / 网关或做视觉截图基线前，再补「按主题补充」。
> 本文只做索引与红线提示，验收细则以 `docs/kotlin-native-visual-alignment.md` 为准。

## 0. 最小开工组合（只看这三个就能开工）

| 顺序 | 文件 | 作用 |
|---|---|---|
| 1 | `AGENTS.md` | 验证命令 + 仓库硬规矩 |
| 2 | `docs/kotlin-native-handoff-20261228.md` | 全局状态、阻塞、建议顺序、证据位置 |
| 3 | `docs/kotlin-native-visual-alignment.md` | 当前 P0 主线：官方 0.4 视觉对齐要求与门禁 |

## 1. 完整必读顺序（约 1–2 小时）

| 顺序 | 文件 | 为什么先看 |
|---|---|---|
| 1 | `AGENTS.md`（仓库根） | 验证命令 + 硬规矩：`mobile-web.js` 改动必须 `cp` 到 `android/app/src/main/res/raw/mobile.js` 且逐字节一致；`dsh_sw.js` 禁手改（由 `node android/sync-sw-asset.mjs` 渲染）；工作区 CRLF（`android/build.ps1` 为带 BOM 的 UTF-8）；版本号只能 `pnpm ver:bump`；测试自起网关不动 18443 与真实 `~/.dsh-remote`；性能先量后改 |
| 2 | `docs/kotlin-native-handoff-20261228.md` | 一页看全局：已实现 / 最新验证台账 / 尚未完成（P0 视觉对齐、P0 真实行为闭环、P1 发布验收、P2 长尾）/ 建议顺序 / 证据与工作区状态。**先看这个再进任何代码** |
| 3 | `docs/kotlin-native-visual-alignment.md` | **当前 P0 主线**：官方 `0.4.0-rc.1` 来源与硬指标、保留特化层 SV-01–SV-06、Gate V（V-1 / V0 / V1 / V1.5 / V2–V6）、§5.1 V2 前置条件复核、待决策 D1–D3、附录 A 偏差登记、附录 B 验证命令 |
| 4 | `docs/kotlin-native-p0-status.md` | Gate 0 状态矩阵：哪一行未通过、为什么 |
| 5 | `docs/kotlin-native-rewrite-plan.md` | 长期路线与**边界**：§3 范围与「一致」定义、§9 Phase、Phase 2.5（视觉对齐插入点） |
| 6 | `design/README.md` | S01–S13 截图矩阵与验收口径。**注意 §1 / §6：0.3.0-rc.2 + Kimi 已降级为历史参考，不再是对齐目标** |
| 7 | `docs/kotlin-native-readonly-slice.md` | 已实现原生切片、构建 / 签名 / 安装验证方式 |
| 8 | `docs/native-api-v1.md` + `contracts/v1/README.md` + `contracts/v0/README.md` | Native BFF API v1 契约、v0 协议事实、隔离探针与 golden 口径 |
| 9 | `CHANGELOG.md`「待发布」段 | 本轮变更与口径（视觉对齐硬性要求、D1 决策、V2 前置条件复核） |
| 10 | 全局 `~/.config/opencode/AGENTS.md` | 破坏性操作 / PowerShell 红线：禁用 `$home` 等保留变量、禁止未校验递归删除、备份优先、删除须用户明确确认 |

## 2. 按主题补充（按需）

| 主题 | 文件 |
|---|---|
| 网关架构与安全模型 | `docs/architecture.md` |
| 版本号与发布流程 | `docs/versioning.md`、`docs/review-fix-plan.md` |
| 边缘部署 / frp | `docs/edge-deployment.md`、`docs/vps-frps-setup.md` |
| 真实 frpc 远程验证 | `docs/native-real-frpc-verification.md` |
| 设备分级 | `docs/plan-android-device-class-0.2.0-rc.2.md` |
| 插件安装 | `docs/plugin-install.md` |
| 历史评审 | `docs/review-2026-12-15.md` |

## 3. 代码入口地图

| 主题 | 位置 |
|---|---|
| Native UI（33 个文件） | `android/app/src/main/kotlin/com/xiufeigo/dshremote/nativeui/` |
| ├ 会话列表主屏（最大，约 56 KB） | `NativeSessionsScreen.kt` |
| ├ 时间线 / 状态 | `NativeTimelineViewModel.kt`、`NativeSessionsViewModel.kt`、`NativeSettingsViewModel.kt` |
| ├ 协议与网络 | `NativeApiClient.kt`、`NativeContractParser.kt`、`NativeModels.kt`、`NativeWireEncoding.kt` |
| ├ 内容渲染 | `NativeMarkdown.kt`、`NativeMarkdownView.kt`、`NativeTex*.kt`、`NativeImageAttachmentView.kt` |
| ├ 设置与 Host 设置 | `NativeSettingsScreen.kt`、`NativeHostSettingsScreen.kt`、`NativeHostSettings.kt` |
| ├ 缓存与恢复 | `NativeReadCache.kt`、`NativeRoomReadCache.kt`、`NativeLocalRecoveryInspector.kt`、`NativeExistingSessionResolver.kt` |
| └ 其它 | `NativeComposerStore.kt`、`NativeNotificationController.kt`、`NativeNotificationPreferences.kt`、`NativeWorkspaceFilesScreen.kt`、`NativeWorkspaceFileDownloader.kt`、`NativeFixtureSessionStore.kt`、`NativeConnectionIntentResolver.kt`、`NativeConnectionIssue.kt`、`NativeSessionDetailActivity.kt`、`NativeSessionsActivity.kt`、`NativeSettingsActivity.kt` |
| Native 启动桥（Java） | `android/app/src/main/java/com/xiufeigo/dshremote/`：`MainActivity.java`、`NativeLaunchBridge.java`、`NativeLaunchGate.java`、`NativeSessionRestore.java` |
| Android 构建 | `android/build.ps1`（默认委托 Gradle/AGP，`-LegacyManual` 仅紧急回退）、`android/build-gradle-spike.ps1`、`android/gradle.properties`、`android/settings.gradle.kts`、`android/build.gradle.kts`、`android/app/build.gradle.kts`、`android/ensure-frpc.mjs` |
| 玻璃（仅 PoC，Native 页面未接入） | `android/glass-core/`、`android/glass-spike/`、`android/GLASS-SPIKE.md`、`android/GRADLE-SPIKE.md` |
| 网关 Native BFF | `packages/gateway/src/native-api.ts`（新，未入库）、`packages/gateway/src/server.ts`、`packages/gateway/src/config.ts` |
| **特化层真源（WebView 侧）** | `packages/gateway/assets/mobile-web.js`（`KIMI_CSS`：SV-01 `6412–6424`、SV-02 `6431–6457`、SV-04 `6466–6470`、SV-03 `6471–6486`、SV-05 `6701–6822`）、`android/app/src/main/res/raw/server_picker.js`（SV-06）、`packages/gateway/src/pwa.ts` |
| 设计快照与提取器 | `design/tokens.snapshot.json`（0.3 + Kimi 历史，**勿覆盖**）、`scripts/extract-design-tokens.mjs` |
| Native / 协议脚本 | `scripts/native-p0-probe.mjs`、`native-p0-gateway.mjs`、`native-p0-gateway.test.mjs`、`native-p0-lib.mjs`、`native-p0-selftest.mjs`、`test-native-api.mjs`、`native-android-fixture.mjs`、`native-android-real-frpc-fixture.mjs` |
| 视觉 / WebView 测试脚本 | `scripts/test-kimi-ui.mjs`、`test-official-host.mjs`、`test-official-shell.mjs`、`test-mobile-chrome.mjs` |

## 4. 验证命令

```powershell
# 通用（与 CI 一致）
pnpm typecheck
pnpm smoke
pnpm smoke:edge
pnpm test:routes
pnpm test:lock
pnpm test:frp
pnpm test:visitor
pnpm test:session
pnpm test:fixes
pnpm test:perf
pnpm test:desktop
pnpm test:security

# Native / 设计
pnpm test:design-tokens      # scripts/extract-design-tokens.mjs --check
pnpm test:native-p0
pnpm test:native-p0-gateway
pnpm test:native-api

# 需要本机 Chrome
pnpm test:mobile
pnpm test:official-shell
pnpm test:terminal

# 需要 frp 二进制（~/.dsh-remote/vendor/frp）
pnpm smoke:edge:frp
pnpm smoke:dual:frp

# 需要 18443 上有真网关，没有则自动跳过
pnpm test:device

# 其余
pnpm test:client
pnpm test:plugin
node --test scripts/test-ws-keepalive.mjs
node scripts/test-resume-recovery.mjs

# Android
android/build.ps1
```

## 5. 红线（接手必须知道）

- **禁止任何绕行与冒充验收**：禁止仅凭隔离夹具、开启默认关闭的实验开关（如 `nativeApi.enabled=true`）、或用 `adb am start` 绕过桌面图标启动链路就宣称真机验收通过。
- **禁止静态脚本替代肉眼审稿**：`--strict-literals`、XML 坐标脚本、单测通过数都不能替代肉眼审稿；凡 UI 改动必须截取真机实际截图，与官方 `0.4.0-rc.1` 基线逐屏肉眼比对（布局、中文文案、矢量图标、空态、错误态、按钮显隐与交互）。
- **硬性完成门禁（4 条全部满足前，禁止宣称「做完了 / 全部验证通过」，只能如实汇报已完成阶段 + 未完成项清单）**：
  1. 从设备桌面图标冷启动直接进入 Kotlin 原生界面（零 WebView 启动）；
  2. 连接用户真实已配置服务器（含未开启实验 `nativeApi` BFF 的既有网关），正常加载会话列表、打开真实会话与实时消息流，无 404 死胡同；
  3. 在主界面按系统返回键退回桌面，再从桌面图标或最近任务重开，依然停留在 Kotlin 原生界面，绝不掉回 WebView；
  4. 全部关键真机截图经肉眼对照官方 `0.4.0-rc.1` 复核无工程原型硬伤（无重复报错卡、无空闲态常亮停止钮、无裸工程状态字、图标与中文文案完整）。

- 未通过 Gate V **不得宣称「与 DeepSeek Harness 视觉一致」**；不得用「Native 自身浅深一致」替代基线对照；**不要再用「整体 75–80%」口径**（改用「功能实现约 90%、视觉对齐未开始、发布验收部分完成」）。
- 官方对齐目标必须 **pin `dsh-v0.4.0-rc.1` / commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`**，禁止跟随 master（官方处于 developer preview，会有 breaking changes）。
- **不得覆盖** `design/tokens.snapshot.json`；0.4 另建独立快照（建议 `design/tokens.official-dsh-0.4.0-rc.1.snapshot.json`），并保持确定性 `--check`。
- 特化层**白名单制**（仅 SV-01–SV-06）、必须可整体开关、Native 与 WebView 必须应用同一层；新增特化必须先登记并 review；**未登记差异一律按缺陷处理**。
- 特化层内优先用官方 `--dsw-*` / `--dsh-*`，自有 `--dshr-*` 只作 fallback；不得绕过官方「功能层禁止颜色字面量」（`#e11d48` 需登记为例外或映射官方语义状态色）。
- 兼容岛边界不变：插件 / 终端 / Office 仍走页面级 WebView。
- 不要动 18443 与真实 `~/.dsh` / `~/.dsh-remote`；不要碰发布密钥。
- 版本号只能用 `pnpm ver:bump`；变更记在 `CHANGELOG.md` 顶部「待发布」段。
- 行尾：`docs/kotlin-native-*.md` 为 LF；`design/README.md` 与 `CHANGELOG.md` 为 CRLF，编辑保持原行尾。

## 6. 当前工作区状态（动手前先看）

- 分支 `kotlin`，HEAD `8b34a31`；**所有改动未提交、未推送**。
- **12 个已跟踪文件被修改**：`.github/workflows/android.yml`、`.github/workflows/ci.yml`、`.github/workflows/release.yml`、`.gitignore`、`AGENTS.md`、`CHANGELOG.md`、`android/app/src/main/AndroidManifest.xml`、`android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java`、`android/build.ps1`、`package.json`、`packages/gateway/src/config.ts`、`packages/gateway/src/server.ts`。
- **37 个未跟踪条目**，含整个 `android/app/src/main/kotlin/`（nativeui）、`contracts/`、`design/`、`docs/kotlin-native-*.md`、`docs/native-api-v1.md`、`docs/native-real-frpc-verification.md`、`packages/gateway/src/native-api.ts`、`android/glass-core/`、`android/glass-spike/`、gradle 配置，以及 `scripts/extract-design-tokens.mjs`、`scripts/native-p0-*.mjs`、`scripts/test-native-api.mjs`、`scripts/native-android-*.mjs`。
- 建议接手第一件事：**先决定是否提交 / 如何切分**，否则后续 diff 无法归因。
- `android/android/` 是误生成的 Gradle project-cache，递归删除需用户明确确认。

## 7. 已知坑与阻塞

| 项 | 说明 |
|---|---|
| Node 版本 | 本机 `24.18.0`，官方 0.4 要求 `^24.22.3 \|\| >=26.13.1` → 只读官方源码 CSS/TS，不构建官方包 |
| 官方仓库体积 | 约 533 MB / 32,926 commits → 只 `git clone --depth 1 --branch dsh-v0.4.0-rc.1` 到 `scratch/` 或临时目录，不入库 |
| 假 0.4 证据 | `scratch/rc1-audit/*.tgz` 实测为 `0.1.2-rc.1`，**不可当 0.4 证据** |
| 真实模型 | 仍返回 `MISSING_CREDENTIAL`；不能把 fixture admission 当成真实模型回合成功 |
| 私有附件 | 按 attachmentId 下载受上游公开 RPC 缺失阻塞 |
| 设备 / 签名 | Android 13 与 Android 16 兼容矩阵未做；正式 release 签名工作流未实跑（本轮只有 unsigned release 与 scratch-only 固定 debug 签名） |
| 与 0.4 的差距 | **尚未量化**，必须先做 V1 提取；工作量粗估（不含玻璃 13–25 人周）只作下限，V1 后重估 |
| 兼容岛回归 | 终端 / Office 等页面级 WebView 需继续回归 |

## 8. V2 的 0.4 Host 前置条件（2026-12-28 已复核）

- 原口径「D2（`dshVersion` 是否跟进 0.4）未定前不得进入 V2」**已修正**，详见 `docs/kotlin-native-visual-alignment.md` §5.1。
- 依据：`contracts/v0/README.md` §3.1 / §3.6 与 `contracts/v0/golden/dsh-0.4.0-rc.1-*`（2026-12-27）证明隔离临时 `DSH_HOME` 下的完整 `@deepseek-ai/dsh@0.4.0-rc.1` CLI Host（`--profile web`）已跑通只读与显式写探针，并已与本仓库 `GatewayServer` 组合验证；`dshVersion` 全仓只在版本记账（`scripts/version.mjs`、`docs/versioning.md`）、快照元数据（`scripts/extract-design-tokens.mjs`）与 `scripts/test-version.mjs` 使用，**网关运行时无版本门禁**。
- 因此 **V2 不再以 D2 为硬阻塞**；但仍需实测确认：官方 0.4 web UI 在 WebView 中加载并叠加特化层能否正常渲染（现有证据是协议探针，不等于已有截图基线）；V2 fixture 必须用可复现固定内容，真实模型仍 `MISSING_CREDENTIAL`。
- **D2 仍待决策**：影响版本记账、fixture、CI 与长期兼容矩阵。

## 9. 待决策

| 编号 | 决策 | 状态 |
|---|---|---|
| D1 | 本仓库 Kimi 覆盖层如何处置 | **已决策（2026-12-28）**：官方 0.4 为底 + 保留特化层 SV-01–SV-06（平板中间主卡 / 右侧栏各自圆角矩形框、类 Kimi 设置、服务器选择器） |
| D2 | `package.json` 的 `dshVersion`（现 `0.3.0-rc.2`）是否跟进 `0.4.0-rc.1` | **待定**（本轮未改；牵动版本记账、fixture、CI、长期兼容矩阵；**不再作为 V2 硬阻塞**，见 §8） |
| D3 | superellipse 圆角 / 0.5px 发丝线 / 菜单 `backdrop-filter` 等无 Compose 直接等价的官方特性 | 默认接受「等价实现 + 逐条登记偏差」，**待确认** |

## 10. 建议开工顺序

1. 先定 D2、确认 D3（不阻塞 V0 / V1 / V1.5；V2 前置条件见 §8）。
2. V1：pin tag 浅克隆官方源 → 提取 `packages/client/ui-theme/src/styles/` 与 `packages/client/ui-*` → 生成新快照并做确定性 `--check`。
3. V1.5：把 SV-01–SV-06 落进附录 A 登记表，实现特化层整体开关。
4. V0：新增 designsystem 模块消费 0.4 快照；静态检查禁止 `nativeui` 业务文件硬编码色值与视觉尺寸字面量。
5. V2–V5：用「临时隔离 0.4 Host + 本仓库网关」采集 WebView 基线与 Native 成对截图（0.4 基线上重拍 S01–S13），做几何 / 文本 diff、交互可访问性与皮肤连续性；最后评估 V6 玻璃。
6. 并行推进：隔离模型凭据 → 真实 turn / 审批 / 追问 / Web-Native 并发一致性；S06 200-tick 与长列表帧统计（先测量，不先优化）。
