#!/usr/bin/env node
/**
 * Phase 0：经本仓库 Gateway 的隔离协议集成探针。
 *
 * 组装：
 *   完整隔离 @deepseek-ai/dsh CLI Host（随机端口 + 临时 DSH_HOME）
 *   + 本仓库 packages/gateway/src/server.ts 的 GatewayServer（随机端口 + 临时 DSH_REMOTE_HOME）
 *   + Gateway 设备 pairing Cookie、自签 TLS 测试客户端、同源 Origin
 *   + Gateway 当前 root launch-token UpstreamSession（GET /?token=... 换取上游会话 Cookie）
 *
 * 默认只读：验证 gateway pairing、同源 Origin 门、session/list、Native BFF hello/sessions/snapshot、$events ready、
 * remote.mux 帧捕获、经网关 mux 关闭后的 Cookie 生命周期、以及与 direct /connect API-peer Cookie 的对照。
 * 显式 --allow-writes 才验证 session/create、session/follow、session/prompt、session/cancel、
 * 审批答复 admission；所有写探针都在隔离临时 home/工作区执行，模型凭据继续剥离。
 */

import { spawn, spawnSync } from "node:child_process";
import https from "node:https";
import { createHash, randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { mkdir, mkdtemp, rm, writeFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { homedir, tmpdir } from "node:os";
import { basename, dirname, isAbsolute, join, relative, resolve, sep } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import {
	createSanitizer,
	describeFrameShape,
	describeShape,
	sanitizeMuxFrame,
	sanitizeRpcResponse,
	shortHash,
	summarizeText,
} from "./native-p0-lib.mjs";
import { deviceCookieHeader, requestTls } from "./test-harness.mjs";
import { DEFAULT_CONFIG } from "../packages/gateway/src/config.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";

const PROBE_VERSION = "0.1.0";
const REPORT_SCHEMA = "native-p0-gateway-report/v1";
const FACTS_SCHEMA = "native-p0-facts/v0";
const FORBIDDEN_PORT = 18443;
const DEFAULT_APPROVAL_OUTCOME = "rejected";
const APPROVAL_OUTCOMES = new Set(["rejected", "cancelled", "allowed-once"]);
const NATIVE_API_PREFIX = "/__dsh_remote__/native/v1";
const NATIVE_TITLE_MAX_LENGTH = 256;
const NATIVE_SESSION_KEYS = new Set(["id", "title", "updatedAt", "cwd", "agentAvailable", "running", "blank", "formatStatus"]);
const NATIVE_SNAPSHOT_KEYS = new Set(["ok", "apiVersion", "sessionId", "cursor", "hasMore", "entries", "count", "diagnostics"]);
const NATIVE_TIMELINE_ENTRY_KEYS = new Set([
	"id", "seq", "role", "timestamp", "status", "text", "textTruncated",
	"reasoning", "reasoningTruncated", "toolName", "callId", "arguments", "argumentsTruncated", "resultIsError",
	"requestId", "attachments",
]);
const NATIVE_SNAPSHOT_DIAGNOSTIC_KEYS = new Set(["ignoredRecords", "omittedEntries", "truncatedTextEntries"]);
const NATIVE_SNAPSHOT_MAX_ENTRIES = 100;
const NATIVE_SNAPSHOT_MAX_TEXT_LENGTH = 16 * 1024;
const NATIVE_SNAPSHOT_MAX_TOTAL_TEXT_LENGTH = 128 * 1024;
const PROMPT_TEXT = "Reply with exactly the single word: ok";
const WORKSPACE_FILE_NAME = "native-workspace-download.bin";
const WORKSPACE_FILE_BYTES = Buffer.from([0, 1, 2, 3, 10, 13, 255, 128, 65, 66, 67]);

const RELEVANT_PACKAGES = [
	"@deepseek-ai/dsh",
	"@deepseek-ai/dsh-api-gateway",
	"@deepseek-ai/dsh-api-remotes",
	"@deepseek-ai/dsh-api-session-controller",
	"@deepseek-ai/dsh-host-webserver",
	"@deepseek-ai/dsh-client-connection",
	"@deepseek-ai/dsh-host-authentication-token",
];

const USAGE = `用法:
  node scripts/native-p0-gateway.mjs --host <完整 dsh 依赖目录> --out <输出目录> [选项]
  node scripts/native-p0-gateway.mjs <完整 dsh 依赖目录> <输出目录> [选项]

选项:
  --host <dir>              含 @deepseek-ai/dsh/lib/bin.js 的完整隔离宿主依赖目录（必需）
  --out <dir>               输出目录（report.json / frames.jsonl / facts.json）
  --allow-writes            显式允许经 Gateway 的 session/create、prompt、cancel、审批答复
  --session-id <id>         指定隔离宿主内已有会话（只读 follow 可用）
  --approval-outcome <v>    审批答复值，默认 rejected；可选 rejected | cancelled | allowed-once
  --capture-ms <ms>         额外帧捕获窗口（默认 2000）
  --ready-timeout-ms <ms>   等待 ready/snapshot/error 超时（默认 5000）
  --request-timeout-ms <ms> 单次 HTTP RPC 超时（默认 10000）
  --prompt-wait-ms <ms>     prompt 后等待 turn/end 窗口（默认 6000）
  --boot-timeout-ms <ms>    dsh CLI 启动超时（默认 120000）
  --temp-root <dir>         临时根目录（默认 os.tmpdir()；本次再建 native-p0-gateway-run-*）
  --keep-temp               保留临时目录（默认安全清理）
  --help

隔离约束：--host/--out/--temp-root 不允许指向真实 ~/.dsh、~/.dsh-remote、~/.config 等用户配置；
Host 子进程环境剥离 DSH_*/DSHR_* 与常见凭据变量；Gateway 以显式临时 home 与空 env 启动，不读真实 ~/.dsh-remote。`;

function parsePositiveInt(value, name) {
	const num = Number(value);
	if (!Number.isInteger(num) || num <= 0) throw new Error(`${name} 需要正整数：${JSON.stringify(value)}`);
	return num;
}

function parseArgs(argv) {
	const opts = {
		hostDir: null,
		outDir: null,
		allowWrites: false,
		sessionId: null,
		approvalOutcome: DEFAULT_APPROVAL_OUTCOME,
		captureMs: 2000,
		readyTimeoutMs: 5000,
		requestTimeoutMs: 10_000,
		promptWaitMs: 6000,
		bootTimeoutMs: 120_000,
		tempRoot: null,
		keepTemp: false,
	};
	const positional = [];
	for (let index = 0; index < argv.length; index++) {
		const arg = argv[index];
		if (!arg.startsWith("--")) {
			positional.push(arg);
			continue;
		}
		const takeValue = (name) => {
			if (index + 1 >= argv.length) throw new Error(`${name} 缺少值`);
			return argv[++index];
		};
		switch (arg) {
			case "--host":
			case "--host-dir":
				opts.hostDir = takeValue(arg);
				break;
			case "--out":
			case "--out-dir":
				opts.outDir = takeValue(arg);
				break;
			case "--allow-writes":
				opts.allowWrites = true;
				break;
			case "--session-id":
				opts.sessionId = takeValue(arg);
				break;
			case "--approval-outcome":
				opts.approvalOutcome = takeValue(arg);
				if (!APPROVAL_OUTCOMES.has(opts.approvalOutcome)) {
					throw new Error(`--approval-outcome 不支持 ${JSON.stringify(opts.approvalOutcome)}；可选 rejected | cancelled | allowed-once`);
				}
				break;
			case "--capture-ms":
				opts.captureMs = parsePositiveInt(takeValue(arg), arg);
				break;
			case "--ready-timeout-ms":
				opts.readyTimeoutMs = parsePositiveInt(takeValue(arg), arg);
				break;
			case "--request-timeout-ms":
				opts.requestTimeoutMs = parsePositiveInt(takeValue(arg), arg);
				break;
			case "--prompt-wait-ms":
				opts.promptWaitMs = parsePositiveInt(takeValue(arg), arg);
				break;
			case "--boot-timeout-ms":
				opts.bootTimeoutMs = parsePositiveInt(takeValue(arg), arg);
				break;
			case "--temp-root":
				opts.tempRoot = takeValue(arg);
				break;
			case "--keep-temp":
				opts.keepTemp = true;
				break;
			case "--help":
			case "-h":
				console.log(USAGE);
				process.exit(0);
				break;
			default:
				throw new Error(`未知参数：${arg}`);
		}
	}
	if (!opts.hostDir && positional.length > 0) opts.hostDir = positional.shift();
	if (!opts.outDir && positional.length > 0) opts.outDir = positional.shift();
	if (positional.length > 0) throw new Error(`多余的位置参数：${positional.join(" ")}`);
	if (!opts.hostDir) throw new Error("缺少 --host <完整 dsh 依赖目录>");
	if (!opts.outDir) throw new Error("缺少 --out <输出目录>");
	return opts;
}

function isInsideOrEqual(childPath, parentPath) {
	const rel = relative(resolve(parentPath), resolve(childPath));
	return rel === "" || (!rel.startsWith("..") && !isAbsolute(rel));
}

function blockedUserConfigDirs() {
	const home = resolve(homedir());
	return [
		home,
		join(home, ".dsh"),
		join(home, ".dsh-remote"),
		join(home, ".config"),
		join(home, ".claude"),
		join(home, ".codex"),
		join(home, ".cursor"),
		join(home, ".gemini"),
		join(home, ".ssh"),
		join(home, ".agents"),
	];
}

function assertSafePath(label, candidate) {
	const resolved = resolve(candidate);
	const home = resolve(homedir());
	const blocked = blockedUserConfigDirs();
	if (resolved === home) throw new Error(`${label} 不能是用户主目录：${resolved}`);
	for (const dir of blocked) {
		if (dir === home) continue;
		if (isInsideOrEqual(resolved, dir)) throw new Error(`${label} 不能使用真实用户配置目录：${dir}`);
	}
	return resolved;
}

function buildIsolatedEnv(sourceEnv, dshHome, dshRemoteHome) {
	const env = {};
	for (const [key, value] of Object.entries(sourceEnv)) {
		if (value === undefined) continue;
		if (key.startsWith("DSH_") || key.startsWith("DSHR_")) continue;
		if (/(?:API_KEY|ACCESS_KEY|SECRET|TOKEN|PASSWORD|PASSWD|CREDENTIAL|PRIVATE_KEY)(?:$|_)/i.test(key)) continue;
		env[key] = value;
	}
	env.DSH_HOME = dshHome;
	env.DSH_REMOTE_HOME = dshRemoteHome;
	return env;
}

function delay(ms) {
	return new Promise((resolvePromise) => setTimeout(resolvePromise, ms));
}

function packageVersion(hostDir, requireFromHost, name) {
	const direct = join(hostDir, "node_modules", name, "package.json");
	try {
		if (existsSync(direct)) return JSON.parse(readFileSync(direct, "utf8")).version ?? null;
	} catch {
		return null;
	}
	try {
		const pkgPath = requireFromHost.resolve(`${name}/package.json`);
		return JSON.parse(readFileSync(pkgPath, "utf8")).version ?? null;
	} catch {
		return null;
	}
}

function resolveDshBin(hostDir, requireFromHost) {
	const direct = join(hostDir, "node_modules", "@deepseek-ai", "dsh", "lib", "bin.js");
	if (existsSync(direct)) return direct;
	try {
		const pkgPath = requireFromHost.resolve("@deepseek-ai/dsh/package.json");
		const pkg = JSON.parse(readFileSync(pkgPath, "utf8"));
		const bin = typeof pkg.bin === "string" ? pkg.bin : pkg.bin?.dsh;
		if (typeof bin !== "string") return null;
		const candidate = resolve(dirname(pkgPath), bin);
		return existsSync(candidate) ? candidate : null;
	} catch {
		return null;
	}
}

function resolveWebSocket(requireFromHost) {
	for (const name of ["ws", "@deepseek-ai/dsh-api-gateway/node_modules/ws"]) {
		try {
			const mod = requireFromHost(name);
			return mod.default?.WebSocket ?? mod.WebSocket ?? mod;
		} catch {
			// 尝试下一个解析路径。
		}
	}
	return null;
}

function sanitizeErrorText(sanitizer, error, limit = 300) {
	return sanitizer.redactString(String(error?.message ?? error ?? "")).slice(0, limit);
}

async function bootDshHost({ hostDir, binPath, env, tempRoot, sanitizer, timeoutMs }) {
	const child = spawn(
		process.execPath,
		[binPath, "--profile", "web", "--no-open", "--host", "127.0.0.1", "--port", "0"],
		{ cwd: tempRoot, env, stdio: ["ignore", "pipe", "pipe"], windowsHide: true },
	);
	let output = "";
	const stop = async () => {
		if (child.exitCode !== null || child.signalCode !== null) return;
		try {
			child.kill();
		} catch {
			// 忽略已退出。
		}
		await Promise.race([
			new Promise((resolvePromise) => child.once("exit", resolvePromise)),
			delay(2500),
		]);
		if (child.exitCode === null && child.signalCode === null) {
			try {
				if (process.platform === "win32") {
					spawnSync("taskkill", ["/pid", String(child.pid), "/T", "/F"], { stdio: "ignore" });
				} else {
					child.kill("SIGKILL");
				}
			} catch {
				// 忽略。
			}
		}
	};
	let result;
	try {
		result = await new Promise((resolvePromise, rejectPromise) => {
			let settled = false;
			const timer = setTimeout(() => {
				if (settled) return;
				settled = true;
				rejectPromise(new Error(`dsh CLI host 启动超时（${String(timeoutMs)}ms）`));
			}, timeoutMs);
			const inspect = () => {
				const clean = output.replace(/\x1b\[[0-9;]*m/g, "");
				const match = clean.match(/https?:\/\/127\.0\.0\.1:(\d+)\/?\?[^\s"']*?\btoken=([A-Za-z0-9_-]+)/);
				if (!match) return;
				const port = Number(match[1]);
				const launchToken = match[2];
				if (!Number.isInteger(port) || port <= 0 || port > 65535 || !launchToken) return;
				if (settled) return;
				settled = true;
				clearTimeout(timer);
				resolvePromise({ port, launchToken });
			};
			const onData = (chunk) => {
				output += chunk.toString("utf8");
				if (output.length > 120_000) output = output.slice(-100_000);
				inspect();
			};
			child.stdout.on("data", onData);
			child.stderr.on("data", onData);
			child.once("error", (error) => {
				if (settled) return;
				settled = true;
				clearTimeout(timer);
				rejectPromise(new Error(`启动 dsh CLI 失败：${sanitizeErrorText(sanitizer, error)}`));
			});
			child.once("exit", (code, signal) => {
				if (settled) return;
				settled = true;
				clearTimeout(timer);
				const tail = sanitizeErrorText(sanitizer, output.slice(-1200), 1200);
				rejectPromise(new Error(`dsh CLI 提前退出 code=${String(code)} signal=${String(signal)}；输出尾部：${tail}`));
			});
		});
	} catch (error) {
		await stop();
		throw error;
	}
	return {
		port: result.port,
		launchToken: result.launchToken,
		attemptedHostDir: basename(hostDir),
		dispose: stop,
	};
}

function sanitizeRpcResult(response, sanitizer) {
	const summary = sanitizeRpcResponse(response, sanitizer);
	const classification = classifyRpc(response, summary);
	return { response, summary, classification };
}

function classifyRpc(response, summary) {
	if (response.http === 0) return "failed";
	if (response.http === 401 || response.http === 403) return "auth-failed";
	if (response.http === 404) return "capability-gap";
	if (response.http >= 500) return "failed";
	if (!response.isJson || !summary.envelopeType) return "failed";
	if (summary.resultOk === true) return "verified";
	const code = summary.error?.code ?? "";
	const message = summary.error?.message ?? "";
	if (
		code === "gateway/invocation-unavailable"
		|| code === "gateway/definition-unavailable"
		|| code === "gateway/service-unavailable"
		|| code === "remote-access/denied"
	) {
		return "capability-gap";
	}
	if (
		code === "gateway/arguments-invalid"
		|| code === "gateway/input-invalid"
		|| code === "gateway/bad-request"
		|| /failed boundary validation|args fields do not match/i.test(message)
	) {
		return "reachable-validation";
	}
	return "failed";
}

async function gatewayRpc({ base, cookie, origin, endpoint, payload, timeoutMs, sanitizer }) {
	const rpcId = randomUUID();
	const response = {
		http: 0,
		contentType: null,
		isJson: false,
		envelope: null,
		text: "",
		rpcIdMatches: undefined,
		transportError: null,
		multipart: null,
	};
	try {
		const res = await requestTls(`${base}/api/${endpoint}`, {
			method: "POST",
			headers: {
				"content-type": "application/json",
				accept: "application/json",
				cookie,
				origin,
			},
			body: JSON.stringify({ type: "client-request", rpcId, method: endpoint, payload }),
			timeoutMs,
		});
		response.http = res.status;
		response.contentType = (res.headers["content-type"] ?? "").split(";")[0] || null;
		response.text = res.body;
		try {
			if (response.contentType === "multipart/form-data") {
				const form = await new Response(res.raw, { headers: { "content-type": res.headers["content-type"] } }).formData();
				const metadata = form.get("metadata");
				if (typeof metadata !== "string") throw new TypeError("missing multipart metadata");
				const parsed = JSON.parse(metadata);
				response.envelope = parsed;
				response.isJson = true;
				response.rpcIdMatches = typeof parsed?.rpcId === "string" && parsed.rpcId === rpcId;
				const parts = [];
				for (const attachment of Array.isArray(parsed?.attachments) ? parsed.attachments : []) {
					const part = typeof attachment?.part === "string" ? form.get(attachment.part) : null;
					if (typeof part === "string" || part === null) throw new TypeError("missing multipart bytes");
					const bytes = Buffer.from(await part.arrayBuffer());
					parts.push({
						codec: attachment.codec,
						path: describeShape(attachment.path),
						bytes: bytes.length,
						sha256: createHash("sha256").update(bytes).digest("hex"),
					});
				}
				response.multipart = { parts };
			} else {
				const parsed = JSON.parse(res.body);
				response.envelope = parsed;
				response.isJson = true;
				response.rpcIdMatches = typeof parsed?.rpcId === "string" && parsed.rpcId === rpcId;
			}
		} catch {
			response.isJson = false;
		}
	} catch (error) {
		response.transportError = error?.name === "TimeoutError" ? "timeout" : sanitizeErrorText(sanitizer, error);
	}
	return sanitizeRpcResult(response, sanitizer);
}

/** Native BFF JSON 调用：正文只留在内存中用于断言，报告只接收下方的键名/类型摘要。 */
async function nativeApiJson({ base, path, method = "GET", cookie, origin, body, timeoutMs, sanitizer }) {
	const headers = { accept: "application/json" };
	if (cookie) headers.cookie = cookie;
	if (origin) headers.origin = origin;
	if (method !== "GET") headers["content-type"] = "application/json";
	try {
		const response = await requestTls(`${base}${NATIVE_API_PREFIX}${path}`, {
			method,
			headers,
			body: method === "GET" ? undefined : JSON.stringify(body ?? {}),
			timeoutMs,
		});
		let parsedBody = null;
		try {
			parsedBody = JSON.parse(response.body);
		} catch {
			parsedBody = null;
		}
		return { http: response.status, headers: response.headers, body: parsedBody, transportError: null };
	} catch (error) {
		return { http: 0, headers: {}, body: null, transportError: sanitizeErrorText(sanitizer, error) };
	}
}

async function nativeApiUpload({ base, sessionId, cookie, origin, name, bytes, mediaType = null, timeoutMs, sanitizer }) {
	try {
		const query = new URLSearchParams({ name });
		if (mediaType !== null) query.set("mediaType", mediaType);
		const response = await requestTls(`${base}${NATIVE_API_PREFIX}/sessions/${encodeURIComponent(sessionId)}/attachments?${query}`, {
			method: "POST",
			headers: {
				accept: "application/json", cookie, origin,
				"content-type": "application/octet-stream",
			},
			body: bytes,
			timeoutMs,
		});
		let parsedBody = null;
		try { parsedBody = JSON.parse(response.body); } catch { parsedBody = null; }
		return { http: response.status, headers: response.headers, body: parsedBody, transportError: null };
	} catch (error) {
		return { http: 0, headers: {}, body: null, transportError: sanitizeErrorText(sanitizer, error) };
	}
}

async function nativeApiImage({ base, sessionId, cookie, attachment, timeoutMs, sanitizer }) {
	try {
		const query = new URLSearchParams({
			attachmentId: attachment.attachmentId,
			mediaType: attachment.mediaType,
			bytes: String(attachment.bytes),
			width: String(attachment.width),
			height: String(attachment.height),
			...(typeof attachment.name === "string" ? { name: attachment.name } : {}),
		});
		const response = await requestTls(`${base}${NATIVE_API_PREFIX}/sessions/${encodeURIComponent(sessionId)}/image?${query}`, {
			headers: { cookie, accept: attachment.mediaType },
			timeoutMs,
		});
		let errorBody = null;
		if (response.status !== 200) {
			try { errorBody = JSON.parse(response.body); } catch { errorBody = null; }
		}
		return { http: response.status, headers: response.headers, bytes: response.raw, errorBody, transportError: null };
	} catch (error) {
		return { http: 0, headers: {}, bytes: Buffer.alloc(0), errorBody: null, transportError: sanitizeErrorText(sanitizer, error) };
	}
}

async function nativeApiSseOpening({ base, path, cookie, timeoutMs, sanitizer }) {
	return new Promise((resolveResult) => {
		let settled = false;
		let text = "";
		const request = https.request(`${base}${NATIVE_API_PREFIX}${path}`, {
			method: "GET", rejectUnauthorized: false,
			headers: { cookie, accept: "text/event-stream" },
		}, (response) => {
			response.setEncoding("utf8");
			response.on("data", (chunk) => {
				if (settled) return;
				text += chunk;
				if (text.length > 1024 * 1024) {
					finish({ http: response.statusCode ?? 0, headers: response.headers, body: null, transportError: "SSE opening exceeded 1MiB" });
					return;
				}
				const marker = text.indexOf("\n\n");
				if (marker < 0 || !text.startsWith("event: snapshot\n")) return;
				const frame = text.slice(0, marker);
				const data = frame.split(/\r?\n/).filter((line) => line.startsWith("data:"))
					.map((line) => line.slice(5).trimStart()).join("\n");
				try {
					finish({ http: response.statusCode ?? 0, headers: response.headers, body: JSON.parse(data), transportError: null });
				} catch {
					finish({ http: response.statusCode ?? 0, headers: response.headers, body: null, transportError: "invalid SSE snapshot JSON" });
				}
			});
			response.on("end", () => {
				if (!settled) finish({ http: response.statusCode ?? 0, headers: response.headers, body: null, transportError: "SSE ended before snapshot" });
			});
		});
		const timer = setTimeout(() => finish({ http: 0, headers: {}, body: null, transportError: "SSE opening timeout" }), timeoutMs);
		const finish = (value) => {
			if (settled) return;
			settled = true;
			clearTimeout(timer);
			request.destroy();
			resolveResult(value);
		};
		request.on("error", (error) => {
			if (!settled) finish({ http: 0, headers: {}, body: null, transportError: sanitizeErrorText(sanitizer, error) });
		});
		request.end();
	});
}

function jsonValueType(value) {
	if (value === null) return "null";
	if (Array.isArray(value)) return "array";
	return typeof value;
}

function nativeSessionItems(call) {
	return Array.isArray(call.body?.sessions) ? call.body.sessions : [];
}

function summarizeNativeSessions(call) {
	const items = nativeSessionItems(call);
	return {
		http: call.http,
		ok: call.body?.ok === true,
		apiVersion: call.body?.apiVersion ?? null,
		count: Number.isInteger(call.body?.count) ? call.body.count : null,
		itemsCount: items.length,
		countMatches: call.body?.count === items.length,
		whitelistOnly: items.every((item) => item !== null && typeof item === "object" && !Array.isArray(item)
			&& Object.keys(item).every((key) => NATIVE_SESSION_KEYS.has(key))),
		itemKeys: items.map((item) => item !== null && typeof item === "object" && !Array.isArray(item) ? Object.keys(item).sort() : []),
		titleTypes: items.map((item) => Object.hasOwn(item ?? {}, "title") ? jsonValueType(item.title) : "absent"),
		transportError: call.transportError,
	};
}

function nativeSessionsVerified(call) {
	const summary = summarizeNativeSessions(call);
	return call.http === 200 && summary.ok && summary.apiVersion === "v1" && summary.countMatches && summary.whitelistOnly;
}

function nativeSnapshotItems(call) {
	return Array.isArray(call.body?.entries) ? call.body.entries : [];
}

function summarizeNativeSnapshot(call) {
	const items = nativeSnapshotItems(call);
	const diagnostics = call.body?.diagnostics && typeof call.body.diagnostics === "object" && !Array.isArray(call.body.diagnostics)
		? call.body.diagnostics : {};
	return {
		http: call.http,
		ok: call.body?.ok === true,
		apiVersion: call.body?.apiVersion ?? null,
		count: Number.isInteger(call.body?.count) ? call.body.count : null,
		itemsCount: items.length,
		countMatches: call.body?.count === items.length,
		cursor: Number.isSafeInteger(call.body?.cursor) ? call.body.cursor : null,
		hasMore: typeof call.body?.hasMore === "boolean" ? call.body.hasMore : null,
		whitelistOnly: call.body !== null && typeof call.body === "object" && !Array.isArray(call.body)
			&& Object.keys(call.body).every((key) => NATIVE_SNAPSHOT_KEYS.has(key))
			&& items.every((item) => item !== null && typeof item === "object" && !Array.isArray(item)
				&& Object.keys(item).every((key) => NATIVE_TIMELINE_ENTRY_KEYS.has(key)))
			&& Object.keys(diagnostics).every((key) => NATIVE_SNAPSHOT_DIAGNOSTIC_KEYS.has(key)),
		itemKeys: items.map((item) => item !== null && typeof item === "object" && !Array.isArray(item) ? Object.keys(item).sort() : []),
		roleTypes: items.map((item) => jsonValueType(item?.role)),
		statusTypes: items.map((item) => jsonValueType(item?.status)),
		timestampTypes: items.map((item) => jsonValueType(item?.timestamp)),
		textTypes: items.map((item) => jsonValueType(item?.text)),
		textLengths: items.map((item) => typeof item?.text === "string" ? item.text.length : null),
		textTruncated: items.map((item) => item?.textTruncated === true),
		diagnostics: {
			ignoredRecords: Number.isInteger(diagnostics.ignoredRecords) ? diagnostics.ignoredRecords : null,
			omittedEntries: Number.isInteger(diagnostics.omittedEntries) ? diagnostics.omittedEntries : null,
			truncatedTextEntries: Number.isInteger(diagnostics.truncatedTextEntries) ? diagnostics.truncatedTextEntries : null,
		},
		projectionsExposed: Object.hasOwn(call.body ?? {}, "projections") || items.some((item) => Object.hasOwn(item ?? {}, "projections")),
		rawContentExposed: items.some((item) => Object.hasOwn(item ?? {}, "content") || Object.hasOwn(item ?? {}, "stream") || Object.hasOwn(item ?? {}, "source")),
		transportFailed: call.transportError !== null,
	};
}

function nativeSnapshotVerified(call, sessionId) {
	const summary = summarizeNativeSnapshot(call);
	const items = nativeSnapshotItems(call);
	const totalTextLength = items.reduce((sum, item) => sum + (typeof item?.text === "string" ? item.text.length : 0), 0);
	return call.http === 200
		&& summary.ok
		&& summary.apiVersion === "v1"
		&& call.body?.sessionId === sessionId
		&& summary.countMatches
		&& summary.whitelistOnly
		&& Number.isSafeInteger(call.body?.cursor)
		&& call.body.cursor >= -1
		&& typeof call.body?.hasMore === "boolean"
		&& items.length <= NATIVE_SNAPSHOT_MAX_ENTRIES
		&& totalTextLength <= NATIVE_SNAPSHOT_MAX_TOTAL_TEXT_LENGTH
		&& items.every((item) => typeof item?.id === "string" && item.id.length > 0 && item.id.length <= 256
			&& Number.isSafeInteger(item.seq) && item.seq >= 0
			&& ["user", "assistant", "system"].includes(item.role)
			&& Number.isSafeInteger(item.timestamp) && item.timestamp >= 0
			&& ["completed", "interrupted"].includes(item.status)
			&& typeof item.text === "string" && item.text.length <= NATIVE_SNAPSHOT_MAX_TEXT_LENGTH
			&& typeof item.textTruncated === "boolean")
		&& !summary.projectionsExposed
		&& !summary.rawContentExposed;
}

async function gatewayAdminStatus({ gatewayBase, adminToken, origin, timeoutMs, sanitizer }) {
	try {
		const res = await requestTls(`${gatewayBase}/__dsh_remote__/admin/status`, {
			method: "GET",
			headers: { "x-dshr-admin-token": adminToken, origin, accept: "application/json" },
			timeoutMs,
		});
		let body = null;
		try {
			body = JSON.parse(res.body);
		} catch {
			body = null;
		}
		return {
			http: res.status,
			ok: res.status === 200,
			upstreamSession: typeof body?.upstreamSession === "string" ? body.upstreamSession : null,
			role: typeof body?.role === "string" ? body.role : null,
			tokenGate: typeof body?.tokenGate === "boolean" ? body.tokenGate : null,
			upstream: typeof body?.upstream === "string" ? body.upstream : null,
		};
	} catch (error) {
		return { http: 0, ok: false, error: sanitizer ? sanitizeErrorText(sanitizer, error) : String(error?.message ?? error) };
	}
}

function summarizeFrameEntries(entries) {
	const wireTypes = {};
	const valueTypes = {};
	const eventTypes = {};
	let clientFrames = 0;
	let serverFrames = 0;
	const shapes = [];
	const seen = new Set();
	for (const entry of entries) {
		wireTypes[entry.wireType] = (wireTypes[entry.wireType] ?? 0) + 1;
		if (entry.direction === "client") clientFrames++;
		else serverFrames++;
		if (entry.valueType !== undefined) valueTypes[entry.valueType] = (valueTypes[entry.valueType] ?? 0) + 1;
		if (entry.eventType !== undefined) eventTypes[entry.eventType] = (eventTypes[entry.eventType] ?? 0) + 1;
		const shapeKey = [entry.direction, entry.wireType, entry.valueType ?? "", entry.eventType ?? "", entry.errorCode ?? ""].join("|");
		if (!seen.has(shapeKey) && shapes.length < 10) {
			seen.add(shapeKey);
			shapes.push({ key: shapeKey, shape: describeFrameShape(entry) });
		}
	}
	return { wireTypes, valueTypes, eventTypes, clientFrames, serverFrames, shapes };
}

class GatewayMuxSession {
	constructor({ gatewayPort, cookie, origin, WebSocket, sanitizer, frames, probeName, timeoutMs, maxFrames = 100 }) {
		this.gatewayPort = gatewayPort;
		this.cookie = cookie;
		this.origin = origin;
		this.WebSocket = WebSocket;
		this.sanitizer = sanitizer;
		this.frames = frames;
		this.probeName = probeName;
		this.timeoutMs = timeoutMs;
		this.maxFrames = maxFrames;
		this.entries = [];
		this.rawMessages = [];
		this.waiters = [];
		this.streamEndpoints = new Map();
		this.closed = false;
		this.opened = false;
		this.upgradeStatus = null;
		this.closeCode = null;
		this.transportError = null;
		this.framesDropped = 0;
		this.ws = null;
	}

	async connect() {
		const url = `wss://127.0.0.1:${String(this.gatewayPort)}/api/remote.mux`;
		await new Promise((resolvePromise, rejectPromise) => {
			let settled = false;
			const ws = new this.WebSocket(url, {
				headers: { cookie: this.cookie, origin: this.origin },
				rejectUnauthorized: false,
				handshakeTimeout: this.timeoutMs,
			});
			this.ws = ws;
			ws.on("upgrade", (res) => {
				if (typeof res?.statusCode === "number") this.upgradeStatus = res.statusCode;
			});
			ws.on("open", () => {
				if (settled) return;
				settled = true;
				this.opened = true;
				this.upgradeStatus ??= 101;
				resolvePromise();
			});
			ws.on("unexpected-response", (_request, res) => {
				this.upgradeStatus = res?.statusCode ?? null;
				try {
					res?.resume?.();
				} catch {
					// 忽略。
				}
				if (!settled) {
					settled = true;
					try {
						ws.terminate?.();
					} catch {
						// 忽略。
					}
					rejectPromise(new Error(`gateway mux upgrade HTTP ${String(res?.statusCode)}`));
				}
			});
			ws.on("error", (error) => {
				if (!settled) {
					settled = true;
					rejectPromise(new Error(`gateway mux transport error: ${error?.message ?? String(error)}`));
				} else {
					this.transportError = String(error?.message ?? error);
				}
			});
			ws.on("close", (code, reason) => {
				this.closed = true;
				this.closeCode = code;
				this.closeReason = typeof reason === "string" ? reason : Buffer.isBuffer(reason) ? reason.toString("utf8") : "";
				this.resolveWaiters(null);
			});
			ws.on("message", (data, isBinary) => {
				if (isBinary) {
					this.binaryFrames = (this.binaryFrames ?? 0) + 1;
					return;
				}
				this.handleMessage(data);
			});
		});
	}

	handleMessage(data) {
		const text = Buffer.isBuffer(data)
			? data.toString("utf8")
			: Array.isArray(data)
				? Buffer.concat(data).toString("utf8")
				: Buffer.from(data).toString("utf8");
		let message = null;
		try {
			const parsed = JSON.parse(text);
			if (parsed && typeof parsed === "object") message = parsed;
		} catch {
			message = null;
		}
		if (this.entries.length >= this.maxFrames) {
			this.framesDropped++;
			return;
		}
		const endpoint = message && typeof message.streamId === "string"
			? this.streamEndpoints.get(message.streamId)
			: undefined;
		const entry = sanitizeMuxFrame("server", text, this.sanitizer, {
			probe: this.probeName,
			via: "gateway",
			endpoint,
		});
		this.entries.push(entry);
		this.frames.push(entry);
		if (message) {
			this.rawMessages.push({ message, entry });
			this.notifyWaiters(message, entry);
		}
	}

	sendOpen(streamId, endpoint, payload) {
		if (!this.opened || this.closed) throw new Error("gateway mux session 未打开");
		this.streamEndpoints.set(streamId, endpoint);
		const frame = { type: "open", streamId, endpoint, payload };
		this.ws.send(JSON.stringify(frame));
		const entry = sanitizeMuxFrame("client", frame, this.sanitizer, {
			probe: this.probeName,
			via: "gateway",
			endpoint,
			streamId,
		});
		this.entries.push(entry);
		this.frames.push(entry);
	}

	waitFor(predicate, timeoutMs) {
		const existing = this.rawMessages.find((item) => {
			try {
				return predicate(item.message, item.entry);
			} catch {
				return false;
			}
		});
		if (existing) return Promise.resolve(existing.message);
		if (this.closed) return Promise.resolve(null);
		return new Promise((resolvePromise) => {
			const waiter = { predicate, resolve: resolvePromise, timer: null };
			waiter.timer = setTimeout(() => {
				const index = this.waiters.indexOf(waiter);
				if (index >= 0) this.waiters.splice(index, 1);
				resolvePromise(null);
			}, timeoutMs);
			this.waiters.push(waiter);
		});
	}

	wait(durationMs) {
		return this.waitFor(() => false, durationMs);
	}

	notifyWaiters(message, entry) {
		for (const waiter of [...this.waiters]) {
			let matched = false;
			try {
				matched = waiter.predicate(message, entry);
			} catch {
				matched = false;
			}
			if (!matched) continue;
			clearTimeout(waiter.timer);
			const index = this.waiters.indexOf(waiter);
			if (index >= 0) this.waiters.splice(index, 1);
			waiter.resolve(message);
		}
	}

	resolveWaiters(value) {
		for (const waiter of this.waiters.splice(0)) {
			clearTimeout(waiter.timer);
			waiter.resolve(value);
		}
	}

	async close() {
		try {
			if (this.ws && this.ws.readyState === 1) this.ws.close(1000, "probe complete");
			else if (this.ws && !this.closed) this.ws.terminate?.();
		} catch {
			// 忽略。
		}
		if (!this.closed && this.ws) {
			await Promise.race([
				new Promise((resolvePromise) => this.ws.once("close", resolvePromise)),
				delay(1000),
			]);
		}
		try {
			if (this.ws && this.ws.readyState === 1) this.ws.terminate?.();
		} catch {
			// 忽略。
		}
		this.resolveWaiters(null);
	}
}

function extractStreamError(message, sanitizer) {
	if (message?.type === "item" && message.value?.type === "error") {
		return {
			code: typeof message.value.code === "string" ? message.value.code : null,
			message: sanitizer.redactString(String(message.value.message ?? "")).slice(0, 240),
		};
	}
	if (message?.type === "error" && message.error) {
		return {
			code: typeof message.error.code === "string" ? message.error.code : null,
			message: sanitizer.redactString(String(message.error.message ?? "")).slice(0, 240),
		};
	}
	return null;
}

function classifyStreamError(error) {
	if (!error) return "unknown";
	if (error.code === "gateway/service-unavailable" || error.code === "gateway/invocation-unavailable" || error.code === "gateway/definition-unavailable") {
		return "capability-gap";
	}
	return "failed";
}

async function probeGatewayMuxEvents({ gatewayPort, cookie, origin, WebSocket, sanitizer, frames, opts, probeName = "gateway.muxEvents" }) {
	const session = new GatewayMuxSession({
		gatewayPort,
		cookie,
		origin,
		WebSocket,
		sanitizer,
		frames,
		probeName,
		timeoutMs: opts.requestTimeoutMs,
		maxFrames: 80,
	});
	const startedAt = Date.now();
	let connectError = null;
	try {
		await session.connect();
	} catch (error) {
		connectError = sanitizeErrorText(sanitizer, error);
	}
	if (connectError) {
		return {
			muxCapture: {
				status: "failed",
				via: "gateway",
				upgradeStatus: session.upgradeStatus,
				opened: false,
				error: connectError,
				framesRecorded: 0,
				observedFrameShapes: [],
			},
			eventsReady: { status: "failed", reason: "mux-unavailable", error: connectError },
		};
	}
	let eventsReady;
	try {
		session.sendOpen("events", "$events", { args: {} });
		const first = await session.waitFor(
			(message) => message.streamId === "events"
				&& (
					(message.type === "item" && (message.value?.type === "ready" || message.value?.type === "error"))
					|| message.type === "error"
				),
			opts.readyTimeoutMs,
		);
		if (first?.type === "item" && first.value?.type === "ready") {
			const readyEntry = session.entries.find((entry) => entry.valueType === "ready");
			const clientId = typeof first.value.clientId === "string" ? first.value.clientId : null;
			eventsReady = {
				status: "verified",
				via: "gateway",
				streamId: "events",
				endpoint: "$events",
				payloadShape: "{args:{}}",
				clientIdPresent: clientId !== null,
				clientIdHash: clientId ? `sha256:${shortHash(clientId)}` : null,
				readyShape: describeShape(readyEntry?.frame?.value ?? sanitizer.sanitize(first.value)),
				hostHome: readyEntry?.frame?.value?.host?.home ?? null,
			};
			await session.wait(opts.captureMs);
		} else {
			const streamError = extractStreamError(first, sanitizer);
			eventsReady = streamError
				? {
					status: classifyStreamError(streamError),
					via: "gateway",
					code: streamError.code,
					message: streamError.message,
					streamId: "events",
					endpoint: "$events",
					payloadShape: "{args:{}}",
				}
				: {
					status: "unknown",
					via: "gateway",
					streamId: "events",
					endpoint: "$events",
					payloadShape: "{args:{}}",
					reason: "timeout waiting for $events ready/error frame",
					timeoutMs: opts.readyTimeoutMs,
				};
		}
	} finally {
		await session.close();
	}
	const stats = summarizeFrameEntries(session.entries);
	const muxCapture = {
		status: session.opened && session.upgradeStatus === 101 && stats.serverFrames > 0
			? "verified"
			: session.opened
				? "unknown"
				: "failed",
		via: "gateway",
		upgradeStatus: session.upgradeStatus,
		opened: session.opened,
		framesRecorded: session.entries.length,
		framesDropped: session.framesDropped,
		clientFrames: stats.clientFrames,
		serverFrames: stats.serverFrames,
		frameWireTypes: stats.wireTypes,
		frameValueTypes: stats.valueTypes,
		streamsOpened: [...session.streamEndpoints.entries()].map(([streamId, endpoint]) => ({ streamId, endpoint })),
		observedFrameShapes: stats.shapes,
		durationMs: Date.now() - startedAt,
		transportError: session.transportError ? sanitizer.redactString(session.transportError).slice(0, 240) : null,
		closeCode: session.closeCode,
	};
	return { muxCapture, eventsReady, sessionEntries: session.entries };
}

async function probeGatewaySessionFollow({ gatewayPort, cookie, origin, WebSocket, sanitizer, frames, opts, sessionId }) {
	const session = new GatewayMuxSession({
		gatewayPort,
		cookie,
		origin,
		WebSocket,
		sanitizer,
		frames,
		probeName: "gateway.sessionFollow",
		timeoutMs: opts.requestTimeoutMs,
		maxFrames: 100,
	});
	try {
		await session.connect();
	} catch (error) {
		return {
			status: "failed",
			via: "gateway",
			endpoint: "session/follow",
			error: sanitizeErrorText(sanitizer, error),
			framesRecorded: 0,
		};
	}
	let report;
	try {
		session.sendOpen("follow", "session/follow", { args: { request: { address: { kind: "session", sessionId } } } });
		const first = await session.waitFor(
			(message) => message.streamId === "follow"
				&& (
					(message.type === "item" && (message.value?.type === "snapshot" || message.value?.type === "event" || message.value?.type === "error"))
					|| message.type === "error"
				),
			opts.readyTimeoutMs,
		);
		const request = {
			payloadShape: "{args:{request:{address:{kind:'session',sessionId}}}}",
			sessionIdHash: `sha256:${shortHash(sessionId)}`,
		};
		if (first?.type === "item" && first.value?.type === "snapshot") {
			const snapshot = first.value;
			const sanitizedSnapshot = sanitizer.sanitize(snapshot);
			const recordKinds = Array.isArray(snapshot.records)
				? [...new Set(snapshot.records.map((record) => record?.event?.type ?? record?.type).filter((value) => typeof value === "string"))].slice(0, 24)
				: [];
			report = {
				status: "verified",
				via: "gateway",
				endpoint: "session/follow",
				streamId: "follow",
				upgradeStatus: session.upgradeStatus,
				request,
				openingFrame: "snapshot",
				headerVersion: snapshot.header?.version ?? null,
				cursor: snapshot.cursor ?? null,
				recordsCount: Array.isArray(snapshot.records) ? snapshot.records.length : null,
				recordKinds,
				hasMore: snapshot.hasMore ?? null,
				snapshotShape: describeShape(sanitizedSnapshot),
			};
			await session.wait(opts.captureMs);
		} else {
			const streamError = extractStreamError(first, sanitizer);
			report = streamError
				? {
					status: classifyStreamError(streamError),
					via: "gateway",
					endpoint: "session/follow",
					streamId: "follow",
					upgradeStatus: session.upgradeStatus,
					request,
					code: streamError.code,
					message: streamError.message,
				}
				: {
					status: "unknown",
					via: "gateway",
					endpoint: "session/follow",
					streamId: "follow",
					upgradeStatus: session.upgradeStatus,
					request,
					reason: "timeout waiting for session/follow opening snapshot/error",
					timeoutMs: opts.readyTimeoutMs,
				};
		}
		const stats = summarizeFrameEntries(session.entries);
		report.framesRecorded = session.entries.length;
		report.clientFrames = stats.clientFrames;
		report.serverFrames = stats.serverFrames;
		report.frameValueTypes = stats.valueTypes;
		report.frameEventTypes = stats.eventTypes;
		report.observedFrameShapes = stats.shapes;
		report.transportError = session.transportError ? sanitizer.redactString(session.transportError).slice(0, 240) : null;
	} finally {
		await session.close();
	}
	return report;
}

async function probeGatewayPrompt({ gatewayBase, gatewayPort, cookie, origin, WebSocket, sanitizer, frames, opts, sessionId }) {
	const session = new GatewayMuxSession({
		gatewayPort,
		cookie,
		origin,
		WebSocket,
		sanitizer,
		frames,
		probeName: "gateway.sessionPrompt",
		timeoutMs: opts.requestTimeoutMs,
		maxFrames: 100,
	});
	let connectError = null;
	try {
		await session.connect();
	} catch (error) {
		connectError = sanitizeErrorText(sanitizer, error);
	}
	let clientId = null;
	if (!connectError) {
		try {
			session.sendOpen("events", "$events", { args: {} });
			const readyOrError = await session.waitFor(
				(message) => message.streamId === "events"
					&& ((message.type === "item" && (message.value?.type === "ready" || message.value?.type === "error")) || message.type === "error"),
				Math.min(opts.readyTimeoutMs, 3000),
			);
			if (readyOrError?.type === "item" && readyOrError.value?.type === "ready" && typeof readyOrError.value.clientId === "string") {
				clientId = readyOrError.value.clientId;
			}
			session.sendOpen("follow", "session/follow", { args: { request: { address: { kind: "session", sessionId } } } });
			await session.waitFor(
				(message) => message.streamId === "follow"
					&& (
						message.type === "error"
						|| (message.type === "item" && (message.value?.type === "snapshot" || message.value?.type === "error"))
					),
				1500,
			);
		} catch (error) {
			connectError = sanitizeErrorText(sanitizer, error);
		}
	}
	const promptText = PROMPT_TEXT;
	const promptPayload = {
		args: {
			request: {
				requestId: randomUUID(),
				sessionId,
				mode: "queue",
				content: [{ type: "text", text: promptText }],
			},
		},
	};
	const responsePromise = gatewayRpc({
		base: gatewayBase,
		cookie,
		origin,
		endpoint: "session/prompt",
		payload: promptPayload,
		timeoutMs: opts.requestTimeoutMs,
		sanitizer,
	});
	if (!connectError) {
		await session.waitFor(
			(message) => message.streamId === "follow"
				&& message.type === "item"
				&& message.value?.type === "event"
				&& (message.value.event?.type === "turn/end" || message.value.event?.type === "error"),
			opts.promptWaitMs,
		);
		await session.wait(500);
	}
	const { response, summary, classification } = await responsePromise;
	let pendingApproval = null;
	let waterfallCount = 0;
	let turnOutcome = null;
	const attemptFailures = [];
	for (const { message } of session.rawMessages) {
		if (message.type === "item" && message.streamId === "events" && message.value) {
			if (message.value.type === "ready" && typeof message.value.clientId === "string") {
				clientId ??= message.value.clientId;
			}
			if (message.value.type === "waterfall") {
				waterfallCount++;
				const waterfall = message.value;
				if (
					pendingApproval === null
					&& waterfall.event === "approval/request"
					&& typeof waterfall.eventId === "string"
					&& typeof waterfall.agentId === "string"
					&& typeof clientId === "string"
				) {
					pendingApproval = {
						clientId,
						eventId: waterfall.eventId,
						event: waterfall.event,
						agentId: waterfall.agentId,
						toolName: typeof waterfall.request?.toolName === "string" ? waterfall.request.toolName : null,
					};
				}
			}
		}
		if (message.type === "item" && message.streamId === "follow" && message.value?.type === "event") {
			const event = message.value.event;
			if (event?.type === "turn/end") {
				const reason = event.data?.reason ?? null;
				turnOutcome = {
					observed: true,
					kind: typeof reason?.kind === "string" ? reason.kind : null,
					errorCode: typeof reason?.error?.code === "string" ? reason.error.code : null,
					errorMessage: typeof reason?.error?.message === "string" ? summarizeText(reason.error.message) : null,
					seq: event.seq ?? null,
				};
			}
			if (event?.type === "assistant/attempt") {
				const stream = Array.isArray(event.data?.stream) ? event.data.stream : [];
				for (const item of stream) {
					const failure = item?.chunk?.reason?.kind === "error" ? item.chunk.reason.failure : null;
					if (failure && typeof failure.code === "string") {
						attemptFailures.push({
							code: failure.code,
							message: typeof failure.message === "string" ? summarizeText(failure.message) : null,
						});
					}
				}
			}
		}
	}
	const stats = summarizeFrameEntries(session.entries);
	await session.close();
	const report = {
		status: classification,
		via: "gateway",
		endpoint: "session/prompt",
		method: "POST /api/session/prompt (via gateway)",
		request: {
			payloadShape: "{args:{request:{requestId,sessionId,mode,content:[{type:'text',text}]}}}",
			sessionIdHash: `sha256:${shortHash(sessionId)}`,
			mode: "queue",
			promptText: summarizeText(promptText),
		},
		response: summary,
		eventsReadyDuringPrompt: connectError ? null : { clientIdPresent: clientId !== null },
		muxConnectError: connectError,
		framesRecorded: session.entries.length,
		clientFrames: stats.clientFrames,
		serverFrames: stats.serverFrames,
		frameValueTypes: stats.valueTypes,
		frameEventTypes: stats.eventTypes,
		turnOutcome: turnOutcome ?? { observed: false, reason: "no turn/end observed in capture window" },
		attemptFailures,
		waterfallFrames: waterfallCount,
		pendingApproval: pendingApproval
			? {
				present: true,
				event: pendingApproval.event,
				agentIdHash: `sha256:${shortHash(pendingApproval.agentId)}`,
				toolName: pendingApproval.toolName,
			}
			: { present: false },
		observedFrameShapes: stats.shapes,
		transportError: session.transportError ? sanitizer.redactString(session.transportError).slice(0, 240) : null,
	};
	return { report, pendingApproval, rawResponse: response };
}

function extractCookieAttributes(setCookie) {
	const raw = String(setCookie ?? "");
	const attributes = [...new Set(raw.split(";").slice(1).map((part) => part.trim().split("=")[0].trim()).filter((part) => part.length > 0))];
	return attributes;
}

async function probeDirectApiPeerControl({ hostPort, hostLaunchToken, gatewayBase, deviceCookie, gatewayOrigin, timeoutMs, sanitizer, WebSocket }) {
	const base = `http://127.0.0.1:${String(hostPort)}`;
	const report = { status: "unknown", model: "direct /connect API-peer cookie (not the Gateway root launch-token session cookie)" };
	let cookiePair = null;
	try {
		const res = await fetch(`${base}/connect?token=${encodeURIComponent(hostLaunchToken)}&interactions=answer`, {
			redirect: "manual",
			signal: AbortSignal.timeout(timeoutMs),
		});
		const setCookies = typeof res.headers.getSetCookie === "function" ? res.headers.getSetCookie() : [res.headers.get("set-cookie") ?? ""];
		const raw = setCookies.join("; ");
		cookiePair = /(dsh-auth-[A-Za-z0-9_-]+=[^;,\s]+)/.exec(raw)?.[1] ?? null;
		const location = res.headers.get("location") ?? "";
		report.connectHttp = res.status;
		report.redirectToMux = location === "./api/remote.mux" || /(?:^|\/)api\/remote\.mux\/?$/.test(location);
		report.cookieIssued = cookiePair !== null;
	} catch (error) {
		report.connectError = sanitizeErrorText(sanitizer, error);
		return report;
	}
	if (!cookiePair) {
		report.status = "failed";
		return report;
	}
	const directRpc = async (endpoint, payload) => {
		const rpcId = randomUUID();
		try {
			const res = await fetch(`${base}/api/${endpoint}`, {
				method: "POST",
				headers: { "content-type": "application/json", cookie: cookiePair },
				body: JSON.stringify({ type: "client-request", rpcId, method: endpoint, payload }),
				signal: AbortSignal.timeout(timeoutMs),
			});
			const text = await res.text();
			let body = null;
			try {
				body = JSON.parse(text);
			} catch {
				body = null;
			}
			return { http: res.status, isJson: body !== null, envelopeType: body?.type ?? null, resultOk: body?.result?.ok, errorCode: body?.result?.error?.code ?? null };
		} catch (error) {
			return { http: 0, isJson: false, error: sanitizeErrorText(sanitizer, error) };
		}
	};
	report.beforeMuxRpc = await directRpc("session/list", { args: { _request: {} } });
	const DirectWs = WebSocket;
	let directMux = { opened: false };
	try {
		directMux = await new Promise((resolvePromise) => {
			let settled = false;
			const ws = new DirectWs(`ws://127.0.0.1:${String(hostPort)}/api/remote.mux`, { headers: { cookie: cookiePair } });
			let upgradeStatus = null;
			const finish = (value) => {
				if (settled) return;
				settled = true;
				clearTimeout(timer);
				try {
					ws.terminate?.();
				} catch {
					// 兼容不同 ws 实现。
				}
				resolvePromise(value);
			};
			const timer = setTimeout(() => finish({ opened: false, error: "direct mux timeout" }), timeoutMs);
			ws.on("upgrade", (res) => {
				if (typeof res?.statusCode === "number") upgradeStatus = res.statusCode;
			});
			ws.on("open", () => {
				upgradeStatus ??= 101;
				ws.send(JSON.stringify({ type: "open", streamId: "events", endpoint: "$events", payload: { args: {} } }));
			});
			ws.on("message", (data) => {
				try {
					const msg = JSON.parse(data.toString());
					if (msg.type === "item" && msg.value?.type === "ready") {
						finish({ opened: true, upgradeStatus, readyReceived: true });
					} else if (msg.type === "error" || (msg.type === "item" && msg.value?.type === "error")) {
						finish({ opened: true, upgradeStatus, readyReceived: false, errorCode: msg.error?.code ?? msg.value?.code ?? null });
					}
				} catch {
					// 忽略非 JSON 测试帧。
				}
			});
			ws.on("error", (error) => finish({ opened: false, upgradeStatus, error: sanitizeErrorText(sanitizer, error) }));
			ws.on("unexpected-response", (_request, res) => finish({ opened: false, upgradeStatus: res?.statusCode ?? null, error: `HTTP ${String(res?.statusCode)}` }));
		});
	} catch (error) {
		directMux = { opened: false, error: sanitizeErrorText(sanitizer, error) };
	}
	await delay(100);
	report.directMux = directMux;
	report.afterMuxCloseRpc = await directRpc("session/list", { args: { _request: {} } });
	report.directCookieAfterMuxClose = report.afterMuxCloseRpc.http === 401
		? "invalidated-after-mux-close"
		: report.afterMuxCloseRpc.http === 200
			? "still-valid"
			: `other-http-${String(report.afterMuxCloseRpc.http)}`;
	try {
		const r = await gatewayRpc({
			base: gatewayBase,
			cookie: deviceCookie,
			origin: gatewayOrigin,
			endpoint: "session/list",
			payload: { args: { _request: {} } },
			timeoutMs,
			sanitizer,
		});
		report.gatewayUnaffectedAfterDirectMuxClose = {
			http: r.response.http,
			resultOk: r.summary.resultOk ?? null,
			status: r.classification,
		};
	} catch (error) {
		report.gatewayUnaffectedAfterDirectMuxClose = { error: sanitizeErrorText(sanitizer, error) };
	}
	report.status = "verified";
	return report;
}

function makeFact(probe, evidence, { verifiedStatuses = ["verified"] } = {}) {
	const observed = probe?.status ?? "missing";
	const verified = verifiedStatuses.includes(observed);
	const fact = {
		status: verified ? "verified" : "unknown",
		observed,
		source: "scripts/native-p0-gateway.mjs isolated gateway integration probe",
	};
	if (!verified) fact.reason = observed;
	if (evidence !== undefined) fact.evidence = evidence;
	return fact;
}

function buildCapabilityGaps(probes, opts) {
	const gaps = [];
	if (probes.sessionList?.status !== "verified") {
		gaps.push({
			capability: "gateway-session-list",
			status: probes.sessionList?.status ?? "missing",
			evidence: probes.sessionList?.response?.error?.code ?? probes.sessionList?.response?.error?.message ?? probes.sessionList?.attempts?.[0]?.response?.textHead ?? null,
		});
	}
	if (probes.eventsReady?.status !== "verified") {
		gaps.push({
			capability: "gateway-events-ready",
			status: probes.eventsReady?.status ?? "missing",
			evidence: probes.eventsReady?.code ?? probes.eventsReady?.reason ?? null,
		});
	}
	if (!opts.allowWrites) {
		gaps.push({
			capability: "model-credentials-and-live-prompt",
			status: "not-probed",
			evidence: "default read-only mode; prompt/cancel/approval answers are gated behind --allow-writes and credentials are stripped",
		});
		if (probes.sessionFollow?.status === "skipped-requires-session-or-allow-writes") {
			gaps.push({
				capability: "gateway-session-follow-without-session",
				status: "not-probed",
				evidence: "fresh isolated host has no session; session/follow needs a created session (--allow-writes) or --session-id",
			});
		}
	} else {
		const prompt = probes.sessionPrompt;
		if (!prompt || prompt.status === "skipped-requires-allow-writes" || prompt.status === "skipped-no-session") {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked",
				evidence: `${prompt?.status ?? "not-run"}: ${prompt?.reason ?? "no session available in isolated host"}`,
			});
		} else if (prompt.response?.resultOk !== true) {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked",
				evidence: `session/prompt ${prompt.status}${prompt.response?.error?.code ? ` (${prompt.response.error.code})` : ""}`,
			});
		} else if (!prompt.turnOutcome?.observed) {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "unverified",
				evidence: "prompt accepted via gateway but no turn/end observed in capture window",
			});
		} else if (prompt.turnOutcome.kind !== "completed") {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked",
				evidence: `turn/end ${prompt.turnOutcome.kind ?? "unknown"}${prompt.turnOutcome.errorCode ? ` (${prompt.turnOutcome.errorCode})` : ""}; gateway admission works but live model completion is blocked`,
			});
		}
	}
	const approval = probes.approvalResponse;
	if (!approval || approval.status === "skipped-requires-allow-writes") {
		gaps.push({
			capability: "approval-answer",
			status: "not-probed",
			evidence: "default read-only mode; no waterfall and approval answer gated behind --allow-writes",
		});
	} else if (approval.status === "skipped-no-session") {
		gaps.push({
			capability: "approval-answer",
			status: "blocked",
			evidence: "no session available in isolated host, so no prompt/tool waterfall could be triggered",
		});
	} else if (approval.status === "skipped-no-pending-waterfall") {
		gaps.push({
			capability: "approval-answer",
			status: "blocked",
			evidence: "no approval/request waterfall delivered; requires live model/tool call and credentials",
		});
	} else if (approval.status !== "rpc-accepted" && approval.status !== "verified") {
		gaps.push({
			capability: "approval-answer",
			status: "unverified",
			evidence: `${approval.status}${approval.response?.error?.code ? ` (${approval.response.error.code})` : ""}`,
		});
	}
	return gaps;
}

