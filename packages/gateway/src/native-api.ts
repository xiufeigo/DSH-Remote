/**
 * Native BFF v1 交互式实验切片（默认关闭，写操作独立门禁）。
 *
 * 本文件只提供：
 *   - GET /__dsh_remote__/native/v1/hello                    能力协商（apiVersion/features/fallback/upstream）
 *   - GET /__dsh_remote__/native/v1/sessions                 DSH Adapter 的 session/list 只读投影
 *   - GET /__dsh_remote__/native/v1/sessions/{id}/snapshot   session/follow 首个 snapshot 的白名单时间线投影
 *   - GET /__dsh_remote__/native/v1/sessions/{id}/history    session/events 固定切点历史页
 *   - GET /__dsh_remote__/native/v1/sessions/{id}/events     follow + $events 的 SSE 投影
 *   - POST /__dsh_remote__/native/v1/sessions                 session/create（writesEnabled 独立门禁）
 *   - POST /__dsh_remote__/native/v1/sessions/{id}/prompts    session/prompt admission（同上）
 *   - POST /__dsh_remote__/native/v1/sessions/{id}/cancel     session/cancel admission（同上）
 *   - POST /__dsh_remote__/native/v1/sessions/{id}/attachments 原始字节流式上传与 staged receipt（同上）
 *   - GET  /__dsh_remote__/native/v1/sessions/{id}/files       Host session scope 授权工作区目录
 *   - GET  /__dsh_remote__/native/v1/sessions/{id}/file        有界 multipart RPC 解码与原始文件分片
 *   - GET  /__dsh_remote__/native/v1/settings                  Host 设置命名空间目录
 *   - GET/POST /__dsh_remote__/native/v1/settings/{ns}         脱敏通用深页与 revision-checked 单字段保存
 *
 * 边界：
 *   - 写端点除 nativeApi.enabled 外，还必须显式 nativeApi.writesEnabled=true；
 *   - user-questions/plan review 复用当前 $events 代；prompt 成功只代表 Host inbox admission，不自动重发；
 *   - 不实现 Native 自有事件 Hub/ack/resume；SSE 重连以 opening snapshot 重建状态，不宣称实时 token delta；
 *   - 上游调用复用现有 UpstreamSession 注入的会话 Cookie 与 proxy 的 Host/Origin
 *     回环改写规则，绝不把手机端设备 Cookie 或请求头透传给上游；
 *   - 日志只记录固定错误码，不记录 Cookie、token 或请求/响应正文。
 */

import http from "node:http";
import https from "node:https";
import net from "node:net";
import { randomBytes, randomUUID } from "node:crypto";
import { createHash } from "node:crypto";
import type { IncomingMessage, ServerResponse } from "node:http";
import type { Duplex } from "node:stream";
import { INTERNAL_PREFIX } from "./auth.ts";
import { FsBrowseError, listDirectory as listLocalDirectory } from "./fs-browse.ts";
import { buildUpstreamHeaders, type Upstream } from "./proxy.ts";
import type { SessionState } from "./session.ts";
import {
	decodeFrames,
	encodeClientFrame,
	OPCODE_CLOSE,
	OPCODE_CONTINUATION,
	OPCODE_PING,
	OPCODE_PONG,
	OPCODE_TEXT,
} from "./wsframe.ts";

export const NATIVE_API_PREFIX = `${INTERNAL_PREFIX}native/v1`;
export const NATIVE_API_VERSION = "v1";

const MAX_UPSTREAM_BODY_BYTES = 1024 * 1024;
const MAX_SESSION_ID_LENGTH = 256;
const MAX_SESSION_TITLE_LENGTH = 256;
const MAX_CWD_LENGTH = 4096;
const MAX_STATUS_LENGTH = 64;
const MAX_TIMESTAMP_STRING_LENGTH = 64;
const MAX_MESSAGE_ID_LENGTH = 256;
const MAX_NATIVE_REQUEST_BODY_BYTES = 128 * 1024;
const MAX_PROMPT_TEXT_LENGTH = 64 * 1024;
const MAX_CREATE_CWD_LENGTH = 4096;
const MAX_QUESTIONS = 16;
const MAX_QUESTION_OPTIONS = 32;
const MAX_QUESTION_TEXT_LENGTH = 4096;
const MAX_QUESTION_DETAIL_LENGTH = 16 * 1024;
const MAX_QUESTION_OPTION_LENGTH = 512;
const MAX_QUESTION_CUSTOM_LENGTH = 8192;
const MAX_MODEL_GROUPS = 64;
const MAX_MODELS_PER_GROUP = 128;
const MAX_REASONING_EFFORTS = 32;
const MAX_PERMISSION_OPTIONS = 64;
const MAX_PROMPT_ATTACHMENTS = 16;
const MAX_ATTACHMENT_NAME_LENGTH = 256;
const MAX_ATTACHMENT_UPLOAD_BYTES = 64 * 1024 * 1024;
const MAX_IMAGE_DOWNLOAD_BYTES = 16 * 1024 * 1024;
const MAX_IMAGE_UPSTREAM_RESPONSE_BYTES = 24 * 1024 * 1024;
const MAX_IMAGE_DIMENSION = 100_000;
const MAX_DIRECTORY_ENTRIES = 500;
const MAX_DIRECTORY_CRUMBS = 128;
const MAX_WORKSPACE_FILE_ENTRIES = 500;
const MAX_WORKSPACE_FILE_NAME_LENGTH = 1024;
const MAX_SETTINGS_NAMESPACES = 128;
const MAX_SETTINGS_FIELDS = 256;
const MAX_SETTINGS_SECRETS = 512;
const MAX_SETTINGS_DEPTH = 12;
const MAX_SETTINGS_PATH_SEGMENTS = 16;
const MAX_SETTINGS_PATH_SEGMENT_LENGTH = 256;
const MAX_SETTINGS_VALUE_LENGTH = 16 * 1024;
const MAX_SETTINGS_DESCRIPTION_LENGTH = 4 * 1024;
const MAX_SETTINGS_ENUM_OPTIONS = 64;
const MAX_SETTINGS_UPSTREAM_RESPONSE_BYTES = 4 * 1024 * 1024;
const MAX_SETTINGS_DETAIL_TEXT_LENGTH = 256 * 1024;
export const NATIVE_WORKSPACE_FILE_CHUNK_BYTES = 256 * 1024;
export const NATIVE_WORKSPACE_FILE_MAX_BYTES = 32 * 1024 * 1024;
const MAX_WORKSPACE_FILE_UPSTREAM_RESPONSE_BYTES = NATIVE_WORKSPACE_FILE_CHUNK_BYTES + 256 * 1024;
const MAX_MULTIPART_ATTACHMENTS = 16;
const REQUEST_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const NATIVE_SNAPSHOT_MAX_ENTRIES = 100;
export const NATIVE_SNAPSHOT_MAX_TEXT_LENGTH = 16 * 1024;
export const NATIVE_SNAPSHOT_MAX_TOTAL_TEXT_LENGTH = 128 * 1024;
const MAX_DIAGNOSTIC_COUNT = 1_000_000;
const SESSION_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._~-]{0,255}$/;

/** 是否为 Native API v1 路径（供 server 在内部早分支里显式分流）。 */
export function isNativeApiPath(pathname: string): boolean {
	return pathname === NATIVE_API_PREFIX || pathname.startsWith(`${NATIVE_API_PREFIX}/`);
}

export interface NativeUpstreamStatus {
	status: SessionState;
	managedSession: boolean;
}

export interface NativeSessionSummary {
	id: string;
	title?: string;
	updatedAt?: string | number;
	cwd?: string;
	agentAvailable?: boolean;
	running?: boolean;
	blank?: boolean;
	formatStatus?: string;
}

export interface NativeHelloResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	features: {
		hello: true;
		sessions: {
			list: true;
			detail: true;
			history: boolean;
			events: boolean;
			create: boolean;
			prompt: boolean;
			cancel: boolean;
		};
		eventAck: false;
		eventResume: false;
		realtimeTokenDelta: false;
		approvals: boolean;
		userQuestions: boolean;
		sessionControls: boolean;
		modelSelection: boolean;
		permissionSelection: boolean;
		attachmentUpload: boolean;
		imageDownload: true;
		directoryBrowser: true;
		workspaceFiles: true;
		hostSettings: true;
		hostSettingsMutation: boolean;
	};
	fallbackToWebView: true;
	upstream: NativeUpstreamStatus;
}

export interface NativeSessionsResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessions: NativeSessionSummary[];
	count: number;
}

export interface NativeDirectoryEntry {
	name: string;
	path: string;
	hidden: boolean;
}

export interface NativeDirectoryListingResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	path: string;
	home: string;
	crumbs: NativeDirectoryEntry[];
	entries: NativeDirectoryEntry[];
	truncated: boolean;
}

export interface NativeWorkspaceFileEntry {
	name: string;
	path: string;
	type: "file" | "directory" | "other";
	size?: number;
}

export interface NativeWorkspaceFileListingResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	path: string;
	root: boolean;
	entries: NativeWorkspaceFileEntry[];
	count: number;
	truncated: boolean;
}

export interface NativeWorkspaceFileChunk {
	data: Buffer;
	offset: number;
	bytes: number;
	eof: boolean;
	version: string;
}

export interface NativeHostSettingsNamespace {
	ns: string;
	autoGenerate: boolean;
	revision: number;
	userOverride: boolean;
	secretCount: number;
}

export interface NativeHostSettingsDirectoryResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	hostWritable: boolean;
	mutationsEnabled: boolean;
	namespaces: NativeHostSettingsNamespace[];
	count: number;
}

export type NativeHostSettingScalar = string | number | boolean | null;

export interface NativeHostSettingOption {
	value: string;
	label: string;
}

export interface NativeHostSettingField {
	path: string[];
	label: string;
	description?: string;
	kind: "boolean" | "number" | "string" | "enum" | "secret" | "unsupported";
	value?: NativeHostSettingScalar;
	options?: NativeHostSettingOption[];
	secretSet?: boolean;
	overridden: boolean;
}

export interface NativeHostSettingsDetailResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	ns: string;
	revision: number;
	hostWritable: boolean;
	mutationsEnabled: boolean;
	fields: NativeHostSettingField[];
	truncated: boolean;
}

export type NativeTimelineRole = "user" | "assistant" | "system" | "tool";
export type NativeTimelineStatus = "running" | "completed" | "interrupted" | "error";

/** Compose 可直接消费的稳定白名单条目；正文永远是有界纯文本，不含原始 content blocks。 */
export interface NativeTimelineAttachment {
	kind: "file" | "image";
	attachmentId: string;
	name?: string;
	bytes: number;
	mediaType?: "image/png" | "image/jpeg" | "image/webp" | "image/gif";
	width?: number;
	height?: number;
}

export interface NativeTimelineEntry {
	/** 上游 Message.id；不伪造缺失 id。 */
	id: string;
	/** 上游 Session event.seq，供列表稳定排序/去重。 */
	seq: number;
	role: NativeTimelineRole;
	/** Unix epoch milliseconds（上游 event.time）。 */
	timestamp: number;
	status: NativeTimelineStatus;
	/** 仅 text blocks，按顺序以换行连接；无正文时为空字符串。 */
	text: string;
	/** 单条或总文本预算是否截断了本条正文。 */
	textTruncated: boolean;
	/** 模型公开 reasoning 块；隐藏指令/developer 内容永不进入此字段。 */
	reasoning?: string;
	reasoningTruncated?: boolean;
	/** durable tool/call 与 tool/result 白名单关联信息。 */
	toolName?: string;
	callId?: string;
	arguments?: string;
	argumentsTruncated?: boolean;
	resultIsError?: boolean;
	/** Client-minted prompt identity for durable UNKNOWN reconciliation; never inferred from text. */
	requestId?: string;
	attachments?: NativeTimelineAttachment[];
}

export interface NativeSessionSnapshotResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	/** 上游首个真实 snapshot 的 inclusive sequence cursor；不是 Native resume token。 */
	cursor: number;
	/** 上游 snapshot 是否还有更老历史；本期没有分页/resume 端点。 */
	hasMore: boolean;
	entries: NativeTimelineEntry[];
	count: number;
	diagnostics: {
		/** 未投影的未知、内部或不适配 record 数（饱和计数，不记录类型名）。 */
		ignoredRecords: number;
		/** 因条目/总文本预算未输出的可投影条目数（饱和计数）。 */
		omittedEntries: number;
		/** 正文被截断的输出条目数（饱和计数）。 */
		truncatedTextEntries: number;
	};
}

export interface NativeLiveEntryEvent {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	type: "entry";
	operation: "append" | "replace";
	replaceStartSeq?: number;
	replaceEndSeq?: number;
	entry: NativeTimelineEntry;
}

export interface NativeMutationResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	requestId?: string;
	accepted: true;
}

export interface NativeApprovalRequestEvent {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	type: "approval";
	clientId: string;
	eventId: string;
	toolName: string;
	callId?: string;
	reason?: string;
}

export interface NativeQuestionOption {
	label: string;
	description?: string;
}

export interface NativeQuestionItem {
	id: string;
	question: string;
	detail?: string;
	header?: string;
	multiSelect: boolean;
	options: NativeQuestionOption[];
	planReview?: {
		approve: string;
		callId?: string;
	};
}

export interface NativeQuestionRequestEvent {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	type: "question";
	clientId: string;
	eventId: string;
	questions: NativeQuestionItem[];
}

export interface NativeQuestionAnswerItem {
	id: string;
	selected: string[];
	custom?: string;
}

export interface NativeModelSelection {
	provider: string;
	model: string;
	reasoningEffort?: string;
}

export interface NativeModelCatalogModel {
	id: string;
	name: string;
	description?: string;
	reasoningEfforts: Array<{ id: string; name: string }>;
	defaultReasoningEffort?: string;
}

export interface NativeModelCatalogGroup {
	id: string;
	name: string;
	models: NativeModelCatalogModel[];
}

export interface NativePermissionOption {
	value: string;
	name: string;
	description?: string;
}

export interface NativeSessionControlsResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	asOfSeq?: number;
	lastUsedModel?: NativeModelSelection;
	pendingModel?: NativeModelSelection;
	currentPermission?: string;
	defaultModel: NativeModelSelection;
	modelGroups: NativeModelCatalogGroup[];
	modelFailureCount: number;
	defaultPermission: string;
	permissionOptions: NativePermissionOption[];
}

export interface NativeModelMutationResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	selected: NativeModelSelection;
	accepted: true;
}

export interface NativePermissionMutationResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	currentValue: string;
	accepted: true;
}

interface NativeImageContent {
	data: Buffer;
	mediaType: "image/png" | "image/jpeg" | "image/webp" | "image/gif";
}

export interface NativeAttachmentUploadResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	receiptId: string;
	kind: "file" | "image";
	attachmentId: string;
	name?: string;
	bytes: number;
	mediaType?: "image/png" | "image/jpeg" | "image/webp" | "image/gif";
	width?: number;
	height?: number;
}

export interface NativeInteractionResponse {
	ok: true;
	apiVersion: typeof NATIVE_API_VERSION;
	sessionId: string;
	eventId: string;
	accepted: true;
	closureObserved: false;
}

export type NativeApiErrorCode =
	| "attachment-invalid"
	| "attachment-too-large"
	| "capability-unavailable"
	| "cross-origin-rejected"
	| "internal-error"
	| "invalid-request"
	| "invalid-session-id"
	| "method-not-allowed"
	| "not-found"
	| "rate-limited"
	| "settings-conflict"
	| "settings-rejected"
	| "unauthenticated"
	| "upstream-http-error"
	| "upstream-invalid-response"
	| "upstream-rpc-error"
	| "upstream-rpc-unavailable"
	| "upstream-timeout"
	| "upstream-unauthorized"
	| "upstream-unavailable"
	| "workspace-file-denied"
	| "workspace-file-too-large"
	| "writes-disabled";

export interface NativeErrorResponse {
	ok: false;
	error: {
		code: NativeApiErrorCode;
		message: string;
	};
}

/** 内部适配错误：携带对外的固定状态码与错误码，不包含上游正文。 */
class NativeAdapterError extends Error {
	readonly status: number;
	readonly code: NativeApiErrorCode;
	readonly upstreamCode?: string;

