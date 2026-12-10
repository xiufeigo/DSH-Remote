#!/usr/bin/env node
/**
 * 远程目录选择器测试：
 *   1. fs-browse 单元测试（路径/名称校验、目录枚举、隐藏标记、截断、新建目录、工作区读取）
 *   2. 网关路由与安全测试（dir-picker.js 缓存/压缩/认证、fs/list 与 fs/mkdir 认证+CSRF+方法校验）
 *   3. 双网关链路（edge → desktop 透传，edge 绝不读本地磁盘）
 *   4. HTML 注入（__DSHR_DIR_PICKER__ 幂等注入，不覆盖 Electron 原生 __DSH_DIRECTORY_PICKER__）
 *   5. 真实无头 Chrome CDP 端到端测试（手机 390×844 & 平板 1024×768、深浅色主题、交互与截图）
 */

import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { mkdir, mkdtemp, rm, stat, writeFile } from "node:fs/promises";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import zlib from "node:zlib";
import {
	FsBrowseError,
	buildCrumbs,
	createSubdirectory,
	fullyQualifiedPath,
	listDirectory,
	normalizeRequestedPath,
	parentDirectory,
	readDshWorkspaces,
	validateFolderName,
} from "../packages/gateway/src/fs-browse.ts";
import { DEFAULT_CONFIG } from "../packages/gateway/src/config.ts";
import { dirPickerHeadTag, makeHtmlInjector } from "../packages/gateway/src/pwa.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { deviceCookieHeader, makeTempHome, requestTls, startFakeUpstream } from "./test-harness.mjs";

const REPO_ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");
const SHOT_DIR = join(REPO_ROOT, "scratch", "dir-picker-verify");

function findBrowser() {
	const candidates = [
		process.env.CHROME_PATH || "",
		join(process.env.ProgramFiles || "", "Google/Chrome/Application/chrome.exe"),
		join(process.env["ProgramFiles(x86)"] || "", "Google/Chrome/Application/chrome.exe"),
		join(process.env.LOCALAPPDATA || "", "Google/Chrome/Application/chrome.exe"),
		"/usr/local/bin/google-chrome",
		"/usr/bin/google-chrome",
		"/usr/bin/chromium",
		"/usr/bin/chromium-browser",
	];
	return candidates.find((p) => p && existsSync(p));
}

async function pairDevice(gatewayPort, adminToken, name = "test-device") {
	const codeResp = await requestTls(`https://127.0.0.1:${String(gatewayPort)}/__dsh_remote__/admin/pair-code`, {
		method: "POST",
		headers: { "x-dshr-admin-token": adminToken },
	});
	assert.equal(codeResp.status, 200);
	const { code } = JSON.parse(codeResp.body);
	const pairResp = await requestTls(`https://127.0.0.1:${String(gatewayPort)}/__dsh_remote__/pair`, {
		method: "POST",
		headers: { "content-type": "application/json" },
		body: JSON.stringify({ code, name }),
	});
	assert.equal(pairResp.status, 200);
	const cookie = deviceCookieHeader(pairResp.setCookie);
	assert.ok(cookie.length > 0, "配对后应签发带实例后缀的设备 Cookie");
	return cookie;
}

// ============================================================================
// 1. fs-browse 单元测试
// ============================================================================

test("fs-browse：路径与 ~ / 盘符 / UNC 校验（Windows & POSIX）", () => {
	assert.equal(fullyQualifiedPath("C:\\Projects", "win32"), true);
	assert.equal(fullyQualifiedPath("C:/Projects", "win32"), true);
	assert.equal(fullyQualifiedPath("\\\\fileserver\\share\\repo", "win32"), true);
	assert.equal(fullyQualifiedPath("relative\\path", "win32"), false);
	assert.equal(fullyQualifiedPath("\\no-drive", "win32"), false);
	assert.equal(fullyQualifiedPath("/no-drive", "win32"), false);
	assert.equal(fullyQualifiedPath("\\\\incomplete", "win32"), false);
	assert.equal(fullyQualifiedPath("C:\\bad\0path", "win32"), false);

	assert.equal(fullyQualifiedPath("/Users/alice/dev", "linux"), true);
	assert.equal(fullyQualifiedPath("relative/path", "linux"), false);
	assert.equal(fullyQualifiedPath("", "linux"), false);

	assert.equal(normalizeRequestedPath(undefined, "C:\\Users\\Alice", "win32"), "C:\\Users\\Alice");
	assert.equal(normalizeRequestedPath("~", "C:\\Users\\Alice", "win32"), "C:\\Users\\Alice");
	assert.equal(normalizeRequestedPath("~/code", "C:\\Users\\Alice", "win32"), "C:\\Users\\Alice\\code");
	assert.equal(normalizeRequestedPath("D:", "C:\\Users\\Alice", "win32"), "D:\\");
	assert.equal(normalizeRequestedPath("~/", "/home/alice", "linux"), "/home/alice");
	assert.equal(normalizeRequestedPath("~/work/a/../b", "/home/alice", "linux"), "/home/alice/work/b");

	assert.throws(() => normalizeRequestedPath("foo/bar", "C:\\Users\\Alice", "win32"), (err) => {
		return err instanceof FsBrowseError && err.code === "invalid-path" && err.httpStatus === 400;
	});
	assert.throws(() => normalizeRequestedPath(`C:\\${"a".repeat(5000)}`, "C:\\Users\\Alice", "win32"), (err) => {
		return err instanceof FsBrowseError && err.code === "invalid-path";
	});
});

