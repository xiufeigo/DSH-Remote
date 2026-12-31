# Native BFF API v1（交互式实验切片）

> 状态：`kotlin` 分支默认关闭的实验 API。旧 Web 路由与透明 `/api/*` 代理保持原行为。当前不提供稳定生产兼容性承诺。

前缀：`/__dsh_remote__/native/v1`。

## 配置与门禁

```json
{
  "nativeApi": {
    "enabled": true,
    "writesEnabled": false,
    "upstreamTimeoutMs": 8000
  }
}
```

- `enabled` 缺省 `false`；默认关闭时 Native 路径直接 404，不进入设备认证或上游代理。
- `writesEnabled` 缺省 `false`，且只有 `enabled=true` 时才可能生效。只读开启不会隐式开放写操作。
- `upstreamTimeoutMs` 缺省 8000，夹紧到 250–30000；SSE 仅用于握手超时，长连接由帧限制、保活和客户端取消约束。
- 不提供环境变量覆盖 Native 开关，避免 edge 部署意外开放。

## 端点

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/hello` | API 版本、能力表、上游状态、WebView fallback |
| GET | `/directories?path=P` | 远程目录一级浏览；缺省 path 为 Host home |
| GET | `/settings` | Host `settings/describe` 的有界命名空间目录，不下发 schema 或设置值 |
| GET | `/settings/{ns}` | `autoGenerate=true` 命名空间的脱敏 schema 标量深页 |
| POST | `/settings/{ns}` | 写开关开启时，经 revision/schema 复核的单字段 `settings/mutate` |
| GET | `/sessions` | 上游 `session/list` 的白名单列表投影 |
| GET | `/sessions/{id}/snapshot` | 上游 `session/follow` 首个 snapshot 的白名单时间线 |
| GET | `/sessions/{id}/history?beforeSeq=N&throughSeq=M` | 上游 `session/events` 的固定日志切点历史页 |
| GET | `/sessions/{id}/events` | SSE：snapshot、entry、activity、approval、approval-cancel、stream-error |
| GET | `/sessions/{id}/controls` | 会话 modelSelection/permissions projection + 模型/权限目录 |
| GET | `/sessions/{id}/image?...` | `session/attachment` 的图片二进制读取，引用/字节严格核对 |
| GET | `/sessions/{id}/files?path=P` | 会话授权工作区一级目录；缺省 path 从权威 session cwd 解析 |
| GET | `/sessions/{id}/file?path=P&offset=N&length=M` | 授权工作区普通文件原始字节分片，最多 256 KiB/次、32 MiB/文件 |
| POST | `/sessions` | 写开关开启时 `session/create`；Android New 面板输入远程工作区 |
| POST | `/sessions/{id}/prompts` | `session/prompt` inbox admission |
| POST | `/sessions/{id}/cancel` | `session/cancel` admission |
| POST | `/sessions/{id}/approvals` | 当前事件代的 `$events/result` 一次性审批回答 |
| POST | `/sessions/{id}/questions` | user-questions/plan review 的结构化 answers |
| POST | `/sessions/{id}/model` | `session/selectModel`，provider/model/reasoningEffort |
| POST | `/sessions/{id}/permission` | `permissionPresets/set`；危险权限要求 dangerConfirmed |
| POST | `/sessions/{id}/attachments?name=N&mediaType=M` | 原始字节流式上传；文件或 Host 标准化图片 staged receipt |

所有路径要求现有 `dr_device_<instance>` 设备 Cookie。非 GET/HEAD 必须满足 `sameOriginAsHost`；跨站或无 Origin 直接 403。JSON 写端点要求 `application/json`；附件上传要求 `application/octet-stream`。

### hello 能力

- `sessions.list/detail/history/events=true`。
- `sessions.create/prompt/cancel`、`features.approvals`、`features.userQuestions`、`features.modelSelection`、`features.permissionSelection` 和 `features.attachmentUpload` 反映独立写开关；`sessionControls=true` 表示只读目录/projection 可用。
- `eventAck/eventResume/realtimeTokenDelta=false`；`imageDownload=true`、`directoryBrowser=true`、`workspaceFiles=true` 和 `hostSettings=true` 是独立只读能力；`hostSettingsMutation` 反映独立写开关，实际保存还要求 Host document writable。
- `fallbackToWebView=true`。

没有 Native 事件 ring buffer、ack/resume、上游 resume 承诺或 token delta 宣称。SSE 重连通过新 opening snapshot 重建状态。

## 会话列表白名单

- 上游 wire：`POST /api/session/list`，`client-request/rpcId/method/payload` envelope。
- 输出 id 来自 `sessionId`；标准标题只取已验证的 `projections.values.title` 非空 1–256 字符串。
- 其他可选字段：`updatedAt/cwd/agentAvailable/running/blank/formatStatus`。
- 顶层伪标题、其他 projection 值、包装和未知字段不透传。

## 时间线白名单

普通 entry：

```json
{
  "id": "message-or-call-id",
  "seq": 5,
  "role": "user | assistant | system | tool",
  "timestamp": 1800000000005,
  "status": "running | completed | interrupted | error",
  "text": "visible text",
  "textTruncated": false,
  "reasoning": "optional public model reasoning",
  "reasoningTruncated": false,
  "toolName": "optional shell",
  "callId": "optional correlation",
  "arguments": "optional raw model JSON arguments",
  "argumentsTruncated": false,
  "resultIsError": false,
  "requestId": "optional durable user-rpc UUID",
  "attachments": [
    { "kind": "file", "attachmentId": "opaque-id", "name": "notes.txt", "bytes": 42 }
  ]
}
```

- user 只接受 `source.kind=user`，隐藏 agent.inject/AGENTS/skill/cron 上下文不透传。
- assistant 只接受 `source.kind=model`，投影 text 与公开 reasoning blocks。
- system 只投影 `system-prompt.sections.noticeIndex` 指向的文本；instruction/contentIndex 不透传。
- tool/call 投影 callId/name/arguments；tool/result 校验 tool role、source.callId 与 toolCallId 一致，投影可见文本和 isError。
- 隐藏 developer/system 指令、原始 projections、工具私有 meta、附件字节和未知 record 不透传。
- `requestId` 只从合法 user-rpc UUID 投影，供持久化 outbox 对 UNKNOWN 结果做精确只读对账；不能用正文或时间近似匹配。
- `attachments` 最多 16 项，仅包含 kind/attachmentId/name/bytes 及图片 mediaType/width/height；不透传原始 content、receipt、Host 私有路径或字节。

snapshot/历史页包含 `sessionId/cursor/hasMore/entries/count/diagnostics`。每页最多 100 条；单条 text/reasoning/arguments 各最多 16KiB；正文总预算 128KiB。`ignoredRecords/omittedEntries/truncatedTextEntries` 为饱和计数。

### 历史游标

`throughSeq` 固定为打开会话时覆盖的日志切点，`beforeSeq` 取当前最早可见 entry 的 seq 逐页前移。两者必须是十进制安全非负整数且 `beforeSeq <= throughSeq`。Android 对 id/seq 去重，保留当前新消息为权威值；新 snapshot 会使在途旧页失效。

## SSE

`GET /sessions/{id}/events` 在同一上游 remote.mux WebSocket 打开：

- `native-events`：`session/follow`。
- `native-global-events`：`$events`。

响应 `text/event-stream`、`no-store, no-transform`、`x-accel-buffering: no`，每 15 秒发送注释保活。单帧/分片最多 1MiB；下游 `write()` 背压时暂停上游 socket，drain 后恢复。

事件：

- `snapshot`：完整白名单 snapshot，客户端原子替换。
- `entry`：`operation=append|replace`、可选 replaceStartSeq/replaceEndSeq 和单个 entry。
- `activity`：turn/start → running；turn/end → idle/error。
- `approval`：ready 之后、agentId 匹配当前会话的 approval/request，含 clientId/eventId/toolName/callId/reason。
- `question`：user-questions/request 白名单，含 1–16 题、单选/多选、options、自定义回答所需文本，以及 plan review 的 detail/approve/callId。
- `approval-cancel` / `interaction-cancel`：Host 撤销 eventId；后者用于问题和通用交互。
- `stream-error`：WebSocket 已升级后的固定错误码；此时 HTTP 200 已开始，不能改写 HTTP 状态。

process-local assistant-stream 当前不透传；durable snapshot/event 是权威源。

## 写请求与回执

### prompt

```json
{
  "clientRequestId": "客户端 UUID",
  "text": "optional when attachments exist, <= 64KiB",
  "mode": "queue | steer",
  "attachments": [{ "receiptId": "Host staged upload UUID" }]
}
```

BFF 将其映射为 `{requestId,sessionId,mode,content}`；附件 part 在前、可选 text part 在后。最多 16 个不重复 UUID receipt，空文本只有在至少一个附件时合法。200 回执只表示 Host inbox `{accepted:true}`，不表示模型回复完成。客户端必须对超时/断网及不确定上游 5xx 标记 `submission-unknown`，不得直接自动重发。

Android 在调用前把 draft、ready receipts、requestId 和 sending 状态原子写入应用私有存储。崩溃后 sending/uploading 恢复为 UNKNOWN；自动 opening snapshot 和手动最多 50 页历史只按 requestId 对账。未命中时绝不推断失败或自动重发；显式 New attempt 使用未来新 requestId，并要求附件重新上传。

### 附件上传

`POST /sessions/{id}/attachments?name=<display-name>` 接收 `application/octet-stream`，以有界流转发到 Host `/api/session/uploadFileBinary`，Gateway 不聚合文件正文。可选 `mediaType=image/png|image/jpeg|image/webp|image/gif` 走 Host 图片标准化；其他文件按原字节存储。

- Native 上限 64 MiB；声明或实际字节超限为 413 `attachment-too-large`。
- 成功返回 `receiptId/kind/attachmentId/name?/bytes` 及图片尺寸，receipt 只能用于同一 Host Session 的后续 prompt。
- Host 明确拒绝映射 422 `attachment-invalid`，不透传上游错误正文；传输中断结果 UNKNOWN，不自动重传。
- Android 先把 SAF 字节复制到应用私有文件，上传状态持久化 uploading/ready/unknown/error；上传失败或崩溃只能由用户显式重试。
- 图片预览/下载使用下方只读 image 端点；DSH 0.4 的 `session/attachment` 仅支持图片，私有普通文件附件仍没有公开按 attachmentId 下载 RPC。授权工作区文件使用独立的 workspace files 端点，不冒充私有附件下载。

### 图片读取

`GET /sessions/{id}/image` 接收时间线中的 `attachmentId/mediaType/bytes/width/height/name?`，调用 `session/attachment`。BFF 核对上游返回引用逐项一致，验证 canonical base64 和实际字节数，再以原始图片二进制响应。

- 图片最大 16 MiB、宽高各最大 100000；该端点的上游 JSON 上限单独为 24 MiB，不放宽普通 RPC 的 1 MiB 上限。
- 响应为对应图片 mediaType、`private, no-store`、`nosniff`；不是 JSON，不包含重定向或远程图片 URL。
- Android 使用 32 MiB 内存 LRU、Compose Image 预览、失败显式重试；Save image 通过 SAF 由用户选择目标后写字节，不申请公共存储权限。
- Host 0.4 的 `session/attachment` 本身按会话权限域和内容寻址引用读取，Native 不把它扩展为普通文件或任意路径读取。

共享 schema/golden：`contracts/v1/attachment-upload.schema.json`、`contracts/v1/golden/attachment-upload.golden.json`。

### cancel

JSON body `{}`；成功只表示取消已进入 live Agent。

### approval

```json
{
  "clientId": "current $events generation",
  "eventId": "current waterfall id",
  "decision": "allowed-once | rejected"
}
```

上游固定为 `$events/result` + `outcome:{kind:'result',value:decision}`。Native 回执固定 `accepted=true, closureObserved=false`。Android 断线、重连、turn 结束或 cancel 时撤销旧卡片，不持久化旧 clientId/eventId。

### user-questions / plan review

```json
{
  "clientId": "current $events generation",
  "eventId": "current user-questions waterfall id",
  "answers": [
    { "id": "single", "selected": ["Android"] },
    { "id": "multi", "selected": ["Kotlin", "Compose"] },
    { "id": "custom", "selected": [], "custom": "Custom native answer" },
    { "id": "plan", "selected": ["Approve plan"] }
  ]
}
```

- 最多 16 个 answer，question id 不得重复；selected 最多 32 个唯一非空标签，自定义文本最多 8192 字符。
- 每题至少一个 selected 或非空 custom；Android 在提交前对当前 DTO 的每一题做同样校验。
- plan review 的 detail 是计划正文，approve 必须匹配实际选项；仍使用同一 answers 编码，不另造审批 verdict。
- 上游 outcome value 为 `{answers}`；回执同样是 `accepted=true, closureObserved=false`。
- 断线或重连清空 pending question 与草稿；新事件代必须重新回答。

### 模型与权限 controls

`GET /sessions/{id}/controls` 并发读取 `session/projections`、`models/catalog` 和 `permissionPresets/catalog`，白名单输出：

- `lastUsedModel/pendingModel/defaultModel`；Android 以 pending → lastUsed → default 决定显示选择。
- 模型 provider groups、模型名称/描述、reasoning efforts/default effort；上游目录失败只输出 `modelFailureCount`，不透传错误正文。
- `currentPermission/defaultPermission/permissionOptions`。

`POST /model` 接收 `{provider,model,reasoningEffort?}`，返回 Host 实际 `selected`。`POST /permission` 接收 `{preset,dangerConfirmed}`；`danger-full-access` 缺少显式 true 时 400，且不触达 Host。

SSE `controls-invalidate` 在 model/selection、permission/preset、sandbox/mode、approval/policy 后触发权威重读；`catalog-invalidate` 对 llm/models-updated 与 permission-presets/catalog-changed 触发目录重读。断线保留最后只读值但标记 stale、禁用切换并关闭危险确认，LIVE 后重读。

共享 schema/golden：`contracts/v1/session-controls.schema.json`、`contracts/v1/golden/session-controls.golden.json`。

### 远程目录浏览

`GET /directories` 缺省列出 Host home；`?path=<absolute>` 列指定目录。优先调用 `directoryPicker/list` 的直接 `{path}` 参数，白名单输出 `path/home/crumbs/entries/truncated`，最多 128 个 crumb 和 500 个子目录，不列文件、不读文件内容。

- 如果 Host 明确返回 `directory-picker/unavailable` 且上游为回环地址，复用 Gateway 既有安全 `fs-browse` 列同机目录；这是桌面 Host 无 browse 后端的兼容路径。
- 非回环上游不做本机目录替代，返回 503 `capability-unavailable`，避免把 Gateway/edge 的目录误认为远端 Host 目录。
- Android New → Browse 支持 Home、面包屑、子目录、隐藏目录显示开关和 Select this directory；目录响应按 generation 丢弃迟到结果。
- `directoryBrowser=true` 表示 BFF 端点可用，实际 Host/回环后端错误仍通过固定错误码显示，不伪称所有部署都可浏览。

共享 schema/golden：`contracts/v1/directories.schema.json`、`contracts/v1/golden/directories.golden.json`。

### 会话授权工作区文件

`GET /sessions/{id}/files` 缺省通过权威 `session/list` 找到该会话 cwd，再调用 `workspaceFiles/list`；显式 `?path=<absolute>` 用于子目录。Host 以 `workspaceFileScopeId=sessionId` 在每次调用时重新执行授权，BFF 不把目录浏览能力扩展为任意 Host 文件读取。响应白名单为 `sessionId/path/root/entries/count/truncated`，最多 500 项；entry 仅含 `name/path/type/size?`。

`GET /sessions/{id}/file?path=<absolute>&offset=N&length=M` 调用 `workspaceFiles/readBytes`。DSH 0.4 成功响应是 `multipart/form-data`：`metadata` 中 `result.value.data=null`，`attachments` 以 result-relative path 指向独立原始字节部件。BFF 有界解析 FormData、拒绝重复/未知字段和非法 path/placeholder，再输出 `application/octet-stream`。

- `length` 为 1–262,144，`offset` 与完整文件大小受 32 MiB Native 上限约束；完整文件过大返回 413 `workspace-file-too-large`。
- 响应头 `X-Native-File-Offset/Size/Eof` 与请求和实际字节严格核对；`X-Native-File-Version` 是 Host opaque version 的 SHA-256，不泄露原 token。
- Android 保存时要求各分片 size/version 不变、offset 连续、EOF 与总大小一致；变化返回 `workspace-file-changed`，不自动重试，失败明确提示 SAF 输出可能不完整。
- Android Files 面板支持 cwd 根目录、子目录、Up/Refresh、空态/截断、Save → SAF；`other` 不伪称可下载。私有消息附件不通过此接口解析或猜测路径。

共享 schema/golden：`contracts/v1/workspace-files.schema.json`、`contracts/v1/golden/workspace-files.golden.json`；二进制文件端点以上述响应头为契约。

### Host 设置目录与通用深页

`GET /settings` 调用 DSH 0.4 官方 `settings/describe`。Host remote boundary 已执行 `redactSecrets:true`，BFF 再只投影 `ns/autoGenerate/revision/userOverride/secretCount`，最多 128 个 namespace；`hostWritable` 与 Gateway 写开关共同决定 `mutationsEnabled`。目录不包含原始 schema、value、base、user、document path 或 secret 值。

`GET /settings/{ns}` 仅接受目录中 `autoGenerate=true` 的 namespace；`false` 表示插件声明了自定义页面，返回 `capability-unavailable`，Android 明确回退 WebView，不用通用控件猜测账户、提供方或其他复杂工作流。BFF 沿 schemastery object schema 展开路径，输出：

- `boolean/number/string` 和由 string const union 形成的 `enum`，附 `path/label/description?/value/overridden`；enum 最多 64 个选项。
- schema 或 Host `secrets` 声明的 secret 只输出 `kind=secret` 和可选 `secretSet`，永远没有 `value`，即使异常上游误回传原值也不投影。
- array/dict/未知节点只输出 `kind=unsupported`，不带原值；Android 显示 WebView 指引。
- 每页最多 256 个字段、16 段路径、12 层 schema；字段文本还有约 256 KiB 总预算，耗尽时省略后缀并标记 `truncated=true`，保证详情低于 Android 1 MiB 响应上限。

`POST /settings/{ns}` 接收：

```json
{
  "path": ["nested", "mode"],
  "value": "fast",
  "expectedRevision": 7
}
```

保存前重新 `describe`，再次核对 namespace、autoGenerate、Host writability、路径存在且非 secret/unsupported、值类型/enum 选项和 revision。通过后才以直接 args 调用 `settings/mutate`：`{ns,ops:[{op:"set",path,value}],expectedRevision}`。成功返回 Host 写回执的当前 revision 和完整脱敏详情；真正变更时 revision 递增，no-op 成功允许同 revision 但返回值必须等于请求值。旧 revision 或竞态返回 409 `settings-conflict`，Host 校验拒绝返回 422 `settings-rejected`，均不透传上游错误正文。当前不支持 unset、secret 写入或复杂对象编辑；Android 对超时/断网/无效写回执标记 UNKNOWN，要求刷新对账，绝不自动重试。

共享 schema/golden：`contracts/v1/host-settings-directory.schema.json`、`contracts/v1/host-settings.schema.json` 及对应 `golden/`。

## 错误与安全

错误信封：`{ok:false,error:{code,message}}`。

- 400：`invalid-request` / `invalid-session-id`。
- 401：`unauthenticated`；403：`cross-origin-rejected` / `writes-disabled` / `workspace-file-denied`。
- 404：默认关闭、未知端点或 session/file/settings not-found；405：方法不允许；409：设置 revision `settings-conflict`；413：附件或工作区文件超限；415：错误 Content-Type；422：Host 拒绝附件或 `settings-rejected`；429：限流。
- 502：固定 upstream HTTP/RPC/响应/可用性错误；504：上游超时。

上游请求复用 `buildUpstreamHeaders` 与 UpstreamSession：Host/Origin 改为上游 authority，剥离手机设备 Cookie，只注入 Host 会话 Cookie；上游 Set-Cookie 不下发。日志只记固定错误码，不记录 Cookie、token、session id、正文、clientId 或 eventId。

## 验证

- `pnpm test:native-api`：20/20。
- `NATIVE_P0_HOST_FULL_04=<隔离完整 Host> node --test scripts/native-p0-gateway.test.mjs`：1/1，含真实附件字节上传/receipt、带附件 prompt/cancel admission、requestId/附件元数据落账、真实图片标准化引用/二进制读取、远程目录读取/回环回退、授权工作区 multipart 原始字节/尾部分片对账、SSE opening snapshot，以及 Host 设置目录/深页、真实单字段写入、旧 revision 409 和原值恢复。
- 真实模型环境仍缺专用隔离凭据，实测 `MISSING_CREDENTIAL`；审批的真实模型触发与 Web/Native 并发一致性尚未验收。

Schema/golden：`contracts/v1/`。Android 架构和真机证据见 [Kotlin Native 交互式切片](kotlin-native-readonly-slice.md)。
