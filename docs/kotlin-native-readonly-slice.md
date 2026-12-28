# Kotlin Native 交互式会话垂直切片（2026-12-28）

> 状态：Kotlin/Compose 核心源码位于 `src/main/kotlin`，release 与独立 `top.d1studio.dshremote.debug` 均包含 Native UI。`MainActivity` 仍是唯一 launcher 和 WebView fallback owner：真实会话文档 READY、设备 Cookie flush/可读且隧道凭据就绪后，每个连接代次至多自动进入 Native 一次；WebView action 可一次性强制回退且不回弹。`debugSamePackage` 保持 WebView-only 对照。服务端 Native BFF 仍需显式 `nativeApi.enabled=true`，写操作另受 `writesEnabled` 门禁。

## 已实现的原生界面

- Kotlin/Compose 会话列表：真实标题、工作区、运行状态、搜索、刷新、新建会话工作区输入、空态与错误映射。
- 远程目录：New → Browse，Host home/path 读取、面包屑、子目录跳转、隐藏目录开关、Select this directory 回填 cwd；Host 无 browse 后端时仅在回环同机场景使用安全 fs-browse 回退。
- Kotlin/Compose 会话详情：用户、助手、系统 notice、公开 reasoning、durable tool call/result。
- Thinking 默认折叠，可展开；工具名称、callId、参数、结果、running/error/interrupted/truncated 状态原生显示。
- Composer：多行草稿、发送、停止；Host 明确受理后才清草稿。发送/审批网络结果未知时不自动重试。
- 实时时间线：SSE opening snapshot、append/replace、turn activity、断线指数退避重连、重复 id/seq 去重。
- 历史：顶部“Load older messages”，固定 `throughSeq` 日志切点、逐页前移 `beforeSeq`，旧页与 live entry 去重合并。
- 审批：当前 `$events` 连接代的 waterfall 卡片、Allow once/Reject、cancel 撤销、Host closure 与 HTTP 回执竞态处理。
- user-questions / plan review：单选、多选、自定义文本、计划 detail、逐题完整性校验、一次性结构化 answers、断线清空草稿和 interaction-cancel 关闭。
- 模型与权限：真实目录和 reasoning efforts、会话 lastUsed/pending/default 状态、模型切换、权限切换；`danger-full-access` 需要 UI 风险勾选与 BFF 双重确认，断线后重读权威 controls。
- 附件：SAF 多选、私有字节副本、文件/图片流式上传、Host staged receipt、仅附件 prompt、上传重试/移除、持久消息附件 chip；私有普通文件附件仅显示元数据，不伪称可按 attachmentId 下载。
- 图片：16 MiB 有界二进制读取、32 MiB 内存 LRU、Compose 预览、失败显式重试和 SAF Save image；保存字节可与原图做 SHA-256 对账。
- 工作区文件：会话详情 Files 纯 Compose 面板，经 Host `workspaceFiles/list/readBytes` 浏览授权 cwd/子目录、Up/Refresh、空态/截断和文件大小；普通文件按每次 256 KiB、总计 32 MiB 上限读取并 SAF 保存，逐分片校验 offset/size/EOF/version，变化或失败不自动重试。私有上传附件与工作区文件严格分界。
- Markdown：纯 Kotlin 块/inline 解析与 Compose 渲染，覆盖标题、粗斜体、inline code、http/https 链接、列表、引用、表格、代码复制、diff 着色；不执行原始 HTML，不抓取 Markdown 远程图片。
- TeX：有界纯 Kotlin parser + Compose 数学排版，支持 inline/display、上下标、分数、根号/根指数、求和/连乘/积分上下限、常用希腊字母/关系/箭头、动态定界符、文本样式与 overline；分数横线、根号和定界符由 Canvas 绘制。源码 4096 字符、384 节点、24 层、128 组参数封顶；环境、宏、IO/HTML 和未知命令完整保留源码，可复制/切换 Rendered/Source，不经过 WebView 或 JavaScript。
- 通知：显式 opt-in，审批/追问/回合结束类别独立；仅成功 `notify()` 后去重，回前台/Host cancel 撤销旧通知。固定类别文案和锁屏 publicVersion，不含 Cookie、工具参数、消息正文或 Host 会话标题；PendingIntent 回到对应 Native 会话。
- Host 设置深页：设置内列出 Host `settings/describe` 命名空间、revision、用户覆盖与 secret 数量；`autoGenerate=true` 页面以纯 Compose 展示有界 boolean/number/string/enum 字段，显式 Save 携带 revision 单次写入并显示新权威值。secret 永不下载，复杂值和 `autoGenerate=false` 自定义插件页明确回退 WebView；冲突、Host 拒绝和 UNKNOWN 均不自动重试。目录与详情分离，字段/路径/枚举/总文本均有上限。
- 设置与恢复：连接/上游状态、证书和凭据脱敏摘要、系统通知状态、通知类别开关、本地恢复列表。恢复通过私有 composer 索引枚举，Host 离线或会话删除后仍显示草稿字符数、附件/UNKNOWN 计数和损坏状态，不显示正文、不覆盖损坏文件。证书不受信与设备认证失效提供固定恢复指引和连接设置动作，并停止 SSE 自动重连；上游 Host 登录失效单独提示，不误报为设备吊销。
- 持久化 Composer/outbox：草稿、附件元数据/receipt、requestId 和 sending 状态原子写入应用私有文件；崩溃恢复 UNKNOWN，自动/手动精确对账，显式新尝试，不自动重发。
- Room 可重建读模型缓存：按连接命名空间保存最近权威会话列表和每会话最近 100 条 durable 时间线，单条 payload 最多 1MiB、每连接最多 32 个时间线。冷启动先展示明确标注保存时间的缓存，再请求 Host；缓存 capability 强制只读，成功 snapshot 才恢复实时功能。严格复用 Native 合同解析器，损坏行仅按可重建缓存丢弃；不保存 Cookie、secret、controls、审批/追问代次或 UNKNOWN outbox。
- 列表和设置通过 `MainActivity.ACTION_OPEN_WEBVIEW` 回退同包 WebView；会话详情额外携带严格校验的 session id 与根 HTTPS gateway，一次性写入 DSH 0.4 官方 `dsh.sessions.current` 原始 JSON selection，再加载同 gateway 根页，由官方 `restoreSelection()` 恢复同一会话。action 一次性消费并抑制当前连接代次自动重入；gateway/文档代次不匹配或存储写失败不盲目重试。

