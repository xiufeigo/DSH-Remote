/**
 * dsh-remote-plugin —— cordis 宿主半边。
 *
 * 职责：
 *   1. 随 web profile 启动拉起 DSH-Remote 网关子进程（幂等、崩溃自动重启、
 *      可被设置面板触发手动重启）；
 *   2. 在 DSH webServer 上注册 /dsh-remote/* 路由，为设置页提供
 *      配置读写/状态聚合/配对码/重启能力；
 *   3. ctx.settings.register 注册命名空间，让插件出现在 设置→插件 的
 *      describe 座位上（卡片 UI 由浏览器半边渲染）。
 *
 * 幂等性：网关端口已被监听时不重复拉起。配置开关：config.json 的 autoStart。
 */

import { spawn, spawnSync } from "node:child_process";
import https from "node:https";
import { existsSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { DISPLAY_DEFAULTS, mergeConfigFile, validateConfigPatch } from "./config-schema.js";

/** 网关反代必带这两项。出现即视为经网关转发，设置接口不对外。 */
export function forwardedGatewayRequest(headers) {
	if (headers == null || typeof headers !== "object") return false;
	return headers["x-forwarded-host"] !== undefined || headers["x-forwarded-proto"] !== undefined;
}

const PLUGIN_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const require = createRequire(import.meta.url);

/**
 * 定位 gateway 包入口（PLG-05）。解析优先级：
 *   1. env DSH_REMOTE_GATEWAY_CLI —— 显式覆盖（建议绝对路径），供 tarball/npm
 *      独立分发或调试时指向任意位置的 gateway 入口；
 *   2. workspace 相对位置（plugin 与 gateway 仓库内同级；junction 安装后同样成立）；
 *   3. 裸包名 require.resolve 兜底（依赖共享农场 / profile 链接）。
 * 全部失败时抛出带明确诊断的错误（期望的目录布局与环境变量用法），由调用方
 * 决定降级方式（当前策略：打日志并跳过拉起，不拖垮宿主）。
 */
function locateGatewayCli() {
	const fromEnv = process.env.DSH_REMOTE_GATEWAY_CLI;
	if (typeof fromEnv === "string" && fromEnv.trim().length > 0) {
		const explicit = resolve(fromEnv.trim());
		if (existsSync(explicit)) return explicit;
		throw new Error(
			`DSH_REMOTE_GATEWAY_CLI 指向的文件不存在：${explicit}\n`
			+ "该环境变量应指向 dsh-remote 仓库的 packages/gateway/src/cli.ts（建议使用绝对路径）。",
		);
	}
	const workspace = resolve(PLUGIN_DIR, "..", "gateway", "src", "cli.ts");
	if (existsSync(workspace)) return workspace;
	try {
		return require.resolve("@dsh-remote/gateway/src/cli.ts");
	} catch {
		throw new Error(
			"找不到网关入口 packages/gateway/src/cli.ts。期望布局（任一成立即可）：\n"
			+ `  1. 与插件包同级的仓库目录：${workspace}\n`
			+ "  2. Node 可按裸包名解析 @dsh-remote/gateway/src/cli.ts"
			+ "（先运行 node packages/plugin/scripts/install.mjs 建立链接；链接断裂可用 --repair 体检重建）\n"
			+ "  3. 或用环境变量显式指定：DSH_REMOTE_GATEWAY_CLI=/绝对路径/…/packages/gateway/src/cli.ts",
		);
	}
}

export function resolveRemoteHome() {
	const fromEnv = process.env.DSH_REMOTE_HOME;
	if (typeof fromEnv === "string" && fromEnv.trim().length > 0) return fromEnv.trim();
	const userProfile = process.env.USERPROFILE ?? process.env.HOME ?? ".";
	return join(userProfile, ".dsh-remote");
}

function configPath(home) {
	return join(home, "config.json");
}

/**
 * 读磁盘上正在生效的 frpc.toml（插件设置页并不编辑这份文件）。
 * 解析失败或文件不存在时返回 null。
 */
export function readTunnelSnapshot(home) {
	try {
		const tomlPath = join(home, "frp", "frpc.toml");
		const toml = readFileSync(tomlPath, "utf8");
		const proxies = [];
		for (const block of toml.split("[[proxies]]").slice(1)) {
			const name = /(?:^|\n)\s*name\s*=\s*"([^"]+)"/.exec(block)?.[1];
			const type = /(?:^|\n)\s*type\s*=\s*"([^"]+)"/.exec(block)?.[1];
			if (name !== undefined && type !== undefined) {
				const remotePort = /(?:^|\n)\s*remotePort\s*=\s*(\d+)/.exec(block)?.[1];
				proxies.push({ name, type, ...(remotePort === undefined ? {} : { remotePort: Number(remotePort) }) });
			}
		}
		const serverAddr = /(?:^|\n)\s*serverAddr\s*=\s*"([^"]+)"/.exec(toml)?.[1] ?? "";
		const portMatch = /(?:^|\n)\s*serverPort\s*=\s*(\d+)/.exec(toml);
		const serverPort = portMatch === null ? 0 : Number(portMatch[1]);
		return {
			tomlPath,
			serverAddr,
			serverPort,
			proxies,
			dualProxy: proxies.some((proxy) => proxy.type === "xtcp") && proxies.some((proxy) => proxy.type === "stcp"),
		};
	} catch {
		return null;
	}
}

/**
 * P0-2：读网关共享管理密钥（home 下 state/secrets.json 的 adminToken）。
 * 每次请求现读而非启动缓存（readFileSync 开销可忽略）：网关重启轮换
 * adminToken 后插件无须重启即可跟上，避免「插件持旧密钥 + 网关已轮换」
 * 的 403 悬挂。读不到（旧版网关未写该键 / 文件缺失）返回 undefined。
 */
export function readAdminToken(home) {
	try {
		const value = JSON.parse(readFileSync(join(home, "state", "secrets.json"), "utf8")).adminToken;
		return typeof value === "string" && value.length > 0 ? value : undefined;
	} catch {
		return undefined;
	}
}

/**
 * 请求网关管理端点。P0-2 起网关对 /__dsh_remote__/admin/* 加了三重门
 * （回环 + 同源 + 共享密钥），adminToken 非空时随请求携带
 * x-dshr-admin-token 头（头名与网关 auth.ts ADMIN_TOKEN_HEADER 一致）；
 * 不携带该头的请求一律 403。读不到密钥时不发该头 —— 对无此门禁的
 * 旧版网关零影响。
 */
