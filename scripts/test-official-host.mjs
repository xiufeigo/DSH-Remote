#!/usr/bin/env node
/**
 * 指定的隔离目录中安装 scripts/fixtures/official-host.json 后运行本测试。
 * 使用官方 WebServer、认证提供者、入口资源和 mux，登录记录仅存内存。
 */
import assert from "node:assert/strict";
import { once } from "node:events";
import { writeFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { createServer } from "node:net";
import { join, resolve } from "node:path";
import test from "node:test";
import { pathToFileURL } from "node:url";
import { Store } from "../packages/gateway/src/store.ts";
import { hasDshFingerprint } from "../packages/gateway/src/upstream.ts";
import plugin from "../packages/plugin/lib/index.js";
import { deviceCookieHeader, makeTempHome, requestTls, waitForPort, wsConnect } from "./test-harness.mjs";

if (!process.argv[2]) throw new Error("请指定已安装官方宿主依赖的测试目录，见 .github/workflows/ci.yml");
const host = createRequire(join(resolve(process.argv[2]), "package.json"));
const load = (name) => import(pathToFileURL(host.resolve(`@deepseek-ai/${name}`)).href);
const distIndex = host.resolve("@deepseek-ai/dsh-web-frontend/dist/index.html");
for (const key of Object.keys(process.env)) {
	if (key.startsWith("DSHR_") || key === "DSH_REMOTE_GATEWAY_CLI") delete process.env[key];
}
process.env.DSH_HOME = await makeTempHome("dshr-official-host-");
const [{ Context }, { default: WebServer }, Connection, Token, { default: Remote }, Frontend,
	{ default: Registry }, { default: Access }, { default: ApiGateway }] = await Promise.all([
	"cordis", "dsh-host-webserver", "dsh-client-connection", "dsh-host-authentication-token",
	"dsh-client-remote-connection", "dsh-host-frontend-static", "dsh-typert-registry",
	"dsh-api-remote-access", "dsh-api-gateway",
].map(load));

async function freePort() {
	const probe = createServer().listen(0, "127.0.0.1");
	await once(probe, "listening");
	const { port } = probe.address();
	await new Promise((done) => probe.close(done));
	return port;
}

for (const order of ["正常启动", "Token 延迟", "登录页延迟"]) {
	test(`官方 DSH 已配对设备首次 HTTP 和 WS 直连 · ${order}`, { timeout: 30_000 }, async (t) => {
		const home = await makeTempHome("dshr-official-remote-");
		process.env.DSH_REMOTE_HOME = home;
		const port = await freePort();
		const base = `https://127.0.0.1:${port}`;
		await writeFile(join(home, "config.json"), JSON.stringify({
			autoStart: true, listenHost: "127.0.0.1", listenPort: port, upstreamPort: 1,
		}));
		const ctx = new Context();
		t.after(() => ctx.fiber.dispose());
		const records = new Map();
		ctx.provide("credentials", {
			async modifyRecord(key, edit) {
				const next = await edit(records.get(key));
				if (next !== undefined) records.set(key, next);
				return records.get(key);
			},
			async readRecord(key) { return records.get(key); },
		});
		ctx.provide("settings", { configure() {} });
		ctx.provide("webApp", { getAdvertisedUrl: () => `http://127.0.0.1:${ctx.get("webServer").port}/` });
		await ctx.plugin(WebServer, { host: "127.0.0.1", port: 0 });
		await ctx.plugin(Connection);
		if (order !== "登录页延迟") await ctx.plugin(Remote, {});
		if (order !== "Token 延迟") await ctx.plugin(Token, {});
		await ctx.plugin(Frontend, { distIndex });
		await ctx.plugin(Registry, {});
		await ctx.plugin(Access, {});
		await ctx.plugin(ApiGateway, {});

		const direct = await fetch(ctx.get("webApp").getAdvertisedUrl());
		assert.equal(direct.status, 401);
		assert.equal((await direct.text()).includes("<dsh-device-pairing>"), order !== "登录页延迟");
		assert.equal(await hasDshFingerprint(ctx.get("webServer").port), order !== "登录页延迟");
		await ctx.plugin(plugin);
		assert.ok(await waitForPort(port, 12_000));
		if (order === "Token 延迟") await ctx.plugin(Token, {});
		if (order === "登录页延迟") await ctx.plugin(Remote, {});

		const anon = await requestTls(`${base}/`, { headers: { accept: "text/html" } });
		assert.equal(anon.status, 302);
		assert.match(anon.headers.location, /^\/__dsh_remote__\/pair/);
		const store = await Store.open(home);
		await store.putPendingCode("TEMP-TEST", 10);
		const pair = await requestTls(`${base}/__dsh_remote__/pair`, {
			method: "POST", headers: { "content-type": "application/json" },
			body: JSON.stringify({ code: "temp-test", name: "official fixture" }),
		});
		assert.equal(pair.status, 200);
		const headers = { cookie: deviceCookieHeader(pair.setCookie) };
		const page = await requestTls(`${base}/`, { headers, timeoutMs: 9000 });
		assert.equal(page.status, 200);
		assert.match(page.body, /<title>DeepSeek Harness<\/title>/i);
		assert.ok(!page.body.includes("<dsh-device-pairing>"));
		assert.equal(page.setCookie, "");
		const ws = wsConnect(`${base}/api/remote.mux`, { headers });
		try {
			assert.match(await ws.headersText, /^HTTP\/1\.1 101 /);
		} finally {
			ws.close();
		}
	});
}
