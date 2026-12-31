#!/usr/bin/env node
/**
 * Native API v1 最小只读切片测试。
 *
 * 用隔离临时 Gateway home + 本地假 DSH 上游覆盖：
 *   - 默认关闭 404；旧 health/admin/pair 与透明 /api 代理零差异
 *   - 旧 config 与 edge 默认关闭、超时夹紧
 *   - 开启后未认证 401、跨站写 403、同源写 405
 *   - hello 能力协商字段（含 upstream 状态）
 *   - sessions 通过 UpstreamSession 注入上游 Cookie，白名单投影并丢弃未知字段
 *   - sessions/{id}/snapshot 严格 id 校验、固定 session/follow 首帧、白名单时间线与有界文本
 *   - 有界超时与固定上游错误码；日志不出现 Cookie/token/session id/正文
 */

import assert from "node:assert/strict";
import http from "node:http";
import https from "node:https";
import { createHash, randomUUID } from "node:crypto";
import { readFile, rm } from "node:fs/promises";
import { join } from "node:path";
import { test } from "node:test";
import {
	DEFAULT_CONFIG,
	applyEnvOverrides,
	mergeConfig,
	nativeApiEnabled,
	nativeApiTimeoutMs,
} from "../packages/gateway/src/config.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { decodeFrames } from "../packages/gateway/src/wsframe.ts";
import { deviceCookieHeader, makeTempHome, requestTls, waitFor } from "./test-harness.mjs";

const LAUNCH_TOKEN = "launch-token-native-api-SECRET";
const UPSTREAM_COOKIE_PAIR = "dsh-auth-native=upstream-cookie-SECRET";
const SECRET_UNKNOWN = "unknown-field-SECRET";
const SECRET_PROJECTION = "projection-SECRET";
const SECRET_SYSTEM = "system-instruction-SECRET";
const SECRET_CONTEXT = "injected-context-SECRET";
const SECRET_STREAM = "assistant-stream-SECRET";
const DURABLE_REQUEST_ID = "11111111-1111-4111-8111-111111111111";
const SNAPSHOT_SESSION_ID = "session-one";
const SNAPSHOT_MAX_ENTRIES = 100;
const SNAPSHOT_MAX_TEXT_LENGTH = 16 * 1024;
const SNAPSHOT_MAX_TOTAL_TEXT_LENGTH = 128 * 1024;

const DEFAULT_ITEMS = [
	{
		sessionId: "session-one",
		updatedAt: "2026-12-27T00:00:00.000Z",
		cwd: "/example/workspace",
		agentAvailable: true,
		running: false,
		blank: true,
		formatStatus: "idle",
		title: SECRET_UNKNOWN,
		name: SECRET_UNKNOWN,
		summary: SECRET_UNKNOWN,
		projections: {
			kind: "sequenced",
			asOfSeq: 7,
			values: { title: "Example session", privateValue: SECRET_PROJECTION },
			secret: SECRET_PROJECTION,
		},
		unknownField: SECRET_UNKNOWN,
	},
	{
		sessionId: "session-two",
		updatedAt: 12345,
		running: true,
		projections: { values: { title: null, privateValue: SECRET_PROJECTION } },
		unknownField: SECRET_UNKNOWN,
	},
	{
		sessionId: "session-long-title",
		projections: { values: { title: "t".repeat(257) } },
	},
	{ missingId: true, unknownField: SECRET_UNKNOWN },
	{ sessionId: 42 },
	{ sessionId: "x".repeat(300) },
];

function defaultHostSettings() {
	return {
		writable: true,
		hasDocument: true,
		namespaces: [
			{
				ns: "native-settings", autoGenerate: true, applies: "live", revision: 7,
				schema: { uid: 100, refs: {
					"1": { type: "boolean", meta: { description: "Enable the native fixture" } },
					"2": { type: "string", meta: { title: "Display name", description: "Visible fixture name" } },
					"3": { type: "const", value: "safe" },
					"4": { type: "const", value: "fast" },
					"5": { type: "union", list: [3, 4] },
					"6": { type: "number" },
					"7": { type: "string", meta: { role: "secret" } },
					"8": { type: "array", inner: 2 },
					"9": { type: "object", dict: { mode: 5, retries: 6, token: 7, tags: 8 } },
					"10": { type: "string" },
					"100": { type: "object", dict: { enabled: 1, nested: 9, name: 2 } },
				} },
				value: { enabled: true, nested: { mode: "safe", retries: 2, token: SECRET_UNKNOWN, tags: ["private-tag"] }, name: "fixture", private: SECRET_UNKNOWN },
				user: { nested: { mode: "safe" } },
				secrets: [{ path: ["nested", "token"], set: true }],
				private: SECRET_UNKNOWN,
			},
			{
				ns: "custom-settings", autoGenerate: false, applies: "live", revision: 3,
				schema: { uid: 1, refs: { "1": { type: "object", dict: {} } } }, value: {}, secrets: [],
			},
		],
	};
}

function setFixtureSetting(target, path, value) {
	let current = target;
	for (const segment of path.slice(0, -1)) {
		if (typeof current[segment] !== "object" || current[segment] === null) current[segment] = {};
		current = current[segment];
	}
	current[path.at(-1)] = value;
}

function eventRecord(type, seq, data, extra = {}) {
	return { type: "event", event: { type, seq, time: 1_800_000_000_000 + seq, data, ...extra } };
}

function directUserRecord(seq, content, extra = {}) {
	return eventRecord("user/message", seq, {
		id: `user-message-${String(seq)}`,
		role: "user",
		source: { kind: "user", rpcId: SECRET_UNKNOWN },
		content,
		...extra,
	}, { surfaceOp: "append" });
}

function replacementRecord(record) {
	return { ...record, event: { ...record.event, surfaceOp: { op: "replace", startSeq: 0, endSeq: 0 } } };
}

function defaultSnapshot() {
	return {
		type: "snapshot",
		header: { version: 4, id: SNAPSHOT_SESSION_ID, createdAt: 1_800_000_000_000, isSeeded: false },
		cursor: 11,
		hasMore: true,
		projections: { asOfSeq: 11, values: { title: SECRET_PROJECTION } },
		assistantStream: { revision: 1, stream: [SECRET_STREAM] },
		unknownSnapshotField: SECRET_UNKNOWN,
		records: [
			eventRecord("permission/preset", 0, { preset: "standard" }),
			directUserRecord(1, [
				{ type: "text", text: "Hello " },
				{ type: "reasoning", text: SECRET_UNKNOWN },
				{ type: "text", text: "native" },
				{ type: "image", attachment: { private: SECRET_UNKNOWN } },
			], { source: { kind: "user", rpcId: DURABLE_REQUEST_ID } }),
			eventRecord("user/message", 2, {
				id: "injected-context", role: "user", source: { kind: "agent.inject" },
				content: [{ type: "text", text: SECRET_CONTEXT }],
			}, { surfaceOp: "append" }),
			eventRecord("system/message", 3, {
				turn: 1, step: 1,
				message: {
					id: "system-notice", role: "system",
					source: {
						kind: "system-prompt",
						sections: [
							{ name: "instructions", state: "active", order: 0, contentIndex: 0, noticeIndex: [1, 2] },
						],
					},
					content: [
						{ type: "text", text: SECRET_SYSTEM },
						{ type: "text", text: "Notice one" },
						{ type: "text", text: "Notice two" },
					],
				},
			}, { surfaceOp: "append" }),
			eventRecord("system/message", 4, {
				turn: 1, step: 1,
				message: {
					id: "system-prompt-only", role: "system", source: { kind: "system-prompt" },
					content: [{ type: "text", text: SECRET_SYSTEM }],
				},
			}, { surfaceOp: "append" }),
			eventRecord("assistant/message", 5, {
				turn: 1, step: 1, interrupted: true,
				message: {
					id: "assistant-message", role: "assistant", source: { kind: "model", provider: "test", model: "test" },
					content: [
						{ type: "text", text: "Visible answer" },
						{ type: "reasoning", text: "Visible native reasoning" },
						{ type: "tool-call", id: "call-secret", name: SECRET_UNKNOWN, arguments: SECRET_UNKNOWN },
					],
				},
				stream: [{ type: "text", text: SECRET_STREAM }],
				usage: { outputTokens: 10 },
			}, { surfaceOp: "append" }),
			eventRecord("developer/message", 6, {
				turn: 1, step: 1,
				message: { id: "developer-message", role: "developer", source: { kind: "internal" }, content: [{ type: "text", text: SECRET_CONTEXT }] },
			}, { surfaceOp: "append" }),
			eventRecord("tool/result", 7, {
				turn: 1, step: 1,
				message: { id: "tool-message", role: "tool", source: { kind: "tool", callId: "call" }, toolCallId: "call", content: [{ type: "text", text: "Visible tool result" }], private: SECRET_UNKNOWN },
			}, { surfaceOp: "append" }),
			directUserRecord(8, [{ type: "file", attachment: {
				attachmentId: "attachment-file-1", name: "requirements.txt", bytes: 42, private: SECRET_UNKNOWN,
			} }]),
			replacementRecord(directUserRecord(9, [{ type: "text", text: SECRET_CONTEXT }], { source: { kind: "user" } })),
			{ type: "future-record", event: { type: "user/message", data: { secret: SECRET_UNKNOWN } } },
			eventRecord("plugin:future", 10, { secret: SECRET_UNKNOWN }, { ignorable: true }),
		],
	};
}

function serverFrame(payload, { opcode = 1, fin = true } = {}) {
	const body = Buffer.isBuffer(payload) ? payload : Buffer.from(String(payload), "utf8");
	const offset = body.length < 126 ? 2 : body.length < 65536 ? 4 : 10;
	const head = Buffer.alloc(offset);
	head[0] = (fin ? 0x80 : 0) | opcode;
	if (body.length < 126) head[1] = body.length;
	else if (body.length < 65536) {
		head[1] = 126;
		head.writeUInt16BE(body.length, 2);
	} else {
		head[1] = 127;
		head.writeBigUInt64BE(BigInt(body.length), 2);
	}
	return Buffer.concat([head, body]);
}

function sendServerJson(socket, value, fragment = false) {
	const payload = Buffer.from(JSON.stringify(value), "utf8");
	if (!fragment || payload.length < 2) {
		socket.write(serverFrame(payload));
		return;
	}
	const cut = Math.floor(payload.length / 2);
	socket.write(serverFrame(payload.subarray(0, cut), { fin: false }));
	socket.write(serverFrame(payload.subarray(cut), { opcode: 0 }));
}

function sleep(ms) {
	return new Promise((resolve) => setTimeout(resolve, ms));
}

