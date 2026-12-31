import assert from "node:assert/strict";
import { createHash, randomBytes } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import http from "node:http";
import https from "node:https";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import tls from "node:tls";
import { DEFAULT_CONFIG } from "../packages/gateway/src/config.ts";
import {
	REMOTE_BROWSER_STATUS_PATH,
	REMOTE_BROWSER_WS_PATH,
	locateChromiumBinary,
} from "../packages/gateway/src/remote-browser.ts";
import { GatewayServer } from "../packages/gateway/src/server.ts";
import { Store } from "../packages/gateway/src/store.ts";
import { OPCODE_TEXT, decodeFrames, encodeClientFrame, findHttpHeadEnd } from "../packages/gateway/src/wsframe.ts";

function httpsRequest(port, method, reqPath, headers = {}, body = undefined) {
	return new Promise((resolve, reject) => {
		const req = https.request(
			{ host: "127.0.0.1", port, method, path: reqPath, headers, rejectUnauthorized: false },
			(res) => {
				const chunks = [];
				res.on("data", (c) => chunks.push(c));
				res.on("end", () => resolve({
					status: res.statusCode ?? 0,
					headers: res.headers,
					body: Buffer.concat(chunks).toString("utf8"),
				}));
			},
		);
		req.on("error", reject);
		if (body !== undefined) req.end(body);
		else req.end();
	});
}

function openWs(port, reqPath, cookie) {
	return new Promise((resolve, reject) => {
		const key = randomBytes(16).toString("base64");
		const expectedAccept = createHash("sha1")
			.update(`${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`)
			.digest("base64");
		const socket = tls.connect({ host: "127.0.0.1", port, rejectUnauthorized: false });
		let buf = Buffer.alloc(0);
		let upgraded = false;
		const listeners = [];
		const emit = (msg) => { for (const fn of [...listeners]) fn(msg); };

		const timer = setTimeout(() => {
			socket.destroy();
			reject(new Error("WS handshake timeout"));
		}, 8_000);

		socket.on("secureConnect", () => {
			const headers = [
				`GET ${reqPath} HTTP/1.1`,
				`Host: 127.0.0.1:${port}`,
				`Origin: https://127.0.0.1:${port}`,
				"Upgrade: websocket",
				"Connection: Upgrade",
				`Sec-WebSocket-Key: ${key}`,
				"Sec-WebSocket-Version: 13",
			];
			if (cookie) headers.push(`Cookie: ${cookie}`);
			socket.write(`${headers.join("\r\n")}\r\n\r\n`);
		});

		socket.on("data", (chunk) => {
			buf = Buffer.concat([buf, chunk]);
			if (!upgraded) {
				const end = findHttpHeadEnd(buf);
				if (end === -1) return;
				const head = buf.subarray(0, end).toString("utf8");
				buf = buf.subarray(end + 4);
				clearTimeout(timer);
				if (!head.startsWith("HTTP/1.1 101")) {
					socket.destroy();
					resolve({ status: Number(/HTTP\/1\.1 (\d+)/.exec(head)?.[1] ?? 0), head });
					return;
				}
				assert.ok(head.includes(expectedAccept), "Invalid Sec-WebSocket-Accept");
				upgraded = true;
				resolve({
					status: 101,
					sendJson(obj) {
						socket.write(encodeClientFrame(OPCODE_TEXT, Buffer.from(JSON.stringify(obj), "utf8")));
					},
					waitFor(predicate, timeoutMs = 15_000) {
						return new Promise((res, rej) => {
							const t = setTimeout(() => {
								const idx = listeners.indexOf(onMsg);
								if (idx >= 0) listeners.splice(idx, 1);
								rej(new Error("Timed out waiting for WS message"));
							}, timeoutMs);
							const onMsg = (msg) => {
								if (!predicate(msg)) return;
								clearTimeout(t);
								const idx = listeners.indexOf(onMsg);
								if (idx >= 0) listeners.splice(idx, 1);
								res(msg);
							};
							listeners.push(onMsg);
						});
					},
					close() {
						socket.destroy();
					},
				});
			}
			const decoded = decodeFrames(buf);
			if (!decoded.ok) return;
			buf = decoded.rest;
			for (const f of decoded.frames) {
				if (f.opcode === OPCODE_TEXT) {
					try { emit(JSON.parse(f.payload.toString("utf8"))); } catch { /* ignore */ }
				}
			}
		});

		socket.on("error", (err) => {
			clearTimeout(timer);
			if (!upgraded) reject(err);
		});
	});
}

