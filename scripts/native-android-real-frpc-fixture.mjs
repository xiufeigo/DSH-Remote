#!/usr/bin/env node
/**
 * Long-lived, fully isolated real-frp Android fixture.
 *
 * Android visitor frpc -> LAN frps -> Host-side frpc -> real Gateway -> complete DSH Host.
 * No adb reverse, real ~/.dsh, real ~/.dsh-remote, model credentials or port 18443 on PC.
 * The output JSON contains visitor secrets and must stay in scratch/private storage.
 */
import { spawn, spawnSync } from "node:child_process";
import { randomBytes, randomUUID } from "node:crypto";
import { watch } from "node:fs";
import { appendFile, mkdir, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import net from "node:net";
import { networkInterfaces, tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { DEFAULT_CONFIG } from "../packages/gateway/src/config.ts";
import { FrpSupervisor, renderFrpsToml } from "../packages/gateway/src/frp.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { deviceCookieHeader, requestTls, waitFor } from "./test-harness.mjs";

function arg(name, required = true) {
	const index = process.argv.indexOf(name);
	const value = index >= 0 ? process.argv[index + 1] : undefined;
	if (required && !value) throw new Error(`Missing ${name}`);
	return value;
}

const hostDir = resolve(arg("--host"));
const outputPath = resolve(arg("--output"));
const binDir = resolve(arg("--frp-bin-dir"));
const requestedAddr = arg("--server-addr", false);
const visitorAddr = arg("--visitor-addr", false) ?? requestedAddr;
const suffix = process.platform === "win32" ? ".exe" : "";
const frpcBinary = join(binDir, `frpc${suffix}`);
const frpsBinary = join(binDir, `frps${suffix}`);
const hostBin = join(hostDir, "node_modules", "@deepseek-ai", "dsh", "lib", "bin.js");

function lanAddress() {
	if (requestedAddr) return requestedAddr;
	const candidates = [];
	for (const entries of Object.values(networkInterfaces())) {
		for (const entry of entries ?? []) {
			if (entry.family === "IPv4" && !entry.internal && !entry.address.startsWith("169.254.")) candidates.push(entry.address);
		}
	}
	candidates.sort((a, b) => {
		const score = (value) => value.startsWith("192.168.") ? 0 : value.startsWith("10.") ? 1 : 2;
		return score(a) - score(b);
	});
	if (candidates.length > 0) return candidates[0];
	throw new Error("No non-internal IPv4 address; pass --server-addr explicitly");
}

async function freePort(host) {
	const server = net.createServer();
	await new Promise((resolveListen, reject) => {
		server.once("error", reject);
		server.listen(0, host, resolveListen);
	});
	const port = server.address().port;
	await new Promise((resolveClose) => server.close(resolveClose));
	return port;
}

function isolatedEnv(dshHome, dshRemoteHome) {
	const env = {};
	for (const [key, value] of Object.entries(process.env)) {
		if (value === undefined || key.startsWith("DSH_") || key.startsWith("DSHR_")) continue;
		if (/(?:API_KEY|ACCESS_KEY|SECRET|TOKEN|PASSWORD|PASSWD|CREDENTIAL|PRIVATE_KEY)(?:$|_)/i.test(key)) continue;
		env[key] = value;
	}
	return { ...env, DSH_HOME: dshHome, DSH_REMOTE_HOME: dshRemoteHome };
}

async function bootHost(tempRoot) {
	const child = spawn(process.execPath, [hostBin, "--profile", "web", "--no-open", "--host", "127.0.0.1", "--port", "0"], {
		cwd: tempRoot,
		env: isolatedEnv(join(tempRoot, "dsh-home"), join(tempRoot, "dsh-remote-home")),
		stdio: ["ignore", "pipe", "pipe"],
		windowsHide: true,
	});
	let output = "";
	const stop = async () => {
		if (child.exitCode !== null || child.signalCode !== null) return;
		if (process.platform === "win32") spawnSync("taskkill", ["/pid", String(child.pid), "/T", "/F"], { stdio: "ignore" });
		else child.kill("SIGTERM");
		await Promise.race([new Promise((resolveExit) => child.once("exit", resolveExit)), new Promise((resolveDelay) => setTimeout(resolveDelay, 3_000))]);
	};
	child.stdout.on("data", (chunk) => { output = `${output}${chunk.toString("utf8")}`.slice(-100_000); });
	child.stderr.on("data", (chunk) => { output = `${output}${chunk.toString("utf8")}`.slice(-100_000); });
	const ready = await new Promise((resolveReady, reject) => {
		const timer = setTimeout(() => reject(new Error("Timed out starting isolated DSH Host")), 120_000);
		const inspect = () => {
			const clean = output.replace(/\x1b\[[0-9;]*m/g, "");
			const match = clean.match(/https?:\/\/127\.0\.0\.1:(\d+)\/?\?[^\s"']*?\btoken=([A-Za-z0-9_-]+)/);
			if (!match) return;
			clearTimeout(timer);
			resolveReady({ port: Number(match[1]), launchToken: match[2] });
		};
		child.stdout.on("data", inspect);
		child.stderr.on("data", inspect);
		child.once("error", () => { clearTimeout(timer); reject(new Error("Unable to spawn isolated DSH Host")); });
		child.once("exit", () => { clearTimeout(timer); reject(new Error("Isolated DSH Host exited before readiness")); });
	}).catch(async (error) => { await stop(); throw error; });
	if (ready.port === 18443) throw new Error("Refusing PC port 18443");
	return { ...ready, stop };
}

const serverAddr = lanAddress();
const tempBase = join(tmpdir(), "opencode");
await mkdir(tempBase, { recursive: true });
const tempRoot = await mkdtemp(join(tempBase, "native-real-frpc-"));
const workspace = join(tempRoot, "workspace");
await mkdir(workspace, { recursive: true });
const authToken = randomBytes(32).toString("base64url");
const visitorKey = randomBytes(32).toString("base64url");
const tunnelName = `nativefrpc${randomBytes(4).toString("hex")}`;
const controlPort = await freePort(serverAddr);
const statusPath = resolve(`${outputPath}.events.jsonl`);
const controlPath = resolve(`${outputPath}.control`);
let host;
let gateway;
let frps;
let closing = false;
let dropInFlight = false;
const gatewayHome = join(tempRoot, "gateway-home");

async function record(action, detail = {}) {
	await appendFile(statusPath, `${JSON.stringify({ at: new Date().toISOString(), action, ...detail })}\n`, "utf8");
}

async function close() {
	if (closing) return;
	closing = true;
	try { await gateway?.stop(); } catch { /* best effort isolated cleanup */ }
	try { await frps?.stop(); } catch { /* best effort isolated cleanup */ }
	try { await host?.stop(); } catch { /* best effort isolated cleanup */ }
	if (basename(tempRoot).startsWith("native-real-frpc-") && dirname(tempRoot) === tempBase) {
		await rm(tempRoot, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
	}
}

try {
	await mkdir(join(gatewayHome, "state"), { recursive: true });
	await writeFile(join(gatewayHome, "state", "secrets.json"), JSON.stringify({
		frpAuthToken: authToken, frpVisitorKey: visitorKey,
	}), { mode: 0o600 });
	host = await bootHost(tempRoot);
	const frpsConfig = join(tempRoot, "frps.toml");
	await writeFile(frpsConfig, renderFrpsToml({ bindAddr: serverAddr, bindPort: controlPort, authToken }), { mode: 0o600 });
	frps = new FrpSupervisor(frpsBinary, frpsConfig, (line) => {
		record("frps-log", { line: line.replaceAll(authToken, "[frp-auth]").replaceAll(visitorKey, "[visitor-key]") }).catch(() => {});
	});
	frps.start();
	const store = await Store.open(gatewayHome);
	gateway = new GatewayServer({
		store,
		config: {
			...structuredClone(DEFAULT_CONFIG),
			role: "desktop",
			listenHost: "127.0.0.1",
			listenPort: 0,
			upstreamHost: "127.0.0.1",
			upstreamPort: host.port,
			autoFixUpstreamPort: false,
			nativeApi: { enabled: true, writesEnabled: true, upstreamTimeoutMs: 8_000 },
			frp: {
				...structuredClone(DEFAULT_CONFIG.frp),
				enabled: true,
				binaryPath: frpcBinary,
				serverAddr,
				serverPort: controlPort,
				mode: "stcp",
				name: tunnelName,
				entryEnabled: false,
			},
		},
		env: {},
		log: () => {},
	});
	await gateway.start();
	if (gateway.actualPort === 18443) throw new Error("Refusing PC Gateway port 18443");
	const base = `https://127.0.0.1:${gateway.actualPort}`;
	const adminToken = (await store.ensureSecrets()).adminToken;
	const adminPost = (path, body = {}) => requestTls(`${base}/__dsh_remote__/${path}`, {
		method: "POST",
		headers: { "x-dshr-admin-token": adminToken, origin: base, "content-type": "application/json" },
		body: JSON.stringify(body),
	});
	const mint = await adminPost("admin/pair-code");
	if (mint.status !== 200) throw new Error("Fixture pairing mint failed");
	const pair = await requestTls(`${base}/__dsh_remote__/pair`, {
		method: "POST",
		headers: { origin: base, "content-type": "application/json" },
		body: JSON.stringify({ code: JSON.parse(mint.body).code, name: "native-real-frpc-setup" }),
	});
	const cookie = deviceCookieHeader(pair.setCookie);
	if (!cookie) throw new Error("Fixture setup Cookie missing");
	const launch = await adminPost("admin/launch-token", { token: host.launchToken });
	if (launch.status !== 200) throw new Error("Fixture launch-token delivery failed");
	await waitFor("real Host UpstreamSession ready", async () => {
		const response = await requestTls(`${base}/__dsh_remote__/native/v1/hello`, { headers: { cookie } });
		return response.status === 200 && JSON.parse(response.body).upstream?.status === "ready";
	}, 15_000);
	const nativePost = (path, body) => requestTls(`${base}/__dsh_remote__/native/v1/${path}`, {
		method: "POST",
		headers: { cookie, origin: base, "content-type": "application/json" },
		body: JSON.stringify(body),
	});
	const created = await nativePost("sessions", { cwd: workspace });
	if (created.status !== 200) throw new Error("Fixture Native session create failed");
	const sessionId = JSON.parse(created.body).sessionId;
	const sessionTitle = "workspace";	await mkdir(dirname(outputPath), { recursive: true });
	await writeFile(controlPath, "", { mode: 0o600 });
	await writeFile(statusPath, "", { mode: 0o600 });
	await record("ready", { serverAddr, visitorAddr: visitorAddr ?? serverAddr, controlPort, gatewayPort: gateway.actualPort, hostPort: host.port, tunnelName });
	await writeFile(outputPath, JSON.stringify({
		serverAddr: visitorAddr ?? serverAddr,
		serverPort: controlPort,
		authToken,
		secretKey: visitorKey,
		tunnelName,
		fingerprint: gateway.certificate?.fingerprintSha256,
		bindPort: 18443,
		component: "com.xiufeigo.dshremote.debug/com.xiufeigo.dshremote.nativeui.NativeTunnelFixtureActivity",
		nativeComponent: "com.xiufeigo.dshremote.debug/com.xiufeigo.dshremote.nativeui.NativeSessionsActivity",
		sessionTitle,
		controlPath,
		statusPath,
	}, null, 2), { mode: 0o600 });
	console.log(`NATIVE_REAL_FRPC_READY addr=${serverAddr} visitor=${visitorAddr ?? serverAddr} controlPort=${controlPort} gatewayPort=${gateway.actualPort} host=${basename(hostDir)}`);
	console.log(`Output: ${outputPath}`);
	console.log("No adb reverse is used. Stop with Ctrl+C; only the isolated temp tree is removed.");

	watch(controlPath, { persistent: true }, () => {
		if (dropInFlight || closing) return;
		readFile(controlPath, "utf8").then(async (command) => {
			if (command.trim() !== "drop-frps" || dropInFlight || closing) return;
			dropInFlight = true;
			await writeFile(controlPath, "", "utf8");
			await record("drop-frps-begin");
			await frps.stop();
			await record("drop-frps-stopped");
			setTimeout(() => {
				if (closing) return;
				frps.start();
				record("drop-frps-restarted").catch(() => {});
				dropInFlight = false;
			}, 1_500);
		}).catch(() => { dropInFlight = false; });
	});
} catch (error) {
	await close();
	throw error;
}

process.on("SIGINT", () => { close().finally(() => process.exit(0)); });
process.on("SIGTERM", () => { close().finally(() => process.exit(0)); });