/** 本地假 DSH：root launch-token 换 Cookie + session/list RPC + 透明代理回声。 */
async function startFakeDsh() {
	const control = {
		listMode: "ok", delayMs: 0, items: DEFAULT_ITEMS,
		followMode: "ok", followDelayMs: 0, snapshot: defaultSnapshot(), fragmentFollow: false, liveValues: [],
		createdSessionId: "session-created",
		uploadMode: "ok",
		imageMode: "ok",
		imageBytes: Buffer.from("fixture-image-bytes"),
		directoryMode: "ok",
		workspaceFileMode: "ok",
		workspaceFileBytes: Buffer.from([0, 1, 2, 3, 10, 13, 255, 128, 65, 66, 67]),
		historyPage: { cursor: 11, hasMore: true, records: [
			eventRecord("tool/call", 0, { callId: "call", name: "shell", arguments: "{\"command\":\"pwd\"}", private: SECRET_UNKNOWN }, { surfaceOp: "append" }),
			eventRecord("tool/result", 1, { message: { id: "tool-message", role: "tool", source: { kind: "tool", callId: "call" }, toolCallId: "call", content: [{ type: "text", text: "/workspace" }], private: SECRET_UNKNOWN } }, { surfaceOp: "append" }),
		] },
		approvalRequest: null,
		questionRequest: null,
		lastUsedModel: { provider: "fixture", model: "fast" },
		pendingModel: null,
		currentPermission: "workspace-write",
		modelCatalog: {
			default: { provider: "fixture", model: "fast" },
			groups: [{ id: "fixture", name: "Fixture AI", private: SECRET_UNKNOWN, models: [
				{ id: "fast", name: "Fast model", private: SECRET_UNKNOWN },
				{ id: "pro", name: "Pro model", description: "Reasoning model", reasoning: {
					efforts: [{ id: "low", name: "Low" }, { id: "high", name: "High" }], defaultEffort: "low",
				} },
			] }],
			failures: [{ id: "broken", name: "Broken", message: SECRET_UNKNOWN }],
		},
		permissionCatalog: {
			defaultPreset: "workspace-write",
			options: [
				{ value: "read-only", name: "Read only", description: "Read without writes" },
				{ value: "workspace-write", name: "Workspace write" },
				{ value: "danger-full-access", name: "Full access", description: "Unrestricted access" },
			],
			private: SECRET_UNKNOWN,
		},
		settingsDocument: defaultHostSettings(),
		settingsMutationMode: "ok",
	};
	const seen = { exchange: null, list: null, proxy: null, follow: null, history: null, events: null, eventResult: null, controlReads: [], controlWrites: [], mutations: [], uploads: [], imageRead: null, directory: null, workspaceList: null, workspaceFile: null, settingsReads: [], settingsWrites: [] };
	const upgradedSockets = new Set();
	const server = http.createServer(async (req, res) => {
		const chunks = [];
		for await (const chunk of req) chunks.push(chunk);
		const rawBody = Buffer.concat(chunks);
		const body = rawBody.toString("utf8");

		if (req.method === "GET" && (req.url ?? "").startsWith("/?token=")) {
			seen.exchange = { url: req.url, host: req.headers.host };
			res.writeHead(303, {
				location: "/",
				"set-cookie": `${UPSTREAM_COOKIE_PAIR}; Path=/; HttpOnly; SameSite=Strict`,
			});
			res.end();
			return;
		}
		if (req.method === "POST" && (req.url ?? "").startsWith("/api/session/uploadFileBinary?")) {
			const query = new URL(req.url, "http://fixture.invalid").searchParams;
			seen.uploads.push({ url: req.url, headers: { ...req.headers }, raw: rawBody });
			if (control.uploadMode === "invalid") {
				res.writeHead(200, { "content-type": "application/json" });
				res.end(JSON.stringify({ ok: false, error: { code: "session/attachment-invalid", message: SECRET_UNKNOWN, details: { secret: SECRET_UNKNOWN } } }));
				return;
			}
			const mediaType = query.get("mediaType");
			const name = query.get("name") ?? undefined;
			const value = mediaType === null ? {
				receiptId: randomUUID(),
				file: { attachmentId: "attachment-file-upload", name: name ?? "unnamed", bytes: rawBody.length, private: SECRET_UNKNOWN },
			} : {
				receiptId: randomUUID(),
				image: { attachmentId: "attachment-image-upload", mediaType, bytes: rawBody.length, width: 2, height: 3, ...(name === undefined ? {} : { name }), private: SECRET_UNKNOWN },
			};
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({ ok: true, value }));
			return;
		}
		if (req.method === "POST" && (req.url === "/api/settings/describe" || req.url === "/api/settings/mutate")) {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			let result;
			if (req.url === "/api/settings/describe") {
				seen.settingsReads.push({ headers: { ...req.headers }, envelope });
				result = { ok: true, value: control.settingsDocument };
			} else {
				const args = envelope?.payload?.args ?? {};
				seen.settingsWrites.push({ headers: { ...req.headers }, envelope });
				const namespace = control.settingsDocument.namespaces.find((candidate) => candidate.ns === args.ns);
				if (control.settingsMutationMode === "rejected") {
					result = { ok: false, error: { code: "settings/rejected", message: SECRET_UNKNOWN, details: { private: SECRET_UNKNOWN } } };
				} else if (control.settingsMutationMode === "conflict" || namespace === undefined || namespace.revision !== args.expectedRevision) {
					result = { ok: false, error: { code: "settings/conflict", message: SECRET_UNKNOWN, details: { private: SECRET_UNKNOWN } } };
				} else if (control.settingsMutationMode === "noop") {
					result = { ok: true, value: namespace };
				} else {
					for (const operation of args.ops ?? []) {
						if (operation.op === "set") {
							setFixtureSetting(namespace.value, operation.path, operation.value);
							namespace.user ??= {};
							setFixtureSetting(namespace.user, operation.path, operation.value);
						}
					}
					namespace.revision += 1;
					result = { ok: true, value: namespace };
				}
			}
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result }));
			return;
		}
		if (req.method === "POST" && req.url === "/api/directoryPicker/list") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.directory = { headers: { ...req.headers }, envelope };
			const path = envelope?.payload?.args?.path ?? "/home";
			res.writeHead(200, { "content-type": "application/json" });
			const result = control.directoryMode === "unavailable" ? {
				ok: false, error: { code: "directory-picker/unavailable", message: SECRET_UNKNOWN, details: {} },
			} : { ok: true, value: {
				path, home: "/home", private: SECRET_UNKNOWN,
				crumbs: [{ name: "workspace", path, hidden: false, private: SECRET_UNKNOWN }],
				entries: [
					{ name: "child", path: `${path}/child`, hidden: false, private: SECRET_UNKNOWN },
					{ name: ".hidden", path: `${path}/.hidden`, hidden: true },
				],
				truncated: false,
			} };
			res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result }));
			return;
		}
		if (req.method === "POST" && req.url === "/api/workspaceFiles/list") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.workspaceList = { headers: { ...req.headers }, envelope };
			const path = envelope?.payload?.args?.location?.path ?? "/example/workspace";
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
				path: "", private: SECRET_UNKNOWN,
				entries: [
					{ name: "native-workspace-download.bin", type: "file", size: control.workspaceFileBytes.length, private: SECRET_UNKNOWN },
					{ name: "child", type: "directory" },
					{ name: "socket", type: "other" },
				],
				truncated: false,
			} } }));
			return;
		}
		if (req.method === "POST" && req.url === "/api/workspaceFiles/readBytes") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.workspaceFile = { headers: { ...req.headers }, envelope };
			if (control.workspaceFileMode === "outside") {
				res.writeHead(200, { "content-type": "application/json" });
				res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: {
					ok: false, error: { code: "workspace-file/outside-workspace", message: SECRET_UNKNOWN, details: { path: SECRET_UNKNOWN } },
				} }));
				return;
			}
			const args = envelope?.payload?.args ?? {};
			const offset = args.options?.range?.offset ?? 0;
			const length = args.options?.range?.length ?? 11;
			const data = control.workspaceFileBytes.subarray(offset, offset + length);
			const bytes = control.workspaceFileMode === "too-large" ? 32 * 1024 * 1024 + 1 : control.workspaceFileBytes.length;
			const metadata = { type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
				absolutePath: args.location?.path ?? "/example/workspace/native-workspace-download.bin",
				version: "fixture-version-1", bytes, offset, data: control.workspaceFileMode === "invalid-placeholder" ? "not-null" : null,
				eof: offset + data.length >= bytes, private: SECRET_UNKNOWN,
			} }, attachments: [{ path: ["data"], codec: "bytes", part: "bytes-0" }] };
			const form = new FormData();
			form.set("bytes-0", new Blob([new Uint8Array(data)]));
			form.set("metadata", JSON.stringify(metadata));
			if (control.workspaceFileMode === "unknown-field") form.set("unexpected", SECRET_UNKNOWN);
			const encoded = new Response(form);
			res.writeHead(200, { "content-type": encoded.headers.get("content-type") });
			res.end(Buffer.from(await encoded.arrayBuffer()));
			return;
		}
		if (req.method === "POST" && req.url === "/api/session/list") {
			seen.list = { headers: { ...req.headers }, body };
			if (control.delayMs > 0) await sleep(control.delayMs);
			if (res.destroyed || res.writableEnded) return;
			if (control.listMode === "timeout") {
				if (!res.destroyed) res.writeHead(200, { "content-type": "application/json" });
				if (!res.destroyed) res.end(JSON.stringify({ ok: true }));
				return;
			}
			if (control.listMode === "http-500") {
				res.writeHead(500, { "content-type": "application/json" });
				res.end(JSON.stringify({ error: "upstream boom" }));
				return;
			}
			if (control.listMode === "http-404") {
				res.writeHead(404, { "content-type": "application/json" });
				res.end(JSON.stringify({ error: "not found" }));
				return;
			}
			if (control.listMode === "unauthorized") {
				res.writeHead(401, { "content-type": "application/json" });
				res.end(JSON.stringify({ error: "unauthorized" }));
				return;
			}
			if (control.listMode === "invalid-json") {
				res.writeHead(200, { "content-type": "application/json" });
				res.end("not-json");
				return;
			}
			let envelope;
			try {
				envelope = JSON.parse(body);
			} catch {
				envelope = { rpcId: randomUUID() };
			}
			if (control.listMode === "rpc-error") {
				res.writeHead(200, { "content-type": "application/json" });
				res.end(JSON.stringify({
					type: "server-response",
					rpcId: envelope.rpcId,
					result: { ok: false, error: { code: "internal", message: "upstream rpc failed" } },
				}));
				return;
			}
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({
				type: "server-response",
				rpcId: envelope.rpcId,
				result: { ok: true, value: { items: control.items } },
			}));
			return;
		}
		if (req.method === "POST" && req.url === "/api/session/attachment") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.imageRead = { headers: { ...req.headers }, envelope };
			const attachment = envelope?.payload?.args?.request?.attachment ?? {};
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
				attachment,
				data: (control.imageMode === "mismatch" ? Buffer.from("different") : control.imageBytes).toString("base64"),
			} } }));
			return;
		}
		if (req.method === "POST" && ["/api/session/projections", "/api/models/catalog", "/api/permissionPresets/catalog"].includes(req.url)) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		seen.controlReads.push({ url: req.url, envelope });
		const value = req.url === "/api/models/catalog" ? control.modelCatalog
			: req.url === "/api/permissionPresets/catalog" ? control.permissionCatalog
				: { kind: "sequenced", asOfSeq: 7, values: {
					modelSelection: { lastUsed: control.lastUsedModel, pending: control.pendingModel },
					permissions: { currentValue: control.currentPermission }, private: SECRET_UNKNOWN,
				} };
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value } }));
		return;
	}
	if (req.method === "POST" && ["/api/session/selectModel", "/api/permissionPresets/set"].includes(req.url)) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		seen.controlWrites.push({ url: req.url, envelope });
		const request = envelope?.payload?.args?.request ?? {};
		let value;
		if (req.url === "/api/session/selectModel") {
			const selected = { provider: request.provider, model: request.model,
				...(typeof request.reasoningEffort === "string" ? { reasoningEffort: request.reasoningEffort } : {}) };
			control.pendingModel = selected;
			value = { selected };
		} else {
			control.currentPermission = request.preset;
			value = { currentValue: control.currentPermission };
		}
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value } }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/$events/result") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.eventResult = { headers: { ...req.headers }, envelope };
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({
				type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: { accepted: true } },
			}));
			return;
		}
		if (req.method === "POST" && req.url === "/api/session/events") {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.history = { headers: { ...req.headers }, envelope };
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({
				type: "server-response",
				rpcId: envelope.rpcId,
				result: { ok: true, value: control.historyPage },
			}));
			return;
		}
		if (req.method === "POST" && ["/api/session/create", "/api/session/prompt", "/api/session/cancel"].includes(req.url)) {
			let envelope;
			try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
			seen.mutations.push({ url: req.url, headers: { ...req.headers }, envelope });
			const value = req.url === "/api/session/create"
				? { sessionId: control.createdSessionId }
				: { accepted: true };
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({
				type: "server-response",
				rpcId: envelope.rpcId,
				result: { ok: true, value },
			}));
			return;
		}
		if (req.method === "GET" && req.url === "/") {
			res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
			res.end("<!doctype html><html><body>__dsh_boot__ fake</body></html>");
			return;
		}
		// 透明 /api 代理回声（仅测试旧路由零差异）
		seen.proxy = { method: req.method, url: req.url, headers: { ...req.headers }, body };
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ ok: true }));
	});
	server.on("upgrade", (req, socket, head) => {
		upgradedSockets.add(socket);
		socket.on("close", () => upgradedSockets.delete(socket));
		socket.on("error", () => {});
		if (req.url !== "/api/remote.mux") {
			socket.destroy();
			return;
		}
		seen.follow = { headers: { ...req.headers }, body: null };
		const httpMode = control.followMode === "unauthorized" ? 401
			: control.followMode === "http-404" ? 404
				: control.followMode === "http-500" ? 500 : null;
		if (httpMode !== null) {
			socket.end(`HTTP/1.1 ${String(httpMode)} Error\r\nconnection: close\r\ncontent-length: 0\r\n\r\n`);
			return;
		}
		const key = req.headers["sec-websocket-key"];
		if (typeof key !== "string") {
			socket.end("HTTP/1.1 400 Bad Request\r\nconnection: close\r\ncontent-length: 0\r\n\r\n");
			return;
		}
		const accept = createHash("sha1").update(`${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`).digest("base64");
		socket.write(
			"HTTP/1.1 101 Switching Protocols\r\n" +
			"upgrade: websocket\r\nconnection: Upgrade\r\n" +
			`sec-websocket-accept: ${accept}\r\n\r\n`,
		);
		let buffered = Buffer.alloc(0);
		const respond = async (open) => {
			if (open?.endpoint === "$events") {
				seen.events = open;
				sendServerJson(socket, { type: "item", streamId: open.streamId, value: { type: "ready", clientId: "fixture-client" } });
				if (control.approvalRequest !== null) {
					sendServerJson(socket, {
						type: "item", streamId: open.streamId,
						value: {
							type: "waterfall", event: "approval/request", eventId: "approval-event-1",
							agentId: SNAPSHOT_SESSION_ID, request: control.approvalRequest,
						},
					});
				}
				if (control.questionRequest !== null) {
					sendServerJson(socket, {
						type: "item", streamId: open.streamId,
						value: {
							type: "waterfall", event: "user-questions/request", eventId: "question-event-1",
							agentId: SNAPSHOT_SESSION_ID, request: control.questionRequest,
						},
					});
				}
				return;
			}
			seen.follow.body = open;
			if (control.followDelayMs > 0) await sleep(control.followDelayMs);
			if (socket.destroyed || control.followMode === "timeout") return;
			if (control.followMode === "invalid-json") {
				socket.write(serverFrame("not-json"));
				return;
			}
			if (["rpc-error", "rpc-unavailable", "session-not-found"].includes(control.followMode)) {
				const code = control.followMode === "rpc-unavailable" ? "gateway/service-unavailable"
					: control.followMode === "session-not-found" ? "session/not-found" : "gateway/internal";
				sendServerJson(socket, {
					type: "error", streamId: open.streamId,
					error: { code, message: SECRET_UNKNOWN, details: { secret: SECRET_UNKNOWN } },
				});
				return;
			}
			const snapshot = control.followMode === "invalid-snapshot"
				? { type: "snapshot", header: { id: SNAPSHOT_SESSION_ID }, cursor: 0, hasMore: false }
				: control.followMode === "oversized"
					? { ...control.snapshot, padding: "x".repeat(1024 * 1024 + 4096) }
					: control.snapshot;
			sendServerJson(socket, {
				type: "item", streamId: open.streamId, value: snapshot,
			}, control.fragmentFollow);
			for (const value of control.liveValues) {
				sendServerJson(socket, { type: "item", streamId: open.streamId, value });
			}
		};
		const handleData = (chunk) => {
			buffered = Buffer.concat([buffered, chunk]);
			const decoded = decodeFrames(buffered);
			if (!decoded.ok) {
				socket.destroy();
				return;
			}
			buffered = decoded.rest;
			for (const frame of decoded.frames) {
				if (frame.opcode === 8) {
					socket.end();
					return;
				}
				if (frame.opcode !== 1) continue;
				try {
					const open = JSON.parse(frame.payload.toString("utf8"));
					respond(open).catch(() => socket.destroy());
				} catch {
					socket.destroy();
					return;
				}
			}
		};
		socket.on("data", handleData);
		if (head.length > 0) handleData(head);
	});
	await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
	const port = server.address().port;
	const close = () => new Promise((resolve) => {
		for (const socket of upgradedSockets) socket.destroy();
		server.close(resolve);
	});
	return { port, control, seen, close };
}