function buildFacts(report) {
	const p = report.probes ?? {};
	const facts = {};
	facts.auth = makeFact(p.auth, {
		launchTokenObtained: p.auth?.launchTokenObtained ?? false,
		usedFlow: p.auth?.usedFlow ?? "none",
		gatewayPairing: p.gatewayPairing ?? null,
		gatewayLaunchTokenSession: p.gatewayLaunchTokenSession ?? null,
	});
	facts.rpcEnvelope = makeFact(p.sessionList && {
		status: p.sessionList.status === "verified" && p.sessionList.response?.envelopeType === "server-response" && p.sessionList.response?.rpcIdMatches === true
			? "verified"
			: p.sessionList.status,
	}, {
		envelopeType: p.sessionList?.response?.envelopeType ?? null,
		rpcIdMatches: p.sessionList?.response?.rpcIdMatches ?? null,
		resultOk: p.sessionList?.response?.resultOk ?? null,
		errorCode: p.sessionList?.response?.error?.code ?? null,
		via: "gateway",
	});
	facts.remoteMuxFrameEnvelope = makeFact(p.muxCapture, {
		via: "gateway",
		upgradeStatus: p.muxCapture?.upgradeStatus ?? null,
		framesRecorded: p.muxCapture?.framesRecorded ?? 0,
		clientFrames: p.muxCapture?.clientFrames ?? 0,
		serverFrames: p.muxCapture?.serverFrames ?? 0,
		frameWireTypes: p.muxCapture?.frameWireTypes ?? {},
		frameValueTypes: p.muxCapture?.frameValueTypes ?? {},
		observedFrameShapes: p.muxCapture?.observedFrameShapes ?? [],
	});
	facts.eventsStreamReady = makeFact(p.eventsReady, {
		via: "gateway",
		endpoint: "$events",
		payloadShape: p.eventsReady?.payloadShape ?? "{args:{}}",
		readyShape: p.eventsReady?.readyShape ?? null,
		code: p.eventsReady?.code ?? null,
		message: p.eventsReady?.message ?? null,
		reason: p.eventsReady?.reason ?? null,
	});
	facts.sessionList = makeFact(p.sessionList, {
		via: "gateway",
		endpoint: "session/list",
		attempts: p.sessionList?.attempts ?? null,
		selectedWireName: p.sessionList?.selectedWireName ?? null,
		responseShape: p.sessionList?.responseShape ?? null,
	});
	facts.sessionListAfterCreate = makeFact(p.sessionListAfterCreate, {
		via: "gateway",
		endpoint: "session/list",
		itemKeys: p.sessionListAfterCreate?.itemKeys ?? null,
		itemsCount: p.sessionListAfterCreate?.itemsCount ?? null,
		responseShape: p.sessionListAfterCreate?.responseShape ?? null,
		valueShape: p.sessionListAfterCreate?.valueShape ?? null,
	});
	facts.gatewayPairing = makeFact(p.gatewayPairing, p.gatewayPairing ?? null);
	facts.gatewaySameOrigin = makeFact(p.gatewayOriginGate, p.gatewayOriginGate ?? null);
	facts.gatewayLaunchTokenSession = makeFact(p.gatewayLaunchTokenSession, p.gatewayLaunchTokenSession ?? null);
	facts.gatewayMuxCookieLifecycle = makeFact(p.gatewayMuxCookieLifecycle, p.gatewayMuxCookieLifecycle ?? null);
	facts.directApiPeerControl = makeFact(p.directApiPeerControl, p.directApiPeerControl ?? null);
	facts.sessionCreate = makeFact(p.sessionCreate, {
		via: "gateway",
		endpoint: "session/create",
		response: p.sessionCreate?.response ?? null,
		sessionIdCreated: p.sessionCreate?.sessionIdCreated ?? false,
	});
	facts.sessionFollow = makeFact(p.sessionFollow, {
		via: "gateway",
		endpoint: "session/follow",
		openingFrame: p.sessionFollow?.openingFrame ?? null,
		cursor: p.sessionFollow?.cursor ?? null,
		recordsCount: p.sessionFollow?.recordsCount ?? null,
		recordKinds: p.sessionFollow?.recordKinds ?? null,
		code: p.sessionFollow?.code ?? null,
		reason: p.sessionFollow?.reason ?? p.sessionFollow?.status ?? null,
		frameEventTypes: p.sessionFollow?.frameEventTypes ?? {},
		observedFrameShapes: p.sessionFollow?.observedFrameShapes ?? [],
	});
	facts.sessionPrompt = makeFact(p.sessionPrompt, {
		via: "gateway",
		endpoint: "session/prompt",
		response: p.sessionPrompt?.response ?? null,
		turnOutcome: p.sessionPrompt?.turnOutcome ?? null,
		attemptFailures: p.sessionPrompt?.attemptFailures ?? [],
		waterfallFrames: p.sessionPrompt?.waterfallFrames ?? null,
		pendingApproval: p.sessionPrompt?.pendingApproval ?? null,
		frameEventTypes: p.sessionPrompt?.frameEventTypes ?? {},
		observedFrameShapes: p.sessionPrompt?.observedFrameShapes ?? [],
	});
	const turn = p.sessionPrompt?.turnOutcome;
	const turnObserved = turn?.observed === true;
	facts.liveModelTurn = {
		status: turnObserved && turn.kind === "completed" ? "verified" : "unknown",
		observed: turnObserved ? `${String(turn.kind ?? "unknown")}${turn.errorCode ? `:${turn.errorCode}` : ""}` : "not-observed",
		source: "scripts/native-p0-gateway.mjs isolated gateway prompt capture",
		...(turnObserved && turn.kind === "completed" ? {} : { reason: turnObserved ? "blocked-by-credentials-or-model-error" : "no-turn-end-observed" }),
		evidence: {
			via: "gateway",
			turnOutcome: turn ?? null,
			attemptFailures: p.sessionPrompt?.attemptFailures ?? [],
		},
	};
	facts.sessionCancel = makeFact(p.sessionCancel, {
		via: "gateway",
		endpoint: "session/cancel",
		response: p.sessionCancel?.response ?? null,
	});
	facts.approvalAnswer = makeFact(p.approvalResponse, {
		via: "gateway",
		endpoint: "$events/result",
		outcome: p.approvalResponse?.request?.outcome ?? null,
		closureObserved: p.approvalResponse?.closureObserved ?? false,
		response: p.approvalResponse?.response ?? null,
		reason: p.approvalResponse?.reason ?? p.approvalResponse?.status ?? null,
	}, { verifiedStatuses: ["verified", "rpc-accepted"] });
	facts.approvalAnswer.status = "unknown";
	facts.approvalAnswer.observed = p.approvalResponse?.status ?? "missing";
	facts.approvalAnswer.reason = p.approvalResponse?.closureObserved === true ? "closure-observed" : "closure-not-observed";

	return {
		schemaVersion: FACTS_SCHEMA,
		generatedAt: report.finishedAt,
		probeVersion: PROBE_VERSION,
		host: { ...report.host, ...(report.gateway ? { gateway: report.gateway } : {}) },
		isolation: report.isolation,
		allowWrites: report.allowWrites,
		statusVocabulary: ["verified", "unknown"],
		facts,
		capabilityGaps: report.capabilityGaps ?? [],
	};
}

