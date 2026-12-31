/**
 * Phase 0 原生协议探针的脱敏与帧摘要工具。
 *
 * 目标：保留 wire 结构（信封类型、streamId、事件类型、seq、字段名与类型），
 * 但绝不输出 token、Cookie、密钥、完整用户正文或真实用户目录路径。
 */

import { createHash } from "node:crypto";
import { homedir } from "node:os";

const MAX_ARRAY_ITEMS = 12;
const MAX_GENERIC_STRING = 160;

const BODY_KEYS = new Set([
	"text",
	"texts",
	"prompt",
	"body",
	"output",
	"stdout",
	"stderr",
	"command",
	"cmd",
	"script",
	"snippet",
	"preview",
	"reason",
	"displayReason",
	"rationale",
	"message",
	"errorMessage",
	"title",
	"goal",
	"custom",
	"answer",
	"question",
	"header",
	"detail",
	"description",
	"label",
	"selected",
	"questions",
	"content",
]);

const SECRET_KEY_EXCEPTIONS = new Set([
	"tokenUsage",
	"tokenCount",
	"tokens",
	"uncachedInputTokens",
	"outputTokens",
	"cacheReadTokens",
	"cacheWriteTokens",
	"tokensBefore",
	"tokensAfter",
]);

const SECRET_KEY_SUFFIX = /(?:token|cookie|secret|password|passwd|credential|credentials|authorization|apikey|api_key|api-key)$/i;
const SECRET_KEY_EXACT = /^(?:token|cookie|set-cookie|authorization|proxy-authorization|secret|password|passwd|credential|credentials|apiKey|api_key|api-key|accessToken|refreshToken|authToken|launchToken|signature|privateKey)$/i;

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const PREFIXED_UUID_RE = /^(?:session|workspace|client|event|request|call|message|agent|job|item|turn|step|command|receipt)-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ID_KEY_RE = /^(?:clientId|eventId|sessionId|agentId|rpcId|deviceId|requestId|callId|messageId|parentSessionId|childSessionId|workspaceId|receiptId|jobId|itemId|turnId|stepId|commandId|toolCallId)$/i;