	constructor(status: number, code: NativeApiErrorCode, message: string, upstreamCode?: string) {
		super(message);
		this.name = "NativeAdapterError";
		this.status = status;
		this.code = code;
		this.upstreamCode = upstreamCode;
	}
}

export interface NativeApiServiceOptions {
	/** 解析上游并复用 UpstreamSession/edge 对端 Cookie 注入。 */
	resolveUpstream: () => Promise<Upstream>;
	/** 只读暴露当前会话适配状态。 */
	upstreamStatus: () => NativeUpstreamStatus;
	/** 单次上游 RPC 的总超时（毫秒），由 config 归一化后传入。 */
	timeoutMs: number;
	/** 独立显式写门禁，不允许从 enabled 推断。 */
	writesEnabled?: boolean;
	log?: (line: string) => void;
}

interface UpstreamHttpResult {
	status: number;
	body: string;
	bodyBytes: Buffer;
	contentType: string;
}

/** 把上游 JSON 响应收束为有界字符串；超限/超时/中断分别映射为固定错误码。 */
function postUpstreamJson(
	upstream: Upstream,
	path: string,
	body: string,
	timeoutMs: number,
	maxResponseBytes = MAX_UPSTREAM_BODY_BYTES,
): Promise<UpstreamHttpResult> {
	const payload = Buffer.from(body, "utf8");
	// 复用 proxy.ts 的回环寻址与 Cookie 规则：Host/Origin 改写为上游 authority，
	// 剥离设备 Cookie，仅注入 UpstreamSession/edge 已换好的上游会话 Cookie。
	const syntheticReq = {
		method: "POST",
		url: path,
		headers: {
			host: `${upstream.host}:${String(upstream.port)}`,
			origin: `http://${upstream.host}:${String(upstream.port)}`,
			accept: "application/json",
			"content-type": "application/json",
		},
	} as unknown as IncomingMessage;
	const headers = buildUpstreamHeaders(syntheticReq, upstream);
	headers["content-length"] = String(payload.length);
	const transport = upstream.tls === true ? https : http;
	const options: https.RequestOptions = {
		host: upstream.host,
		port: upstream.port,
		method: "POST",
		path,
		headers,
		agent: false,
		...(upstream.tls === true
			? {
				rejectUnauthorized: false,
				...(net.isIP(upstream.host) ? {} : { servername: upstream.host }),
			}
			: {}),
	};

	return new Promise<UpstreamHttpResult>((resolve, reject) => {
		let settled = false;
		let req: http.ClientRequest | undefined;
		const timer = setTimeout(() => {
			fail(504, "upstream-timeout", "上游响应超时");
			req?.destroy();
		}, timeoutMs);
		timer.unref();

		const settle = () => {
			if (settled) return false;
			settled = true;
			clearTimeout(timer);
			return true;
		};
		const fail = (status: number, code: NativeApiErrorCode, message: string) => {
			if (!settle()) return;
			reject(new NativeAdapterError(status, code, message));
		};
		const succeed = (value: UpstreamHttpResult) => {
			if (!settle()) return;
			resolve(value);
		};

		try {
			req = transport.request(options, (res) => {
				const status = res.statusCode ?? 502;
				const chunks: Buffer[] = [];
				let total = 0;
				res.on("data", (chunk: Buffer) => {
					total += chunk.length;
					if (total > maxResponseBytes) {
						fail(502, "upstream-invalid-response", "上游响应超出大小限制");
						res.destroy();
						return;
					}
					chunks.push(chunk);
				});
				res.on("end", () => {
					const bodyBytes = Buffer.concat(chunks);
					succeed({ status, body: bodyBytes.toString("utf8"), bodyBytes, contentType: String(res.headers["content-type"] ?? "") });
				});
				res.on("error", () => fail(502, "upstream-unavailable", "上游响应中断"));
				res.on("aborted", () => fail(502, "upstream-unavailable", "上游响应中断"));
			});
			req.on("error", () => fail(502, "upstream-unavailable", "上游不可达"));
			req.end(payload);
		} catch {
			fail(502, "upstream-unavailable", "上游不可达");
		}
	});
}

/** Stream one bounded Native upload to the Host raw-byte route without buffering file contents in the Gateway. */
function postUpstreamUpload(
	upstream: Upstream,
	path: string,
	input: IncomingMessage,
	timeoutMs: number,
): Promise<UpstreamHttpResult> {
	const syntheticReq = {
		method: "POST",
		url: path,
		headers: {
			host: `${upstream.host}:${String(upstream.port)}`,
			origin: `http://${upstream.host}:${String(upstream.port)}`,
			accept: "application/json",
			"content-type": "application/octet-stream",
		},
	} as unknown as IncomingMessage;
	const headers = buildUpstreamHeaders(syntheticReq, upstream);
	const declared = input.headers["content-length"];
	if (typeof declared === "string") headers["content-length"] = declared;
	const transport = upstream.tls === true ? https : http;
	const options: https.RequestOptions = {
		host: upstream.host,
		port: upstream.port,
		method: "POST",
		path,
		headers,
		agent: false,
		...(upstream.tls === true
			? { rejectUnauthorized: false, ...(net.isIP(upstream.host) ? {} : { servername: upstream.host }) }
			: {}),
	};
	return new Promise<UpstreamHttpResult>((resolve, reject) => {
		let settled = false;
		let uploaded = 0;
		let upstreamRequest: http.ClientRequest | undefined;
		const timer = setTimeout(() => fail(new NativeAdapterError(504, "upstream-timeout", "上游附件上传超时")), timeoutMs);
		timer.unref();
		const settle = () => {
			if (settled) return false;
			settled = true;
			clearTimeout(timer);
			return true;
		};
		const fail = (error: NativeAdapterError) => {
			if (!settle()) return;
			try { upstreamRequest?.destroy(); } catch { /* 已关闭 */ }
			input.resume();
			reject(error);
		};
		const succeed = (value: UpstreamHttpResult) => {
			if (!settle()) return;
			resolve(value);
		};
		try {
			upstreamRequest = transport.request(options, (response) => {
				const status = response.statusCode ?? 502;
				const chunks: Buffer[] = [];
				let total = 0;
				response.on("data", (chunk: Buffer) => {
					if (settled) return;
					total += chunk.length;
					if (total > MAX_UPSTREAM_BODY_BYTES) {
						fail(new NativeAdapterError(502, "upstream-invalid-response", "上游附件回执超出大小限制"));
						response.destroy();
						return;
					}
					chunks.push(chunk);
				});
				response.once("end", () => {
				const bodyBytes = Buffer.concat(chunks);
				succeed({ status, body: bodyBytes.toString("utf8"), bodyBytes, contentType: String(response.headers["content-type"] ?? "") });
			});
				response.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游附件回执中断")));
				response.once("aborted", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游附件回执中断")));
			});
			upstreamRequest.once("drain", () => { if (!settled) input.resume(); });
			upstreamRequest.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游附件上传不可达")));
			input.on("data", (chunk: Buffer) => {
				if (settled) return;
				uploaded += chunk.length;
				if (uploaded > MAX_ATTACHMENT_UPLOAD_BYTES) {
					fail(new NativeAdapterError(413, "attachment-too-large", "附件超过 64 MiB Native 上限"));
					return;
				}
				if (upstreamRequest?.write(chunk) === false) input.pause();
			});
			input.once("end", () => { if (!settled) upstreamRequest?.end(); });
			input.once("aborted", () => fail(new NativeAdapterError(400, "invalid-request", "附件上传被中断")));
			input.once("error", () => fail(new NativeAdapterError(400, "invalid-request", "附件上传读取失败")));
		} catch {
			fail(new NativeAdapterError(502, "upstream-unavailable", "上游附件上传不可达"));
		}
	});
}

function upstreamUnauthorized(upstream: Upstream): NativeAdapterError {
	try {
		const renewed = upstream.onUnauthorized?.();
		if (renewed instanceof Promise) renewed.catch(() => {});
	} catch {
		// 触发重铸失败不影响固定错误返回。
	}
	return new NativeAdapterError(502, "upstream-unauthorized", "上游会话认证失败");
}

function upstreamHttpError(status: number, upstream: Upstream): NativeAdapterError {
	if (status === 401) return upstreamUnauthorized(upstream);
	if (status === 404) return new NativeAdapterError(502, "upstream-rpc-unavailable", "上游未提供所需 RPC");
	if (status !== 200 && status !== 101) {
		return new NativeAdapterError(502, "upstream-http-error", "上游返回异常状态");
	}
	return new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 握手不符合预期");
}

function upstreamStreamError(code: unknown): NativeAdapterError {
	if (code === "session/not-found") return new NativeAdapterError(404, "not-found", "会话不存在");
	if (code === "gateway/service-unavailable" || code === "gateway/invocation-unavailable" || code === "gateway/definition-unavailable") {
		return new NativeAdapterError(502, "upstream-rpc-unavailable", "上游未提供 session/follow");
	}
	return new NativeAdapterError(502, "upstream-rpc-error", "上游 session/follow 返回失败");
}

/**
 * 用固定 remote.mux open 帧读取 session/follow 的首个 snapshot。
 * 不开放调用方 method/payload/cursor，收到 snapshot 后立即关闭；超时与帧/响应字节均有上限。
 */
function getUpstreamSessionSnapshot(upstream: Upstream, sessionId: string, timeoutMs: number): Promise<unknown> {
	const path = "/api/remote.mux";
	const streamId = "native-snapshot";
	const websocketKey = randomBytes(16).toString("base64");
	const expectedAccept = createHash("sha1")
		.update(`${websocketKey}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`)
		.digest("base64");
	const syntheticReq = {
		method: "GET",
		url: path,
		headers: {
			host: `${upstream.host}:${String(upstream.port)}`,
			origin: `http://${upstream.host}:${String(upstream.port)}`,
			accept: "application/json",
			connection: "Upgrade",
			upgrade: "websocket",
			"sec-websocket-key": websocketKey,
			"sec-websocket-version": "13",
		},
	} as unknown as IncomingMessage;
	const headers = buildUpstreamHeaders(syntheticReq, upstream);
	// buildUpstreamHeaders 按普通 HTTP 代理规则剥离逐跳头；这里为本请求明确重建。
	headers["connection"] = "Upgrade";
	headers["upgrade"] = "websocket";
	const transport = upstream.tls === true ? https : http;
	const options: https.RequestOptions = {
		host: upstream.host,
		port: upstream.port,
		method: "GET",
		path,
		headers,
		agent: false,
		...(upstream.tls === true
			? {
				rejectUnauthorized: false,
				...(net.isIP(upstream.host) ? {} : { servername: upstream.host }),
			}
			: {}),
	};

	return new Promise<unknown>((resolve, reject) => {
		let settled = false;
		let req: http.ClientRequest | undefined;
		let socket: Duplex | undefined;
		let receivedBytes = 0;
		let buffered = Buffer.alloc(0);
		let fragmented = false;
		let fragments: Buffer[] = [];
		const timer = setTimeout(() => fail(new NativeAdapterError(504, "upstream-timeout", "上游响应超时")), timeoutMs);
		timer.unref();

		const settle = () => {
			if (settled) return false;
			settled = true;
			clearTimeout(timer);
			return true;
		};
		const fail = (error: NativeAdapterError) => {
			if (!settle()) return;
			try {
				socket?.destroy();
				req?.destroy();
			} catch {
				// 固定错误已经确定，清理失败不改变响应。
			}
			reject(error);
		};
		const succeed = (snapshot: unknown) => {
			if (!settle()) return;
			try {
				socket?.end(encodeClientFrame(OPCODE_CLOSE, Buffer.alloc(0), randomBytes(4)));
			} catch {
				try {
					socket?.destroy();
				} catch {
					// 已完成首帧读取。
				}
			}
			resolve(snapshot);
		};
		const clientFrame = (opcode: number, payload: Buffer) => encodeClientFrame(opcode, payload, randomBytes(4));

		const handleMessage = (payload: Buffer) => {
			if (settled) return;
			let parsed: unknown;
			try {
				parsed = JSON.parse(payload.toString("utf8"));
			} catch {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 mux 帧不是合法 JSON"));
				return;
			}
			if (!isRecord(parsed)) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 mux 帧信封不符合预期"));
				return;
			}
			if (parsed["streamId"] !== streamId) return;
			if (parsed["type"] === "error") {
				const error = parsed["error"];
				fail(upstreamStreamError(isRecord(error) ? error["code"] : undefined));
				return;
			}
			if (parsed["type"] === "end") {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游在 snapshot 前结束了流"));
				return;
			}
			if (parsed["type"] !== "item") return;
			const value = parsed["value"];
			if (!isRecord(value)) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 mux item 不符合预期"));
				return;
			}
			if (value["type"] === "error") {
				fail(upstreamStreamError(value["code"]));
				return;
			}
			if (value["type"] === "snapshot") succeed(value);
			// 首帧之前的未知 item 不透传也不直接采用；有总超时/字节上限兜底。
		};

		const handleData = (chunk: Buffer) => {
			if (settled || chunk.length === 0) return;
			receivedBytes += chunk.length;
			if (receivedBytes > MAX_UPSTREAM_BODY_BYTES) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游响应超出大小限制"));
				return;
			}
			buffered = Buffer.concat([buffered, chunk]);
			const decoded = decodeFrames(buffered);
			if (!decoded.ok) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 帧非法"));
				return;
			}
			buffered = decoded.rest;
			for (const frame of decoded.frames) {
				if (settled) return;
				if (frame.masked) {
					fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 帧非法"));
					return;
				}
				if (frame.opcode === OPCODE_PING) {
					try {
						socket?.write(clientFrame(OPCODE_PONG, frame.payload));
					} catch {
						fail(new NativeAdapterError(502, "upstream-unavailable", "上游响应中断"));
					}
					continue;
				}
				if (frame.opcode === OPCODE_PONG) continue;
				if (frame.opcode === OPCODE_CLOSE) {
					fail(new NativeAdapterError(502, "upstream-unavailable", "上游在 snapshot 前关闭了连接"));
					return;
				}
				if (frame.opcode === OPCODE_TEXT) {
					if (fragmented) {
						fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 分片非法"));
						return;
					}
					if (frame.fin) handleMessage(frame.payload);
					else {
						fragmented = true;
						fragments = [frame.payload];
					}
					continue;
				}
				if (frame.opcode === OPCODE_CONTINUATION && fragmented) {
					fragments.push(frame.payload);
					if (frame.fin) {
						const payload = Buffer.concat(fragments);
						fragmented = false;
						fragments = [];
						handleMessage(payload);
					}
					continue;
				}
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 帧类型不符合预期"));
				return;
			}
		};

		try {
			req = transport.request(options);
			req.once("upgrade", (response, upgradedSocket, head) => {
				if (settled) return;
				if (response.statusCode !== 101 || response.headers["sec-websocket-accept"] !== expectedAccept) {
					fail(upstreamHttpError(response.statusCode ?? 502, upstream));
					upgradedSocket.destroy();
					return;
				}
				socket = upgradedSocket;
				socket.on("data", handleData);
				socket.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游响应中断")));
				socket.once("end", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游响应中断")));
				socket.once("close", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游响应中断")));
				const open = JSON.stringify({
					type: "open",
					streamId,
					endpoint: "session/follow",
					payload: { args: { request: { address: { kind: "session", sessionId } } } },
				});
				try {
					socket.write(clientFrame(OPCODE_TEXT, Buffer.from(open, "utf8")));
				} catch {
					fail(new NativeAdapterError(502, "upstream-unavailable", "上游不可达"));
					return;
				}
				if (head.length > 0) handleData(head);
			});
			req.once("response", (response) => {
				response.resume();
				fail(upstreamHttpError(response.statusCode ?? 502, upstream));
			});
			req.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游不可达")));
			req.end();
		} catch {
			fail(new NativeAdapterError(502, "upstream-unavailable", "上游不可达"));
		}
	});
}