export async function runGatewayIntegration(rawOpts) {
	const opts = rawOpts;
	const hostDir = assertSafePath("--host", opts.hostDir);
	const outDir = assertSafePath("--out", opts.outDir);
	const tempBase = assertSafePath("--temp-root", opts.tempRoot ?? tmpdir());
	if (!existsSync(join(hostDir, "package.json"))) throw new Error(`宿主依赖目录缺少 package.json：${hostDir}`);
	const requireFromHost = createRequire(join(hostDir, "package.json"));
	const binPath = resolveDshBin(hostDir, requireFromHost);
	if (!binPath) throw new Error(`找不到 @deepseek-ai/dsh/lib/bin.js（需要完整 dsh 依赖目录）：${hostDir}`);
	await mkdir(outDir, { recursive: true });
	await mkdir(tempBase, { recursive: true });
	const tempRoot = await mkdtemp(join(tempBase, "native-p0-gateway-run-"));
	const hostHome = join(tempRoot, "dsh-home");
	const gatewayHome = join(tempRoot, "dsh-remote-home");
	const workspace = join(tempRoot, "workspace");
	await mkdir(hostHome, { recursive: true });
	await mkdir(gatewayHome, { recursive: true });
	await mkdir(workspace, { recursive: true });
	await writeFile(join(workspace, WORKSPACE_FILE_NAME), WORKSPACE_FILE_BYTES);
	const sanitizer = createSanitizer({ tempRoot, dshHome: hostHome, dshRemoteHome: gatewayHome, workspace, hostDir });
	const frames = [];
	const isolatedEnv = buildIsolatedEnv(process.env, hostHome, gatewayHome);
	const packages = {};
	for (const name of RELEVANT_PACKAGES) packages[name] = packageVersion(hostDir, requireFromHost, name);
	const hostVersion = packages["@deepseek-ai/dsh"];
	const report = {
		schemaVersion: REPORT_SCHEMA,
		probeVersion: PROBE_VERSION,
		startedAt: new Date().toISOString(),
		finishedAt: null,
		host: {
			dir: sanitizer.redactString(hostDir),
			flavor: hostVersion ? "dsh-cli" : "unknown",
			mode: "cli",
			packages,
			dshCliAvailable: true,
		},
		gateway: {
			implementation: "packages/gateway/src/server.ts GatewayServer",
			version: readRepoVersion(),
			role: "desktop",
			listenHost: "127.0.0.1",
			actualPort: null,
			tls: "self-signed certificate generated in temp DSH_REMOTE_HOME (TLS test client rejects nothing)",
			upstreamHost: "127.0.0.1",
			upstreamPort: null,
			autoFixUpstreamPort: false,
			frpEnabled: false,
			nativeApiEnabled: true,
			adminGateUsed: true,
			launchTokenSessionTransport: "Gateway UpstreamSession mints upstream session via root GET /?token=... (not /connect API-peer)",
		},
		isolation: {
			tempRoot: "<TEMP_ROOT>",
			dshHome: "<DSH_HOME>",
			dshRemoteHome: "<DSH_REMOTE_HOME>",
			workspace: "<TEMP_WORKSPACE>",
			randomPort: null,
			hostRandomPort: null,
			forbiddenPortChecked: true,
			realUserConfigUsed: false,
			envStrippedPrefixes: ["DSH_*", "DSHR_*", "*_API_KEY", "*_TOKEN", "*_SECRET", "*_PASSWORD", "*_CREDENTIAL"],
			keptTemp: opts.keepTemp,
		},
		allowWrites: opts.allowWrites,
		options: {
			captureMs: opts.captureMs,
			readyTimeoutMs: opts.readyTimeoutMs,
			requestTimeoutMs: opts.requestTimeoutMs,
			promptWaitMs: opts.promptWaitMs,
			approvalOutcome: opts.approvalOutcome,
			sessionIdProvided: opts.sessionId !== null,
		},
		boot: { host: null, gateway: null },
		probes: {},
		capabilityGaps: [],
		facts: null,
	};
	let host = null;
	let gateway = null;
	const WebSocket = resolveWebSocket(requireFromHost);
	try {
		host = await bootDshHost({
			hostDir,
			binPath,
			env: isolatedEnv,
			tempRoot,
			sanitizer,
			timeoutMs: opts.bootTimeoutMs,
		});
		if (!Number.isInteger(host.port) || host.port <= 0 || host.port > 65535) throw new Error(`Host 随机端口无效：${String(host.port)}`);
		if (host.port === FORBIDDEN_PORT) throw new Error("拒绝使用 18443 端口");
		report.boot.host = {
			status: "verified",
			port: host.port,
			launchTokenObtained: typeof host.launchToken === "string" && host.launchToken.length > 0,
		};
		report.isolation.hostRandomPort = host.port;
		report.gateway.upstreamPort = host.port;

		const store = await Store.open(gatewayHome);
		const secrets = await store.ensureSecrets();
		const adminToken = secrets.adminToken;
		const config = {
			...structuredClone(DEFAULT_CONFIG),
			role: "desktop",
			listenHost: "127.0.0.1",
			listenPort: 0,
			upstreamHost: "127.0.0.1",
			upstreamPort: host.port,
			autoFixUpstreamPort: false,
			nativeApi: { enabled: true, writesEnabled: opts.allowWrites === true, upstreamTimeoutMs: opts.requestTimeoutMs },
			frp: { ...structuredClone(DEFAULT_CONFIG.frp), enabled: false },
		};
		const gatewayLogs = [];
		gateway = new GatewayServer({
			store,
			config,
			env: {},
			log: (line) => gatewayLogs.push(String(line)),
		});
		await gateway.start();
		const gatewayPort = gateway.actualPort;
		if (!Number.isInteger(gatewayPort) || gatewayPort <= 0 || gatewayPort > 65535) throw new Error(`Gateway 随机端口无效：${String(gatewayPort)}`);
		if (gatewayPort === FORBIDDEN_PORT) throw new Error("Gateway 拒绝使用 18443 端口");
		if (gatewayPort === host.port) throw new Error("Gateway 与 Host 随机端口冲突");
		report.gateway.actualPort = gatewayPort;
		report.isolation.randomPort = gatewayPort;
		report.boot.gateway = {
			status: "verified",
			port: gatewayPort,
			upstreamPort: host.port,
			logLineCount: gatewayLogs.length,
		};
		const gatewayBase = `https://127.0.0.1:${String(gatewayPort)}`;
		const gatewayOrigin = gatewayBase;
		const timeoutMs = opts.requestTimeoutMs;

		const adminHeaders = {
			"x-dshr-admin-token": adminToken,
			origin: gatewayOrigin,
			accept: "application/json",
		};
		const mint = await requestTls(`${gatewayBase}/__dsh_remote__/admin/pair-code`, {
			method: "POST",
			headers: adminHeaders,
			timeoutMs,
		});
		let pairCode = null;
		try {
			pairCode = JSON.parse(mint.body)?.code ?? null;
		} catch {
			pairCode = null;
		}
		const pair = await requestTls(`${gatewayBase}/__dsh_remote__/pair`, {
			method: "POST",
			headers: { "content-type": "application/json", origin: gatewayOrigin },
			body: JSON.stringify({ code: pairCode ?? "", name: "native-p0-gateway" }),
			timeoutMs,
		});
		const deviceCookie = deviceCookieHeader(pair.setCookie);
		report.probes.gatewayPairing = {
			status: mint.status === 200 && pairCode !== null && pair.status === 200 && deviceCookie.length > 0 ? "verified" : "failed",
			method: "POST /__dsh_remote__/admin/pair-code -> POST /__dsh_remote__/pair",
			adminMintHttp: mint.status,
			pairHttp: pair.status,
			pairCodeReceived: pairCode !== null,
			cookieIssued: deviceCookie.length > 0,
			cookieAttributes: extractCookieAttributes(pair.setCookie),
			originHeaderUsed: true,
		};
		const launch = await requestTls(`${gatewayBase}/__dsh_remote__/admin/launch-token`, {
			method: "POST",
			headers: { ...adminHeaders, "content-type": "application/json" },
			body: JSON.stringify({ token: host.launchToken }),
			timeoutMs,
		});
		let launchBody = null;
		try {
			launchBody = JSON.parse(launch.body);
		} catch {
			launchBody = null;
		}
		const statusBefore = await gatewayAdminStatus({ gatewayBase, adminToken, origin: gatewayOrigin, timeoutMs, sanitizer });
		report.probes.gatewayLaunchTokenSession = {
			status: launch.status === 200 && launchBody?.ok === true ? "verified" : "failed",
			adminHttp: launch.status,
			ok: launchBody?.ok === true,
			transport: "root GET /?token=... browser-session cookie",
			upstreamSessionBeforeProxy: statusBefore.upstreamSession,
			upstreamRole: statusBefore.role,
			upstreamAddress: statusBefore.upstream,
		};

		// Native BFF 必须走真实设备 Cookie + UpstreamSession + 完整 0.4 Host，
		// 不能用直接 RPC 探针替代；即使 --allow-writes 也只给旧 /api 写探针造数据。
		const nativeHelloUnauthenticated = await nativeApiJson({
			base: gatewayBase, path: "/hello", timeoutMs, sanitizer,
		});
		const nativeHelloAuthenticated = await nativeApiJson({
			base: gatewayBase, path: "/hello", cookie: deviceCookie, timeoutMs, sanitizer,
		});
		const nativeSessionsUnauthenticated = await nativeApiJson({
			base: gatewayBase, path: "/sessions", timeoutMs, sanitizer,
		});
		const nativeWriteWithoutOrigin = await nativeApiJson({
			base: gatewayBase, path: "/sessions", method: "POST", cookie: deviceCookie, timeoutMs, sanitizer,
		});
		const nativeWriteForeignOrigin = await nativeApiJson({
			base: gatewayBase, path: "/sessions", method: "POST", cookie: deviceCookie, origin: "https://evil.example", timeoutMs, sanitizer,
		});
		const nativeWriteSameOrigin = await nativeApiJson({
			base: gatewayBase, path: "/hello", method: "POST", cookie: deviceCookie, origin: gatewayOrigin, timeoutMs, sanitizer,
		});
		const nativeList = await nativeApiJson({
			base: gatewayBase, path: "/sessions", cookie: deviceCookie, timeoutMs, sanitizer,
		});
		report.probes.nativeHello = {
			status: nativeHelloUnauthenticated.http === 401
				&& nativeHelloAuthenticated.http === 200
				&& nativeHelloAuthenticated.body?.ok === true
				&& nativeHelloAuthenticated.body?.apiVersion === "v1"
				&& nativeHelloAuthenticated.body?.features?.sessions?.list === true
				&& nativeHelloAuthenticated.body?.features?.sessions?.detail === true
				&& nativeHelloAuthenticated.body?.features?.sessions?.events === true
				&& nativeHelloAuthenticated.body?.fallbackToWebView === true
				? "verified" : "failed",
			via: "native-bff-gateway",
			endpoint: `GET ${NATIVE_API_PREFIX}/hello`,
			unauthenticatedHttp: nativeHelloUnauthenticated.http,
			authenticatedHttp: nativeHelloAuthenticated.http,
			apiVersion: nativeHelloAuthenticated.body?.apiVersion ?? null,
			features: nativeHelloAuthenticated.body?.features ?? null,
			fallbackToWebView: nativeHelloAuthenticated.body?.fallbackToWebView ?? null,
			upstream: nativeHelloAuthenticated.body?.upstream ?? null,
			transportError: nativeHelloAuthenticated.transportError,
		};
		report.probes.nativeWriteBoundary = {
			status: nativeWriteWithoutOrigin.http === 403
				&& nativeWriteForeignOrigin.http === 403
				&& nativeWriteSameOrigin.http === 405
				&& nativeWriteSameOrigin.body?.error?.code === "method-not-allowed"
				? "verified" : "failed",
			via: "native-bff-gateway",
			allowWritesOption: opts.allowWrites,
			writeSeedingScope: "existing transparent /api probes only; never Native BFF",
			missingOriginHttp: nativeWriteWithoutOrigin.http,
			foreignOriginHttp: nativeWriteForeignOrigin.http,
			sameOriginHttp: nativeWriteSameOrigin.http,
			sameOriginAllow: nativeWriteSameOrigin.headers.allow ?? null,
			sameOriginErrorCode: nativeWriteSameOrigin.body?.error?.code ?? null,
		};
		report.probes.nativeSessions = {
			status: nativeSessionsUnauthenticated.http === 401 && nativeSessionsVerified(nativeList) ? "verified" : "failed",
			via: "native-bff-gateway",
			endpoint: `GET ${NATIVE_API_PREFIX}/sessions`,
			upstreamEndpoint: "session/list",
			unauthenticatedHttp: nativeSessionsUnauthenticated.http,
			...summarizeNativeSessions(nativeList),
		};

		const wrongOrigin = await requestTls(`${gatewayBase}/api/session/list`, {
			method: "POST",
			headers: { "content-type": "application/json", cookie: deviceCookie, origin: "https://evil.example" },
			body: JSON.stringify({ type: "client-request", rpcId: randomUUID(), method: "session/list", payload: { args: { _request: {} } } }),
			timeoutMs,
		});
		const missingCookie = await requestTls(`${gatewayBase}/api/session/list`, {
			method: "POST",
			headers: { "content-type": "application/json", origin: gatewayOrigin },
			body: JSON.stringify({ type: "client-request", rpcId: randomUUID(), method: "session/list", payload: { args: { _request: {} } } }),
			timeoutMs,
		});
		const listResult = await gatewayRpc({
			base: gatewayBase,
			cookie: deviceCookie,
			origin: gatewayOrigin,
			endpoint: "session/list",
			payload: { args: { _request: {} } },
			timeoutMs,
			sanitizer,
		});
		const statusAfterList = await gatewayAdminStatus({ gatewayBase, adminToken, origin: gatewayOrigin, timeoutMs, sanitizer });
		const itemKeys = Array.isArray(listResult.summary.value?.items) && listResult.summary.value.items[0] && typeof listResult.summary.value.items[0] === "object"
			? Object.keys(listResult.summary.value.items[0])
			: [];
		report.probes.sessionList = {
			status: listResult.classification,
			via: "gateway",
			endpoint: "session/list",
			method: "POST /api/session/list (via gateway)",
			attempts: [{
				wireName: "_request",
				status: listResult.classification,
				endpoint: "session/list",
				method: "POST /api/session/list",
				request: { payloadShape: "{args:{_request:{}}}", wireName: "_request" },
				response: listResult.summary,
			}],
			selectedWireName: listResult.classification === "verified" ? "_request" : null,
			response: listResult.summary,
			responseShape: {
				valueShape: describeShape(listResult.summary.value ?? null),
				topLevelKeys: listResult.summary.value && typeof listResult.summary.value === "object" ? Object.keys(listResult.summary.value) : [],
				itemKeys,
			},
			upstreamSessionAfterList: statusAfterList.upstreamSession,
		};
		const settingsDescribe = await gatewayRpc({
			base: gatewayBase,
			cookie: deviceCookie,
			origin: gatewayOrigin,
			endpoint: "settings/describe",
			payload: { args: {} },
			timeoutMs,
			sanitizer,
		});
		const settingsValue = settingsDescribe.response.envelope?.result?.ok === true
			? settingsDescribe.response.envelope.result.value : null;
		report.probes.settingsDescribe = {
			status: settingsDescribe.classification,
			via: "gateway",
			endpoint: "settings/describe",
			namespaceCount: Array.isArray(settingsValue?.namespaces) ? settingsValue.namespaces.length : null,
			writableType: typeof settingsValue?.writable,
			hasDocumentType: typeof settingsValue?.hasDocument,
			response: settingsDescribe.summary,
		};
		const nativeSettingsUnauthenticated = await nativeApiJson({
			base: gatewayBase, path: "/settings", timeoutMs, sanitizer,
		});
		const nativeSettingsDirectory = await nativeApiJson({
			base: gatewayBase, path: "/settings", cookie: deviceCookie, timeoutMs, sanitizer,
		});
		const nativeSettingsTarget = nativeSettingsDirectory.body?.namespaces?.find((namespace) => namespace?.autoGenerate === true);
		const nativeSettingsDetail = nativeSettingsTarget === undefined ? null : await nativeApiJson({
			base: gatewayBase, path: `/settings/${encodeURIComponent(nativeSettingsTarget.ns)}`, cookie: deviceCookie, timeoutMs, sanitizer,
		});
		const nativeSettingsFields = Array.isArray(nativeSettingsDetail?.body?.fields) ? nativeSettingsDetail.body.fields : [];
		report.probes.nativeHostSettings = {
			status: nativeSettingsUnauthenticated.http === 401 && nativeSettingsDirectory.http === 200
				&& nativeSettingsDirectory.body?.ok === true && nativeSettingsDirectory.body?.count === nativeSettingsDirectory.body?.namespaces?.length
				&& (nativeSettingsTarget === undefined || nativeSettingsDetail?.http === 200 && nativeSettingsDetail.body?.ns === nativeSettingsTarget.ns)
				&& nativeSettingsFields.every((field) => field?.kind !== "secret" && field?.kind !== "unsupported" || !Object.hasOwn(field, "value"))
				? "verified" : "failed",
			via: "native-bff-gateway",
			directoryEndpoint: `GET ${NATIVE_API_PREFIX}/settings`,
			detailEndpoint: `GET ${NATIVE_API_PREFIX}/settings/{ns}`,
			unauthenticatedHttp: nativeSettingsUnauthenticated.http,
			directoryHttp: nativeSettingsDirectory.http,
			namespaceCount: nativeSettingsDirectory.body?.count ?? null,
			autoGenerateCount: nativeSettingsDirectory.body?.namespaces?.filter((namespace) => namespace?.autoGenerate === true).length ?? null,
			hostWritable: nativeSettingsDirectory.body?.hostWritable ?? null,
			mutationsEnabled: nativeSettingsDirectory.body?.mutationsEnabled ?? null,
			selectedNamespace: nativeSettingsTarget?.ns ?? null,
			detailHttp: nativeSettingsDetail?.http ?? null,
			fieldCount: nativeSettingsFields.length,
			fieldKinds: nativeSettingsFields.map((field) => field?.kind ?? "unknown"),
			secretValuesProjected: nativeSettingsFields.some((field) => field?.kind === "secret" && Object.hasOwn(field, "value")),
			unsupportedValuesProjected: nativeSettingsFields.some((field) => field?.kind === "unsupported" && Object.hasOwn(field, "value")),
			nativeWriteUsed: false,
		};
		report.probes.auth = {
			status: report.probes.gatewayPairing.status === "verified"
				&& report.probes.gatewayLaunchTokenSession.status === "verified"
				&& listResult.classification === "verified"
				? "verified"
				: "failed",
			launchTokenObtained: report.boot.host.launchTokenObtained,
			usedFlow: "gateway-pairing+root-launch-token-session",
			gatewayPairing: report.probes.gatewayPairing,
			gatewayLaunchTokenSession: report.probes.gatewayLaunchTokenSession,
			upstreamSessionAfterList: statusAfterList.upstreamSession,
		};
		report.probes.gatewayOriginGate = {
			status: wrongOrigin.status === 403 && missingCookie.status === 401 && listResult.classification === "verified" ? "verified" : "failed",
			wrongOriginHttp: wrongOrigin.status,
			missingCookieHttp: missingCookie.status,
			sameOriginRpcStatus: listResult.classification,
			sameOriginRpcHttp: listResult.response.http,
			originUsed: "https://127.0.0.1:<gateway-port>",
		};

		const muxRead = await probeGatewayMuxEvents({
			gatewayPort,
			cookie: deviceCookie,
			origin: gatewayOrigin,
			WebSocket,
			sanitizer,
			frames,
			opts,
			probeName: "gateway.muxEvents",
		});
		report.probes.muxCapture = muxRead.muxCapture;
		report.probes.eventsReady = muxRead.eventsReady;

		let lifecycleUnary;
		try {
			lifecycleUnary = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "session/list",
				payload: { args: { _request: {} } },
				timeoutMs,
				sanitizer,
			});
		} catch (error) {
			lifecycleUnary = {
				classification: "failed",
				response: { http: 0, isJson: false, transportError: sanitizeErrorText(sanitizer, error) },
				summary: {},
			};
		}
		const muxAfterClose = WebSocket
			? await probeGatewayMuxEvents({
				gatewayPort,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				WebSocket,
				sanitizer,
				frames,
				opts: { ...opts, captureMs: Math.min(opts.captureMs, 600) },
				probeName: "gateway.muxAfterClose",
			})
			: { muxCapture: { status: "failed", error: "ws client unavailable" }, eventsReady: { status: "failed" } };
		const statusAfterMux = await gatewayAdminStatus({ gatewayBase, adminToken, origin: gatewayOrigin, timeoutMs, sanitizer });
		const gatewayPersists = lifecycleUnary.classification === "verified"
			&& muxAfterClose.muxCapture.upgradeStatus === 101
			&& muxAfterClose.eventsReady.status === "verified";
		report.probes.gatewayMuxCookieLifecycle = {
			status: lifecycleUnary.response.http > 0 && muxAfterClose.muxCapture.opened ? "verified" : "unknown",
			via: "gateway",
			upstreamCookieSource: "root GET /?token=... via Gateway UpstreamSession (NOT /connect API-peer)",
			unaryAfterMuxClose: {
				http: lifecycleUnary.response.http,
				envelopeType: lifecycleUnary.summary.envelopeType ?? null,
				resultOk: lifecycleUnary.summary.resultOk ?? null,
				errorCode: lifecycleUnary.summary.error?.code ?? null,
				status: lifecycleUnary.classification,
			},
			secondMuxAfterMuxClose: {
				upgradeStatus: muxAfterClose.muxCapture.upgradeStatus ?? null,
				opened: muxAfterClose.muxCapture.opened ?? false,
				framesRecorded: muxAfterClose.muxCapture.framesRecorded ?? 0,
				eventsReadyStatus: muxAfterClose.eventsReady.status,
				frames: muxAfterClose.muxCapture.observedFrameShapes ?? [],
			},
			upstreamSessionStateAfterMuxClose: statusAfterMux.upstreamSession,
			gatewayCookiePersistsAfterMuxClose: gatewayPersists,
		};

		if (WebSocket) {
			report.probes.directApiPeerControl = await probeDirectApiPeerControl({
				hostPort: host.port,
				hostLaunchToken: host.launchToken,
				gatewayBase,
				deviceCookie,
				gatewayOrigin,
				timeoutMs,
				sanitizer,
				WebSocket,
			});
		} else {
			report.probes.directApiPeerControl = { status: "unknown", reason: "ws client unavailable" };
		}

		let sessionId = opts.sessionId;
		let pendingApproval = null;
		if (opts.allowWrites && report.probes.auth.status === "verified") {
			const create = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "session/create",
				payload: { args: { request: { cwd: workspace } } },
				timeoutMs,
				sanitizer,
			});
			const value = create.response.envelope?.result?.ok === true ? create.response.envelope.result.value : null;
			const createdId = typeof value?.sessionId === "string" && value.sessionId.length > 0 ? value.sessionId : null;
			if (createdId) sessionId = createdId;
			report.probes.sessionCreate = {
				...create,
				status: create.classification,
				via: "gateway",
				endpoint: "session/create",
				method: "POST /api/session/create (via gateway)",
				request: { payloadShape: "{args:{request:{cwd}}}", cwd: "<TEMP_WORKSPACE>" },
				response: create.summary,
				sessionIdCreated: createdId !== null,
				sessionIdHash: createdId ? `sha256:${shortHash(createdId)}` : null,
			};
			if (createdId) {
				const listAfter = await gatewayRpc({
					base: gatewayBase,
					cookie: deviceCookie,
					origin: gatewayOrigin,
					endpoint: "session/list",
					payload: { args: { _request: {} } },
					timeoutMs,
					sanitizer,
				});
				const items = Array.isArray(listAfter.summary.value?.items) ? listAfter.summary.value.items : [];
				report.probes.sessionListAfterCreate = {
					status: listAfter.classification,
					via: "gateway",
					endpoint: "session/list",
					response: listAfter.summary,
					itemsCount: items.length,
					itemKeys: items[0] && typeof items[0] === "object" ? Object.keys(items[0]) : [],
					valueShape: describeShape(listAfter.summary.value ?? null),
				};
			} else {
				report.probes.sessionListAfterCreate = {
					status: "skipped-no-session",
					via: "gateway",
					endpoint: "session/list",
					reason: "session/create did not return a sessionId",
				};
			}
		} else if (opts.allowWrites) {
			report.probes.sessionCreate = {
				status: "skipped-auth-unavailable",
				via: "gateway",
				endpoint: "session/create",
				reason: "gateway auth/pairing/launch-token did not verify",
			};
			report.probes.sessionListAfterCreate = {
				status: "skipped-auth-unavailable",
				via: "gateway",
				endpoint: "session/list",
			};
		} else {
			report.probes.sessionCreate = {
				status: "skipped-requires-allow-writes",
				via: "gateway",
				endpoint: "session/create",
				reason: "would create a session; pass --allow-writes explicitly",
			};
			report.probes.sessionListAfterCreate = {
				status: "skipped-requires-allow-writes",
				via: "gateway",
				endpoint: "session/list",
				reason: "no created session to list; default read-only",
			};
		}

		if (sessionId) {
			const listed = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "workspaceFiles/list",
				payload: { args: { workspaceFileScopeId: sessionId, location: { path: workspace } } },
				timeoutMs,
				sanitizer,
			});
			const listValue = listed.response.envelope?.result?.ok === true ? listed.response.envelope.result.value : null;
			const listEntries = Array.isArray(listValue?.entries) ? listValue.entries : [];
			const filePresent = listEntries.some((entry) => entry?.name === WORKSPACE_FILE_NAME && entry?.type === "file");
			const filePath = join(workspace, WORKSPACE_FILE_NAME);
			const read = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "workspaceFiles/readBytes",
				payload: { args: {
					workspaceFileScopeId: sessionId,
					location: { path: filePath },
					options: { range: { offset: 0, length: WORKSPACE_FILE_BYTES.length } },
				} },
				timeoutMs,
				sanitizer,
			});
			const readValue = read.response.envelope?.result?.ok === true ? read.response.envelope.result.value : null;
			const multipartPart = read.response.multipart?.parts?.[0] ?? null;
			const expectedHash = createHash("sha256").update(WORKSPACE_FILE_BYTES).digest("hex");
			report.probes.workspaceFiles = {
				status: listed.classification === "verified" && filePresent && read.classification === "verified"
					&& readValue?.bytes === WORKSPACE_FILE_BYTES.length && readValue?.offset === 0 && readValue?.eof === true
					&& multipartPart?.bytes === WORKSPACE_FILE_BYTES.length && multipartPart?.sha256 === expectedHash ? "verified" : "failed",
				via: "gateway",
				listEndpoint: "workspaceFiles/list",
				readEndpoint: "workspaceFiles/readBytes",
				requestScope: "created isolated Session and fixed temporary binary file",
				listClassification: listed.classification,
				readClassification: read.classification,
				filePresent,
				entryCount: listEntries.length,
				readHttp: read.response.http,
				readErrorCode: read.summary.error?.code ?? null,
				absolutePathMatches: readValue?.absolutePath === filePath,
				versionPresent: typeof readValue?.version === "string" && readValue.version.length > 0,
				reportedBytes: readValue?.bytes ?? null,
				offset: readValue?.offset ?? null,
				eof: readValue?.eof ?? null,
				dataShape: multipartPart === null ? describeShape(readValue?.data ?? null) : {
					wire: "multipart/form-data",
					placeholder: describeShape(readValue?.data ?? null),
					partBytes: multipartPart.bytes,
					partSha256Matches: multipartPart.sha256 === expectedHash,
				},
			};
			const nativeListing = await nativeApiJson({
				base: gatewayBase,
				path: `/sessions/${encodeURIComponent(sessionId)}/files`,
				cookie: deviceCookie,
				timeoutMs,
				sanitizer,
			});
			const nativeFileRoute = `${gatewayBase}${NATIVE_API_PREFIX}/sessions/${encodeURIComponent(sessionId)}/file?path=${encodeURIComponent(filePath)}`;
			const nativeRead = await requestTls(`${nativeFileRoute}&offset=0&length=${WORKSPACE_FILE_BYTES.length}`, {
				headers: { cookie: deviceCookie, accept: "application/octet-stream" }, timeoutMs,
			});
			const nativeTail = await requestTls(`${nativeFileRoute}&offset=7&length=4`, {
				headers: { cookie: deviceCookie, accept: "application/octet-stream" }, timeoutMs,
			});
			report.probes.nativeWorkspaceFiles = {
				status: nativeListing.http === 200 && nativeListing.body?.ok === true && nativeListing.body?.path === workspace
					&& nativeListing.body?.entries?.some((entry) => entry?.name === WORKSPACE_FILE_NAME && entry?.size === WORKSPACE_FILE_BYTES.length)
					&& nativeRead.status === 200 && nativeRead.raw.equals(WORKSPACE_FILE_BYTES)
					&& nativeRead.headers["x-native-file-offset"] === "0" && nativeRead.headers["x-native-file-size"] === String(WORKSPACE_FILE_BYTES.length)
					&& nativeRead.headers["x-native-file-eof"] === "true" && typeof nativeRead.headers["x-native-file-version"] === "string"
					&& nativeTail.status === 200 && nativeTail.raw.equals(WORKSPACE_FILE_BYTES.subarray(7, 11))
					&& nativeTail.headers["x-native-file-version"] === nativeRead.headers["x-native-file-version"] ? "verified" : "failed",
				via: "native-bff-gateway",
				listEndpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/files`,
				readEndpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/file`,
				listHttp: nativeListing.http,
				rootPathMatches: nativeListing.body?.path === workspace,
				filePresent: nativeListing.body?.entries?.some((entry) => entry?.name === WORKSPACE_FILE_NAME) === true,
				readHttp: nativeRead.status,
				tailHttp: nativeTail.status,
				fullBytesMatch: nativeRead.raw.equals(WORKSPACE_FILE_BYTES),
				tailBytesMatch: nativeTail.raw.equals(WORKSPACE_FILE_BYTES.subarray(7, 11)),
				versionStableAcrossChunks: nativeTail.headers["x-native-file-version"] === nativeRead.headers["x-native-file-version"],
				contentType: nativeRead.headers["content-type"] ?? null,
				errorCode: nativeListing.body?.error?.code ?? null,
				nativeWriteUsed: false,
			};
		} else {
			report.probes.workspaceFiles = {
				status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
				via: "gateway",
				listEndpoint: "workspaceFiles/list",
				readEndpoint: "workspaceFiles/readBytes",
			};
			report.probes.nativeWorkspaceFiles = {
				status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
				via: "native-bff-gateway",
				listEndpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/files`,
				readEndpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/file`,
				nativeWriteUsed: false,
			};
		}

		if (sessionId && WebSocket) {
			report.probes.sessionFollow = await probeGatewaySessionFollow({
				gatewayPort,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				WebSocket,
				sanitizer,
				frames,
				opts,
				sessionId,
			});
		} else {
			report.probes.sessionFollow = {
				status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
				via: "gateway",
				endpoint: "session/follow",
				reason: sessionId ? "ws WebSocket 客户端不可用" : "no sessionId from session/create or --session-id",
			};
		}

		if (sessionId) {
			const snapshotPath = `/sessions/${encodeURIComponent(sessionId)}/snapshot`;
			const unauthenticated = await nativeApiJson({
				base: gatewayBase, path: snapshotPath, timeoutMs, sanitizer,
			});
			const snapshot = await nativeApiJson({
				base: gatewayBase, path: snapshotPath, cookie: deviceCookie, timeoutMs, sanitizer,
			});
			report.probes.nativeSessionSnapshot = {
				status: unauthenticated.http === 401 && nativeSnapshotVerified(snapshot, sessionId) ? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/snapshot`,
				upstreamEndpoint: "session/follow first snapshot via /api/remote.mux",
				unauthenticatedHttp: unauthenticated.http,
				sessionIdMatches: snapshot.body?.sessionId === sessionId,
				...summarizeNativeSnapshot(snapshot),
				nativeWriteUsed: false,
			};
			const events = await nativeApiSseOpening({
				base: gatewayBase,
				path: `/sessions/${encodeURIComponent(sessionId)}/events`,
				cookie: deviceCookie,
				timeoutMs,
				sanitizer,
			});
			report.probes.nativeSessionEvents = {
				status: nativeSnapshotVerified(events, sessionId) ? "verified" : "failed",
				via: "native-bff-sse",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/events`,
				upstreamEndpoint: "session/follow + $events on one remote.mux",
				sessionIdMatches: events.body?.sessionId === sessionId,
				...summarizeNativeSnapshot(events),
				eventResumeClaimed: false,
			};
		} else {
			report.probes.nativeSessionSnapshot = {
				status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/snapshot`,
				reason: "no sessionId from session/create or --session-id",
				nativeWriteUsed: false,
			};
			report.probes.nativeSessionEvents = {
				status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
				via: "native-bff-sse",
				reason: "no sessionId from session/create or --session-id",
				eventResumeClaimed: false,
			};
		}

		if (opts.allowWrites && WebSocket && sessionId) {
			const prompted = await probeGatewayPrompt({
				gatewayBase,
				gatewayPort,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				WebSocket,
				sanitizer,
				frames,
				opts,
				sessionId,
			});
			report.probes.sessionPrompt = prompted.report;
			pendingApproval = prompted.pendingApproval;

			// Native BFF raw upload -> Host staged receipt -> attachment prompt on the same real Session.
			const nativeAttachmentName = "native-host-probe.txt";
			const nativeAttachmentBytes = Buffer.from("Native BFF file attachment probe\n", "utf8");
			const nativeUpload = await nativeApiUpload({
				base: gatewayBase,
				sessionId,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				name: nativeAttachmentName,
				bytes: nativeAttachmentBytes,
				timeoutMs,
				sanitizer,
			});
			const nativeReceiptId = typeof nativeUpload.body?.receiptId === "string" ? nativeUpload.body.receiptId : null;
			report.probes.nativeAttachmentUpload = {
				status: nativeUpload.http === 200 && nativeUpload.body?.ok === true
					&& nativeUpload.body?.apiVersion === "v1" && nativeUpload.body?.sessionId === sessionId
					&& nativeReceiptId !== null && nativeUpload.body?.kind === "file"
					&& typeof nativeUpload.body?.attachmentId === "string"
					&& nativeUpload.body?.name === nativeAttachmentName && nativeUpload.body?.bytes === nativeAttachmentBytes.length
					? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `POST ${NATIVE_API_PREFIX}/sessions/{id}/attachments`,
				upstreamEndpoint: "POST /api/session/uploadFileBinary raw bytes",
				http: nativeUpload.http,
				sessionIdMatches: nativeUpload.body?.sessionId === sessionId,
				kind: nativeUpload.body?.kind ?? null,
				receiptIdPresent: nativeReceiptId !== null,
				attachmentIdPresent: typeof nativeUpload.body?.attachmentId === "string",
				nameMatches: nativeUpload.body?.name === nativeAttachmentName,
				bytesMatch: nativeUpload.body?.bytes === nativeAttachmentBytes.length,
				errorCode: nativeUpload.body?.error?.code ?? null,
				transportError: nativeUpload.transportError,
				nativeWriteUsed: true,
			};

			const nativePngBytes = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "android", "app", "src", "main", "res", "mipmap-mdpi", "ic_launcher.png"));
			const nativeImageUpload = await nativeApiUpload({
				base: gatewayBase,
				sessionId,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				name: "native-host-probe.png",
				bytes: nativePngBytes,
				mediaType: "image/png",
				timeoutMs,
				sanitizer,
			});
			const nativeImageRef = nativeImageUpload.body?.kind === "image" && typeof nativeImageUpload.body?.attachmentId === "string"
				&& typeof nativeImageUpload.body?.mediaType === "string" && Number.isSafeInteger(nativeImageUpload.body?.bytes)
				&& Number.isSafeInteger(nativeImageUpload.body?.width) && Number.isSafeInteger(nativeImageUpload.body?.height)
				? nativeImageUpload.body : null;
			const nativeImageDownload = nativeImageRef === null ? null : await nativeApiImage({
				base: gatewayBase,
				sessionId,
				cookie: deviceCookie,
				attachment: nativeImageRef,
				timeoutMs,
				sanitizer,
			});
			report.probes.nativeImageDownload = {
				status: nativeImageRef !== null && nativeImageDownload?.http === 200
					&& nativeImageDownload.bytes.length === nativeImageRef.bytes
					&& nativeImageDownload.headers["content-type"] === nativeImageRef.mediaType ? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/image`,
				upstreamEndpoint: "session/attachment verified image bytes",
				uploadHttp: nativeImageUpload.http,
				uploadKind: nativeImageUpload.body?.kind ?? null,
				imageReferenceValid: nativeImageRef !== null,
				downloadHttp: nativeImageDownload?.http ?? null,
				bytesMatch: nativeImageRef !== null && nativeImageDownload?.bytes.length === nativeImageRef.bytes,
				contentTypeMatches: nativeImageRef !== null && nativeImageDownload?.headers["content-type"] === nativeImageRef.mediaType,
				cacheControl: nativeImageDownload?.headers["cache-control"] ?? null,
				errorCode: nativeImageUpload.body?.error?.code ?? nativeImageDownload?.errorBody?.error?.code ?? null,
				transportError: nativeImageUpload.transportError ?? nativeImageDownload?.transportError ?? null,
				nativeWriteUsed: true,
			};

			const directDirectories = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "directoryPicker/list",
				payload: { args: { path: workspace } },
				timeoutMs,
				sanitizer,
			});
			const nativeDirectories = await nativeApiJson({
				base: gatewayBase,
				path: `/directories?path=${encodeURIComponent(workspace)}`,
				cookie: deviceCookie,
				timeoutMs,
				sanitizer,
			});
			report.probes.nativeDirectoryBrowser = {
				status: nativeDirectories.http === 200 && nativeDirectories.body?.ok === true
					&& nativeDirectories.body?.apiVersion === "v1" && nativeDirectories.body?.path === workspace
					&& typeof nativeDirectories.body?.home === "string" && Array.isArray(nativeDirectories.body?.crumbs)
					&& Array.isArray(nativeDirectories.body?.entries) && nativeDirectories.body.entries.length <= 500
					&& typeof nativeDirectories.body?.truncated === "boolean" ? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/directories?path=<TEMP_WORKSPACE>`,
				upstreamEndpoint: "directoryPicker/list direct path argument",
				upstreamStatus: directDirectories.classification,
				upstreamErrorCode: directDirectories.summary.error?.code ?? null,
				http: nativeDirectories.http,
				pathMatches: nativeDirectories.body?.path === workspace,
				homePresent: typeof nativeDirectories.body?.home === "string" && nativeDirectories.body.home.length > 0,
				crumbsCount: Array.isArray(nativeDirectories.body?.crumbs) ? nativeDirectories.body.crumbs.length : null,
				entriesCount: Array.isArray(nativeDirectories.body?.entries) ? nativeDirectories.body.entries.length : null,
				entriesWithinLimit: Array.isArray(nativeDirectories.body?.entries) && nativeDirectories.body.entries.length <= 500,
				truncatedType: typeof nativeDirectories.body?.truncated,
				errorCode: nativeDirectories.body?.error?.code ?? null,
				nativeWriteUsed: false,
			};

			// Native BFF 自身写端点只在同一显式 --allow-writes 隔离运行开启。
			// 这里验证真实 Host inbox/cancel admission，不宣称模型回合成功。
			const nativeRequestId = randomUUID();
			const nativePrompt = await nativeApiJson({
				base: gatewayBase,
				path: `/sessions/${encodeURIComponent(sessionId)}/prompts`,
				method: "POST",
				cookie: deviceCookie,
				origin: gatewayOrigin,
				body: {
					clientRequestId: nativeRequestId, text: "Native BFF admission probe", mode: "queue",
					...(nativeReceiptId === null ? {} : { attachments: [{ receiptId: nativeReceiptId }] }),
				},
				timeoutMs,
				sanitizer,
			});
			// 标题由上面的既有显式写探针产生（无真实模型凭据，只走 fallback title）。
			// 这里只做两次读：直接 RPC 作为上游对照，Native BFF 验证白名单 title 投影。
			const listAfterPrompt = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "session/list",
				payload: { args: { _request: {} } },
				timeoutMs,
				sanitizer,
			});
			const nativeAfterPrompt = await nativeApiJson({
				base: gatewayBase,
				path: "/sessions",
				cookie: deviceCookie,
				timeoutMs,
				sanitizer,
			});
			const upstreamItems = Array.isArray(listAfterPrompt.response.envelope?.result?.value?.items)
				? listAfterPrompt.response.envelope.result.value.items
				: [];
			const upstreamItem = upstreamItems.find((item) => item?.sessionId === sessionId);
			const nativeItem = nativeSessionItems(nativeAfterPrompt).find((item) => item?.id === sessionId);
			const upstreamTitle = upstreamItem?.projections?.values?.title;
			const upstreamTitleProjectable = typeof upstreamTitle === "string"
				&& upstreamTitle.length > 0
				&& upstreamTitle.length <= NATIVE_TITLE_MAX_LENGTH;
			const titleMatchesUpstream = upstreamTitleProjectable && nativeItem?.title === upstreamTitle;
			const nativeAfterPromptSummary = summarizeNativeSessions(nativeAfterPrompt);
			report.probes.nativeSessionsAfterPrompt = {
				status: listAfterPrompt.classification === "verified"
					&& nativeSessionsVerified(nativeAfterPrompt)
					&& upstreamItem !== undefined
					&& nativeItem !== undefined
					&& titleMatchesUpstream
					? "verified" : "failed",
				via: "native-bff-gateway+direct-read-control",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions`,
				upstreamEndpoint: "session/list",
				upstreamRpcStatus: listAfterPrompt.classification,
				...nativeAfterPromptSummary,
				createdSessionPresent: nativeItem !== undefined,
				title: {
					source: "projections.values.title",
					upstreamType: jsonValueType(upstreamTitle),
					nativeType: Object.hasOwn(nativeItem ?? {}, "title") ? jsonValueType(nativeItem.title) : "absent",
					nonEmpty: typeof upstreamTitle === "string" && upstreamTitle.length > 0,
					withinNativeLimit: typeof upstreamTitle === "string" && upstreamTitle.length <= NATIVE_TITLE_MAX_LENGTH,
					matchesUpstream: titleMatchesUpstream,
					nativeLength: typeof nativeItem?.title === "string" ? nativeItem.title.length : null,
				},
				projectionsExposed: Object.hasOwn(nativeItem ?? {}, "projections"),
				nativeWriteUsed: false,
			};
			let nativeSnapshotAfterPrompt = null;
			let snapshotItems = [];
			let userPromptObserved = false;
			let nativePromptRequestIdObserved = false;
			let nativeAttachmentObserved = false;
			const nativeObservationDeadline = Date.now() + opts.promptWaitMs;
			do {
				nativeSnapshotAfterPrompt = await nativeApiJson({
					base: gatewayBase,
					path: `/sessions/${encodeURIComponent(sessionId)}/snapshot`,
					cookie: deviceCookie,
					timeoutMs,
					sanitizer,
				});
				snapshotItems = nativeSnapshotItems(nativeSnapshotAfterPrompt);
				userPromptObserved = snapshotItems.some((item) => item?.role === "user" && item?.text === PROMPT_TEXT);
				const nativeUserEntry = snapshotItems.find((item) => item?.role === "user" && item?.requestId === nativeRequestId);
				nativePromptRequestIdObserved = nativeUserEntry?.text === "Native BFF admission probe";
				nativeAttachmentObserved = Array.isArray(nativeUserEntry?.attachments) && nativeUserEntry.attachments.some((attachment) =>
					attachment?.kind === "file" && attachment?.name === nativeAttachmentName && attachment?.bytes === nativeAttachmentBytes.length
					&& typeof attachment?.attachmentId === "string");
				if (userPromptObserved && nativePromptRequestIdObserved && nativeAttachmentObserved) break;
				await delay(200);
			} while (Date.now() < nativeObservationDeadline);
			report.probes.nativeSessionSnapshotAfterPrompt = {
				status: nativeSnapshotVerified(nativeSnapshotAfterPrompt, sessionId) && userPromptObserved
					&& nativePromptRequestIdObserved && nativeAttachmentObserved ? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/snapshot`,
				upstreamEndpoint: "session/follow first snapshot via /api/remote.mux",
				sessionIdMatches: nativeSnapshotAfterPrompt.body?.sessionId === sessionId,
				...summarizeNativeSnapshot(nativeSnapshotAfterPrompt),
				userPromptObserved,
				nativePromptRequestIdObserved,
				nativeAttachmentObserved,
				liveModelTurnClaimed: false,
				nativeWriteUsed: false,
			};
			// Cancel only after the accepted Native prompt has had a read-only observation window.
			const nativeCancel = await nativeApiJson({
				base: gatewayBase,
				path: `/sessions/${encodeURIComponent(sessionId)}/cancel`,
				method: "POST",
				cookie: deviceCookie,
				origin: gatewayOrigin,
				body: {},
				timeoutMs,
				sanitizer,
			});
			report.probes.nativeSessionWrites = {
				status: report.probes.nativeAttachmentUpload.status === "verified"
					&& nativeReceiptId !== null && nativePrompt.http === 200 && nativePrompt.body?.ok === true
					&& nativePrompt.body?.accepted === true && nativePrompt.body?.sessionId === sessionId
					&& nativePrompt.body?.requestId === nativeRequestId
					&& nativeCancel.http === 200 && nativeCancel.body?.accepted === true
					&& nativeCancel.body?.sessionId === sessionId ? "verified" : "failed",
				via: "native-bff-gateway",
				prompt: {
					http: nativePrompt.http,
					ok: nativePrompt.body?.ok === true,
					accepted: nativePrompt.body?.accepted === true,
					sessionIdMatches: nativePrompt.body?.sessionId === sessionId,
					requestIdMatches: nativePrompt.body?.requestId === nativeRequestId,
					errorCode: nativePrompt.body?.error?.code ?? null,
				},
				cancel: {
					http: nativeCancel.http,
					ok: nativeCancel.body?.ok === true,
					accepted: nativeCancel.body?.accepted === true,
					sessionIdMatches: nativeCancel.body?.sessionId === sessionId,
					errorCode: nativeCancel.body?.error?.code ?? null,
				},
				liveModelTurnClaimed: false,
				nativeWriteUsed: true,
			};
			if (pendingApproval) {
				const answer = await gatewayRpc({
					base: gatewayBase,
					cookie: deviceCookie,
					origin: gatewayOrigin,
					endpoint: "$events/result",
					payload: {
						args: {
							clientId: pendingApproval.clientId,
							eventId: pendingApproval.eventId,
							outcome: { kind: "result", value: opts.approvalOutcome },
						},
					},
					timeoutMs,
					sanitizer,
				});
				report.probes.approvalResponse = {
					...answer,
					status: answer.classification === "verified" ? "rpc-accepted" : answer.classification,
					via: "gateway",
					endpoint: "$events/result",
					request: {
						payloadShape: "{args:{clientId,eventId,outcome:{kind:'result',value}}}",
						clientIdHash: `sha256:${shortHash(pendingApproval.clientId)}`,
						eventIdHash: `sha256:${shortHash(pendingApproval.eventId)}`,
						outcome: { kind: "result", value: opts.approvalOutcome },
					},
					response: answer.summary,
					closureObserved: false,
				};
			} else {
				report.probes.approvalResponse = {
					status: "skipped-no-pending-waterfall",
					via: "gateway",
					endpoint: "$events/result",
					reason: "no approval/request waterfall frame observed during the capture window",
				};
			}
			const cancel = await gatewayRpc({
				base: gatewayBase,
				cookie: deviceCookie,
				origin: gatewayOrigin,
				endpoint: "session/cancel",
				payload: { args: { request: { sessionId } } },
				timeoutMs,
				sanitizer,
			});
			report.probes.sessionCancel = {
				...cancel,
				status: cancel.classification,
				via: "gateway",
				endpoint: "session/cancel",
				method: "POST /api/session/cancel (via gateway)",
				request: { payloadShape: "{args:{request:{sessionId}}}", sessionIdHash: `sha256:${shortHash(sessionId)}` },
				response: cancel.summary,
			};
		} else {
			const skippedStatus = opts.allowWrites && !sessionId ? "skipped-no-session" : "skipped-requires-allow-writes";
			const reason = opts.allowWrites
				? (!sessionId ? "no sessionId available in isolated host" : "ws WebSocket 客户端不可用")
				: "requires --allow-writes";
			report.probes.sessionPrompt = { status: skippedStatus, via: "gateway", endpoint: "session/prompt", reason };
			report.probes.approvalResponse = { status: skippedStatus, via: "gateway", endpoint: "$events/result", reason };
			report.probes.sessionCancel = { status: skippedStatus, via: "gateway", endpoint: "session/cancel", reason };
			report.probes.nativeAttachmentUpload = {
				status: skippedStatus, via: "native-bff-gateway", reason, nativeWriteUsed: false,
			};
			report.probes.nativeImageDownload = {
				status: skippedStatus, via: "native-bff-gateway", reason, nativeWriteUsed: false,
			};
			report.probes.nativeDirectoryBrowser = {
				status: skippedStatus, via: "native-bff-gateway", reason, nativeWriteUsed: false,
			};
			report.probes.nativeSessionWrites = {
				status: skippedStatus,
				via: "native-bff-gateway",
				reason,
				liveModelTurnClaimed: false,
				nativeWriteUsed: false,
			};
			report.probes.nativeSessionsAfterPrompt = {
				status: skippedStatus,
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions`,
				reason: "no explicitly seeded title; Native BFF write endpoints were not used",
			};
			report.probes.nativeSessionSnapshotAfterPrompt = {
				status: skippedStatus,
				via: "native-bff-gateway",
				endpoint: `GET ${NATIVE_API_PREFIX}/sessions/{id}/snapshot`,
				reason: "no prompt-seeded user timeline; Native BFF write endpoints were not used",
				liveModelTurnClaimed: false,
				nativeWriteUsed: false,
			};
		}
		const nativeBooleanSetting = opts.allowWrites && nativeSettingsTarget !== undefined
			? nativeSettingsFields.find((field) => field?.kind === "boolean" && typeof field?.value === "boolean") : undefined;
		if (nativeBooleanSetting !== undefined) {
			const originalRevision = nativeSettingsDetail.body.revision;
			const mutationBody = {
				path: nativeBooleanSetting.path,
				value: !nativeBooleanSetting.value,
				expectedRevision: originalRevision,
			};
			const mutation = await nativeApiJson({
				base: gatewayBase, path: `/settings/${encodeURIComponent(nativeSettingsTarget.ns)}`, method: "POST",
				cookie: deviceCookie, origin: gatewayOrigin, body: mutationBody, timeoutMs, sanitizer,
			});
			const stale = mutation.http === 200 ? await nativeApiJson({
				base: gatewayBase, path: `/settings/${encodeURIComponent(nativeSettingsTarget.ns)}`, method: "POST",
				cookie: deviceCookie, origin: gatewayOrigin, body: mutationBody, timeoutMs, sanitizer,
			}) : null;
			const restore = mutation.http === 200 ? await nativeApiJson({
				base: gatewayBase, path: `/settings/${encodeURIComponent(nativeSettingsTarget.ns)}`, method: "POST",
				cookie: deviceCookie, origin: gatewayOrigin,
				body: { path: nativeBooleanSetting.path, value: nativeBooleanSetting.value, expectedRevision: mutation.body?.revision },
				timeoutMs, sanitizer,
			}) : null;
			const restoredField = restore?.body?.fields?.find((field) => JSON.stringify(field?.path) === JSON.stringify(nativeBooleanSetting.path));
			report.probes.nativeHostSettingsMutation = {
				status: mutation.http === 200 && mutation.body?.revision > originalRevision
					&& stale?.http === 409 && stale.body?.error?.code === "settings-conflict"
					&& restore?.http === 200 && restore.body?.revision > mutation.body?.revision
					&& restoredField?.value === nativeBooleanSetting.value ? "verified" : "failed",
				via: "native-bff-gateway",
				endpoint: `POST ${NATIVE_API_PREFIX}/settings/{ns}`,
				namespace: nativeSettingsTarget.ns,
				fieldKind: "boolean",
				initialRevision: originalRevision,
				mutationHttp: mutation.http,
				mutatedRevision: mutation.body?.revision ?? null,
				staleHttp: stale?.http ?? null,
				staleErrorCode: stale?.body?.error?.code ?? null,
				restoreHttp: restore?.http ?? null,
				restoredRevision: restore?.body?.revision ?? null,
				originalValueRestored: restoredField?.value === nativeBooleanSetting.value,
				nativeWriteUsed: true,
			};
		} else {
			report.probes.nativeHostSettingsMutation = {
				status: "skipped-requires-allow-writes-and-boolean-setting",
				via: "native-bff-gateway",
				endpoint: `POST ${NATIVE_API_PREFIX}/settings/{ns}`,
				nativeWriteUsed: false,
			};
		}
	} catch (error) {
		report.error = sanitizer.redactString(String(error?.stack ?? error?.message ?? error)).slice(0, 1500);
	} finally {
		report.finishedAt = new Date().toISOString();
		report.capabilityGaps = buildCapabilityGaps(report.probes ?? {}, opts);
		report.facts = buildFacts(report);
		report.frameCount = frames.length;
		if (gateway) {
			try {
				await gateway.stop();
			} catch (error) {
				report.gatewayStopError = sanitizer.redactString(String(error?.message ?? error)).slice(0, 300);
			}
		}
		if (host) {
			try {
				await host.dispose();
			} catch (error) {
				report.hostStopError = sanitizer.redactString(String(error?.message ?? error)).slice(0, 300);
			}
		}
		try {
			await writeFile(join(outDir, "report.json"), `${JSON.stringify(report, null, 2)}\n`, "utf8");
			await writeFile(join(outDir, "facts.json"), `${JSON.stringify(report.facts, null, 2)}\n`, "utf8");
			await writeFile(join(outDir, "frames.jsonl"), `${frames.map((frame) => JSON.stringify(frame)).join("\n")}${frames.length > 0 ? "\n" : ""}`, "utf8");
		} catch (error) {
			console.error(`写入输出失败：${String(error?.message ?? error)}`);
			process.exitCode = 1;
		}
		if (!opts.keepTemp) {
			try {
				const resolvedTemp = resolve(tempRoot);
				const resolvedBase = resolve(tempBase);
				const rel = relative(resolvedBase, resolvedTemp);
				if (
					rel.length > 0
					&& !rel.startsWith("..")
					&& !isAbsolute(rel)
					&& !rel.includes(sep)
					&& basename(resolvedTemp).startsWith("native-p0-gateway-run-")
				) {
					await rm(resolvedTemp, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
				}
			} catch (error) {
				report.cleanupError = sanitizer.redactString(String(error?.message ?? error)).slice(0, 300);
			}
		}
	}
	return report;
}

