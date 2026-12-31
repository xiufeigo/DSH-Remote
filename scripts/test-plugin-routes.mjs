#!/usr/bin/env node
/**
 * 插件宿主路由逻辑单测（不启动任何服务，依赖全注入）。
 * 覆盖：配置补丁校验、合并语义、config POST 写盘+重启联动、
 * status 降级、pair-code 转发成功/失败。
 */

import assert from "node:assert/strict";
import test from "node:test";
import { mkdir, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
import { join } from "node:path";
import plugin, { createRouteHandlers, readTunnelSnapshot, resolveRemoteHome } from "../packages/plugin/lib/index.js";
import { validateConfigPatch, mergeConfigFile, DISPLAY_DEFAULTS } from "../packages/plugin/lib/config-schema.js";
// PLG-03：假 req/res 与临时目录收敛到 scripts/test-harness.mjs。
import { fakeHttpRequest, fakeHttpResponse, makeTempHome } from "./test-harness.mjs";

/** 兼容旧断言结构（status/body/headers 挂在 .calls 上），实现委托 harness fakeHttpResponse。 */
function fakeRes() {
	const res = fakeHttpResponse();
	return { calls: res, writeHead: res.writeHead, end: res.end };
}

function fakeReq(body) {
	return fakeHttpRequest(body);
}

test("validateConfigPatch：白名单与类型校验", () => {
	const bad = validateConfigPatch({ evil: 1, upstreamPort: "abc", listenHost: "evil.com", frp: { serverAddr: "a b" } });
	assert.equal(bad.ok, false);
	assert.ok(bad.errors.some((e) => e.includes("evil")));
	assert.ok(bad.errors.some((e) => e.includes("upstreamPort")));
	assert.ok(bad.errors.some((e) => e.includes("listenHost")));
	assert.ok(bad.errors.some((e) => e.includes("serverAddr")));

	const good = validateConfigPatch({
		upstreamPort: 52392,
		autoStart: false,
		listenHost: "0.0.0.0",
		frp: { enabled: true, serverAddr: "1.2.3.4", serverPort: 7000, remotePort: 8443 },
	});
	assert.equal(good.ok, true);
	assert.deepEqual(good.patch.frp, { enabled: true, serverAddr: "1.2.3.4", serverPort: 7000, remotePort: 8443 });
	assert.deepEqual(good.secrets, {});

	// 端口边界
	assert.equal(validateConfigPatch({ listenPort: 0 }).ok, false);
	assert.equal(validateConfigPatch({ listenPort: 65536 }).ok, false);
	assert.equal(validateConfigPatch({ listenPort: 65535 }).ok, true);
});

test("validateConfigPatch：登录密钥与访客密钥进 secrets 不进 config", () => {
	const ok = validateConfigPatch({
		authToken: "frps-token",
		visitorKey: "visitor-secret-key1",
		frp: { enabled: true, serverAddr: "1.2.3.4", serverPort: 7000, mode: "xtcp" },
	});
	assert.equal(ok.ok, true);
	assert.equal(ok.patch.frp.mode, "xtcp");
	assert.deepEqual(ok.secrets, { authToken: "frps-token", visitorKey: "visitor-secret-key1" });
	assert.equal(ok.patch.authToken, undefined);

	const bad = validateConfigPatch({ authToken: "has\nnewline" });
	assert.equal(bad.ok, false);
	assert.equal(validateConfigPatch({ visitorKey: "   " }).ok, false);
	// 下限 8 位：trim 后不足 8 位拒绝，恰好 8 位通过
	assert.equal(validateConfigPatch({ visitorKey: "visit-k" }).ok, false);
	assert.deepEqual(validateConfigPatch({ visitorKey: "12345678" }).secrets, { visitorKey: "12345678" });
	// 首尾空白由 trim 归一；内部空格仍拒绝（可见 ASCII 不含空格）
	assert.equal(validateConfigPatch({ visitorKey: "visit key" }).ok, false);
	assert.deepEqual(validateConfigPatch({ visitorKey: " visitor-key-ok!! " }).secrets, { visitorKey: "visitor-key-ok!!" });
});

test("validateConfigPatch：frp.mode 白名单", () => {
	for (const mode of ["entry", "stcp", "xtcp"]) {
		const ok = validateConfigPatch({ frp: { mode } });
		assert.equal(ok.ok, true, `${mode} 应合法：${JSON.stringify(ok)}`);
		assert.deepEqual(ok.patch.frp, { mode });
	}
	const bad = validateConfigPatch({ frp: { mode: "tcp" } });
	assert.equal(bad.ok, false);
	assert.ok(bad.errors.some((e) => e.includes("frp.mode")));
});

test("公网映射开关：显式布尔值，端口保留，关闭不改访客模式", () => {
	for (const entryEnabled of [true, false]) {
		const result = validateConfigPatch({ frp: { entryEnabled, remotePort: 9443 } });
		assert.equal(result.ok, true);
		const next = mergeConfigFile({ frp: { enabled: true, mode: "xtcp", name: "pc" } }, result.patch);
		assert.deepEqual(next.frp, { enabled: true, mode: "xtcp", name: "pc", entryEnabled, remotePort: 9443 });
	}
	for (const entryEnabled of ["true", 1, null]) {
		assert.equal(validateConfigPatch({ frp: { entryEnabled } }).ok, false);
	}
	for (const remotePort of [0, 65536, 9443.5, "9443"]) {
		assert.equal(validateConfigPatch({ frp: { entryEnabled: true, remotePort } }).ok, false);
	}
});

test("validateConfigPatch：frp.name 白名单与归一化", () => {
	const ok = validateConfigPatch({ frp: { name: " dsh-alice " } });
	assert.equal(ok.ok, true);
	assert.equal(ok.patch.frp.name, "dsh-alice");

	const empty = validateConfigPatch({ frp: { name: "  " } });
	assert.equal(empty.ok, true);
	assert.equal(empty.patch.frp.name, "dsh-remote");

	const badName = validateConfigPatch({ frp: { name: "我的电脑" } });
	assert.equal(badName.ok, false);
	assert.ok(badName.errors.some((e) => e.includes("隧道名")));

	const unknown = validateConfigPatch({ frp: { tunnel: "x" } });
	assert.equal(unknown.ok, false);
	assert.ok(unknown.errors.some((e) => e.includes("未知 frp")));
});

test("mergeConfigFile：顶层浅覆盖 + frp 深合并", () => {
	const current = { listenPort: 18443, upstreamPort: 52392, frp: { enabled: false, serverPort: 7000, remotePort: 8443 } };
	const next = mergeConfigFile(current, { upstreamPort: 9999, frp: { enabled: true, serverAddr: "v.example" } });
	assert.equal(next.upstreamPort, 9999);
	assert.equal(next.listenPort, 18443, "未提交的键保持不变");
	assert.equal(next.frp.enabled, true);
	assert.equal(next.frp.serverAddr, "v.example");
	assert.equal(next.frp.serverPort, 7000, "frp 未提交的键保持不变");
});

test("配置或密钥读取出错时不写盘、不重启，错误响应不携带密钥片段", async (t) => {
	const home = await makeTempHome("dshr-unreadable-");
	const previous = process.env.DSH_REMOTE_HOME;
	process.env.DSH_REMOTE_HOME = home;
	const disposers = [];
	t.after(() => {
		for (const dispose of disposers) dispose?.();
		if (previous === undefined) delete process.env.DSH_REMOTE_HOME;
		else process.env.DSH_REMOTE_HOME = previous;
	});
	const routes = new Map();
	const server = { register(route) { routes.set(route.path, route.handler); } };
	const config = join(home, "config.json");
	const secrets = join(home, "state", "secrets.json");
	const goodConfig = '{"autoStart":false,"listenPort":0}';
	const malformed = '{"private":"must-not-leak",';
	await mkdir(join(home, "state"), { recursive: true });
	await writeFile(config, malformed);
	plugin.apply({
		get: (name) => name === "webServer" ? server : undefined,
		effect(setup) { disposers.push(setup()); },
	});
	for (const [configText, secretsText, field] of [
		[malformed, "{}", "config.json"], ['{"frp":[]}', "{}", "config.json"],
		[goodConfig, malformed, "secrets.json"], [goodConfig, "null", "secrets.json"],
	]) {
		await writeFile(config, configText);
		await writeFile(secrets, secretsText);
		for (const [path, method] of [["config", "GET"], ["config", "POST"], ["restart", "POST"]]) {
			const req = fakeHttpRequest('{"upstreamPort":12345}', { method });
			const response = await new Promise((resolve) => {
				const res = fakeHttpResponse();
				routes.get(`/dsh-remote/${path}`)(req, { writeHead: res.writeHead, end(body) { res.end(body); resolve(res); } });
			});
			assert.equal(response.status, 500);
			assert.ok(JSON.parse(response.body).error.includes(field));
			assert.ok(!response.body.includes("must-not-leak"));
		}
		assert.equal(await readFile(config, "utf8"), configText);
		assert.equal(await readFile(secrets, "utf8"), secretsText);
	}
});

test("无法读取密钥时保存路径不写任一文件，不触发重启", async () => {
	const effects = [];
	const handlers = createRouteHandlers({
		readConfig: () => ({}),
		readSecrets() { throw Object.assign(new Error("EACCES"), { code: "EACCES" }); },
		writeConfig: () => effects.push("config"),
		writeSecrets: () => effects.push("secrets"),
		restartGateway: () => effects.push("restart"),
	});
	await assert.rejects(handlers.handleConfigPost(fakeReq('{"upstreamPort":12345}'), fakeRes()), /EACCES/);
	assert.deepEqual(effects, []);
});

test("handleConfigPost：合法补丁 → 写盘 + 重启联动", async () => {
	const home = await makeTempHome("dshr-routes-");
	let written = null;
	let restarts = 0;
	const handlers = createRouteHandlers({
		home,
		log: () => {},
		readConfig: () => ({ upstreamPort: 52392, frp: { enabled: false, serverPort: 7000, remotePort: 8443 } }),
		writeConfig: async (next) => {
			written = next;
		},
		restartGateway: () => {
			restarts += 1;
		},
		adminRequest: async () => undefined,
	});

	const res = fakeRes();
	await handlers.handleConfigPost(
		fakeReq(JSON.stringify({ frp: { enabled: true, serverAddr: "5.6.7.8", mode: "xtcp", entryEnabled: true, remotePort: 9443 } })),
		res,
	);
	assert.equal(res.calls.status, 200);
	assert.equal(JSON.parse(res.calls.body).ok, true);
	assert.equal(written.frp.enabled, true);
	assert.equal(written.frp.serverAddr, "5.6.7.8");
	assert.equal(written.frp.serverPort, 7000);
	assert.equal(written.frp.mode, "xtcp");
	assert.equal(written.frp.entryEnabled, true);
	assert.equal(written.frp.remotePort, 9443);
	assert.equal(restarts, 1, "保存后必须联动重启网关");
	await rm(home, { recursive: true, force: true });
});

test("handleConfigPost：仅公网模式也保存自定义访客密钥，密钥不进 config", async () => {
	let writtenConfig = null;
	let writtenSecrets = null;
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ frp: { enabled: false } }),
		writeConfig: async (next) => { writtenConfig = next; },
		readSecrets: () => ({}),
		writeSecrets: async (next) => { writtenSecrets = next; },
		restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	const res = fakeRes();
	await handlers.handleConfigPost(
		fakeReq(JSON.stringify({
			frp: { enabled: true, serverAddr: "9.9.9.9", serverPort: 7000, mode: "entry" },
			authToken: "login-key",
			visitorKey: "visitor-key-ok!!",
		})),
		res,
	);
	assert.equal(res.calls.status, 200);
	assert.equal(writtenConfig.frp.enabled, true);
	assert.equal(writtenConfig.frp.serverAddr, "9.9.9.9");
	assert.equal(writtenConfig.authToken, undefined);
	assert.deepEqual(writtenSecrets, { frpAuthToken: "login-key", frpVisitorKey: "visitor-key-ok!!" });
});

