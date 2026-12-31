# Native Phase 0 · v0 协议事实契约

> 日期：2026-12-27  
> 来源：`scripts/native-p0-probe.mjs`（直连 Host）与 `scripts/native-p0-gateway.mjs`（经本仓库 Gateway）在隔离官方宿主上的 live 探针输出（脱敏）。  
> 范围：记录当前 DSH 0.3.0-rc.2、0.4.0-rc.1 与经 Gateway 的真实握手、RPC envelope、`session/list`、`$events`、`remote.mux` 与可扩展写探针事实。**不把 0.2.x 的旧结论直接当成 0.3/0.4 事实。**

## 1. 状态词表

本目录的 `facts` 只使用两个状态：

- `verified`：由本次隔离探针真实观测并脱敏，证据在 `evidence` 中。
- `unknown`：未观测、能力缺口（如 official-host fixture 缺 session controller）或默认只读跳过写探针。`observed` / `reason` 说明原因，不伪造成功。

探测运行本身的 `report.json` 另有更细的运行时状态（`capability-gap`、`skipped-requires-allow-writes`、`skipped-no-session`、`failed` 等），写 facts 时统一映射为 `unknown` + `observed`/`reason`。

## 2. 隔离与安全约束（已验证）

- 只从 `--host <官宿依赖目录>` 解析官方包；`DSH_HOME` 与 `DSH_REMOTE_HOME` 都是本次 `mkdtemp` 的临时子目录。
- 监听 `127.0.0.1` 随机端口（fixture 传 `port: 0`，CLI 传 `--port 0`）；拒绝 18443。
- 拒绝 `--host` / `--out` / `--temp-root` 指向真实 `~/.dsh`、`~/.dsh-remote`、`~/.config` 等用户配置目录；不读取真实配置。
- 子进程环境剥离 `DSH_*`、`DSHR_*`、API key/token/secret/password/credential 等变量；临时 `DSH_HOME` 不含真实模型凭据。
- 默认只读；`session/create`、`session/prompt`、`session/cancel`、`$events/result` 审批答复必须显式 `--allow-writes`，否则输出 `skipped-*` 且不发写 RPC。
- JSON/JSONL 不记录 token、Cookie、密钥、完整正文、真实路径；正文以 `{redactedText, length, sha256}` 摘要，id 以 `sha256:<短哈希>` 表示，user home/temp 路径以 `<USERPROFILE>`/`<DSH_HOME>`/`<TEMP_ROOT>` 等占位符表示。

## 3. 当前 0.3.0-rc.2 / 0.4.0-rc.1 与 Gateway 已观测事实

### 3.1 golden 运行环境

| Golden | 宿主 | 安装位置（运行期临时） | 读写 |
|---|---|---|---|
| `dsh-0.3.0-rc.2-official-host.*` | `scripts/fixtures/official-host.json` 的低层官方包（fixture 模式） | `%TEMP%\opencode\native-p0\official-host-0.3.0-rc.2` | 只读 |
| `dsh-0.3.0-rc.2-full-host.*` | `@deepseek-ai/dsh@0.3.0-rc.2`（CLI `--profile web`，临时 `DSH_HOME`） | `%TEMP%\opencode\native-p0\full-dsh-0.3.0-rc.2` | 只读 |
| `dsh-0.3.0-rc.2-full-host-write-probe.facts.json` | 同上，显式 `--allow-writes`，临时会话/临时工作区 | 同上 | 显式允许写（隔离临时 home） |
| `dsh-0.4.0-rc.1-full-host.*` | `@deepseek-ai/dsh@0.4.0-rc.1`（CLI `--profile web`，临时 `DSH_HOME`） | `%TEMP%\opencode\native-p0\full-dsh-0.4.0-rc.1` | 只读 |
| `dsh-0.4.0-rc.1-full-host-write-probe.facts.json` | 同上，显式 `--allow-writes`，临时会话/临时工作区 | 同上 | 显式允许写（隔离临时 home） |
| `dsh-0.4.0-rc.1-gateway.*` | 完整 0.4.0-rc.1 Host + 本仓库 GatewayServer（随机端口、自签 TLS、临时 Gateway home） | 同上 + 本次临时 `DSH_REMOTE_HOME` | 只读 |
| `dsh-0.4.0-rc.1-gateway-write-probe.facts.json` | 同上，显式 `--allow-writes` | 同上 | 显式允许写（隔离临时 home） |