export function requestAdmin(port, path, method = "GET", body, adminToken) {
	return new Promise((resolveRequest) => {
		const headers = {};
		if (typeof adminToken === "string" && adminToken.length > 0) {
			headers["x-dshr-admin-token"] = adminToken;
		}
		if (typeof body === "string" && body.length > 0) {
			headers["content-type"] = "application/json";
			headers["content-length"] = Buffer.byteLength(body);
		}
		const request = https.request(
			{ host: "127.0.0.1", port, path, method, headers, rejectUnauthorized: false, timeout: 4000 },
			(response) => {
				const chunks = [];
				response.on("data", (chunk) => chunks.push(chunk));
				response.on("end", () => resolveRequest({
					status: response.statusCode,
					body: Buffer.concat(chunks).toString("utf8"),
				}));
			},
		);
		request.on("timeout", () => {
			request.destroy();
			resolveRequest(undefined);
		});
		request.on("error", () => resolveRequest(undefined));
		if (typeof body === "string" && body.length > 0) request.end(body);
		else request.end();
	});
}

function killProcessTree(proc) {
	if (proc === null || proc === undefined) return;
	const pid = proc.pid;
	if (process.platform === "win32" && typeof pid === "number") {
		spawnSync("taskkill", ["/PID", String(pid), "/T", "/F"], { windowsHide: true, stdio: "ignore" });
		return;
	}
	if (proc.exitCode === null) proc.kill("SIGTERM");
}

// 只允许首次安装缺文件。不要将解析器异常原文写入日志，它可能带出密钥片段。
class SettingsReadError extends Error {}

function readSettingsFile(path, name) {
	let value;
	try {
		value = JSON.parse(readFileSync(path, "utf8"));
	} catch (error) {
		if (error.code === "ENOENT") return {};
		const reason = error instanceof SyntaxError ? "JSON 格式错误" : `无法读取文件 (${error.code ?? "IO"})`;
		throw new SettingsReadError(`${name} ${reason}，请修复后重试`);
	}
	const isObject = (item) => item !== null && typeof item === "object" && !Array.isArray(item);
	const valid = isObject(value) && (name === "config.json"
		? ["frp", "auth", "tls", "mobile", "ws"].every((key) => value[key] === undefined || isObject(value[key]))
			&& (value.autoStart === undefined || typeof value.autoStart === "boolean")
			&& (value.listenPort === undefined || (Number.isInteger(value.listenPort) && value.listenPort >= 0 && value.listenPort <= 65535))
		: ["frpAuthToken", "frpVisitorKey", "adminToken", "instanceId", "accessTokenHash"]
			.every((key) => value[key] === undefined || typeof value[key] === "string"));
	if (!valid) throw new SettingsReadError(`${name} 数据结构异常，请修复后重试`);
	return value;
}

function readConfigFile(home) {
	return readSettingsFile(configPath(home), "config.json");
}

function readSecretsFile(home) {
	return readSettingsFile(join(home, "state", "secrets.json"), "state/secrets.json");
}

/**
 * 原子写 JSON（tab 缩进 + 尾随换行，与网关 Store.writeAtomic 同格式）。
 *  - tmp → rename：读者永远看不到半截文件；
 *  - mode 0o600：POSIX 上敏感文件（config.json / state/secrets.json）一律
 *    0600 落盘（GW-07 对齐，Windows 忽略 mode 无副作用）——若省略 mode，
 *    tmp 按默认 0644 创建，rename 会把网关收敛好的 0600 悄悄翻回 0644；
 *  - 失败时清理残留 tmp（GW-01 对齐）。
 * 惰性 import fs/promises，保持模块加载零 fs/promises 依赖。
 */
export async function writeJsonAtomic(target, obj) {
	const { writeFile, rename, mkdir, unlink } = await import("node:fs/promises");
	await mkdir(dirname(target), { recursive: true });
	const tmp = `${target}.tmp-${process.pid}-${Date.now()}`;
	await writeFile(tmp, `${JSON.stringify(obj, null, "\t")}\n`, { encoding: "utf8", mode: 0o600 });
	try {
		await rename(tmp, target);
	} finally {
		// 成功时 tmp 已被 rename 走（unlink ENOENT 静默）；失败时清残留
		await unlink(tmp).catch(() => {});
	}
}

async function isPortBound(host, port) {
	const net = await import("node:net");
	return new Promise((resolveProbe) => {
		const socket = new net.Socket();
		const finish = (ok) => {
			socket.destroy();
			resolveProbe(ok);
		};
		socket.setTimeout(800);
		socket.once("connect", () => finish(true));
		socket.once("timeout", () => finish(false));
		socket.once("error", () => finish(false));
		socket.connect(port, host);
	});
}

const TAG = "[dsh-remote]";

// ============================================================================
// 路由处理器工厂：依赖注入便于单测（真实接线见 apply）。
// ============================================================================

const UI_EXTENSIONS_FILE = "ui-extensions.json";
const UI_EXTENSIONS_MAX_BODY = 128 * 1024;
const UI_EXTENSIONS_MAX_ITEMS = 64;
const UI_EXTENSIONS_MAX_TOOLS = 256;

function boundStr(value, maxLen) {
	if (typeof value !== "string") return "";
	return value.trim().slice(0, maxLen);
}

function isIgnoredExtensionPackage(pkgName) {
	if (typeof pkgName !== "string" || pkgName.length === 0) return true;
	if (pkgName.startsWith("@deepseek-ai/")) return true;
	return pkgName === "dsh-remote" || pkgName === "dsh-remote-plugin" || pkgName === "dsh-meter"
		|| pkgName === "plugins" || pkgName === "automations";
}

function sanitizeSvgMarkup(value) {
	if (typeof value !== "string") return null;
	const trimmed = value.trim();
	if (!trimmed.startsWith("<svg") || trimmed.length > 8192) return null;
	if (/<script|on\w+\s*=|javascript:|<foreignObject/i.test(trimmed)) return null;
	return trimmed;
}

