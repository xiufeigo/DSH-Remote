/**
 * node --test scripts/test-edge-deployment.mjs
 * DSHR_TEST_CADDY_BIN 指向 Caddy，DSHR_FRP_BIN_DIR 指向同时含 frpc/frps 的目录时加跑真实链路。
 * 全部数据、证书、端口由夹具创建，无需 Docker 或已安装的网关。
 */
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { once } from "node:events";
import { readFile, readdir, writeFile } from "node:fs/promises";
import https from "node:https";
import net from "node:net";
import { join, resolve } from "node:path";
import { test } from "node:test";
import { ensureCert, fingerprintOf } from "../packages/gateway/src/cert.ts";
import { applyEnvOverrides, DEFAULT_CONFIG, effectiveUpstreamTls } from "../packages/gateway/src/config.ts";
import { locateFrBinary, visitorBindPortOf } from "../packages/gateway/src/frp.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { createTestGateway, deviceCookieHeader, makeTempHome, startFakeUpstream, waitFor } from "./test-harness.mjs";

const docker = (file) => readFile(new URL(`../deploy/docker/${file}`, import.meta.url), "utf8");
const caddyfile = await docker("Caddyfile.example");
const servername = caddyfile.match(/^\s*tls_server_name (\S+)/m)?.[1];
const token = "edge-deployment-test-token";
const env = { DSHR_ROLE: "edge", DSHR_ACCESS_TOKEN: token };

test("默认模板使用独立的 Edge visitor 端口，空数据卷可发现两个镜像程序", async () => {
	const [image, compose, example, installer] = await Promise.all([
		docker("Dockerfile"), docker("docker-compose.yml"), docker(".env.example"),
		readFile(new URL("./install-edge.sh", import.meta.url), "utf8"),
	]);
	assert.match(image, /DSHR_FRP_BIN_DIR=\/app\/vendor\/frp/);
	assert.match(image, /--cacert "\$DSHR_TLS_PUBLIC_DIR\/gateway\.crt"/);
	assert.match(compose, /gateway_trust:\/etc\/caddy\/gateway-trust:ro/);
	assert.match(compose, /condition: service_healthy/);
	assert.match(compose, /DSHR_VISITOR_BIND_PORT:-18444/);
	assert.match(example, /^DSHR_VISITOR_BIND_PORT=18444$/m);
	assert.match(installer, /^VISITOR_BIND_PORT=18444$/m);
	assert.match(caddyfile, /reverse_proxy https:\/\/gateway:18443/);
	assert.match(caddyfile, /tls_trust_pool file \/etc\/caddy\/gateway-trust\/gateway.crt/);
	assert.doesNotMatch(image + caddyfile, /tls_insecure_skip_verify|--no-check-certificate|--insecure/);
	for (const role of ["frps", "visitor"]) {
		const config = applyEnvOverrides(DEFAULT_CONFIG, { ...env, DSHR_FRP_ROLE: role });
		assert.equal(config.listenPort, 18443);
		assert.equal(visitorBindPortOf(config.frp), 18444);
		assert.equal(effectiveUpstreamTls(config), true);
	}
	const store = await Store.open(await makeTempHome("edge-empty-"));
	const bin = await makeTempHome("edge-bin-");
	for (const kind of ["frpc", "frps"]) {
		const file = join(bin, kind + (process.platform === "win32" ? ".exe" : ""));
		await writeFile(file, "", { mode: 0o755 });
		assert.equal(await locateFrBinary(kind, DEFAULT_CONFIG.frp, store, bin), file);
	}
	assert.equal(await locateFrBinary("frpc", { binaryPath: process.execPath }, store, bin), process.execPath);
});

async function freePort() {
	const server = net.createServer().listen(0, "127.0.0.1");
	await once(server, "listening");
	const { port } = server.address();
	await new Promise((done) => server.close(done));
	return port;
}

// 同一套请求用于直连和 Caddy，严格校验信任链、服务器名，并模拟浏览器的 Host/Origin。
function call(target, path, { cookie, login, upgrade } = {}) {
	const host = `${target.servername}:${target.port}`;
	const headers = { host, origin: `https://${host}` };
	if (cookie) headers.cookie = cookie;
	if (login) headers["content-type"] = "application/json";
	if (upgrade) Object.assign(headers, {
		connection: "Upgrade", upgrade: "websocket",
		"sec-websocket-key": "dGhlIHNhbXBsZSBub25jZQ==", "sec-websocket-version": "13",
	});
	return new Promise((done, fail) => {
		const req = https.request({
			...target, host: "127.0.0.1", rejectUnauthorized: true, agent: false,
			path, headers, method: login ? "POST" : "GET", timeout: 5000,
		}, (res) => {
			let body = "";
			res.setEncoding("utf8").on("data", (text) => { body += text; }).on("error", fail);
			res.on("end", () => done({ status: res.statusCode, body, cookie: deviceCookieHeader(res.headers["set-cookie"]) }));
		});
		req.on("upgrade", (res, socket) => {
			socket.destroy();
			done({ status: res.statusCode });
		});
		req.on("timeout", () => req.destroy(new Error(`请求超时 ${path}`)));
		req.on("error", fail);
		req.end(login ? JSON.stringify({ token }) : undefined);
	});
}

