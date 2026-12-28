#!/usr/bin/env node
/**
 * Phase 0：当前 DSH wire 契约只读探针（可扩展写探针，默认只读）。
 *
 * 用法：
 *   node scripts/native-p0-probe.mjs --host <官方宿主依赖目录> --out <输出目录> [options]
 *
 * 设计约束：
 * - 只使用传入依赖目录里的官方包；host 目录缺 session controller 时如实报告 capability gap。
 * - 隔离运行：DSH_HOME / DSH_REMOTE_HOME 均为本次 mkdtemp 临时目录；随机端口（port 0）；
 *   拒绝 18443、真实 ~/.dsh、~/.dsh-remote 与用户配置目录。
 * - 默认只读：只执行 auth、RPC envelope、session/list、$events ready 与 remote.mux 帧捕获。
 * - 任何 session/create、session/prompt、session/cancel、审批答复等写操作必须显式 --allow-writes；
 *   未显式允许时输出 skipped-requires-allow-writes，不发送任何写 RPC。
 * - 输出脱敏 report.json / frames.jsonl / facts.json：不记录 token、Cookie、密钥、完整正文或真实路径。
 */

import { spawn, spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { mkdir, mkdtemp, rm, writeFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { homedir, tmpdir } from "node:os";
import { basename, dirname, isAbsolute, join, relative, resolve, sep } from "node:path";
import { pathToFileURL } from "node:url";
import {
	createSanitizer,
	describeFrameShape,
	describeShape,
	sanitizeMuxFrame,
	sanitizeRpcResponse,
	shortHash,
	summarizeText,
} from "./native-p0-lib.mjs";

const PROBE_VERSION = "0.1.0";
const REPORT_SCHEMA = "native-p0-report/v1";
const FACTS_SCHEMA = "native-p0-facts/v0";
const FORBIDDEN_PORT = 18443;
const DEFAULT_APPROVAL_OUTCOME = "rejected";
const APPROVAL_OUTCOMES = new Set(["rejected", "cancelled", "allowed-once"]);

const FIXTURE_PACKAGES = [
	"cordis",
	"dsh-host-webserver",
	"dsh-client-connection",
	"dsh-host-authentication-token",
	"dsh-client-remote-connection",
	"dsh-host-frontend-static",
	"dsh-typert-registry",
	"dsh-api-remote-access",
	"dsh-api-gateway",
];

const RELEVANT_PACKAGES = [
	"@deepseek-ai/dsh",
	"@deepseek-ai/dsh-host-webserver",
	"@deepseek-ai/dsh-client-connection",
	"@deepseek-ai/dsh-host-authentication-token",
	"@deepseek-ai/dsh-client-remote-connection",
	"@deepseek-ai/dsh-api-gateway",
	"@deepseek-ai/dsh-api-remote-access",
	"@deepseek-ai/dsh-api-remotes",
	"@deepseek-ai/dsh-api-session-controller",
	"@deepseek-ai/dsh-web-app",
];

const USAGE = `用法:
  node scripts/native-p0-probe.mjs --host <官方宿主依赖目录> --out <输出目录> [选项]
  node scripts/native-p0-probe.mjs <官方宿主依赖目录> <输出目录> [选项]

选项:
  --host <dir>                    含 package.json 的官方宿主依赖目录（必需）
  --out <dir>                     输出目录（必需；写入 report.json / frames.jsonl / facts.json）
  --mode <auto|fixture|cli>       auto: 有 @deepseek-ai/dsh 时启动隔离 dsh web，否则按 official-host fixture 启动
  --allow-writes                  显式允许写/消耗模型探针（session/create、prompt、cancel、审批答复）
  --session-id <id>               指定隔离宿主内已有会话；只读 follow 可用，prompt/cancel 仍需 --allow-writes
  --approval-outcome <value>      审批答复值，默认 rejected；可选 rejected | cancelled | allowed-once
  --capture-ms <ms>               流打开后的额外帧捕获窗口（默认 2000）
  --ready-timeout-ms <ms>         等待 ready/snapshot/error 的超时（默认 5000）
  --request-timeout-ms <ms>       单次 HTTP RPC 超时（默认 10000）
  --prompt-wait-ms <ms>           写探针 prompt 后等待 turn/end 的窗口（默认 6000）
  --temp-root <dir>               临时目录根（默认 os.tmpdir()；本次运行再建独立子目录）
  --keep-temp                     保留本次临时目录（默认安全清理）
  --help                          打印本帮助

安全约束：--host / --out / --temp-root 不允许指向真实 ~/.dsh、~/.dsh-remote 或用户配置目录；
子进程环境会剥离 DSH_*、DSHR_* 与常见 API key/token 变量。`;

function parsePositiveInt(value, name) {
	const num = Number(value);
	if (!Number.isInteger(num) || num <= 0) throw new Error(`${name} 需要正整数：${JSON.stringify(value)}`);
	return num;
}

function parseArgs(argv) {
	const opts = {
		hostDir: null,
		outDir: null,
		mode: "auto",
		allowWrites: false,
		sessionId: null,
		approvalOutcome: DEFAULT_APPROVAL_OUTCOME,
		captureMs: 2000,
		readyTimeoutMs: 5000,
		requestTimeoutMs: 10_000,
		promptWaitMs: 6000,
		bootTimeoutMs: 90_000,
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
			case "--mode":
				opts.mode = takeValue(arg);
				if (!["auto", "fixture", "cli"].includes(opts.mode)) throw new Error("--mode 必须是 auto、fixture 或 cli");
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
	if (!opts.hostDir) throw new Error("缺少 --host <官方宿主依赖目录>");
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
		if (key === "DSH_REMOTE_GATEWAY_CLI") continue;
		if (/(?:API_KEY|ACCESS_KEY|SECRET|TOKEN|PASSWORD|PASSWD|CREDENTIAL|PRIVATE_KEY)(?:$|_)/i.test(key)) continue;
		env[key] = value;
	}
	env.DSH_HOME = dshHome;
	env.DSH_REMOTE_HOME = dshRemoteHome;
	return env;
}

function resolvePackageJsonPath(requireFromHost, name) {
	const direct = join(requireFromHost.resolve(name), "package.json");
	if (existsSync(direct)) return direct;
	const resolved = requireFromHost.resolve(name);
	let dir = dirname(resolved);
	for (let depth = 0; depth < 4; depth++) {
		const candidate = join(dir, "package.json");
		if (existsSync(candidate)) {
			try {
				const pkg = JSON.parse(readFileSync(candidate, "utf8"));
				if (pkg.name === name) return candidate;
			} catch {
				// 忽略不可解析的中间 package.json，继续向上查找。
			}
		}
		const parent = dirname(dir);
		if (parent === dir) break;
		dir = parent;
	}
	return null;
}

function packageInfo(hostDir, requireFromHost, name) {
	const direct = join(hostDir, "node_modules", name, "package.json");
	let pkgPath = existsSync(direct) ? direct : null;
	if (!pkgPath) {
		try {
			pkgPath = resolvePackageJsonPath(requireFromHost, name);
		} catch {
			pkgPath = null;
		}
	}
	if (!pkgPath) return null;
	try {
		const pkg = JSON.parse(readFileSync(pkgPath, "utf8"));
		return { version: typeof pkg.version === "string" ? pkg.version : null, path: pkgPath };
	} catch {
		return null;
	}
}

function resolveDshBin(hostDir, requireFromHost) {
	const direct = join(hostDir, "node_modules", "@deepseek-ai", "dsh", "lib", "bin.js");
	if (existsSync(direct)) return direct;
	try {
		const pkgPath = resolvePackageJsonPath(requireFromHost, "@deepseek-ai/dsh");
		if (!pkgPath) return null;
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
			return requireFromHost(name);
		} catch {
			// 尝试下一个解析路径。
		}
	}
	for (const gatewayName of ["@deepseek-ai/dsh-api-gateway", "@deepseek-ai/dsh-web-app"]) {
		try {
			const gatewayPkg = resolvePackageJsonPath(requireFromHost, gatewayName);
			if (!gatewayPkg) continue;
			const gatewayRequire = createRequire(gatewayPkg);
			const mod = gatewayRequire("ws");
			return mod.default?.WebSocket ?? mod.WebSocket ?? mod;
		} catch {
			// 继续尝试。
		}
	}
	try {
		const repoRequire = createRequire(join(process.cwd(), "packages", "gateway", "src", "ws.ts"));
		const mod = repoRequire("ws");
		return mod.default?.WebSocket ?? mod.WebSocket ?? mod;
	} catch {
		return null;
	}
}

function delay(ms) {
	return new Promise((resolvePromise) => setTimeout(resolvePromise, ms));
}

function restoreEnvironment(savedEnv) {
	for (const key of Object.keys(process.env)) delete process.env[key];
	Object.assign(process.env, savedEnv);
}

async function bootFixture(hostDir, isolatedEnv) {
	const requireFromHost = createRequire(join(hostDir, "package.json"));
	const load = (name) => import(pathToFileURL(requireFromHost.resolve(`@deepseek-ai/${name}`)).href);
	const distIndex = requireFromHost.resolve("@deepseek-ai/dsh-web-frontend/dist/index.html");
	const savedEnv = { ...process.env };
	for (const key of Object.keys(process.env)) delete process.env[key];
	Object.assign(process.env, isolatedEnv);
	let ctx;
	try {
		const [
			{ Context },
			{ default: WebServer },
			Connection,
			Token,
			{ default: Remote },
			Frontend,
			{ default: Registry },
			{ default: Access },
			{ default: ApiGateway },
		] = await Promise.all(FIXTURE_PACKAGES.map(load));
		ctx = new Context();
		const records = new Map();
		ctx.provide("credentials", {
			async modifyRecord(key, edit) {
				const next = await edit(records.get(key));
				if (next !== undefined) records.set(key, next);
				return records.get(key);
			},
			async readRecord(key) {
				return records.get(key);
			},
		});
		ctx.provide("settings", { configure() {} });
		ctx.provide("webApp", {
			getAdvertisedUrl: () => `http://127.0.0.1:${String(ctx.get("webServer").port)}/`,
		});
		await ctx.plugin(WebServer, { host: "127.0.0.1", port: 0 });
		await ctx.plugin(Connection);
		await ctx.plugin(Remote, {});
		await ctx.plugin(Token, {});
		await ctx.plugin(Frontend, { distIndex });
		await ctx.plugin(Registry, {});
		await ctx.plugin(Access, {});
		await ctx.plugin(ApiGateway, {});
		const port = ctx.get("webServer").port;
		if (!Number.isInteger(port) || port <= 0) throw new Error(`webServer 未绑定有效端口：${String(port)}`);
		const baseUrl = `http://127.0.0.1:${String(port)}/`;
		const entries = [];
		ctx.emit(ctx.get("webServer"), "webserver/entry-url", baseUrl, entries);
		const tokenEntries = entries.filter((entry) => {
			if (typeof entry?.url !== "string") return false;
			try {
				const url = new URL(entry.url);
				return url.searchParams.getAll("token").length === 1 && Boolean(url.searchParams.get("token"));
			} catch {
				return false;
			}
		});
		if (tokenEntries.length === 0) throw new Error("官方 fixture 未产出带 launch token 的 entry URL");
		const launchToken = new URL(tokenEntries[0].url).searchParams.get("token");
		let disposed = false;
		const dispose = async () => {
			if (disposed) return;
			disposed = true;
			try {
				await ctx.fiber.dispose();
			} finally {
				restoreEnvironment(savedEnv);
			}
		};
		return {
			mode: "fixture",
			port,
			launchToken,
			entryLabels: entries.map((entry) => String(entry?.label ?? "")).filter((label) => label.length > 0),
			dispose,
		};
	} catch (error) {
		if (ctx) {
			try {
				await ctx.fiber.dispose();
			} catch {
				// 保留原始启动错误。
			}
		}
		restoreEnvironment(savedEnv);
		throw error;
	}
}

async function bootCli(hostDir, binPath, isolatedEnv, tempRoot, sanitizer, timeoutMs) {
	const child = spawn(
		process.execPath,
		[binPath, "--profile", "web", "--no-open", "--host", "127.0.0.1", "--port", "0"],
		{ cwd: tempRoot, env: isolatedEnv, stdio: ["ignore", "pipe", "pipe"], windowsHide: true },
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
				// 进程可能已退出。
			}
		}
	};
	let result;
	try {
		result = await new Promise((resolvePromise, rejectPromise) => {
			let settled = false;
			const finishResolve = (value) => {
				if (settled) return;
				settled = true;
				resolvePromise(value);
			};
			const finishReject = (error) => {
				if (settled) return;
				settled = true;
				rejectPromise(error);
			};
			const timer = setTimeout(() => {
				finishReject(new Error(`dsh cli host 启动超时（${String(timeoutMs)}ms）`));
			}, timeoutMs);
			const inspectOutput = () => {
				const clean = output.replace(/\x1b\[[0-9;]*m/g, "");
				const match = clean.match(/https?:\/\/127\.0\.0\.1:(\d+)\/?\?[^\s"']*?\btoken=([A-Za-z0-9_-]+)/);
				if (!match) return;
				const port = Number(match[1]);
				const launchToken = match[2];
				if (!Number.isInteger(port) || port <= 0 || port > 65535) return;
				if (!launchToken) return;
				clearTimeout(timer);
				finishResolve({ port, launchToken });
			};
			const onData = (chunk) => {
				output += chunk.toString("utf8");
				if (output.length > 120_000) output = output.slice(-100_000);
				inspectOutput();
			};
			child.stdout.on("data", onData);
			child.stderr.on("data", onData);
			child.once("error", (error) => {
				clearTimeout(timer);
				finishReject(new Error(`启动 dsh cli 失败：${sanitizer.redactString(error?.message ?? error)}`));
			});
			child.once("exit", (code, signal) => {
				if (settled) return;
				clearTimeout(timer);
				const tail = sanitizer.redactString(output.slice(-1200));
				finishReject(new Error(`dsh cli 提前退出 code=${String(code)} signal=${String(signal)}；输出尾部：${tail}`));
			});
		});
	} catch (error) {
		await stop();
		throw error;
	}
	let disposed = false;
	const dispose = async () => {
		if (disposed) return;
		disposed = true;
		await stop();
	};
	return {
		mode: "cli",
		port: result.port,
		launchToken: result.launchToken,
		entryLabels: ["dsh web"],
		dispose,
	};
}

// ---------- HTTP / RPC helpers ----------

async function fetchManual(url, options = {}, timeoutMs = 10_000) {
	return fetch(url, {
		...options,
		redirect: "manual",
		signal: AbortSignal.timeout(timeoutMs),
	});
}

function extractAuthCookie(response) {
	const rawList = typeof response.headers.getSetCookie === "function"
		? response.headers.getSetCookie()
		: [response.headers.get("set-cookie") ?? ""];
	const matching = rawList.filter((entry) => typeof entry === "string" && /dsh-auth-[A-Za-z0-9_-]+=/.test(entry));
	if (matching.length === 0) return { cookiePair: null, attributes: [] };
	const raw = matching[0];
	const cookiePair = /(dsh-auth-[A-Za-z0-9_-]+=[^;,\s]+)/.exec(raw)?.[1] ?? null;
	const attributes = [...new Set(
		raw.split(";").slice(1).map((part) => part.trim().split("=")[0].trim()).filter((part) => part.length > 0),
	)];
	return { cookiePair, attributes };
}

function classifyRpc(response, summary) {
	if (response.http === 0) return "failed";
	if (response.http === 401 || response.http === 403) return "auth-failed";
	if (response.http === 404) return "capability-gap";
	if (response.http >= 500) return "failed";
	if (!response.isJson || !summary.envelopeType) {
		return summary.envelopeType === null && response.http === 405 ? "reachable-validation" : "failed";
	}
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

async function callRpc({ base, cookie, endpoint, payload, timeoutMs }) {
	const rpcId = randomUUID();
	const response = {
		http: 0,
		contentType: null,
		isJson: false,
		envelope: null,
		text: "",
		rpcIdMatches: undefined,
		transportError: null,
	};
	try {
		const res = await fetch(`${base}/api/${endpoint}`, {
			method: "POST",
			headers: { "content-type": "application/json", cookie },
			body: JSON.stringify({ type: "client-request", rpcId, method: endpoint, payload }),
			signal: AbortSignal.timeout(timeoutMs),
		});
		response.http = res.status;
		response.contentType = (res.headers.get("content-type") ?? "").split(";")[0] || null;
		const text = await res.text();
		response.text = text;
		try {
			const parsed = JSON.parse(text);
			response.envelope = parsed;
			response.isJson = true;
			response.rpcIdMatches = typeof parsed?.rpcId === "string" && parsed.rpcId === rpcId;
		} catch {
			response.isJson = false;
		}
	} catch (error) {
		response.transportError = error?.name === "TimeoutError" ? "timeout" : String(error?.message ?? error);
	}
	return response;
}

async function rpcProbe({ base, cookie, endpoint, payload, requestShape, opts, sanitizer }) {
	const response = await callRpc({ base, cookie, endpoint, payload, timeoutMs: opts.requestTimeoutMs });
	const summary = sanitizeRpcResponse(response, sanitizer);
	const classification = classifyRpc(response, summary);
	return {
		classification,
		response,
		summary,
		report: {
			status: classification,
			endpoint,
			method: `POST /api/${endpoint}`,
			...(requestShape === undefined ? {} : { request: requestShape }),
			response: summary,
		},
	};
}

function sanitizeErrorText(sanitizer, error, limit = 240) {
	return sanitizer.redactString(String(error?.message ?? error ?? "")).slice(0, limit);
}

// ---------- Auth / unary / mux probes ----------

async function probeAuth({ base, launchToken, opts, sanitizer }) {
	const report = {
		status: "failed",
		launchTokenObtained: typeof launchToken === "string" && launchToken.length > 0,
		usedFlow: "none",
		flows: {},
	};
	let cookie = null;
	try {
		const res = await fetchManual(`${base}/connect?token=${encodeURIComponent(launchToken)}&interactions=answer`, {}, opts.requestTimeoutMs);
		const { cookiePair, attributes } = extractAuthCookie(res);
		const location = res.headers.get("location") ?? "";
		const redirectTarget = location === "./api/remote.mux"
			? "./api/remote.mux"
			: /(?:^|\/)api\/remote\.mux\/?$/.test(location)
				? "api/remote.mux"
				: location.length === 0
					? ""
					: "other";
		report.flows.connectApiPeer = {
			http: res.status,
			redirectToMux: redirectTarget !== "" && redirectTarget !== "other",
			redirectTarget,
			cookieIssued: cookiePair !== null,
			cookieAttributes: attributes,
		};
		if (res.status >= 300 && res.status < 400 && report.flows.connectApiPeer.redirectToMux && cookiePair) {
			cookie = cookiePair;
			report.usedFlow = "connect-api-peer";
		}
	} catch (error) {
		report.flows.connectApiPeer = { error: sanitizeErrorText(sanitizer, error) };
	}
	try {
		const res = await fetchManual(`${base}/?token=${encodeURIComponent(launchToken)}`, {}, opts.requestTimeoutMs);
		const { cookiePair, attributes } = extractAuthCookie(res);
		const location = res.headers.get("location") ?? "";
		report.flows.rootTokenCookie = {
			http: res.status,
			redirectToRoot: res.status === 302 || res.status === 303,
			redirectTarget: location === "./" ? "./" : location.length === 0 ? "" : "other",
			cookieIssued: cookiePair !== null,
			cookieAttributes: attributes,
		};
		if (!cookie && cookiePair && report.flows.rootTokenCookie.redirectToRoot) {
			cookie = cookiePair;
			report.usedFlow = "root-token-browser-cookie";
		}
	} catch (error) {
		report.flows.rootTokenCookie = { error: sanitizeErrorText(sanitizer, error) };
	}
	try {
		const res = await fetchManual(`${base}/`, { headers: { accept: "text/html" } }, opts.requestTimeoutMs);
		await res.body?.cancel?.();
		report.flows.anonymousRoot = {
			http: res.status,
			requiresAuth: res.status === 401,
			cookieIssued: extractAuthCookie(res).cookiePair !== null,
		};
	} catch (error) {
		report.flows.anonymousRoot = { error: sanitizeErrorText(sanitizer, error) };
	}
	report.status = cookie ? "verified" : "failed";
	return { report, cookie };
}

async function issueConnectCookie({ base, launchToken, opts, sanitizer }) {
	try {
		const res = await fetchManual(`${base}/connect?token=${encodeURIComponent(launchToken)}&interactions=answer`, {}, opts.requestTimeoutMs);
		const { cookiePair } = extractAuthCookie(res);
		const location = res.headers.get("location") ?? "";
		const redirectToMux = location === "./api/remote.mux" || /(?:^|\/)api\/remote\.mux\/?$/.test(location);
		if (res.status >= 300 && res.status < 400 && redirectToMux && cookiePair) {
			return { cookie: cookiePair, http: res.status };
		}
		return { cookie: null, http: res.status };
	} catch (error) {
		return { cookie: null, error: sanitizeErrorText(sanitizer, error) };
	}
}

async function probeRpcEnvelope({ base, cookie, opts, sanitizer }) {
	const result = await rpcProbe({
		base,
		cookie,
		endpoint: "$events/result",
		payload: { args: { clientId: "phase0-probe-no-client", eventId: "phase0-probe-no-event", outcome: { kind: "next" } } },
		requestShape: { payloadShape: "{args:{clientId,eventId,outcome:{kind:'next'}}}", expectedNegative: true },
		opts,
		sanitizer,
	});
	const envelopeObserved = result.response.isJson && result.summary.envelopeType === "server-response" && result.summary.rpcIdMatches === true;
	result.report.status = envelopeObserved ? "verified" : result.classification;
	result.report.note = "negative probe with synthetic ids; expected capability error when no active $events stream owns the ids";
	result.report.responseShape = {
		envelopeType: result.summary.envelopeType,
		rpcIdMatches: result.summary.rpcIdMatches ?? null,
		resultOk: result.summary.resultOk ?? null,
		errorCode: result.summary.error?.code ?? null,
		errorDetailsShape: describeShape(result.summary.error?.details ?? null),
	};
	return result.report;
}

async function probeSessionList({ base, cookie, opts, sanitizer }) {
	const candidates = [
		{ name: "_request", args: { _request: {} } },
		{ name: "request", args: { request: {} } },
		{ name: "empty-args", args: {} },
	];
	const attempts = [];
	let selected = null;
	for (const candidate of candidates) {
		const result = await rpcProbe({
			base,
			cookie,
			endpoint: "session/list",
			payload: { args: candidate.args },
			requestShape: { payloadShape: `{args:{${candidate.name === "empty-args" ? "" : candidate.name}:{}}}`, wireName: candidate.name },
			opts,
			sanitizer,
		});
		const attempt = {
			wireName: candidate.name,
			status: result.report.status,
			...result.report,
		};
		attempts.push(attempt);
		selected = result;
		if (result.report.status === "verified" || result.report.status === "capability-gap" || result.report.status === "auth-failed") break;
	}
	const report = {
		status: selected?.report.status ?? "failed",
		endpoint: "session/list",
		method: "POST /api/session/list",
		attempts,
	};
	if (selected?.report.status === "verified") {
		report.selectedWireName = selected.report.request?.wireName ?? null;
		report.responseShape = {
			valueShape: describeShape(selected.summary.value ?? null),
			topLevelKeys: selected.summary.value && typeof selected.summary.value === "object" ? Object.keys(selected.summary.value) : [],
			itemKeys: Array.isArray(selected.summary.value?.items) && selected.summary.value.items[0] && typeof selected.summary.value.items[0] === "object"
				? Object.keys(selected.summary.value.items[0])
				: [],
		};
	}
	return report;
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
		if ((entry.direction === "server" || entry.wireType === "open") && !seen.has(shapeKey) && shapes.length < 10) {
			seen.add(shapeKey);
			shapes.push({ key: shapeKey, shape: describeFrameShape(entry) });
		}
	}
	return { wireTypes, valueTypes, eventTypes, clientFrames, serverFrames, shapes };
}

class MuxSession {
	constructor({ base, cookie, WebSocket, sanitizer, frames, probeName, timeoutMs, maxFrames = 80 }) {
		this.base = base;
		this.cookie = cookie;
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
		const url = `${this.base.replace(/^http/i, "ws")}/api/remote.mux`;
		await new Promise((resolvePromise, rejectPromise) => {
			let settled = false;
			const ws = new this.WebSocket(url, {
				headers: { cookie: this.cookie },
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
					// 忽略响应清理失败。
				}
				if (!settled) {
					settled = true;
					try {
						ws.terminate?.();
					} catch {
						// 忽略。
					}
					rejectPromise(new Error(`mux upgrade HTTP ${String(res?.statusCode)}`));
				}
			});
			ws.on("error", (error) => {
				if (!settled) {
					settled = true;
					rejectPromise(new Error(`mux transport error: ${error?.message ?? String(error)}`));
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
		const entry = sanitizeMuxFrame("server", text, this.sanitizer, { probe: this.probeName, endpoint });
		this.entries.push(entry);
		this.frames.push(entry);
		if (message) {
			this.rawMessages.push({ message, entry });
			this.notifyWaiters(message, entry);
		}
	}

	sendOpen(streamId, endpoint, payload) {
		if (!this.opened || this.closed) throw new Error("mux session 未打开");
		this.streamEndpoints.set(streamId, endpoint);
		const frame = { type: "open", streamId, endpoint, payload };
		this.ws.send(JSON.stringify(frame));
		const entry = sanitizeMuxFrame("client", frame, this.sanitizer, {
			probe: this.probeName,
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
			// 忽略关闭竞态。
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
			detailsShape: describeShape(sanitizer.sanitize(message.value.details ?? null)),
		};
	}
	if (message?.type === "error" && message.error) {
		return {
			code: typeof message.error.code === "string" ? message.error.code : null,
			message: sanitizer.redactString(String(message.error.message ?? "")).slice(0, 240),
			detailsShape: describeShape(sanitizer.sanitize(message.error.details ?? null)),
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

async function probeMuxEvents({ base, cookie, WebSocket, sanitizer, frames, opts }) {
	const session = new MuxSession({
		base,
		cookie,
		WebSocket,
		sanitizer,
		frames,
		probeName: "muxCapture",
		timeoutMs: opts.requestTimeoutMs,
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
				upgradeStatus: session.upgradeStatus,
				opened: false,
				error: connectError,
				framesRecorded: 0,
				observedFrameShapes: [],
			},
			eventsReady: {
				status: "failed",
				reason: "mux-unavailable",
				error: connectError,
			},
		};
	}
	let eventsReady;
	try {
		session.sendOpen("events", "$events", { args: {} });
	} catch (error) {
		eventsReady = { status: "failed", reason: sanitizeErrorText(sanitizer, error) };
	}
	if (!eventsReady) {
		const firstEvent = await session.waitFor(
			(message) => message.streamId === "events"
				&& (
					(message.type === "item" && (message.value?.type === "ready" || message.value?.type === "error"))
					|| message.type === "error"
				),
			opts.readyTimeoutMs,
		);
		if (firstEvent?.type === "item" && firstEvent.value?.type === "ready") {
			const readyEntry = session.entries.find((entry) => entry.probe === "muxCapture" && entry.valueType === "ready");
			const clientId = typeof firstEvent.value.clientId === "string" ? firstEvent.value.clientId : null;
			eventsReady = {
				status: "verified",
				streamId: "events",
				endpoint: "$events",
				payloadShape: "{args:{}}",
				clientIdPresent: clientId !== null,
				clientIdHash: clientId ? `sha256:${shortHash(clientId)}` : null,
				readyShape: describeShape(readyEntry?.frame?.value ?? sanitizer.sanitize(firstEvent.value)),
				hostHome: readyEntry?.frame?.value?.host?.home ?? null,
			};
			await session.wait(opts.captureMs);
		} else {
			const streamError = extractStreamError(firstEvent, sanitizer);
			if (streamError) {
				eventsReady = {
					status: classifyStreamError(streamError),
					streamId: "events",
					endpoint: "$events",
					payloadShape: "{args:{}}",
					code: streamError.code,
					message: streamError.message,
					detailsShape: streamError.detailsShape,
				};
			} else {
				eventsReady = {
					status: "unknown",
					streamId: "events",
					endpoint: "$events",
					payloadShape: "{args:{}}",
					reason: "timeout waiting for $events ready or error frame",
					timeoutMs: opts.readyTimeoutMs,
				};
			}
		}
	}
	const stats = summarizeFrameEntries(session.entries);
	const muxCapture = {
		status: session.opened && session.upgradeStatus === 101 && stats.serverFrames > 0
			? "verified"
			: session.opened
				? "unknown"
				: "failed",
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
	await session.close();
	return { muxCapture, eventsReady, sessionStats: stats };
}

async function probeSessionFollow({ base, cookie, WebSocket, sanitizer, frames, opts, sessionId }) {
	const session = new MuxSession({
		base,
		cookie,
		WebSocket,
		sanitizer,
		frames,
		probeName: "sessionFollow",
		timeoutMs: opts.requestTimeoutMs,
	});
	try {
		await session.connect();
	} catch (error) {
		return {
			status: "failed",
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
				endpoint: "session/follow",
				streamId: "follow",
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
					endpoint: "session/follow",
					streamId: "follow",
					request,
					code: streamError.code,
					message: streamError.message,
					detailsShape: streamError.detailsShape,
				}
				: {
					status: "unknown",
					endpoint: "session/follow",
					streamId: "follow",
					request,
					reason: "timeout waiting for session/follow opening snapshot or error",
					timeoutMs: opts.readyTimeoutMs,
				};
			if (first) await session.wait(Math.min(opts.captureMs, 500));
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

async function probeSessionCreate({ base, cookie, opts, sanitizer, workspace }) {
	const result = await rpcProbe({
		base,
		cookie,
		endpoint: "session/create",
		payload: { args: { request: { cwd: workspace } } },
		requestShape: { payloadShape: "{args:{request:{cwd}}}", cwd: "<TEMP_WORKSPACE>" },
		opts,
		sanitizer,
	});
	const value = result.response.envelope?.result?.ok === true ? result.response.envelope.result.value : null;
	const sessionId = typeof value?.sessionId === "string" && value.sessionId.length > 0 ? value.sessionId : null;
	const report = {
		...result.report,
		sessionIdCreated: sessionId !== null,
		sessionIdHash: sessionId ? `sha256:${shortHash(sessionId)}` : null,
	};
	return { report, sessionId };
}

async function probeSessionPrompt({ base, cookie, WebSocket, sanitizer, frames, opts, sessionId }) {
	const session = new MuxSession({
		base,
		cookie,
		WebSocket,
		sanitizer,
		frames,
		probeName: "sessionPrompt",
		timeoutMs: opts.requestTimeoutMs,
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
	const promptText = "Reply with exactly the single word: ok";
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
	const responsePromise = callRpc({
		base,
		cookie,
		endpoint: "session/prompt",
		payload: promptPayload,
		timeoutMs: opts.requestTimeoutMs,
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
	const response = await responsePromise;
	const summary = sanitizeRpcResponse(response, sanitizer);
	const classification = classifyRpc(response, summary);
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
						requestShape: describeShape(sanitizer.sanitize(waterfall.request ?? {})),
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
		endpoint: "session/prompt",
		method: "POST /api/session/prompt",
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
				requestShape: pendingApproval.requestShape,
			}
			: { present: false },
		observedFrameShapes: stats.shapes,
		transportError: session.transportError ? sanitizer.redactString(session.transportError).slice(0, 240) : null,
	};
	return { report, pendingApproval };
}

async function probeApprovalResponse({ base, cookie, opts, sanitizer, pendingApproval }) {
	if (!pendingApproval) {
		return {
			status: "skipped-no-pending-waterfall",
			endpoint: "$events/result",
			reason: "no approval/request waterfall frame observed during the capture window",
		};
	}
	if (pendingApproval.event !== "approval/request") {
		return {
			status: "skipped-unsupported-waterfall",
			endpoint: "$events/result",
			event: pendingApproval.event,
			reason: "only approval/request has a fixed outcome vocabulary in this probe; user-questions needs a different answer shape",
		};
	}
	const result = await rpcProbe({
		base,
		cookie,
		endpoint: "$events/result",
		payload: {
			args: {
				clientId: pendingApproval.clientId,
				eventId: pendingApproval.eventId,
				outcome: { kind: "result", value: opts.approvalOutcome },
			},
		},
		requestShape: {
			payloadShape: "{args:{clientId,eventId,outcome:{kind:'result',value}}}",
			clientIdHash: `sha256:${shortHash(pendingApproval.clientId)}`,
			eventIdHash: `sha256:${shortHash(pendingApproval.eventId)}`,
			outcome: { kind: "result", value: opts.approvalOutcome },
		},
		opts,
		sanitizer,
	});
	return {
		...result.report,
		status: result.report.status === "verified" ? "rpc-accepted" : result.report.status,
		closureObserved: false,
		note: "rpc-accepted 仅证明 $events/result 受理；审批闭环仍需 follow 流出现 approval/decided 后再标记 verified",
	};
}

async function probeSessionCancel({ base, cookie, opts, sanitizer, sessionId }) {
	const result = await rpcProbe({
		base,
		cookie,
		endpoint: "session/cancel",
		payload: { args: { request: { sessionId } } },
		requestShape: {
			payloadShape: "{args:{request:{sessionId}}}",
			sessionIdHash: `sha256:${shortHash(sessionId)}`,
		},
		opts,
		sanitizer,
	});
	return result.report;
}

// ---------- Facts / report assembly ----------

function makeFact(probe, evidence, { verifiedStatuses = ["verified"] } = {}) {
	const observed = probe?.status ?? "missing";
	const verified = verifiedStatuses.includes(observed);
	const fact = {
		status: verified ? "verified" : "unknown",
		observed,
		source: "scripts/native-p0-probe.mjs live isolated probe",
	};
	if (!verified) fact.reason = observed;
	if (evidence !== undefined) fact.evidence = evidence;
	return fact;
}

function buildCapabilityGaps(probes, opts) {
	const gaps = [];
	const controllerProbes = [
		["session/list", probes.sessionList],
		["session/create", probes.sessionCreate],
		["session/cancel", probes.sessionCancel],
	];
	const controllerMissing = controllerProbes.filter(([, probe]) => probe?.status === "capability-gap");
	const controllerUnknown = controllerProbes.filter(([, probe]) => probe?.status === "unknown" || probe?.status === "reachable-validation");
	if (controllerMissing.length > 0) {
		gaps.push({
			capability: "session-controller",
			status: "missing",
			evidence: controllerMissing.map(([name, probe]) => `${name}: ${probe.error?.code ?? probe.code ?? probe.attempts?.[0]?.response?.textHead ?? probe.status}`),
		});
	} else if (controllerUnknown.length > 0) {
		gaps.push({
			capability: "session-controller",
			status: "unverified",
			evidence: controllerUnknown.map(([name, probe]) => `${name}: ${probe.status}`),
		});
	}
	if (probes.eventsReady?.status === "capability-gap") {
		gaps.push({
			capability: "$events-forwarded-event-source",
			status: "missing",
			evidence: probes.eventsReady.code ? `${probes.eventsReady.code}: ${probes.eventsReady.message ?? ""}` : "capability-gap",
		});
	} else if (probes.eventsReady?.status !== "verified") {
		gaps.push({
			capability: "$events-forwarded-event-source",
			status: "unverified",
			observed: probes.eventsReady?.status ?? "missing",
			evidence: probes.eventsReady?.message ?? probes.eventsReady?.reason ?? null,
		});
	}
	if (!opts.allowWrites) {
		gaps.push({
			capability: "model-credentials-and-live-prompt",
			status: "not-probed",
			evidence: "default read-only mode; session/prompt is gated behind --allow-writes and this probe never reads real user credentials",
		});
	} else {
		const prompt = probes.sessionPrompt;
		if (!prompt || prompt.status === "skipped-requires-allow-writes" || prompt.status === "skipped-no-session" || prompt.status === "skipped-auth-unavailable") {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked",
				evidence: `${prompt?.status ?? "not-run"}: ${prompt?.reason ?? "no session available in isolated host"}`,
			});
		} else if (prompt.response?.resultOk !== true) {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked-or-unverified",
				evidence: `session/prompt ${prompt.status}${prompt.response?.error?.code ? ` (${prompt.response.error.code}: ${prompt.response.error.message ?? ""})` : ""}`,
			});
		} else if (!prompt.turnOutcome?.observed) {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "unverified",
				evidence: "session/prompt accepted by host but no turn/end frame observed in the capture window",
			});
		} else if (prompt.turnOutcome.kind !== "completed") {
			gaps.push({
				capability: "model-credentials-and-live-prompt",
				status: "blocked",
				evidence: `turn/end ${prompt.turnOutcome.kind ?? "unknown"}${prompt.turnOutcome.errorCode ? ` (${prompt.turnOutcome.errorCode})` : ""}; prompt admission works but live model completion is blocked`,
			});
		}
	}
	const approval = probes.approvalResponse;
	if (!approval || approval.status === "skipped-requires-allow-writes") {
		gaps.push({
			capability: "approval-answer",
			status: "not-probed",
			evidence: "default read-only mode; no waterfall observed and approval answer gated behind --allow-writes",
		});
	} else if (approval.status === "skipped-no-session") {
		gaps.push({
			capability: "approval-answer",
			status: "blocked",
			evidence: "no session available in the isolated host, so no prompt/tool waterfall could be triggered",
		});
	} else if (approval.status === "skipped-no-pending-waterfall") {
		gaps.push({
			capability: "approval-answer",
			status: "blocked",
			evidence: "no approval/request waterfall was delivered; requires live model/tool call and credentials before an answer can be probed",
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
		const fact = {};
		fact.auth = makeFact(p.auth, {
			launchTokenObtained: p.auth?.launchTokenObtained ?? false,
			usedFlow: p.auth?.usedFlow ?? "none",
			flows: p.auth?.flows ?? {},
			cookieAfterMuxClose: p.authCookieAfterMux ?? null,
			...(typeof report.authRefreshes === "number" ? { connectExchangesForLaterProbes: report.authRefreshes } : {}),
		});
	fact.rpcEnvelope = makeFact(p.rpcEnvelope, p.rpcEnvelope?.responseShape ?? p.rpcEnvelope?.response ?? null);
	fact.remoteMuxFrameEnvelope = makeFact(p.muxCapture, {
		upgradeStatus: p.muxCapture?.upgradeStatus ?? null,
		framesRecorded: p.muxCapture?.framesRecorded ?? 0,
		clientFrames: p.muxCapture?.clientFrames ?? 0,
		serverFrames: p.muxCapture?.serverFrames ?? 0,
		frameWireTypes: p.muxCapture?.frameWireTypes ?? {},
		frameValueTypes: p.muxCapture?.frameValueTypes ?? {},
		observedFrameShapes: p.muxCapture?.observedFrameShapes ?? [],
	});
	fact.eventsStreamReady = makeFact(p.eventsReady, {
		endpoint: "$events",
		payloadShape: p.eventsReady?.payloadShape ?? "{args:{}}",
		readyShape: p.eventsReady?.readyShape ?? null,
		code: p.eventsReady?.code ?? null,
		message: p.eventsReady?.message ?? null,
		reason: p.eventsReady?.reason ?? null,
	});
	fact.sessionList = makeFact(p.sessionList, {
		endpoint: "session/list",
		attempts: (p.sessionList?.attempts ?? []).map((attempt) => ({
			wireName: attempt.wireName,
			status: attempt.status,
			http: attempt.response?.http ?? null,
			envelopeType: attempt.response?.envelopeType ?? null,
			errorCode: attempt.response?.error?.code ?? null,
			errorMessage: attempt.response?.error?.message ?? null,
			textHead: attempt.response?.textHead ?? null,
		})),
		selectedWireName: p.sessionList?.selectedWireName ?? null,
		responseShape: p.sessionList?.responseShape ?? null,
	});
	fact.sessionCreate = makeFact(p.sessionCreate, {
		endpoint: "session/create",
		response: p.sessionCreate?.response ?? null,
		sessionIdCreated: p.sessionCreate?.sessionIdCreated ?? false,
	});
	fact.sessionFollow = makeFact(p.sessionFollow, {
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
	fact.sessionPrompt = makeFact(p.sessionPrompt, {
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
	fact.liveModelTurn = {
		status: turnObserved && turn.kind === "completed" ? "verified" : "unknown",
		observed: turnObserved ? `${String(turn.kind ?? "unknown")}${turn.errorCode ? `:${turn.errorCode}` : ""}` : "not-observed",
		source: "scripts/native-p0-probe.mjs isolated prompt capture",
		...(turnObserved && turn.kind === "completed" ? {} : { reason: turnObserved ? "blocked-by-credentials-or-model-error" : "no-turn-end-observed" }),
		evidence: {
			turnOutcome: turn ?? null,
			attemptFailures: p.sessionPrompt?.attemptFailures ?? [],
		},
	};
	fact.sessionCancel = makeFact(p.sessionCancel, {
		endpoint: "session/cancel",
		response: p.sessionCancel?.response ?? null,
	});
	fact.approvalAnswer = makeFact(p.approvalResponse, {
		endpoint: "$events/result",
		outcome: p.approvalResponse?.request?.outcome ?? null,
		closureObserved: p.approvalResponse?.closureObserved ?? false,
		response: p.approvalResponse?.response ?? null,
		reason: p.approvalResponse?.reason ?? p.approvalResponse?.status ?? null,
	}, { verifiedStatuses: ["verified", "rpc-accepted"] });
	fact.approvalAnswer.status = "unknown";
	fact.approvalAnswer.observed = p.approvalResponse?.status ?? "missing";
	fact.approvalAnswer.reason = p.approvalResponse?.closureObserved === true ? "closure-observed" : "closure-not-observed";

	return {
		schemaVersion: FACTS_SCHEMA,
		generatedAt: report.finishedAt,
		probeVersion: PROBE_VERSION,
		host: report.host,
		isolation: report.isolation,
		allowWrites: report.allowWrites,
		statusVocabulary: ["verified", "unknown"],
		facts: fact,
		capabilityGaps: report.capabilityGaps ?? [],
	};
}

// ---------- main ----------

async function main() {
	let opts;
	try {
		opts = parseArgs(process.argv.slice(2));
	} catch (error) {
		console.error(String(error?.message ?? error));
		console.error(USAGE);
		process.exit(2);
	}
	const hostDir = assertSafePath("--host", opts.hostDir);
	const outDir = assertSafePath("--out", opts.outDir);
	const tempBase = assertSafePath("--temp-root", opts.tempRoot ?? tmpdir());
	if (!existsSync(join(hostDir, "package.json"))) throw new Error(`宿主依赖目录缺少 package.json：${hostDir}`);
	await mkdir(outDir, { recursive: true });
	await mkdir(tempBase, { recursive: true });
	const tempRoot = await mkdtemp(join(tempBase, "native-p0-run-"));
	const dshHome = join(tempRoot, "dsh-home");
	const dshRemoteHome = join(tempRoot, "dsh-remote-home");
	const workspace = join(tempRoot, "workspace");
	await mkdir(dshHome, { recursive: true });
	await mkdir(dshRemoteHome, { recursive: true });
	await mkdir(workspace, { recursive: true });
	const sanitizer = createSanitizer({ tempRoot, dshHome, dshRemoteHome, workspace, hostDir });
	const frames = [];
	const savedEnv = { ...process.env };
	const isolatedEnv = buildIsolatedEnv(savedEnv, dshHome, dshRemoteHome);
	const hostRequire = createRequire(join(hostDir, "package.json"));
	const packages = {};
	for (const name of RELEVANT_PACKAGES) {
		const info = packageInfo(hostDir, hostRequire, name);
		packages[name] = info?.version ?? null;
	}
	const dshBin = resolveDshBin(hostDir, hostRequire);
	const hostFlavor = packages["@deepseek-ai/dsh"] ? "dsh-cli" : packages["@deepseek-ai/dsh-host-webserver"] ? "official-host-fixture" : "unknown";
	let mode = opts.mode;
	if (mode === "auto") mode = dshBin ? "cli" : "fixture";
	if (mode === "cli" && !dshBin) throw new Error(`--mode cli 但宿主依赖目录里找不到 @deepseek-ai/dsh/lib/bin.js：${hostDir}`);
	const report = {
		schemaVersion: REPORT_SCHEMA,
		probeVersion: PROBE_VERSION,
		startedAt: new Date().toISOString(),
		finishedAt: null,
		host: {
			dir: sanitizer.redactString(hostDir),
			flavor: hostFlavor,
			mode,
			packages,
			dshCliAvailable: dshBin !== null,
		},
		isolation: {
			tempRoot: "<TEMP_ROOT>",
			dshHome: "<DSH_HOME>",
			dshRemoteHome: "<DSH_REMOTE_HOME>",
			workspace: "<TEMP_WORKSPACE>",
			randomPort: null,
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
		boot: null,
		probes: {},
		capabilityGaps: [],
		facts: null,
	};
	let bootHandle = null;
	let WebSocket = null;
	try {
		if (mode === "fixture") {
			bootHandle = await bootFixture(hostDir, isolatedEnv);
		} else {
			bootHandle = await bootCli(hostDir, dshBin, isolatedEnv, tempRoot, sanitizer, opts.bootTimeoutMs);
		}
		const port = bootHandle.port;
		if (!Number.isInteger(port) || port <= 0 || port > 65535) throw new Error(`随机端口无效：${String(port)}`);
		if (port === FORBIDDEN_PORT) throw new Error("拒绝使用 18443 端口");
		report.isolation.randomPort = port;
		report.boot = {
			status: "verified",
			mode: bootHandle.mode,
			port,
			launchTokenObtained: typeof bootHandle.launchToken === "string" && bootHandle.launchToken.length > 0,
			entryLabels: bootHandle.entryLabels,
		};
		const base = `http://127.0.0.1:${String(port)}`;
		WebSocket = resolveWebSocket(hostRequire);
		const auth = await probeAuth({ base, launchToken: bootHandle.launchToken, opts, sanitizer });
		report.probes.auth = auth.report;
		if (!auth.cookie) {
			const skipped = { status: "skipped-auth-unavailable", reason: "auth did not yield a dsh-auth Cookie" };
			report.probes.rpcEnvelope = skipped;
			report.probes.sessionList = skipped;
			report.probes.eventsReady = skipped;
			report.probes.muxCapture = { ...skipped, framesRecorded: 0 };
			report.probes.sessionCreate = skipped;
			report.probes.sessionFollow = skipped;
			report.probes.sessionPrompt = skipped;
			report.probes.sessionCancel = skipped;
			report.probes.approvalResponse = skipped;
		} else {
			let cookie = auth.cookie;
			const refreshCookie = async () => {
				const next = await issueConnectCookie({ base, launchToken: bootHandle.launchToken, opts, sanitizer });
				if (next.cookie) {
					cookie = next.cookie;
					report.authRefreshes = (report.authRefreshes ?? 0) + 1;
				} else {
					report.authRefreshIssue = next.http ?? next.error ?? "no-cookie";
				}
				return cookie;
			};
			report.probes.rpcEnvelope = await probeRpcEnvelope({ base, cookie, opts, sanitizer });
			report.probes.sessionList = await probeSessionList({ base, cookie, opts, sanitizer });
			if (!WebSocket) {
				const wsMissing = { status: "failed", reason: "ws WebSocket 客户端不可用，无法连接 /api/remote.mux" };
				report.probes.muxCapture = { ...wsMissing, framesRecorded: 0 };
				report.probes.eventsReady = wsMissing;
				report.probes.authCookieAfterMux = { status: "skipped-mux-not-opened" };
			} else {
				const mux = await probeMuxEvents({ base, cookie, WebSocket, sanitizer, frames, opts });
				report.probes.muxCapture = mux.muxCapture;
				report.probes.eventsReady = mux.eventsReady;
				if (mux.muxCapture.opened) {
					const after = await callRpc({
						base,
						cookie,
						endpoint: "session/list",
						payload: { args: { _request: {} } },
						timeoutMs: opts.requestTimeoutMs,
					});
					const afterSummary = sanitizeRpcResponse(after, sanitizer);
					report.probes.authCookieAfterMux = {
						status: after.http === 401 ? "invalidated-after-mux-close" : after.http === 200 ? "still-valid" : "other",
						http: after.http,
						envelopeType: afterSummary.envelopeType ?? null,
						errorCode: afterSummary.error?.code ?? null,
						textHead: afterSummary.textHead ?? null,
						note: "the /connect API-peer cookie was rechecked after closing the mux socket; when invalidated, a fresh /connect exchange is used for subsequent mux connections or RPC",
					};
				} else {
					report.probes.authCookieAfterMux = { status: "skipped-mux-not-opened" };
				}
			}

			let sessionId = opts.sessionId;
			let pendingApproval = null;
			if (opts.allowWrites) {
				await refreshCookie();
				const created = await probeSessionCreate({ base, cookie, opts, sanitizer, workspace });
				report.probes.sessionCreate = created.report;
				if (created.sessionId) sessionId = created.sessionId;
			} else {
				report.probes.sessionCreate = {
					status: "skipped-requires-allow-writes",
					endpoint: "session/create",
					reason: "would create a session; pass --allow-writes explicitly",
				};
			}

			if (sessionId && WebSocket) {
				await refreshCookie();
				report.probes.sessionFollow = await probeSessionFollow({
					base,
					cookie,
					WebSocket,
					sanitizer,
					frames,
					opts,
					sessionId,
				});
			} else {
				report.probes.sessionFollow = {
					status: opts.allowWrites ? "skipped-no-session" : "skipped-requires-session-or-allow-writes",
					endpoint: "session/follow",
					reason: sessionId
						? "ws WebSocket 客户端不可用"
						: "no sessionId from session/create or --session-id",
				};
			}

			if (opts.allowWrites && WebSocket && sessionId) {
				await refreshCookie();
				const prompted = await probeSessionPrompt({
					base,
					cookie,
					WebSocket,
					sanitizer,
					frames,
					opts,
					sessionId,
				});
				report.probes.sessionPrompt = prompted.report;
				pendingApproval = prompted.pendingApproval;
				await refreshCookie();
				report.probes.approvalResponse = await probeApprovalResponse({
					base,
					cookie,
					opts,
					sanitizer,
					pendingApproval,
				});
				await refreshCookie();
				report.probes.sessionCancel = await probeSessionCancel({
					base,
					cookie,
					opts,
					sanitizer,
					sessionId,
				});
			} else {
				const skippedStatus = opts.allowWrites && !sessionId ? "skipped-no-session" : "skipped-requires-allow-writes";
				const reason = opts.allowWrites
					? (!sessionId ? "no sessionId available in isolated host" : "ws WebSocket 客户端不可用")
					: "requires --allow-writes";
				report.probes.sessionPrompt = {
					status: skippedStatus,
					endpoint: "session/prompt",
					reason,
				};
				report.probes.approvalResponse = {
					status: skippedStatus,
					endpoint: "$events/result",
					reason,
				};
				report.probes.sessionCancel = {
					status: skippedStatus,
					endpoint: "session/cancel",
					reason,
				};
			}
		}
	} catch (error) {
		report.boot ??= { status: "failed", mode };
		report.error = sanitizer.redactString(String(error?.stack ?? error?.message ?? error)).slice(0, 1200);
	} finally {
		report.finishedAt = new Date().toISOString();
		report.capabilityGaps = buildCapabilityGaps(report.probes ?? {}, opts);
		report.facts = buildFacts(report);
		report.frameCount = frames.length;
		if (bootHandle) {
			try {
				await bootHandle.dispose();
			} catch (error) {
				report.disposeError = sanitizer.redactString(String(error?.message ?? error)).slice(0, 300);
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
					&& basename(resolvedTemp).startsWith("native-p0-run-")
				) {
					await rm(resolvedTemp, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
				} else {
					report.cleanupSkipped = "tempRoot 安全校验失败";
				}
			} catch (error) {
				report.cleanupError = sanitizer.redactString(String(error?.message ?? error)).slice(0, 300);
			}
		}
	}
	if (!process.exitCode) {
		const statuses = Object.fromEntries(Object.entries(report.probes).map(([name, probe]) => [name, probe?.status ?? "missing"]));
		console.log(`native-p0 probe: mode=${mode} hostFlavor=${hostFlavor} port=${report.isolation.randomPort ?? "n/a"} allowWrites=${String(opts.allowWrites)}`);
		console.log(`probe statuses: ${JSON.stringify(statuses)}`);
		if (report.capabilityGaps.length > 0) {
			console.log(`capability gaps: ${report.capabilityGaps.map((gap) => `${gap.capability}=${gap.status}`).join(", ")}`);
		}
		console.log(`outputs: ${outDir}\\{report.json,frames.jsonl,facts.json}`);
		if (opts.keepTemp) console.log(`temp kept: ${tempRoot}`);
	}
}

await main();