function streamUpstreamSessionFollow(
	upstream: Upstream,
	sessionId: string,
	handshakeTimeoutMs: number,
	res: ServerResponse,
): Promise<void> {
	const path = "/api/remote.mux";
	const streamId = "native-events";
	const globalEventsStreamId = "native-global-events";
	const websocketKey = randomBytes(16).toString("base64");
	const expectedAccept = createHash("sha1")
		.update(`${websocketKey}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`)
		.digest("base64");
	const syntheticReq = {
		method: "GET", url: path,
		headers: {
			host: `${upstream.host}:${String(upstream.port)}`,
			origin: `http://${upstream.host}:${String(upstream.port)}`,
			accept: "application/json", connection: "Upgrade", upgrade: "websocket",
			"sec-websocket-key": websocketKey, "sec-websocket-version": "13",
		},
	} as unknown as IncomingMessage;
	const headers = buildUpstreamHeaders(syntheticReq, upstream);
	headers["connection"] = "Upgrade";
	headers["upgrade"] = "websocket";
	const transport = upstream.tls === true ? https : http;
	const options: https.RequestOptions = {
		host: upstream.host, port: upstream.port, method: "GET", path, headers, agent: false,
		...(upstream.tls === true ? {
			rejectUnauthorized: false,
			...(net.isIP(upstream.host) ? {} : { servername: upstream.host }),
		} : {}),
	};
	return new Promise<void>((resolve, reject) => {
		let settled = false;
		let upgraded = false;
		let req: http.ClientRequest | undefined;
		let socket: Duplex | undefined;
		let buffered = Buffer.alloc(0);
		let fragmented = false;
		let fragments: Buffer[] = [];
		let fragmentBytes = 0;
		let eventClientId: string | undefined;
		let heartbeat: NodeJS.Timeout | undefined;
		const timer = setTimeout(() => fail(new NativeAdapterError(504, "upstream-timeout", "上游事件流握手超时")), handshakeTimeoutMs);
		timer.unref();
		const cleanup = () => {
			clearTimeout(timer);
			if (heartbeat !== undefined) clearInterval(heartbeat);
			try { socket?.destroy(); } catch { /* 已关闭 */ }
			try { req?.destroy(); } catch { /* 已关闭 */ }
		};
		const finish = () => {
			if (settled) return;
			settled = true;
			cleanup();
			resolve();
		};
		const fail = (error: NativeAdapterError) => {
			if (settled) return;
			if (!upgraded) {
				settled = true;
				cleanup();
				reject(error);
				return;
			}
			if (!res.destroyed && !res.writableEnded) {
				res.write(`event: stream-error\ndata: ${JSON.stringify({ code: error.code })}\n\n`);
				res.end();
			}
			finish();
		};
		const emit = (event: string, payload: unknown) => {
			if (settled || res.destroyed || res.writableEnded) return;
			const accepted = res.write(`event: ${event}\ndata: ${JSON.stringify(payload)}\n\n`);
			if (!accepted) {
				socket?.pause();
				res.once("drain", () => {
					if (!settled && !res.destroyed) socket?.resume();
				});
			}
		};
		const clientFrame = (opcode: number, payload: Buffer) => encodeClientFrame(opcode, payload, randomBytes(4));
		const handleMessage = (payload: Buffer) => {
			if (settled) return;
			try {
				const parsed: unknown = JSON.parse(payload.toString("utf8"));
				if (!isRecord(parsed)) return;
				const incomingStreamId = parsed["streamId"];
				if (incomingStreamId !== streamId && incomingStreamId !== globalEventsStreamId) return;
				if (parsed["type"] === "error") {
					const error = parsed["error"];
					fail(upstreamStreamError(isRecord(error) ? error["code"] : undefined));
					return;
				}
				if (parsed["type"] === "end") {
					fail(new NativeAdapterError(502, "upstream-unavailable", "上游事件流已结束"));
					return;
				}
				if (parsed["type"] !== "item") return;
				const value = parsed["value"];
				if (!isRecord(value)) throw new NativeAdapterError(502, "upstream-invalid-response", "上游事件 item 非法");
				if (value["type"] === "error") {
					fail(upstreamStreamError(value["code"]));
					return;
				}
				if (incomingStreamId === globalEventsStreamId) {
					if (value["type"] === "ready") {
						eventClientId = boundedString(value["clientId"], MAX_MESSAGE_ID_LENGTH);
						return;
					}
					if (value["type"] === "emit" && (value["event"] === "llm/models-updated"
						|| value["event"] === "permission-presets/catalog-changed")) {
						emit("catalog-invalidate", {
							ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "catalog-invalidate",
						});
						return;
					}
					if (value["type"] === "cancel") {
						const eventId = boundedString(value["eventId"], MAX_MESSAGE_ID_LENGTH);
						if (eventId !== undefined) {
							emit("approval-cancel", {
								ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "approval-cancel", eventId,
							});
							emit("interaction-cancel", {
								ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "interaction-cancel", eventId,
							});
						}
						return;
					}
					if (value["type"] === "waterfall" && value["event"] === "user-questions/request"
						&& value["agentId"] === sessionId && eventClientId !== undefined) {
						const question = mapQuestionRequest(value, sessionId, eventClientId);
						if (question !== undefined) emit("question", question);
						return;
					}
					if (value["type"] === "waterfall" && value["event"] === "approval/request"
						&& value["agentId"] === sessionId && eventClientId !== undefined) {
						const eventId = boundedString(value["eventId"], MAX_MESSAGE_ID_LENGTH);
						const request = value["request"];
						const toolName = isRecord(request) ? boundedString(request["toolName"], MAX_SESSION_TITLE_LENGTH) : undefined;
						if (eventId !== undefined && toolName !== undefined && isRecord(request)) {
							const callId = boundedString(request["callId"], MAX_MESSAGE_ID_LENGTH);
							const reason = boundedString(request["reason"], MAX_CREATE_CWD_LENGTH);
							const approval: NativeApprovalRequestEvent = {
								ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "approval",
								clientId: eventClientId, eventId, toolName,
								...(callId !== undefined ? { callId } : {}),
								...(reason !== undefined ? { reason } : {}),
							};
							emit("approval", approval);
						}
					}
					return;
				}
				if (value["type"] === "snapshot") {
					emit("snapshot", parseSessionSnapshot(value, sessionId));
					return;
				}
				if (value["type"] === "event") {
					const live = mapLiveTimelineEvent(value, sessionId);
					if (live !== undefined) emit("entry", live);
					const activity = mapSessionActivity(value, sessionId);
					if (activity !== undefined) emit("activity", activity);
					const event = value["event"];
					if (isRecord(event) && safeSequence(event["seq"]) && ["model/selection", "permission/preset", "sandbox/mode", "approval/policy"].includes(String(event["type"]))) {
						emit("controls-invalidate", {
							ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "controls-invalidate", seq: event["seq"],
						});
					}
				}
				// process-local assistant-stream/未知帧不透传；durable snapshot/event 才是本期权威源。
			} catch (error) {
				fail(error instanceof NativeAdapterError
					? error
					: new NativeAdapterError(502, "upstream-invalid-response", "上游事件帧不是合法 JSON"));
			}
		};
		const handleData = (chunk: Buffer) => {
			if (settled || chunk.length === 0) return;
			if (buffered.length + chunk.length + fragmentBytes > MAX_UPSTREAM_BODY_BYTES) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游事件帧超出大小限制"));
				return;
			}
			buffered = Buffer.concat([buffered, chunk]);
			const decoded = decodeFrames(buffered);
			if (!decoded.ok) {
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 帧非法"));
				return;
			}
			buffered = decoded.rest;
			for (const frame of decoded.frames) {
				if (settled) return;
				if (frame.masked) {
					fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 帧非法"));
					return;
				}
				if (frame.opcode === OPCODE_PING) {
					socket?.write(clientFrame(OPCODE_PONG, frame.payload));
					continue;
				}
				if (frame.opcode === OPCODE_PONG) continue;
				if (frame.opcode === OPCODE_CLOSE) {
					fail(new NativeAdapterError(502, "upstream-unavailable", "上游关闭了事件流"));
					return;
				}
				if (frame.opcode === OPCODE_TEXT && !fragmented) {
					if (frame.fin) handleMessage(frame.payload);
					else {
						fragmented = true;
						fragments = [frame.payload];
						fragmentBytes = frame.payload.length;
					}
					continue;
				}
				if (frame.opcode === OPCODE_CONTINUATION && fragmented) {
					fragments.push(frame.payload);
					fragmentBytes += frame.payload.length;
					if (fragmentBytes > MAX_UPSTREAM_BODY_BYTES) {
						fail(new NativeAdapterError(502, "upstream-invalid-response", "上游事件帧超出大小限制"));
						return;
					}
					if (frame.fin) {
						const payload = Buffer.concat(fragments);
						fragmented = false;
						fragments = [];
						fragmentBytes = 0;
						handleMessage(payload);
					}
					continue;
				}
				fail(new NativeAdapterError(502, "upstream-invalid-response", "上游 WebSocket 分片非法"));
				return;
			}
		};
		res.once("close", finish);
		try {
			req = transport.request(options);
			req.once("upgrade", (response, upgradedSocket, head) => {
				if (settled) return;
				if (response.statusCode !== 101 || response.headers["sec-websocket-accept"] !== expectedAccept) {
					fail(upstreamHttpError(response.statusCode ?? 502, upstream));
					upgradedSocket.destroy();
					return;
				}
				upgraded = true;
				clearTimeout(timer);
				socket = upgradedSocket;
				res.writeHead(200, {
					"content-type": "text/event-stream; charset=utf-8",
					"cache-control": "no-store, no-transform",
					"connection": "keep-alive",
					"x-accel-buffering": "no",
					"x-content-type-options": "nosniff",
				});
				res.flushHeaders();
				heartbeat = setInterval(() => {
					if (!settled && !res.destroyed && !res.writableEnded) res.write(": native-keepalive\n\n");
				}, 15_000);
				heartbeat.unref();
				socket.on("data", handleData);
				socket.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游事件流中断")));
				socket.once("end", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游事件流中断")));
				socket.once("close", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游事件流中断")));
				const open = JSON.stringify({
					type: "open", streamId, endpoint: "session/follow",
					payload: { args: { request: { address: { kind: "session", sessionId } } } },
				});
				socket.write(clientFrame(OPCODE_TEXT, Buffer.from(open, "utf8")));
				const globalOpen = JSON.stringify({
					type: "open", streamId: globalEventsStreamId, endpoint: "$events", payload: { args: {} },
				});
				socket.write(clientFrame(OPCODE_TEXT, Buffer.from(globalOpen, "utf8")));
				if (head.length > 0) handleData(head);
			});
			req.once("response", (response) => {
				response.resume();
				fail(upstreamHttpError(response.statusCode ?? 502, upstream));
			});
			req.once("error", () => fail(new NativeAdapterError(502, "upstream-unavailable", "上游不可达")));
			req.end();
		} catch {
			fail(new NativeAdapterError(502, "upstream-unavailable", "上游不可达"));
		}
	});
}

function isRecord(value: unknown): value is Record<string, unknown> {
	return value !== null && typeof value === "object" && !Array.isArray(value);
}

function boundedString(value: unknown, maxLength: number): string | undefined {
	return typeof value === "string" && value.length > 0 && value.length <= maxLength ? value : undefined;
}

/**
 * 把上游 session 条目投影为白名单 DTO：未知字段一律忽略，缺失必要 id 的条目丢弃。
 * 0.4 实测标准标题仅位于 projections.values.title（string | null）；仅提取有界非空字符串，
 * 不透传 projections 包装/其他值，也不猜测兼容顶层 title、name、summary 或任意扩展字段。
 */
function mapSessionSummary(raw: unknown): NativeSessionSummary | undefined {
	if (!isRecord(raw)) return undefined;
	const id = boundedString(raw["sessionId"], MAX_SESSION_ID_LENGTH);
	if (id === undefined) return undefined;
	const out: NativeSessionSummary = { id };
	const projections = raw["projections"];
	const projectionValues = isRecord(projections) ? projections["values"] : undefined;
	if (isRecord(projectionValues)) {
		const title = boundedString(projectionValues["title"], MAX_SESSION_TITLE_LENGTH);
		if (title !== undefined) out.title = title;
	}
	const updatedAt = raw["updatedAt"];
	if (typeof updatedAt === "string") {
		if (updatedAt.length <= MAX_TIMESTAMP_STRING_LENGTH) out.updatedAt = updatedAt;
	} else if (typeof updatedAt === "number" && Number.isFinite(updatedAt)) {
		out.updatedAt = updatedAt;
	}
	const cwd = boundedString(raw["cwd"], MAX_CWD_LENGTH);
	if (cwd !== undefined) out.cwd = cwd;
	const agentAvailable = raw["agentAvailable"];
	if (typeof agentAvailable === "boolean") out.agentAvailable = agentAvailable;
	const running = raw["running"];
	if (typeof running === "boolean") out.running = running;
	const blank = raw["blank"];
	if (typeof blank === "boolean") out.blank = blank;
	const formatStatus = boundedString(raw["formatStatus"], MAX_STATUS_LENGTH);
	if (formatStatus !== undefined) out.formatStatus = formatStatus;
	return out;
}

function parseSessionListEnvelope(rawBody: string, expectedRpcId: string): NativeSessionSummary[] {
	let parsed: unknown;
	try {
		parsed = JSON.parse(rawBody);
	} catch {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游响应不是合法 JSON");
	}
	if (!isRecord(parsed) || parsed["type"] !== "server-response" || parsed["rpcId"] !== expectedRpcId) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游 RPC 信封不符合预期");
	}
	const result = parsed["result"];
	if (!isRecord(result) || result["ok"] !== true) {
		throw new NativeAdapterError(502, "upstream-rpc-error", "上游 session/list 返回失败");
	}
	const value = result["value"];
	if (!isRecord(value) || !Array.isArray(value["items"])) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游 session/list 响应缺少 items");
	}
	const sessions: NativeSessionSummary[] = [];
	for (const item of value["items"]) {
		const summary = mapSessionSummary(item);
		if (summary !== undefined) sessions.push(summary);
	}
	return sessions;
}

function saturatingIncrement(value: number): number {
	return Math.min(MAX_DIAGNOSTIC_COUNT, value + 1);
}

function safeSequence(value: unknown): value is number {
	return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 && !Object.is(value, -0);
}

function textPrefix(value: string, maxLength: number): string {
	if (value.length <= maxLength) return value;
	let end = maxLength;
	// 不制造孤立高代理项；截断事实由 textTruncated/diagnostics 明示。
	if (end > 0 && /[\uD800-\uDBFF]/.test(value[end - 1] ?? "")) end -= 1;
	return value.slice(0, end);
}

function textBlocks(content: unknown, selectedIndices?: ReadonlySet<number>): string {
	if (!Array.isArray(content)) return "";
	const parts: string[] = [];
	for (let index = 0; index < content.length; index++) {
		if (selectedIndices !== undefined && !selectedIndices.has(index)) continue;
		const block: unknown = content[index];
		if (isRecord(block) && block["type"] === "text" && typeof block["text"] === "string") {
			parts.push(block["text"]);
		}
	}
	return parts.join("\n");
}

function reasoningBlocks(content: unknown): string {
	if (!Array.isArray(content)) return "";
	const parts: string[] = [];
	for (const block of content) {
		if (isRecord(block) && block["type"] === "reasoning" && typeof block["text"] === "string") parts.push(block["text"]);
	}
	return parts.join("\n");
}

function attachmentBlocks(content: unknown): NativeTimelineAttachment[] {
	if (!Array.isArray(content)) return [];
	const attachments: NativeTimelineAttachment[] = [];
	for (const block of content) {
		if (attachments.length >= MAX_PROMPT_ATTACHMENTS) break;
		if (!isRecord(block)) continue;
		const kind = block["type"];
		if (kind !== "file" && kind !== "image") continue;
		const attachment = block["attachment"];
		if (!isRecord(attachment)) continue;
		const attachmentId = boundedString(attachment["attachmentId"], MAX_MESSAGE_ID_LENGTH);
		const bytes = attachment["bytes"];
		if (attachmentId === undefined || !safeSequence(bytes)) continue;
		if (kind === "file") {
			const name = boundedString(attachment["name"], MAX_ATTACHMENT_NAME_LENGTH);
			if (name === undefined) continue;
			attachments.push({ kind, attachmentId, name, bytes });
			continue;
		}
		const rawMediaType = attachment["mediaType"];
		if (!["image/png", "image/jpeg", "image/webp", "image/gif"].includes(String(rawMediaType))) continue;
		const width = attachment["width"];
		const height = attachment["height"];
		if (!safeSequence(width) || !safeSequence(height)) continue;
		const name = boundedString(attachment["name"], MAX_ATTACHMENT_NAME_LENGTH);
		attachments.push({
			kind, attachmentId, bytes, mediaType: rawMediaType as "image/png" | "image/jpeg" | "image/webp" | "image/gif",
			width, height, ...(name !== undefined ? { name } : {}),
		});
	}
	return attachments;
}

