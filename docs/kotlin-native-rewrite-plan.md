# Kotlin 原生 Android 重构：可行性与实施路线

> 日期：2026-12-27  
> 分支：`kotlin`  
> 调研方式：20 个只读 subagent，模型均为 `commandcode/deepseek/deepseek-v4.1-flash`。  
> 目标设备：Android 17；完整液态玻璃效果以其为主要验收环境。  
> 本文是综合后的决策建议，不是 20 份报告的简单汇总。

## 1. 执行结论

**有条件可行，建议立项，但不建议直接大规模重写所有页面。**

推荐产品终点：

- 核心连接、服务器管理、会话列表、聊天、Composer、常见工具卡、审批/追问、常用设置和远程目录选择由 Kotlin + Compose 原生实现。
- 视觉以当前 Android 实际界面为基线：**官方 DeepSeek Harness + 当前生效的 Kimi 增强**，不是 `mobile-web.js` 文件头描述的旧悬浮鲸鱼界面。
- Android 17 上加入完整原生液态玻璃：真实背景采样、模糊、边缘折射、动态高光，必要时加入色散。
- 任意第三方插件 React UI、交互终端、Office/Excel/HTML 等重内容保留**页面级 WebView 兼容岛**；不做“每个代码块/公式一个 WebView”。
- Gateway 保留成熟传输与安全核心，新增版本化 Native API/BFF，隔离 DSH 私有协议和版本漂移。
- 现有 WebView 路径长期作为兼容与回退平面，不在核心原生功能完成前删除。

需要明确两个边界：

1. **核心体验原生且高保真，可行；“任意插件和全部重内容都永久 100% 原生一致”没有封闭工作量边界。**
2. 现有仓库已有 Rust 原生客户端和 DSH wire 实证，不是从零逆向；但主要协议证据来自 0.2.x，不能直接当成当前 0.3/0.4 的完整契约。

## 2. 调研后确认的关键事实

### 2.1 当前界面基线

- Android 壳写入 `chrome:false, ui:'kimi'`：`android/app/src/main/java/top/d1studio/dshremote/MainActivity.java:5395-5399`。
- 因此当前 APK 使用官方 DSH Web 内容，加上 Kimi 皮肤、设置全屏化、平板卡片、右栏与手势适配：`packages/gateway/assets/mobile-web.js:3054-3092,6242-6288,6290-7454`。
- 浏览器/Edge 的窄屏悬浮鲸鱼、圆角抽屉是另一条路径，不应误当成 Android 当前界面。
- 官方 UI 由大量 `@deepseek-ai/dsh-client-ui-*` 模块和 slot 组成；本仓库并不拥有完整官方界面源码与渲染实现。
- 仓库目标是 DSH `0.3.0-rc.2`；本机安装态只读检查为 `0.4.0-rc.1`。两者应分别建立契约与视觉基线。

### 2.2 数据面不是普通 REST

- 主实时通道是 `/api/remote.mux` 多路复用 WebSocket；RPC、全局 `$events`、`session/follow`、快照和事件共同组成状态投影。
- Gateway 当前只做认证后的原始字节代理，不解析会话协议：`packages/gateway/src/ws.ts:28-70`、`packages/gateway/src/proxy.ts:952-1013`。
- 桌面插件负责拉起 Gateway 和传递 DSH 启动令牌，不提供会话业务 API；核心原生改造不需要重写插件。
- 可参考资料：
  - `scratch/dsh-desktop-rune-native/docs/upstream-sync/wire-facts.md`
  - `scratch/dsh-desktop-rune-native/rune/crates/dsh-wire/`
  - `scratch/dsh-desktop-rune-native/rune/crates/dsh-session/`
  - `scratch/research-android-native-fe/`

### 2.3 流式与恢复不能凭想象实现

已观察到的旧版行为包括：