## 数据流与状态不变量

```text
MainActivity (tunnel + authenticated WebView READY)
  → flush Cookie + device-credential/tunnel gate
  → NativeLaunchBridge (one admission per connection generation)

NativeSessionsActivity
  → NativeSessionsViewModel
  → OkHttpNativeSessionApi: hello → sessions
  → Room read cache：列表离线只读投影 → 权威响应原子替换

NativeSessionDetailActivity
  → NativeTimelineViewModel
  → hello + sessions/{id}/snapshot
  → sessions/{id}/events (SSE)
       ├─ snapshot：原子替换，作废旧历史页
       ├─ entry：append/replace，id/seq 去重，最多保留 500 条
       ├─ activity：running/idle/error
       └─ approval / approval-cancel：当前连接代的一次性交互
  → sessions/{id}/history：固定切点的旧页合并
  → prompts / cancel / approvals：显式用户写操作，不自动重发
  → attachments：私有字节副本 → 流式上传 → Host receipt → prompt content
  → sessions/{id}/files + file：Host 授权工作区浏览与有界二进制分片 → SAF
  → NativeComposerStore：每 profile/session 原子保存 draft/attachments/pending requestId
  → Room read cache：最近 100 条 durable entries；conflated 单消费者写最新快照

NativeSettingsActivity
  → settings：Host 命名空间目录
  → settings/{ns}：脱敏 schema 标量深页 → revision-checked 单字段保存
  → NativeLocalRecoveryInspector：离线草稿/附件/UNKNOWN 摘要
```