function systemNoticeIndices(message: Record<string, unknown>): Set<number> | undefined {
	const source = message["source"];
	if (!isRecord(source) || source["kind"] !== "system-prompt" || !Array.isArray(source["sections"])) return undefined;
	const indices = new Set<number>();
	for (const section of source["sections"]) {
		if (!isRecord(section) || !Array.isArray(section["noticeIndex"])) continue;
		for (const index of section["noticeIndex"]) {
			if (safeSequence(index)) indices.add(index);
		}
	}
	return indices.size > 0 ? indices : undefined;
}

/** 仅识别有 Host 0.4 类型证据的用户可见消息与 durable 工具记录。 */
function mapTimelineRecord(raw: unknown, allowReplace = false): (Omit<NativeTimelineEntry, "textTruncated" | "reasoningTruncated" | "argumentsTruncated">) | undefined {
	if (!isRecord(raw) || raw["type"] !== "event" || !isRecord(raw["event"])) return undefined;
	const event = raw["event"];
	const replace = isRecord(event["surfaceOp"]) && event["surfaceOp"]["op"] === "replace"
		&& safeSequence(event["surfaceOp"]["startSeq"]) && safeSequence(event["surfaceOp"]["endSeq"]);
	if ((event["surfaceOp"] !== "append" && !(allowReplace && replace)) || !safeSequence(event["seq"]) || !safeSequence(event["time"])) return undefined;
	const type = event["type"];
	if (!["user/message", "assistant/message", "system/message", "tool/call", "tool/result"].includes(String(type))) return undefined;
	const data = event["data"];
	if (!isRecord(data)) return undefined;
	if (type === "tool/call") {
		const callId = boundedString(data["callId"], MAX_MESSAGE_ID_LENGTH);
		const toolName = boundedString(data["name"], MAX_SESSION_TITLE_LENGTH);
		if (callId === undefined || toolName === undefined || typeof data["arguments"] !== "string") return undefined;
		return {
			id: callId, seq: event["seq"], role: "tool", timestamp: event["time"], status: "running",
			text: "", toolName, callId, arguments: data["arguments"],
		};
	}
	const message = type === "user/message" ? data : data["message"];
	if (!isRecord(message)) return undefined;
	const id = boundedString(message["id"], MAX_MESSAGE_ID_LENGTH);
	if (id === undefined || !Array.isArray(message["content"])) return undefined;
	if (type === "tool/result") {
		const source = message["source"];
		const callId = boundedString(message["toolCallId"], MAX_MESSAGE_ID_LENGTH);
		if (message["role"] !== "tool" || callId === undefined || !isRecord(source)
			|| source["kind"] !== "tool" || source["callId"] !== callId) return undefined;
		const resultIsError = message["isError"] === true;
		return {
			id, seq: event["seq"], role: "tool", timestamp: event["time"], status: resultIsError ? "error" : "completed",
			text: textBlocks(message["content"]), callId, resultIsError,
		};
	}
	let role: NativeTimelineRole;
	let text: string;
	let reasoning: string | undefined;
	let requestId: string | undefined;
	if (type === "user/message") {
		const source = message["source"];
		if (message["role"] !== "user" || !isRecord(source) || source["kind"] !== "user") return undefined;
		role = "user";
		text = textBlocks(message["content"]);
		const rpcId = boundedString(source["rpcId"], 36);
		if (rpcId !== undefined && REQUEST_ID_PATTERN.test(rpcId)) requestId = rpcId;
	} else if (type === "assistant/message") {
		const source = message["source"];
		if (message["role"] !== "assistant" || !isRecord(source) || source["kind"] !== "model") return undefined;
		role = "assistant";
		text = textBlocks(message["content"]);
		reasoning = reasoningBlocks(message["content"]) || undefined;
	} else {
		if (message["role"] !== "system") return undefined;
		const notices = systemNoticeIndices(message);
		if (notices === undefined) return undefined;
		role = "system";
		text = textBlocks(message["content"], notices);
	}
	const attachments = role === "system" ? [] : attachmentBlocks(message["content"]);
	return {
		id,
		seq: event["seq"],
		role,
		timestamp: event["time"],
		status: type === "assistant/message" && data["interrupted"] === true ? "interrupted" : "completed",
		text,
		...(reasoning !== undefined ? { reasoning } : {}),
		...(requestId !== undefined ? { requestId } : {}),
		...(attachments.length > 0 ? { attachments } : {}),
	};
}

function boundTimelineEntry(
	mapped: Omit<NativeTimelineEntry, "textTruncated" | "reasoningTruncated" | "argumentsTruncated">,
	textLimit = NATIVE_SNAPSHOT_MAX_TEXT_LENGTH,
): NativeTimelineEntry {
	const text = textPrefix(mapped.text, textLimit);
	const reasoning = mapped.reasoning === undefined ? undefined : textPrefix(mapped.reasoning, NATIVE_SNAPSHOT_MAX_TEXT_LENGTH);
	const args = mapped.arguments === undefined ? undefined : textPrefix(mapped.arguments, NATIVE_SNAPSHOT_MAX_TEXT_LENGTH);
	return {
		...mapped,
		text,
		textTruncated: text.length !== mapped.text.length,
		...(reasoning !== undefined ? { reasoning, reasoningTruncated: reasoning.length !== mapped.reasoning?.length } : {}),
		...(args !== undefined ? { arguments: args, argumentsTruncated: args.length !== mapped.arguments?.length } : {}),
	};
}

function mapLiveTimelineEvent(raw: unknown, sessionId: string): NativeLiveEntryEvent | undefined {
	const mapped = mapTimelineRecord(raw, true);
	if (mapped === undefined || !isRecord(raw) || !isRecord(raw["event"])) return undefined;
	const surfaceOp = raw["event"]["surfaceOp"];
	const replacing = isRecord(surfaceOp) && surfaceOp["op"] === "replace";
	const out: NativeLiveEntryEvent = {
		ok: true,
		apiVersion: NATIVE_API_VERSION,
		sessionId,
		type: "entry",
		operation: replacing ? "replace" : "append",
		entry: boundTimelineEntry(mapped),
	};
	if (replacing && isRecord(surfaceOp)) {
		out.replaceStartSeq = surfaceOp["startSeq"] as number;
		out.replaceEndSeq = surfaceOp["endSeq"] as number;
	}
	return out;
}

function mapSessionActivity(raw: unknown, sessionId: string): Record<string, unknown> | undefined {
	if (!isRecord(raw) || raw["type"] !== "event" || !isRecord(raw["event"])) return undefined;
	const event = raw["event"];
	if (!safeSequence(event["seq"]) || (event["type"] !== "turn/start" && event["type"] !== "turn/end")) return undefined;
	let state = "running";
	if (event["type"] === "turn/end") {
		const data = event["data"];
		const reason = isRecord(data) ? data["reason"] : undefined;
		state = isRecord(reason) && reason["kind"] === "error" ? "error" : "idle";
	}
	return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "activity", seq: event["seq"], state };
}

function mapQuestionRequest(
	value: Record<string, unknown>,
	sessionId: string,
	clientId: string,
): NativeQuestionRequestEvent | undefined {
	const eventId = boundedString(value["eventId"], MAX_MESSAGE_ID_LENGTH);
	const request = value["request"];
	if (eventId === undefined || !isRecord(request) || !Array.isArray(request["questions"])) return undefined;
	const rawQuestions = request["questions"];
	if (rawQuestions.length === 0 || rawQuestions.length > MAX_QUESTIONS) return undefined;
	const questions: NativeQuestionItem[] = [];
	const questionIds = new Set<string>();
	for (const raw of rawQuestions) {
		if (!isRecord(raw)) return undefined;
		const id = boundedString(raw["id"], MAX_MESSAGE_ID_LENGTH);
		const question = boundedString(raw["question"], MAX_QUESTION_TEXT_LENGTH);
		if (id === undefined || question === undefined || questionIds.has(id)) return undefined;
		questionIds.add(id);
		const detail = boundedString(raw["detail"], MAX_QUESTION_DETAIL_LENGTH);
		const header = boundedString(raw["header"], MAX_SESSION_TITLE_LENGTH);
		const rawOptions = raw["options"] ?? [];
		if (!Array.isArray(rawOptions) || rawOptions.length > MAX_QUESTION_OPTIONS) return undefined;
		const options: NativeQuestionOption[] = [];
		const labels = new Set<string>();
		for (const rawOption of rawOptions) {
			if (!isRecord(rawOption)) return undefined;
			const label = boundedString(rawOption["label"], MAX_QUESTION_OPTION_LENGTH);
			if (label === undefined || labels.has(label)) return undefined;
			labels.add(label);
			const description = boundedString(rawOption["description"], MAX_QUESTION_TEXT_LENGTH);
			options.push({ label, ...(description !== undefined ? { description } : {}) });
		}
		let planReview: NativeQuestionItem["planReview"];
		const intent = raw["intent"];
		if (isRecord(intent) && intent["kind"] === "plan-review") {
			const approve = boundedString(intent["approve"], MAX_QUESTION_OPTION_LENGTH);
			if (approve !== undefined && labels.has(approve)) {
				const callId = boundedString(intent["callId"], MAX_MESSAGE_ID_LENGTH);
				planReview = { approve, ...(callId !== undefined ? { callId } : {}) };
			}
		}
		questions.push({
			id, question, multiSelect: raw["multiSelect"] === true, options,
			...(detail !== undefined ? { detail } : {}),
			...(header !== undefined ? { header } : {}),
			...(planReview !== undefined ? { planReview } : {}),
		});
	}
	return {
		ok: true, apiVersion: NATIVE_API_VERSION, sessionId, type: "question", clientId, eventId, questions,
	};
}

function parseSessionSnapshot(raw: unknown, sessionId: string): NativeSessionSnapshotResponse {
	if (!isRecord(raw) || raw["type"] !== "snapshot" || !Array.isArray(raw["records"])) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游 snapshot 响应缺少 records");
	}
	const header = raw["header"];
	if (!isRecord(header) || header["id"] !== sessionId) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游 snapshot 会话身份不匹配");
	}
	return parseTimelineRecords(raw["records"], sessionId, raw["cursor"], raw["hasMore"]);
}

function parseTimelineRecords(
	records: unknown[],
	sessionId: string,
	cursor: unknown,
	hasMore: unknown,
): NativeSessionSnapshotResponse {
	if (!(cursor === -1 || safeSequence(cursor)) || typeof hasMore !== "boolean") {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游游标或分页标记非法");
	}
	const entries: NativeTimelineEntry[] = [];
	let ignoredRecords = 0;
	let omittedEntries = 0;
	let truncatedTextEntries = 0;
	let totalTextLength = 0;
	for (const record of records) {
		const mapped = mapTimelineRecord(record);
		if (mapped === undefined) {
			ignoredRecords = saturatingIncrement(ignoredRecords);
			continue;
		}
		if (entries.length >= NATIVE_SNAPSHOT_MAX_ENTRIES
			|| (mapped.text.length > 0 && totalTextLength >= NATIVE_SNAPSHOT_MAX_TOTAL_TEXT_LENGTH)) {
			omittedEntries = saturatingIncrement(omittedEntries);
			continue;
		}
		const remaining = NATIVE_SNAPSHOT_MAX_TOTAL_TEXT_LENGTH - totalTextLength;
		const limit = Math.min(NATIVE_SNAPSHOT_MAX_TEXT_LENGTH, remaining);
		const entry = boundTimelineEntry(mapped, limit);
		if (entry.textTruncated || entry.reasoningTruncated === true || entry.argumentsTruncated === true) {
			truncatedTextEntries = saturatingIncrement(truncatedTextEntries);
		}
		totalTextLength += entry.text.length;
		entries.push(entry);
	}
	return {
		ok: true,
		apiVersion: NATIVE_API_VERSION,
		sessionId,
		cursor,
		hasMore,
		entries,
		count: entries.length,
		diagnostics: { ignoredRecords, omittedEntries, truncatedTextEntries },
	};
}

interface NativeRawSettingsSecret {
	path: string[];
	set: boolean;
}

interface NativeRawSettingsNamespace {
	ns: string;
	autoGenerate: boolean;
	schema: Record<string, unknown>;
	value: Record<string, unknown>;
	user?: unknown;
	revision: number;
	secrets: NativeRawSettingsSecret[];
}

interface NativeRawSettingsDocument {
	writable: boolean;
	namespaces: NativeRawSettingsNamespace[];
}

function validSettingsPath(raw: unknown, allowEmpty = false): string[] | undefined {
	if (!Array.isArray(raw) || (!allowEmpty && raw.length === 0) || raw.length > MAX_SETTINGS_PATH_SEGMENTS) return undefined;
	const path: string[] = [];
	for (const segment of raw) {
		if (typeof segment !== "string" || segment.length === 0 || segment.length > MAX_SETTINGS_PATH_SEGMENT_LENGTH || segment.includes("\0")) return undefined;
		path.push(segment);
	}
	return path;
}

function settingsPathKey(path: readonly string[]): string {
	return JSON.stringify(path);
}

function settingsValueAt(root: unknown, path: readonly string[]): { present: boolean; value?: unknown } {
	if (root === undefined) return { present: false };
	let current: unknown = root;
	for (const segment of path) {
		if (!isRecord(current) || !Object.hasOwn(current, segment)) return { present: false };
		current = current[segment];
	}
	return { present: true, value: current };
}

function parseSettingsDocument(value: Record<string, unknown>): NativeRawSettingsDocument {
	if (typeof value["writable"] !== "boolean" || !Array.isArray(value["namespaces"]) || value["namespaces"].length > MAX_SETTINGS_NAMESPACES) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "Host 设置目录结构非法");
	}
	const namespaces: NativeRawSettingsNamespace[] = [];
	const ids = new Set<string>();
	for (const raw of value["namespaces"]) {
		if (!isRecord(raw)) continue;
		const ns = boundedString(raw["ns"], MAX_SESSION_ID_LENGTH);
		const revision = raw["revision"];
		const rawSecrets = raw["secrets"];
		if (ns === undefined || !SESSION_ID_PATTERN.test(ns) || ids.has(ns) || typeof raw["autoGenerate"] !== "boolean"
			|| !safeSequence(revision) || !isRecord(raw["schema"]) || !isRecord(raw["value"]) || raw["applies"] !== "live"
			|| !Array.isArray(rawSecrets) || rawSecrets.length > MAX_SETTINGS_SECRETS) continue;
		const secrets: NativeRawSettingsSecret[] = [];
		let valid = true;
		for (const rawSecret of rawSecrets) {
			if (!isRecord(rawSecret) || typeof rawSecret["set"] !== "boolean") { valid = false; break; }
			const path = validSettingsPath(rawSecret["path"], true);
			if (path === undefined) { valid = false; break; }
			secrets.push({ path, set: rawSecret["set"] });
		}
		if (!valid) continue;
		ids.add(ns);
		namespaces.push({
			ns,
			autoGenerate: raw["autoGenerate"],
			schema: raw["schema"],
			value: raw["value"],
			...(raw["user"] !== undefined ? { user: raw["user"] } : {}),
			revision,
			secrets,
		});
	}
	return { writable: value["writable"], namespaces };
}

function settingsSchemaResolver(schema: Record<string, unknown>): (ref: unknown) => Record<string, unknown> | undefined {
	const refs = isRecord(schema["refs"]) ? schema["refs"] : undefined;
	return (ref: unknown) => {
		if ((typeof ref !== "number" && typeof ref !== "string") || String(ref).length > 32 || refs === undefined) return undefined;
		const node = refs[String(ref)];
		return isRecord(node) && typeof node["type"] === "string" ? node : undefined;
	};
}

