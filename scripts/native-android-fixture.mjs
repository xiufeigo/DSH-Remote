#!/usr/bin/env node
/**
 * Manual Android Native UI fixture: isolated fake DSH + real Gateway Native BFF.
 * Writes the adb launch configuration to a file so the temporary device Cookie never
 * appears in console logs. No real ~/.dsh-remote, upstream Host or port 18443 is used.
 */
import http from "node:http";
import { createHash, randomUUID } from "node:crypto";
import { watch } from "node:fs";
import { appendFile, mkdir, readFile, rm, writeFile } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { DEFAULT_CONFIG, mergeConfig } from "../packages/gateway/src/config.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { decodeFrames } from "../packages/gateway/src/wsframe.ts";
import { deviceCookieHeader, makeTempHome, requestTls, waitFor } from "./test-harness.mjs";

const outputIndex = process.argv.indexOf("--output");
if (outputIndex < 0 || !process.argv[outputIndex + 1]) {
	throw new Error("Usage: node scripts/native-android-fixture.mjs --output <private-json-path>");
}
const outputPath = resolve(process.argv[outputIndex + 1]);
const disableInteractions = process.argv.includes("--no-interactions");
const launchToken = `android-fixture-launch-${randomUUID()}`;
const upstreamCookie = `dsh-auth-android=fixture-${randomUUID()}`;
const upstreamSecret = `projection-${randomUUID()}`;
const submittedPrompts = new Map();
const stagedAttachments = new Map();
let dropNextPromptResponse = false;
let currentModel = { provider: "fixture", model: "fast" };
let currentPermission = "workspace-write";
let nativeEventConnections = 0;
let approvalSequence = 0;
const globalEventSockets = new Set();
const upgradedSockets = new Set();
const fixtureImageBytes = await readFile(resolve("android/app/src/main/res/mipmap-mdpi/ic_launcher.png"));
const fixtureWorkspaceFileBytes = Buffer.from([0, 1, 2, 3, 10, 13, 255, 128, 65, 66, 67]);
const fixtureImageRef = {
	attachmentId: "image-fixture-native",
	mediaType: "image/png",
	bytes: fixtureImageBytes.length,
	width: 48,
	height: 48,
	name: "native-image-saved-20261228-v1.png",
};
const stagedImageBytes = new Map();