- 未完成 baseline 不应用 entry；新 snapshot 使迟到旧页失效。
- SSE 通道有界 64 项；慢消费者触发重连和新 snapshot，不无限堆积。
- `certificate-untrusted` / `unauthenticated` 是需人工修复的终止状态：清除待处理交互、停止自动重连并保留本地恢复数据；显式刷新成功后才建立新流。`upstream-unauthorized` 保留网关重铸与重连路径。
- 只有 SSE 使用长读连接；普通 JSON HTTP 仍有 15 秒总超时和 1MiB 响应上限；文件二进制每片独立限制为 256KiB。
- 工作区文件仅在 Host session scope 内读取；SAF 下载要求版本、总大小和偏移在所有分片保持一致，最多 32MiB。文件变化、畸形 multipart 或无效进度直接失败，不自动重试，不把部分输出显示为成功。
- Host 设置目录不携带 value/schema；深页仅对 `autoGenerate=true` 的 schema 白名单展开标量。secret/unsupported 响应一旦出现 value，Android 整页判无效。保存同时受 Native 写开关、Host writable、字段类型和 expectedRevision 约束；冲突/拒绝/未知结果均不自动重放。
- Room 数据库位于应用私有目录且禁止系统备份，只保存 BFF 已投影的列表/时间线 DTO。缓存恢复使用全写关闭、无 SSE/历史/图片/文件/设置的 hello；缓存 snapshot 不触发 UNKNOWN 对账。网络失败保留缓存和固定错误码，权威响应到达后清除 cached 标识；缓存读写失败不影响 Host 权威结果，也绝不触发写重放。
- 断线、重连、turn 结束或 approval-cancel 会使旧审批卡片失效；旧 `clientId/eventId` 不持久化。
- 审批回答回执只表示 `$events/result` 受理，`closureObserved=false`；Host cancel/turn 才关闭 UI。
- 停止当前 turn 不取消正在等待回执的 prompt；Activity 销毁后在 OkHttp 后台关闭连接池，避免主线程 TLS close 崩溃。
- sending 状态必须先 fsync/重命名落盘再调用 Host；磁盘写失败时不发写请求。崩溃后的 sending/uploading 只恢复为 UNKNOWN，不在初始化时上传或 prompt。
- UNKNOWN 只按权威用户消息的 requestId 对账；opening snapshot 自动检查，手动 Reconcile 最多扫描 50 个固定切点历史页。未命中不重发；New attempt 清旧 receipt 并要求显式重传附件。
- 持久化命名空间由 gateway URL + 设备 Cookie 的 SHA-256 派生，Cookie 本身、content URI 和 Host 私有路径不落盘；损坏状态文件不会被静默覆盖。

## Native BFF 与门禁

前缀：`/__dsh_remote__/native/v1`。

- 只读：`hello`、`sessions`、`sessions/{id}/snapshot`、`sessions/{id}/history`、`sessions/{id}/events`、`sessions/{id}/controls`、`directories`、`settings`、`settings/{ns}`、`sessions/{id}/image`、`sessions/{id}/files`、`sessions/{id}/file`。
- 写：`POST sessions`、`sessions/{id}/prompts`、`cancel`、`approvals`、`questions`、`model`、`permission`、`attachments`、`settings/{ns}`。
- `nativeApi.enabled` 缺省 `false`；写端点还要求 `nativeApi.writesEnabled=true`，两个开关独立。
- 复用设备 Cookie、上游 UpstreamSession、证书 pin 和同源 Origin；上游只见 Host 会话 Cookie，不见手机设备 Cookie。
- 时间线只投影白名单可见字段。隐藏 system/developer 指令、agent.inject、原始 projections、工具私有 meta 和未知 record 不透传。
- 普通 snapshot/历史页最多 100 条；单条 text/reasoning/arguments 各最多 16KiB；正文总预算 128KiB；上游普通响应/SSE 单帧最多 1MiB。
- SSE 同时打开 `session/follow` 和 `$events`，15 秒注释保活，慢消费者暂停上游 socket。
- 没有 ack/resume、Native 事件 ring buffer、上游 resume 承诺或真实 token delta 宣称；重连依赖新 snapshot。