export function sanitizeUiExtensionsCatalog(raw) {
	if (raw === null || typeof raw !== "object" || Array.isArray(raw)) return null;
	const bootRev = boundStr(raw.bootRev, 128);
	const sidebarPanels = [];
	const seenPanels = new Set();
	if (Array.isArray(raw.sidebarPanels)) {
		for (const item of raw.sidebarPanels) {
			if (sidebarPanels.length >= UI_EXTENSIONS_MAX_ITEMS) break;
			if (item === null || typeof item !== "object") continue;
			const panelId = boundStr(item.panelId, 160);
			const packageName = boundStr(item.packageName, 160) || panelId;
			const label = boundStr(item.label, 80);
			if (!panelId || !label || isIgnoredExtensionPackage(panelId) || isIgnoredExtensionPackage(packageName)) continue;
			if (seenPanels.has(panelId)) continue;
			seenPanels.add(panelId);
			const order = Number.isFinite(item.order) ? Math.trunc(item.order) : 50;
			const svgMarkup = sanitizeSvgMarkup(item.svgMarkup);
			sidebarPanels.push({
				panelId,
				packageName,
				label,
				order,
				...(svgMarkup !== null ? { svgMarkup } : {}),
			});
		}
		sidebarPanels.sort((a, b) => a.order - b.order);
	}
	const rightTabs = [];
	const seenTabs = new Set();
	if (Array.isArray(raw.rightTabs)) {
		for (const item of raw.rightTabs) {
			if (rightTabs.length >= UI_EXTENSIONS_MAX_ITEMS) break;
			if (item === null || typeof item !== "object") continue;
			const tabKindId = boundStr(item.tabKindId, 160);
			const packageName = boundStr(item.packageName, 160) || tabKindId;
			const title = boundStr(item.title, 80);
			if (!tabKindId || !title || seenTabs.has(tabKindId) || isIgnoredExtensionPackage(packageName)) continue;
			seenTabs.add(tabKindId);
			rightTabs.push({ tabKindId, packageName, title });
		}
	}
	const detailActions = [];
	const seenActions = new Set();
	if (Array.isArray(raw.detailActions)) {
		for (const item of raw.detailActions) {
			if (detailActions.length >= UI_EXTENSIONS_MAX_ITEMS) break;
			if (item === null || typeof item !== "object") continue;
			const actionId = boundStr(item.actionId, 160);
			const packageName = boundStr(item.packageName, 160) || actionId;
			const label = boundStr(item.label, 80) || "配置";
			const slotKind = boundStr(item.slotKind, 64) || "plugins.detail.actions";
			if (!actionId || isIgnoredExtensionPackage(packageName)) continue;
			const key = `${slotKind}:${packageName}:${actionId}`;
			if (seenActions.has(key)) continue;
			seenActions.add(key);
			detailActions.push({ actionId, packageName, label, slotKind });
		}
	}
	const toolViews = [];
	const seenTools = new Set();
	if (Array.isArray(raw.toolViews)) {
		for (const item of raw.toolViews) {
			if (toolViews.length >= UI_EXTENSIONS_MAX_TOOLS) break;
			if (item === null || typeof item !== "object") continue;
			const toolName = boundStr(item.toolName, 160);
			const packageName = boundStr(item.packageName, 160);
			if (!toolName || seenTools.has(toolName) || isIgnoredExtensionPackage(packageName)) continue;
			seenTools.add(toolName);
			const targetPanelId = boundStr(item.targetPanelId, 160) || null;
			const targetRightTabId = boundStr(item.targetRightTabId, 160) || null;
			toolViews.push({
				toolName,
				packageName,
				...(targetPanelId !== null ? { targetPanelId } : {}),
				...(targetRightTabId !== null ? { targetRightTabId } : {}),
			});
		}
	}
	return { bootRev, sidebarPanels, rightTabs, detailActions, toolViews };
}

function readUiExtensionsFile(home) {
	try {
		const raw = JSON.parse(readFileSync(join(home, "state", UI_EXTENSIONS_FILE), "utf8"));
		if (raw === null || typeof raw !== "object") return { updatedAt: 0, catalog: null };
		const catalog = sanitizeUiExtensionsCatalog(raw.catalog);
		if (catalog === null) return { updatedAt: 0, catalog: null };
		const updatedAt = Number.isFinite(raw.updatedAt) ? Math.trunc(raw.updatedAt) : 0;
		return { updatedAt, catalog };
	} catch {
		return { updatedAt: 0, catalog: null };
	}
}

/**
 * @param deps {{
 *   home: string,
 *   log: (line: string) => void,
 *   readConfig: () => object,
 *   writeConfig: (next: object) => Promise<void> | void,
 *   readSecrets?: () => object,
 *   writeSecrets?: (next: object) => Promise<void> | void,
 *   restartGateway: () => void,
 *   adminRequest: (path: string, method?: string) => Promise<{ status: number, body: string } | undefined>,
 *   gatewayDiagnostics?: () => { lastError?: string | null, lastExit?: object | null },
 *   clearGatewayError?: () => void,
 * }}
 */
