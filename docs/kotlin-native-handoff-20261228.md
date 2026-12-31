# Kotlin Native 前端交接与剩余范围（2026-12-28）

> 当前结论：约定的版本化 Native BFF + Kotlin/Compose 核心工作流已经落地，核心会话操作不依赖 WebView；但还不能称为“真实模型、全 Android 版本、全视觉/性能门禁均验收完成的完整 Harness 前端”。自定义插件、终端和 Office 按约定仍可保留页面级 WebView 兼容岛。

## 1. 已实现

### 核心会话

- Native 会话列表、搜索、新建会话、远程目录浏览。
- 用户/助手/system notice、公开 Thinking、durable 工具调用与结果。
- SSE opening snapshot、append/replace、活动状态、断线重连、历史分页与去重。
- Composer、停止、一次性审批、user-questions、plan review。
- 模型/reasoning/权限目录和切换，危险权限双重确认。
- UNKNOWN outbox：原子持久化、崩溃恢复、requestId 精确对账、显式新尝试，不自动重发。

### 内容与文件

- 草稿和附件跨进程/重装恢复；SAF 多选、原始字节上传、receipt、仅附件 prompt。
- 图片预览/保存；Markdown、代码、表格、diff、链接和有界 TeX 原生渲染。
- Host 授权工作区目录浏览、普通文件分块下载与 SAF 保存，跨分片 offset/size/EOF/version 校验。
- 私有普通附件仍只显示元数据，不伪称存在按 attachmentId 下载能力。

### Host 设置与恢复

- Host 设置 namespace 目录和 `autoGenerate=true` 通用 Compose 深页。
- boolean/number/string/enum 严格编辑，expectedRevision 单次保存、409 冲突、422 Host 拒绝、UNKNOWN 不自动重试。
- secret 永不投影；复杂值和自定义插件页回退 WebView。
- no-op 保存允许同 revision，但返回字段值必须等于请求值。
- 通知、离线恢复摘要、证书不受信、设备吊销、Host 登录失效分类与恢复动作。
- MainActivity 默认 Native 门闩、WebView 同会话 selection 精确恢复与防回弹。

### 本轮完成：Room 可重建缓存

- 按连接命名空间保存权威会话列表和最近 100 条 durable 时间线。
- 单 payload 1MiB 上限，每连接最多 32 个时间线；严格复用 Native 合同解析器。
- 冷启动先显示带保存时间的只读缓存，再请求 Host；权威 snapshot 后清除 cached 状态。
- 缓存不保存 Cookie、secret、controls、审批/追问代次或 UNKNOWN outbox。
- conflated 单消费者避免 SSE 缓存写积压；缓存 I/O 不影响 Host 权威结果。
- `debugSamePackage` 继续不包含 Room/Native/Compose/OkHttp/Glass DEX。

### 本轮完成：Native 视觉补充矩阵

- API 37、1080×2424、420dpi、字号 1.0，浅色/深色各一轮，共 30 个状态。
- 覆盖 Native 列表/搜索、Markdown、Composer、模型/权限、Host 设置、审批、追问/计划审阅。
- 15/15 浅深对 XML 原文、文本和 bounds 一致；30/30 PNG 尺寸有效。
- 这只是 S03/S05/S09/S10/S11/S12 指定 Native 表面的补充，不替代原始 WebView/平板/Glass S01–S13。
- 该矩阵只证明 Native 自身浅/深稳定，**不满足**与 DeepSeek Harness 基线的视觉对齐要求，见 `docs/kotlin-native-visual-alignment.md`。

## 2. 最新验证台账

| 项目 | 结果 |
|---|---|
| TypeScript typecheck | 通过 |
| Native BFF | 20/20 |
| Android JVM | 65/65，12 suites，0 failure/error/skipped |
| 完整隔离 DSH 0.4 Host live | 1/1 |
| 最终无增量三变体构建 | 177/177 task 全执行 |
| release/debug Room DEX | 均存在 |
| debugSamePackage 禁用 DEX 包 | 0 |
| smoke / edge / routes / session / security | 21/21、22/22、23/23、21/21、23/23 |
| AVD Room 离线列表/详情与恢复 LIVE | 通过；New/Files/Send 离线关闭，AndroidRuntime 0 |
| Native 视觉补充矩阵 | 30 状态，15/15 对几何一致，敏感串 0，AndroidRuntime 0 |