async function startGateway(upstreamPort, configPatch = {}) {
	const home = await makeTempHome("dshr-native-api-");
	const store = await Store.open(home);
	const logs = [];
	const config = mergeConfig(DEFAULT_CONFIG, {
		listenPort: 0,
		upstreamPort,
		autoFixUpstreamPort: false,
		...configPatch,
	});
	const gateway = new GatewayServer({
		store,
		config,
		env: {},
		log: (line) => logs.push(String(line)),
	});
	await gateway.start();
	const base = `https://127.0.0.1:${String(gateway.actualPort)}`;
	const adminToken = (await store.ensureSecrets()).adminToken;
	return { home, store, gateway, base, adminToken, logs };
}

async function stopGateway(gatewayFixture) {
	await gatewayFixture.gateway.stop();
	await rm(gatewayFixture.home, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
}

async function pairDevice(base, adminToken, name = "native-api-test") {
	const mint = await requestTls(`${base}/__dsh_remote__/admin/pair-code`, {
		method: "POST",
		headers: { "x-dshr-admin-token": adminToken, origin: base, accept: "application/json" },
	});
	assert.equal(mint.status, 200, mint.body);
	const code = JSON.parse(mint.body).code;
	const pair = await requestTls(`${base}/__dsh_remote__/pair`, {
		method: "POST",
		headers: { "content-type": "application/json", origin: base },
		body: JSON.stringify({ code, name }),
	});
	assert.equal(pair.status, 200, pair.body);
	const cookie = deviceCookieHeader(pair.setCookie);
	assert.ok(cookie, "配对应下发 dr_device_<instance> Cookie");
	return cookie;
}

async function deliverLaunchToken(base, adminToken, token = LAUNCH_TOKEN) {
	const response = await requestTls(`${base}/__dsh_remote__/admin/launch-token`, {
		method: "POST",
		headers: {
			"x-dshr-admin-token": adminToken,
			origin: base,
			"content-type": "application/json",
		},
		body: JSON.stringify({ token }),
	});
	assert.equal(response.status, 200, response.body);
}

async function startReadyNativeFixture(writesEnabled = false) {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port, { nativeApi: { enabled: true, writesEnabled, upstreamTimeoutMs: 250 } });
		const cookie = await pairDevice(gw.base, gw.adminToken);
		await deliverLaunchToken(gw.base, gw.adminToken);
		await waitFor("UpstreamSession 就绪", async () => {
			const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, { headers: { cookie } });
			return response.status === 200 && JSON.parse(response.body).upstream?.status === "ready";
		}, 5_000);
		return { upstream, gw, cookie };
	} catch (error) {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
		throw error;
	}
}

async function stopReadyNativeFixture(fixture) {
	try {
		await stopGateway(fixture.gw);
	} finally {
		await fixture.upstream.close();
	}
}

function snapshotUrl(gw, id = SNAPSHOT_SESSION_ID) {
	return `${gw.base}/__dsh_remote__/native/v1/sessions/${id}/snapshot`;
}

function readSseUntil(url, cookie, predicate) {
	return new Promise((resolve, reject) => {
		let text = "";
		let done = false;
		const request = https.request(url, {
			method: "GET",
			rejectUnauthorized: false,
			headers: { cookie, accept: "text/event-stream" },
		}, (response) => {
			response.setEncoding("utf8");
			response.on("data", (chunk) => {
				text += chunk;
				if (!done && predicate(text, response)) {
					done = true;
					clearTimeout(timer);
					resolve({ status: response.statusCode, headers: response.headers, text });
					request.destroy();
				}
			});
			response.on("end", () => {
				if (!done) {
					done = true;
					clearTimeout(timer);
					reject(new Error(`SSE ended before expected frame: ${text.slice(0, 500)}`));
				}
			});
		});
		const timer = setTimeout(() => {
			if (!done) {
				done = true;
				request.destroy();
				reject(new Error("SSE read timed out"));
			}
		}, 5_000);
		request.on("error", (error) => {
			if (!done) {
				done = true;
				clearTimeout(timer);
				reject(error);
			}
		});
		request.end();
	});
}

function assertNoSensitiveLog(logs) {
	const text = logs.join("\n");
	for (const secret of [
		LAUNCH_TOKEN,
		UPSTREAM_COOKIE_PAIR,
		"dr_device_",
		SECRET_UNKNOWN,
		SECRET_PROJECTION,
		SECRET_SYSTEM,
		SECRET_CONTEXT,
		SECRET_STREAM,
		SNAPSHOT_SESSION_ID,
		"launch-token-with-device-cookie",
		"request-body-SECRET",
	]) {
		assert.ok(!text.includes(secret), `日志不应包含敏感值 ${secret}`);
	}
}

// ---------- 1. 配置与默认关闭 ----------

test("配置解析：旧 config/edge 默认不启用，显式开启与超时夹紧", () => {
	assert.equal(DEFAULT_CONFIG.nativeApi.enabled, false);
	assert.equal(DEFAULT_CONFIG.nativeApi.writesEnabled, false);
	assert.equal(nativeApiEnabled(DEFAULT_CONFIG), false);

	const oldConfig = mergeConfig(DEFAULT_CONFIG, { upstreamPort: 52392 });
	assert.equal(nativeApiEnabled(oldConfig), false, "缺少 nativeApi 的旧 config 必须默认关闭");

	const edgeConfig = applyEnvOverrides(
		{ ...structuredClone(DEFAULT_CONFIG), role: "edge", mobile: { enabled: true } },
		{ DSHR_ACCESS_TOKEN: "edge-token-123", DSHR_FRP_ROLE: "visitor" },
	);
	assert.equal(nativeApiEnabled(edgeConfig), false, "edge 默认不启用 Native API");

	const enabled = mergeConfig(DEFAULT_CONFIG, { nativeApi: { enabled: true } });
	assert.equal(nativeApiEnabled(enabled), true);
	assert.equal(nativeApiTimeoutMs(enabled), 8000);
	assert.equal(nativeApiTimeoutMs(mergeConfig(DEFAULT_CONFIG, { nativeApi: { enabled: true, upstreamTimeoutMs: 1 } })), 250);
	assert.equal(nativeApiTimeoutMs(mergeConfig(DEFAULT_CONFIG, { nativeApi: { enabled: true, upstreamTimeoutMs: 999999 } })), 30000);
	assert.equal(nativeApiEnabled(mergeConfig(DEFAULT_CONFIG, { nativeApi: { enabled: "true" } })), false);
});