test("handleConfigPost：写密钥时保留 secrets.json 的未知字段（adminToken/accessTokenHash）", async () => {
	// P0-2 联动：网关把 adminToken（管理端点共享密钥）与 accessTokenHash
	// （edge 门禁哈希）也存在 state/secrets.json。插件保存密钥时整体重写
	// 只留两个 frp 键会把它们抹掉 —— 重启前插件自己就 403，edge 门禁哈希丢失。
	let writtenSecrets = null;
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ frp: { enabled: false } }),
		writeConfig: async () => {},
		readSecrets: () => ({
			frpAuthToken: "old-login",
			frpVisitorKey: "old-visit",
			adminToken: "gw-admin-shared-secret",
			accessTokenHash: "sha256hex",
		}),
		writeSecrets: async (next) => { writtenSecrets = next; },
		restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	const res = fakeRes();
	await handlers.handleConfigPost(
		fakeReq(JSON.stringify({
			frp: { enabled: true, serverAddr: "9.9.9.9", serverPort: 7000, mode: "xtcp" },
			authToken: "login-key",
			visitorKey: "visitor-key-ok!!",
		})),
		res,
	);
	assert.equal(res.calls.status, 200);
	assert.equal(writtenSecrets.frpAuthToken, "login-key", "提交的登录密钥生效");
	assert.equal(writtenSecrets.frpVisitorKey, "visitor-key-ok!!", "提交的访客密钥生效");
	assert.equal(writtenSecrets.adminToken, "gw-admin-shared-secret",
		"P0-2 adminToken 必须原样保留（整体重写会抹掉网关门禁密钥 → 保存后插件请求全 403）");
	assert.equal(writtenSecrets.accessTokenHash, "sha256hex", "accessTokenHash 必须原样保留（edge 门禁哈希）");
});