- mux 没有通用应用层 ACK/resume 游标；断线后重开 `$events` 和 `session/follow`，以 opening snapshot 重建权威状态。
- 某些版本没有真正的逐 token wire delta，而是完整 `assistant/message` 携带 `stream[]` 重放时间线。
- 其他前端资料又存在 `assistant/live-chunk`，说明不同版本/路径的流式语义可能不同。

因此：

- 必须在当前 DSH 0.3/0.4 上重新实测。
- Native API 同时支持真实 delta、完整消息落定和可选本地时间线回放。
- **没有真实 delta 时，不得把客户端打字机动画宣称为服务端实时 token 流。**
- 审批/追问在重连后的重放语义，报告间存在证据冲突；以当前版本实测为准。旧连接的 `eventId` 在重新确认前一律不可操作。

### 2.4 现有 Android 壳能力不能随 Java UI 一起删除

必须保留等价行为：

- frpc 子进程、VisitorFleet、打洞/中转策略和端口分配。
- `specialUse` 前台服务，以及会话挂载时的防冻结保活。
- 按 profile/地址隔离的证书 pin、TOFU/CHANGED 语义。
- 设备 Cookie、宿主 Cookie 隔离、同源 Origin 与 admin 三重门。
- 文件选择器 OEM 兜底、私有 ContentProvider、麦克风权限边界。
- 配置迁移、服务器无缝切换、生命周期、返回优先级、系统栏和 IME。
- WebView 回退路径所需的 `mobile.js` / `dsh_sw.js` 单一源与缓存行为。

## 3. 范围与“界面一致”的操作定义

### 3.1 首批原生核心范围

1. 欢迎页、连接设置、服务器列表与编辑、证书/配对/登录流程。
2. 工作区/会话列表、搜索、选择、新建、常用行操作。
3. 会话头部、对话页、基础轨迹入口、连接状态。
4. 用户/助手消息、思考折叠、常用 Markdown、代码、表格、链接、图片、基础 diff。
5. 通用工具行及高频专用卡：shell、read、write/edit、grep/glob、web、todo、图片等。
6. Composer：草稿、附件、发送/停止、模型/权限、常见菜单。
7. 审批、用户追问、计划审阅和风险确认。
8. 常用设置、远程目录选择、上传/下载、通知与系统返回。

### 3.2 页面级兼容岛

以下能力不阻塞核心原生发布：

- 任意第三方插件 React/slot UI、Action Card 自定义 body。
- xterm 交互终端。
- Office/Excel/HTML 等复杂预览。
- 内嵌浏览器及高度定制化插件面板。
- 尚未实现等价原生渲染器的复杂数学/轨迹/实验视图。

兼容岛必须是整页或整面板，不做碎片化多 WebView。若核心页面遇到不支持的内容，应明确显示“使用兼容视图打开”，不能静默丢失内容。

### 3.3 一致性验收

“完全一致”拆成可测条件：

- 冻结当前 Android Harness + Kimi 的设计 token、页面矩阵和交互矩阵。
- 手机/平板、浅/深色、关键弹层、设置、空态、流式、长消息均建立基准截图。
- 玻璃关闭时，布局、字号、间距、圆角、图标和交互与基线一致。
- 玻璃开启时，只改变材质和装饰，关键几何变化目标为 0，容差不超过既定 1px 门禁。
- 截图之外还验收：命中区域、手势、IME、返回顺序、文本选择、TalkBack、字号和减弱动效。
- 任意第三方插件不在“固定原生页面全部一致”的承诺范围内，走兼容岛。