> 说明：official-host fixture 按 `scripts/fixtures/official-host.json` 原样安装即可。完整 dsh CLI 仅用于补足 official-host fixture 缺失的 session controller / remote event source；临时目录在对应 `@deepseek-ai/dsh` 版本基础上补齐了 peer 依赖（`dsh-api-session-controller`、`dsh-api-remotes`、`dsh-scope`、`dsh-workflow`、`dsh-jobs`、`dsh-session-*` 等，0.4 还补齐了 `dsh-session-search` 等），不在仓库内安装，也不使用任何真实 DSH profile 或 `~/.dsh`。

### 3.2 认证（verified）

- `GET /connect?token=<launchToken>&interactions=answer` → `302`，`location: ./api/remote.mux`，签发 `dsh-auth-*` Cookie（`Max-Age`/`Path`/`Expires`/`HttpOnly`/`SameSite`，探针不记录 Cookie 名/值）。该流程为 API peer 流程。
- `GET /?token=<launchToken>` → `303`，`location: ./`，同样签发 Cookie（root token 回退流程）。
- 未认证 `GET /` → `401`，不签发 Cookie。
- **0.3.0-rc.2 / 0.4.0-rc.1 直连关键事实**：`/connect` 得到的 API-peer Cookie 与当前 mux socket 生命周期绑定。关闭 `/api/remote.mux` WebSocket 后再用同一 Cookie 发 unary RPC，会得到 `401 unauthorized`；下一次 mux 连接或 post-mux RPC 需要重新 `GET /connect?...` 换取新 Cookie（launch token 在进程内可重复换）。因此直连探针在每次 mux 后刷新 Cookie；两份 0.4 直连 golden 的 `auth.evidence.cookieAfterMuxClose` 也记录为 `invalidated-after-mux-close`（HTTP 401）。**该结论只适用于 direct `/connect` API-peer Cookie，不能套用到 Gateway 的 root launch-token 会话 Cookie（见 3.6）。**

### 3.3 Unary RPC envelope（verified，负向探针）

- `POST /api/<endpoint>`，`content-type: application/json`，body `{type:'client-request', rpcId, method, payload}`，Cookie 认证。
- 响应 `{type:'server-response', rpcId, result}`；`rpcId` 原样回显。
- 失败结果 `result:{ok:false, error:{code, message, details}}`。用合成 id 调用 `$events/result` verifies transport/envelope，返回 `gateway/internal: typert gateway: Remote event result identifies no active event stream`；不是成功写操作。
- 未安装的端点：`/api/session/list` 在 official-host fixture 上返回 HTTP `404` 文本 `not found`（不是 JSON 错误 envelope），必须按 `capability-gap` 报告。

### 3.4 remote.mux（verified）

- 连接 `/api/remote.mux`（带 Cookie）升级 `101`。
- 客户端帧：`{type:'open', streamId, endpoint, payload}`，`streamId` 为字符串。
- 服务端帧：`{type:'item', streamId, value}`、`{type:'error', streamId, error:{code,message,details}}`（以及 `end`）。
- `$events` 流：`payload:{args:{}}`。
  - 有 remote event source（完整 host）时首帧 `item.value = {type:'ready', clientId, host:{home}}`（host.home 只做路径占位，不记录完整路径）。
  - official-host fixture 缺 remote event source 时返回 `error` 帧：`code: gateway/service-unavailable`，`message: typert gateway: $events: forwarded Remote event source is unavailable`，`details:{endpoint:'$events'}`。

### 3.5 session/list 与 session controller（分环境）