function projectSettingsFields(namespace: NativeRawSettingsNamespace): { fields: NativeHostSettingField[]; truncated: boolean } {
	const resolve = settingsSchemaResolver(namespace.schema);
	const root = resolve(namespace.schema["uid"]);
	if (root === undefined) throw new NativeAdapterError(502, "upstream-invalid-response", "Host 设置 schema 非法");
	const secrets = new Map<string, boolean>();
	for (const secret of namespace.secrets) secrets.set(settingsPathKey(secret.path), secret.set);
	const fields: NativeHostSettingField[] = [];
	let truncated = false;
	let textLength = 0;
	let budgetExhausted = false;
	const addField = (field: NativeHostSettingField): void => {
		if (budgetExhausted) return;
		const fieldLength = JSON.stringify(field).length;
		if (fields.length >= MAX_SETTINGS_FIELDS || textLength + fieldLength > MAX_SETTINGS_DETAIL_TEXT_LENGTH) {
			truncated = true;
			budgetExhausted = true;
			return;
		}
		fields.push(field);
		textLength += fieldLength;
	};
	const visit = (ref: unknown, path: string[], depth: number): void => {
		if (budgetExhausted) return;
		if (fields.length >= MAX_SETTINGS_FIELDS || depth > MAX_SETTINGS_DEPTH || path.length > MAX_SETTINGS_PATH_SEGMENTS) {
			truncated = true;
			return;
		}
		const node = resolve(ref);
		if (node === undefined) {
			addField({ path, label: path.at(-1) ?? namespace.ns, kind: "unsupported", overridden: settingsValueAt(namespace.user, path).present });
			return;
		}
		const secret = secrets.get(settingsPathKey(path));
		const meta = isRecord(node["meta"]) ? node["meta"] : undefined;
		if (secret !== undefined || meta?.["role"] === "secret") {
			addField({
				path, label: path.at(-1) ?? namespace.ns, kind: "secret",
				...(secret !== undefined ? { secretSet: secret } : {}),
				overridden: settingsValueAt(namespace.user, path).present,
			});
			return;
		}
		if (node["type"] === "object") {
			const dict = isRecord(node["dict"]) ? node["dict"] : undefined;
			if (dict === undefined) {
				addField({ path, label: path.at(-1) ?? namespace.ns, kind: "unsupported", overridden: settingsValueAt(namespace.user, path).present });
				return;
			}
			const entries = Object.entries(dict);
			if (entries.length === 0) {
				addField({ path, label: path.at(-1) ?? namespace.ns, kind: "unsupported", overridden: settingsValueAt(namespace.user, path).present });
				return;
			}
			for (const [key, child] of entries) {
				if (key.length === 0 || key.length > MAX_SETTINGS_PATH_SEGMENT_LENGTH || key.includes("\0")) {
					truncated = true;
					continue;
				}
				visit(child, [...path, key], depth + 1);
			}
			return;
		}
		const label = typeof meta?.["title"] === "string" && meta["title"].length > 0 && meta["title"].length <= MAX_SESSION_TITLE_LENGTH
			? meta["title"] : path.at(-1) ?? namespace.ns;
		const rawDescription = meta?.["description"];
		const description = typeof rawDescription === "string" && rawDescription.length > 0 && rawDescription.length <= MAX_SETTINGS_DESCRIPTION_LENGTH
			? rawDescription : undefined;
		const overridden = settingsValueAt(namespace.user, path).present;
		const current = settingsValueAt(namespace.value, path);
		const value = current.present ? current.value : null;
		const base = { path, label, ...(description !== undefined ? { description } : {}), overridden };
		if (node["type"] === "boolean" && (typeof value === "boolean" || value === null)) {
			addField({ ...base, kind: "boolean", value });
			return;
		}
		if (node["type"] === "number" && ((typeof value === "number" && Number.isFinite(value)) || value === null)) {
			addField({ ...base, kind: "number", value });
			return;
		}
		if (node["type"] === "string" && ((typeof value === "string" && value.length <= MAX_SETTINGS_VALUE_LENGTH) || value === null)) {
			addField({ ...base, kind: "string", value });
			return;
		}
		if (node["type"] === "union" && Array.isArray(node["list"]) && node["list"].length > 0 && node["list"].length <= MAX_SETTINGS_ENUM_OPTIONS) {
			const options: NativeHostSettingOption[] = [];
			const values = new Set<string>();
			for (const itemRef of node["list"]) {
				const item = resolve(itemRef);
				const option = item?.["type"] === "const" ? item["value"] : undefined;
				if (typeof option !== "string" || option.length === 0 || option.length > MAX_SETTINGS_VALUE_LENGTH || values.has(option)) {
					options.length = 0;
					break;
				}
				values.add(option);
				options.push({ value: option, label: option });
			}
			if (options.length > 0 && (value === null || (typeof value === "string" && values.has(value)))) {
				addField({ ...base, kind: "enum", value, options });
				return;
			}
		}
		addField({ ...base, kind: "unsupported" });
	};
	visit(namespace.schema["uid"], [], 0);
	return { fields, truncated };
}

function settingsDetail(namespace: NativeRawSettingsNamespace, hostWritable: boolean, mutationsEnabled: boolean): NativeHostSettingsDetailResponse {
	const projected = projectSettingsFields(namespace);
	return {
		ok: true,
		apiVersion: NATIVE_API_VERSION,
		ns: namespace.ns,
		revision: namespace.revision,
		hostWritable,
		mutationsEnabled,
		fields: projected.fields,
		truncated: projected.truncated,
	};
}

type NativeUpstreamRpcMethod = "session/create" | "session/prompt" | "session/cancel" | "session/events"
	| "session/projections" | "session/selectModel" | "models/catalog" | "permissionPresets/catalog" | "permissionPresets/set" | "session/attachment"
	| "directoryPicker/list" | "workspaceFiles/list" | "workspaceFiles/readBytes" | "settings/describe" | "settings/mutate";

function parseModelSelection(raw: unknown): NativeModelSelection | undefined {
	if (!isRecord(raw)) return undefined;
	const provider = boundedString(raw["provider"], MAX_SESSION_TITLE_LENGTH);
	const model = boundedString(raw["model"], MAX_SESSION_TITLE_LENGTH);
	if (provider === undefined || model === undefined) return undefined;
	const reasoningEffort = boundedString(raw["reasoningEffort"], MAX_STATUS_LENGTH);
	return { provider, model, ...(reasoningEffort !== undefined ? { reasoningEffort } : {}) };
}

function parseModelCatalog(value: Record<string, unknown>): Pick<NativeSessionControlsResponse, "defaultModel" | "modelGroups" | "modelFailureCount"> {
	const defaultModel = parseModelSelection(value["default"]);
	if (defaultModel === undefined || !Array.isArray(value["groups"])) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "模型目录缺少 default/groups");
	}
	const rawGroups = value["groups"];
	if (rawGroups.length > MAX_MODEL_GROUPS) throw new NativeAdapterError(502, "upstream-invalid-response", "模型目录组过多");
	const modelGroups: NativeModelCatalogGroup[] = [];
	for (const rawGroup of rawGroups) {
		if (!isRecord(rawGroup)) continue;
		const id = boundedString(rawGroup["id"], MAX_SESSION_TITLE_LENGTH);
		const name = boundedString(rawGroup["name"], MAX_SESSION_TITLE_LENGTH);
		if (id === undefined || name === undefined || !Array.isArray(rawGroup["models"]) || rawGroup["models"].length > MAX_MODELS_PER_GROUP) continue;
		const models: NativeModelCatalogModel[] = [];
		for (const rawModel of rawGroup["models"]) {
			if (!isRecord(rawModel)) continue;
			const modelId = boundedString(rawModel["id"], MAX_SESSION_TITLE_LENGTH);
			const modelName = boundedString(rawModel["name"], MAX_SESSION_TITLE_LENGTH);
			if (modelId === undefined || modelName === undefined) continue;
			const description = boundedString(rawModel["description"], MAX_CWD_LENGTH);
			const reasoning = rawModel["reasoning"];
			const efforts: Array<{ id: string; name: string }> = [];
			let defaultReasoningEffort: string | undefined;
			if (isRecord(reasoning)) {
				const rawEfforts = reasoning["efforts"];
				if (Array.isArray(rawEfforts) && rawEfforts.length <= MAX_REASONING_EFFORTS) {
					for (const rawEffort of rawEfforts) {
						if (!isRecord(rawEffort)) continue;
						const effortId = boundedString(rawEffort["id"], MAX_STATUS_LENGTH);
						const effortName = boundedString(rawEffort["name"], MAX_SESSION_TITLE_LENGTH);
						if (effortId !== undefined && effortName !== undefined) efforts.push({ id: effortId, name: effortName });
					}
				}
				defaultReasoningEffort = boundedString(reasoning["defaultEffort"], MAX_STATUS_LENGTH);
			}
			models.push({
				id: modelId, name: modelName, reasoningEfforts: efforts,
				...(description !== undefined ? { description } : {}),
				...(defaultReasoningEffort !== undefined ? { defaultReasoningEffort } : {}),
			});
		}
		modelGroups.push({ id, name, models });
	}
	const failures = value["failures"];
	return {
		defaultModel,
		modelGroups,
		modelFailureCount: Array.isArray(failures) ? Math.min(failures.length, MAX_DIAGNOSTIC_COUNT) : 0,
	};
}

function parsePermissionCatalog(value: Record<string, unknown>): Pick<NativeSessionControlsResponse, "defaultPermission" | "permissionOptions"> {
	const defaultPermission = boundedString(value["defaultPreset"], MAX_SESSION_TITLE_LENGTH);
	if (defaultPermission === undefined || !Array.isArray(value["options"]) || value["options"].length > MAX_PERMISSION_OPTIONS) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "权限目录不符合预期");
	}
	const permissionOptions: NativePermissionOption[] = [];
	for (const raw of value["options"]) {
		if (!isRecord(raw)) continue;
		const optionValue = boundedString(raw["value"], MAX_SESSION_TITLE_LENGTH);
		const name = boundedString(raw["name"], MAX_SESSION_TITLE_LENGTH);
		if (optionValue === undefined || name === undefined) continue;
		const description = boundedString(raw["description"], MAX_CWD_LENGTH);
		permissionOptions.push({ value: optionValue, name, ...(description !== undefined ? { description } : {}) });
	}
	return { defaultPermission, permissionOptions };
}

function parseSessionControlProjection(value: Record<string, unknown>): Pick<NativeSessionControlsResponse, "asOfSeq" | "lastUsedModel" | "pendingModel" | "currentPermission"> {
	const values = value["values"];
	if (!isRecord(values)) return {};
	const asOfSeq = safeSequence(value["asOfSeq"]) ? value["asOfSeq"] : undefined;
	const model = isRecord(values["modelSelection"]) ? values["modelSelection"] : undefined;
	const lastUsedModel = model === undefined ? undefined : parseModelSelection(model["lastUsed"]);
	const pendingModel = model === undefined ? undefined : parseModelSelection(model["next"] ?? model["pending"]);
	const permissions = values["permissions"];
	const currentPermission = isRecord(permissions) ? boundedString(permissions["currentValue"], MAX_SESSION_TITLE_LENGTH) : undefined;
	return {
		...(asOfSeq !== undefined ? { asOfSeq } : {}),
		...(lastUsedModel !== undefined ? { lastUsedModel } : {}),
		...(pendingModel !== undefined ? { pendingModel } : {}),
		...(currentPermission !== undefined ? { currentPermission } : {}),
	};
}

async function parseUpstreamRpcValue(response: UpstreamHttpResult, rpcId: string, method: NativeUpstreamRpcMethod): Promise<Record<string, unknown>> {
	let value: unknown;
	if (response.contentType.split(";", 1)[0]?.trim().toLowerCase() === "multipart/form-data") {
		try {
			const bytes = new Uint8Array(response.bodyBytes.length);
			bytes.set(response.bodyBytes);
			const form = await new Response(bytes, { headers: { "content-type": response.contentType } }).formData();
			const fields = new Map<string, string | Blob>();
			for (const [name, field] of form.entries()) {
				if (fields.has(name) || fields.size >= MAX_MULTIPART_ATTACHMENTS + 1) throw new TypeError("duplicate or excess fields");
				fields.set(name, field);
			}
			const metadata = fields.get("metadata");
			fields.delete("metadata");
			if (typeof metadata !== "string") throw new TypeError("missing metadata");
			const parsed: unknown = JSON.parse(metadata);
			if (!isRecord(parsed) || parsed["type"] !== "server-response" || parsed["rpcId"] !== rpcId
				|| !isRecord(parsed["result"]) || parsed["result"]["ok"] !== true || !Array.isArray(parsed["attachments"])
				|| parsed["attachments"].length === 0 || parsed["attachments"].length > MAX_MULTIPART_ATTACHMENTS) {
				throw new TypeError("invalid multipart envelope");
			}
			const root: Record<string, unknown> = { value: parsed["result"]["value"] };
			for (const rawAttachment of parsed["attachments"]) {
				if (!isRecord(rawAttachment) || rawAttachment["codec"] !== "bytes"
					|| typeof rawAttachment["part"] !== "string" || rawAttachment["part"].length > 128
					|| !Array.isArray(rawAttachment["path"]) || rawAttachment["path"].length > 64) {
					throw new TypeError("invalid attachment metadata");
				}
				const part = fields.get(rawAttachment["part"]);
				fields.delete(rawAttachment["part"]);
				if (typeof part === "string" || part === undefined) throw new TypeError("missing byte part");
				let parent: Record<PropertyKey, unknown> | unknown[] = root;
				let key: string | number = "value";
				for (const rawSegment of rawAttachment["path"]) {
					const current: unknown = Reflect.get(parent, key);
					if (typeof current !== "object" || current === null) throw new TypeError("invalid attachment path");
					if (Array.isArray(current)) {
						if (typeof rawSegment !== "number" || !Number.isSafeInteger(rawSegment) || rawSegment < 0 || rawSegment >= current.length) {
							throw new TypeError("invalid array attachment path");
						}
					} else if (typeof rawSegment !== "string" || !Object.hasOwn(current, rawSegment)) {
						throw new TypeError("invalid object attachment path");
					}
					parent = current as Record<PropertyKey, unknown> | unknown[];
					key = rawSegment;
				}
				if (!Object.hasOwn(parent, key) || Reflect.get(parent, key) !== null) throw new TypeError("invalid attachment placeholder");
				const data = Buffer.from(await part.arrayBuffer());
				Object.defineProperty(parent, key, { value: data, enumerable: true, writable: true, configurable: true });
			}
			if (fields.size !== 0) throw new TypeError("unknown multipart fields");
			value = root["value"];
		} catch {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游二进制 RPC 响应不符合预期");
		}
	} else {
		let parsed: unknown;
		try { parsed = JSON.parse(response.body); } catch {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游响应不是合法 JSON");
		}
		if (!isRecord(parsed) || parsed["type"] !== "server-response" || parsed["rpcId"] !== rpcId) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游 RPC 信封不符合预期");
		}
		const result = parsed["result"];
		if (!isRecord(result) || result["ok"] !== true) {
			const upstreamError = isRecord(result) ? result["error"] : undefined;
			const upstreamCode = isRecord(upstreamError) ? boundedString(upstreamError["code"], 128) : undefined;
			throw new NativeAdapterError(502, "upstream-rpc-error", `上游 ${method} 返回失败`, upstreamCode);
		}
		value = result["value"];
	}
	if (!isRecord(value)) throw new NativeAdapterError(502, "upstream-invalid-response", "上游 RPC value 不符合预期");
	if ((method === "session/prompt" || method === "session/cancel") && value["accepted"] !== true) {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游写操作回执不符合预期");
	}
	return value;
}

async function callUpstreamRpc(
	upstream: Upstream,
	method: NativeUpstreamRpcMethod,
	request: Record<string, unknown> | undefined,
	timeoutMs: number,
	maxResponseBytes = MAX_UPSTREAM_BODY_BYTES,
	wrapRequest = true,
): Promise<Record<string, unknown>> {
	const rpcId = randomUUID();
	const args = request === undefined ? {} : wrapRequest ? { request } : request;
	const response = await postUpstreamJson(
		upstream,
		`/api/${method}`,
		JSON.stringify({ type: "client-request", rpcId, method, payload: { args } }),
		timeoutMs,
		maxResponseBytes,
	);
	if (response.status === 401) throw upstreamUnauthorized(upstream);
	if (response.status === 404) throw new NativeAdapterError(502, "upstream-rpc-unavailable", "上游未提供所需 RPC");
	if (response.status !== 200) throw new NativeAdapterError(502, "upstream-http-error", "上游返回异常状态");
	return parseUpstreamRpcValue(response, rpcId, method);
}