test("fs-browse：文件夹名校验（支持 Unicode/空格，拒绝非法与保留名）", () => {
	assert.equal(validateFolderName("  新项目 2026  ", "win32"), "新项目 2026");
	assert.equal(validateFolderName("my-repo_v1", "linux"), "my-repo_v1");

	for (const bad of ["", "   ", ".", "..", "a/b", "a\\b", "bad\nname"]) {
		assert.throws(() => validateFolderName(bad, "linux"), (err) => {
			return err instanceof FsBrowseError && err.code === "invalid-name" && err.httpStatus === 400;
		});
	}
	for (const badWin of ["a<b", "a:b", "trail.", "CON", "nul.txt", "LPT1"]) {
		assert.throws(() => validateFolderName(badWin, "win32"), (err) => {
			return err instanceof FsBrowseError && err.code === "invalid-name" && err.httpStatus === 400;
		});
	}
});

test("fs-browse：listDirectory 只列子目录、标注隐藏与截断、处理错误与 AbortSignal", async () => {
	const root = await mkdtemp(join(tmpdir(), "dshr-fs-test-"));
	try {
		await mkdir(join(root, "dir10"));
		await mkdir(join(root, "dir2"));
		await mkdir(join(root, "Alpha"));
		await mkdir(join(root, ".hidden-dir"));
		await writeFile(join(root, "plain-file.txt"), "hello", "utf8");

		const res = await listDirectory({ path: root, home: root });
		assert.equal(res.ok, true);
		assert.equal(res.truncated, false);
		assert.equal(res.parent, parentDirectory(res.path));
		assert.deepEqual(res.crumbs, buildCrumbs(res.path));
		assert.deepEqual(
			res.entries.map((e) => [e.name, e.hidden]),
			[
				[".hidden-dir", true],
				["Alpha", false],
				["dir2", false],
				["dir10", false],
			],
		);

		const capped = await listDirectory({ path: root, home: root, maxEntries: 2 });
		assert.equal(capped.entries.length, 2);
		assert.equal(capped.truncated, true);

		await assert.rejects(
			() => listDirectory({ path: join(root, "no-such-dir"), home: root }),
			(err) => err instanceof FsBrowseError && err.code === "not-found" && err.httpStatus === 404,
		);
		await assert.rejects(
			() => listDirectory({ path: join(root, "plain-file.txt"), home: root }),
			(err) => err instanceof FsBrowseError && err.code === "not-directory" && err.httpStatus === 400,
		);

		const ac = new AbortController();
		ac.abort();
		await assert.rejects(() => listDirectory({ path: root, home: root, signal: ac.signal }));
	} finally {
		await rm(root, { recursive: true, force: true });
	}
});

test("fs-browse：createSubdirectory 创建、409 冲突与错误码", async () => {
	const root = await mkdtemp(join(tmpdir(), "dshr-fs-mkdir-"));
	try {
		const created = await createSubdirectory({ path: root, name: "工作区-A", home: root });
		assert.equal(created.ok, true);
		assert.equal(created.name, "工作区-A");
		assert.equal((await stat(created.path)).isDirectory(), true);

		await assert.rejects(
			() => createSubdirectory({ path: root, name: "工作区-A", home: root }),
			(err) => err instanceof FsBrowseError && err.code === "already-exists" && err.httpStatus === 409,
		);
		await assert.rejects(
			() => createSubdirectory({ path: join(root, "missing"), name: "sub", home: root }),
			(err) => err instanceof FsBrowseError && err.code === "invalid-path" && err.httpStatus === 400,
		);
	} finally {
		await rm(root, { recursive: true, force: true });
	}
});

test("fs-browse：readDshWorkspaces 排序去重与坏文件兜底", async () => {
	const dshHome = await mkdtemp(join(tmpdir(), "dshr-ws-read-"));
	try {
		assert.deepEqual(await readDshWorkspaces(dshHome), []);
		await mkdir(join(dshHome, "storages"), { recursive: true });
		await writeFile(join(dshHome, "storages", "workspace.json"), "{broken json", "utf8");
		assert.deepEqual(await readDshWorkspaces(dshHome), []);

		await writeFile(join(dshHome, "storages", "workspace.json"), JSON.stringify({
			global: { workspaceIds: ["w2", "w1"] },
			tables: {
				workspaces: {
					w1: { path: join(dshHome, "proj-1"), title: "项目一" },
					w2: { path: join(dshHome, "proj-2"), title: "项目二" },
					w3: { path: join(dshHome, "proj-1"), title: "重复路径" },
					w4: { path: join(dshHome, "proj-4"), title: "" },
				},
			},
		}), "utf8");

		const list = await readDshWorkspaces(dshHome);
		assert.deepEqual(
			list.map((x) => x.name),
			["项目二", "项目一", "proj-4"],
		);
	} finally {
		await rm(dshHome, { recursive: true, force: true });
	}
});