- **official-host fixture**：缺 `@deepseek-ai/dsh-api-session-controller`（依赖包列表中无此包），`session/list` 404、`session/create` 404；明确记为 capability gap，`sessionList`/`eventsStreamReady` facts 为 `unknown`。
- **完整 `@deepseek-ai/dsh@0.3.0-rc.2` 隔离实例**：
  - `POST /api/session/list`，payload `{args:{_request:{}}}` → `{ok:true, value:{items:[]}}`（空临时 home；**非空 session item schema 本次未观测，保持 unknown**）。
  - `$events` ready 已验证（见 3.4）。
  - 写探针（显式 `--allow-writes`）观测到的请求形状与结果：
    - `session/create` `{args:{request:{cwd}}}` → `{ok:true, value:{sessionId, agentPreset:'standard'}}`（cwd 为临时工作区占位）。
    - `session/follow` `{args:{request:{address:{kind:'session',sessionId}}}}` 首帧 `item.value.type='snapshot'`（本次观察到 header version 4 / id / createdAt / cwd / isSeeded / agentPreset，cursor，records，hasMore，projections）。
    - `session/prompt` `{args:{request:{requestId, sessionId, mode:'queue', content:[{type:'text',text}]}}}` → `{ok:true, value:{accepted:true}}`；follow 流随后出现 `agent/inbox/spliced`、`turn/start`、`step/start`、`system/message`、`user/message`、`request/header`、`request/context`、`session/title`、`session/title-llm-request`、`assistant/attempt`、`step/end`、`turn/end`。
    - **live 模型闭环阻塞**：隔离临时 home + 剥离凭据后，`assistant/attempt` 与 `turn/end` 为 `error`，错误码 `MISSING_CREDENTIAL`。因此 `sessionPrompt` 只证明 admission/RPC 形状 verified；`liveModelTurn` 保持 `unknown`（`observed: error:MISSING_CREDENTIAL`），不能声称真实模型流式/完成闭环通过。
    - `session/cancel` `{args:{request:{sessionId}}}` → `{ok:true, value:{accepted:true}}`（idle/已错误结束会话也受理）。
    - `$events/result` 审批答复：本次未观测到 `waterfall`（`approval/request`）；`approvalAnswer` 保持 `unknown`，`approval-answer` capability gap 为 blocked（需要真实模型触发工具调用/审批，且凭据被隔离剥离）。

### 3.6 0.4.0-rc.1 与经 Gateway 集成（verified/unknown）

#### 3.6.1 完整 `@deepseek-ai/dsh@0.4.0-rc.1` 直连隔离实例

- 只读运行：`auth`、`rpcEnvelope`、`remoteMuxFrameEnvelope`、`eventsStreamReady`、`sessionList` 全部 `verified`，帧/响应形状与 0.3.0-rc.2 的 golden 一致（`session/list` 请求 wire 仍为 `{args:{_request:{}}}` → `{items:[]}`；`$events` ready 仍为 `item.value={type:'ready',clientId,host:{home}}`）。
- 显式 `--allow-writes`：`sessionCreate`、`sessionFollow`、`sessionPrompt`（RPC admission + follow 事件流）、`sessionCancel` verified；follow 首帧 snapshot 仍为 version 4 / cursor / records / projections。
- **真实模型闭环仍 unknown（blocked）**：隔离临时 home + 剥离凭据后，`assistant/attempt` 与 `turn/end` 真实返回错误码 `MISSING_CREDENTIAL`；`liveModelTurn` 保持 `unknown`（`observed: error:MISSING_CREDENTIAL`）。
- `approvalAnswer` 保持 `unknown`（`skipped-no-pending-waterfall`），因为未触发真实模型工具调用/waterfall。

#### 3.6.2 经本仓库 Gateway 的隔离集成（`scripts/native-p0-gateway.mjs`）

组装方式：完整隔离 0.4.0-rc.1 DSH CLI Host（随机端口 + 临时 `DSH_HOME`）+ `packages/gateway/src/server.ts` 的 `GatewayServer`（随机端口 0、显式临时 `DSH_REMOTE_HOME`、`frp.enabled=false`、空 env）+ 自签 TLS 测试客户端（`requestTls`/WSS 忽略自签校验）+ 设备 pairing Cookie + 同源 `Origin: https://127.0.0.1:<gateway-port>`。不连接 18443，不读真实 `~/.dsh-remote`。

已验证事实（`dsh-0.4.0-rc.1-gateway.facts.json`）：