export function createRouteHandlers(deps) {
	const readSecrets = typeof deps.readSecrets === "function" ? deps.readSecrets : () => ({});
	const writeSecrets = typeof deps.writeSecrets === "function" ? deps.writeSecrets : async () => {};
	// 网关启动诊断（apply 里注入；离线时把最近一次失败原因带给设置卡）
	const gatewayDiagnostics = typeof deps.gatewayDiagnostics === "function" ? deps.gatewayDiagnostics : () => ({});
	const clearGatewayError = typeof deps.clearGatewayError === "function" ? deps.clearGatewayError : () => {};
	let cachedUiExtensions = null;
	function sendJson(res, payload, status = 200) {
		res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" });
		res.end(JSON.stringify(payload));
	}

	async function readBody(req, limit = 32 * 1024) {
		const chunks = [];
		let size = 0;
		for await (const chunk of req) {
			size += chunk.length;
			if (size > limit) throw new Error("body too large");
			chunks.push(chunk);
		}
		return Buffer.concat(chunks).toString("utf8");
	}

	return {
		/** GET /dsh-remote/config —— 当前配置 + 展示默认值 + 密钥（供面板填写，与 Android 对齐）。 */
		async handleConfigGet(req, res) {
			const current = deps.readConfig();
			const secretsFile = readSecrets() ?? {};
			sendJson(res, {
				config: current,
				defaults: DISPLAY_DEFAULTS,
				secrets: {
					authToken: typeof secretsFile.frpAuthToken === "string" ? secretsFile.frpAuthToken : "",
					visitorKey: typeof secretsFile.frpVisitorKey === "string" ? secretsFile.frpVisitorKey : "",
				},
			});
		},

		/** POST /dsh-remote/config —— 校验 → 合并写盘 → 重启网关。 */
		async handleConfigPost(req, res) {
			let payload;
			try {
				payload = JSON.parse(await readBody(req));
			} catch (error) {
				sendJson(res, { ok: false, errors: [`请求体不是合法 JSON：${String(error.message ?? error)}`] }, 400);
				return;
			}
			const verdict = validateConfigPatch(payload);
			if (!verdict.ok) {
				sendJson(res, { ok: false, errors: verdict.errors }, 400);
				return;
			}
			// 保存前同时检查两份文件。即使仅改常规选项，重启也依赖可读的密钥。
			const next = mergeConfigFile(deps.readConfig(), verdict.patch);
			const currentSecrets = readSecrets();
			await deps.writeConfig(next);
			const secretsPatch = {};
			if (typeof verdict.secrets?.authToken === "string") secretsPatch.frpAuthToken = verdict.secrets.authToken;
			if (typeof verdict.secrets?.visitorKey === "string") secretsPatch.frpVisitorKey = verdict.secrets.visitorKey;
			if (Object.keys(secretsPatch).length > 0) {
				// 仅覆盖本插件托管的两个 frp 键，其余字段（网关侧的 adminToken /
				// accessTokenHash，以及未来新增键）原样保留 —— 整体重写会把
				// P0-2 管理密钥抹掉，保存后插件自己的 admin 请求全 403。
				await writeSecrets({
					...currentSecrets,
					...secretsPatch,
				});
			}
			deps.log("配置已更新，正在重启网关…");
			deps.restartGateway();
			sendJson(res, { ok: true, config: next });
		},

		/** GET /dsh-remote/status —— 聚合网关管理端点 + 本地配置。网关不在线时降级。 */
		async handleStatusGet(req, res) {
			const config = deps.readConfig();
			const listenPort = Number.isInteger(config.listenPort) ? config.listenPort : DISPLAY_DEFAULTS.listenPort;
			const [status, devices] = await Promise.all([
				deps.adminRequest("/__dsh_remote__/admin/status"),
				deps.adminRequest("/__dsh_remote__/admin/devices"),
			]);
			const parseSafe = (response) => {
				if (response === undefined || response.status !== 200) return undefined;
				try {
					return JSON.parse(response.body);
				} catch {
					return undefined;
				}
			};
			const gatewayStatus = parseSafe(status);
			const deviceList = parseSafe(devices);
			// 管理端点能应答 = 网关确实起来了：清掉上一次的启动失败记录。
			if (gatewayStatus !== undefined) clearGatewayError();
			const diagnostics = gatewayStatus !== undefined ? {} : (gatewayDiagnostics() ?? {});
			sendJson(res, {
				gatewayRunning: gatewayStatus !== undefined,
				config,
				gateway: gatewayStatus ?? null,
				deviceCount: Array.isArray(deviceList?.devices)
					? deviceList.devices.filter((device) => !device.revokedAt).length
					: null,
				listenPort,
				tunnel: config.frp?.enabled === true ? readTunnelSnapshot(deps.home) : null,
				// 上一次网关启动失败原因（离线时展示；在线恒为 null）
				gatewayLastError: typeof diagnostics.lastError === "string" && diagnostics.lastError.length > 0
					? diagnostics.lastError
					: null,
				gatewayLastExit: diagnostics.lastExit ?? null,
			});
		},

		/** POST /dsh-remote/restart —— 手动重启网关。 */
		async handleRestartPost(req, res) {
			deps.log("收到手动重启请求");
			deps.restartGateway();
			sendJson(res, { ok: true });
		},

		/** POST /dsh-remote/pair-code —— 转发网关管理端点生成一次性配对码。 */
		async handlePairCodePost(req, res) {
			const response = await deps.adminRequest("/__dsh_remote__/admin/pair-code", "POST");
			if (response === undefined || response.status !== 200) {
				sendJson(res, { ok: false, error: "网关未运行或不可达，无法生成配对码" }, 502);
				return;
			}
			try {
				sendJson(res, { ok: true, ...JSON.parse(response.body) });
			} catch {
				sendJson(res, { ok: false, error: "网关响应异常" }, 502);
			}
		},

		/** GET /dsh-remote/ui-extensions —— 供原生客户端零 WebView 读取第三方插件 UI 槽位清单。 */
		async handleUiExtensionsGet(_req, res) {
			if (cachedUiExtensions === null) {
				cachedUiExtensions = readUiExtensionsFile(deps.home);
			}
			sendJson(res, { ok: true, updatedAt: cachedUiExtensions.updatedAt, catalog: cachedUiExtensions.catalog });
		},

		/** POST /dsh-remote/ui-extensions —— 仅接受本机宿主浏览器上报第三方 UI 槽位快照。 */
		async handleUiExtensionsPost(req, res) {
			let payload;
			try {
				payload = JSON.parse(await readBody(req, UI_EXTENSIONS_MAX_BODY));
			} catch (error) {
				sendJson(res, { ok: false, error: `请求体非法：${String(error.message ?? error)}` }, 400);
				return;
			}
			const catalog = sanitizeUiExtensionsCatalog(payload?.catalog ?? payload);
			if (catalog === null) {
				sendJson(res, { ok: false, error: "catalog 结构非法" }, 400);
				return;
			}
			const updatedAt = Date.now();
			cachedUiExtensions = { updatedAt, catalog };
			try {
				await writeJsonAtomic(join(deps.home, "state", UI_EXTENSIONS_FILE), cachedUiExtensions);
			} catch (error) {
				deps.log(`ui-extensions 落盘失败（已保留内存态）：${String(error.message ?? error)}`);
			}
			sendJson(res, { ok: true, updatedAt, catalog });
		},
	};
}

// ============================================================================
// DSH 0.1.2+ 启动令牌下发器（依赖注入便于单测，真实接线见 apply）。
// ============================================================================