async function callUpstreamEventResult(
	upstream: Upstream,
	clientId: string,
	eventId: string,
	value: unknown,
	timeoutMs: number,
): Promise<void> {
	const rpcId = randomUUID();
	const response = await postUpstreamJson(upstream, "/api/$events/result", JSON.stringify({
		type: "client-request", rpcId, method: "$events/result",
		payload: { args: { clientId, eventId, outcome: { kind: "result", value } } },
	}), timeoutMs);
	if (response.status === 401) throw upstreamUnauthorized(upstream);
	if (response.status === 404) throw new NativeAdapterError(502, "upstream-rpc-unavailable", "上游未提供事件回答 RPC");
	if (response.status !== 200) throw new NativeAdapterError(502, "upstream-http-error", "上游返回异常状态");
	let parsed: unknown;
	try { parsed = JSON.parse(response.body); } catch {
		throw new NativeAdapterError(502, "upstream-invalid-response", "上游事件回答不是合法 JSON");
	}
	if (!isRecord(parsed) || parsed["type"] !== "server-response" || parsed["rpcId"] !== rpcId
		|| !isRecord(parsed["result"]) || parsed["result"]["ok"] !== true) {
		throw new NativeAdapterError(502, "upstream-rpc-error", "上游事件回答未被受理");
	}
}

function readNativeJsonBody(req: IncomingMessage, timeoutMs: number): Promise<Record<string, unknown>> {
	return new Promise((resolve, reject) => {
		let settled = false;
		let total = 0;
		const chunks: Buffer[] = [];
		const fail = (error: NativeAdapterError) => {
			if (settled) return;
			settled = true;
			clearTimeout(timer);
			reject(error);
		};
		const timer = setTimeout(() => {
			fail(new NativeAdapterError(408, "invalid-request", "请求体读取超时"));
			req.destroy();
		}, timeoutMs);
		timer.unref();
		const declared = Number(req.headers["content-length"] ?? 0);
		if (Number.isFinite(declared) && declared > MAX_NATIVE_REQUEST_BODY_BYTES) {
			fail(new NativeAdapterError(413, "invalid-request", "请求体超出大小限制"));
			req.resume();
			return;
		}
		const contentType = req.headers["content-type"];
		if (typeof contentType !== "string" || !/^application\/json(?:\s*;|\s*$)/i.test(contentType)) {
			fail(new NativeAdapterError(415, "invalid-request", "Native 写端点只接受 application/json"));
			req.resume();
			return;
		}
		req.on("data", (chunk: Buffer) => {
			if (settled) return;
			total += chunk.length;
			if (total > MAX_NATIVE_REQUEST_BODY_BYTES) {
				fail(new NativeAdapterError(413, "invalid-request", "请求体超出大小限制"));
				req.destroy();
				return;
			}
			chunks.push(chunk);
		});
		req.once("aborted", () => fail(new NativeAdapterError(400, "invalid-request", "请求体被中断")));
		req.once("error", () => fail(new NativeAdapterError(400, "invalid-request", "请求体读取失败")));
		req.once("end", () => {
			if (settled) return;
			settled = true;
			clearTimeout(timer);
			try {
				const parsed: unknown = JSON.parse(Buffer.concat(chunks).toString("utf8"));
				if (!isRecord(parsed)) throw new Error("not an object");
				resolve(parsed);
			} catch {
				reject(new NativeAdapterError(400, "invalid-request", "请求体必须是合法 JSON object"));
			}
		});
	});
}

function boundedRequestString(body: Record<string, unknown>, key: string, maxLength: number, allowBlank = false): string {
	const value = body[key];
	if (typeof value !== "string" || value.length === 0 || value.length > maxLength || /[\r\n\0]/.test(value) && key !== "text") {
		throw new NativeAdapterError(400, "invalid-request", `${key} 字段非法`);
	}
	if (!allowBlank && value.trim().length === 0) {
		throw new NativeAdapterError(400, "invalid-request", `${key} 字段不能为空`);
	}
	return value;
}

function sessionIdFromPath(pathname: string, suffix: string): string | undefined {
	const prefix = `${NATIVE_API_PREFIX}/sessions/`;
	if (!pathname.startsWith(prefix) || !pathname.endsWith(suffix)) return undefined;
	const encoded = pathname.slice(prefix.length, pathname.length - suffix.length);
	if (encoded.length === 0 || encoded.length > MAX_SESSION_ID_LENGTH * 3 || encoded.includes("/")) {
		throw new NativeAdapterError(400, "invalid-session-id", "会话 id 非法");
	}
	let decoded: string;
	try {
		decoded = decodeURIComponent(encoded);
	} catch {
		throw new NativeAdapterError(400, "invalid-session-id", "会话 id 非法");
	}
	if (decoded.length === 0 || decoded.length > MAX_SESSION_ID_LENGTH || !SESSION_ID_PATTERN.test(decoded)) {
		throw new NativeAdapterError(400, "invalid-session-id", "会话 id 非法");
	}
	return decoded;
}

function settingsNamespaceFromPath(pathname: string): string | undefined {
	const prefix = `${NATIVE_API_PREFIX}/settings/`;
	if (!pathname.startsWith(prefix)) return undefined;
	const encoded = pathname.slice(prefix.length);
	if (encoded.length === 0 || encoded.length > MAX_SESSION_ID_LENGTH * 3 || encoded.includes("/")) {
		throw new NativeAdapterError(400, "invalid-request", "设置 namespace 非法");
	}
	let decoded: string;
	try {
		decoded = decodeURIComponent(encoded);
	} catch {
		throw new NativeAdapterError(400, "invalid-request", "设置 namespace 非法");
	}
	if (decoded.length === 0 || decoded.length > MAX_SESSION_ID_LENGTH || !SESSION_ID_PATTERN.test(decoded)) {
		throw new NativeAdapterError(400, "invalid-request", "设置 namespace 非法");
	}
	return decoded;
}

export function sendNativeJson(
	res: ServerResponse,
	status: number,
	payload: unknown,
	extraHeaders: Record<string, string> = {},
): void {
	if (res.destroyed || res.writableEnded || res.headersSent) return;
	res.writeHead(status, {
		"content-type": "application/json; charset=utf-8",
		"cache-control": "no-store",
		"x-content-type-options": "nosniff",
		...extraHeaders,
	});
	res.end(JSON.stringify(payload));
}

export function sendNativeBinary(
	res: ServerResponse,
	status: number,
	body: Buffer,
	contentType: string,
	extraHeaders: Record<string, string> = {},
): void {
	if (res.destroyed || res.writableEnded || res.headersSent) return;
	res.writeHead(status, {
		"content-type": contentType,
		"content-length": String(body.length),
		"cache-control": "private, no-store",
		"x-content-type-options": "nosniff",
		...extraHeaders,
	});
	res.end(body);
}

export function sendNativeError(
	res: ServerResponse,
	status: number,
	code: NativeApiErrorCode,
	message: string,
	extraHeaders: Record<string, string> = {},
): void {
	const payload: NativeErrorResponse = { ok: false, error: { code, message } };
	sendNativeJson(res, status, payload, extraHeaders);
}

function workspaceChildPath(parent: string, name: string): string {
	const separator = parent.includes("\\") && !parent.includes("/") ? "\\" : "/";
	const path = parent.endsWith(separator) ? `${parent}${name}` : `${parent}${separator}${name}`;
	if (path.length > MAX_CWD_LENGTH) throw new NativeAdapterError(502, "upstream-invalid-response", "工作区文件路径超出限制");
	return path;
}

function rethrowWorkspaceFileError(error: unknown): never {
	if (error instanceof NativeAdapterError) {
		if (error.upstreamCode === "workspace-file/too-large") {
			throw new NativeAdapterError(413, "workspace-file-too-large", "工作区文件超过 Native 32 MiB 上限");
		}
		if (error.upstreamCode === "workspace-file/outside-workspace" || error.upstreamCode === "workspace-file/host-not-authorized") {
			throw new NativeAdapterError(403, "workspace-file-denied", "文件不在会话授权工作区内");
		}
		if (error.upstreamCode === "workspace-file/not-found") {
			throw new NativeAdapterError(404, "not-found", "工作区文件或目录不存在");
		}
	}
	throw error;
}

export class NativeApiService {
	private readonly resolveUpstream: () => Promise<Upstream>;
	private readonly upstreamStatus: () => NativeUpstreamStatus;
	private readonly timeoutMs: number;
	private readonly writesEnabled: boolean;
	private readonly log: (line: string) => void;

	constructor(options: NativeApiServiceOptions) {
		this.resolveUpstream = options.resolveUpstream;
		this.upstreamStatus = options.upstreamStatus;
		this.timeoutMs = options.timeoutMs;
		this.writesEnabled = options.writesEnabled === true;
		this.log = options.log ?? (() => {});
	}

	hello(): NativeHelloResponse {
		return {
			ok: true,
			apiVersion: NATIVE_API_VERSION,
			features: {
				hello: true,
				sessions: {
					list: true,
					detail: true,
					history: true,
					events: true,
					create: this.writesEnabled,
					prompt: this.writesEnabled,
					cancel: this.writesEnabled,
				},
				eventAck: false,
				eventResume: false,
				realtimeTokenDelta: false,
				approvals: this.writesEnabled,
				userQuestions: this.writesEnabled,
				sessionControls: true,
				modelSelection: this.writesEnabled,
				permissionSelection: this.writesEnabled,
				attachmentUpload: this.writesEnabled,
				imageDownload: true,
				directoryBrowser: true,
				workspaceFiles: true,
				hostSettings: true,
				hostSettingsMutation: this.writesEnabled,
			},
			fallbackToWebView: true,
			upstream: this.upstreamStatus(),
		};
	}

	async listDirectories(url: URL): Promise<NativeDirectoryListingResponse> {
		const path = url.searchParams.get("path");
		if (path !== null && (path.length === 0 || path.length > MAX_CWD_LENGTH || path.includes("\0"))) {
			throw new NativeAdapterError(400, "invalid-request", "目录 path 非法");
		}
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		let value: Record<string, unknown>;
		try {
			value = await callUpstreamRpc(
				upstream,
				"directoryPicker/list",
				path === null ? {} : { path },
				this.timeoutMs,
				MAX_UPSTREAM_BODY_BYTES,
				false,
			);
		} catch (error) {
			if (error instanceof NativeAdapterError && error.upstreamCode === "directory-picker/unavailable") {
				if (["127.0.0.1", "localhost", "::1"].includes(upstream.host)) return this.listLocalDirectories(path);
				throw new NativeAdapterError(503, "capability-unavailable", "远端 Host 未提供目录浏览能力");
			}
			throw error;
		}
		const currentPath = boundedString(value["path"], MAX_CWD_LENGTH);
		const home = boundedString(value["home"], MAX_CWD_LENGTH);
		const rawCrumbs = value["crumbs"];
		const rawEntries = value["entries"];
		const upstreamTruncated = value["truncated"];
		if (currentPath === undefined || home === undefined || !Array.isArray(rawCrumbs) || rawCrumbs.length > MAX_DIRECTORY_CRUMBS
			|| !Array.isArray(rawEntries) || typeof upstreamTruncated !== "boolean") {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游目录响应结构非法");
		}
		const mapEntry = (raw: unknown): NativeDirectoryEntry | undefined => {
			if (!isRecord(raw)) return undefined;
			const name = boundedString(raw["name"], MAX_SESSION_TITLE_LENGTH);
			const entryPath = boundedString(raw["path"], MAX_CWD_LENGTH);
			const hidden = raw["hidden"];
			return name === undefined || entryPath === undefined || typeof hidden !== "boolean" ? undefined : { name, path: entryPath, hidden };
		};
		const crumbs = rawCrumbs.map(mapEntry).filter((entry): entry is NativeDirectoryEntry => entry !== undefined);
		const entries = rawEntries.slice(0, MAX_DIRECTORY_ENTRIES).map(mapEntry)
			.filter((entry): entry is NativeDirectoryEntry => entry !== undefined);
		return {
			ok: true,
			apiVersion: NATIVE_API_VERSION,
			path: currentPath,
			home,
			crumbs,
			entries,
			truncated: upstreamTruncated || rawEntries.length > MAX_DIRECTORY_ENTRIES,
		};
	}

	private async listLocalDirectories(path: string | null): Promise<NativeDirectoryListingResponse> {
		try {
			const local = await listLocalDirectory({ path: path ?? undefined, maxEntries: MAX_DIRECTORY_ENTRIES });
			return {
				ok: true,
				apiVersion: NATIVE_API_VERSION,
				path: local.path,
				home: local.home,
				crumbs: local.crumbs.slice(0, MAX_DIRECTORY_CRUMBS).map((entry) => ({ ...entry, hidden: false })),
				entries: local.entries.slice(0, MAX_DIRECTORY_ENTRIES),
				truncated: local.truncated || local.entries.length > MAX_DIRECTORY_ENTRIES,
			};
		} catch (error) {
			if (error instanceof FsBrowseError) {
				const status = error.httpStatus === 400 ? 400 : error.httpStatus === 404 ? 404 : 502;
				const code = status === 400 ? "invalid-request" : status === 404 ? "not-found" : "upstream-unavailable";
				throw new NativeAdapterError(status, code, "无法读取目录");
			}
			throw error;
		}
	}