**2026-12-28 追加（硬性要求，同日改目标到官方 0.4.0-rc.1）**：用户要求 Native 前端在视觉上与 **DeepSeek Harness 官方界面** 一致，对齐目标为官方 `0.4.0-rc.1`（tag `dsh-v0.4.0-rc.1`，commit `a27af8b2726eccfcbdbffc1c79b5100248bb81bc`，<https://github.com/deepseek-ai/deepseek-harness>，MIT）。官方 token 真源是 `packages/client/ui-theme/src/styles/`，官方声明 token 样式表是颜色值的唯一权威、功能层只能用 `--dsw-alias-*` 语义 token 且禁止颜色字面量；必须 pin tag，禁止跟随 master（官方处于 developer preview）。上述条件实例化为 Gate V（V-1、V0–V5）：官方源提取与新快照、设计系统消费 0.4 快照、0.4 WebView 基线与 Native 成对截图、几何/文本 diff、交互与可访问性、Native ↔ WebView 皮肤连续性。要求、现状差距、待决策 D1–D3 与工作量粗估见 `docs/kotlin-native-visual-alignment.md`；未通过 Gate V 前不得宣称与 Harness 视觉一致。**D1 已决策（2026-12-28）**：对齐基线 = 官方 0.4 层 **+ 保留的本仓库特化层**（平板中间主卡与右侧栏各自圆角矩形框、类 Kimi 设置、服务器选择器）；特化层必须白名单登记、可整体开关、与官方的冲突点逐条登记，且 Native 与 WebView 必须应用同一特化层。D2（`dshVersion` 是否跟进 0.4）仍待定。

## 4. 推荐总体架构

```text
Kotlin / Compose Android
  ├─ 原生核心 UI + GlassSurface
  ├─ Room/DataStore/Keystore
  ├─ OkHttp + Flow + 原生 outbox
  ├─ frpc / TunnelService / CertPin
  └─ 页面级 WebView 兼容岛
                 │ HTTPS + SSE/REST（首期）
                 ▼
现有 Gateway 基座（保留）
  TLS / frp / 设备认证 / 限流 / 审计 / Web 反代
                 │
       新增 Native API / BFF 平面
       /__dsh_remote__/native/v1/*
        ├─ hello / capabilities
        ├─ sessions / snapshots / mutations
        ├─ SSE events + Native cursor/epoch
        ├─ fs / uploads / downloads
        └─ feature flags / fallback
                 │
       DSH Adapter（唯一了解私有协议处）
       remote.mux / RPC / $events / follow
                 ▼
             DSH Host

现有 Web/PWA/WebView 平面继续原样工作
```

### 4.1 为什么推荐 BFF，而不是让 APK 长期直接绑定私有 wire

直接连接 wire 适合协议探针和最小 PoC，但长期会把以下成本全部放进 APK：

- DSH 小版本协议漂移。
- 2 秒级上游心跳和后台冻结问题。
- 事件去重、快照替换、插件事件和附件协议。
- 每个 Android 版本都要同步追赶上游协议。

BFF 的收益：

- Android 只依赖项目自有版本化契约。
- PC 端维持上游连接和心跳，手机断开后可用短窗口 cursor 恢复或重新同步。
- 可做内容归一化、增量合批、大输出摘要、能力协商与自动回退。
- Web 与 Native 可共用认证基座而互不影响默认路径。

代价是必须验证 Web 与 Native 并发连接、审批一致性和 Adapter 维护成本。因此 BFF 是推荐路线，但仍需通过 Gate 0，而不是无条件重写服务端。

### 4.2 服务端保留与新增

保留：

- Node 24 + TypeScript 无构建运行方式。
- `proxy.ts` HTTP/WS 反代、证书、PROXY v2、frp、静态缓存。
- `auth.ts` / `store.ts` / `session.ts` / `peer-device.ts`。
- `mobile-web.js`、`dir-picker.js`、PWA 和插件设置卡。
- 现有 `/health`、`/login`、`/pair`、`/fs/*` 契约。

新增建议模块：

- `packages/gateway/src/native-api/`：版本化路由、错误信封、能力协商。
- `packages/gateway/src/upstream-dsh/`：当前 DSH 协议适配器。
- `packages/gateway/src/events/`：有界 Hub、Native epoch/cursor、慢消费者处理。
- `packages/gateway/contracts/v1/`：JSON Schema 和 golden fixtures，Node/Kotlin 共用。