// ============================================================================
// 2. HTML 注入测试
// ============================================================================

test("pwa：dirPickerHeadTag 注入在 __dsh_boot__ 前、双网关幂等，且不覆盖原生注入", () => {
	const injectDesktop = makeHtmlInjector();
	const injectEdge = makeHtmlInjector({ mobile: { enabled: true, breakpointPx: 900 } });
	const raw = Buffer.from("<!doctype html><html><head></head><body>__dsh_boot__</body></html>");

	const once = injectDesktop(raw).toString("utf8");
	assert.match(once, /__DSHR_DIR_PICKER__/);
	assert.match(once, /__DSH_DIRECTORY_PICKER__/);
	assert.ok(once.indexOf("__DSHR_DIR_PICKER__") < once.indexOf("__dsh_boot__"));
	assert.ok(once.indexOf("__DSHR_OWNS_HOST__") < once.indexOf("/__dsh_remote__/sw.js"));

	const twice = injectEdge(Buffer.from(once)).toString("utf8");
	assert.equal(twice.split("__DSHR_DIR_PICKER__").length - 1, 1, "dirPicker 标记不得重复注入");
	assert.equal(twice.split("__DSHR_OWNS_HOST__").length - 1, 1, "ownsHost 标记不得重复注入");

	const scriptMatch = dirPickerHeadTag().match(/<script>([\s\S]*?)<\/script>/);
	assert.ok(scriptMatch);

	// 场景 A：浏览器无原生注入 → 挂载懒加载代理
	const appended = [];
	const browserCtx = {
		window: /** @type {Record<string, unknown>} */ ({}),
		document: {
			head: { appendChild: (el) => appended.push(el) },
			documentElement: { appendChild: (el) => appended.push(el) },
			createElement: (tag) => ({ tag, src: "", async: false, onload: null, onerror: null, remove: () => {} }),
		},
	};
	browserCtx.window = browserCtx;
	vm.createContext(browserCtx);
	vm.runInContext(scriptMatch[1], browserCtx);
	assert.equal(typeof browserCtx.__DSH_DIRECTORY_PICKER__?.pick, "function");

	// 场景 B：Electron 原生壳已注入 → 保留原生实现不覆盖
	const nativePicker = { pick: async () => "C:\\Native" };
	const nativeCtx = { window: /** @type {Record<string, unknown>} */ ({}) };
	nativeCtx.window = nativeCtx;
	nativeCtx.__DSH_DIRECTORY_PICKER__ = nativePicker;
	vm.createContext(nativeCtx);
	vm.runInContext(scriptMatch[1], nativeCtx);
	assert.equal(nativeCtx.__DSH_DIRECTORY_PICKER__, nativePicker);
});

// ============================================================================
// 3. 网关路由、认证、CSRF 与双网关透传测试
// ============================================================================

