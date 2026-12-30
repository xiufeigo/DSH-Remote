/**
 * 真·远程浏览器服务（网关侧）：
 * 复用宿主机已安装的 Edge / Chrome / Chromium（`--headless=new --remote-debugging-pipe`），
 * 通过 CDP 原生 `Page.startScreencast` + `Input.*` 将服务端网络视角的真实网页画面与
 * 触控/键盘交互经 WebSocket（`/__dshr_browser__/ws`）流式传输给 Kotlin 原生右侧栏。
 *
 * 安全约束：
 * - 仅允许在已通过网关设备认证 + 同源检查后接入；
 * - 阻止访问 `file:` / `chrome:` / `javascript:` 等危险协议，以及 DSH 上游自身 / 网关自身端口；
 * - 路由前缀使用 `/__dshr_browser__/`（而非 `/__dsh_remote__/`），以便经云端 edge 网关认证后
 *   透明隧道转发至 PC 桌面网关执行，无需升级已有云端 edge。
 * - 零第三方依赖：使用 Node 内置 crypto / child_process 与现有 `wsframe.ts`。
 */

import { spawn, spawnSync, type ChildProcess } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, mkdtempSync, rmSync } from "node:fs";
import type { IncomingMessage } from "node:http";
import os from "node:os";
import path from "node:path";
import type { Duplex, Readable, Writable } from "node:stream";
import {
	OPCODE_BINARY,
	OPCODE_CLOSE,
	OPCODE_CONTINUATION,
	OPCODE_PING,
	OPCODE_PONG,
	OPCODE_TEXT,
	decodeFrames,
	encodeCloseFrame,
	encodeServerFrame,
} from "./wsframe.ts";

export const REMOTE_BROWSER_PREFIX = "/__dshr_browser__/";
export const REMOTE_BROWSER_STATUS_PATH = "/__dshr_browser__/status";
export const REMOTE_BROWSER_WS_PATH = "/__dshr_browser__/ws";

const WS_MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
const MAX_WS_BUFFER_BYTES = 2 * 1024 * 1024;
const MAX_UNACKED_FRAMES = 2;
const DEFAULT_WIDTH = 640;
const DEFAULT_HEIGHT = 720;
const DEFAULT_DPR = 1;
const MIN_WIDTH = 320;
const MAX_WIDTH = 2560;
const MIN_HEIGHT = 240;
const MAX_HEIGHT = 2560;

export interface RemoteBrowserServiceOptions {
	resolveBlockedPorts: () => Array<number | undefined>;
	log?: (line: string) => void;
	env?: NodeJS.ProcessEnv;
}

interface ChromiumLocation {
	bin: string;
	name: string;
}

interface PendingCdp {
	resolve: (result: Record<string, unknown>) => void;
	reject: (error: Error) => void;
	timer: NodeJS.Timeout;
}

function browserNameFor(binPath: string): string {
	const base = path.basename(binPath).toLowerCase();
	if (base.includes("msedge") || base.includes("edge")) return "Microsoft Edge";
	if (base.includes("chrome")) return "Google Chrome";
	if (base.includes("chromium")) return "Chromium";
	return path.basename(binPath);
}

function findInPath(names: string[], env: NodeJS.ProcessEnv): string | undefined {
	const pathVal = env.PATH ?? env.Path ?? "";
	const sep = process.platform === "win32" ? ";" : ":";
	for (const dir of pathVal.split(sep)) {
		if (!dir) continue;
		for (const name of names) {
			const candidate = path.join(dir, name);
			if (existsSync(candidate)) return candidate;
		}
	}
	return undefined;
}