function escapeRegExp(value) {
	return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

export function sha256Hex(value) {
	return createHash("sha256").update(String(value), "utf8").digest("hex");
}

export function shortHash(value) {
	return sha256Hex(value).slice(0, 16);
}

export function summarizeText(value) {
	const text = String(value ?? "");
	return {
		redactedText: true,
		length: text.length,
		sha256: shortHash(text),
	};
}

export function summarizeTextArray(values) {
	const array = Array.isArray(values) ? values : [];
	const joined = array.map((item) => String(item ?? "")).join("\n");
	return {
		redactedTexts: true,
		count: array.length,
		totalLength: joined.length,
		sha256: shortHash(joined),
	};
}

function isSecretKey(key) {
	if (SECRET_KEY_EXCEPTIONS.has(key)) return false;
	return SECRET_KEY_EXACT.test(key) || SECRET_KEY_SUFFIX.test(key);
}

/**
 * 创建一个与本次隔离运行绑定的脱敏器。
 * 所有路径以占位符替代，避免把用户名或临时目录写入契约产物。
 */
export function createSanitizer({ tempRoot, dshHome, dshRemoteHome, workspace, hostDir } = {}) {
	const userHome = homedir();
	const pathPairs = [
		[hostDir, "<HOST_DEPS>"],
		[dshHome, "<DSH_HOME>"],
		[dshRemoteHome, "<DSH_REMOTE_HOME>"],
		[workspace, "<TEMP_WORKSPACE>"],
		[tempRoot, "<TEMP_ROOT>"],
		[userHome, "<USERPROFILE>"],
	]
		.filter(([from]) => typeof from === "string" && from.length > 2)
		.flatMap(([from, to]) => [
			[from, to],
			[from.replaceAll("\\", "/"), to],
		]);

	function redactString(value) {
		let text = String(value);
		for (const [from, to] of pathPairs) {
			text = text.replace(new RegExp(escapeRegExp(from), "gi"), to);
		}
		text = text.replace(/([?&](?:token|cookie|auth|authorization)=)[^&\s#]+/gi, "$1[REDACTED]");
		text = text.replace(/(authorization\s*[:=]\s*)(bearer\s+)?[^\s,;]+/gi, "$1$2[REDACTED]");
		text = text.replace(/(dsh-auth-[A-Za-z0-9_-]+|dr_device[A-Za-z0-9_-]*)=([^;,\s]+)/gi, "$1=[REDACTED]");
		return text;
	}

	function sanitizeArray(values, key, depth) {
		const list = Array.isArray(values) ? values : [];
		if (key === "texts" || (key === "content" && list.every((item) => typeof item === "string"))) {
			return summarizeTextArray(list);
		}
		const limit = key === "stream" ? 6 : MAX_ARRAY_ITEMS;
		const out = list.slice(0, limit).map((item) => sanitize(item, key, depth + 1));
		if (list.length > limit) {
			out.push({ _truncatedItems: list.length - limit, _totalItems: list.length });
		}
		return out;
	}

	function sanitize(value, key = "", depth = 0) {
		if (depth > 12) return "[DEPTH_LIMIT]";
		if (value === null || value === undefined) return value ?? null;
		if (typeof value === "boolean" || typeof value === "number") return value;
		if (typeof value === "string") {
			if (key !== "" && isSecretKey(key)) return "[REDACTED]";
			if (BODY_KEYS.has(key)) {
				if (key === "texts") return summarizeTextArray([value]);
				return summarizeText(value);
			}
			const redacted = redactString(value);
			if ((key !== "" && ID_KEY_RE.test(key)) || UUID_RE.test(redacted) || PREFIXED_UUID_RE.test(redacted)) {
				return `sha256:${shortHash(redacted)}`;
			}
			if (redacted.length > MAX_GENERIC_STRING) return summarizeText(redacted);
			return redacted;
		}
		if (Array.isArray(value)) {
			if (key !== "" && isSecretKey(key)) return "[REDACTED]";
			if (key === "texts") return summarizeTextArray(value);
			return sanitizeArray(value, key, depth);
		}
		if (typeof value === "object") {
			if (key !== "" && isSecretKey(key)) return "[REDACTED]";
			const out = {};
			for (const entryKey of Object.keys(value)) {
				out[entryKey] = sanitize(value[entryKey], entryKey, depth + 1);
			}
			return out;
		}
		const redacted = redactString(value);
		return redacted.length > MAX_GENERIC_STRING ? summarizeText(redacted) : redacted;
	}

	return { sanitize, redactString };
}

/**
 * 摘要一条 mux 帧（客户端或服务端）用于 JSONL 证据文件。
 * @param {string} direction "client" | "server"
 * @param {string | Buffer | object} raw 原始帧（JSON 文本或已解析对象）
 * @param {{ sanitize: Function }} sanitizer
 * @param {{ probe?: string, endpoint?: string, streamId?: string }} meta
 */
export function sanitizeMuxFrame(direction, raw, sanitizer, meta = {}) {
	const text = typeof raw === "string" ? raw : Buffer.isBuffer(raw) ? raw.toString("utf8") : JSON.stringify(raw);
	let message = null;
	let isJson = false;
	if (typeof raw === "object" && raw !== null && !Buffer.isBuffer(raw)) {
		message = raw;
		isJson = true;
	} else {
		try {
			message = JSON.parse(text);
			isJson = typeof message === "object" && message !== null;
		} catch {
			isJson = false;
		}
	}
	const base = {
		at: new Date().toISOString(),
		direction,
		probe: meta.probe ?? "unknown",
		bytes: Buffer.byteLength(text, "utf8"),
		sha256: shortHash(text),
	};
	if (!isJson) {
		return { ...base, json: false };
	}
	const frame = sanitizer.sanitize(message);
	const entry = {
		...base,
		json: true,
		wireType: typeof message.type === "string" ? message.type : "unknown",
	};
	if (typeof message.streamId === "string") entry.streamId = message.streamId;
	if (meta.via !== undefined) entry.via = meta.via;
	if (meta.endpoint !== undefined) entry.endpoint = meta.endpoint;
	else if (typeof message.endpoint === "string") entry.endpoint = message.endpoint;
	if (message.type === "item" && message.value && typeof message.value === "object") {
		const value = message.value;
		entry.valueType = typeof value.type === "string" ? value.type : "unknown";
		if (value.type === "event" && value.event && typeof value.event === "object") {
			entry.eventType = typeof value.event.type === "string" ? value.event.type : "unknown";
			if (typeof value.event.seq === "number") entry.seq = value.event.seq;
		}
		if (value.type === "snapshot" && typeof value.cursor === "number") entry.cursor = value.cursor;
		if (value.type === "ready") entry.ready = true;
	}
	if (message.type === "error" && message.error && typeof message.error === "object") {
		entry.errorCode = typeof message.error.code === "string" ? message.error.code : "unknown";
	}
	entry.frame = frame;
	return entry;
}

/**
 * 对 RPC 响应做脱敏摘要，保留错误码、错误消息与成功值结构。
 */
export function sanitizeRpcResponse(response, sanitizer) {
	const out = {
		http: response.http,
		contentType: response.contentType ?? null,
		isJson: response.isJson,
		envelopeType: response.envelope?.type ?? null,
		rpcIdPresent: typeof response.envelope?.rpcId === "string",
	};
	if (typeof response.rpcIdMatches === "boolean") out.rpcIdMatches = response.rpcIdMatches;
	if (response.transportError) out.transportError = response.transportError;
	if (response.isJson && response.envelope) {
		const result = response.envelope.result;
		if (result && typeof result === "object") {
			out.resultOk = result.ok === true;
			if (result.ok === true) {
				out.value = sanitizer.sanitize(result.value, "value");
			} else if (result.error && typeof result.error === "object") {
				out.error = {
					code: typeof result.error.code === "string" ? result.error.code : null,
					message: typeof result.error.message === "string" ? sanitizer.redactString(result.error.message).slice(0, 300) : null,
					details: sanitizer.sanitize(result.error.details, "details"),
				};
			}
		} else {
			out.resultPresent = false;
		}
	}
	if (!response.isJson && typeof response.text === "string") {
		out.textHead = sanitizer.redactString(response.text).slice(0, 120);
	}
	return out;
}

/**
 * 把 sanitized 结构压缩成“形状”视图：只保留键名与 JSON 类型，便于写入契约 facts。
 */
export function describeShape(value, depth = 0) {
	if (depth > 6) return "max-depth";
	if (value === null) return "null";
	if (Array.isArray(value)) {
		if (value.length === 0) return "array<empty>";
		return { type: "array", count: value.length, item: describeShape(value[0], depth + 1) };
	}
	if (typeof value === "string") {
		if (value.startsWith("sha256:")) return "string(id)";
		return "string";
	}
	if (typeof value === "number") return "number";
	if (typeof value === "boolean") return "boolean";
	if (typeof value === "object") {
		if (value.redactedText === true || value.redactedTexts === true) return value.redactedText === true ? "redacted-text" : "redacted-texts";
		const fields = {};
		for (const key of Object.keys(value)) {
			fields[key] = describeShape(value[key], depth + 1);
		}
		return { type: "object", fields };
	}
	return typeof value;
}

export function describeFrameShape(frameEntry) {
	if (!frameEntry?.json) return { json: false };
	const frame = frameEntry.frame ?? {};
	const shape = { wireType: frameEntry.wireType };
	if (frameEntry.valueType !== undefined) shape.valueType = frameEntry.valueType;
	if (frameEntry.eventType !== undefined) shape.eventType = frameEntry.eventType;
	if (typeof frameEntry.eventType === "string" && frameEntry.frame?.value?.event?.data) {
		shape.eventDataShape = describeShape(frameEntry.frame.value.event.data);
	}
	if (frameEntry.valueType === "ready" && frame.value) {
		shape.readyShape = describeShape(frame.value);
	}
	if (frameEntry.wireType === "error" && frame.error) {
		shape.errorShape = describeShape(frame.error);
	}
	if (typeof frameEntry.errorCode === "string") shape.errorCode = frameEntry.errorCode;
	return shape;
}