/**
 * 把宿主进程的 DSH 浏览器启动令牌投递给网关的管理端点。
 *
 * @param deps {{
 *   port: () => number,
 *   requestAdmin: (port: number, path: string, method?: string, body?: string) =>
 *     Promise<{ status: number, body: string } | undefined>,
 *   log?: (line: string) => void,
 *   warn?: (line: string) => void,
 *   isDisposed?: () => boolean,
 *   retryDelayMs?: number,
 *   attempts?: number,
 * }}
 * 网关可能尚未监听（拉起中/重启中），故带有限次退避重试；令牌更换
 * （DSH 进程重启）时重新调用 setToken 即可，网关侧按幂等处理。
 * P1-4：投递期间令牌被 setToken 顶替时（delivering 互斥使新调直接
 * 返回 false），在途轮次必须在重试循环顶与送达成功点双重检测顶替并
 * 放弃旧值、以新令牌重开一轮（含全新重试预算）——否则新令牌会被
 * 静默丢弃，会话永不自愈。
 */
export function createLaunchTokenDelivery(deps) {
	const send = typeof deps.requestAdmin === "function" ? deps.requestAdmin : async () => undefined;
	const isDisposed = typeof deps.isDisposed === "function" ? deps.isDisposed : () => false;
	const portOf = typeof deps.port === "function" ? deps.port : () => 18443;
	const log = typeof deps.log === "function" ? deps.log : () => {};
	const warn = typeof deps.warn === "function" ? deps.warn : () => {};
	const retryDelayMs = Number.isInteger(deps.retryDelayMs) ? deps.retryDelayMs : 1_000;
	const attempts = Number.isInteger(deps.attempts) ? deps.attempts : 20;
	let token;
	let delivering = false;

	async function deliver() {
		if (typeof token !== "string" || isDisposed() || delivering) return false;
		delivering = true;
		try {
			for (;;) {
				const value = token;
				if (typeof value !== "string" || isDisposed()) return false;
				let superseded = false;
				for (let attempt = 0; attempt < attempts; attempt += 1) {
					if (isDisposed()) return false;
					if (token !== value) {
						superseded = true;
						break;
					}
					const response = await send(portOf(), "/__dsh_remote__/admin/launch-token", "POST", JSON.stringify({ token: value }));
					// 送达成功瞬间也可能已被顶替：此刻必须继续投新值而非收工
					if (token !== value) {
						superseded = true;
						break;
					}
					if (response !== undefined && response.status === 200) {
						log("已向网关下发 DSH 启动令牌（浏览器会话适配）");
						return true;
					}
					await new Promise((resolveWait) => setTimeout(resolveWait, retryDelayMs));
				}
				if (superseded || token !== value) continue; // 以新令牌重开一轮（全新预算）
				warn("网关持续未就绪，本轮启动令牌下发放弃；下次网关拉起后自动重试");
				return false;
			}
		} catch (error) {
			warn(error instanceof SettingsReadError ? error.message : "网关管理请求失败，启动令牌未送达");
			return false;
		} finally {
			delivering = false;
		}
	}

	return {
		get token() { return token; },
		/** 记录令牌并立即投递（重复下发幂等；更换令牌会触发新一轮投递）。 */
		setToken(value) {
			if (typeof value !== "string" || value.trim().length === 0) return;
			token = value;
			void deliver();
		},
		deliver,
	};
}

/**
 * 从宿主 webServer 服务提取可信的上游端口（纯函数，供钉桩测试）。
 * dsh-host-webserver 的 WebServer 暴露 get port()（config.port 为 0 时是
 * OS 分配的真实绑定值）；缺失/非法一律 undefined，交回 autoFixUpstreamPort 兜底。
 */
function upstreamPortHintFrom(server) {
	const port = server?.port;
	return typeof port === "number" && Number.isInteger(port) && port > 0 && port <= 65535
		? port
		: undefined;
}

/** 只接受宿主为本机根路径签发的单一令牌。入口 URL 不记录、不转发、不作为请求目标。 */
export function launchTokenFrom(ctx, webServer) {
	const port = upstreamPortHintFrom(webServer);
	const base = new URL(port === undefined ? "http://127.0.0.1/" : `http://127.0.0.1:${port}/`);
	const connection = ctx.get("connection");
	const entries = [];
	if (typeof connection?.authenticatedUrl === "function") {
		// 0.1.2–0.2.x 的 Connection 自己持有启动令牌。
		entries.push({ url: connection.authenticatedUrl(base.href) });
	} else if (webServer && typeof ctx.emit === "function") {
		// 0.3 的 Token Provider 和 WebApp 使用同一个同步入口事件。
		ctx.emit(webServer, "webserver/entry-url", base.href, entries);
	}
	for (const entry of entries) {
		if (typeof entry?.url !== "string" || !URL.canParse(entry.url)) continue;
		const url = new URL(entry.url);
		if (url.origin !== base.origin || url.pathname !== base.pathname || url.username || url.password) continue;
		const tokens = url.searchParams.getAll("token");
		if (tokens.length === 1 && tokens[0].trim() && tokens[0].length <= 512) return tokens[0];
	}
	return undefined;
}

// ============================================================================
// 插件对象
// ============================================================================