export function locateChromiumBinary(env: NodeJS.ProcessEnv = process.env): ChromiumLocation | undefined {
	const explicit = env.DSH_REMOTE_BROWSER_BIN?.trim();
	if (explicit && existsSync(explicit)) {
		return { bin: explicit, name: browserNameFor(explicit) };
	}

	const candidates: string[] = [];
	if (process.platform === "win32") {
		const pf86 = env["ProgramFiles(x86)"] ?? "C:\\Program Files (x86)";
		const pf = env["ProgramFiles"] ?? "C:\\Program Files";
		const local = env["LOCALAPPDATA"] ?? "";
		candidates.push(
			path.join(pf86, "Microsoft", "Edge", "Application", "msedge.exe"),
			path.join(pf, "Microsoft", "Edge", "Application", "msedge.exe"),
			path.join(pf, "Google", "Chrome", "Application", "chrome.exe"),
			path.join(pf86, "Google", "Chrome", "Application", "chrome.exe"),
		);
		if (local) {
			candidates.push(
				path.join(local, "Microsoft", "Edge", "Application", "msedge.exe"),
				path.join(local, "Google", "Chrome", "Application", "chrome.exe"),
			);
		}
	} else if (process.platform === "darwin") {
		candidates.push(
			"/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
			"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
			"/Applications/Chromium.app/Contents/MacOS/Chromium",
		);
	} else {
		const hit = findInPath(["microsoft-edge", "google-chrome", "chromium", "chromium-browser"], env);
		if (hit) return { bin: hit, name: browserNameFor(hit) };
	}

	for (const candidate of candidates) {
		if (existsSync(candidate)) {
			return { bin: candidate, name: browserNameFor(candidate) };
		}
	}
	return undefined;
}

function isLoopbackHost(hostname: string): boolean {
	const h = hostname.toLowerCase();
	return h === "localhost" || h === "127.0.0.1" || h === "::1" || h === "[::1]";
}

function effectivePort(url: URL): number {
	if (url.port) return Number(url.port);
	return url.protocol === "https:" || url.protocol === "wss:" ? 443 : 80;
}

function validateRemoteUrl(raw: string, blockedPorts: Set<number>): { ok: true; url: string } | { ok: false; message: string } {
	const trimmed = raw.trim();
	if (trimmed.length === 0) return { ok: false, message: "请输入地址。" };
	if (trimmed.length > 2048) return { ok: false, message: "这个地址无效或过长。" };
	const withScheme = trimmed.includes("://")
		? trimmed
		: /^(localhost|127\.0\.0\.1|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/i.test(trimmed)
			? `http://${trimmed}`
			: `https://${trimmed}`;
	let parsed: URL;
	try {
		parsed = new URL(withScheme);
	} catch {
		return { ok: false, message: "这个地址无效或过长。" };
	}
	if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
		return { ok: false, message: "仅支持 HTTP 与 HTTPS 地址。" };
	}
	if (parsed.username !== "" || parsed.password !== "") {
		return { ok: false, message: "地址不能包含用户名或密码。" };
	}
	if (isLoopbackHost(parsed.hostname) && blockedPorts.has(effectivePort(parsed))) {
		return { ok: false, message: "不能在远程浏览器中打开 DSH 应用自身。" };
	}
	return { ok: true, url: parsed.href };
}

function isRequestBlocked(rawUrl: string, blockedPorts: Set<number>): boolean {
	let parsed: URL;
	try {
		parsed = new URL(rawUrl);
	} catch {
		return true;
	}
	if (parsed.protocol === "about:" || parsed.protocol === "data:" || parsed.protocol === "blob:") {
		return false;
	}
	if (!["http:", "https:", "ws:", "wss:"].includes(parsed.protocol)) {
		return true;
	}
	if (parsed.username !== "" || parsed.password !== "") {
		return true;
	}
	if (isLoopbackHost(parsed.hostname) && blockedPorts.has(effectivePort(parsed))) {
		return true;
	}
	return false;
}

function clampInt(value: unknown, fallback: number, min: number, max: number): number {
	const num = typeof value === "number" && Number.isFinite(value) ? Math.round(value) : fallback;
	return Math.max(min, Math.min(max, num));
}

function clampNum(value: unknown, fallback: number, min: number, max: number): number {
	const num = typeof value === "number" && Number.isFinite(value) ? value : fallback;
	return Math.max(min, Math.min(max, num));
}