test("默认关闭：native 404，旧 health/admin/pair 与透明 /api 零差异", async () => {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port);
		const cookie = await pairDevice(gw.base, gw.adminToken);

		const unauth = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`);
		assert.equal(unauth.status, 404);
		assert.equal(JSON.parse(unauth.body).error.code, "not-found");

		const auth = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			headers: { cookie },
		});
		assert.equal(auth.status, 404, "默认关闭时带设备 Cookie 也必须 404");
		assert.equal(JSON.parse(auth.body).error.code, "not-found");

		const snapshot = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/snapshot`, {
			headers: { cookie },
		});
		assert.equal(snapshot.status, 404, "默认关闭时 snapshot 同样必须 404");
		assert.equal(JSON.parse(snapshot.body).error.code, "not-found");
		assert.equal(upstream.seen.follow, null);

		const health = await requestTls(`${gw.base}/__dsh_remote__/health`);
		assert.equal(health.status, 200);
		assert.equal(JSON.parse(health.body).ok, true);

		const admin = await requestTls(`${gw.base}/__dsh_remote__/admin/status`, {
			headers: { "x-dshr-admin-token": gw.adminToken, origin: gw.base },
		});
		assert.equal(admin.status, 200);

		const proxied = await requestTls(`${gw.base}/api/echo`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "text/plain" },
			body: "request-body-SECRET",
		});
		assert.equal(proxied.status, 200);
		assert.equal(proxied.body, JSON.stringify({ ok: true }));
		assert.equal(upstream.seen.proxy?.headers.host, `127.0.0.1:${String(upstream.port)}`);
		assert.equal(upstream.seen.proxy?.headers.origin, `http://127.0.0.1:${String(upstream.port)}`);
		assert.equal(upstream.seen.proxy?.headers.cookie, undefined, "设备 Cookie 仍不得透传上游");
		assertNoSensitiveLog(gw.logs);
	} finally {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
	}
});

// ---------- 2. 开启后的认证、同源写约束与 hello ----------

test("开启后：401/403/405、hello 能力协商、upstream 状态与日志脱敏", async () => {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port, { nativeApi: { enabled: true, upstreamTimeoutMs: 250 } });
		const cookie = await pairDevice(gw.base, gw.adminToken);

		const noCookie = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`);
		assert.equal(noCookie.status, 401, "开启且未认证必须 401，不能重定向");
		assert.deepEqual(JSON.parse(noCookie.body), {
			ok: false,
			error: { code: "unauthenticated", message: "设备未认证" },
		});

		const badCookie = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			headers: { cookie: "dr_device_0000000000000000=bad" },
		});
		assert.equal(badCookie.status, 401);

		const foreignWrite = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, {
			method: "POST",
			headers: { cookie, origin: "https://evil.example" },
		});
		assert.equal(foreignWrite.status, 403);
		assert.equal(JSON.parse(foreignWrite.body).error.code, "cross-origin-rejected");

		const noOriginWrite = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			method: "POST",
			headers: { cookie },
			body: "request-body-SECRET",
		});
		assert.equal(noOriginWrite.status, 403);

		const sameOriginWrite = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			method: "POST",
			headers: { cookie, origin: gw.base },
			body: "request-body-SECRET",
		});
		assert.equal(sameOriginWrite.status, 403, "Native 写端点必须受独立 writesEnabled 门禁保护");
		assert.equal(JSON.parse(sameOriginWrite.body).error.code, "writes-disabled");
		const disabledUpload = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/attachments`, {
			method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/octet-stream" }, body: "not-uploaded",
		});
		assert.equal(disabledUpload.status, 403);
		assert.equal(JSON.parse(disabledUpload.body).error.code, "writes-disabled");
		assert.equal(upstream.seen.uploads.length, 0);
		assert.equal(upstream.seen.mutations.length, 0);

		const helloBefore = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, {
			headers: { cookie, accept: "application/json" },
		});
		assert.equal(helloBefore.status, 200);
		assert.equal(helloBefore.headers["cache-control"], "no-store");
		assert.equal(helloBefore.headers["x-content-type-options"], "nosniff");
		const hello = JSON.parse(helloBefore.body);
		assert.equal(hello.ok, true);
		assert.equal(hello.apiVersion, "v1");
		assert.deepEqual(hello.features, {
			hello: true,
			sessions: { list: true, detail: true, history: true, events: true, create: false, prompt: false, cancel: false },
			eventAck: false,
			eventResume: false,
			realtimeTokenDelta: false,
			approvals: false,
			userQuestions: false,
			sessionControls: true,
			modelSelection: false,
			permissionSelection: false,
			attachmentUpload: false,
			imageDownload: true,
			directoryBrowser: true,
			workspaceFiles: true,
			hostSettings: true,
			hostSettingsMutation: false,
		});
		assert.equal(hello.fallbackToWebView, true);
		assert.equal(hello.upstream.status, "idle");
		assert.equal(hello.upstream.managedSession, false);
		const goldenHello = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "hello.golden.json"), "utf8"));
		assert.deepEqual(Object.keys(hello).sort(), Object.keys(goldenHello).sort());
		assert.deepEqual(Object.keys(hello.features).sort(), Object.keys(goldenHello.features).sort());

		await deliverLaunchToken(gw.base, gw.adminToken);
		await waitFor("UpstreamSession 就绪", async () => {
			const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, {
				headers: { cookie },
			});
			if (response.status !== 200) return false;
			const payload = JSON.parse(response.body);
			return payload.upstream?.status === "ready" && payload.upstream?.managedSession === true;
		}, 5_000);
		assert.equal(upstream.seen.exchange?.url, `/?token=${LAUNCH_TOKEN}`);

		const unknown = await requestTls(`${gw.base}/__dsh_remote__/native/v1/events`, {
			headers: { cookie },
		});
		assert.equal(unknown.status, 404);
		assert.equal(JSON.parse(unknown.body).error.code, "not-found");

		assertNoSensitiveLog(gw.logs);
	} finally {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
	}
});

// ---------- 3. sessions 白名单投影与上游规则 ----------

test("开启后：sessions 复用 UpstreamSession Cookie 与回环头规则，丢弃未知字段", async () => {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port, { nativeApi: { enabled: true, upstreamTimeoutMs: 250 } });
		const cookie = await pairDevice(gw.base, gw.adminToken);
		await deliverLaunchToken(gw.base, gw.adminToken);
		await waitFor("UpstreamSession 就绪", async () => {
			const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, {
				headers: { cookie },
			});
			return response.status === 200 && JSON.parse(response.body).upstream?.status === "ready";
		}, 5_000);

		const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			headers: { cookie, origin: "https://gateway.invalid" },
		});
		assert.equal(response.status, 200, response.body);
		assert.equal(response.headers["cache-control"], "no-store");
		assert.equal(response.headers["x-content-type-options"], "nosniff");
		assert.equal(response.headers["set-cookie"], undefined);
		const payload = JSON.parse(response.body);
		assert.equal(payload.ok, true);
		assert.equal(payload.apiVersion, "v1");
		assert.equal(payload.count, 3);
		assert.deepEqual(payload.sessions, [
			{
				id: "session-one",
				title: "Example session",
				updatedAt: "2026-12-27T00:00:00.000Z",
				cwd: "/example/workspace",
				agentAvailable: true,
				running: false,
				blank: true,
				formatStatus: "idle",
			},
			{
				id: "session-two",
				updatedAt: 12345,
				running: true,
			},
			{ id: "session-long-title" },
		]);
		assert.ok(!response.body.includes(SECRET_UNKNOWN), "未知字段不得透传");
		assert.ok(!response.body.includes(SECRET_PROJECTION), "projections 不得透传");
		const goldenSessions = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "sessions.golden.json"), "utf8"));
		assert.deepEqual(Object.keys(payload).sort(), Object.keys(goldenSessions).sort());
		assert.deepEqual(Object.keys(payload.sessions[0]).sort(), Object.keys(goldenSessions.sessions[0]).sort());

		const seenList = upstream.seen.list;
		assert.ok(seenList, "上游必须收到 session/list");
		assert.equal(seenList.headers.host, `127.0.0.1:${String(upstream.port)}`);
		assert.equal(seenList.headers.origin, `http://127.0.0.1:${String(upstream.port)}`);
		assert.equal(seenList.headers.cookie, UPSTREAM_COOKIE_PAIR, "只注入 UpstreamSession 上游 Cookie");
		assert.ok(!String(seenList.headers.cookie).includes("dr_device_"), "设备 Cookie 不得透传");
		const sent = JSON.parse(seenList.body);
		assert.equal(sent.type, "client-request");
		assert.match(sent.rpcId, /^[0-9a-f-]{36}$/);
		assert.equal(sent.method, "session/list");
		assert.deepEqual(sent.payload, { args: { _request: {} } });

		assertNoSensitiveLog(gw.logs);
	} finally {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
	}
});

// ---------- 4. 有界超时与固定错误码 ----------