首期采用 REST + SSE，避免立即修改 `ws.ts` 对 `/__dsh_remote__/` 升级请求的拒绝逻辑。Native 自有 ring buffer/cursor 是 BFF 新能力，不得误认为 DSH 上游已有 resume 承诺。

### 4.3 认证策略

第一阶段直接复用：

- `dr_device_<instanceId>` Cookie。
- OkHttp CookieJar，按 server/profile 隔离。
- 非 GET 与 WS 的同源 `Origin`。
- 现有设备吊销、密钥轮换和限流语义。

不为了“原生方便”第一阶段就增加 Bearer 旁路或放宽 Origin。确有需要时另做安全评审。登录/配对请求禁止无条件自动重试，避免触发全局锁定。

## 5. Android 目标结构

建议 Gradle 多模块，新增代码以 Kotlin 为主：

```text
android/
├─ app/
├─ core/
│  ├─ model/          # 纯 Kotlin 领域模型与状态机
│  ├─ contract/       # Native API DTO、事件与未知类型保底
│  ├─ data/           # Room、DataStore、Keystore、草稿/outbox
│  ├─ network/        # OkHttp、pin、Cookie、SSE、重试、取消
│  └─ designsystem/   # DSH token、图标、排版、动效、GlassSurface
├─ tunnel/            # frpc、FGS、VisitorFleet、TunnelPath
├─ feature/
│  ├─ connect/
│  ├─ session/
│  ├─ settings/
│  └─ webisland/
└─ benchmarks/
```

架构原则：

- UDF：`StateFlow<UiState>` + 纯 reducer + 一次性 Effects。
- 协程/Flow 取代 Handler/Executor 轮询和分散静态回调。
- 连接、配置切换和会话订阅使用 generation/epoch 丢弃迟到结果。
- Compose 优先；View 岛只在实测证明文本选择、IME 或复杂渲染明显更优时引入。
- DI 可先用小型 `AppContainer`，模块稳定后再决定是否引入 Hilt，不把 DI 框架当成关键路径。
- 未知事件和未知字段必须可保留/忽略，不能导致整个会话解析失败。

## 6. 状态、发送与缓存不变量

### 6.1 权威源

- DSH Host：会话、消息、运行态、队列、审批、设置等服务端事实。
- Android 本地：服务器配置、凭据、证书 pin、UI 偏好、草稿、待发送提交。
- Room 中的会话数据只是带 `verified/syncedAt` 的可重建读模型缓存。

### 6.2 同步

- 未完成 baseline 前不应用 delta。
- 使用服务端 seq/cursor，不按本地时间排序。
- snapshot/窗口替换事务化；gap 时修复或重新拉取，不猜补。
- 进程重启后旧 transport generation 和交互句柄失效。
- BFF epoch 改变或 Native cursor 过期时执行 resync。

### 6.3 草稿与 outbox

- 草稿按 `(serverId, sessionId)` 持久化，服务端快照不得覆盖。
- 点发送时，在同一 SQLite 事务中写 outbox 并清草稿。
- 每次提交使用稳定 `clientRequestId`，与服务端 requestId/rpcId 对账。
- 断线/超时后的 `UNKNOWN` 提交先同步对账，**不得直接自动重发**。
- queue/steer 依赖发送时运行态，进程恢复后不得盲目重放。
- 审批/追问只有当前连接重新确认仍 pending 后才可回答。

## 7. Android 17 液态玻璃方案

### 7.1 主路径

Android 17 已具备完整 AGSL 能力，主路径不受旧 API 限制：

- 统一 `GlassSurface` API，业务页面不各自拼模糊和渐变。
- 真实背景 source 采样 + blur。
- AGSL `RuntimeShader` 实现边缘 SDF 折射、可选色散、Fresnel/动态高光。
- 按压、焦点和手势只更新 shader uniform/绘制阶段状态，避免每帧重组和对象分配。
- 顶栏、Composer、抽屉、设置卡片、对话框和连接浮层优先。
- 不给每条消息、每个代码块或长列表 item 各建玻璃层。