function killProcessTree(proc: ChildProcess | undefined): void {
	if (proc === undefined || proc.pid === undefined) return;
	if (process.platform === "win32") {
		try {
			spawnSync("taskkill", ["/PID", String(proc.pid), "/T", "/F"], { windowsHide: true, stdio: "ignore" });
		} catch {
			try { proc.kill("SIGKILL"); } catch { /* already dead */ }
		}
		return;
	}
	try { proc.kill("SIGKILL"); } catch { /* already dead */ }
}

/** One client WebSocket attached to one headless Chromium browser instance. */
class RemoteBrowserSession {
	private readonly socket: Duplex;
	private readonly initialHead: Buffer;
	private readonly chromium: ChromiumLocation;
	private readonly resolveBlockedPorts: () => Array<number | undefined>;
	private readonly log: (line: string) => void;
	private readonly onClosed: () => void;
	private proc: ChildProcess | undefined;
	private userDataDir: string | undefined;
	private cdpWrite: Writable | undefined;
	private cdpRead: Readable | undefined;
	private cdpBuffer: Buffer = Buffer.alloc(0);
	private nextCdpId = 1;
	private readonly pendingCdp = new Map<number, PendingCdp>();
	private sessionId: string | undefined;
	private wsBuf: Buffer = Buffer.alloc(0);
	private fragOpcode: number | undefined;
	private fragChunks: Buffer[] = [];
	private closed = false;
	private screencastActive = false;
	private unackedFrames = 0;
	private viewportWidth = DEFAULT_WIDTH;
	private viewportHeight = DEFAULT_HEIGHT;
	private viewportDpr = DEFAULT_DPR;
	private currentUrl = "";
	private currentTitle = "";
	private loading = false;
	private canGoBack = false;
	private canGoForward = false;
	private closePromise: Promise<void> | undefined;

	constructor(
		socket: Duplex,
		initialHead: Buffer,
		chromium: ChromiumLocation,
		resolveBlockedPorts: () => Array<number | undefined>,
		log: (line: string) => void,
		onClosed: () => void,
	) {
		this.socket = socket;
		this.initialHead = initialHead;
		this.chromium = chromium;
		this.resolveBlockedPorts = resolveBlockedPorts;
		this.log = log;
		this.onClosed = onClosed;
	}

	private blockedPorts(): Set<number> {
		const out = new Set<number>();
		for (const p of this.resolveBlockedPorts()) {
			if (typeof p === "number" && Number.isInteger(p) && p > 0) out.add(p);
		}
		return out;
	}

	async start(): Promise<void> {
		this.socket.on("data", (chunk: Buffer) => this.onSocketData(chunk));
		this.socket.on("close", () => { void this.close(); });
		this.socket.on("end", () => { void this.close(); });
		this.socket.on("error", () => { void this.close(); });
		if (this.initialHead.length > 0) this.onSocketData(this.initialHead);

		try {
			await this.launchChromium();
			this.sendJson({ type: "ready", browser: this.chromium.name, width: this.viewportWidth, height: this.viewportHeight });
		} catch (error) {
			const message = error instanceof Error ? error.message : String(error);
			this.log(`[remote-browser] 启动失败：${message}`);
			this.sendJson({ type: "error", code: "browser-launch-failed", message: `无法启动服务端浏览器：${message}` });
			await this.close();
		}
	}