test("开启后：上游错误映射固定错误码，超时有界（504）", async () => {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port, { nativeApi: { enabled: true, upstreamTimeoutMs: 250 } });
		const cookie = await pairDevice(gw.base, gw.adminToken);

		const callSessions = () => requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions`, {
			headers: { cookie },
		});

		for (const [mode, expectedCode] of [
			["http-500", "upstream-http-error"],
			["http-404", "upstream-rpc-unavailable"],
			["rpc-error", "upstream-rpc-error"],
			["invalid-json", "upstream-invalid-response"],
			["unauthorized", "upstream-unauthorized"],
		]) {
			upstream.control.listMode = mode;
			upstream.control.delayMs = 0;
			const response = await callSessions();
			assert.equal(response.status, 502, `${mode} 应映射 502`);
			const body = JSON.parse(response.body);
			assert.equal(body.ok, false);
			assert.equal(body.error.code, expectedCode, `${mode} 错误码`);
			assert.ok(typeof body.error.message === "string" && body.error.message.length > 0);
		}

		upstream.control.listMode = "timeout";
		upstream.control.delayMs = 1200;
		const started = Date.now();
		const timedOut = await callSessions();
		const elapsed = Date.now() - started;
		assert.equal(timedOut.status, 504, timedOut.body);
		assert.equal(JSON.parse(timedOut.body).error.code, "upstream-timeout");
		assert.ok(elapsed < 1200, `有界超时应在配置窗口附近返回（实际 ${String(elapsed)}ms）`);

		assertNoSensitiveLog(gw.logs);
	} finally {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
	}
});

// ---------- 5. 单会话 snapshot：认证、严格 id 与固定上游 wire ----------

test("session snapshot：未认证 401、id 严格解码/校验，非法 id 不触达上游", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const noCookie = await requestTls(snapshotUrl(gw));
		assert.equal(noCookie.status, 401);
		assert.equal(JSON.parse(noCookie.body).error.code, "unauthenticated");
		assert.equal(upstream.seen.follow, null);

		for (const id of [
			"", "session-one%2Fother", "session-one%5Cother", "session-one%252Fother",
			"%00", "%E0%A4%A", "a".repeat(257), "session%20one", "%E4%BC%9A%E8%AF%9D",
			"session-one/extra",
		]) {
			const response = await requestTls(snapshotUrl(gw, id), { headers: { cookie } });
			assert.equal(response.status, 400, `${id} 应在路由边界拒绝`);
			assert.equal(JSON.parse(response.body).error.code, "invalid-session-id");
			assert.equal(upstream.seen.follow, null, `${id} 不得触发上游 RPC`);
		}
		const traversal = await requestTls(snapshotUrl(gw, "%2E%2E"), { headers: { cookie } });
		assert.ok(traversal.status === 400 || traversal.status === 404, "URL 规范化或 BFF 校验必须拒绝 dot segment");
		assert.equal(upstream.seen.follow, null);

		const write = await requestTls(snapshotUrl(gw), {
			method: "POST", headers: { cookie, origin: gw.base }, body: "{}",
		});
		assert.equal(write.status, 405);
		assert.equal(JSON.parse(write.body).error.code, "method-not-allowed");
		assert.equal(upstream.seen.follow, null);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

test("session snapshot：首个 follow snapshot 白名单、未知类型容错、空正文与固定 payload", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		upstream.control.fragmentFollow = true;
		const response = await requestTls(`${snapshotUrl(gw, "session%2Done")}?method=session%2Fprompt&cursor=999`, {
			headers: { cookie, origin: "https://gateway.invalid" },
		});
		assert.equal(response.status, 200, response.body);
		assert.equal(response.headers["cache-control"], "no-store");
		assert.equal(response.headers["set-cookie"], undefined);
		const payload = JSON.parse(response.body);
		assert.deepEqual(payload, {
			ok: true,
			apiVersion: "v1",
			sessionId: SNAPSHOT_SESSION_ID,
			cursor: 11,
			hasMore: true,
			entries: [
				{ id: "user-message-1", seq: 1, role: "user", timestamp: 1_800_000_000_001, status: "completed", text: "Hello \nnative", textTruncated: false, requestId: DURABLE_REQUEST_ID },
				{ id: "system-notice", seq: 3, role: "system", timestamp: 1_800_000_000_003, status: "completed", text: "Notice one\nNotice two", textTruncated: false },
				{ id: "assistant-message", seq: 5, role: "assistant", timestamp: 1_800_000_000_005, status: "interrupted", text: "Visible answer", textTruncated: false, reasoning: "Visible native reasoning", reasoningTruncated: false },
				{ id: "tool-message", seq: 7, role: "tool", timestamp: 1_800_000_000_007, status: "completed", text: "Visible tool result", textTruncated: false, callId: "call", resultIsError: false },
				{ id: "user-message-8", seq: 8, role: "user", timestamp: 1_800_000_000_008, status: "completed", text: "", textTruncated: false, attachments: [
					{ kind: "file", attachmentId: "attachment-file-1", name: "requirements.txt", bytes: 42 },
				] },
			],
			count: 5,
			diagnostics: { ignoredRecords: 7, omittedEntries: 0, truncatedTextEntries: 0 },
		});
		const golden = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "session-snapshot.golden.json"), "utf8"));
		assert.deepEqual(payload, golden);
		for (const secret of [SECRET_UNKNOWN, SECRET_PROJECTION, SECRET_SYSTEM, SECRET_CONTEXT, SECRET_STREAM]) {
			assert.ok(!response.body.includes(secret), `内部字段不得透传：${secret}`);
		}
		const handshake = upstream.seen.follow;
		assert.ok(handshake, "必须经 remote.mux 调 session/follow");
		assert.equal(handshake.headers.host, `127.0.0.1:${String(upstream.port)}`);
		assert.equal(handshake.headers.origin, `http://127.0.0.1:${String(upstream.port)}`);
		assert.equal(handshake.headers.cookie, UPSTREAM_COOKIE_PAIR);
		assert.deepEqual(handshake.body, {
			type: "open",
			streamId: "native-snapshot",
			endpoint: "session/follow",
			payload: { args: { request: { address: { kind: "session", sessionId: SNAPSHOT_SESSION_ID } } } },
		});
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 6. snapshot 条目、文本与上游响应上限 ----------

test("session snapshot：单条/总文本/总条目有界，截断与省略计入固定 diagnostics", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const base = defaultSnapshot();
		upstream.control.snapshot = { ...base, records: [directUserRecord(0, [{ type: "text", text: "x".repeat(SNAPSHOT_MAX_TEXT_LENGTH + 1) }])] };
		const longResponse = await requestTls(snapshotUrl(gw), { headers: { cookie } });
		assert.equal(longResponse.status, 200, longResponse.body);
		const longPayload = JSON.parse(longResponse.body);
		assert.equal(longPayload.entries[0].text.length, SNAPSHOT_MAX_TEXT_LENGTH);
		assert.equal(longPayload.entries[0].textTruncated, true);
		assert.deepEqual(longPayload.diagnostics, { ignoredRecords: 0, omittedEntries: 0, truncatedTextEntries: 1 });

		upstream.control.snapshot = {
			...base,
			records: Array.from({ length: 9 }, (_, seq) => directUserRecord(seq, [{ type: "text", text: "x".repeat(16_000) }])),
		};
		const totalResponse = await requestTls(snapshotUrl(gw), { headers: { cookie } });
		assert.equal(totalResponse.status, 200, totalResponse.body);
		const totalPayload = JSON.parse(totalResponse.body);
		assert.equal(totalPayload.entries.reduce((sum, entry) => sum + entry.text.length, 0), SNAPSHOT_MAX_TOTAL_TEXT_LENGTH);
		assert.equal(totalPayload.entries.at(-1).text.length, 3072);
		assert.equal(totalPayload.entries.at(-1).textTruncated, true);
		assert.deepEqual(totalPayload.diagnostics, { ignoredRecords: 0, omittedEntries: 0, truncatedTextEntries: 1 });

		upstream.control.snapshot = {
			...base,
			records: Array.from({ length: SNAPSHOT_MAX_ENTRIES + 5 }, (_, seq) => directUserRecord(seq, [])),
		};
		const manyResponse = await requestTls(snapshotUrl(gw), { headers: { cookie } });
		assert.equal(manyResponse.status, 200, manyResponse.body);
		const manyPayload = JSON.parse(manyResponse.body);
		assert.equal(manyPayload.entries.length, SNAPSHOT_MAX_ENTRIES);
		assert.equal(manyPayload.count, SNAPSHOT_MAX_ENTRIES);
		assert.ok(manyPayload.entries.every((entry) => entry.text === "" && entry.textTruncated === false));
		assert.deepEqual(manyPayload.diagnostics, { ignoredRecords: 0, omittedEntries: 5, truncatedTextEntries: 0 });

		upstream.control.followMode = "oversized";
		const oversized = await requestTls(snapshotUrl(gw), { headers: { cookie } });
		assert.equal(oversized.status, 502, oversized.body);
		assert.equal(JSON.parse(oversized.body).error.code, "upstream-invalid-response");
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 7. snapshot 固定错误映射与超时 ----------

test("session snapshot：上游握手/stream/JSON 错误固定映射，超时有界", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		for (const [mode, expectedStatus, expectedCode] of [
			["http-500", 502, "upstream-http-error"],
			["http-404", 502, "upstream-rpc-unavailable"],
			["rpc-unavailable", 502, "upstream-rpc-unavailable"],
			["rpc-error", 502, "upstream-rpc-error"],
			["session-not-found", 404, "not-found"],
			["invalid-json", 502, "upstream-invalid-response"],
			["invalid-snapshot", 502, "upstream-invalid-response"],
			["unauthorized", 502, "upstream-unauthorized"],
		]) {
			upstream.control.followMode = mode;
			upstream.control.followDelayMs = 0;
			const response = await requestTls(snapshotUrl(gw), { headers: { cookie } });
			assert.equal(response.status, expectedStatus, `${mode}: ${response.body}`);
			const body = JSON.parse(response.body);
			assert.equal(body.ok, false);
			assert.equal(body.error.code, expectedCode);
			assert.ok(!response.body.includes(SECRET_UNKNOWN));
		}
		upstream.control.followMode = "timeout";
		upstream.control.followDelayMs = 1200;
		const started = Date.now();
		const timedOut = await requestTls(snapshotUrl(gw), { headers: { cookie } });
		const elapsed = Date.now() - started;
		assert.equal(timedOut.status, 504, timedOut.body);
		assert.equal(JSON.parse(timedOut.body).error.code, "upstream-timeout");
		assert.ok(elapsed < 1200, `snapshot 超时应受配置窗口约束（实际 ${String(elapsed)}ms）`);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 8. 独立写门禁与固定 create/prompt/cancel wire ----------

test("session writes：双开关、同源认证、稳定 requestId、固定 admission 回执与输入边界", async () => {
	const upstream = await startFakeDsh();
	let gw;
	try {
		gw = await startGateway(upstream.port, {
			nativeApi: { enabled: true, writesEnabled: true, upstreamTimeoutMs: 250 },
		});
		const cookie = await pairDevice(gw.base, gw.adminToken);
		await deliverLaunchToken(gw.base, gw.adminToken);
		await waitFor("UpstreamSession 就绪", async () => {
			const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, { headers: { cookie } });
			return response.status === 200 && JSON.parse(response.body).upstream?.status === "ready";
		}, 5_000);
		const hello = await requestTls(`${gw.base}/__dsh_remote__/native/v1/hello`, { headers: { cookie } });
		assert.deepEqual(JSON.parse(hello.body).features.sessions, {
			list: true, detail: true, history: true, events: true, create: true, prompt: true, cancel: true,
		});
		const post = async (path, payload, headers = {}) => requestTls(`${gw.base}/__dsh_remote__/native/v1${path}`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/json", ...headers },
			body: JSON.stringify(payload),
		});
		const created = await post("/sessions", { cwd: "/example/new-workspace" });
		assert.equal(created.status, 200, created.body);
		assert.deepEqual(JSON.parse(created.body), {
			ok: true, apiVersion: "v1", sessionId: "session-created", accepted: true,
		});
		const requestId = randomUUID();
		const prompt = await post("/sessions/session-created/prompts", {
			clientRequestId: requestId, text: "Hello from Kotlin", mode: "queue",
		});
		assert.equal(prompt.status, 200, prompt.body);
		assert.deepEqual(JSON.parse(prompt.body), {
			ok: true, apiVersion: "v1", sessionId: "session-created", requestId, accepted: true,
		});
		const cancel = await post("/sessions/session-created/cancel", {});
		assert.equal(cancel.status, 200, cancel.body);
		assert.deepEqual(JSON.parse(cancel.body), {
			ok: true, apiVersion: "v1", sessionId: "session-created", accepted: true,
		});
		assert.equal(upstream.seen.mutations.length, 3);
		const [createWire, promptWire, cancelWire] = upstream.seen.mutations;
		assert.deepEqual(createWire.envelope.payload, { args: { request: { cwd: "/example/new-workspace" } } });
		assert.deepEqual(promptWire.envelope.payload, { args: { request: {
			requestId, sessionId: "session-created", mode: "queue",
			content: [{ type: "text", text: "Hello from Kotlin" }],
		} } });
		assert.deepEqual(cancelWire.envelope.payload, { args: { request: { sessionId: "session-created" } } });
		for (const mutation of upstream.seen.mutations) {
			assert.equal(mutation.headers.cookie, UPSTREAM_COOKIE_PAIR);
			assert.ok(!String(mutation.headers.cookie).includes("dr_device_"));
			assert.match(mutation.envelope.rpcId, /^[0-9a-f-]{36}$/);
		}

		const beforeInvalid = upstream.seen.mutations.length;
		for (const payload of [
			{ clientRequestId: "not-a-uuid", text: "do not send" },
			{ clientRequestId: randomUUID(), text: "" },
			{ clientRequestId: randomUUID(), text: "x".repeat(64 * 1024 + 1) },
			{ clientRequestId: randomUUID(), text: "valid", mode: "unexpected" },
		]) {
			const invalid = await post("/sessions/session-created/prompts", payload);
			assert.equal(invalid.status, 400, invalid.body);
			assert.equal(JSON.parse(invalid.body).error.code, "invalid-request");
		}
		assert.equal(upstream.seen.mutations.length, beforeInvalid, "非法 Native 输入不得触达 Host");
		const foreign = await post("/sessions/session-created/cancel", {}, { origin: "https://evil.example" });
		assert.equal(foreign.status, 403);
		assert.equal(JSON.parse(foreign.body).error.code, "cross-origin-rejected");
		assert.equal(upstream.seen.mutations.length, beforeInvalid);
		const noCookie = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-created/cancel`, {
			method: "POST", headers: { origin: gw.base, "content-type": "application/json" }, body: "{}",
		});
		assert.equal(noCookie.status, 401);
		assert.equal(upstream.seen.mutations.length, beforeInvalid);
		assertNoSensitiveLog(gw.logs);
	} finally {
		if (gw !== undefined) await stopGateway(gw);
		await upstream.close();
	}
});

// ---------- 9. 附件原始字节上传、receipt prompt 与持久 requestId 投影 ----------

test("attachments：流式原始字节上传、图片/文件 receipt、attachment-only prompt 与固定边界", async () => {
	const fixture = await startReadyNativeFixture(true);
	try {
		const { gw, upstream, cookie } = fixture;
		const upload = (query, body, headers = {}) => requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/attachments${query}`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/octet-stream", ...headers },
			body,
			timeoutMs: 2_000,
		});
		const fileBytes = Buffer.from([0, 1, 2, 3, 254, 255, 10, 13]);
		const fileUpload = await upload(`?name=${encodeURIComponent("notes & more.bin")}`, fileBytes);
		assert.equal(fileUpload.status, 200, fileUpload.body);
		const file = JSON.parse(fileUpload.body);
		assert.equal(file.ok, true);
		assert.equal(file.apiVersion, "v1");
		assert.equal(file.sessionId, "session-one");
		assert.match(file.receiptId, /^[0-9a-f-]{36}$/);
		assert.deepEqual({ ...file, receiptId: "receipt" }, {
			ok: true, apiVersion: "v1", sessionId: "session-one", receiptId: "receipt", kind: "file",
			attachmentId: "attachment-file-upload", name: "notes & more.bin", bytes: fileBytes.length,
		});
		assert.equal(upstream.seen.uploads.length, 1);
		assert.ok(fileBytes.equals(upstream.seen.uploads[0].raw), "原始附件字节必须逐字节透传");
		assert.equal(upstream.seen.uploads[0].headers.cookie, UPSTREAM_COOKIE_PAIR);
		assert.equal(upstream.seen.uploads[0].headers["content-type"], "application/octet-stream");
		assert.ok(!String(upstream.seen.uploads[0].headers.cookie).includes("dr_device_"));

		const imageUpload = await upload(`?name=${encodeURIComponent("diagram.png")}&mediaType=image%2Fpng`, Buffer.from("fixture-image-bytes"));
		assert.equal(imageUpload.status, 200, imageUpload.body);
		const image = JSON.parse(imageUpload.body);
		assert.equal(image.kind, "image");
		assert.equal(image.mediaType, "image/png");
		assert.equal(image.width, 2);
		assert.equal(image.height, 3);
		assert.equal(image.name, "diagram.png");
		assert.ok(!imageUpload.body.includes(SECRET_UNKNOWN));

		const imageQuery = new URLSearchParams({
			attachmentId: image.attachmentId, mediaType: image.mediaType, name: image.name,
			bytes: String(image.bytes), width: String(image.width), height: String(image.height),
		}).toString();
		const imagePath = `${gw.base}/__dsh_remote__/native/v1/sessions/session-one/image?${imageQuery}`;
		const imageUnauthenticated = await requestTls(imagePath);
		assert.equal(imageUnauthenticated.status, 401);
		const imageRead = await requestTls(imagePath, { headers: { cookie } });
		assert.equal(imageRead.status, 200, imageRead.body);
		assert.equal(imageRead.headers["content-type"], "image/png");
		assert.equal(imageRead.headers["cache-control"], "private, no-store");
		assert.equal(imageRead.headers["x-content-type-options"], "nosniff");
		assert.ok(upstream.control.imageBytes.equals(imageRead.raw));
		assert.equal(upstream.seen.imageRead.headers.cookie, UPSTREAM_COOKIE_PAIR);
		assert.deepEqual(upstream.seen.imageRead.envelope.payload, { args: { request: {
			sessionId: "session-one", attachment: {
				attachmentId: image.attachmentId, mediaType: "image/png", bytes: image.bytes,
				width: image.width, height: image.height, name: image.name,
			},
		} } });
		const priorRead = upstream.seen.imageRead;
		const invalidRead = await requestTls(imagePath.replace(`bytes=${image.bytes}`, "bytes=-1"), { headers: { cookie } });
		assert.equal(invalidRead.status, 400);
		assert.equal(upstream.seen.imageRead, priorRead, "非法图片参数不得触达 Host");
		upstream.control.imageMode = "mismatch";
		const mismatched = await requestTls(imagePath, { headers: { cookie } });
		assert.equal(mismatched.status, 502);
		assert.equal(JSON.parse(mismatched.body).error.code, "upstream-invalid-response");
		upstream.control.imageMode = "ok";

		const requestId = randomUUID();
		const prompt = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/prompts`, {
			method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ clientRequestId: requestId, text: "", attachments: [{ receiptId: file.receiptId }, { receiptId: image.receiptId }] }),
		});
		assert.equal(prompt.status, 200, prompt.body);
		const promptWire = upstream.seen.mutations.at(-1);
		assert.deepEqual(promptWire.envelope.payload, { args: { request: {
			requestId, sessionId: "session-one", mode: "queue",
			content: [{ type: "file", receiptId: file.receiptId }, { type: "file", receiptId: image.receiptId }],
		} } });
		const beforeInvalid = upstream.seen.mutations.length;
		for (const attachments of [
			[{ receiptId: "not-a-uuid" }],
			[{ receiptId: file.receiptId }, { receiptId: file.receiptId }],
		]) {
			const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/prompts`, {
				method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/json" },
				body: JSON.stringify({ clientRequestId: randomUUID(), text: "", attachments }),
			});
			assert.equal(invalid.status, 400, invalid.body);
		}
		assert.equal(upstream.seen.mutations.length, beforeInvalid, "非法附件 receipt 不得触达 Host prompt");

		upstream.control.uploadMode = "invalid";
		const rejected = await upload("?name=rejected.txt", "rejected-by-host");
		assert.equal(rejected.status, 422, rejected.body);
		assert.equal(JSON.parse(rejected.body).error.code, "attachment-invalid");
		assert.ok(!rejected.body.includes(SECRET_UNKNOWN));

		const beforeBadUploads = upstream.seen.uploads.length;
		const wrongType = await upload("", "not-uploaded", { "content-type": "text/plain" });
		assert.equal(wrongType.status, 415);
		const foreign = await upload("", "not-uploaded", { origin: "https://evil.example" });
		assert.equal(foreign.status, 403);
		assert.equal(upstream.seen.uploads.length, beforeBadUploads);
		const tooLarge = await upload("", "", { "content-length": String(64 * 1024 * 1024 + 1) });
		assert.equal(tooLarge.status, 413, tooLarge.body);
		assert.equal(JSON.parse(tooLarge.body).error.code, "attachment-too-large");
		assert.equal(upstream.seen.uploads.length, beforeBadUploads);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 10. SSE opening snapshot、append/replace 与活动状态 ----------