var plugin_default = {
	name: "dsh-remote-plugin",
	inject: ["webServer", "settings"],
	apply(ctx) {
		const home = resolveRemoteHome();

		// ── 网关子进程控制（可重启） ────────────────────────────────
		let child = null;
		let disposed = false;
		let restartTimer = null;
		let plannedStop = false;
		// 最近一次网关启动失败原因（设置卡状态区展示，避免静默重试）：
		// 子进程 stderr 尾部 + 退出码；网关管理端点能应答后自动清空。
		let lastGatewayError = null;
		let lastGatewayExit = null;
		const startupFailed = (error) => {
			lastGatewayError = error instanceof SettingsReadError ? error.message : "检查网关启动条件失败";
			console.warn(`${TAG} ${lastGatewayError}`);
		};

		// ── 上游端口精确交接（官方桌面端加固） ─────────────────────
		// 官方桌面宿主（dsh-desktop-host）每次启动可能为内嵌 Web 宿主随机分配
		// 端口；webServer 服务暴露 get port()（config.port 为 0 时返回 OS 分配
		// 的真实绑定值）。把真实端口经 DSHR_UPSTREAM_PORT 交给网关子进程
		// （applyEnvOverrides 优先级高于 config.json），免去启动扫描；取不到时
		// 保持原状，由 autoFixUpstreamPort 的回环扫描兜底（两代宿主通用）。
		const upstreamPortHint = () => {
			try {
				return upstreamPortHintFrom(typeof ctx.get === "function" ? ctx.get("webServer") : undefined);
			} catch {
				return undefined;
			}
		};

		const spawnGateway = () => {
			if (disposed) return;
			if (child !== null && child.exitCode === null) {
				console.log(`${TAG} 网关子进程已在运行，跳过重复拉起`);
				return;
			}
			let cliPath;
			try {
				// 覆盖崩溃后自动拉起路径，防止损坏文件导致无限重启。
				readConfigFile(home);
				readSecretsFile(home);
				cliPath = locateGatewayCli();
			} catch (error) {
				if (error instanceof SettingsReadError) return startupFailed(error);
				lastGatewayError = `未找到网关入口：${String(error.message ?? error)}`;
				console.warn(`${TAG} 未找到网关入口，跳过自动拉起。${String(error.message ?? error)}`);
				return;
			}
			plannedStop = false;
			const hint = upstreamPortHint();
			if (hint !== undefined) {
				console.log(`${TAG} 上游端口精确交接：DSHR_UPSTREAM_PORT=${String(hint)}（来自宿主 webServer 服务）`);
			}
			let proc;
			try {
				proc = spawn(process.execPath, [cliPath, "start"], {
					env: {
						...process.env,
						DSH_REMOTE_HOME: home,
						...(hint !== undefined ? { DSHR_UPSTREAM_PORT: String(hint) } : {}),
					},
					stdio: ["ignore", "pipe", "pipe"],
					windowsHide: true,
				});
			} catch (error) {
				// spawn 同步失败（如权限/沙箱限制）：不拖垮宿主，记录后放弃本轮拉起
				lastGatewayError = `拉起网关子进程失败：${String(error.message ?? error)}`;
				console.warn(`${TAG} 拉起网关子进程失败：${String(error.message ?? error)}`);
				return;
			}
			child = proc;
			// 网关（重）拉起后如果手里已有令牌（crash 自动重启 / 手动重启路径），
			// 重新下发 —— 网关进程内存不保留旧令牌。
			if (launchTokenDelivery.token !== undefined) {
				setTimeout(() => { void launchTokenDelivery.deliver(); }, 1_500);
			}
			const stderrTail = [];
			const forwardLine = (trimmed) => {
				console.log(trimmed.startsWith("[dsh-remote]") ? trimmed : `${TAG} ${trimmed}`);
			};
			const forward = (chunk) => {
				for (const line of chunk.toString("utf8").split("\n")) {
					const trimmed = line.trimEnd();
					if (trimmed.length === 0) continue;
					forwardLine(trimmed);
				}
			};
			const forwardStderr = (chunk) => {
				for (const line of chunk.toString("utf8").split("\n")) {
					const trimmed = line.trimEnd();
					if (trimmed.length === 0) continue;
					stderrTail.push(trimmed);
					if (stderrTail.length > 8) stderrTail.shift();
					forwardLine(trimmed);
				}
			};
			proc.stdout?.on("data", forward);
			proc.stderr?.on("data", forwardStderr);
			proc.on("error", (error) => {
				// spawn 异步失败（如入口不可执行）：清掉子进程引用，避免未处理错误
				lastGatewayError = `网关子进程错误：${String(error.message ?? error)}`;
				console.warn(`${TAG} 网关子进程错误：${String(error.message ?? error)}`);
				if (child === proc) child = null;
			});
			proc.on("exit", (code, signal) => {
				if (child === proc) child = null;
				if (disposed || plannedStop) return;
				if (child !== null && child !== proc) return;
				lastGatewayExit = { code: code ?? null, signal: signal ?? null, at: new Date().toISOString() };
				lastGatewayError = stderrTail.length > 0
					? stderrTail.slice(-3).join(" | ")
					: `网关进程退出（code=${String(code)} signal=${String(signal)}）`;
				console.warn(`${TAG} 网关退出（code=${String(code)} signal=${String(signal)}），3s 后重启`);
				restartTimer = setTimeout(spawnGateway, 3_000);
			});
		};

		const killChild = () => {
			plannedStop = true;
			if (restartTimer !== null) {
				clearTimeout(restartTimer);
				restartTimer = null;
			}
			const proc = child;
			child = null;
			killProcessTree(proc);
		};

		// 旧宿主没有 connection 服务时不做会话注入。
		const launchTokenDelivery = createLaunchTokenDelivery({
			port: () => {
				const cfg = readConfigFile(home);
				return Number.isInteger(cfg.listenPort) ? cfg.listenPort : 18443;
			},
			// P0-2：每次投递现读 adminToken（网关重启轮换后重试自动跟上）
			requestAdmin: (port, path, method, body) =>
				requestAdmin(port, path, method, body, readAdminToken(home)),
			log: (line) => console.log(`${TAG} ${line}`),
			warn: (line) => console.warn(`${TAG} ${line}`),
			isDisposed: () => disposed,
		});
		if (typeof ctx.inject === "function") {
			ctx.inject(["connection"], (connectionCtx) => {
				// Token Provider 异步加载，可能晚于 connection。用有限退避等它注册，
				// 不阻塞 Cordis 启动，服务卸载时撤销尚未执行的重试。
				let timer;
				let attempt = 0;
				const discover = () => {
					if (disposed) return;
					try {
						const token = launchTokenFrom(connectionCtx, ctx.get("webServer"));
						if (token !== undefined) {
							launchTokenDelivery.setToken(token);
							return;
						}
					} catch { /* 入口提供方的异常可能包含完整登录链接，不写入日志。 */ }
					if (attempt >= 7) {
						console.warn(`${TAG} 未取得 DSH 浏览器启动令牌，请检查宿主 Token 认证插件是否已启用`);
						return;
					}
					timer = setTimeout(discover, 100 * 2 ** attempt++);
					timer.unref();
				};
				connectionCtx.effect(() => {
					discover();
					return () => clearTimeout(timer);
				}, "dsh-remote: browser entry");
			});
		}

		const restartGateway = () => {
			readConfigFile(home);
			readSecretsFile(home);
			killChild();
			restartTimer = setTimeout(() => {
				void (async () => {
					const cfg = readConfigFile(home);
					const listenPort = Number.isInteger(cfg.listenPort) ? cfg.listenPort : 18443;
					if (await isPortBound("127.0.0.1", listenPort)) {
						console.log(`${TAG} 端口 ${String(listenPort)} 仍被占用，请求已有网关退出后重拉`);
						// P0-2：现读 adminToken —— 若面板刚保存过 secrets，读到的必然是写盘后的新值
						await requestAdmin(listenPort, "/__dsh_remote__/admin/shutdown", "POST", undefined, readAdminToken(home));
						for (let i = 0; i < 25; i += 1) {
							if (!(await isPortBound("127.0.0.1", listenPort))) break;
							await new Promise((resolveWait) => setTimeout(resolveWait, 200));
						}
					}
					if (disposed) return;
					spawnGateway();
				})().catch(startupFailed);
			}, 400);
		};

		ctx.effect(() => {
			void (async () => {
				const firstConfig = readConfigFile(home);
				if (firstConfig.autoStart === false) {
					console.log(`${TAG} config.autoStart=false，跳过自动拉起`);
					return;
				}
				readSecretsFile(home);
				const listenPort = Number.isInteger(firstConfig.listenPort) ? firstConfig.listenPort : 18443;
				if (await isPortBound("127.0.0.1", listenPort)) {
					console.log(`${TAG} 端口 ${String(listenPort)} 已有网关在监听，不重复拉起`);
					return;
				}
				spawnGateway();
			})().catch(startupFailed);
			return () => {
				disposed = true;
				if (restartTimer !== null) clearTimeout(restartTimer);
				killChild();
			};
		}, "dsh-remote: gateway lifecycle");

		// ── 设置页路由（webServer 存在时才注册） ────────────────────
		// PLG-01：webServer 缺失或路由注册失败通常意味着安装链接断裂/宿主升级
		// 重置了 profile，日志提示运行 install.mjs --repair 体检。
		const REPAIR_HINT = "可运行 node packages/plugin/scripts/install.mjs --repair 体检并修复安装（patch 行 / node_modules 链接）";
		const webServer = typeof ctx.get === "function" ? ctx.get("webServer") : undefined;
		if (webServer !== undefined && typeof webServer.register === "function") {
			const handlers = createRouteHandlers({
				home,
				log: (line) => console.log(`${TAG} ${line}`),
				readConfig: () => readConfigFile(home),
				writeConfig: (next) => writeJsonAtomic(configPath(home), next),
				readSecrets: () => readSecretsFile(home),
				writeSecrets: (next) => writeJsonAtomic(join(home, "state", "secrets.json"), next),
				restartGateway,
				// 网关启动诊断：离线时把最近一次失败原因（stderr 尾部/退出码）带给设置卡
				gatewayDiagnostics: () => ({ lastError: lastGatewayError, lastExit: lastGatewayExit }),
				clearGatewayError: () => {
					lastGatewayError = null;
					lastGatewayExit = null;
				},
				adminRequest: async (path, method = "GET") => {
					const cfg = readConfigFile(home);
					const port = Number.isInteger(cfg.listenPort) ? cfg.listenPort : 18443;
					// P0-2：现读 adminToken 随请求携带（读不到不发头，兼容旧版网关）
					return await requestAdmin(port, path, method, undefined, readAdminToken(home));
				},
			});

			const registerRoute = (path, handler, label) => {
				try {
					ctx.effect(() => webServer.register({
						kind: "exact",
						path,
						handler: (req, res) => {
							if (forwardedGatewayRequest(req.headers)) {
								res.writeHead(403).end();
								return;
							}
							// 同源闸门：拒绝来自非本机页面的跨站请求（含远程经代理的伪造 Origin）
							const origin = req.headers.origin;
							if (origin !== undefined) {
								try {
									const parsed = new URL(origin);
									const host = parsed.hostname;
									if (!(host === "127.0.0.1" || host === "localhost" || host === "[::1]")) {
										res.writeHead(403).end();
										return;
									}
								} catch {
									res.writeHead(403).end();
									return;
								}
							}
							void handler(req, res).catch((error) => {
								console.error(`${TAG} ${label} 失败`, error);
								if (!res.headersSent) sendJsonSafe(res, { ok: false, error: String(error.message ?? error) }, 500);
							});
						},
					}), label);
				} catch (error) {
					console.error(`${TAG} 路由注册失败 ${path}`, error);
					console.warn(`${TAG} ${REPAIR_HINT}`);
				}
			};

			registerRoute("/dsh-remote/config", (req, res) => {
				if (req.method === "POST") return handlers.handleConfigPost(req, res);
				return handlers.handleConfigGet(req, res);
			}, "dsh-remote: config route");
			registerRoute("/dsh-remote/status", handlers.handleStatusGet, "dsh-remote: status route");
			registerRoute("/dsh-remote/restart", handlers.handleRestartPost, "dsh-remote: restart route");
			registerRoute("/dsh-remote/pair-code", handlers.handlePairCodePost, "dsh-remote: pair-code route");
			try {
				ctx.effect(() => webServer.register({
					kind: "exact",
					path: "/dsh-remote/ui-extensions",
					handler: (req, res) => {
						const isGet = req.method === "GET" || req.method === "HEAD";
						if (!isGet) {
							if (forwardedGatewayRequest(req.headers)) {
								res.writeHead(403).end();
								return;
							}
							const origin = req.headers.origin;
							if (origin !== undefined) {
								try {
									const host = new URL(origin).hostname;
									if (!(host === "127.0.0.1" || host === "localhost" || host === "[::1]")) {
										res.writeHead(403).end();
										return;
									}
								} catch {
									res.writeHead(403).end();
									return;
								}
							}
						}
						const task = isGet ? handlers.handleUiExtensionsGet(req, res) : handlers.handleUiExtensionsPost(req, res);
						void task.catch((error) => {
							console.error(`${TAG} ui-extensions route 失败`, error);
							if (!res.headersSent) sendJsonSafe(res, { ok: false, error: String(error.message ?? error) }, 500);
						});
					},
				}), "dsh-remote: ui-extensions route");
			} catch (error) {
				console.error(`${TAG} 路由注册失败 /dsh-remote/ui-extensions`, error);
			}
		} else {
			console.warn(`${TAG} 未检测到宿主 webServer 服务，设置页路由未注册。${REPAIR_HINT}`);
		}

		// ── 设置命名空间（settings 服务存在时才注册） ────────────────
		// 双代宿主兼容：0.1.x 用 settings.register(ns, schema, {applies:'live'})
		// 挂命名空间（dsh-settings-file 的 SettingsForms）；0.2.0 起 SettingsForms
		// 移除了 register（设置页改由 describe()/configure() 从 Loader 条目投影、
		// 客户端卡片槽换 settings.plugins.tab），退化为 configure({auto:true})。
		// 卡片本体由客户端半边的双槽位注册承载，两条路径都不影响网关与设置卡。
		const settings = typeof ctx.get === "function" ? ctx.get("settings") : undefined;
		if (settings !== undefined && typeof settings.register === "function") {
			try {
				settings.register("dsh-remote", buildSettingsSchema(), { applies: "live" });
			} catch (error) {
				console.error(`${TAG} settings.register 失败`, error);
			}
		} else if (settings !== undefined && typeof settings.configure === "function") {
			try {
				if (typeof ctx.effect === "function") {
					ctx.effect(() => {
						const dispose = settings.configure({ auto: true });
						return typeof dispose === "function" ? dispose : undefined;
					}, "dsh-remote: settings policy");
				} else {
					settings.configure({ auto: true });
				}
			} catch (error) {
				console.warn(`${TAG} settings.configure 失败（0.2+ 宿主设置页自动表单降级，不影响网关与设置卡）：${String(error.message ?? error)}`);
			}
		}
	},
};