- **设备配对**：loopback admin 门（`x-dshr-admin-token` + 同源 loopback Origin）`POST /__dsh_remote__/admin/pair-code` → `POST /__dsh_remote__/pair` → 200 签发 `dr_device_*` Cookie（属性 `Path`/`Max-Age`/`HttpOnly`/`Secure`/`SameSite`；探针不记录 Cookie 值）。
- **同源 Origin 门**：经网关 `POST /api/session/list` 错 Origin → `403`；缺设备 Cookie → `401`；正确同源 Origin + Cookie → `200` `server-response`（`{items:[]}`）。
- **Gateway launch-token 会话**：`POST /__dsh_remote__/admin/launch-token` → 200 `{ok:true}`；Gateway 的 `UpstreamSession` 通过 root `GET /?token=<launchToken>` 换取并缓存上游浏览器会话 Cookie（不是 `/connect` API-peer）；第一个经网关 RPC 后 `admin/status.upstreamSession` 从 `pending` 变为 `ready`。
- **经网关的 mux/流**：WSS `wss://127.0.0.1:<gateway-port>/api/remote.mux`（设备 Cookie + 同源 Origin）升级 `101`；`$events` `{args:{}}` 收到 `item.value.type='ready'`，帧摘要 JSONL 中标记 `via:"gateway"`。
- **Cookie 生命周期区分（关键实测）**：
  - Gateway root launch-token 会话 Cookie 经网关 mux socket **关闭后仍有效**：关闭首个网关 WSS 后，经同一网关设备 Cookie + 同源 Origin 的 unary `session/list` 仍 `200` `resultOk:true`；第二次网关 WSS mux 仍升级 `101` 并收到 `$events ready`；`admin/status.upstreamSession` 仍 `ready`。`gatewayMuxCookieLifecycle.evidence.gatewayCookiePersistsAfterMuxClose = true`。
  - 同一次运行中的 direct `/connect` API-peer 对照：`/connect` 交换 302 → 换得 `dsh-auth-*` Cookie，直接 mux 收到 ready；关闭直接 mux 后同一 API-peer Cookie 调 `/api/session/list` 返回 `401`（`directCookieAfterMuxClose = invalidated-after-mux-close`），而同一时刻 Gateway 经设备 Cookie 的 `session/list` 仍 `200` `resultOk:true`。因此不能把 direct `/connect` Cookie 的失效结论套用到 Gateway。
- **显式 `--allow-writes` 经网关写 admission**（`dsh-0.4.0-rc.1-gateway-write-probe.facts.json`）：
  - `session/create`（临时工作区）→ `{ok:true, value:{sessionId, agentPreset:'standard'}}`；
  - 创建后 `session/list` 非空 item keys 观测为 `sessionId, updatedAt, agentAvailable, formatStatus, running, blank, cwd, projections`（id 仅记录哈希、cwd 占位）；
  - `session/follow` 经网关 mux 首帧 `snapshot`（cursor / records / projections）；
  - `session/prompt` 经网关 RPC `{accepted:true}`，网关 mux follow 流观测到 `agent/inbox/spliced`、`turn/start`、`step/start`、`system/message`、`user/message`、`request/header`、`request/context`、`session/title`、`session/title-llm-request`、`assistant/attempt`、`step/end`、`turn/end`；
  - `turn/end` / `assistant/attempt` 仍为 `error`，错误码 `MISSING_CREDENTIAL` → `liveModelTurn` 保持 `unknown`（`observed: error:MISSING_CREDENTIAL`）；`approvalAnswer` 保持 `unknown`（`skipped-no-pending-waterfall`）；`session/cancel` 经网关 → `{accepted:true}`。
  - 默认只读时 `sessionCreate`/`sessionListAfterCreate`/`sessionPrompt`/`sessionCancel`/`approvalAnswer` 均为 `skipped-*`、facts 为 `unknown`；`sessionFollow` 因无会话为 `skipped-requires-session-or-allow-writes`。

### 3.7 尚未验证 / 保持 unknown

- 真实模型文本增量/流式与模型能力（隔离探针只观察到 `assistant/attempt` / `turn/end` 的 `MISSING_CREDENTIAL` 错误路径，无真实模型凭据）。
- `approval/request` 与 `user-questions/request` waterfall 的真实触发、答复词表在 0.3/0.4 的完整闭环（旧 0.2 文档中的词表只作历史参考，不在此标 verified）。
- 非空 `session/list` item 仅在 0.4 Gateway 显式写运行中观测到顶层 keys；其 projections 全字段语义与 0.3 非空 item 形状保持 unknown（0.3 只观测到空列表）。
- 附件/上传、reconnect 全量恢复、Web 与 Native 并发行为等 Phase 0 扩展项。
- 本机真实安装态（例如 0.4 用户 profile）未用于本目录 golden；所有证据均来自隔离临时 `DSH_HOME` / `DSH_REMOTE_HOME`。

## 4. 历史 0.2 实证（仅参考，不标 verified）