### 7.2 技术验证

并行做小规模 A/B：

1. 共享 source 离屏采样 + AGSL。
2. Haze Glass 作为工程参照或候选实现。
3. 若设备明确为 Android 17 QPR2 / API 37.2，再测平台 `BackdropRenderEffect`。

不预设新平台 API 一定更快，也不让 Compose alpha API 成为唯一生产依赖。主效果不依赖提高 minSdk；API 37.2 PoC 可单独处理 compileSdk。

### 7.3 三档性能实验

- `G0`：无玻璃，测原生 UI 本身。
- `G1`：静态模糊/高光。
- `G2`：完整动态折射与高光。

只有在 G2 通过帧率、内存、功耗和可读性门禁后才默认启用完整效果；否则按表面降为 G1。保留“纯色/减弱动效”开关，但旧 Android 版本适配不再阻塞主线。

## 8. 构建与发布迁移

先把 Java 手工构建迁到标准 Gradle/AGP，再逐步增加 Kotlin/Compose 业务代码。

必须保持：

- `compileSdk 36 / minSdk 24 / targetSdk 35` 作为当前迁移基线，不和 UI 重写同时升 targetSdk。
- JDK 17/21 运行 Gradle；CI 当前已为 JDK 17。
- 同包名、同签名，debug 变体也不能意外改用默认 `debug.keystore`。
- `build.ps1` 作为薄包装器，保留 `-Debug` / `-DebugSamePackage`、`android/dist` 输出名和发布入口。
- `libfrpc.so` 使用 `packaging.jniLibs.useLegacyPackaging = true`，验证安装后仍可从 `nativeLibraryDir` 执行。
- `mobile-web.js → res/raw/mobile.js` 字节同步和 `dsh_sw.js` 生成任务继续有效。
- `scripts/version.mjs` 仍是版本真源。
- 旧 APK → 新 APK 覆盖升级、数据迁移和签名连续性进入发布门禁。

大量现有测试直接扫描或抽取 Java 源码，必须逐步替换为行为测试，不能通过删除测试来“迁移完成”。

## 9. 分阶段实施路线与决策门

### Phase 0：协议、视觉、构建和玻璃验证（约 2–4 人周）

不写大规模业务 UI。

交付：

1. 对当前 DSH 0.3/0.4 建立真实协议夹具：列表、打开、follow、prompt、cancel、审批、追问、重连、附件。
2. 验证 Web 与 Native/Adapter 同时在线，不互踢、不丢审批、不重复执行。
3. Node BFF 最小探针完成只读快照 + 一次真实写入闭环。
4. Gradle/AGP 最小工程产出可签名、可升级、可运行 frpc 的 APK。
5. 冻结当前 Harness + Kimi 视觉基线和 token。
6. Android 17 上跑一个 GlassSurface 的 G0/G1/G2 初步性能对比。

**Gate 0 通过条件**：最小读写闭环可重复，关键协议不依赖 DOM/隐藏 WebView，构建与 frpc 升级链不断。未通过则停止大规模原生内容投入，只保留 Kotlin 壳路线。

### Phase 1：BFF + 原生只读垂直切片（约 6–10 人周）

- Native v1 hello/session/snapshot/SSE、能力协商和默认关闭的灰度开关。
- 原生认证、证书、隧道、会话列表、只读时间线。
- Room 缓存、断线 epoch/resync、WebView 一键回退。
- 常用 Markdown/代码/工具行开始建立原生渲染组件。

**Gate 1**：真实隧道下无需 WebView 完成列表与只读会话；重复运行无漏帧、重复、乱序；旧 Web 测试全绿。

### Phase 2：核心写路径与交互（约 10–18 人周）