	async listSessions(): Promise<NativeSessionSummary[]> {
		let upstream: Upstream;
		try {
			upstream = await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const rpcId = randomUUID();
		const body = JSON.stringify({
			type: "client-request",
			rpcId,
			method: "session/list",
			payload: { args: { _request: {} } },
		});
		const response = await postUpstreamJson(upstream, "/api/session/list", body, this.timeoutMs);
		if (response.status === 401) {
			try {
				const renewed = upstream.onUnauthorized?.();
				if (renewed instanceof Promise) renewed.catch(() => {});
			} catch {
				// 触发重铸失败不影响固定错误返回
			}
			throw new NativeAdapterError(502, "upstream-unauthorized", "上游会话认证失败");
		}
		if (response.status === 404) {
			throw new NativeAdapterError(502, "upstream-rpc-unavailable", "上游未提供 session/list");
		}
		if (response.status !== 200) {
			throw new NativeAdapterError(502, "upstream-http-error", "上游返回异常状态");
		}
		return parseSessionListEnvelope(response.body, rpcId);
	}

	async listWorkspaceFiles(sessionId: string, url: URL): Promise<NativeWorkspaceFileListingResponse> {
		const pathValues = url.searchParams.getAll("path");
		if (pathValues.length > 1) throw new NativeAdapterError(400, "invalid-request", "工作区 path 参数重复");
		const root = pathValues.length === 0;
		let path = root ? undefined : pathValues[0];
		if (path !== undefined && (path.length === 0 || path.length > MAX_CWD_LENGTH || path.includes("\0"))) {
			throw new NativeAdapterError(400, "invalid-request", "工作区 path 非法");
		}
		if (path === undefined) {
			const session = (await this.listSessions()).find((candidate) => candidate.id === sessionId);
			path = session?.cwd;
			if (path === undefined || path.length === 0 || path.length > MAX_CWD_LENGTH || path.includes("\0")) {
				throw new NativeAdapterError(404, "not-found", "会话工作区根目录不可用");
			}
		}
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		let value: Record<string, unknown>;
		try {
			value = await callUpstreamRpc(upstream, "workspaceFiles/list", {
				workspaceFileScopeId: sessionId,
				location: { path },
			}, this.timeoutMs, MAX_UPSTREAM_BODY_BYTES, false);
		} catch (error) {
			rethrowWorkspaceFileError(error);
		}
		const rawEntries = value["entries"];
		if (!Array.isArray(rawEntries) || typeof value["truncated"] !== "boolean") {
			throw new NativeAdapterError(502, "upstream-invalid-response", "工作区目录响应结构非法");
		}
		const entries: NativeWorkspaceFileEntry[] = [];
		for (const raw of rawEntries.slice(0, MAX_WORKSPACE_FILE_ENTRIES)) {
			if (!isRecord(raw)) throw new NativeAdapterError(502, "upstream-invalid-response", "工作区目录条目非法");
			const name = boundedString(raw["name"], MAX_WORKSPACE_FILE_NAME_LENGTH);
			const type = raw["type"];
			const rawSize = raw["size"];
			if (name === undefined || name.length === 0 || (type !== "file" && type !== "directory" && type !== "other")
				|| (rawSize !== undefined && (!Number.isSafeInteger(rawSize) || (rawSize as number) < 0))) {
				throw new NativeAdapterError(502, "upstream-invalid-response", "工作区目录条目非法");
			}
			entries.push({
				name,
				path: workspaceChildPath(path, name),
				type,
				...(rawSize === undefined ? {} : { size: rawSize as number }),
			});
		}
		return {
			ok: true,
			apiVersion: NATIVE_API_VERSION,
			sessionId,
			path,
			root,
			entries,
			count: entries.length,
			truncated: value["truncated"] === true || rawEntries.length > MAX_WORKSPACE_FILE_ENTRIES,
		};
	}

	async readWorkspaceFile(sessionId: string, url: URL): Promise<NativeWorkspaceFileChunk> {
		const pathValues = url.searchParams.getAll("path");
		const offsetValues = url.searchParams.getAll("offset");
		const lengthValues = url.searchParams.getAll("length");
		if (pathValues.length !== 1 || offsetValues.length > 1 || lengthValues.length > 1) {
			throw new NativeAdapterError(400, "invalid-request", "工作区文件读取参数非法");
		}
		const path = pathValues[0]!;
		if (path.length === 0 || path.length > MAX_CWD_LENGTH || path.includes("\0")) {
			throw new NativeAdapterError(400, "invalid-request", "工作区文件 path 非法");
		}
		const offsetRaw = offsetValues[0] ?? "0";
		const lengthRaw = lengthValues[0] ?? String(NATIVE_WORKSPACE_FILE_CHUNK_BYTES);
		if (!/^(?:0|[1-9][0-9]{0,8})$/.test(offsetRaw) || !/^[1-9][0-9]{0,8}$/.test(lengthRaw)) {
			throw new NativeAdapterError(400, "invalid-request", "工作区文件范围非法");
		}
		const offset = Number(offsetRaw);
		const length = Number(lengthRaw);
		if (offset > NATIVE_WORKSPACE_FILE_MAX_BYTES || length > NATIVE_WORKSPACE_FILE_CHUNK_BYTES) {
			throw new NativeAdapterError(400, "invalid-request", "工作区文件范围超出 Native 限制");
		}
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		let value: Record<string, unknown>;
		try {
			value = await callUpstreamRpc(upstream, "workspaceFiles/readBytes", {
				workspaceFileScopeId: sessionId,
				location: { path },
				options: { range: { offset, length } },
			}, this.timeoutMs, MAX_WORKSPACE_FILE_UPSTREAM_RESPONSE_BYTES, false);
		} catch (error) {
			rethrowWorkspaceFileError(error);
		}
		const data = value["data"];
		const bytes = value["bytes"];
		const version = boundedString(value["version"], 4096);
		const absolutePath = boundedString(value["absolutePath"], MAX_CWD_LENGTH);
		if (!Buffer.isBuffer(data) || !Number.isSafeInteger(bytes) || (bytes as number) < 0
			|| value["offset"] !== offset || typeof value["eof"] !== "boolean" || version === undefined || absolutePath === undefined
			|| data.length > length || offset + data.length > (bytes as number)) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "工作区文件二进制响应结构非法");
		}
		const totalBytes = bytes as number;
		if (totalBytes > NATIVE_WORKSPACE_FILE_MAX_BYTES) {
			throw new NativeAdapterError(413, "workspace-file-too-large", "工作区文件超过 Native 32 MiB 上限");
		}
		const eof = value["eof"] as boolean;
		if ((eof && offset + data.length !== totalBytes) || (data.length < length && !eof)) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "工作区文件范围与 EOF 不一致");
		}
		return {
			data,
			offset,
			bytes: totalBytes,
			eof,
			version: createHash("sha256").update(version, "utf8").digest("hex"),
		};
	}

	async getSessionSnapshot(sessionId: string): Promise<NativeSessionSnapshotResponse> {
		let upstream: Upstream;
		try {
			upstream = await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const snapshot = await getUpstreamSessionSnapshot(upstream, sessionId, this.timeoutMs);
		return parseSessionSnapshot(snapshot, sessionId);
	}

	async getSessionHistory(sessionId: string, url: URL): Promise<NativeSessionSnapshotResponse> {
		const beforeRaw = url.searchParams.get("beforeSeq");
		const throughRaw = url.searchParams.get("throughSeq");
		if (beforeRaw === null || throughRaw === null || !/^(?:0|[1-9][0-9]{0,15})$/.test(beforeRaw)
			|| !/^(?:0|[1-9][0-9]{0,15})$/.test(throughRaw)) {
			throw new NativeAdapterError(400, "invalid-request", "历史分页游标非法");
		}
		const beforeSeq = Number(beforeRaw);
		const throughSeq = Number(throughRaw);
		if (!safeSequence(beforeSeq) || !safeSequence(throughSeq) || beforeSeq > throughSeq) {
			throw new NativeAdapterError(400, "invalid-request", "历史分页游标非法");
		}
		let upstream: Upstream;
		try {
			upstream = await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const value = await callUpstreamRpc(upstream, "session/events", {
			address: { kind: "session", sessionId },
			throughSeq,
			beforeSeq,
			maxMessages: NATIVE_SNAPSHOT_MAX_ENTRIES,
		}, this.timeoutMs);
		if (!Array.isArray(value["records"])) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游历史页缺少 records");
		}
		return parseTimelineRecords(value["records"], sessionId, value["cursor"], value["hasMore"]);
	}

	async listHostSettings(): Promise<NativeHostSettingsDirectoryResponse> {
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const value = await callUpstreamRpc(
			upstream, "settings/describe", undefined, this.timeoutMs, MAX_SETTINGS_UPSTREAM_RESPONSE_BYTES,
		);
		const document = parseSettingsDocument(value);
		const namespaces = document.namespaces.map((namespace) => ({
			ns: namespace.ns,
			autoGenerate: namespace.autoGenerate,
			revision: namespace.revision,
			userOverride: namespace.user !== undefined,
			secretCount: namespace.secrets.length,
		}));
		return {
			ok: true,
			apiVersion: NATIVE_API_VERSION,
			hostWritable: document.writable,
			mutationsEnabled: document.writable && this.writesEnabled,
			namespaces,
			count: namespaces.length,
		};
	}

	async getHostSettings(ns: string): Promise<NativeHostSettingsDetailResponse> {
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const value = await callUpstreamRpc(
			upstream, "settings/describe", undefined, this.timeoutMs, MAX_SETTINGS_UPSTREAM_RESPONSE_BYTES,
		);
		const document = parseSettingsDocument(value);
		const namespace = document.namespaces.find((candidate) => candidate.ns === ns);
		if (namespace === undefined) throw new NativeAdapterError(404, "not-found", "Host 设置 namespace 不存在");
		if (!namespace.autoGenerate) throw new NativeAdapterError(503, "capability-unavailable", "该设置页需要插件自定义 Web UI");
		return settingsDetail(namespace, document.writable, document.writable && this.writesEnabled);
	}

	async mutateHostSettings(ns: string, body: Record<string, unknown>): Promise<NativeHostSettingsDetailResponse> {
		const upstream = await this.upstreamForMutation();
		const path = validSettingsPath(body["path"]);
		const expectedRevision = body["expectedRevision"];
		const newValue = body["value"];
		if (path === undefined || !safeSequence(expectedRevision)
			|| !(typeof newValue === "string" || typeof newValue === "boolean" || typeof newValue === "number")
			|| typeof newValue === "string" && newValue.length > MAX_SETTINGS_VALUE_LENGTH
			|| typeof newValue === "number" && !Number.isFinite(newValue)) {
			throw new NativeAdapterError(400, "invalid-request", "设置修改请求非法");
		}
		const described = await callUpstreamRpc(
			upstream, "settings/describe", undefined, this.timeoutMs, MAX_SETTINGS_UPSTREAM_RESPONSE_BYTES,
		);
		const document = parseSettingsDocument(described);
		const namespace = document.namespaces.find((candidate) => candidate.ns === ns);
		if (namespace === undefined) throw new NativeAdapterError(404, "not-found", "Host 设置 namespace 不存在");
		if (!namespace.autoGenerate) throw new NativeAdapterError(503, "capability-unavailable", "该设置页需要插件自定义 Web UI");
		if (!document.writable) throw new NativeAdapterError(403, "writes-disabled", "Host 设置为只读");
		if (namespace.revision !== expectedRevision) throw new NativeAdapterError(409, "settings-conflict", "设置已被其他客户端修改，请刷新后重试");
		const projected = projectSettingsFields(namespace);
		const key = settingsPathKey(path);
		const field = projected.fields.find((candidate) => settingsPathKey(candidate.path) === key);
		if (field === undefined || field.kind === "secret" || field.kind === "unsupported") {
			throw new NativeAdapterError(400, "invalid-request", "设置路径不允许通用 Native 修改");
		}
		const validValue = field.kind === "boolean" ? typeof newValue === "boolean"
			: field.kind === "number" ? typeof newValue === "number" && Number.isFinite(newValue)
			: field.kind === "string" ? typeof newValue === "string"
			: typeof newValue === "string" && field.options?.some((option) => option.value === newValue) === true;
		if (!validValue) throw new NativeAdapterError(400, "invalid-request", "设置值与 Host schema 不匹配");
		let written: Record<string, unknown>;
		try {
			written = await callUpstreamRpc(
				upstream,
				"settings/mutate",
				{ ns, ops: [{ op: "set", path, value: newValue }], expectedRevision },
				this.timeoutMs,
				MAX_SETTINGS_UPSTREAM_RESPONSE_BYTES,
				false,
			);
		} catch (error) {
			if (error instanceof NativeAdapterError && error.upstreamCode === "settings/conflict") {
				throw new NativeAdapterError(409, "settings-conflict", "设置已被其他客户端修改，请刷新后重试");
			}
			if (error instanceof NativeAdapterError && error.upstreamCode === "settings/rejected") {
				throw new NativeAdapterError(422, "settings-rejected", "Host 拒绝了设置修改");
			}
			throw error;
		}
		const updatedDocument = parseSettingsDocument({ writable: document.writable, namespaces: [written] });
		const updated = updatedDocument.namespaces.find((candidate) => candidate.ns === ns);
		if (updated === undefined || updated.revision < namespace.revision) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "Host 设置写回执 revision 非法");
		}
		if (updated.revision === namespace.revision) {
			const updatedField = projectSettingsFields(updated).fields.find((candidate) => settingsPathKey(candidate.path) === key);
			if (updatedField === undefined || updatedField.value !== newValue) {
				throw new NativeAdapterError(502, "upstream-invalid-response", "Host no-op 设置回执与请求值不一致");
			}
		}
		return settingsDetail(updated, document.writable, true);
	}

	async getSessionControls(sessionId: string): Promise<NativeSessionControlsResponse> {
		let upstream: Upstream;
		try {
			upstream = await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const [projection, models, permissions] = await Promise.all([
			callUpstreamRpc(upstream, "session/projections", { sessionId }, this.timeoutMs),
			callUpstreamRpc(upstream, "models/catalog", undefined, this.timeoutMs),
			callUpstreamRpc(upstream, "permissionPresets/catalog", undefined, this.timeoutMs),
		]);
		return {
			ok: true,
			apiVersion: NATIVE_API_VERSION,
			sessionId,
			...parseSessionControlProjection(projection),
			...parseModelCatalog(models),
			...parsePermissionCatalog(permissions),
		};
	}

	async selectSessionModel(sessionId: string, body: Record<string, unknown>): Promise<NativeModelMutationResponse> {
		const upstream = await this.upstreamForMutation();
		const selection = parseModelSelection({
			provider: body["provider"], model: body["model"], reasoningEffort: body["reasoningEffort"],
		});
		if (selection === undefined) throw new NativeAdapterError(400, "invalid-request", "模型选择字段非法");
		const value = await callUpstreamRpc(upstream, "session/selectModel", { sessionId, ...selection }, this.timeoutMs);
		const selected = parseModelSelection(value["selected"]);
		if (selected === undefined) throw new NativeAdapterError(502, "upstream-invalid-response", "模型切换回执非法");
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, selected, accepted: true };
	}

	async selectSessionPermission(sessionId: string, body: Record<string, unknown>): Promise<NativePermissionMutationResponse> {
		const upstream = await this.upstreamForMutation();
		const preset = boundedRequestString(body, "preset", MAX_SESSION_TITLE_LENGTH);
		if (preset === "danger-full-access" && body["dangerConfirmed"] !== true) {
			throw new NativeAdapterError(400, "invalid-request", "危险权限需要显式确认");
		}
		const value = await callUpstreamRpc(upstream, "permissionPresets/set", { sessionId, preset }, this.timeoutMs);
		const currentValue = boundedString(value["currentValue"], MAX_SESSION_TITLE_LENGTH);
		if (currentValue === undefined) throw new NativeAdapterError(502, "upstream-invalid-response", "权限切换回执非法");
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, currentValue, accepted: true };
	}

	async streamSessionEvents(sessionId: string, res: ServerResponse): Promise<void> {
		let upstream: Upstream;
		try {
			upstream = await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		await streamUpstreamSessionFollow(upstream, sessionId, this.timeoutMs, res);
	}

	private async upstreamForMutation(): Promise<Upstream> {
		if (!this.writesEnabled) throw new NativeAdapterError(403, "writes-disabled", "Native 写端点未启用");
		try {
			return await this.resolveUpstream();
		} catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
	}

	async createSession(body: Record<string, unknown>): Promise<NativeMutationResponse> {
		const upstream = await this.upstreamForMutation();
		const request: Record<string, unknown> = {};
		if (body["cwd"] !== undefined) request["cwd"] = boundedRequestString(body, "cwd", MAX_CREATE_CWD_LENGTH);
		const value = await callUpstreamRpc(upstream, "session/create", request, this.timeoutMs);
		const sessionId = value["sessionId"];
		if (typeof sessionId !== "string" || !SESSION_ID_PATTERN.test(sessionId)) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游 create 回执缺少合法 sessionId");
		}
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, accepted: true };
	}

	async promptSession(sessionId: string, body: Record<string, unknown>): Promise<NativeMutationResponse> {
		const upstream = await this.upstreamForMutation();
		const requestId = boundedRequestString(body, "clientRequestId", 36);
		if (!REQUEST_ID_PATTERN.test(requestId)) {
			throw new NativeAdapterError(400, "invalid-request", "clientRequestId 必须是 UUID");
		}
		const rawText = body["text"] ?? "";
		if (typeof rawText !== "string" || rawText.length > MAX_PROMPT_TEXT_LENGTH) {
			throw new NativeAdapterError(400, "invalid-request", "text 字段非法");
		}
		const text = rawText;
		const rawAttachments = body["attachments"] ?? [];
		if (!Array.isArray(rawAttachments) || rawAttachments.length > MAX_PROMPT_ATTACHMENTS) {
			throw new NativeAdapterError(400, "invalid-request", "attachments 必须是最多 16 项数组");
		}
		const receiptIds: string[] = [];
		const receiptSet = new Set<string>();
		for (const rawAttachment of rawAttachments) {
			if (!isRecord(rawAttachment)) throw new NativeAdapterError(400, "invalid-request", "附件项非法");
			const receiptId = boundedRequestString(rawAttachment, "receiptId", 36);
			if (!REQUEST_ID_PATTERN.test(receiptId) || receiptSet.has(receiptId)) {
				throw new NativeAdapterError(400, "invalid-request", "附件 receiptId 非法或重复");
			}
			receiptSet.add(receiptId);
			receiptIds.push(receiptId);
		}
		if (text.trim().length === 0 && receiptIds.length === 0) {
			throw new NativeAdapterError(400, "invalid-request", "prompt 需要非空文本或附件");
		}
		const mode = body["mode"] ?? "queue";
		if (mode !== "queue" && mode !== "steer") {
			throw new NativeAdapterError(400, "invalid-request", "mode 只支持 queue 或 steer");
		}
		const content: Array<Record<string, unknown>> = receiptIds.map((receiptId) => ({ type: "file", receiptId }));
		if (text.length > 0) content.push({ type: "text", text });
		const value = await callUpstreamRpc(upstream, "session/prompt", {
			requestId,
			sessionId,
			mode,
			content,
		}, this.timeoutMs);
		if (value["accepted"] !== true) throw new NativeAdapterError(502, "upstream-invalid-response", "上游 prompt 回执非法");
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, requestId, accepted: true };
	}

	async readSessionImage(sessionId: string, url: URL): Promise<NativeImageContent> {
		const attachmentId = boundedString(url.searchParams.get("attachmentId"), MAX_MESSAGE_ID_LENGTH);
		const mediaTypeValue = url.searchParams.get("mediaType");
		const rawName = url.searchParams.get("name");
		if (attachmentId === undefined || mediaTypeValue === null || !["image/png", "image/jpeg", "image/webp", "image/gif"].includes(mediaTypeValue)
			|| (rawName !== null && (rawName.length === 0 || rawName.length > MAX_ATTACHMENT_NAME_LENGTH || /[\r\n\0]/.test(rawName)))) {
			throw new NativeAdapterError(400, "invalid-request", "图片引用参数非法");
		}
		const mediaType = mediaTypeValue as "image/png" | "image/jpeg" | "image/webp" | "image/gif";
		const readInteger = (key: string, maximum: number): number => {
			const raw = url.searchParams.get(key);
			if (raw === null || !/^\d+$/.test(raw)) throw new NativeAdapterError(400, "invalid-request", `${key} 非法`);
			const value = Number(raw);
			if (!Number.isSafeInteger(value) || value <= 0 || value > maximum) {
				throw new NativeAdapterError(400, "invalid-request", `${key} 非法`);
			}
			return value;
		};
		const bytes = readInteger("bytes", MAX_IMAGE_DOWNLOAD_BYTES);
		const width = readInteger("width", MAX_IMAGE_DIMENSION);
		const height = readInteger("height", MAX_IMAGE_DIMENSION);
		let upstream: Upstream;
		try { upstream = await this.resolveUpstream(); } catch {
			throw new NativeAdapterError(502, "upstream-unavailable", "无法解析上游");
		}
		const attachment: Record<string, unknown> = {
			attachmentId, mediaType, bytes, width, height, ...(rawName !== null ? { name: rawName } : {}),
		};
		const value = await callUpstreamRpc(upstream, "session/attachment", { sessionId, attachment }, this.timeoutMs, MAX_IMAGE_UPSTREAM_RESPONSE_BYTES);
		const returned = attachmentBlocks([{ type: "image", attachment: value["attachment"] }])[0];
		const encoded = value["data"];
		if (returned === undefined || returned.kind !== "image" || returned.attachmentId !== attachmentId
			|| returned.mediaType !== mediaType || returned.bytes !== bytes || returned.width !== width || returned.height !== height
			|| (returned.name ?? null) !== (rawName ?? null) || typeof encoded !== "string" || encoded.length % 4 !== 0
			|| !/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(encoded)) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游图片引用或 base64 回执不匹配");
		}
		const data = Buffer.from(encoded, "base64");
		if (data.length !== bytes || data.length > MAX_IMAGE_DOWNLOAD_BYTES) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游图片字节数不匹配");
		}
		return { data, mediaType };
	}

	async uploadSessionAttachment(sessionId: string, req: IncomingMessage, url: URL): Promise<NativeAttachmentUploadResponse> {
		const contentType = req.headers["content-type"];
		if (typeof contentType !== "string" || !/^application\/octet-stream(?:\s*;|\s*$)/i.test(contentType)) {
			req.resume();
			throw new NativeAdapterError(415, "invalid-request", "附件上传只接受 application/octet-stream");
		}
		const declaredHeader = req.headers["content-length"];
		if (declaredHeader !== undefined) {
			const declared = typeof declaredHeader === "string" && /^\d+$/.test(declaredHeader) ? Number(declaredHeader) : Number.NaN;
			if (!Number.isSafeInteger(declared) || declared < 0) {
				req.resume();
				throw new NativeAdapterError(400, "invalid-request", "附件 Content-Length 非法");
			}
			if (declared > MAX_ATTACHMENT_UPLOAD_BYTES) {
				req.resume();
				throw new NativeAdapterError(413, "attachment-too-large", "附件超过 64 MiB Native 上限");
			}
		}
		const rawName = url.searchParams.get("name");
		if (rawName !== null && (rawName.length === 0 || rawName.length > MAX_ATTACHMENT_NAME_LENGTH || /[\r\n\0]/.test(rawName))) {
			req.resume();
			throw new NativeAdapterError(400, "invalid-request", "附件名称非法");
		}
		const mediaType = url.searchParams.get("mediaType");
		if (mediaType !== null && !["image/png", "image/jpeg", "image/webp", "image/gif"].includes(mediaType)) {
			req.resume();
			throw new NativeAdapterError(400, "invalid-request", "图片 mediaType 不受支持");
		}
		const upstream = await this.upstreamForMutation();
		const query = new URLSearchParams({ sessionId });
		if (rawName !== null) query.set("name", rawName);
		if (mediaType !== null) query.set("mediaType", mediaType);
		const response = await postUpstreamUpload(upstream, `/api/session/uploadFileBinary?${query.toString()}`, req, this.timeoutMs);
		if (response.status !== 200) throw upstreamHttpError(response.status, upstream);
		let parsed: unknown;
		try { parsed = JSON.parse(response.body); } catch {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游附件回执不是合法 JSON");
		}
		if (!isRecord(parsed) || typeof parsed["ok"] !== "boolean") {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游附件回执信封非法");
		}
		if (parsed["ok"] !== true) {
			const upstreamError = parsed["error"];
			const code = isRecord(upstreamError) ? upstreamError["code"] : undefined;
			if (code === "session/not-found") throw new NativeAdapterError(404, "not-found", "会话不存在");
			if (code === "session/attachment-invalid" || code === "subagent/attachment-invalid") {
				throw new NativeAdapterError(422, "attachment-invalid", "Host 拒绝了附件");
			}
			throw new NativeAdapterError(502, "upstream-rpc-error", "上游附件上传失败");
		}
		const value = parsed["value"];
		if (!isRecord(value)) throw new NativeAdapterError(502, "upstream-invalid-response", "上游附件回执缺少 value");
		const receiptId = boundedString(value["receiptId"], 36);
		if (receiptId === undefined || !REQUEST_ID_PATTERN.test(receiptId)) {
			throw new NativeAdapterError(502, "upstream-invalid-response", "上游附件 receiptId 非法");
		}
		const kind = value["file"] !== undefined ? "file" : value["image"] !== undefined ? "image" : undefined;
		const ref = kind === "file" ? value["file"] : kind === "image" ? value["image"] : undefined;
		const attachment = kind === undefined ? undefined : attachmentBlocks([{ type: kind, attachment: ref }])[0];
		if (attachment === undefined) throw new NativeAdapterError(502, "upstream-invalid-response", "上游附件引用非法");
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, receiptId, ...attachment };
	}

	async cancelSession(sessionId: string): Promise<NativeMutationResponse> {
		const upstream = await this.upstreamForMutation();
		await callUpstreamRpc(upstream, "session/cancel", { sessionId }, this.timeoutMs);
		return { ok: true, apiVersion: NATIVE_API_VERSION, sessionId, accepted: true };
	}

	async answerApproval(sessionId: string, body: Record<string, unknown>): Promise<NativeInteractionResponse> {
		const upstream = await this.upstreamForMutation();
		const clientId = boundedRequestString(body, "clientId", MAX_MESSAGE_ID_LENGTH);
		const eventId = boundedRequestString(body, "eventId", MAX_MESSAGE_ID_LENGTH);
		const decision = body["decision"];
		if (decision !== "allowed-once" && decision !== "rejected") {
			throw new NativeAdapterError(400, "invalid-request", "审批决定只支持 allowed-once 或 rejected");
		}
		await callUpstreamEventResult(upstream, clientId, eventId, decision, this.timeoutMs);
		return {
			ok: true, apiVersion: NATIVE_API_VERSION, sessionId, eventId, accepted: true, closureObserved: false,
		};
	}

	async answerQuestions(sessionId: string, body: Record<string, unknown>): Promise<NativeInteractionResponse> {
		const upstream = await this.upstreamForMutation();
		const clientId = boundedRequestString(body, "clientId", MAX_MESSAGE_ID_LENGTH);
		const eventId = boundedRequestString(body, "eventId", MAX_MESSAGE_ID_LENGTH);
		const rawAnswers = body["answers"];
		if (!Array.isArray(rawAnswers) || rawAnswers.length === 0 || rawAnswers.length > MAX_QUESTIONS) {
			throw new NativeAdapterError(400, "invalid-request", "answers 必须是 1–16 项数组");
		}
		const answers: NativeQuestionAnswerItem[] = [];
		const ids = new Set<string>();
		for (const raw of rawAnswers) {
			if (!isRecord(raw)) throw new NativeAdapterError(400, "invalid-request", "answer 项非法");
			const id = boundedString(raw["id"], MAX_MESSAGE_ID_LENGTH);
			if (id === undefined || ids.has(id)) throw new NativeAdapterError(400, "invalid-request", "answer id 非法或重复");
			ids.add(id);
			const rawSelected = raw["selected"];
			if (!Array.isArray(rawSelected) || rawSelected.length > MAX_QUESTION_OPTIONS) {
				throw new NativeAdapterError(400, "invalid-request", "selected 必须是有限数组");
			}
			const selected: string[] = [];
			const labels = new Set<string>();
			for (const rawLabel of rawSelected) {
				const label = typeof rawLabel === "string" && rawLabel.length > 0 && rawLabel.length <= MAX_QUESTION_OPTION_LENGTH
					? rawLabel : undefined;
				if (label === undefined || labels.has(label)) throw new NativeAdapterError(400, "invalid-request", "selected 标签非法或重复");
				labels.add(label);
				selected.push(label);
			}
			const custom = boundedString(raw["custom"], MAX_QUESTION_CUSTOM_LENGTH);
			if (selected.length === 0 && custom === undefined) {
				throw new NativeAdapterError(400, "invalid-request", "每题至少需要选项或自定义回答");
			}
			answers.push({ id, selected, ...(custom !== undefined ? { custom } : {}) });
		}
		await callUpstreamEventResult(upstream, clientId, eventId, { answers }, this.timeoutMs);
		return {
			ok: true, apiVersion: NATIVE_API_VERSION, sessionId, eventId, accepted: true, closureObserved: false,
		};
	}

	/** 路由分发：调用方已完成设备 Cookie 认证与同源写约束。 */
	async handle(req: IncomingMessage, res: ServerResponse, url: URL): Promise<void> {
		const pathname = url.pathname;
		try {
			if (req.method === "POST") {
				const attachmentSessionId = sessionIdFromPath(pathname, "/attachments");
				if (attachmentSessionId !== undefined) {
					if (!this.writesEnabled) {
						req.resume();
						sendNativeError(res, 403, "writes-disabled", "Native 写端点未启用");
						return;
					}
					sendNativeJson(res, 200, await this.uploadSessionAttachment(attachmentSessionId, req, url));
					return;
				}
				let action: (() => Promise<NativeMutationResponse | NativeInteractionResponse | NativeModelMutationResponse | NativePermissionMutationResponse | NativeHostSettingsDetailResponse>) | undefined;
				let allow = "POST";
				if (pathname === `${NATIVE_API_PREFIX}/sessions`) {
					action = async () => this.createSession(await readNativeJsonBody(req, this.timeoutMs));
				} else {
					const settingsNamespace = settingsNamespaceFromPath(pathname);
					const promptSessionId = sessionIdFromPath(pathname, "/prompts");
					const cancelSessionId = sessionIdFromPath(pathname, "/cancel");
					const approvalSessionId = sessionIdFromPath(pathname, "/approvals");
					const questionSessionId = sessionIdFromPath(pathname, "/questions");
					const modelSessionId = sessionIdFromPath(pathname, "/model");
					const permissionSessionId = sessionIdFromPath(pathname, "/permission");
					if (settingsNamespace !== undefined) {
						action = async () => this.mutateHostSettings(settingsNamespace, await readNativeJsonBody(req, this.timeoutMs));
					} else if (promptSessionId !== undefined) {
						action = async () => this.promptSession(promptSessionId, await readNativeJsonBody(req, this.timeoutMs));
					} else if (cancelSessionId !== undefined) {
						action = async () => {
							await readNativeJsonBody(req, this.timeoutMs);
							return this.cancelSession(cancelSessionId);
						};
					} else if (approvalSessionId !== undefined) {
						action = async () => this.answerApproval(approvalSessionId, await readNativeJsonBody(req, this.timeoutMs));
					} else if (questionSessionId !== undefined) {
						action = async () => this.answerQuestions(questionSessionId, await readNativeJsonBody(req, this.timeoutMs));
					} else if (modelSessionId !== undefined) {
						action = async () => this.selectSessionModel(modelSessionId, await readNativeJsonBody(req, this.timeoutMs));
					} else if (permissionSessionId !== undefined) {
						action = async () => this.selectSessionPermission(permissionSessionId, await readNativeJsonBody(req, this.timeoutMs));
					} else {
						allow = "GET";
					}
				}
				if (action === undefined) {
					sendNativeError(res, 405, "method-not-allowed", "该 Native API 端点不支持 POST", { allow });
					return;
				}
				if (!this.writesEnabled) {
					sendNativeError(res, 403, "writes-disabled", "Native 写端点未启用");
					return;
				}
				sendNativeJson(res, 200, await action());
				return;
			}
			if (req.method !== "GET") {
				sendNativeError(res, 405, "method-not-allowed", "该 Native API 方法不受支持", { allow: "GET" });
				return;
			}
			if (pathname === `${NATIVE_API_PREFIX}/directories`) {
				sendNativeJson(res, 200, await this.listDirectories(url));
				return;
			}
			if (pathname === `${NATIVE_API_PREFIX}/hello`) {
				sendNativeJson(res, 200, this.hello());
				return;
			}
			if (pathname === `${NATIVE_API_PREFIX}/settings`) {
				sendNativeJson(res, 200, await this.listHostSettings());
				return;
			}
			const settingsNamespace = settingsNamespaceFromPath(pathname);
			if (settingsNamespace !== undefined) {
				sendNativeJson(res, 200, await this.getHostSettings(settingsNamespace));
				return;
			}
			if (pathname === `${NATIVE_API_PREFIX}/sessions`) {
				const sessions = await this.listSessions();
				const payload: NativeSessionsResponse = {
					ok: true,
					apiVersion: NATIVE_API_VERSION,
					sessions,
					count: sessions.length,
				};
				sendNativeJson(res, 200, payload);
				return;
			}
			const workspaceFilesSessionId = sessionIdFromPath(pathname, "/files");
			if (workspaceFilesSessionId !== undefined) {
				sendNativeJson(res, 200, await this.listWorkspaceFiles(workspaceFilesSessionId, url));
				return;
			}
			const workspaceFileSessionId = sessionIdFromPath(pathname, "/file");
			if (workspaceFileSessionId !== undefined) {
				const file = await this.readWorkspaceFile(workspaceFileSessionId, url);
				sendNativeBinary(res, 200, file.data, "application/octet-stream", {
					"x-native-file-offset": String(file.offset),
					"x-native-file-size": String(file.bytes),
					"x-native-file-eof": String(file.eof),
					"x-native-file-version": file.version,
				});
				return;
			}
			const imageSessionId = sessionIdFromPath(pathname, "/image");
			if (imageSessionId !== undefined) {
				const image = await this.readSessionImage(imageSessionId, url);
				sendNativeBinary(res, 200, image.data, image.mediaType);
				return;
			}
			const controlsSessionId = sessionIdFromPath(pathname, "/controls");
			if (controlsSessionId !== undefined) {
				sendNativeJson(res, 200, await this.getSessionControls(controlsSessionId));
				return;
			}
			const historySessionId = sessionIdFromPath(pathname, "/history");
			if (historySessionId !== undefined) {
				sendNativeJson(res, 200, await this.getSessionHistory(historySessionId, url));
				return;
			}
			const eventsSessionId = sessionIdFromPath(pathname, "/events");
			if (eventsSessionId !== undefined) {
				await this.streamSessionEvents(eventsSessionId, res);
				return;
			}
			const snapshotSessionId = sessionIdFromPath(pathname, "/snapshot");
			if (snapshotSessionId !== undefined) {
				sendNativeJson(res, 200, await this.getSessionSnapshot(snapshotSessionId));
				return;
			}
			sendNativeError(res, 404, "not-found", "未知 Native API 端点");
		} catch (error) {
			if (error instanceof NativeAdapterError) {
				this.log(`native-api error: ${error.code}`);
				if (res.headersSent) {
					if (!res.writableEnded) res.end();
					return;
				}
				sendNativeError(res, error.status, error.code, error.message);
				return;
			}
			this.log("native-api error: internal-error");
			if (res.headersSent) {
				if (!res.writableEnded) res.end();
				return;
			}
			sendNativeError(res, 500, "internal-error", "Native API 内部错误");
		}
	}
}