	private async launchChromium(): Promise<void> {
		const dir = mkdtempSync(path.join(os.tmpdir(), "dshr-browser-"));
		this.userDataDir = dir;
		const args = [
			"--headless=new",
			"--remote-debugging-pipe",
			`--user-data-dir=${dir}`,
			"--no-first-run",
			"--no-default-browser-check",
			"--disable-background-networking",
			"--disable-sync",
			"--disable-features=TranslateUI",
			"--disable-extensions",
			"--mute-audio",
			`--window-size=${this.viewportWidth},${this.viewportHeight}`,
			"about:blank",
		];
		const proc = spawn(this.chromium.bin, args, {
			stdio: ["ignore", "ignore", "ignore", "pipe", "pipe"],
			windowsHide: true,
		});
		this.proc = proc;
		const writePipe = proc.stdio[3] as Writable | null;
		const readPipe = proc.stdio[4] as Readable | null;
		if (!writePipe || !readPipe) {
			throw new Error("浏览器 CDP 管道不可用");
		}
		this.cdpWrite = writePipe;
		this.cdpRead = readPipe;

		// Absorb EPIPE/write errors when Chromium exits abruptly so gateway never crashes.
		writePipe.on("error", () => {});
		readPipe.on("error", () => {});
		readPipe.on("data", (chunk: Buffer) => this.onCdpData(chunk));
		proc.on("exit", (code) => {
			if (!this.closed) {
				this.log(`[remote-browser] 浏览器进程退出 (code=${String(code)})`);
				this.sendJson({ type: "error", code: "browser-exited", message: "服务端浏览器已退出" });
				void this.close();
			}
		});
		proc.on("error", (err) => {
			if (!this.closed) {
				this.log(`[remote-browser] 浏览器进程错误：${err.message}`);
				this.sendJson({ type: "error", code: "browser-error", message: err.message });
				void this.close();
			}
		});

		const targetsRes = await this.sendCdp("Target.getTargets", {});
		const targetInfos = Array.isArray(targetsRes.targetInfos) ? targetsRes.targetInfos : [];
		let pageTarget = targetInfos.find(
			(t): t is Record<string, unknown> => typeof t === "object" && t !== null && (t as Record<string, unknown>).type === "page",
		);
		if (!pageTarget) {
			const created = await this.sendCdp("Target.createTarget", { url: "about:blank" });
			pageTarget = { targetId: created.targetId };
		}
		const targetId = String(pageTarget.targetId ?? "");
		if (!targetId) throw new Error("未找到可用的浏览器页面目标");

		const attached = await this.sendCdp("Target.attachToTarget", { targetId, flatten: true });
		this.sessionId = String(attached.sessionId ?? "");
		if (!this.sessionId) throw new Error("无法附着到浏览器页面");

		await this.sendCdp("Page.enable", {}, this.sessionId);
		await this.sendCdp("Runtime.enable", {}, this.sessionId);
		await this.sendCdp("Network.enable", {}, this.sessionId);
		await this.sendCdp("Fetch.enable", { patterns: [{ urlPattern: "*", requestStage: "Request" }] }, this.sessionId);
		await this.applyViewport();
	}

	private sendCdp(method: string, params: Record<string, unknown>, sessionId?: string): Promise<Record<string, unknown>> {
		if (this.closed || !this.cdpWrite || this.cdpWrite.destroyed) {
			return Promise.reject(new Error("CDP 连接已关闭"));
		}
		const id = this.nextCdpId++;
		const message: Record<string, unknown> = { id, method, params };
		if (sessionId) message.sessionId = sessionId;
		return new Promise((resolve, reject) => {
			const timer = setTimeout(() => {
				this.pendingCdp.delete(id);
				reject(new Error(`CDP 调用超时: ${method}`));
			}, 15_000);
			timer.unref?.();
			this.pendingCdp.set(id, { resolve, reject, timer });
			try {
				this.cdpWrite?.write(`${JSON.stringify(message)}\0`);
			} catch (err) {
				clearTimeout(timer);
				this.pendingCdp.delete(id);
				reject(err instanceof Error ? err : new Error(String(err)));
			}
		});
	}

	private onCdpData(chunk: Buffer): void {
		this.cdpBuffer = Buffer.concat([this.cdpBuffer, chunk]);
		let nulIndex = this.cdpBuffer.indexOf(0);
		while (nulIndex !== -1) {
			const slice = this.cdpBuffer.subarray(0, nulIndex).toString("utf8");
			this.cdpBuffer = this.cdpBuffer.subarray(nulIndex + 1);
			if (slice.length > 0) this.handleCdpMessage(slice);
			nulIndex = this.cdpBuffer.indexOf(0);
		}
	}