详见 [Native API v1](native-api-v1.md)。

## 固定包构建与测试入口

```powershell
# 正式签名入口：release + Native，保持原包名/签名/产物名。
pwsh -File android\build.ps1
# 独立 debug + Native；WebView-only 对照用 -DebugSamePackage。
pwsh -File android\build.ps1 -Debug
# 固定测试包与 scratch-only 签名：
pwsh -File android\build-gradle-spike.ps1 -Variant debug -SigningMode isolated
# 同一隔离环境运行 Android JVM 测试（绝对 project-cache）：
pwsh -File android\build-gradle-spike.ps1 -Variant debug -SigningMode isolated -UnitTests
# android/build/gradle-spike/dist/dsh-remote-debug.apk
# 同包同证书 adb install -r，不换 applicationId / 测试签名
```

固定测试证书 SHA-256：`ad5f5d954398526d5c24389c141551e7c176b7367eb2d5b27c63c5dd88346ebb`。

隔离夹具通过 `run-as` 私有 stdin 文件导入配置，seed 后立即删除；不要把 Cookie 放进 adb 命令行，adbd 会记录命令：

```powershell
node scripts/native-android-fixture.mjs --output scratch\native-device-fixture.json
$testPackage = "top.d1studio.dshremote.debug"
Get-Content -Raw scratch\native-device-fixture.json |
  adb shell "run-as $testPackage sh -c 'umask 077; cat > files/native-fixture.json'"
adb shell am start -n top.d1studio.dshremote.debug/top.d1studio.dshremote.nativeui.NativeSessionsActivity `
  --es native_test_fixture_file native-fixture.json