test("session events：SSE 首帧替换、白名单 append/replace、turn activity 与固定错误", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const appended = directUserRecord(12, [{ type: "text", text: "Live appended message" }]);
		const replacementBase = directUserRecord(13, [{ type: "text", text: "Live replacement message" }]);
		const replacement = {
			...replacementBase,
			event: {
				...replacementBase.event,
				surfaceOp: { op: "replace", startSeq: 1, endSeq: 1 },
			},
		};
		upstream.control.liveValues = [
			appended,
			replacement,
			eventRecord("turn/end", 14, { reason: { kind: "complete" } }, { surfaceOp: "append" }),
		];
		const noCookie = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`);
		assert.equal(noCookie.status, 401);
		const sse = await readSseUntil(
			`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`,
			cookie,
			(text) => text.includes("event: activity") && text.includes("Live replacement message"),
		);
		assert.equal(sse.status, 200);
		assert.match(sse.headers["content-type"], /^text\/event-stream/);
		assert.equal(sse.headers["cache-control"], "no-store, no-transform");
		assert.ok(sse.text.includes("event: snapshot\n"), "必须先发送 opening snapshot");
		assert.ok(sse.text.includes("event: entry\n"), "必须发送白名单 durable entry");
		assert.ok(sse.text.includes("Live appended message"));
		assert.ok(sse.text.includes('"operation":"replace"'));
		assert.ok(sse.text.includes('"replaceStartSeq":1'));
		assert.ok(sse.text.includes('"replaceEndSeq":1'));
		assert.ok(sse.text.includes('"type":"activity"'));
		assert.ok(sse.text.includes('"state":"idle"'));
		for (const secret of [SECRET_UNKNOWN, SECRET_PROJECTION, SECRET_SYSTEM, SECRET_CONTEXT, SECRET_STREAM]) {
			assert.ok(!sse.text.includes(secret), `SSE 不透传内部字段 ${secret}`);
		}
		upstream.control.followMode = "session-not-found";
		const missing = await readSseUntil(
			`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`,
			cookie,
			(text) => text.includes("event: stream-error"),
		);
		assert.equal(missing.status, 200, "WebSocket 已升级后错误通过 SSE stream-error 表达");
		assert.ok(missing.text.includes('"code":"not-found"'));
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 10. 固定日志切点的历史分页 ----------

test("session history：session/events 固定切点、白名单分页与严格游标", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		for (const query of ["", "beforeSeq=1", "throughSeq=11", "beforeSeq=&throughSeq=11", "beforeSeq=-1&throughSeq=11", "beforeSeq=12&throughSeq=11", "beforeSeq=01&throughSeq=11"]) {
			const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/history?${query}`, { headers: { cookie } });
			assert.equal(invalid.status, 400, query);
			assert.equal(JSON.parse(invalid.body).error.code, "invalid-request");
			assert.equal(upstream.seen.history, null, "非法游标不得触达上游");
		}
		const response = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/history?beforeSeq=1&throughSeq=11`, { headers: { cookie } });
		assert.equal(response.status, 200, response.body);
		const page = JSON.parse(response.body);
		assert.equal(page.sessionId, "session-one");
		assert.equal(page.cursor, 11);
		assert.equal(page.hasMore, true);
		assert.equal(page.count, 2);
		assert.equal(page.entries[0].role, "tool");
		assert.equal(page.entries[0].status, "running");
		assert.equal(page.entries[0].toolName, "shell");
		assert.equal(page.entries[0].callId, "call");
		assert.equal(page.entries[0].arguments, "{\"command\":\"pwd\"}");
		assert.equal(page.entries[0].argumentsTruncated, false);
		assert.equal(page.entries[1].text, "/workspace");
		assert.equal(page.entries[1].status, "completed");
		assert.ok(!response.body.includes(SECRET_UNKNOWN));
		assert.equal(upstream.seen.history.headers.cookie, UPSTREAM_COOKIE_PAIR);
		assert.deepEqual(upstream.seen.history.envelope.payload, { args: { request: {
			address: { kind: "session", sessionId: "session-one" },
			throughSeq: 11,
			beforeSeq: 1,
			maxMessages: 100,
		} } });
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 11. 当前事件代的审批 waterfall 与一次性回答 ----------

test("approval：$events ready/waterfall 白名单与 $events/result 固定受理回执", async () => {
	const fixture = await startReadyNativeFixture(true);
	try {
		const { gw, upstream, cookie } = fixture;
		upstream.control.approvalRequest = {
			toolName: "shell", callId: "call", reason: "Allow the native command", private: SECRET_UNKNOWN,
		};
		const sse = await readSseUntil(
			`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`, cookie,
			(text) => text.includes("event: approval"),
		);
		assert.ok(sse.text.includes('"clientId":"fixture-client"'));
		assert.ok(sse.text.includes('"eventId":"approval-event-1"'));
		assert.ok(sse.text.includes('"toolName":"shell"'));
		assert.ok(sse.text.includes('"reason":"Allow the native command"'));
		assert.ok(!sse.text.includes(SECRET_UNKNOWN));
		const answer = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/approvals`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ clientId: "fixture-client", eventId: "approval-event-1", decision: "allowed-once" }),
		});
		assert.equal(answer.status, 200, answer.body);
		assert.deepEqual(JSON.parse(answer.body), {
			ok: true, apiVersion: "v1", sessionId: "session-one", eventId: "approval-event-1",
			accepted: true, closureObserved: false,
		});
		assert.deepEqual(upstream.seen.eventResult.envelope.payload, { args: {
			clientId: "fixture-client", eventId: "approval-event-1",
			outcome: { kind: "result", value: "allowed-once" },
		} });
		upstream.seen.eventResult = null;
		const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/approvals`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ clientId: "fixture-client", eventId: "approval-event-1", decision: "always-allow" }),
		});
		assert.equal(invalid.status, 400);
		assert.equal(upstream.seen.eventResult, null);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 12. user-questions / plan review waterfall 与结构化答案 ----------

test("user questions：单选、多选、自定义与 plan review DTO 和一次性 $events/result", async () => {
	const fixture = await startReadyNativeFixture(true);
	try {
		const { gw, upstream, cookie } = fixture;
		upstream.control.questionRequest = {
			private: SECRET_UNKNOWN,
			questions: [
				{ id: "single", header: "Single", question: "Choose one target", options: [
					{ label: "Android", description: "Native app" }, { label: "Web" },
				] },
				{ id: "multi", question: "Choose components", multiSelect: true, options: [
					{ label: "Kotlin" }, { label: "Compose" }, { label: "FRPC" },
				] },
				{ id: "custom", question: "Add a custom note", options: [] },
				{ id: "plan", question: "Review the plan", detail: "# Plan\nBuild the native UI", options: [
					{ label: "Approve plan" }, { label: "Revise plan" },
				], intent: { kind: "plan-review", approve: "Approve plan", callId: "call" }, private: SECRET_UNKNOWN },
			],
		};
		const sse = await readSseUntil(
			`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`, cookie,
			(text) => text.includes("event: question"),
		);
		assert.ok(sse.text.includes('"eventId":"question-event-1"'));
		assert.ok(sse.text.includes('"multiSelect":true'));
		assert.ok(sse.text.includes('"description":"Native app"'));
		assert.ok(sse.text.includes('"planReview":{"approve":"Approve plan","callId":"call"}'));
		assert.ok(sse.text.includes('Build the native UI'));
		assert.ok(!sse.text.includes(SECRET_UNKNOWN));
		const answers = [
			{ id: "single", selected: ["Android"] },
			{ id: "multi", selected: ["Kotlin", "Compose"] },
			{ id: "custom", selected: [], custom: "Custom native answer" },
			{ id: "plan", selected: ["Approve plan"] },
		];
		const answer = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/questions`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ clientId: "fixture-client", eventId: "question-event-1", answers }),
		});
		assert.equal(answer.status, 200, answer.body);
		assert.deepEqual(JSON.parse(answer.body), {
			ok: true, apiVersion: "v1", sessionId: "session-one", eventId: "question-event-1",
			accepted: true, closureObserved: false,
		});
		assert.deepEqual(upstream.seen.eventResult.envelope.payload, { args: {
			clientId: "fixture-client", eventId: "question-event-1",
			outcome: { kind: "result", value: { answers } },
		} });
		upstream.seen.eventResult = null;
		const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/questions`, {
			method: "POST",
			headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ clientId: "fixture-client", eventId: "question-event-1", answers: [
				{ id: "single", selected: ["Android"] }, { id: "single", selected: ["Web"] },
			] }),
		});
		assert.equal(invalid.status, 400);
		assert.equal(upstream.seen.eventResult, null);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 13. 模型/权限目录、会话投影、切换与危险确认 ----------

test("session controls：模型/权限读取、selectModel、普通/危险权限与 SSE invalidation", async () => {
	const fixture = await startReadyNativeFixture(true);
	try {
		const { gw, upstream, cookie } = fixture;
		const read = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/controls`, { headers: { cookie } });
		assert.equal(read.status, 200, read.body);
		const controls = JSON.parse(read.body);
		assert.equal(controls.lastUsedModel.model, "fast");
		assert.equal(controls.currentPermission, "workspace-write");
		assert.equal(controls.defaultModel.model, "fast");
		assert.equal(controls.modelGroups[0].models[1].id, "pro");
		assert.equal(controls.modelGroups[0].models[1].reasoningEfforts[1].id, "high");
		assert.equal(controls.modelFailureCount, 1);
		assert.equal(controls.permissionOptions.length, 3);
		assert.ok(!read.body.includes(SECRET_UNKNOWN));
		assert.equal(upstream.seen.controlReads.length, 3);
		assert.deepEqual(upstream.seen.controlReads.find((item) => item.url === "/api/models/catalog").envelope.payload, { args: {} });
		assert.deepEqual(upstream.seen.controlReads.find((item) => item.url === "/api/permissionPresets/catalog").envelope.payload, { args: {} });
		assert.deepEqual(upstream.seen.controlReads.find((item) => item.url === "/api/session/projections").envelope.payload, { args: { request: { sessionId: "session-one" } } });
		const post = (path, body) => requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/${path}`, {
			method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/json" }, body: JSON.stringify(body),
		});
		const model = await post("model", { provider: "fixture", model: "pro", reasoningEffort: "high" });
		assert.equal(model.status, 200, model.body);
		assert.equal(JSON.parse(model.body).selected.model, "pro");
		assert.equal(JSON.parse(model.body).selected.reasoningEffort, "high");
		assert.equal(JSON.parse(model.body).accepted, true);
		const safe = await post("permission", { preset: "read-only" });
		assert.equal(safe.status, 200, safe.body);
		assert.equal(JSON.parse(safe.body).currentValue, "read-only");
		const beforeDangerReject = upstream.seen.controlWrites.length;
		const dangerReject = await post("permission", { preset: "danger-full-access" });
		assert.equal(dangerReject.status, 400);
		assert.equal(JSON.parse(dangerReject.body).error.code, "invalid-request");
		assert.equal(upstream.seen.controlWrites.length, beforeDangerReject, "未确认危险权限不得触达 Host");
		const danger = await post("permission", { preset: "danger-full-access", dangerConfirmed: true });
		assert.equal(danger.status, 200, danger.body);
		assert.equal(JSON.parse(danger.body).currentValue, "danger-full-access");
		const modelWrite = upstream.seen.controlWrites.find((item) => item.url === "/api/session/selectModel");
		assert.deepEqual(modelWrite.envelope.payload, { args: { request: {
			sessionId: "session-one", provider: "fixture", model: "pro", reasoningEffort: "high",
		} } });
		upstream.control.liveValues = [eventRecord("model/selection", 12, {
			provider: "fixture", model: "pro", reasoningEffort: "high",
		}, { surfaceOp: "append" })];
		const sse = await readSseUntil(
			`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/events`, cookie,
			(text) => text.includes("event: controls-invalidate"),
		);
		assert.ok(sse.text.includes('"type":"controls-invalidate"'));
		assert.ok(sse.text.includes('"seq":12'));
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

test("directory browser：只读 home/path 浏览、直接 args wire、白名单 crumbs/entries 与边界", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const path = `${gw.base}/__dsh_remote__/native/v1/directories?path=${encodeURIComponent("/workspace")}`;
		const unauthenticated = await requestTls(path);
		assert.equal(unauthenticated.status, 401);
		const response = await requestTls(path, { headers: { cookie } });
		assert.equal(response.status, 200, response.body);
		const listing = JSON.parse(response.body);
		assert.deepEqual(listing, {
			ok: true, apiVersion: "v1", path: "/workspace", home: "/home",
			crumbs: [{ name: "workspace", path: "/workspace", hidden: false }],
			entries: [
				{ name: "child", path: "/workspace/child", hidden: false },
				{ name: ".hidden", path: "/workspace/.hidden", hidden: true },
			],
			truncated: false,
		});
		assert.ok(!response.body.includes(SECRET_UNKNOWN));
		assert.deepEqual(upstream.seen.directory.envelope.payload, { args: { path: "/workspace" } });
		assert.equal(upstream.seen.directory.headers.cookie, UPSTREAM_COOKIE_PAIR);
		const home = await requestTls(`${gw.base}/__dsh_remote__/native/v1/directories`, { headers: { cookie } });
		assert.equal(home.status, 200, home.body);
		assert.equal(JSON.parse(home.body).path, "/home");
		assert.deepEqual(upstream.seen.directory.envelope.payload, { args: {} });
		const prior = upstream.seen.directory;
		const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/directories?path=`, { headers: { cookie } });
		assert.equal(invalid.status, 400);
		assert.equal(upstream.seen.directory, prior, "非法目录 path 不得触达 Host");
		const localDirectory = await makeTempHome("dshr-native-directory-fallback-");
		try {
			upstream.control.directoryMode = "unavailable";
			const fallback = await requestTls(`${gw.base}/__dsh_remote__/native/v1/directories?path=${encodeURIComponent(localDirectory)}`, { headers: { cookie } });
			assert.equal(fallback.status, 200, fallback.body);
			const localListing = JSON.parse(fallback.body);
			assert.equal(localListing.path, localDirectory);
			assert.deepEqual(localListing.entries, []);
			assert.equal(localListing.truncated, false);
			assert.ok(!fallback.body.includes(SECRET_UNKNOWN));
		} finally {
			await rm(localDirectory, { recursive: true, force: true });
		}
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