function sendJsonSafe(res, payload, status) {
	try {
		res.writeHead(status, { "content-type": "application/json" });
		res.end(JSON.stringify(payload));
	} catch {}
}

/**
 * settings.register 需要的可调用 schema（parse + toJSON + ~standard）。
 *
 * PLG-02：字段与真实 GatewayConfig 的面板可编辑项对齐（参照
 * src/client/index.tsx 表单）：autoStart / listenHost / upstreamPort /
 * autoFixUpstreamPort / frp.{enabled,entryEnabled,serverAddr,serverPort,remotePort,mode,name}。
 * 历史残留的 frpEnabled/serverAddr 扁平字段不再存在，但输入里出现时做
 * 向后兼容归一化到 frp.*。校验与 config-schema.js 的 validateConfigPatch
 * 共用单一真相源（该文件与网关 config.ts/frp.ts 规则同步，见其头注）。
 * 协议结构（可调用 parse / ~standard.validate / toJSON）为宿主 dsh-settings
 * 的硬依赖，不得改动。
 */
function buildSettingsSchema() {
	const defaults = DISPLAY_DEFAULTS;
	const parse = (input) => {
		const raw = input !== null && typeof input === "object" && !Array.isArray(input) ? input : {};
		// 向后兼容：旧版扁平字段归一化进 frp.*（仅在未提供新结构时生效）
		const normalized = { ...raw };
		if (normalized.frp === undefined && (normalized.frpEnabled !== undefined || normalized.serverAddr !== undefined)) {
			normalized.frp = {};
			if (typeof normalized.frpEnabled === "boolean") normalized.frp.enabled = normalized.frpEnabled;
			if (typeof normalized.serverAddr === "string") normalized.frp.serverAddr = normalized.serverAddr;
		}
		delete normalized.frpEnabled;
		delete normalized.serverAddr;
		// 密钥（authToken/visitorKey）存 state/secrets.json，不进设置命名空间
		delete normalized.authToken;
		delete normalized.visitorKey;
		// 单一真相源校验；非法输入不抛错，逐字段回落面板默认值
		const verdict = validateConfigPatch(normalized);
		const patch = verdict.ok ? verdict.patch : {};
		const frpPatch = patch.frp ?? {};
		return {
			autoStart: typeof patch.autoStart === "boolean" ? patch.autoStart : defaults.autoStart,
			listenHost: typeof patch.listenHost === "string" ? patch.listenHost : defaults.listenHost,
			upstreamPort: Number.isInteger(patch.upstreamPort) ? patch.upstreamPort : defaults.upstreamPort,
			autoFixUpstreamPort: typeof patch.autoFixUpstreamPort === "boolean"
				? patch.autoFixUpstreamPort
				: defaults.autoFixUpstreamPort,
			frp: {
				enabled: typeof frpPatch.enabled === "boolean" ? frpPatch.enabled : defaults.frp.enabled,
				entryEnabled: typeof frpPatch.entryEnabled === "boolean" ? frpPatch.entryEnabled : defaults.frp.entryEnabled,
				serverAddr: typeof frpPatch.serverAddr === "string" ? frpPatch.serverAddr : "",
				serverPort: Number.isInteger(frpPatch.serverPort) ? frpPatch.serverPort : defaults.frp.serverPort,
				remotePort: Number.isInteger(frpPatch.remotePort) ? frpPatch.remotePort : defaults.frp.remotePort,
				mode: typeof frpPatch.mode === "string" ? frpPatch.mode : defaults.frp.mode,
				name: typeof frpPatch.name === "string" ? frpPatch.name : defaults.frp.name,
			},
		};
	};
	return Object.assign(parse, {
		"~standard": {
			version: 1,
			vendor: "dsh-remote",
			validate(value) {
				return { value: parse(value) };
			},
		},
		toJSON: () => ({
			type: "object",
			properties: {
				autoStart: { type: "boolean", default: defaults.autoStart, title: "DSH 启动时自动拉起网关" },
				listenHost: {
					type: "string",
					enum: ["127.0.0.1", "0.0.0.0", "::1"],
					default: defaults.listenHost,
					title: "网关监听地址",
				},
				upstreamPort: { type: "integer", minimum: 1, maximum: 65535, default: defaults.upstreamPort, title: "上游 DSH 端口" },
				autoFixUpstreamPort: { type: "boolean", default: defaults.autoFixUpstreamPort, title: "上游端口失配时自动探测回写" },
				frp: {
					type: "object",
					title: "frp 隧道",
					properties: {
						enabled: { type: "boolean", default: defaults.frp.enabled, title: "启用 frp 隧道" },
						entryEnabled: { type: "boolean", default: defaults.frp.entryEnabled, title: "同时启用公网端口映射" },
						serverAddr: { type: "string", default: "", title: "VPS 地址" },
						serverPort: { type: "integer", minimum: 1, maximum: 65535, default: defaults.frp.serverPort, title: "控制端口" },
						remotePort: { type: "integer", minimum: 1, maximum: 65535, default: defaults.frp.remotePort, title: "公网入口端口" },
						mode: { type: "string", enum: ["entry", "stcp", "xtcp"], default: defaults.frp.mode, title: "隧道形态" },
						name: { type: "string", default: defaults.frp.name, title: "隧道名" },
					},
				},
			},
		}),
	});
}

export { plugin_default as default, upstreamPortHintFrom };