- prompt、cancel、审批、追问、模型/权限、常用会话操作。
- 草稿/outbox、附件上传、原生安全下载、通知。
- 手机/平板布局、IME、预测性返回、可访问性。
- 液态玻璃逐表面接入并做性能 A/B。

**Gate 2**：真实写操作与断线测试无重复提交、无丢审批；回退 WebView 不需重新配对；核心性能不劣于冻结基线的约定预算。

### Phase 2.5：视觉对齐与设计系统接入（2026-12-28 追加，目标官方 `0.4.0-rc.1`，约 13–25 人周，不含玻璃）

- D1 已决策：保留本仓库特化层（白名单见 `docs/kotlin-native-visual-alignment.md` §2.5 与附录 A），需实现整体开关并登记与官方的冲突点；D2（`dshVersion` 是否跟进 0.4）仍待定，但经复核**不再作为成对截图门禁的硬阻塞**（见 `docs/kotlin-native-visual-alignment.md` §5.1）。
- 实现保留的特化层：平板中间主卡 / 右侧栏圆角矩形框（14px 圆角 + 1px 边框 + 8px inset 让位 + dock 220ms）、类 Kimi 全屏设置（`inset-top+64px`、680/720px、52px 行高、14.5px 字号）、服务器选择器；特化层内优先使用官方 `--dsw-*` token。
- pin `dsh-v0.4.0-rc.1`（commit `a27af8b2…`）浅克隆官方源，从 `packages/client/ui-theme/src/styles/` 与 `packages/client/ui-*` 提取 `--dsw-*` / `--dsh-*` 真值与关键组件几何，生成**独立新快照**（不覆盖 `design/tokens.snapshot.json`），并用 0.4 产物或真机复核。
- 新增 designsystem 模块，把 0.4 官方快照映射为 Compose Color / Shape / Typography / 间距 / 动效；业务页面禁止硬编码视觉常量。
- 组件级与页面级对齐：顶栏、侧栏、会话行、消息与工具卡、Composer、按钮体系、菜单浮层、设置行与设置卡片。
- 移除调试 chrome，WebView 回退入口基线化，保证 Native ↔ 兼容岛皮肤连续。
- 0.4 WebView 基线与 Native 成对截图、几何/文本 diff、交互与可访问性清单；S01–S13 在 0.4 基线上重拍。

**Gate V（V-1、V0、V1、V1.5、V2–V5）**：见 `docs/kotlin-native-visual-alignment.md`。未通过前不得宣称与 DeepSeek Harness 视觉一致，也不得以“Native 自身浅深一致”替代基线对照。

### Phase 3：高保真补齐与长尾兼容岛（约 16–30+ 人周，可持续）

- 补齐高频专用工具卡、复杂 Markdown/diff、轨迹、设置深页。
- 代码高亮与数学等“完全一致”能力单独做保真验证；必要时由 BFF 提供共享 AST/高亮 token 等稳定内容模型。
- 插件、终端、Office/Excel/HTML 使用页面级兼容岛。
- 按能力灰度默认原生，不追求无边界地复刻所有第三方 React UI。

综合历史估算：核心 MVP 约 **18–32 人周**；继续扩展长尾可能达到 **35–60+ 人周**。Android 17 会减少玻璃兼容工作，但不会减少协议和富内容工作量。2026-12-28 追加的 Phase 2.5 视觉对齐（约 13–25 人周，不含玻璃）**不包含**在上述估算内。

## 10. 测试与性能门禁

### 10.1 契约与功能

- `contracts/` 入库，Node 与 Kotlin 共用 golden fixtures，不再只放 `scratch/`。
- DSH 0.3/0.4 版本矩阵，记录真实握手、RPC、事件、附件和重连样本。
- Reducer 覆盖未知事件、重复事件、gap、snapshot 替换、outbox 各崩溃时点。
- Compose 语义/截图测试，保留 Web/PWA 现有 Chrome 测试。
- 真机覆盖后台、断网、DSH 重启、证书变化、文件选择、上传下载和返回。
- 发布前跑现有 Gateway 全套测试，并增加 Native API 默认关闭时的零差异验证。