test("workspace files：授权目录、multipart 原始字节分片、版本/EOF 与固定边界", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const rootPath = `${gw.base}/__dsh_remote__/native/v1/sessions/session-one/files`;
		const unauthenticated = await requestTls(rootPath);
		assert.equal(unauthenticated.status, 401);
		const root = await requestTls(rootPath, { headers: { cookie } });
		assert.equal(root.status, 200, root.body);
		assert.deepEqual(JSON.parse(root.body), {
			ok: true, apiVersion: "v1", sessionId: "session-one", path: "/example/workspace", root: true,
			entries: [
				{ name: "native-workspace-download.bin", path: "/example/workspace/native-workspace-download.bin", type: "file", size: 11 },
				{ name: "child", path: "/example/workspace/child", type: "directory" },
				{ name: "socket", path: "/example/workspace/socket", type: "other" },
			],
			count: 3, truncated: false,
		});
		const goldenWorkspaceFiles = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "workspace-files.golden.json"), "utf8"));
		assert.deepEqual(JSON.parse(root.body), goldenWorkspaceFiles);
		assert.ok(!root.body.includes(SECRET_UNKNOWN));
		assert.deepEqual(upstream.seen.workspaceList.envelope.payload, {
			args: { workspaceFileScopeId: "session-one", location: { path: "/example/workspace" } },
		});
		assert.equal(upstream.seen.workspaceList.headers.cookie, UPSTREAM_COOKIE_PAIR);
		const explicitPath = `${rootPath}?path=${encodeURIComponent("/example/workspace/child")}`;
		const child = await requestTls(explicitPath, { headers: { cookie } });
		assert.equal(child.status, 200);
		assert.equal(JSON.parse(child.body).root, false);
		assert.equal(JSON.parse(child.body).path, "/example/workspace/child");

		const filePath = `${gw.base}/__dsh_remote__/native/v1/sessions/session-one/file?path=${encodeURIComponent("/example/workspace/native-workspace-download.bin")}`;
		const middle = await requestTls(`${filePath}&offset=2&length=4`, { headers: { cookie } });
		assert.equal(middle.status, 200, middle.body);
		assert.equal(middle.headers["content-type"], "application/octet-stream");
		assert.equal(middle.headers["x-native-file-offset"], "2");
		assert.equal(middle.headers["x-native-file-size"], "11");
		assert.equal(middle.headers["x-native-file-eof"], "false");
		assert.equal(middle.headers["x-native-file-version"], createHash("sha256").update("fixture-version-1").digest("hex"));
		assert.deepEqual(middle.raw, Buffer.from([2, 3, 10, 13]));
		assert.deepEqual(upstream.seen.workspaceFile.envelope.payload, { args: {
			workspaceFileScopeId: "session-one", location: { path: "/example/workspace/native-workspace-download.bin" },
			options: { range: { offset: 2, length: 4 } },
		} });
		const tail = await requestTls(`${filePath}&offset=7&length=10`, { headers: { cookie } });
		assert.equal(tail.status, 200, tail.body);
		assert.deepEqual(tail.raw, Buffer.from([128, 65, 66, 67]));
		assert.equal(tail.headers["x-native-file-eof"], "true");
		const all = await requestTls(filePath, { headers: { cookie } });
		assert.deepEqual(all.raw, upstream.control.workspaceFileBytes);

		const prior = upstream.seen.workspaceFile;
		for (const query of ["path=", "path=/x&length=262145", "path=/x&offset=-1", "path=/x&path=/y"]) {
			const invalid = await requestTls(`${gw.base}/__dsh_remote__/native/v1/sessions/session-one/file?${query}`, { headers: { cookie } });
			assert.equal(invalid.status, 400, query);
			assert.equal(upstream.seen.workspaceFile, prior, `非法文件请求不得触达 Host: ${query}`);
		}
		upstream.control.workspaceFileMode = "outside";
		const outside = await requestTls(filePath, { headers: { cookie } });
		assert.equal(outside.status, 403);
		assert.equal(JSON.parse(outside.body).error.code, "workspace-file-denied");
		assert.ok(!outside.body.includes(SECRET_UNKNOWN));
		upstream.control.workspaceFileMode = "too-large";
		const tooLarge = await requestTls(filePath, { headers: { cookie } });
		assert.equal(tooLarge.status, 413);
		assert.equal(JSON.parse(tooLarge.body).error.code, "workspace-file-too-large");
		upstream.control.workspaceFileMode = "invalid-placeholder";
		const malformed = await requestTls(filePath, { headers: { cookie } });
		assert.equal(malformed.status, 502);
		assert.equal(JSON.parse(malformed.body).error.code, "upstream-invalid-response");
		upstream.control.workspaceFileMode = "unknown-field";
		const unknownField = await requestTls(filePath, { headers: { cookie } });
		assert.equal(unknownField.status, 502);
		assert.equal(JSON.parse(unknownField.body).error.code, "upstream-invalid-response");
		assert.ok(!unknownField.body.includes(SECRET_UNKNOWN));
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