test("writeJsonAtomic：tab 缩进落盘 + 0600 + 无 tmp 残留（P2-7/GW-07）", async () => {
	const { writeJsonAtomic } = await import("../packages/plugin/lib/index.js");
	assert.equal(typeof writeJsonAtomic, "function", "writeJsonAtomic 应作为模块导出（便于单测）");
	const dir = await makeTempHome("dshr-atomic-");
	const target = join(dir, "state", "secrets.json");
	await writeJsonAtomic(target, { a: 1, nested: { b: 2 } });
	assert.equal(
		await readFile(target, "utf8"),
		`${JSON.stringify({ a: 1, nested: { b: 2 } }, null, "\t")}\n`,
		"落盘格式必须与网关 Store.writeAtomic 一致（tab 缩进 + 尾随换行）",
	);
	const stateEntries = await readdir(join(dir, "state"));
	assert.deepEqual(stateEntries, ["secrets.json"], "成功路径不得残留 .tmp-* 临时文件（GW-01）");
	if (process.platform !== "win32") {
		const mode = (await stat(target)).mode & 0o777;
		assert.equal(mode, 0o600, "POSIX 敏感文件必须 0600（rename 不得回退 umask 默认 0644）");
	}
	await rm(dir, { recursive: true, force: true });
});

test("handleConfigPost：非法补丁 → 400 且不写盘不重启", async () => {
	let written = null;
	let restarts = 0;
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({}),
		writeConfig: async (next) => {
			written = next;
		},
		restartGateway: () => {
			restarts += 1;
		},
		adminRequest: async () => undefined,
	});
	const res = fakeRes();
	await handlers.handleConfigPost(fakeReq(JSON.stringify({ hack: true })), res);
	assert.equal(res.calls.status, 400);
	assert.equal(written, null);
	assert.equal(restarts, 0);

	const res2 = fakeRes();
	await handlers.handleConfigPost(fakeReq("not-json"), res2);
	assert.equal(res2.calls.status, 400);
});

