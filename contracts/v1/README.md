# Native API v1 交互式实验契约

本目录定义默认关闭的 `/__dsh_remote__/native/v1/*` 共享契约。完整端点、SSE 和写请求说明见 `docs/native-api-v1.md`。

- `hello.schema.json` + `golden/hello.golden.json`：能力与独立写开关。
- `sessions.schema.json` + `golden/sessions.golden.json`：白名单会话列表。
- `session-snapshot.schema.json` + `golden/session-snapshot.golden.json`：opening snapshot 与固定切点历史页共用的 DTO。
- `user-question.schema.json` + `golden/user-question.golden.json`：单选、多选、自定义问题与 plan review SSE DTO。
- `session-controls.schema.json` + `golden/session-controls.golden.json`：模型/权限目录与会话 projection DTO。
- `attachment-upload.schema.json` + `golden/attachment-upload.golden.json`：文件/图片原始字节上传后的 Host staged receipt。
- `directories.schema.json` + `golden/directories.golden.json`：远程目录 path/home、面包屑、子目录和截断标记。
- `workspace-files.schema.json` + `golden/workspace-files.golden.json`：会话授权工作区一级文件/目录列表；文件内容使用有界原始字节分片端点。
- `error.schema.json`：固定错误信封。

## 能力声明

`list/detail/history/events/sessionControls/imageDownload/directoryBrowser/workspaceFiles=true`；`create/prompt/cancel/approvals/userQuestions/modelSelection/permissionSelection/attachmentUpload` 由 `nativeApi.writesEnabled` 决定。`eventAck/eventResume/realtimeTokenDelta=false`。SSE 重连使用新 opening snapshot，不声明 Native/Host resume。

## 时间线 DTO

成功页固定包含 `ok/apiVersion/sessionId/cursor/hasMore/entries/count/diagnostics`，`additionalProperties=false`。每页最多 100 条，`count=entries.length`。

entry 必含：`id/seq/role/timestamp/status/text/textTruncated`。

- role：`user/assistant/system/tool`。
- status：`running/completed/interrupted/error`。
- 可选丰富字段：`reasoning/reasoningTruncated/toolName/callId/arguments/argumentsTruncated/resultIsError/requestId/attachments`。
- `requestId` 仅来自 user-rpc 的合法 UUID，供 UNKNOWN outbox 精确对账；不得根据正文猜测。
- `attachments` 最多 16 项，仅含 kind/attachmentId/name/bytes/mediaType/width/height 白名单元数据，不含原始 content、Host 路径或文件字节。
- text/reasoning/arguments 各最多 16,384 UTF-16 code units；正文总预算 131,072。
- diagnostics 固定 `ignoredRecords/omittedEntries/truncatedTextEntries`，不包类型名或正文。

## 投影边界

- user 仅直接 `source.kind=user`；assistant 仅 `source.kind=model`；system 仅明确 noticeIndex。
- tool/call 投影 callId/name/arguments；tool/result 校验 callId 关联并投影可见文本/isError。
- 隐藏 user/developer/system 指令、原始 projections、插件 meta、附件字节和未知 record 不透传；附件仅投影白名单元数据。
- snapshot 只处理 opening append-origin 记录；SSE 另支持 append/replace entry。
- 普通上游响应和 SSE 单帧最多 1MiB；路径 session id 使用严格 ASCII 白名单。

## 工作区文件边界

- 列表与读取均使用 `workspaceFileScopeId=sessionId`，由 Host 对绝对路径执行授权；缺省根路径来自权威 `session/list` cwd。
- 目录最多 500 项；读取每次最多 256 KiB、单文件最多 32 MiB。Host `readBytes` 的 multipart metadata/bytes attachments 在 Gateway 内有界解码，不向 Android 暴露伪 base64 文本。
- 文件分片以 offset/size/eof/version 响应头核对，version 仅输出 SHA-256。客户端跨分片验证一致性，不自动重试变化或失败文件。
- 此能力只覆盖 Host 授权工作区文件；`session/attachment` 仍是图片专用，不宣称可按 attachmentId 下载私有普通附件。

## 验证

`pnpm test:native-api` 覆盖 golden 深度相等、字段白名单、边界、写 wire、SSE、历史和审批。完整 0.4 Host live 集成由 `scripts/native-p0-gateway.test.mjs` 提供。真实模型凭据与真实审批/追问场景仍是独立验收门。