	private handleCdpMessage(raw: string): void {
		let msg: Record<string, unknown>;
		try {
			msg = JSON.parse(raw) as Record<string, unknown>;
		} catch {
			return;
		}
		if (typeof msg.id === "number") {
			const pending = this.pendingCdp.get(msg.id);
			if (!pending) return;
			clearTimeout(pending.timer);
			this.pendingCdp.delete(msg.id);
			if (msg.error && typeof msg.error === "object") {
				const errObj = msg.error as Record<string, unknown>;
				pending.reject(new Error(String(errObj.message ?? "CDP error")));
			} else {
				pending.resolve((msg.result as Record<string, unknown> | undefined) ?? {});
			}
			return;
		}
		if (typeof msg.method !== "string") return;
		const params = (msg.params as Record<string, unknown> | undefined) ?? {};
		this.handleCdpEvent(msg.method, params);
	}

	private handleCdpEvent(method: string, params: Record<string, unknown>): void {
		if (!this.sessionId || this.closed) return;
		switch (method) {
			case "Fetch.requestPaused": {
				const requestId = String(params.requestId ?? "");
				const reqObj = (params.request as Record<string, unknown> | undefined) ?? {};
				const reqUrl = String(reqObj.url ?? "");
				if (requestId) {
					if (isRequestBlocked(reqUrl, this.blockedPorts())) {
						void this.sendCdp("Fetch.failRequest", { requestId, errorReason: "BlockedByClient" }, this.sessionId).catch(() => {});
					} else {
						void this.sendCdp("Fetch.continueRequest", { requestId }, this.sessionId).catch(() => {});
					}
				}
				break;
			}
			case "Page.screencastFrame": {
				const sid = typeof params.sessionId === "number" ? params.sessionId : 0;
				const data = typeof params.data === "string" ? params.data : "";
				const meta = (params.metadata as Record<string, unknown> | undefined) ?? {};
				// Always ack CDP so Chromium keeps producing frames, while gating client sends to avoid backlog.
				void this.sendCdp("Page.screencastFrameAck", { sessionId: sid }, this.sessionId).catch(() => {});
				if (data && this.unackedFrames < MAX_UNACKED_FRAMES) {
					this.unackedFrames += 1;
					this.sendJson({
						type: "frame",
						sessionId: sid,
						data,
						width: typeof meta.deviceWidth === "number" ? meta.deviceWidth : this.viewportWidth,
						height: typeof meta.deviceHeight === "number" ? meta.deviceHeight : this.viewportHeight,
					});
				}
				break;
			}
			case "Page.frameStartedLoading": {
				this.loading = true;
				this.emitNav();
				break;
			}
			case "Page.frameNavigated": {
				const frame = params.frame as Record<string, unknown> | undefined;
				if (frame && !frame.parentId && typeof frame.url === "string") {
					this.currentUrl = frame.url;
					void this.refreshNavState();
				}
				break;
			}
			case "Page.navigatedWithinDocument": {
				if (typeof params.url === "string") this.currentUrl = params.url;
				void this.refreshNavState();
				break;
			}
			case "Page.loadEventFired": {
				this.loading = false;
				void this.refreshNavState();
				break;
			}
			case "Page.frameStoppedLoading": {
				this.loading = false;
				void this.refreshNavState();
				break;
			}
		}
	}

	private async refreshNavState(): Promise<void> {
		if (!this.sessionId || this.closed) return;
		try {
			const hist = await this.sendCdp("Page.getNavigationHistory", {}, this.sessionId);
			const idx = typeof hist.currentIndex === "number" ? hist.currentIndex : 0;
			const entries = Array.isArray(hist.entries) ? hist.entries : [];
			this.canGoBack = idx > 0;
			this.canGoForward = idx >= 0 && idx < entries.length - 1;
			const current = entries[idx] as Record<string, unknown> | undefined;
			if (current) {
				if (typeof current.url === "string" && current.url !== "about:blank") this.currentUrl = current.url;
				if (typeof current.title === "string") this.currentTitle = current.title;
			}
		} catch { /* ignore transient nav race */ }
		this.emitNav();
	}

	private emitNav(): void {
		this.sendJson({
			type: "nav",
			url: this.currentUrl === "about:blank" ? "" : this.currentUrl,
			title: this.currentTitle,
			loading: this.loading,
			canGoBack: this.canGoBack,
			canGoForward: this.canGoForward,
		});
	}