test("handleStatusGet：网关离线时降级", async () => {
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ listenPort: 18443, upstreamPort: 52392 }),
		writeConfig: async () => {},
		restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	const payload = JSON.parse(res.calls.body);
	assert.equal(payload.gatewayRunning, false);
	assert.equal(payload.deviceCount, null);
	assert.equal(payload.config.upstreamPort, 52392);
});

test("handleStatusGet：网关在线时聚合数据", async () => {
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ listenPort: 18443 }),
		writeConfig: async () => {},
		restartGateway: () => {},
		adminRequest: async (path) => {
			if (path === "/__dsh_remote__/admin/status") {
				return { status: 200, body: JSON.stringify({ port: 18443, certFingerprint: "AB12" }) };
			}
			if (path === "/__dsh_remote__/admin/devices") {
				return { status: 200, body: JSON.stringify({ devices: [{ id: "a" }, { id: "b", revokedAt: "x" }] }) };
			}
			return undefined;
		},
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	const payload = JSON.parse(res.calls.body);
	assert.equal(payload.gatewayRunning, true);
	assert.equal(payload.gateway.certFingerprint, "AB12");
	assert.equal(payload.deviceCount, 1, "已吊销设备不计数");
});

test("handleStatusGet：网关离线时带出最近一次启动失败原因", async () => {
	let cleared = 0;
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ listenPort: 18443 }),
		writeConfig: async () => {},
		restartGateway: () => {},
		adminRequest: async () => undefined,
		gatewayDiagnostics: () => ({ lastError: "已有网关实例在运行（pid=9764）", lastExit: { code: 1 } }),
		clearGatewayError: () => { cleared += 1; },
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	const payload = JSON.parse(res.calls.body);
	assert.equal(payload.gatewayRunning, false);
	assert.equal(payload.gatewayLastError, "已有网关实例在运行（pid=9764）");
	assert.equal(payload.gatewayLastExit.code, 1);
	assert.equal(cleared, 0, "离线时不应清空失败记录");
});