Host 设置实测 40 个 namespace，其中 21 个 autoGenerate 通用页；真实写入、旧 revision 409 和原值恢复通过。真实模型仍返回 `MISSING_CREDENTIAL`，不能把 fixture admission 当成真实模型回合成功。

## 3. 尚未完成

### P0：视觉对齐（2026-12-28 新增硬性要求，目标为官方 0.4.0-rc.1）

1. 用户要求 Native 前端在视觉上与 **DeepSeek Harness 官方界面** 一致，对齐目标 **官方 0.4.0-rc.1**（tag `dsh-v0.4.0-rc.1`，commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`，来源 <https://github.com/deepseek-ai/deepseek-harness>，MIT）；这是发布门禁，不是可选优化。
2. 官方 token 真源为 `packages/client/ui-theme/src/styles/`；官方声明 token 样式表是颜色值的唯一权威、功能层只能用 `--dsw-alias-*` 语义 token 且禁止颜色字面量。必须 pin tag，禁止跟随 master（官方处于 developer preview，会有 breaking changes）。
3. 当前 Native 使用硬编码 `NativePalette` 与工程按钮/调试状态行，未消费任何 token 快照；与官方 0.4 的差距**尚未量化**（现有对比表只是相对 0.3 Kimi 的历史对照）。
4. 原 0.3.0-rc.2 + Kimi 冻结基线（`design/README.md`、`design/tokens.snapshot.json`）降级为历史参考；0.4 基线须新建独立快照并在新基线上重拍 S01–S13。
5. 待决策：**D1 已决策（2026-12-28）保留本仓库特化项**——平板中间主卡与右侧栏各自圆角矩形框、类 Kimi 设置、服务器选择器等，白名单与冲突点登记见 `docs/kotlin-native-visual-alignment.md` §2.5 与附录 A；其余视觉以官方 0.4 为准。**D2** `package.json` 的 `dshVersion`（现 `0.3.0-rc.2`）是否跟进 0.4 仍待定（本轮未改）。
6. 完整要求、五层一致性定义、Gate V（V-1、V0–V5）与工作量粗估见 `docs/kotlin-native-visual-alignment.md`。未通过 Gate V 前，不得宣称「与 DeepSeek Harness 视觉一致」。

### P0：真实行为闭环

1. 真实模型 turn、真实流式语义和回合结束。
2. 真实模型触发的审批、user-questions、plan review。
3. Web 与 Native 并发操作、审批/追问一致性。
4. 私有普通附件按 attachmentId 下载；当前受 Host 公开 RPC 缺失阻塞。

### P1：发布验收

1. 原始 S01–S13 全矩阵：
   - S01/S02/S04/S07/S08 的 WebView 手机/平板页面尚未由本轮 Native 证据覆盖。
   - S06 的 200-tick 流式、滚动回底与长时稳定性未测。
   - S13 Glass OFF/G1/G2 几何、可读性和性能组合未完成；Native 页面本身不使用 Glass。
   - 原矩阵的 IME、语音、完整工具目录、子智能体、toast、减少动效、TalkBack/字号缩放等长尾仍需逐项验收。
2. Macrobenchmark、长时热稳定、内存和真实功耗；AVD 数据不能替代真实功耗结论。
3. Android 13 与 Android 16 兼容性矩阵。
4. 正式 release 签名工作流实跑；本轮只使用 unsigned release 和 scratch-only 固定 debug 签名。

### P2：兼容与环境长尾

1. 插件账户/提供方等专用设置工作流仍可回退 WebView；不能用通用 schema 表单冒充专用交互。
2. 终端、Office 等页面级 WebView 兼容岛继续保留并做回归。
3. DSH 0.4 声明 Node `^24.22.3`，当前 `24.18.0` 仍有 engine warning。
4. `android/android/` 误生成的 Gradle project-cache 尚未清理；递归删除需用户明确确认。

## 4. 距离目标的估算

按当前约定边界——“核心工作流 Native，复杂插件/终端/Office 可页面级 WebView 回退”：

- **核心功能实现约 90%**：主要会话、内容、文件、设置、恢复和缓存路径均已实现并有 fixture/隔离 Host/AVD 证据。
- **包含真实环境与发布验收的整体完成度约 75–80%**：剩余主要是实际模型闭环、原始视觉矩阵、性能/功耗、Android 版本矩阵和正式签名，而不是再重写核心页面。
- **剩余约 20–25% 工程与验收工作量**是粗略排期估算，不是代码覆盖率；不包含等待模型凭据、上游 attachment RPC 或额外设备条件的不可控时间。
- **上述比例不包含 2026-12-28 新增的视觉对齐要求**：Native 页面与官方 DeepSeek Harness `0.4.0-rc.1` 的对齐工作尚未开始，粗估不含玻璃约 13–25 人周、含玻璃约 15–29 人周（见 `docs/kotlin-native-visual-alignment.md` §7）；0.4 与 0.3 的界面差异未知，V1 提取完成后必须重估。
- 在视觉对齐通过 Gate V 之前，**不应再对外使用“整体 75–80%”这一表述**；建议改为“功能实现约 90%、视觉对齐未开始、发布验收部分完成”。

如果目标改为“所有插件、终端、Office 也完全去 WebView”，则超出当前约定，需要重新拆分和估算，不能沿用上述比例。

## 5. 恢复工作时的建议顺序

1. 视觉对齐（目标已定为官方 `0.4.0-rc.1`；D1 已决策保留本仓库特化项）：pin tag 提取官方 token 生成新快照（V1），登记特化层白名单并实现整体开关（V1.5），接入设计系统（V0），然后做组件与页面对齐和 0.4 成对截图 diff（V2–V5）。**V2 的 0.4 Host 前置条件已经复核、不再以 D2 为硬阻塞**（`dshVersion` 非运行时门禁；`contracts/v0` 已有 0.4 Host 直连与经网关 golden），但 WebView 渲染与固定 fixture 仍需实测；D2 本身仍待定。要求与门禁见 `docs/kotlin-native-visual-alignment.md`（§5.1 为前置条件复核）。
2. 提供隔离模型凭据，先完成真实 turn、审批/追问与 Web/Native 并发一致性。
3. 做 S06 200-tick 与长列表帧统计，再决定是否需要性能修改；先测量，不先优化。
4. 补原始 WebView/平板/Glass 视觉矩阵和长时热稳定/真实功耗。
5. 准备 Android 13/16 条件并跑兼容矩阵。
6. 最后走正式 release 签名与发布验收；处理上游 attachment RPC 后再补私有普通附件下载。

## 6. 证据与工作区状态

- 总体功能与测试：`docs/kotlin-native-readonly-slice.md`
- 状态矩阵：`docs/kotlin-native-p0-status.md`
- 视觉对齐要求与门禁：`docs/kotlin-native-visual-alignment.md`
- 变更记录：`CHANGELOG.md`
- Room AVD：`scratch/native-room-cache-emulator-20261228/report.json`
- Native 视觉补充：`scratch/native-p0-visual/native-visual-report.json`
- Host 设置：`scratch/native-host-settings-verified-20261228/`、`scratch/native-host-settings-emulator-20261228/`

本轮所有临时 fixture 已停止，测试 adb reverse 已清空，AVD 夜间模式恢复 `no`，测试 App 已 force-stop。HEAD 仍为 `8b34a31`，所有工作区改动保持未提交、未推送；未触碰真实发布密钥、真实 `~/.dsh` 或 18443 真实网关。