	private async applyViewport(): Promise<void> {
		if (!this.sessionId || this.closed) return;
		await this.sendCdp(
			"Emulation.setDeviceMetricsOverride",
			{
				width: this.viewportWidth,
				height: this.viewportHeight,
				deviceScaleFactor: this.viewportDpr,
				mobile: this.viewportWidth < 500,
			},
			this.sessionId,
		).catch(() => {});
		if (this.screencastActive) {
			await this.sendCdp("Page.stopScreencast", {}, this.sessionId).catch(() => {});
		}
		this.screencastActive = true;
		await this.sendCdp(
			"Page.startScreencast",
			{
				format: "jpeg",
				quality: 72,
				maxWidth: Math.min(1600, Math.round(this.viewportWidth * this.viewportDpr)),
				maxHeight: Math.min(1600, Math.round(this.viewportHeight * this.viewportDpr)),
				everyNthFrame: 1,
			},
			this.sessionId,
		).catch(() => {});
	}

	private onSocketData(chunk: Buffer): void {
		if (this.closed) return;
		this.wsBuf = Buffer.concat([this.wsBuf, chunk]);
		if (this.wsBuf.length > MAX_WS_BUFFER_BYTES) {
			void this.close(1009, "message-too-large");
			return;
		}
		const decoded = decodeFrames(this.wsBuf);
		if (!decoded.ok) {
			void this.close(1002, "protocol-error");
			return;
		}
		this.wsBuf = decoded.rest;
		for (const frame of decoded.frames) {
			if (frame.opcode === OPCODE_CLOSE) {
				void this.close(1000, "closed");
				return;
			}
			if (frame.opcode === OPCODE_PING) {
				this.sendRaw(encodeServerFrame(OPCODE_PONG, frame.payload));
				continue;
			}
			if (frame.opcode === OPCODE_PONG) continue;
			if (frame.opcode === OPCODE_TEXT || frame.opcode === OPCODE_BINARY) {
				if (frame.fin) {
					this.handleClientText(frame.payload.toString("utf8"));
				} else {
					this.fragOpcode = frame.opcode;
					this.fragChunks = [frame.payload];
				}
			} else if (frame.opcode === OPCODE_CONTINUATION && this.fragOpcode !== undefined) {
				this.fragChunks.push(frame.payload);
				if (frame.fin) {
					const full = Buffer.concat(this.fragChunks);
					this.fragOpcode = undefined;
					this.fragChunks = [];
					this.handleClientText(full.toString("utf8"));
				}
			}
		}
	}

	private handleClientText(text: string): void {
		let cmd: Record<string, unknown>;
		try {
			cmd = JSON.parse(text) as Record<string, unknown>;
		} catch {
			return;
		}
		void this.executeCommand(cmd).catch((err) => {
			this.log(`[remote-browser] 指令失败：${err instanceof Error ? err.message : String(err)}`);
		});
	}