test("handleStatusGet：网关在线时清空启动失败记录", async () => {
	let cleared = 0;
	const handlers = createRouteHandlers({
		home: ".",
		log: () => {},
		readConfig: () => ({ listenPort: 18443 }),
		writeConfig: async () => {},
		restartGateway: () => {},
		adminRequest: async (path) => path === "/__dsh_remote__/admin/status"
			? { status: 200, body: JSON.stringify({ port: 18443 }) }
			: { status: 200, body: JSON.stringify({ devices: [] }) },
		gatewayDiagnostics: () => ({ lastError: "旧错误", lastExit: { code: 1 } }),
		clearGatewayError: () => { cleared += 1; },
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	const payload = JSON.parse(res.calls.body);
	assert.equal(payload.gatewayRunning, true);
	assert.equal(payload.gatewayLastError, null);
	assert.equal(cleared, 1, "网关能应答管理端点即应清空启动失败记录");
});

test("readTunnelSnapshot：解析 xtcp + stcp 双 proxy", async () => {
	const dir = await makeTempHome("dshr-tun-");
	await mkdir(join(dir, "frp"), { recursive: true });
	await writeFile(join(dir, "frp", "frpc.toml"), `# generated
serverAddr = "8.138.19.15"
serverPort = 7180

[[proxies]]
name = "dsh-remote-stcp"
type = "stcp"

[[proxies]]
name = "dsh-remote"
type = "xtcp"

[[proxies]]
name = "dsh-remote-entry"
type = "tcp"
remotePort = 9443
`);
	const snap = readTunnelSnapshot(dir);
	assert.equal(snap.serverAddr, "8.138.19.15");
	assert.equal(snap.serverPort, 7180);
	assert.equal(snap.dualProxy, true);
	assert.deepEqual(snap.proxies.map((p) => `${p.name}:${p.type}`), ["dsh-remote-stcp:stcp", "dsh-remote:xtcp", "dsh-remote-entry:tcp"]);
	assert.equal(snap.proxies[2].remotePort, 9443);
	assert.equal(readTunnelSnapshot(join(dir, "missing")), null);
	await rm(dir, { recursive: true, force: true });
});

test("handleStatusGet：附带磁盘上的 tunnel 快照", async () => {
	const dir = await makeTempHome("dshr-st-");
	await mkdir(join(dir, "frp"), { recursive: true });
	await writeFile(join(dir, "frp", "frpc.toml"), `serverAddr = "1.2.3.4"
serverPort = 7100

[[proxies]]
name = "dsh-remote-stcp"
type = "stcp"

[[proxies]]
name = "dsh-remote"
type = "xtcp"
`);
	const handlers = createRouteHandlers({
		home: dir,
		log: () => {},
		readConfig: () => ({ listenPort: 18443, frp: { enabled: true } }),
		writeConfig: async () => {},
		restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	const payload = JSON.parse(res.calls.body);
	assert.equal(payload.tunnel.dualProxy, true);
	assert.equal(payload.tunnel.serverAddr, "1.2.3.4");
	assert.equal(payload.tunnel.serverPort, 7100);
	await rm(dir, { recursive: true, force: true });
});

test("handlePairCodePost：转发成功与失败", async () => {
	const ok = createRouteHandlers({
		home: ".", log: () => {}, readConfig: () => ({}), writeConfig: async () => {}, restartGateway: () => {},
		adminRequest: async () => ({ status: 200, body: JSON.stringify({ code: "ABCD-1234", expiresAt: "t" }) }),
	});
	const res1 = fakeRes();
	await ok.handlePairCodePost(fakeReq(), res1);
	const payload = JSON.parse(res1.calls.body);
	assert.equal(payload.ok, true);
	assert.equal(payload.code, "ABCD-1234");

	const down = createRouteHandlers({
		home: ".", log: () => {}, readConfig: () => ({}), writeConfig: async () => {}, restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	const res2 = fakeRes();
	await down.handlePairCodePost(fakeReq(), res2);
	assert.equal(res2.calls.status, 502);
});

test("停用 frp 时不展示磁盘残留的公网配置", async () => {
	const dir = await makeTempHome("dshr-disabled-");
	await mkdir(join(dir, "frp"), { recursive: true });
	await writeFile(join(dir, "frp", "frpc.toml"), '[[proxies]]\nname = "old-entry"\ntype = "tcp"\nremotePort = 9443\n');
	const handlers = createRouteHandlers({
		home: dir, log: () => {}, readConfig: () => ({ frp: { enabled: false } }),
		writeConfig: async () => {}, restartGateway: () => {},
		adminRequest: async () => ({ status: 200, body: '{"frp":{"running":false}}' }),
	});
	const res = fakeRes();
	await handlers.handleStatusGet(fakeReq(), res);
	assert.equal(JSON.parse(res.calls.body).tunnel, null);
	await rm(dir, { recursive: true, force: true });
});

test("resolveRemoteHome：显式环境变量优先", () => {
	const saved = process.env.DSH_REMOTE_HOME;
	process.env.DSH_REMOTE_HOME = "C:\\tmp\\dshr-x";
	assert.equal(resolveRemoteHome(), "C:\\tmp\\dshr-x");
	if (saved === undefined) delete process.env.DSH_REMOTE_HOME;
	else process.env.DSH_REMOTE_HOME = saved;
});

test("DISPLAY_DEFAULTS 与网关 DEFAULT_CONFIG 对齐抽查", async () => {
	const { DEFAULT_CONFIG } = await import("../packages/gateway/src/config.ts");
	assert.equal(DISPLAY_DEFAULTS.listenPort, DEFAULT_CONFIG.listenPort);
	assert.equal(DISPLAY_DEFAULTS.upstreamPort, DEFAULT_CONFIG.upstreamPort);
	assert.equal(DISPLAY_DEFAULTS.frp.serverPort, DEFAULT_CONFIG.frp.serverPort);
	assert.equal(DISPLAY_DEFAULTS.frp.remotePort, DEFAULT_CONFIG.frp.remotePort);
	assert.equal(DISPLAY_DEFAULTS.frp.entryEnabled, DEFAULT_CONFIG.frp.entryEnabled);
	assert.equal(DISPLAY_DEFAULTS.frp.mode, "xtcp", "插件面板缺省形态为 xtcp（访客密钥连入）");
	assert.equal(DISPLAY_DEFAULTS.frp.name, "dsh-remote");
	assert.equal(DEFAULT_CONFIG.frp.mode, "entry", "网关文件缺省仍为 entry，避免未写 mode 的历史部署被改写");
	assert.equal(DISPLAY_DEFAULTS.autoFixUpstreamPort, DEFAULT_CONFIG.autoFixUpstreamPort);
});

test("ui-extensions：校验消毒、落盘读取与网关转发读放行", async () => {
	const dir = await makeTempHome("dshr-uiext-");
	const handlers = createRouteHandlers({
		home: dir, log: () => {}, readConfig: () => ({}), writeConfig: async () => {}, restartGateway: () => {},
		adminRequest: async () => undefined,
	});
	// 初始为空
	const resEmpty = fakeRes();
	await handlers.handleUiExtensionsGet(fakeReq(), resEmpty);
	assert.deepEqual(JSON.parse(resEmpty.calls.body), { ok: true, updatedAt: 0, catalog: null });

	// POST 消毒：剔除内置项与不安全 SVG，保留合法第三方项
	const resPost = fakeRes();
	await handlers.handleUiExtensionsPost(fakeReq(JSON.stringify({
		catalog: {
			bootRev: "abc123",
			sidebarPanels: [
				{ panelId: "diagnostic-tutor-board", packageName: "dsh-grind", label: "学习", order: 42, svgMarkup: '<svg viewBox="0 0 16 16"><rect x="1.5" y="2.5" width="13" height="9" rx="1.5"/></svg>' },
				{ panelId: "@deepseek-ai/builtin", packageName: "@deepseek-ai/builtin", label: "内置", order: 1 },
				{ panelId: "evil-svg", packageName: "evil-pkg", label: "坏图标", order: 50, svgMarkup: '<svg onload="alert(1)"></svg>' },
			],
			rightTabs: [{ tabKindId: "diagnostic-tutor-mirror", packageName: "dsh-grind", title: "导师白板" }],
			detailActions: [{ actionId: "pstack", packageName: "dsh-pstack", label: "配置", slotKind: "plugins.detail.actions" }],
			toolViews: [{ toolName: "tutor_ask", packageName: "dsh-grind", targetPanelId: "diagnostic-tutor-board" }],
		},
	})), resPost);
	assert.equal(resPost.calls.status, 200);
	const saved = JSON.parse(resPost.calls.body).catalog;
	assert.equal(saved.bootRev, "abc123");
	assert.equal(saved.sidebarPanels.length, 2);
	assert.equal(saved.sidebarPanels[0].label, "学习");
	assert.ok(saved.sidebarPanels[0].svgMarkup.startsWith("<svg"));
	assert.equal(saved.sidebarPanels[1].svgMarkup, undefined);
	assert.equal(saved.rightTabs[0].title, "导师白板");
	assert.equal(saved.detailActions[0].label, "配置");
	assert.equal(saved.toolViews[0].toolName, "tutor_ask");

	// 通过模拟 webServer 验证 GET 允许 x-forwarded-host、POST 拒绝 x-forwarded-host
	const routes = new Map();
	const disposers = [];
	const prevHome = process.env.DSH_REMOTE_HOME;
	process.env.DSH_REMOTE_HOME = dir;
	try {
		plugin.apply({
			get(name) {
				if (name === "webServer") return { register(route) { routes.set(route.path, route.handler); return () => {}; } };
				return undefined;
			},
			effect(fn) { disposers.push(fn()); },
		});
		const routeHandler = routes.get("/dsh-remote/ui-extensions");
		assert.equal(typeof routeHandler, "function");
		const fwdGetRes = fakeRes();
		await new Promise((resolve) => {
			const res = {
				headersSent: false,
				writeHead(s, h) { fwdGetRes.writeHead(s, h); this.headersSent = true; return this; },
				end(b) { fwdGetRes.end(b); resolve(); },
			};
			routeHandler({ method: "GET", headers: { "x-forwarded-host": "remote.example.com" } }, res);
		});
		assert.equal(fwdGetRes.calls.status, 200);
		assert.equal(JSON.parse(fwdGetRes.calls.body).catalog.sidebarPanels[0].label, "学习");

		const fwdPostRes = fakeRes();
		routeHandler({ method: "POST", headers: { "x-forwarded-host": "remote.example.com" } }, fwdPostRes);
		assert.equal(fwdPostRes.calls.status, 403);
	} finally {
		for (const d of disposers) d?.();
		if (prevHome === undefined) delete process.env.DSH_REMOTE_HOME;
		else process.env.DSH_REMOTE_HOME = prevHome;
		await rm(dir, { recursive: true, force: true });
	}
});