// ---------- 19. Host 设置目录、深页与 revision 写门禁 ----------

test("Host settings：只读目录、schema 白名单深页、secret 脱敏与独立写开关", async () => {
	const fixture = await startReadyNativeFixture();
	try {
		const { gw, upstream, cookie } = fixture;
		const base = `${gw.base}/__dsh_remote__/native/v1/settings`;
		assert.equal((await requestTls(base)).status, 401);
		const directoryResponse = await requestTls(base, { headers: { cookie } });
		assert.equal(directoryResponse.status, 200, directoryResponse.body);
		const directory = JSON.parse(directoryResponse.body);
		assert.equal(directory.hostWritable, true);
		assert.equal(directory.mutationsEnabled, false);
		assert.equal(directory.count, 2);
		assert.deepEqual(directory.namespaces, [
			{ ns: "native-settings", autoGenerate: true, revision: 7, userOverride: true, secretCount: 1 },
			{ ns: "custom-settings", autoGenerate: false, revision: 3, userOverride: false, secretCount: 0 },
		]);
		const goldenDirectory = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "host-settings-directory.golden.json"), "utf8"));
		assert.deepEqual(directory, goldenDirectory);
		const detailResponse = await requestTls(`${base}/native-settings`, { headers: { cookie } });
		assert.equal(detailResponse.status, 200, detailResponse.body);
		const detail = JSON.parse(detailResponse.body);
		assert.equal(detail.ns, "native-settings");
		assert.equal(detail.revision, 7);
		assert.equal(detail.mutationsEnabled, false);
		assert.equal(detail.fields.length, 6);
		assert.equal(detail.fields[0].kind, "boolean");
		assert.equal(detail.fields[0].value, true);
		assert.equal(detail.fields[0].overridden, false);
		const mode = detail.fields.find((field) => field.path.join(".") === "nested.mode");
		assert.equal(mode.kind, "enum");
		assert.equal(mode.value, "safe");
		assert.equal(mode.overridden, true);
		assert.deepEqual(mode.options, [{ value: "safe", label: "safe" }, { value: "fast", label: "fast" }]);
		const secret = detail.fields.find((field) => field.path.join(".") === "nested.token");
		assert.deepEqual(secret, { path: ["nested", "token"], label: "token", kind: "secret", secretSet: true, overridden: false });
		const tags = detail.fields.find((field) => field.path.join(".") === "nested.tags");
		assert.equal(tags.kind, "unsupported");
		assert.equal(Object.hasOwn(tags, "value"), false);
		assert.ok(!detailResponse.body.includes(SECRET_UNKNOWN));
		assert.ok(!detailResponse.body.includes("private-tag"));
		const goldenDetail = JSON.parse(await readFile(join(process.cwd(), "contracts", "v1", "golden", "host-settings.golden.json"), "utf8"));
		assert.deepEqual(detail, goldenDetail);
		const mutableNamespace = upstream.control.settingsDocument.namespaces[0];
		for (let index = 0; index < 20; index += 1) {
			const key = `bulk-${index}`;
			const ref = `bulk-ref-${index}`;
			mutableNamespace.schema.refs["100"].dict[key] = ref;
			mutableNamespace.schema.refs[ref] = { type: "string" };
			mutableNamespace.value[key] = "x".repeat(16 * 1024);
		}
		const boundedResponse = await requestTls(`${base}/native-settings`, { headers: { cookie } });
		assert.equal(boundedResponse.status, 200, boundedResponse.body);
		const bounded = JSON.parse(boundedResponse.body);
		assert.equal(bounded.truncated, true);
		assert.ok(bounded.fields.length < 26, "总文本预算必须截断超限后缀字段");
		assert.ok(Buffer.byteLength(boundedResponse.body, "utf8") < 1024 * 1024);
		assert.equal(bounded.fields.some((field) => field.path[0] === "bulk-19"), false);
		const custom = await requestTls(`${base}/custom-settings`, { headers: { cookie } });
		assert.equal(custom.status, 503);
		assert.equal(JSON.parse(custom.body).error.code, "capability-unavailable");
		const disabledWrite = await requestTls(`${base}/native-settings`, {
			method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/json" },
			body: JSON.stringify({ path: ["enabled"], value: false, expectedRevision: 7 }),
		});
		assert.equal(disabledWrite.status, 403);
		assert.equal(JSON.parse(disabledWrite.body).error.code, "writes-disabled");
		assert.equal(upstream.seen.settingsWrites.length, 0);
		assert.deepEqual(upstream.seen.settingsReads[0].envelope.payload, { args: {} });
		assert.equal(upstream.seen.settingsReads[0].headers.cookie, UPSTREAM_COOKIE_PAIR);
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});

test("Host settings writes：路径/schema/revision 校验、直接 mutate wire、冲突与拒绝固定映射", async () => {
	const fixture = await startReadyNativeFixture(true);
	try {
		const { gw, upstream, cookie } = fixture;
		const url = `${gw.base}/__dsh_remote__/native/v1/settings/native-settings`;
		const post = (body, target = url) => requestTls(target, {
			method: "POST", headers: { cookie, origin: gw.base, "content-type": "application/json" }, body: JSON.stringify(body),
		});
		for (const body of [
			{ path: ["nested", "token"], value: "new-secret", expectedRevision: 7 },
			{ path: ["unknown"], value: true, expectedRevision: 7 },
			{ path: ["enabled"], value: "not-boolean", expectedRevision: 7 },
		]) {
			const rejected = await post(body);
			assert.equal(rejected.status, 400, rejected.body);
			assert.equal(upstream.seen.settingsWrites.length, 0, "非法路径/类型不得触达 Host mutate");
		}
		const stale = await post({ path: ["enabled"], value: false, expectedRevision: 6 });
		assert.equal(stale.status, 409);
		assert.equal(JSON.parse(stale.body).error.code, "settings-conflict");
		assert.equal(upstream.seen.settingsWrites.length, 0);
		const saved = await post({ path: ["nested", "mode"], value: "fast", expectedRevision: 7 });
		assert.equal(saved.status, 200, saved.body);
		const savedDetail = JSON.parse(saved.body);
		assert.equal(savedDetail.revision, 8);
		assert.equal(savedDetail.mutationsEnabled, true);
		assert.equal(savedDetail.fields.find((field) => field.path.join(".") === "nested.mode").value, "fast");
		assert.equal(upstream.seen.settingsWrites.length, 1);
		assert.deepEqual(upstream.seen.settingsWrites[0].envelope.payload, { args: {
			ns: "native-settings", ops: [{ op: "set", path: ["nested", "mode"], value: "fast" }], expectedRevision: 7,
		} });
		assert.equal(upstream.seen.settingsWrites[0].headers.cookie, UPSTREAM_COOKIE_PAIR);
		upstream.control.settingsMutationMode = "conflict";
		const raced = await post({ path: ["enabled"], value: false, expectedRevision: 8 });
		assert.equal(raced.status, 409);
		assert.equal(JSON.parse(raced.body).error.code, "settings-conflict");
		assert.ok(!raced.body.includes(SECRET_UNKNOWN));
		upstream.control.settingsMutationMode = "rejected";
		const refused = await post({ path: ["enabled"], value: false, expectedRevision: 8 });
		assert.equal(refused.status, 422);
		assert.equal(JSON.parse(refused.body).error.code, "settings-rejected");
		assert.ok(!refused.body.includes(SECRET_UNKNOWN));
		upstream.control.settingsMutationMode = "noop";
		const noOp = await post({ path: ["enabled"], value: true, expectedRevision: 8 });
		assert.equal(noOp.status, 200, noOp.body);
		assert.equal(JSON.parse(noOp.body).revision, 8, "Host 可确认 no-op 成功而不增加 revision");
		const falseNoOp = await post({ path: ["enabled"], value: false, expectedRevision: 8 });
		assert.equal(falseNoOp.status, 502, "同 revision 但值不符合请求时必须判无效回执");
		assert.equal(JSON.parse(falseNoOp.body).error.code, "upstream-invalid-response");
		upstream.control.settingsMutationMode = "ok";
		const custom = await post(
			{ path: ["value"], value: true, expectedRevision: 3 },
			`${gw.base}/__dsh_remote__/native/v1/settings/custom-settings`,
		);
		assert.equal(custom.status, 503, "自定义插件页不得由通用 Native 表单写入");
		upstream.control.settingsDocument.writable = false;
		const readOnly = await post({ path: ["enabled"], value: false, expectedRevision: 8 });
		assert.equal(readOnly.status, 403);
		assert.equal(JSON.parse(readOnly.body).error.code, "writes-disabled");
		assertNoSensitiveLog(gw.logs);
	} finally {
		await stopReadyNativeFixture(fixture);
	}
});