	private async executeCommand(cmd: Record<string, unknown>): Promise<void> {
		if (!this.sessionId || this.closed) return;
		switch (cmd.type) {
			case "ack": {
				if (this.unackedFrames > 0) this.unackedFrames -= 1;
				break;
			}
			case "navigate": {
				const checked = validateRemoteUrl(String(cmd.url ?? ""), this.blockedPorts());
				if (!checked.ok) {
					this.sendJson({ type: "error", code: "invalid-url", message: checked.message });
					return;
				}
				this.loading = true;
				this.currentUrl = checked.url;
				this.emitNav();
				const res = await this.sendCdp("Page.navigate", { url: checked.url }, this.sessionId);
				if (typeof res.errorText === "string" && res.errorText.length > 0) {
					this.loading = false;
					this.emitNav();
					this.sendJson({ type: "error", code: "navigate-failed", message: `页面加载失败：${res.errorText}` });
				} else {
					await this.refreshNavState();
				}
				break;
			}
			case "back": {
				const hist = await this.sendCdp("Page.getNavigationHistory", {}, this.sessionId);
				const idx = typeof hist.currentIndex === "number" ? hist.currentIndex : 0;
				const entries = Array.isArray(hist.entries) ? hist.entries : [];
				if (idx > 0) {
					const target = entries[idx - 1] as Record<string, unknown>;
					await this.sendCdp("Page.navigateToHistoryEntry", { entryId: target.id }, this.sessionId);
					await this.refreshNavState();
				}
				break;
			}
			case "forward": {
				const hist = await this.sendCdp("Page.getNavigationHistory", {}, this.sessionId);
				const idx = typeof hist.currentIndex === "number" ? hist.currentIndex : 0;
				const entries = Array.isArray(hist.entries) ? hist.entries : [];
				if (idx < entries.length - 1) {
					const target = entries[idx + 1] as Record<string, unknown>;
					await this.sendCdp("Page.navigateToHistoryEntry", { entryId: target.id }, this.sessionId);
					await this.refreshNavState();
				}
				break;
			}
			case "reload": {
				this.loading = true;
				this.emitNav();
				await this.sendCdp("Page.reload", {}, this.sessionId);
				break;
			}
			case "viewport": {
				const w = clampInt(cmd.width, this.viewportWidth, MIN_WIDTH, MAX_WIDTH);
				const h = clampInt(cmd.height, this.viewportHeight, MIN_HEIGHT, MAX_HEIGHT);
				const dpr = clampNum(cmd.dpr, this.viewportDpr, 1, 3);
				if (w !== this.viewportWidth || h !== this.viewportHeight || Math.abs(dpr - this.viewportDpr) > 0.05) {
					this.viewportWidth = w;
					this.viewportHeight = h;
					this.viewportDpr = dpr;
					await this.applyViewport();
				}
				break;
			}
			case "mouse": {
				const action = String(cmd.action ?? "click");
				const x = clampNum(cmd.x, 0, 0, this.viewportWidth);
				const y = clampNum(cmd.y, 0, 0, this.viewportHeight);
				const button = cmd.button === "right" ? "right" : cmd.button === "middle" ? "middle" : "left";
				if (action === "click") {
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mouseMoved", x, y }, this.sessionId);
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mousePressed", x, y, button, clickCount: 1 }, this.sessionId);
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mouseReleased", x, y, button, clickCount: 1 }, this.sessionId);
					// Poll title shortly after click for synchronous DOM updates (e.g. SPA/button tests)
					setTimeout(() => { void this.refreshNavState(); }, 180).unref?.();
				} else if (action === "down") {
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mousePressed", x, y, button, clickCount: 1 }, this.sessionId);
				} else if (action === "up") {
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mouseReleased", x, y, button, clickCount: 1 }, this.sessionId);
				} else if (action === "move") {
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mouseMoved", x, y }, this.sessionId);
				} else if (action === "wheel") {
					const deltaX = clampNum(cmd.deltaX, 0, -2000, 2000);
					const deltaY = clampNum(cmd.deltaY, 0, -2000, 2000);
					await this.sendCdp("Input.dispatchMouseEvent", { type: "mouseWheel", x, y, deltaX, deltaY }, this.sessionId);
				}
				break;
			}
			case "key": {
				const action = String(cmd.action ?? "text");
				if (action === "text" && typeof cmd.text === "string" && cmd.text.length > 0) {
					await this.sendCdp("Input.insertText", { text: cmd.text }, this.sessionId);
				} else if (action === "key") {
					const key = String(cmd.key ?? "");
					const code = typeof cmd.code === "string" && cmd.code.length > 0 ? cmd.code : key;
					const vk = typeof cmd.keyCode === "number" ? cmd.keyCode : 0;
					const payload: Record<string, unknown> = { type: "keyDown", key, code };
					if (vk > 0) {
						payload.windowsVirtualKeyCode = vk;
						payload.nativeVirtualKeyCode = vk;
					}
					if (key === "Enter") payload.text = "\r";
					await this.sendCdp("Input.dispatchKeyEvent", payload, this.sessionId);
					const upPayload: Record<string, unknown> = { type: "keyUp", key, code };
					if (vk > 0) {
						upPayload.windowsVirtualKeyCode = vk;
						upPayload.nativeVirtualKeyCode = vk;
					}
					await this.sendCdp("Input.dispatchKeyEvent", upPayload, this.sessionId);
				}
				break;
			}
		}
	}