test("remote browser rejects unauthenticated access and streams JPEG + mouse click over CDP", async (t) => {
	const chromium = locateChromiumBinary(process.env);
	if (!chromium) {
		t.skip("No Edge/Chrome/Chromium binary installed on this host");
		return;
	}

	const tmpDir = mkdtempSync(path.join(os.tmpdir(), "dshr-rb-test-"));
	const targetServer = http.createServer((_req, res) => {
		res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
		res.end(`<!doctype html><html><head><title>Remote Browser Test</title><style>
			html,body{margin:0;padding:0;width:100%;height:100%;background:#f5f7fb}
			button{position:fixed;left:20px;top:20px;width:240px;height:120px;font-size:24px}
		</style></head><body><button id="btn" onclick="document.title='Clicked OK';this.textContent='DONE'">Click</button></body></html>`);
	});
	await new Promise((r) => targetServer.listen(0, "127.0.0.1", r));
	const targetPort = targetServer.address().port;

	const store = await Store.open(tmpDir);
	const cfg = structuredClone(DEFAULT_CONFIG);
	cfg.listenPort = 0;
	cfg.upstreamPort = 1; // unreachable dummy
	cfg.frp.enabled = false;
	const gw = new GatewayServer({ store, config: cfg });
	await gw.start();
	const port = gw.actualPort;

	try {
		// Unauthenticated HTTP status & WS upgrade must be 401
		const unauthStatus = await httpsRequest(port, "GET", REMOTE_BROWSER_STATUS_PATH);
		assert.equal(unauthStatus.status, 401);
		const unauthWs = await openWs(port, REMOTE_BROWSER_WS_PATH, "");
		assert.equal(unauthWs.status, 401);

		// Mint paired device cookie via store
		const { token } = await store.addDevice("rb-test");
		const secrets = await store.ensureSecrets();
		const cookie = `dr_device_${secrets.instanceId}=${token}`;

		const authStatus = await httpsRequest(port, "GET", REMOTE_BROWSER_STATUS_PATH, { Cookie: cookie });
		assert.equal(authStatus.status, 200);
		const statusJson = JSON.parse(authStatus.body);
		assert.equal(statusJson.available, true);

		const ws = await openWs(port, REMOTE_BROWSER_WS_PATH, cookie);
		assert.equal(ws.status, 101);
		try {
			const ready = await ws.waitFor((m) => m.type === "ready" || m.type === "error", 20_000);
			assert.equal(ready.type, "ready", `Expected ready, got: ${JSON.stringify(ready)}`);

			const navPromise = ws.waitFor((m) => m.type === "nav" && m.title === "Remote Browser Test", 15_000);
			const framePromise = ws.waitFor((m) => m.type === "frame" && typeof m.data === "string" && m.data.length > 64, 15_000);
			ws.sendJson({ type: "navigate", url: `http://127.0.0.1:${targetPort}/` });

			const nav = await navPromise;
			assert.equal(nav.title, "Remote Browser Test");
			const frame = await framePromise;
			const jpeg = Buffer.from(frame.data, "base64");
			assert.equal(jpeg[0], 0xff, "JPEG SOI byte 0");
			assert.equal(jpeg[1], 0xd8, "JPEG SOI byte 1");
			ws.sendJson({ type: "ack", sessionId: frame.sessionId });

			// Click button at (100, 70) -> title updates to "Clicked OK"
			const clickedNav = ws.waitFor((m) => m.type === "nav" && m.title === "Clicked OK", 10_000);
			ws.sendJson({ type: "mouse", action: "click", x: 100, y: 70 });
			const nav2 = await clickedNav;
			assert.equal(nav2.title, "Clicked OK");

			// Loopback block against gateway's own port
			const blockedErr = ws.waitFor((m) => m.type === "error" && m.code === "invalid-url", 5_000);
			ws.sendJson({ type: "navigate", url: `https://127.0.0.1:${port}/` });
			await blockedErr;
		} finally {
			ws.close();
		}
	} finally {
		await gw.stop();
		await new Promise((r) => targetServer.close(r));
		await new Promise((r) => setTimeout(r, 400));
		rmSync(tmpDir, { recursive: true, force: true });
	}
});