```

## 已执行验证

### 自动测试

- `pnpm typecheck`：通过。
- `pnpm test:native-api`：20/20，通过；覆盖默认关闭、认证/Origin、列表、snapshot、边界、写 wire、SSE、历史、审批、user-questions/plan review、模型/权限、附件原始字节/receipt、远程目录、授权工作区 multipart/分片/越权/大小边界、Host 设置目录/schema 深页/总预算/revision 写入和日志脱敏。
- 完整 DSH 0.4.0-rc.1 Host + Gateway：1/1，通过；覆盖真实附件上传/receipt、带附件 prompt/cancel admission、requestId/附件元数据落账、真实图片标准化引用/二进制读取、远程目录/回环回退、授权工作区 list/readBytes multipart 与 Native BFF 全量/尾部分片逐字节对账、SSE opening snapshot 和既有协议回归。Host 设置实测 40 个 namespace，其中 21 个 autoGenerate 通用页；真实布尔保存、新 revision、旧 revision 409 和原值恢复通过。文件证据 `scratch/native-host-settings-verified-20261228/`。模型仍返回 `MISSING_CREDENTIAL`，未宣称真实模型回合成功。
- Android Native JVM：65/65，通过（配置、契约/归约、持久化、prompt wire、Markdown、通知/离线恢复、证书/设备恢复、launcher gate、WebView selection 恢复输入/JS 编码、10 项 TeX、工作区文件 DTO 与分块保存、5 项 Host 设置 schema/脱敏/严格标量与编辑编码、5 项 Room 缓存 round-trip/裁剪/损坏拒绝/字节预算/离线 capability）；最终 `--rerun-tasks` 无增量三变体 + 测试共 177 个 task 全执行成功。
- release / 独立 debug 包含 Native/Compose/OkHttp/Room 与非导出生产 Activity；`debugSamePackage` 的合并 Manifest/DEX 不含 Native/Compose/OkHttp/Room/Glass，最终禁用包扫描为 0。正式 `android/build.ps1` 默认进入 Gradle，`-LegacyManual` 隔离构建也通过且保持 WebView-only。
- 最新真实 STCP：原 MainActivity 认证后自动进入 Native，list/LIVE 详情通过；WebView action 回退后稳定 5 秒不回弹，全程 reverse 为空。证据 `scratch/native-launcher-settings-r2-20261228/`。
- smoke 21/21、edge 22/22、routes 23/23、session 21/21、security 23/23，通过。

### Android 17 真机与 Android Studio 模拟器（API 37）

- Native Composer 输入 → BFF → Host admission → 清草稿 → 权威快照出现提交文本；取消 admission 通过。
- SSE 后续 durable entry 无手动刷新自动出现；强制断流后恢复 LIVE，重复 id 只有一条。
- 历史旧页合并且不复制 live 消息。
- 工具参数/结果、Thinking 展开、approval Allow once → Host cancel → Composer 恢复通过。
- Host cancel 先于 HTTP 回执时，最终状态仍为 Host closed。
- 无进程死亡或新增 AndroidRuntime 错误；应用无当前夹具 Cookie 日志，UI 证据无 Cookie/projection/secret-call。
- 平板与 `Pixel_10` AVD 均通过完整 DSH 0.4 Host 的真实 STCP：list、空 LIVE、首条 prompt 落账、cancel、frps 停止/重启后的 SSE 恢复与 WebView 回退；全程无 adb reverse。
- AVD 额外通过 New → 远程 child 工作区 → Host create → 新卡片 → 空 LIVE 详情。拓扑与证据见 [真实 frpc 验收](native-real-frpc-verification.md)。
- AVD user-questions 协议场景通过：单选 Android、多选 Kotlin+Compose、自定义文本、Approve plan 与实际 `$events/result` 完全一致；记录 mux drop 后旧卡片失效并恢复 Composer，新事件代重新作答；提交后 Host cancel、Composer 恢复和 WebView 回退通过。证据在 `scratch/native-questions-emulator-v2-20261228/`。
- AVD 模型/权限通过：Fast/Pro 目录与 Low/High reasoning 读取、Pro/default-low 切换、Read only 切换、危险权限勾选前禁用且无 Host 写入、确认后仅一次 danger 写入；断线恢复 Pro + Full access，WebView 回退通过。证据在 `scratch/native-controls-emulator-20261228/`。
- AVD 附件/outbox 通过：SAF 导入、一次原始字节上传与 SHA-256 一致、attachment-only prompt 一次受理、持久文件 chip；ready 附件跨进程/重装恢复，未发草稿 force-stop 恢复且零 Host 写入；Host 落账后崩溃自动 requestId 对账、上游超时 UNKNOWN 手动对账均零重发。证据在 `scratch/native-attachments-emulator-20261228/`。
- AVD Markdown 通过：标题/inline、表格、diff、列表、引用、数学源码回退、Copy 和真实 https 链接点击打开 Chrome；Native 进程无 AndroidRuntime 错误。证据在 `scratch/native-markdown-emulator-20261228/`。
- AVD 图片通过：Compose 预览、Save image → SAF → Downloads，保存 PNG 与源文件 SHA-256 完全一致。证据在 `scratch/native-image-emulator-20261228/`。
- AVD 远程目录通过：New → Browse、默认隐藏/Show hidden、child 跳转、Select this directory、Create；Host 收到精确 `/home/fixture/child`。证据在 `scratch/native-directories-emulator-20261228/`。
- AVD 工作区文件通过：会话 Files 根目录、child 空态、Up、系统 Back 返回 LIVE、other Unsupported、Save → SAF → Downloads；固定 11 字节二进制（含 NUL/非 UTF-8）拉回后逐字节一致，SHA-256 `d968d5d3ac03622040adbc8b5477ea2429dc9567d574a68824a43828e0566b62`，仅一次 Host 读取且无 AndroidRuntime 错误。证据在 `scratch/native-workspace-files-emulator-20261228/`。
- AVD 同会话 WebView 恢复通过：从第二个 Native 会话 `native-ui-contracts` 回退，冷启动 MainActivity 等 Web READY 后仅一次 selection 写入/根页导航，最终 UI tree 为 `Web selection: native-ui-contracts`；持续 6 秒仍为 MainActivity/WebView，无 Native 回弹和 AndroidRuntime 错误。首轮简易夹具未满足官方 READY 探针，判为夹具无效而非功能通过；有效证据在 `scratch/native-webview-session-restore-r2-20261228/`。
- AVD Host 设置深页通过：目录区分 Native form / Plugin Web UI；`mode` safe→fast 保存后 revision 7→8，布尔 true→false 后 revision 8→9，权威值和目录 revision 同步。secret 仅显示未下载状态，复杂数组不显示原值；`settings-rejected` 保留输入且 revision 9 不变，系统 Back 丢弃未保存草稿；custom 页面进入 MainActivity/WebView，追加 5 秒无回弹。AndroidRuntime 无错误、证据敏感串扫描 clean。证据 `scratch/native-host-settings-emulator-20261228/`。
- AVD Room 可重建缓存通过：在线列表/时间线落 Room 后，移除同端口 reverse 并 force-stop 冷启动，列表和 durable 详情仍显示且有明确缓存时间/网络错误；New、Files、Send 均关闭，不显示旧审批。恢复 reverse 后显式 Refresh 回到 LIVE、Host writes/Files/当前审批，cached 标识消失。最终 APK 另复核离线 composer 提示和恢复，AndroidRuntime 0 行、敏感串扫描 0 命中。证据 `scratch/native-room-cache-emulator-20261228/`。
- Native 手机视觉补充矩阵：API 37、1080×2424、420dpi、字号 1.0，浅色/深色各采集列表/搜索、Markdown、Composer、模型/权限、Host 设置、审批、追问/计划审阅，共 30 状态。15/15 浅深对 XML 原文、文本和 bounds 完全一致，30/30 PNG 尺寸有效，AndroidRuntime 和敏感串扫描均为 0。它只补充 S03/S05/S09/S10/S11/S12 的指定 Native 表面，不替代原 WebView/平板/Glass S01–S13；报告与逐状态缺口见 `scratch/native-p0-visual/native-visual-report.json`。
- 最终固定签名 APK 复核：通知 ON→OFF→ON；后台 Host-question 通知固定文案/脱敏及 PendingIntent 回 Native；草稿旋转保留、重装恢复；在线和 Host 网络不可达时恢复摘要均为 34 字符且不显示正文；inline 公式、分数、根指数、求和上下限与矩阵源码回退通过。证据在 `scratch/native-launcher-settings-r2-20261228/`。
- AVD 连接恢复通过：错误证书 pin 显示 `certificate-untrusted` / Review certificate；恢复正确 pin 后进入 LIVE，fixture 吊销唯一临时设备并断流，超过最大退避后仍为 `ACTION REQUIRED · unauthenticated`，无新 events-ready，Re-pair device 回到 MainActivity 连接设置。证据在 `scratch/native-connection-recovery-20261228/`。

证据位于未入库的：

- `scratch/native-writes-device-20261228/`
- `scratch/native-sse-device-20261228/`
- `scratch/native-history-device-20261228/`
- `scratch/native-approval-device-20261228/`

## 尚未完成，不能称为完整 Harness 前端

- 真实模型流式回合、审批/追问的真实模型触发与 Web/Native 并发审批一致性。
- 私有普通文件附件仍无公开按 attachmentId 下载 RPC；当前只实现 Host 授权工作区文件，不将二者混同。
- 插件自定义 Host 设置工作流（账户/提供方等仍回退 WebView）、S01–S13 视觉矩阵、长时功耗/热稳定、Android 13/16 矩阵。