function readRepoVersion() {
	try {
		return JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "package.json"), "utf8")).version ?? null;
	} catch {
		return null;
	}
}

async function main() {
	let opts;
	try {
		opts = parseArgs(process.argv.slice(2));
	} catch (error) {
		console.error(String(error?.message ?? error));
		console.error(USAGE);
		process.exit(2);
	}
	const report = await runGatewayIntegration(opts);
	if (!process.exitCode) {
		const statuses = Object.fromEntries(Object.entries(report.probes).map(([name, probe]) => [name, probe?.status ?? "missing"]));
		console.log(`native-p0 gateway probe: host=${report.host.flavor} hostPort=${report.isolation.hostRandomPort ?? "n/a"} gatewayPort=${report.gateway.actualPort ?? "n/a"} allowWrites=${String(opts.allowWrites)}`);
		console.log(`probe statuses: ${JSON.stringify(statuses)}`);
		if (report.capabilityGaps.length > 0) {
			console.log(`capability gaps: ${report.capabilityGaps.map((gap) => `${gap.capability}=${gap.status}`).join(", ")}`);
		}
		console.log(`outputs: ${opts.outDir}\\{report.json,frames.jsonl,facts.json}`);
	}
}

const isMain = process.argv[1] !== undefined && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) await main();