### 10.2 性能

同一设备、同一数据夹具、release/profileable 构建做 A/B：

- 启动分别测 `T_first_frame`、`T_content`、`T_usable`、`T_live_ready`，不把 `am start TotalTime` 当成完整可用时间。
- 历史加载、长列表滚动、真实流式/回放流式分开测。
- 60Hz/120Hz、深浅色、G0/G1/G2 分组。
- Macrobenchmark/Perfetto/gfxinfo：P50/P90/P95/P99、jank、frame overrun、首次玻璃绘制。
- 内存包含离屏/GPU buffer；WebView 对照组包含 renderer 进程。
- 电量至少做长时滚动/流式与静止对照，模拟器数据不用于功耗结论。

具体数值预算在 Phase 0 基线稳定后预注册，不能跑完后修改判据。硬约束包括：无数据错误、无 >700ms 首次玻璃冻结帧、无持续内存增长、动态玻璃超预算时自动降级。

## 11. 安全与迁移必做项

- 新原生凭据使用 Android Keystore 加密；旧明文配置迁移需有回滚兼容方案。
- 日志继续禁止 Cookie、Token、访客密钥、消息正文和敏感 query。
- 保留设备 Cookie 不上行、上游 Set-Cookie 不下发、admin 三重门。
- 清除授权、清除缓存、删除草稿是三种明确不同的操作。
- 下载改为携带同源凭据且经过证书 pin 的原生流式下载，不直接依赖系统 DownloadManager 访问自签网关。
- 保持 `allowBackup=false`，补充明确的备份/设备迁移排除规则。
- 深链导入必须用户确认并脱敏日志；长期密钥改一次性配对流程可单独立项，避免与首个垂直切片互相阻塞。

## 12. 最大风险与停止/回退条件

| 风险 | 停止或降级条件 |
|---|---|
| 当前 DSH 协议无法稳定复现 | Gate 0 不通过，停止原生会话内容路线 |
| Web/Native 并发导致审批或状态错乱 | 关闭 Native 写路径，仅保留只读或 WebView |
| 富内容保真成本持续增长 | 固定核心原生范围，重内容转页面级兼容岛 |
| BFF 成为故障点 | 关闭 native feature，Web 反代不受影响，App 自动回退 |
| 发送/outbox 出现重复或丢失 | 立即停止原生写入灰度，不允许带问题发布 |
| 玻璃帧率/功耗/可读性不达标 | 仅回退对应表面到 G1/G0，不阻塞核心原生功能 |
| 构建迁移破坏签名、frpc 或数据 | 不发布；保留旧构建路径直至升级演练通过 |

明确不采用：

- 隐藏 WebView 抓 DOM 再喂原生 UI 的生产方案。
- 每个代码块、公式或表格一个 WebView。
- 为求“全原生”而删除 Web/PWA/插件兼容平面。
- 未验证协议前批量画完整 Compose 业务页面。

## 13. 建议立即开始的 P0 工作包

1. `protocol-current`：在本机 DSH 0.4.0-rc.1 与仓库 0.3.0-rc.2 隔离实例上生成真实契约。
2. `native-bff-spike`：Node 连接 remote.mux，完成列表、快照、prompt、cancel、审批和重连。
3. `android-gradle-spike`：Gradle/AGP + 原签名 + frpc 可执行 + APK 覆盖升级。
4. `visual-baseline`：当前 Android Harness + Kimi 的 token、截图和交互矩阵。
5. `glass-android17-spike`：一个顶栏或 Composer 的 G0/G1/G2 + Perfetto 数据。

以上五项完成后，再冻结 Native v1 schema 和正式 UI 开发排期。