function defaultFixtureHostSettings() {
	return {
		writable: true,
		hasDocument: true,
		namespaces: [
			{
				ns: "native-settings", autoGenerate: true, applies: "live", revision: 7,
				schema: { uid: 100, refs: {
					"1": { type: "boolean", meta: { description: "Enable the Native Android fixture" } },
					"2": { type: "string", meta: { title: "Display name", description: "Visible fixture name" } },
					"3": { type: "const", value: "safe" },
					"4": { type: "const", value: "fast" },
					"5": { type: "union", list: [3, 4] },
					"6": { type: "number" },
					"7": { type: "string", meta: { role: "secret" } },
					"8": { type: "array", inner: 2 },
					"9": { type: "object", dict: { mode: 5, retries: 6, token: 7, tags: 8 } },
					"100": { type: "object", dict: { enabled: 1, nested: 9, name: 2 } },
				} },
				value: { enabled: true, nested: { mode: "safe", retries: 2, token: upstreamSecret, tags: ["not-projected"] }, name: "Native fixture" },
				user: { nested: { mode: "safe" } },
				secrets: [{ path: ["nested", "token"], set: true }],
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

const fixtureHostSettings = defaultFixtureHostSettings();

function eventRecord(type, seq, data, extra = {}) {
	return { type: "event", event: { type, seq, time: 1_800_000_000_000 + seq, data, ...extra } };
}

function directUserRecord(seq, text, requestId = `rpc-${seq}`, content) {
	return eventRecord("user/message", seq, {
		id: `fixture-user-${seq}`,
		role: "user",
		source: { kind: "user", rpcId: requestId },
		content: content ?? [{ type: "text", text }],
	}, { surfaceOp: "append" });
}

function fixtureSnapshot(sessionId) {
	if (!["native-ui-kotlin", "native-ui-contracts", "native-ui-empty"].includes(sessionId)) return null;
	const records = [
		eventRecord("permission/preset", 0, { preset: "standard" }),
		eventRecord("sandbox/mode", 1, { mode: "workspace-write" }),
		eventRecord("approval/policy", 2, { policy: "on-request" }),
	];
	if (sessionId === "native-ui-kotlin") {
		records.push(
			directUserRecord(3, "Build the native Android timeline"),
			eventRecord("assistant/message", 4, {
				turn: 1, step: 1, interrupted: true,
				message: {
					id: "fixture-assistant-4", role: "assistant",
					source: { kind: "model", provider: "fixture", model: "fixture" },
					content: [
						{ type: "text", text: "The conversation is native and live." },
						{ type: "reasoning", text: "Native reasoning is folded by default." },
						{ type: "tool-call", id: "secret-call", name: upstreamSecret, arguments: upstreamSecret },
					],
				},
			}, { surfaceOp: "append" }),
			eventRecord("system/message", 5, {
				turn: 1, step: 1,
				message: {
					id: "fixture-system-5", role: "system",
					source: {
						kind: "system-prompt",
						sections: [{ name: "instructions", state: "active", order: 0, contentIndex: 0, noticeIndex: [1] }],
					},
					content: [
						{ type: "text", text: upstreamSecret },
						{ type: "text", text: "Snapshot loaded; durable live events enabled." },
					],
				},
			}, { surfaceOp: "append" }),
			eventRecord("tool/call", 6, {
				turn: 1, step: 1, callId: "fixture-call-6", name: "shell",
				arguments: "{\"command\":\"pwd\"}", private: upstreamSecret,
			}, { surfaceOp: "append" }),
			eventRecord("tool/result", 7, {
				turn: 1, step: 1,
				message: {
					id: "fixture-tool-7", role: "tool",
					source: { kind: "tool", callId: "fixture-call-6" }, toolCallId: "fixture-call-6",
					content: [{ type: "text", text: "/workspace/DSH-Remote" }], private: upstreamSecret,
				},
			}, { surfaceOp: "append" }),
		);
	} else if (sessionId === "native-ui-contracts") {
		records.push(
			directUserRecord(3, "Verify the versioned Native BFF contract"),
			eventRecord("assistant/message", 4, {
				turn: 1, step: 1,
				message: {
					id: "fixture-assistant-contracts", role: "assistant", source: { kind: "model" },
					content: [{ type: "text", text: [
						"# Native Markdown",
						"",
						"**Bold Kotlin** and *italic Compose* with `inline_code` and [Native API contract](https://example.com/native-api).",
						"",
						"| Component | Status |",
						"|---|---|",
						"| Parser | Ready |",
						"| Compose | Ready |",
						"",
						"```diff",
						"@@ -1 +1 @@",
						"-WebView text",
						"+Native rich text",
						"```",
						"",
						"- Kotlin blocks",
						"- Compose inline spans",
						"",
						"> Raw HTML stays visible and remote images are not fetched.",
						"",
						String.raw`Inline $\alpha \leq \beta$ and \(x_1^2+x_2^2\).`,
						"",
						"$$",
						String.raw`\frac{d}{dx} x^2 + \sqrt[3]{y_1} \geq \alpha`,
						"$$",
						"",
						"$$",
						String.raw`\sum_{i=1}^{n} i = \frac{n(n+1)}{2}`,
						"$$",
						"",
						String.raw`$$\begin{matrix}x&y\end{matrix}$$`,
					].join("\n") }, { type: "image", attachment: fixtureImageRef }],
				},
			}, { surfaceOp: "append" }),
		);
	}
	for (const [index, prompt] of (submittedPrompts.get(sessionId) ?? []).entries()) {
		records.push(directUserRecord(100 + index, prompt.text, prompt.requestId, prompt.content));
	}
	return {
		type: "snapshot",
		header: { version: 4, id: sessionId, createdAt: 1_800_000_000_000, isSeeded: false },
		cursor: records.length > 0 ? records.at(-1).event.seq : 2,
		hasMore: sessionId === "native-ui-kotlin",
		projections: { asOfSeq: 5, values: { title: upstreamSecret } },
		records,
	};
}

function serverFrame(payload) {
	const body = Buffer.isBuffer(payload) ? payload : Buffer.from(String(payload), "utf8");
	const offset = body.length < 126 ? 2 : body.length < 65536 ? 4 : 10;
	const head = Buffer.alloc(offset);
	head[0] = 0x81;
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

function sendServerJson(socket, value) {
	socket.write(serverFrame(Buffer.from(JSON.stringify(value), "utf8")));
}

const upstream = http.createServer(async (req, res) => {
	const chunks = [];
	for await (const chunk of req) chunks.push(chunk);
	const rawBody = Buffer.concat(chunks);
	const body = rawBody.toString("utf8");
	if (req.method === "GET" && (req.url ?? "").startsWith("/?token=")) {
		res.writeHead(303, {
			location: "/",
			"set-cookie": `${upstreamCookie}; Path=/; HttpOnly; SameSite=Strict`,
		});
		res.end();
		return;
	}
	if (req.method === "POST" && (req.url ?? "").startsWith("/api/session/uploadFileBinary?")) {
		const query = new URL(req.url, "http://fixture.invalid").searchParams;
		const name = query.get("name") ?? "attachment";
		const mediaType = query.get("mediaType");
		const receiptId = randomUUID();
		const ref = mediaType === null ? {
			attachmentId: `file-${receiptId}`, name, bytes: rawBody.length,
		} : {
			attachmentId: `image-${receiptId}`, name, bytes: rawBody.length, mediaType, width: 2, height: 2,
		};
		stagedAttachments.set(receiptId, { type: mediaType === null ? "file" : "image", attachment: ref });
		if (mediaType !== null) stagedImageBytes.set(ref.attachmentId, rawBody);
		await appendFile(`${outputPath}.attachments.jsonl`, `${JSON.stringify({
			action: "upload", sessionId: query.get("sessionId"), receiptId, name, mediaType,
			bytes: rawBody.length, sha256: createHash("sha256").update(rawBody).digest("hex"),
		})}\n`, "utf8");
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ ok: true, value: {
			receiptId, ...(mediaType === null ? { file: ref } : { image: ref }),
		} }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/session/attachment") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const attachment = envelope?.payload?.args?.request?.attachment ?? {};
		const bytes = attachment.attachmentId === fixtureImageRef.attachmentId
			? fixtureImageBytes : stagedImageBytes.get(attachment.attachmentId);
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: bytes === undefined
			? { ok: false, error: { code: "session/attachment-invalid", message: "Unknown fixture image", details: {} } }
			: { ok: true, value: { attachment, data: bytes.toString("base64") } } }));
		return;
	}
	if (req.method === "POST" && (req.url === "/api/settings/describe" || req.url === "/api/settings/mutate")) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		let result;
		if (req.url === "/api/settings/describe") {
			result = { ok: true, value: fixtureHostSettings };
		} else {
			const args = envelope?.payload?.args ?? {};
			const namespace = fixtureHostSettings.namespaces.find((candidate) => candidate.ns === args.ns);
			if (namespace === undefined || namespace.revision !== args.expectedRevision) {
				result = { ok: false, error: { code: "settings/conflict", message: "fixture settings conflict", details: {} } };
			} else if (args.ops?.some((operation) => operation.value === "HOST-REJECT")) {
				result = { ok: false, error: { code: "settings/rejected", message: "fixture rejected setting", details: {} } };
			} else {
				for (const operation of args.ops ?? []) {
					if (operation.op !== "set") continue;
					setFixtureSetting(namespace.value, operation.path, operation.value);
					namespace.user ??= {};
					setFixtureSetting(namespace.user, operation.path, operation.value);
				}
				namespace.revision += 1;
				result = { ok: true, value: namespace };
			}
		}
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/workspaceFiles/list") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const path = envelope?.payload?.args?.location?.path ?? "C:/sensorsdata/main/program/DSH-Remote";
		const root = !path.endsWith("/child");
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
			path: root ? "" : "child",
			entries: root ? [
				{ name: "native-workspace-download.bin", type: "file", size: fixtureWorkspaceFileBytes.length },
				{ name: "child", type: "directory" },
				{ name: "fixture-socket", type: "other" },
			] : [],
			truncated: false,
		} } }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/workspaceFiles/readBytes") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const args = envelope?.payload?.args ?? {};
		const offset = args.options?.range?.offset ?? 0;
		const length = args.options?.range?.length ?? fixtureWorkspaceFileBytes.length;
		const data = fixtureWorkspaceFileBytes.subarray(offset, offset + length);
		const metadata = { type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
			absolutePath: args.location?.path ?? "native-workspace-download.bin", version: "android-fixture-workspace-v1",
			bytes: fixtureWorkspaceFileBytes.length, offset, data: null, eof: offset + data.length >= fixtureWorkspaceFileBytes.length,
		} }, attachments: [{ path: ["data"], codec: "bytes", part: "bytes-0" }] };
		const form = new FormData();
		form.set("bytes-0", new Blob([new Uint8Array(data)]));
		form.set("metadata", JSON.stringify(metadata));
		const encoded = new Response(form);
		await appendFile(`${outputPath}.files.jsonl`, `${JSON.stringify({
			at: Date.now(), action: "read-workspace-file", offset, requestedLength: length, bytes: data.length,
			sha256: createHash("sha256").update(data).digest("hex"),
		})}\n`, "utf8");
		res.writeHead(200, { "content-type": encoded.headers.get("content-type") });
		res.end(Buffer.from(await encoded.arrayBuffer()));
		return;
	}
	if (req.method === "POST" && req.url === "/api/directoryPicker/list") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const path = envelope?.payload?.args?.path ?? "/home/fixture";
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: {
			path, home: "/home/fixture",
			crumbs: [{ name: "fixture", path: "/home/fixture", hidden: false }, ...(path === "/home/fixture" ? [] : [{ name: "child", path, hidden: false }])],
			entries: path === "/home/fixture" ? [
				{ name: "child", path: "/home/fixture/child", hidden: false },
				{ name: ".hidden", path: "/home/fixture/.hidden", hidden: true },
			] : [],
			truncated: false,
		} } }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/session/list") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({
			type: "server-response",
			rpcId: envelope.rpcId,
			result: {
				ok: true,
				value: {
					items: [
						{
							sessionId: "native-ui-kotlin",
							updatedAt: "2026-12-28T02:00:00.000Z",
							cwd: "C:/sensorsdata/main/program/DSH-Remote",
							agentAvailable: true,
							running: true,
							blank: false,
							formatStatus: "streaming",
							projections: { values: { title: "Kotlin native rewrite" }, secret: upstreamSecret },
						},
						{
							sessionId: "native-ui-contracts",
							updatedAt: "2026-12-28T01:30:00.000Z",
							cwd: "C:/sensorsdata/main/program/DSH-Remote/contracts",
							agentAvailable: true,
							running: false,
							blank: false,
							formatStatus: "idle",
							projections: { values: { title: "Native BFF contracts" } },
						},
						{
							sessionId: "native-ui-empty",
							updatedAt: 1_735_000_000_000,
							cwd: "/workspace/read-only-demo",
							agentAvailable: false,
							running: false,
							blank: true,
							formatStatus: "idle",
						},
					],
				},
			},
		}));
		return;
	}
	if (req.method === "POST" && ["/api/session/projections", "/api/models/catalog", "/api/permissionPresets/catalog"].includes(req.url)) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const value = req.url === "/api/models/catalog" ? {
			default: { provider: "fixture", model: "fast" },
			groups: [{ id: "fixture", name: "Fixture AI", models: [
				{ id: "fast", name: "Fast model" },
				{ id: "pro", name: "Pro model", description: "Reasoning model", reasoning: {
					efforts: [{ id: "low", name: "Low" }, { id: "high", name: "High" }], defaultEffort: "low",
				} },
			] }],
			failures: [],
		} : req.url === "/api/permissionPresets/catalog" ? {
			defaultPreset: "workspace-write",
			options: [
				{ value: "read-only", name: "Read only", description: "Read without writes" },
				{ value: "workspace-write", name: "Workspace write" },
				{ value: "danger-full-access", name: "Full access", description: "Unrestricted access" },
			],
		} : { kind: "sequenced", asOfSeq: 7, values: {
			modelSelection: { lastUsed: { provider: "fixture", model: "fast" }, pending: currentModel },
			permissions: { currentValue: currentPermission },
		} };
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value } }));
		return;
	}
	if (req.method === "POST" && ["/api/session/selectModel", "/api/permissionPresets/set"].includes(req.url)) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const request = envelope?.payload?.args?.request ?? {};
		let value;
		let invalidation;
		if (req.url === "/api/session/selectModel") {
			currentModel = { provider: request.provider, model: request.model,
				...(typeof request.reasoningEffort === "string" ? { reasoningEffort: request.reasoningEffort } : {}) };
			value = { selected: currentModel };
			invalidation = eventRecord("model/selection", 202, currentModel, { surfaceOp: "append" });
		} else {
			currentPermission = request.preset;
			value = { currentValue: currentPermission };
			invalidation = eventRecord("permission/preset", 203, { preset: currentPermission }, { surfaceOp: "append" });
		}
		await appendFile(`${outputPath}.controls.jsonl`, `${JSON.stringify({ url: req.url, request })}\n`, "utf8");
		for (const socket of upgradedSockets) {
			if (!socket.destroyed) sendServerJson(socket, { type: "item", streamId: "native-events", value: invalidation });
		}
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value } }));
		return;
	}
	if (req.method === "POST" && req.url === "/api/$events/result") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const eventId = envelope?.payload?.args?.eventId;
		await appendFile(`${outputPath}.interactions.jsonl`, `${JSON.stringify({
			eventId,
			outcome: envelope?.payload?.args?.outcome,
		})}\n`, "utf8");
		for (const socket of globalEventSockets) {
			if (!socket.destroyed && typeof eventId === "string") {
				sendServerJson(socket, {
					type: "item", streamId: "native-global-events",
					value: { type: "cancel", eventId },
				});
			}
		}
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({
			type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value: { accepted: true } },
		}));
		return;
	}
	if (req.method === "POST" && req.url === "/api/session/events") {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({
			type: "server-response",
			rpcId: envelope.rpcId,
			result: { ok: true, value: {
				cursor: envelope?.payload?.args?.request?.throughSeq ?? 5,
				hasMore: false,
				records: [directUserRecord(0, "Older_History_Native_Page_20261228")],
			} },
		}));
		return;
	}
	if (req.method === "POST" && ["/api/session/create", "/api/session/prompt", "/api/session/cancel"].includes(req.url)) {
		let envelope;
		try { envelope = JSON.parse(body); } catch { envelope = { rpcId: randomUUID() }; }
		const request = envelope?.payload?.args?.request ?? {};
		if (req.url === "/api/session/create") {
			await appendFile(`${outputPath}.create.jsonl`, `${JSON.stringify({ cwd: request.cwd })}\n`, "utf8");
		}
		if (req.url === "/api/session/prompt") {
			const text = request.content?.find((part) => part?.type === "text")?.text ?? "";
			const content = [];
			for (const part of request.content ?? []) {
				if (part?.type === "text" && typeof part.text === "string") content.push({ type: "text", text: part.text });
				if (part?.type === "file" && typeof part.receiptId === "string") {
					const staged = stagedAttachments.get(part.receiptId);
					if (staged !== undefined) content.push(staged);
				}
			}
			if (typeof request.sessionId === "string" && typeof request.requestId === "string") {
				const prompts = submittedPrompts.get(request.sessionId) ?? [];
				const submitted = { text, requestId: request.requestId, content };
				prompts.push(submitted);
				submittedPrompts.set(request.sessionId, prompts);
				await appendFile(`${outputPath}.prompts.jsonl`, `${JSON.stringify({ action: "prompt", ...submitted })}\n`, "utf8");
			}
		}
		const value = req.url === "/api/session/create" ? { sessionId: "native-ui-kotlin" } : { accepted: true };
		const respond = () => {
			if (res.destroyed || res.writableEnded) return;
			res.writeHead(200, { "content-type": "application/json" });
			res.end(JSON.stringify({ type: "server-response", rpcId: envelope.rpcId, result: { ok: true, value } }));
		};
		if (req.url === "/api/session/prompt" && dropNextPromptResponse) {
			dropNextPromptResponse = false;
			setTimeout(respond, 4_000);
		} else {
			respond();
		}
		return;
	}
	if (req.method === "GET" && req.url === "/") {
		res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
		res.end(`<!doctype html><html><body><main data-slot="main">__dsh_boot__ Native Android isolated fixture<pre id="native-selection"></pre></main><script>(function(){var selection={};try{selection=JSON.parse(localStorage.getItem('dsh.sessions.current')||'{}')}catch(_error){}document.getElementById('native-selection').textContent='Web selection: '+(selection.sessionId||'none');})();</script></body></html>`);
		return;
	}
	res.writeHead(404, { "content-type": "application/json" });
	res.end(JSON.stringify({ ok: false }));
});
upstream.on("upgrade", (req, socket, head) => {
	upgradedSockets.add(socket);
	socket.on("close", () => {
		upgradedSockets.delete(socket);
		globalEventSockets.delete(socket);
	});
	socket.on("error", () => {});
	if (req.url !== "/api/remote.mux") {
		socket.destroy();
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
				if (open?.endpoint === "$events") {
					globalEventSockets.add(socket);
					approvalSequence += 1;
					const generation = approvalSequence;
					appendFile(`${outputPath}.events.jsonl`, `${JSON.stringify({ at: Date.now(), action: "events-ready", generation })}\n`, "utf8").catch(() => {});
					const clientId = `fixture-client-${generation}`;
					const eventId = `approval-fixture-${generation}`;
					const questionEventId = `question-fixture-${generation}`;
					sendServerJson(socket, { type: "item", streamId: open.streamId, value: { type: "ready", clientId } });
					if (disableInteractions) continue;
					const interactionDelayMs = generation <= 2 ? 1_800 : 20_000;
					setTimeout(() => {
						if (socket.destroyed) return;
						appendFile(`${outputPath}.events.jsonl`, `${JSON.stringify({ at: Date.now(), action: "interactions-sent", generation })}\n`, "utf8").catch(() => {});
						sendServerJson(socket, {
							type: "item", streamId: open.streamId,
							value: {
								type: "waterfall", event: "approval/request", eventId,
								agentId: "native-ui-kotlin",
								request: {
									toolName: "shell", callId: "fixture-call-6",
									reason: "Allow the isolated native approval test", private: upstreamSecret,
								},
							},
						});
						sendServerJson(socket, {
							type: "item", streamId: open.streamId,
							value: {
								type: "waterfall", event: "user-questions/request", eventId: questionEventId,
								agentId: "native-ui-kotlin",
								request: {
									private: upstreamSecret,
									questions: [
										{ id: "single", header: "Single choice", question: "Choose one target", options: [
											{ label: "Android", description: "Native app" }, { label: "Web" },
										] },
										{ id: "multi", header: "Multiple choice", question: "Choose components", multiSelect: true, options: [
											{ label: "Kotlin" }, { label: "Compose" }, { label: "FRPC" },
										] },
										{ id: "custom", header: "Custom answer", question: "Add a custom note", options: [] },
										{ id: "plan", header: "Plan review", question: "Review the implementation plan", detail: "# Plan\nBuild the Kotlin question panel", options: [
											{ label: "Approve plan" }, { label: "Revise plan" },
										], intent: { kind: "plan-review", approve: "Approve plan", callId: "fixture-call-6" }, private: upstreamSecret },
									],
								},
							},
						});
					}, interactionDelayMs);
					continue;
				}
				const sessionId = open?.payload?.args?.request?.address?.sessionId;
				const snapshot = fixtureSnapshot(sessionId);
				if (snapshot === null) {
					sendServerJson(socket, {
						type: "item", streamId: open.streamId,
						value: { type: "error", code: "session/not-found", message: "Unknown fixture session" },
					});
				} else {
					sendServerJson(socket, { type: "item", streamId: open.streamId, value: snapshot });
					if (sessionId === "native-ui-kotlin") {
						nativeEventConnections += open.streamId === "native-events" ? 1 : 0;
						setTimeout(() => {
							if (socket.destroyed) return;
							sendServerJson(socket, {
								type: "item", streamId: open.streamId,
								value: directUserRecord(200, "Live_SSE_Native_Update_20261228"),
							});
							sendServerJson(socket, {
								type: "item", streamId: open.streamId,
								value: eventRecord("turn/start", 201, { turn: 2 }, { surfaceOp: "append" }),
							});
						}, 1_200);
						if (open.streamId === "native-events" && nativeEventConnections === 1) {
							setTimeout(() => {
								if (!socket.destroyed) socket.end();
							}, 3_000);
						}
					}
				}
			} catch {
				socket.destroy();
				return;
			}
		}
	};
	socket.on("data", handleData);
	if (head.length > 0) handleData(head);
});
await new Promise((resolveListen) => upstream.listen(0, "127.0.0.1", resolveListen));
const upstreamPort = upstream.address().port;
const home = await makeTempHome("dshr-native-android-fixture-");
const store = await Store.open(home);
const config = mergeConfig(DEFAULT_CONFIG, {
	listenPort: 0,
	upstreamPort,
	autoFixUpstreamPort: false,
	nativeApi: { enabled: true, writesEnabled: true, upstreamTimeoutMs: 2_000 },
});
const gateway = new GatewayServer({
	store,
	config,
	env: {},
	log: (line) => console.log(String(line).replaceAll(launchToken, "[launch-token]").replaceAll(upstreamCookie, "[upstream-cookie]")),
});
await gateway.start();
const baseUrl = `https://127.0.0.1:${gateway.actualPort}/`;
const adminToken = (await store.ensureSecrets()).adminToken;