async function checkBrowser(target) {
	const health = await call(target, "/__dsh_remote__/health");
	assert.equal(health.status, 200);
	assert.equal(JSON.parse(health.body).ok, true);
	const { status, cookie } = await call(target, "/__dsh_remote__/login", { login: true });
	assert.equal(status, 200);
	assert.ok(cookie);
	await waitFor("已登录的请求到达模拟 DSH", async () => (await call(target, "/", { cookie })).body.includes("__dsh_boot__ ok"));
	assert.equal((await call(target, "/api/remote.mux", { cookie, upgrade: true })).status, 101);
}

async function startEdge(t, options = {}, secrets) {
	const trust = await makeTempHome("edge-trust-");
	const gateway = await createTestGateway({
		config: { listenPort: 0 }, secrets, env: { ...env, DSHR_TLS_PUBLIC_DIR: trust, ...options },
	});
	t.after(() => gateway.destroy());
	assert.deepEqual(await readdir(trust), ["gateway.crt"]);
	const ca = await readFile(join(trust, "gateway.crt"), "utf8");
	assert.doesNotMatch(ca, /PRIVATE KEY/);
	const target = { port: gateway.port, servername, ca };
	const health = await call(target, "/__dsh_remote__/health");
	assert.equal(JSON.parse(health.body).fingerprint, fingerprintOf(ca));
	return { gateway, target, trust };
}

test("首次启动只发布自签公钥证书，错误的信任池或主机名均被拒绝", async (t) => {
	const upstream = await startFakeUpstream();
	t.after(upstream.close);
	const { target } = await startEdge(t, { DSHR_UPSTREAM_PORT: String(upstream.port) });
	await assert.rejects(call({ ...target, ca: [] }, "/"), { code: "DEPTH_ZERO_SELF_SIGNED_CERT" });
	await assert.rejects(call({ ...target, servername: "wrong.invalid" }, "/"), { code: "ERR_TLS_CERT_ALTNAME_INVALID" });
	await checkBrowser(target);
});

const caddy = process.env.DSHR_TEST_CADDY_BIN;
test("Caddy 模板经 HTTPS 回源，支持健康探针、Token 登录和 WS 升级", { skip: !caddy }, async (t) => {
	const upstream = await startFakeUpstream();
	t.after(upstream.close);
	const { gateway, trust } = await startEdge(t, { DSHR_UPSTREAM_PORT: String(upstream.port) });
	const dir = await makeTempHome("edge-caddy-");
	const { certPem } = await ensureCert(dir);
	const port = await freePort();
	// 替换本地地址与卷挂载点。前端也使用测试证书，关闭 ACME、管理接口和系统信任安装。
	const local = caddyfile
		.replace(/^\{$/m, "{\n\tadmin off\n\tauto_https off\n\tskip_install_trust\n\tpersist_config off")
		.replace("{$DSHR_DOMAIN} {", `https://localhost:${port} {\n\tbind 127.0.0.1\n\ttls gateway.crt gateway.key`)
		.replace("https://gateway:18443", `https://127.0.0.1:${gateway.port}`)
		.replace("/etc/caddy/gateway-trust/gateway.crt", `"${join(trust, "gateway.crt").replaceAll("\\", "/")}"`);
	await writeFile(join(dir, "Caddyfile"), local);
	const child = spawn(resolve(caddy), ["run", "--config", "Caddyfile"], {
		cwd: dir, stdio: ["ignore", "ignore", "pipe"],
		env: { ...process.env, HOME: dir, USERPROFILE: dir, APPDATA: dir, XDG_DATA_HOME: dir, XDG_CONFIG_HOME: dir },
	});
	let log = "";
	child.stderr.on("data", (text) => { log += text; });
	t.after(async () => {
		if (child.exitCode === null && child.kill()) await once(child, "exit");
	});
	await once(child, "spawn");
	const target = { port, ca: certPem, servername: "localhost" };
	try {
		await waitFor("Caddy 回源", async () => (await call(target, "/__dsh_remote__/health")).status === 200);
		await checkBrowser(target);
	} catch (error) {
		t.diagnostic(log);
		throw error;
	}
});

const bin = process.env.DSHR_FRP_BIN_DIR;
test("实际 frps + stcp 与外部 visitor 均连到同一台 PC 网关", { skip: !bin }, async (t) => {
	const upstream = await startFakeUpstream();
	t.after(upstream.close);
	const serverPort = await freePort();
	const common = { DSHR_FRP_BIN_DIR: resolve(bin), DSHR_FRP_SERVER_PORT: String(serverPort) };
	const { target, gateway } = await startEdge(t, {
		...common, DSHR_FRP_ROLE: "frps", DSHR_VISITOR_BIND_PORT: String(await freePort()),
	});
	const { frpAuthToken, frpVisitorKey } = JSON.parse(await readFile(join(gateway.home, "state", "secrets.json"), "utf8"));
	const secrets = { frpAuthToken, frpVisitorKey };
	const pc = await createTestGateway({
		config: { listenPort: 0, frp: { enabled: true, mode: "stcp", serverAddr: "127.0.0.1" } },
		env: { ...common, DSHR_UPSTREAM_PORT: String(upstream.port) }, secrets,
	});
	t.after(() => pc.destroy());
	await checkBrowser(target);
	const external = await startEdge(t, {
		...common, DSHR_FRP_ROLE: "visitor", DSHR_FRP_SERVER_ADDR: "127.0.0.1",
		DSHR_VISITOR_BIND_PORT: String(await freePort()),
	}, secrets);
	await checkBrowser(external.target);
});