	private sendJson(payload: Record<string, unknown>): void {
		this.sendRaw(encodeServerFrame(OPCODE_TEXT, Buffer.from(JSON.stringify(payload), "utf8")));
	}

	private sendRaw(buf: Buffer): void {
		if (this.closed || this.socket.destroyed) return;
		try {
			this.socket.write(buf);
		} catch { /* socket closing */ }
	}

	close(code = 1000, reason = ""): Promise<void> {
		if (this.closePromise) return this.closePromise;
		this.closed = true;
		this.closePromise = (async () => {
			for (const [, p] of this.pendingCdp) {
				clearTimeout(p.timer);
				p.reject(new Error("Session closed"));
			}
			this.pendingCdp.clear();
			try {
				if (!this.socket.destroyed) {
					this.socket.write(encodeCloseFrame(code, reason));
					this.socket.end();
				}
			} catch { /* ignore */ }
			try { this.socket.destroy(); } catch { /* ignore */ }
			try { this.cdpWrite?.destroy(); } catch { /* ignore */ }
			try { this.cdpRead?.destroy(); } catch { /* ignore */ }
			killProcessTree(this.proc);
			this.proc = undefined;
			if (this.userDataDir) {
				const dir = this.userDataDir;
				this.userDataDir = undefined;
				setTimeout(() => {
					try { rmSync(dir, { recursive: true, force: true }); } catch { /* best effort */ }
				}, 250).unref?.();
			}
			this.onClosed();
		})();
		return this.closePromise;
	}
}

export class RemoteBrowserService {
	private readonly chromium: ChromiumLocation | undefined;
	private readonly resolveBlockedPorts: () => Array<number | undefined>;
	private readonly log: (line: string) => void;
	private readonly sessions = new Set<RemoteBrowserSession>();

	constructor(options: RemoteBrowserServiceOptions) {
		this.resolveBlockedPorts = options.resolveBlockedPorts;
		this.log = options.log ?? (() => {});
		this.chromium = locateChromiumBinary(options.env ?? process.env);
	}

	isAvailable(): boolean {
		return this.chromium !== undefined;
	}

	browserName(): string | null {
		return this.chromium?.name ?? null;
	}

	handleUpgrade(req: IncomingMessage, socket: Duplex, head: Buffer): void {
		const rawKey = req.headers["sec-websocket-key"];
		const key = Array.isArray(rawKey) ? rawKey[0] : rawKey;
		if (!key) {
			socket.write("HTTP/1.1 400 Bad Request\r\nconnection: close\r\ncontent-length: 0\r\n\r\n");
			socket.destroy();
			return;
		}
		const accept = createHash("sha1").update(key + WS_MAGIC_GUID).digest("base64");
		socket.write(
			"HTTP/1.1 101 Switching Protocols\r\n" +
			"Upgrade: websocket\r\n" +
			"Connection: Upgrade\r\n" +
			`Sec-WebSocket-Accept: ${accept}\r\n` +
			"\r\n",
		);
		if (this.chromium === undefined) {
			const msg = encodeServerFrame(
				OPCODE_TEXT,
				Buffer.from(JSON.stringify({
					type: "error",
					code: "browser-unavailable",
					message: "服务端未检测到 Microsoft Edge 或 Google Chrome，无法启动远程浏览器。",
				}), "utf8"),
			);
			try {
				socket.write(msg);
				socket.write(encodeCloseFrame(1011, "browser-unavailable"));
				socket.end();
			} catch { /* ignore */ }
			socket.destroy();
			return;
		}
		const session = new RemoteBrowserSession(
			socket,
			head,
			this.chromium,
			this.resolveBlockedPorts,
			this.log,
			() => { this.sessions.delete(session); },
		);
		this.sessions.add(session);
		void session.start();
	}

	async close(): Promise<void> {
		const list = [...this.sessions];
		this.sessions.clear();
		await Promise.allSettled(list.map((s) => s.close(1001, "gateway-shutdown")));
	}
}