async function adminPost(path, payload = {}) {
	const response = await requestTls(`${baseUrl}${path}`, {
		method: "POST",
		headers: {
			"x-dshr-admin-token": adminToken,
			origin: baseUrl,
			"content-type": "application/json",
		},
		body: JSON.stringify(payload),
	});
	if (response.status !== 200) throw new Error(`${path} failed with HTTP ${response.status}`);
	return response;
}

const mint = await adminPost("__dsh_remote__/admin/pair-code");
const code = JSON.parse(mint.body).code;
const pair = await requestTls(`${baseUrl}__dsh_remote__/pair`, {
	method: "POST",
	headers: { origin: baseUrl, "content-type": "application/json" },
	body: JSON.stringify({ code, name: "android-native-readonly-fixture" }),
});
if (pair.status !== 200) throw new Error(`pair failed with HTTP ${pair.status}`);
const cookie = deviceCookieHeader(pair.setCookie);
if (!cookie) throw new Error("Fixture did not issue a device Cookie");
await adminPost("__dsh_remote__/admin/launch-token", { token: launchToken });
await waitFor("fixture UpstreamSession ready", async () => {
	const response = await requestTls(`${baseUrl}__dsh_remote__/native/v1/hello`, { headers: { cookie } });
	return response.status === 200 && JSON.parse(response.body).upstream?.status === "ready";
}, 5_000);
const certificateSha256 = gateway.certificate?.fingerprintSha256;
if (!certificateSha256) throw new Error("Fixture certificate fingerprint is unavailable");
await mkdir(dirname(outputPath), { recursive: true });
const controlPath = resolve(`${outputPath}.control`);
await writeFile(controlPath, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.interactions.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.events.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.controls.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.attachments.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.files.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.prompts.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(`${outputPath}.create.jsonl`, "", { encoding: "utf8", mode: 0o600 });
await writeFile(outputPath, JSON.stringify({
	baseUrl,
	cookie,
	certificateSha256,
	controlPath,
	component: "top.d1studio.dshremote.debug/top.d1studio.dshremote.nativeui.NativeSessionsActivity",
}, null, 2), { encoding: "utf8", mode: 0o600 });
console.log(`NATIVE_ANDROID_FIXTURE_READY port=${gateway.actualPort} output=${outputPath}`);
console.log("Press Ctrl+C to stop this isolated fixture. The Cookie is only in the output JSON.");

let dropEventsInFlight = false;
watch(controlPath, { persistent: true }, () => {
	if (dropEventsInFlight || closing) return;
	readFile(controlPath, "utf8").then(async (command) => {
		const action = command.trim();
		if (action === "drop-prompt-response-once" && !dropEventsInFlight && !closing) {
			dropEventsInFlight = true;
			dropNextPromptResponse = true;
			await writeFile(controlPath, "", "utf8");
			await appendFile(`${outputPath}.events.jsonl`, `${JSON.stringify({ at: Date.now(), action })}\n`, "utf8");
			dropEventsInFlight = false;
			return;
		}
		if (action === "revoke-device-and-drop-events" && !dropEventsInFlight && !closing) {
			dropEventsInFlight = true;
			const activeDevices = (await store.listDevices()).filter((device) => !device.revokedAt);
			if (activeDevices.length !== 1) throw new Error("Fixture expected exactly one active device");
			if (!await store.revokeDevice(activeDevices[0].id)) throw new Error("Fixture device revocation failed");
			await writeFile(controlPath, "", "utf8");
			await appendFile(`${outputPath}.events.jsonl`, `${JSON.stringify({ at: Date.now(), action, revoked: 1 })}\n`, "utf8");
			for (const socket of upgradedSockets) {
				if (!socket.destroyed) socket.end();
			}
			dropEventsInFlight = false;
			return;
		}
		if (action !== "drop-events" || dropEventsInFlight || closing) return;
		dropEventsInFlight = true;
		await writeFile(controlPath, "", "utf8");
		await appendFile(`${outputPath}.events.jsonl`, `${JSON.stringify({ at: Date.now(), action: "drop-events" })}\n`, "utf8");
		for (const socket of upgradedSockets) {
			if (!socket.destroyed) socket.end();
		}
		dropEventsInFlight = false;
	}).catch(() => { dropEventsInFlight = false; });
});

let closing = false;
async function close() {
	if (closing) return;
	closing = true;
	await gateway.stop();
	for (const socket of upgradedSockets) socket.destroy();
	await new Promise((resolveClose) => upstream.close(resolveClose));
	await rm(home, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
}
process.on("SIGINT", () => { close().finally(() => process.exit(0)); });
process.on("SIGTERM", () => { close().finally(() => process.exit(0)); });