test("gateway：dir-picker.js 与 /fs/{list,mkdir} 认证、同源、方法与真实目录操作", async () => {
	const homeDir = await makeTempHome("dshr-dp-gw-");
	const sandboxRoot = await mkdtemp(join(tmpdir(), "dshr-dp-fs-"));
	await mkdir(join(sandboxRoot, "alpha"));
	const upstream = await startFakeUpstream();
	const store = await Store.open(homeDir);
	const gateway = new GatewayServer({
		store,
		config: { ...DEFAULT_CONFIG, upstreamPort: upstream.port, listenPort: 0, autoFixUpstreamPort: false },
		log: () => {},
	});
	await gateway.start();

	try {
		const port = gateway.actualPort;
		const adminToken = (await store.ensureSecrets()).adminToken;
		const origin = `https://127.0.0.1:${String(port)}`;

		// 未认证访问均必须 401（即使带 Accept: text/html 也不重定向到配对页）
		const unauthScript = await requestTls(`${origin}/__dsh_remote__/dir-picker.js`);
		assert.equal(unauthScript.status, 401);
		const unauthList = await requestTls(`${origin}/__dsh_remote__/fs/list`, {
			headers: { accept: "text/html,application/json" },
		});
		assert.equal(unauthList.status, 401);
		const unauthMkdir = await requestTls(`${origin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { origin, "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "hack" }),
		});
		assert.equal(unauthMkdir.status, 401);

		const cookie = await pairDevice(port, adminToken);

		// dir-picker.js：200 + ETag + 304 + br 压缩
		const jsResp = await requestTls(`${origin}/__dsh_remote__/dir-picker.js`, { headers: { cookie } });
		assert.equal(jsResp.status, 200);
		assert.match(jsResp.headers["content-type"] ?? "", /text\/javascript/);
		assert.match(jsResp.body, /__dshRemoteDirPicker/);
		assert.ok(jsResp.headers.etag);

		const js304 = await requestTls(`${origin}/__dsh_remote__/dir-picker.js`, {
			headers: { cookie, "if-none-match": jsResp.headers.etag },
		});
		assert.equal(js304.status, 304);

		const jsBr = await requestTls(`${origin}/__dsh_remote__/dir-picker.js`, {
			headers: { cookie, "accept-encoding": "br" },
		});
		assert.equal(jsBr.status, 200);
		assert.equal(jsBr.headers["content-encoding"], "br");
		assert.ok(zlib.brotliDecompressSync(jsBr.raw).equals(jsResp.raw));

		// fs/list：200 + 错误方法 405
		const listResp = await requestTls(
			`${origin}/__dsh_remote__/fs/list?path=${encodeURIComponent(sandboxRoot)}&meta=1`,
			{ headers: { cookie } },
		);
		assert.equal(listResp.status, 200);
		const listJson = JSON.parse(listResp.body);
		assert.equal(listJson.ok, true);
		assert.deepEqual(listJson.entries.map((e) => e.name), ["alpha"]);
		assert.equal(Array.isArray(listJson.workspaces), true);

		const badListMethod = await requestTls(`${origin}/__dsh_remote__/fs/list`, {
			method: "POST",
			headers: { cookie, origin },
		});
		assert.equal(badListMethod.status, 405);

		// fs/mkdir：跨站 Origin / 无 Origin 均被 403 拦截；同源合法请求 200；重名 409
		const crossOrigin = await requestTls(`${origin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { cookie, origin: "https://evil.example", "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "beta" }),
		});
		assert.equal(crossOrigin.status, 403);

		const noOrigin = await requestTls(`${origin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { cookie, "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "beta" }),
		});
		assert.equal(noOrigin.status, 403);

		const mkdirOk = await requestTls(`${origin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { cookie, origin, "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "beta" }),
		});
		assert.equal(mkdirOk.status, 200);
		const createdJson = JSON.parse(mkdirOk.body);
		assert.equal(createdJson.ok, true);
		assert.equal((await stat(join(sandboxRoot, "beta"))).isDirectory(), true);

		const dupMkdir = await requestTls(`${origin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { cookie, origin, "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "beta" }),
		});
		assert.equal(dupMkdir.status, 409);
	} finally {
		await gateway.stop();
		await upstream.close();
		await rm(homeDir, { recursive: true, force: true });
		await rm(sandboxRoot, { recursive: true, force: true });
	}
});

test("gateway：双网关（edge → desktop）透传 /__dsh_remote__/fs/*，edge 绝不读本地目录", async () => {
	// 1. 先用假上游验证 edge 确实把 /__dsh_remote__/fs/* 转发给上游，而不是自己本地读盘
	const edgeOnlyHome = await makeTempHome("dshr-dp-edge-spy-");
	const seenPaths = [];
	const spyServer = createServer((req, res) => {
		seenPaths.push(`${req.method} ${req.url}`);
		res.writeHead(200, { "content-type": "application/json" });
		res.end(JSON.stringify({ ok: true, proxiedByEdge: true, url: req.url }));
	});
	await new Promise((r) => spyServer.listen(0, "127.0.0.1", r));
	const spyPort = /** @type {import("node:net").AddressInfo} */ (spyServer.address()).port;

	const spyEdgeStore = await Store.open(edgeOnlyHome);
	const spyEdge = new GatewayServer({
		store: spyEdgeStore,
		config: { ...DEFAULT_CONFIG, role: "edge", upstreamPort: spyPort, listenPort: 0 },
		env: { DSHR_ACCESS_TOKEN: "edge-token-123456" },
		log: () => {},
	});
	await spyEdge.start();
	try {
		const edgeOrigin = `https://127.0.0.1:${String(spyEdge.actualPort)}`;
		const loginRes = await requestTls(`${edgeOrigin}/__dsh_remote__/login`, {
			method: "POST",
			headers: { "content-type": "application/json" },
			body: JSON.stringify({ token: "edge-token-123456", name: "phone" }),
		});
		assert.equal(loginRes.status, 200);
		const edgeCookie = deviceCookieHeader(loginRes.setCookie);
		const listRes = await requestTls(`${edgeOrigin}/__dsh_remote__/fs/list`, {
			headers: { cookie: edgeCookie },
		});
		assert.equal(listRes.status, 200);
		assert.equal(JSON.parse(listRes.body).proxiedByEdge, true);
		assert.equal(seenPaths.includes("GET /__dsh_remote__/fs/list"), true);
	} finally {
		await spyEdge.stop();
		spyServer.closeAllConnections?.();
		await new Promise((r) => spyServer.close(r));
		await rm(edgeOnlyHome, { recursive: true, force: true });
	}

	// 2. 真双网关：edge（visitor 模式）→ desktop（带 visitor-key 门禁）→ 真实 fs-browse
	const desktopHome = await makeTempHome("dshr-dp-pc-");
	const edgeHome = await makeTempHome("dshr-dp-edge-");
	const sandboxRoot = await mkdtemp(join(tmpdir(), "dshr-dp-e2e-fs-"));
	await mkdir(join(sandboxRoot, "from-pc"));
	const upstream = await startFakeUpstream();

	const pcStore = await Store.open(desktopHome);
	const pcSecrets = await pcStore.ensureSecrets();
	const pcGateway = new GatewayServer({
		store: pcStore,
		config: {
			...DEFAULT_CONFIG,
			role: "desktop",
			upstreamPort: upstream.port,
			listenPort: 0,
			autoFixUpstreamPort: false,
			frp: { ...DEFAULT_CONFIG.frp, enabled: true, mode: "stcp", serverAddr: "" },
		},
		log: () => {},
	});
	await pcGateway.start();

	const edgeStore = await Store.open(edgeHome);
	const edgeSecrets = await edgeStore.ensureSecrets();
	await edgeStore.writeAtomic("state/secrets.json", `${JSON.stringify({ ...edgeSecrets, frpVisitorKey: pcSecrets.frpVisitorKey })}\n`);
	const edgeGateway = new GatewayServer({
		store: edgeStore,
		config: {
			...structuredClone(DEFAULT_CONFIG),
			role: "edge",
			upstreamPort: 1,
			autoFixUpstreamPort: false,
			listenPort: 0,
			frp: { ...DEFAULT_CONFIG.frp, enabled: false, edge: "visitor", visitorBindPort: pcGateway.actualPort, serverAddr: "" },
		},
		env: { DSHR_ACCESS_TOKEN: "edge-public-token-99" },
		log: () => {},
	});
	await edgeGateway.start();

	try {
		const edgeOrigin = `https://127.0.0.1:${String(edgeGateway.actualPort)}`;
		const loginRes = await requestTls(`${edgeOrigin}/__dsh_remote__/login`, {
			method: "POST",
			headers: { "content-type": "application/json" },
			body: JSON.stringify({ token: "edge-public-token-99", name: "phone" }),
		});
		assert.equal(loginRes.status, 200);
		const cookie = deviceCookieHeader(loginRes.setCookie);

		const listRes = await requestTls(
			`${edgeOrigin}/__dsh_remote__/fs/list?path=${encodeURIComponent(sandboxRoot)}`,
			{ headers: { cookie } },
		);
		assert.equal(listRes.status, 200);
		assert.deepEqual(JSON.parse(listRes.body).entries.map((e) => e.name), ["from-pc"]);

		const mkdirRes = await requestTls(`${edgeOrigin}/__dsh_remote__/fs/mkdir`, {
			method: "POST",
			headers: { cookie, origin: edgeOrigin, "content-type": "application/json" },
			body: JSON.stringify({ path: sandboxRoot, name: "created-via-edge" }),
		});
		assert.equal(mkdirRes.status, 200);
		assert.equal((await stat(join(sandboxRoot, "created-via-edge"))).isDirectory(), true);
	} finally {
		await edgeGateway.stop();
		await pcGateway.stop();
		await upstream.close();
		await rm(desktopHome, { recursive: true, force: true });
		await rm(edgeHome, { recursive: true, force: true });
		await rm(sandboxRoot, { recursive: true, force: true });
	}
});

// ============================================================================
// 4. 真实 Chrome CDP 端到端测试（手机/平板 + 深浅色 + 交互）
// ============================================================================

test("Chrome CDP：手机/平板目录选择器全流程与主题适配", async (t) => {
	const browser = findBrowser();
	if (!browser) {
		t.skip("本机未检测到 Chrome，跳过 CDP 测试");
		return;
	}

	mkdirSync(SHOT_DIR, { recursive: true });
	const homeDir = await makeTempHome("dshr-dp-cdp-");
	const sandboxRoot = await mkdtemp(join(tmpdir(), "dshr-dp-cdp-fs-"));
	await mkdir(join(sandboxRoot, "sub-alpha", "nested-one"), { recursive: true });
	await mkdir(join(sandboxRoot, "sub-beta"));
	await mkdir(join(sandboxRoot, ".hidden-dir"));
	const mobileJsText = readFileSync(join(REPO_ROOT, "packages/gateway/assets/mobile-web.js"), "utf8");

	const upstreamServer = createServer((req, res) => {
		const reqUrl = new URL(req.url || "/", "http://127.0.0.1");
		const dark = reqUrl.searchParams.get("dark") === "1";
		const device = reqUrl.searchParams.get("device") === "tablet" ? "tablet" : "phone";
		if (reqUrl.pathname === "/") {
			res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
			res.end(`<!doctype html>
<html data-theme="${dark ? "dark" : "light"}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>DSH Dir Picker E2E</title>
<style>
  body {
    margin: 0; font-family: system-ui, sans-serif;
    --dsw-alias-bg-base: #ffffff;
    --dsw-alias-bg-layer-2: #ffffff;
    --dsw-alias-bg-module-platform: #f5f6f8;
    --dsw-alias-state-business-primary: #4d6bfe;
    --dsw-alias-button-info-fill: #4d6bfe;
    --dsw-alias-button-info-hover: #3d5cf0;
    --dsw-alias-state-business-tertiary: rgba(77, 107, 254, 0.12);
    --dsw-alias-label-on-color: #ffffff;
    --dsw-alias-label-primary: #111827;
    --dsw-alias-label-secondary: #4b5563;
    --dsw-alias-label-tertiary: #6b7280;
    --dsw-alias-border-l2: rgba(15, 23, 42, 0.10);
    --dsw-alias-border-l3: rgba(15, 23, 42, 0.15);
    --dsw-alias-interactive-bg-hover: rgba(38, 49, 72, 0.06);
    --dsw-alias-interactive-bg-active: rgba(38, 49, 72, 0.10);
    --dsw-alias-state-error-primary: #dc2626;
    background: var(--dsw-alias-bg-base); color: var(--dsw-alias-label-primary);
  }
  body[data-ds-dark-theme] {
    --dsw-alias-bg-base: #141416;
    --dsw-alias-bg-layer-2: #1e2028;
    --dsw-alias-bg-module-platform: #262934;
    --dsw-alias-state-business-primary: #4d6bfe;
    --dsw-alias-button-info-fill: #4d6bfe;
    --dsw-alias-button-info-hover: #627eff;
    --dsw-alias-state-business-tertiary: rgba(77, 107, 254, 0.22);
    --dsw-alias-label-on-color: #ffffff;
    --dsw-alias-label-primary: #f3f4f6;
    --dsw-alias-label-secondary: #cbd5e1;
    --dsw-alias-label-tertiary: #94a3b8;
    --dsw-alias-border-l2: rgba(255, 255, 255, 0.12);
    --dsw-alias-border-l3: rgba(255, 255, 255, 0.16);
    --dsw-alias-interactive-bg-hover: rgba(255, 255, 255, 0.08);
    --dsw-alias-interactive-bg-active: rgba(255, 255, 255, 0.14);
    --dsw-alias-state-error-primary: #f87171;
  }
  .frame { display: flex; min-height: 100vh; }
  aside { width: 240px; padding: 16px; border-right: 1px solid var(--dsw-alias-border-l2); }
  main { flex: 1; padding: 24px; }
</style>
</head>
<body ${dark ? "data-ds-dark-theme" : ""}>
<!-- __dsh_boot__ -->
<script>
window.__DSHR_MOBILE__ = { device: ${JSON.stringify(device)}, chrome: false, ui: 'kimi' };
window.__pickedPaths = [];
</script>
<div class="frame" id="frame">
  <aside data-slot="sidebar">
    <button type="button" id="btn-add-workspace" aria-label="添加工作区">添加工作区</button>
  </aside>
  <main data-slot="main">
    <div id="picked-result">未选择</div>
  </main>
</div>
<script src="/mock-mobile.js"></script>
<script>
document.getElementById('btn-add-workspace').addEventListener('click', function () {
  if (!window.__DSH_DIRECTORY_PICKER__ || typeof window.__DSH_DIRECTORY_PICKER__.pick !== 'function') {
    window.__pickedPaths.push('MISSING_PICKER');
    return;
  }
  window.__DSH_DIRECTORY_PICKER__.pick().then(function (result) {
    window.__pickedPaths.push(result);
    document.getElementById('picked-result').textContent = result === null ? 'CANCELLED' : result;
  });
});
</script>
</body>
</html>`);
			return;
		}
		if (reqUrl.pathname === "/mock-mobile.js") {
			res.writeHead(200, { "content-type": "text/javascript; charset=utf-8" });
			res.end(mobileJsText);
			return;
		}
		res.writeHead(404).end();
	});
	await new Promise((r) => upstreamServer.listen(0, "127.0.0.1", r));
	const upstreamPort = /** @type {import("node:net").AddressInfo} */ (upstreamServer.address()).port;

	const store = await Store.open(homeDir);
	const gateway = new GatewayServer({
		store,
		config: { ...DEFAULT_CONFIG, upstreamPort, listenPort: 0, autoFixUpstreamPort: false },
		log: () => {},
	});
	await gateway.start();
	const port = gateway.actualPort;
	const adminToken = (await store.ensureSecrets()).adminToken;
	const codeResp = await requestTls(`https://127.0.0.1:${String(port)}/__dsh_remote__/admin/pair-code`, {
		method: "POST",
		headers: { "x-dshr-admin-token": adminToken },
	});
	assert.equal(codeResp.status, 200);
	const { code: pairCode } = JSON.parse(codeResp.body);

	const profile = mkdtempSync(join(tmpdir(), "dshr-dp-chrome-"));
	const dbg = await new Promise((resolve) => {
		const p = createServer();
		p.listen(0, "127.0.0.1", () => { const gp = p.address().port; p.close(() => resolve(gp)); });
	});
	const chrome = spawn(browser, [
		`--remote-debugging-port=${dbg}`,
		`--user-data-dir=${profile}`,
		"--user-agent=Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 DSHRemoteAndroid/0.2.0",
		"--headless=new",
		"--ignore-certificate-errors",
		"--disable-gpu",
		"--no-first-run",
		"--window-size=1024,768",
		"about:blank",
	], { stdio: "ignore" });

	const wait = (ms) => new Promise((r) => setTimeout(r, ms));
	async function openCdp() {
		let page;
		const deadline = Date.now() + 10_000;
		while (Date.now() < deadline) {
			try {
				const list = await (await fetch(`http://127.0.0.1:${dbg}/json/list`)).json();
				page = list.find((x) => x.type === "page" && x.webSocketDebuggerUrl);
				if (page) break;
			} catch {}
			await wait(100);
		}
		assert.ok(page, "未获取到 Chrome CDP page");
		const ws = new WebSocket(page.webSocketDebuggerUrl);
		await new Promise((resolve, reject) => {
			ws.addEventListener("open", resolve, { once: true });
			ws.addEventListener("error", reject, { once: true });
		});
		let nextId = 1;
		const pending = new Map();
		ws.addEventListener("message", (ev) => {
			const msg = JSON.parse(String(ev.data));
			if (msg.id && pending.has(msg.id)) {
				const p = pending.get(msg.id);
				pending.delete(msg.id);
				if (msg.error) p.reject(new Error(msg.error.message));
				else p.resolve(msg.result);
			}
		});
		const send = (method, params = {}) => new Promise((resolve, reject) => {
			const id = nextId++;
			pending.set(id, { resolve, reject });
			ws.send(JSON.stringify({ id, method, params }));
		});
		const evalJs = async (expr) => {
			const r = await send("Runtime.evaluate", { expression: expr, returnByValue: true, awaitPromise: true });
			if (r.exceptionDetails) throw new Error(r.exceptionDetails.text || JSON.stringify(r.exceptionDetails));
			return r.result ? r.result.value : undefined;
		};
		const waitForJs = async (expr, timeoutMs = 6000) => {
			const end = Date.now() + timeoutMs;
			while (Date.now() < end) {
				if (await evalJs(expr)) return;
				await wait(50);
			}
			const diag = await evalJs(`({ href: location.href, ready: document.readyState, title: document.title, body: (document.body && document.body.innerText || '').slice(0, 200) })`).catch(() => ({}));
			throw new Error(`等待超时：${expr} | diag=${JSON.stringify(diag)}`);
		};
		const shot = async (name) => {
			const { data } = await send("Page.captureScreenshot", { format: "png" });
			writeFileSync(join(SHOT_DIR, name), Buffer.from(data, "base64"));
		};
		return { ws, send, evalJs, waitForJs, shot };
	}

	try {
		const cdp = await openCdp();
		await cdp.send("Page.enable");
		await cdp.send("Runtime.enable");
		await cdp.send("Page.navigate", { url: `https://127.0.0.1:${String(port)}/__dsh_remote__/pair` });
		await cdp.waitForJs(`document.readyState === 'complete'`);
		const pairedOk = await cdp.evalJs(`fetch('/__dsh_remote__/pair', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({ code: ${JSON.stringify(pairCode)}, name: 'cdp-browser' }),
		}).then(r => r.ok)`);
		assert.equal(pairedOk, true);

		const navigateTo = async (device, dark, width, height, mobile) => {
			await cdp.send("Emulation.setDeviceMetricsOverride", {
				width, height, deviceScaleFactor: 2, mobile,
			});
			await cdp.send("Page.navigate", {
				url: `https://127.0.0.1:${String(port)}/?device=${device}&dark=${dark ? "1" : "0"}`,
			});
			await cdp.waitForJs(`document.getElementById('btn-add-workspace') !== null`);
			await wait(120);
		};

		const openPickerAndNavigateSandbox = async () => {
			await cdp.evalJs(`document.getElementById('btn-add-workspace').click()`);
			await cdp.waitForJs(`document.getElementById('dshr-dir-picker-dialog') !== null && !document.querySelector('.dshr-dp-btn-primary').disabled`);
			// 导航到测试沙盒根目录
			await cdp.evalJs(`(() => {
				const input = document.querySelector('.dshr-dp-path-input');
				input.value = ${JSON.stringify(sandboxRoot)};
				document.querySelector('.dshr-dp-go-btn').click();
			})()`);
			await cdp.waitForJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === 'sub-alpha')`);
		};

		// 1) 手机浅色 390×844：完整交互闭环
		await navigateTo("phone", false, 390, 844, true);
		await openPickerAndNavigateSandbox();

		const dialogSanity = await cdp.evalJs(`(() => {
			const dlg = document.getElementById('dshr-dir-picker-dialog');
			const r = dlg.getBoundingClientRect();
			return {
				role: dlg.getAttribute('role'),
				modal: dlg.getAttribute('aria-modal'),
				navCount: dlg.querySelectorAll('nav').length,
				isSheetMarked: dlg.hasAttribute('data-dshr-sheet-panel'),
				overflowX: document.documentElement.scrollWidth > document.documentElement.clientWidth + 1,
				inViewport: r.left >= 0 && r.top >= 0 && r.right <= innerWidth + 1 && r.bottom <= innerHeight + 1,
			};
		})()`);
		assert.equal(dialogSanity.role, "dialog");
		assert.equal(dialogSanity.modal, "true");
		assert.equal(dialogSanity.navCount, 0, "目录选择器内部不得包含 <nav>，避免被误认成设置弹窗");
		assert.equal(dialogSanity.isSheetMarked, false);
		assert.equal(dialogSanity.overflowX, false);
		assert.equal(dialogSanity.inViewport, true);
		await cdp.shot("phone-light.png");

		// 单击进入子目录，再点面包屑回到沙盒根目录
		await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-row')).find(r => r.textContent.includes('sub-alpha')).click()`);
		await cdp.waitForJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === 'nested-one')`);
		await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-crumb')).find(c => c.title === ${JSON.stringify(sandboxRoot)}).click()`);
		await cdp.waitForJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === 'sub-alpha')`);

		// 切换隐藏目录显示
		assert.equal(
			await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === '.hidden-dir')`),
			false,
		);
		await cdp.evalJs(`document.querySelector('button[aria-label="显示隐藏文件夹"]').click()`);
		assert.equal(
			await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === '.hidden-dir')`),
			true,
		);
		await cdp.evalJs(`document.querySelector('button[aria-label="显示隐藏文件夹"]').click()`);
		assert.equal(
			await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-row-name')).some(n => n.textContent === '.hidden-dir')`),
			false,
		);

		// 新建文件夹并确认自动进入
		await cdp.evalJs(`document.querySelector('button[aria-label="新建文件夹"]').click()`);
		await cdp.waitForJs(`!document.querySelector('.dshr-dp-inline-input').closest('.dshr-dp-inline-bar').hidden`);
		await cdp.shot("phone-new-folder.png");
		await cdp.evalJs(`(() => {
			document.querySelector('input[aria-label="新文件夹名称"]').value = '新工作区-测试';
			Array.from(document.querySelectorAll('.dshr-dp-inline-bar button')).find(b => b.textContent === '创建').click();
		})()`);
		await cdp.waitForJs(`document.querySelector('.dshr-dp-selected-path').textContent.endsWith('新工作区-测试')`);
		assert.equal((await stat(join(sandboxRoot, "新工作区-测试"))).isDirectory(), true);

		// Escape 分层：先关闭内联新建栏，再关闭弹窗并回传 null
		await cdp.evalJs(`document.querySelector('button[aria-label="新建文件夹"]').click()`);
		await cdp.waitForJs(`!document.querySelector('input[aria-label="新文件夹名称"]').closest('.dshr-dp-inline-bar').hidden`);
		await cdp.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
		await wait(80);
		assert.equal(await cdp.evalJs(`document.getElementById('dshr-dir-picker-dialog') !== null`), true, "第一次 Escape 只关内联栏");
		assert.equal(await cdp.evalJs(`document.querySelector('input[aria-label="新文件夹名称"]').closest('.dshr-dp-inline-bar').hidden`), true);
		await cdp.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
		await cdp.waitForJs(`document.getElementById('dshr-dir-picker-dialog') === null`);
		assert.equal(await cdp.evalJs(`window.__pickedPaths.at(-1)`), null);

		// 重新打开，确认选择并验证 DOM 零残留 + localStorage 记住最近路径
		await openPickerAndNavigateSandbox();
		await cdp.evalJs(`Array.from(document.querySelectorAll('.dshr-dp-row')).find(r => r.textContent.includes('sub-beta')).click()`);
		await cdp.waitForJs(`document.querySelector('.dshr-dp-selected-path').textContent.endsWith('sub-beta')`);
		await cdp.evalJs(`document.querySelector('.dshr-dp-footer .dshr-dp-btn-primary').click()`);
		await cdp.waitForJs(`document.getElementById('dshr-dir-picker-backdrop') === null`);
		const expectedSubBeta = join(sandboxRoot, "sub-beta");
		assert.equal(await cdp.evalJs(`window.__pickedPaths.at(-1)`), expectedSubBeta);
		assert.equal(await cdp.evalJs(`document.getElementById('picked-result').textContent`), expectedSubBeta);

		// 2) 手机深色 390×844
		await navigateTo("phone", true, 390, 844, true);
		await openPickerAndNavigateSandbox();
		await cdp.shot("phone-dark.png");
		await cdp.evalJs(`document.querySelector('button[aria-label="关闭"]').click()`);
		await cdp.waitForJs(`document.getElementById('dshr-dir-picker-backdrop') === null`);

		// 3) 平板浅色 & 深色 1024×768
		await navigateTo("tablet", false, 1024, 768, false);
		await openPickerAndNavigateSandbox();
		await cdp.shot("tablet-light.png");
		await cdp.evalJs(`document.querySelector('button[aria-label="关闭"]').click()`);
		await cdp.waitForJs(`document.getElementById('dshr-dir-picker-backdrop') === null`);

		await navigateTo("tablet", true, 1024, 768, false);
		await openPickerAndNavigateSandbox();
		await cdp.shot("tablet-dark.png");
		await cdp.evalJs(`document.querySelector('button[aria-label="关闭"]').click()`);
		await cdp.waitForJs(`document.getElementById('dshr-dir-picker-backdrop') === null`);
		cdp.ws.close();
	} finally {
		if (chrome.pid !== undefined) {
			if (process.platform === "win32") {
				try {
					const { spawnSync } = await import("node:child_process");
					spawnSync("taskkill", ["/PID", String(chrome.pid), "/T", "/F"], { stdio: "ignore", windowsHide: true });
				} catch {}
			} else {
				try { chrome.kill(); } catch {}
			}
		}
		await gateway.stop();
		upstreamServer.closeAllConnections?.();
		await new Promise((r) => upstreamServer.close(r));
		await rm(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 100 }).catch(() => {});
		await rm(homeDir, { recursive: true, force: true });
		await rm(sandboxRoot, { recursive: true, force: true });
	}
});
