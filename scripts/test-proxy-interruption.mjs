#!/usr/bin/env node
/**
 * HTTP 反代断流回归。只在随机回环端口起假上游和 proxyHttp，按客户端实际收到的字节断言。
 * 运行：node --test scripts/test-proxy-interruption.mjs
 */
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import http from "node:http";
import { test } from "node:test";
import { proxyHttp } from "../packages/gateway/src/proxy.ts";

const host = "127.0.0.1";
const limit = 2 * 1024 * 1024;
const timeout = 5000;

async function listen(t, serve) {
	const server = http.createServer({ highWaterMark: 16 * 1024 }, serve);
	await new Promise((resolve, reject) => {
		server.once("error", reject);
		server.listen(0, host, resolve);
	});
	t.after(() => new Promise((resolve) => {
		server.close(resolve);
		server.closeAllConnections();
	}));
	return server.address().port;
}

async function request(t, serve, {
	path = "/", headers = {}, upstream = {}, transform = (body) => body, observeFront, onHeaders, onFirstChunk,
} = {}) {
	const port = await listen(t, serve);
	const front = await listen(t, (req, res) => {
		observeFront?.(res);
		proxyHttp(req, res, { host, port, ...upstream }, transform);
	});
	return new Promise((resolve, reject) => {
		const req = http.get({ host, port: front, path, headers, agent: false }, (res) => {
			onHeaders?.();
			const chunks = [];
			res.on("data", (chunk) => {
				chunks.push(chunk);
				if (chunks.length === 1) onFirstChunk?.();
			});
			res.on("error", (error) => {
				if (error.code !== "ECONNRESET") reject(error);
			});
			res.on("close", () => resolve({
				status: res.statusCode, complete: res.complete, aborted: res.aborted,
				headers: res.headers, body: Buffer.concat(chunks),
			}));
		});
		req.on("error", reject);
	});
}

test("注入前上游只发半页就断开，返回完整 502", { timeout }, async (t) => {
	let transformed = false;
	const reply = await request(t, (_req, res) => {
		res.writeHead(200, { "content-type": "text/html", "content-length": "1000" });
		res.write("<html>partial", () => res.socket.end());
	}, { transform: (body) => { transformed = true; return body; } });
	assert.equal(reply.status, 502);
	assert.equal(reply.complete, true);
	assert.equal(transformed, false);
});

test("注入函数抛错时不能发出空白 200", { timeout }, async (t) => {
	const reply = await request(t, (_req, res) => {
		res.writeHead(200, { "content-type": "text/html" }).end("<html>ok</html>");
	}, { transform: () => { throw new Error("injection failed"); } });
	assert.equal(reply.status, 502);
	assert.equal(reply.complete, true);
});

for (const [name, path, headers, partial, encoding] of [
	["API 直通", "/api/data", { "content-type": "application/json" }, '{"items":'],
	["SSE", "/events", { "content-type": "text/event-stream" }, "data: first\n\n", "gzip"],
	["网关 gzip", "/app.js", { "content-type": "application/javascript" }, randomBytes(128 * 1024), "gzip"],
	["已声明长度的大 HTML", "/", { "content-type": "text/html", "content-length": String(limit + 1) }, "<html>"],
	["分块 HTML 超限切换直通", "/", { "content-type": "text/html" }, Buffer.alloc(limit + 4096, 65)],
]) {
	test(`${name} 中途断流，客户端能识别不完整响应`, { timeout }, async (t) => {
		let source;
		const reply = await request(t, (_req, res) => {
			source = res;
			res.writeHead(200, headers);
			res.write(partial);
		}, {
			path, headers: { "accept-encoding": encoding ?? "identity" },
			// 等下游已收到正文再中断，避免与“响应头尚未发出”的分支混淆。
			onFirstChunk: () => source.socket.end(),
		});
		assert.equal(reply.status, 200);
		assert.ok(reply.body.length > 0);
		assert.equal(reply.aborted, true);
		assert.equal(reply.complete, false);
	});
}

test("SSE 静默时先转发响应头，后续事件逐条送达", { timeout }, async (t) => {
	let source;
	const reply = await request(t, (_req, res) => {
		source = res;
		res.writeHead(200, { "content-type": "text/event-stream" });
		res.flushHeaders();
	}, {
		path: "/events", headers: { "accept-encoding": "gzip" },
		onHeaders: () => source.write("data: first\n\n"),
		onFirstChunk: () => source.end("data: second\n\n"),
	});
	assert.equal(reply.complete, true);
	assert.equal(reply.headers["content-encoding"], undefined);
	assert.equal(reply.body.toString(), "data: first\n\ndata: second\n\n");
});

test("分块 HTML 超限后，缓冲前缀和后续块均遵守下游背压且无丢失", { timeout }, async (t) => {
	const body = randomBytes(limit + 256 * 1024);
	let blocked = 0;
	let ignored = 0;
	const reply = await request(t, (_req, res) => {
		res.writeHead(200, { "content-type": "text/html", "content-security-policy": "default-src 'self'" });
		res.write(body.subarray(0, limit));
		res.end(body.subarray(limit));
	}, {
		observeFront(res) {
			const write = res.write;
			res.write = function (...args) {
				if (this.writableNeedDrain) ignored++;
				const ok = write.apply(this, args);
				if (!ok) blocked++;
				return ok;
			};
		},
	});
	assert.ok(blocked > 0, "用例必须经历背压");
	assert.equal(ignored, 0, "write 返回 false 后必须等 drain");
	assert.equal(reply.complete, true);
	assert.equal(reply.headers["content-security-policy"], "default-src 'self'");
	assert.deepEqual(reply.body, body);
});

test("重试接管后，已丢弃的 302 响应中断不影响第二跳", { timeout }, async (t) => {
	const cookies = [];
	const reply = await request(t, (req, res) => {
		cookies.push(req.headers.cookie);
		if (cookies.length === 1) {
			res.writeHead(302, { location: "/__dsh_remote__/login", "content-length": "1000" });
			res.write("partial redirect", () => res.socket.end());
			return;
		}
		res.writeHead(200, { "content-type": "text/plain" }).end("retried");
	}, {
		upstream: { sessionCookie: "device=old", onUnauthorized: async () => "device=new" },
	});
	assert.deepEqual(cookies, ["device=old", "device=new"]);
	assert.equal(reply.status, 200);
	assert.equal(reply.complete, true);
	assert.equal(reply.body.toString(), "retried");
});

test("授权重试的第二跳在注入前断流，仍返回 502 且不再重试", { timeout }, async (t) => {
	let hits = 0;
	const reply = await request(t, (_req, res) => {
		if (++hits === 1) {
			res.writeHead(302, { location: "/__dsh_remote__/login" }).end();
			return;
		}
		res.writeHead(200, { "content-type": "text/html", "content-length": "1000" });
		res.write("partial page", () => res.socket.end());
	}, {
		upstream: { sessionCookie: "device=old", onUnauthorized: async () => "device=new" },
	});
	assert.equal(hits, 2);
	assert.equal(reply.status, 502);
	assert.equal(reply.complete, true);
});