`scratch/dsh-desktop-rune-native/docs/upstream-sync/wire-facts.md`、`docs/spike-0.1-protocol-findings.md`、`rune/wire-probe-*` 中的 0.2.x 结论（如 `$events/result` 词表、部分 session 事件形状、审批触发手法）只作为设计线索；本探针每次对当前 0.3/0.4 重新实测，未取得 0.3/0.4 直接证据的项目一律保持 `unknown`。

## 5. 契约文件

- `protocol-facts.schema.json`：最小 v0 事实账本 JSON Schema（Draft 2020-12；含 Gateway 可选事实键与 host/gateway 元数据）。
- `golden/dsh-0.3.0-rc.2-official-host.facts.json` + `.frames.jsonl`：official-host fixture 只读运行。
- `golden/dsh-0.3.0-rc.2-full-host.facts.json` + `.frames.jsonl`：完整 dsh 0.3.0-rc.2 只读运行（四项只读能力全部 verified）。
- `golden/dsh-0.3.0-rc.2-full-host-write-probe.facts.json`：完整 dsh 0.3.0-rc.2 显式 `--allow-writes` 隔离运行（显示 credential/capability 阻塞）。
- `golden/dsh-0.4.0-rc.1-full-host.facts.json` + `.frames.jsonl`：完整 dsh 0.4.0-rc.1 只读直连运行。
- `golden/dsh-0.4.0-rc.1-full-host-write-probe.facts.json`：完整 dsh 0.4.0-rc.1 显式 `--allow-writes` 直连运行。
- `golden/dsh-0.4.0-rc.1-gateway.facts.json` + `.frames.jsonl`：完整 0.4 Host + 本仓库 Gateway 只读集成运行（含 Gateway root launch-token Cookie 生命周期与 direct `/connect` 对照）。
- `golden/dsh-0.4.0-rc.1-gateway-write-probe.facts.json`：经 Gateway 显式 `--allow-writes` 写 admission 运行。

## 6. 复现命令

```powershell
# 安装隔离官方 fixture（已在本机 Temp\opencode 下执行，避免改仓库 node_modules）
$opencodeTemp = Join-Path $env:LOCALAPPDATA 'Temp\opencode'
$fixture = Join-Path $opencodeTemp 'native-p0\official-host-0.3.0-rc.2'
New-Item -ItemType Directory -Force $fixture | Out-Null
Copy-Item scripts\fixtures\official-host.json (Join-Path $fixture 'package.json') -Force
npm install --prefix $fixture --ignore-scripts --legacy-peer-deps --no-package-lock --no-fund --no-audit

# 完整 0.3.0-rc.2 / 0.4.0-rc.1 隔离宿主（写探针与直连 golden 用；如沿用本机已装目录可跳过）
$full03 = Join-Path $opencodeTemp 'native-p0\full-dsh-0.3.0-rc.2'
$full04 = Join-Path $opencodeTemp 'native-p0\full-dsh-0.4.0-rc.1'
# 目录按对应 @deepseek-ai/dsh 版本安装，并补齐其 peer 依赖；均不在仓库内安装

$tempRoot = Join-Path $opencodeTemp 'native-p0\runs'
node scripts/native-p0-probe.mjs --host $fixture --out scratch\native-p0\fixture-run --temp-root $tempRoot
node scripts/native-p0-probe.mjs --host $full03 --out scratch\native-p0\full-run --temp-root $tempRoot
node scripts/native-p0-probe.mjs --host $full03 --out scratch\native-p0\full-run-writes --temp-root $tempRoot --allow-writes
node scripts/native-p0-probe.mjs --host $full04 --out scratch\native-p0\full-0.4-run --temp-root $tempRoot
node scripts/native-p0-probe.mjs --host $full04 --out scratch\native-p0\full-0.4-run-writes --temp-root $tempRoot --allow-writes
node scripts/native-p0-gateway.mjs --host $full04 --out scratch\native-p0\gateway-0.4-run --temp-root $tempRoot
node scripts/native-p0-gateway.mjs --host $full04 --out scratch\native-p0\gateway-0.4-run-writes --temp-root $tempRoot --allow-writes

$env:NATIVE_P0_HOST_FIXTURE = $fixture
node --test scripts/native-p0-selftest.mjs
$env:NATIVE_P0_HOST_FULL_04 = $full04
node --test scripts/native-p0-gateway.test.mjs
```

所有运行都只创建并清理自己的 `native-p0-run-*` / `native-p0-gateway-run-*` 临时目录；不会连接 18443，也不会触碰真实 `~/.dsh` 或 `~/.dsh-remote`。
