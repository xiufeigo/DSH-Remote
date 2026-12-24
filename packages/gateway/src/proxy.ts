/**
 * 反向代理：
 * - HTTP：用 node:http 客户端转发（解析/编码交给 Node），改写 Host/Origin/Referer
 *   为上游回环形态以通过 DSH 的浏览器信任栅栏；剥离本网关设备 Cookie 不外泄上游；
 *   DSH 0.1.2+ 下注入插件下发的上游浏览器会话 Cookie（session.ts）并通过
 *   onUnauthorized 在上游 401 时触发重铸；对小型 text/html 响应注入主屏标记；
 * - WebSocket 升级：认证通过后按原始字节管道直通（不改写帧），双向透传。
 */

import http from "node:http";
import https from "node:https";
import net from "node:net";
import { pipeline } from "node:stream";
import tls from "node:tls";
import zlib from "node:zlib";
import type { IncomingMessage, ServerResponse } from "node:http";
import { encodeClientFrame, encodePingFrame, findHttpHeadEnd, WsFrameBoundaryTracker, OPCODE_PING } from "./wsframe.ts";

export interface Upstream {
	host: string;
	port: number;
	/** 上游是 HTTPS（如隧道对端的 PC 网关自签服务）时按 TLS 连接，证书不校验（指纹可后续加）。 */
	tls?: boolean;
	/**
	 * 注入给上游的 Cookie（"name=value"）。
	 * 本机 DSH 会话由 session.ts 铸造；edge 对端设备凭据由 peer-device.ts 换取。
	 * 缺省则不注入。浏览器自己的 Cookie 一律不转发。
	 */
	sessionCookie?: string;
	/**
	 * 注入的 Cookie 被上游拒绝时回调。
	 * 返回新 Cookie 时，GET/HEAD 遇到对端登录跳转会用它重试一次。
	 */
	onUnauthorized?: () => void | Promise<string | undefined>;
	/** 对端登录跳转已经重试过，避免来回重放。 */
	authRetried?: boolean;
}

/** 上游明文 HTTP 持久连接池（进程级单例，keep-alive + 60s 保活）。 */
const plainUpstreamAgent = new http.Agent({
	keepAlive: true,
	keepAliveMsecs: 60_000,
	maxSockets: 256,
	maxFreeSockets: 64,
});

/** 上游 HTTPS 自签证书专用 agent（进程级单例，keep-alive 复用）。 */
const insecureUpstreamAgent = new https.Agent({
	rejectUnauthorized: false,
	keepAlive: true,
	keepAliveMsecs: 60_000,
	maxSockets: 256,
	maxFreeSockets: 64,
});

/** 内容寻址不可变静态资产 RAM 压缩缓存（32 MB 有界 LRU，单文件 ≤ 4 MB）。 */
const IMMUTABLE_CACHE_MAX_BYTES = 32 * 1024 * 1024;
const IMMUTABLE_CACHE_MAX_ENTRY_BYTES = 4 * 1024 * 1024;
interface CachedAssetEntry {
	headers: Record<string, string | string[]>;
	body: Buffer;
}
const immutableAssetCache = new Map<string, CachedAssetEntry>();
let immutableAssetCacheBytes = 0;

function immutableCacheGet(key: string): CachedAssetEntry | undefined {
	const entry = immutableAssetCache.get(key);
	if (entry === undefined) return undefined;
	// 刷新 LRU 顺序
	immutableAssetCache.delete(key);
	immutableAssetCache.set(key, entry);
	return entry;
}

function immutableCacheSet(key: string, headers: Record<string, string | string[]>, body: Buffer): void {
	if (body.length === 0 || body.length > IMMUTABLE_CACHE_MAX_ENTRY_BYTES) return;
	const existing = immutableAssetCache.get(key);
	if (existing !== undefined) {
		immutableAssetCacheBytes -= existing.body.length;
		immutableAssetCache.delete(key);
	}
	while (immutableAssetCacheBytes + body.length > IMMUTABLE_CACHE_MAX_BYTES && immutableAssetCache.size > 0) {
		const oldestKey = immutableAssetCache.keys().next().value;
		if (oldestKey === undefined) break;
		const oldest = immutableAssetCache.get(oldestKey);
		if (oldest !== undefined) immutableAssetCacheBytes -= oldest.body.length;
		immutableAssetCache.delete(oldestKey);
	}
	immutableAssetCache.set(key, { headers: { ...headers }, body });
	immutableAssetCacheBytes += body.length;
}

function isImmutableAssetUrl(rawUrl: string | undefined): boolean {
	const raw = String(rawUrl ?? "/");
	const qIdx = raw.indexOf("?");
	const pathname = qIdx >= 0 ? raw.slice(0, qIdx) : raw;
	if (isApiPath(pathname)) return false;
	if (HASHED_ASSET.test(pathname)) return true;
	if ((pathname === "/plugins" || pathname === "/plugins/") && qIdx >= 0) {
		const query = raw.slice(qIdx + 1);
		return /(?:^|&)rev=[0-9a-f]{8,}(?:&|$)/i.test(query);
	}
	return false;
}

function canUseImmutableCache(req: IncomingMessage): boolean {
	if (String(req.method ?? "GET").toUpperCase() !== "GET") return false;
	if (req.headers["range"] !== undefined || req.headers["if-none-match"] !== undefined || req.headers["if-modified-since"] !== undefined) {
		return false;
	}
	const reqCc = String(req.headers["cache-control"] ?? "").toLowerCase();
	if (reqCc.includes("no-cache") || reqCc.includes("no-store")) return false;
	return isImmutableAssetUrl(req.url);
}

const HOP_BY_HOP = new Set([
	"connection",
	"keep-alive",
	"proxy-authenticate",
	"proxy-authorization",
	"te",
	"trailer",
	"transfer-encoding",
	"upgrade",
	"proxy-connection",
]);

/** 允许整包缓冲后注入的 HTML 上限（超过则原样流式转发） */
const INJECT_MAX_BYTES = 2 * 1024 * 1024;

/**
 * T113：注入后的 HTML 参与压缩的最小原文长度。
 * 比这更短的页面压了也省不了几十字节，不值得多一层编解码（与 nginx `gzip_min_length` 同思路）。
 */
const GATEWAY_HTML_MIN_COMPRESS_BYTES = 1024;

/**
 * PERF-01：只有"可能返回待注入 HTML"的请求才强制 identity。
 * 判定：GET/HEAD + （根路径 / 目录 / .html 结尾 / Accept 含 text/html）。
 * 其余（JS/CSS/图片字体、/api JSON、WS 之前的普通 GET）透传客户端的
 * accept-encoding；客户端未声明时给上游 identity（REVIEW-01：不得把压缩
 * 字节透传给不支持解压的客户端），静态大包才能走压缩，隧道传输量按 DSH
 * 这类 Vite 包通常省 2/3 以上。
 * 注入正确性由响应侧兜底：见 proxyHttp 内压缩 HTML 的解压后再注入。
 */
export function wantsHtmlIdentity(req: IncomingMessage): boolean {
	const method = String(req.method ?? "GET").toUpperCase();
	if (method !== "GET" && method !== "HEAD") return false;
	const pathname = pathnameOf(req.url);
	// /api 只回 JSON/SSE，永不进 HTML 注入——即使形如目录也不强制 identity。
	if (isApiPath(pathname)) return false;
	if (pathname === "/" || pathname.endsWith("/") || pathname.toLowerCase().endsWith(".html")) return true;
	const accept = req.headers["accept"];
	const acceptText = Array.isArray(accept) ? accept.join(",") : String(accept ?? "");
	return acceptText.toLowerCase().includes("text/html");
}

/** 取请求路径（去 query；异常回退 "/"）。 */
export function pathnameOf(url: string | undefined): string {
	const raw = String(url ?? "/");
	return raw.split("?", 1)[0] ?? "/";
}

/** 上游 DSH 的 API 面（JSON/SSE）：永不 HTML 注入、永不网关侧压缩。 */
export function isApiPath(pathname: string): boolean {
	return pathname === "/api" || pathname.startsWith("/api/");
}

/**
 * DIAG-30s：带哈希指纹的静态资产（Vite 构建产物如 /assets/index-AbC123.js）
 * 且上游没给缓存头时，补一年 immutable。WebView 的 HTTP 缓存进程外持久、
 * 杀后台不丢——二次冷启动直接读盘，不再经隧道全量拉。只在上游无
 * cache-control 时补（尊重上游显式语义）；文件名无哈希的不碰（内容会变）。
 */
/**
 * 内容寻址文件名。哈希段必须像构建产物，而不是普通单词：
 * 小写十六进制（deadbeef）、含数字（AbC12345 / CCJJTK99），
 * 或 Vite 那种大小写混合（BPHePDI_）。纯大写 ABCDEFGH、纯小写单词、main_menu 不算。
 * 与 pwa.ts 里的 HASHED_NAME 逐字相同。
 */
export const HASHED_ASSET = /\/[^/]*[.-](?:[0-9a-f]{8,}|(?=[0-9A-Za-z_-]{8,}\.)(?:(?=[0-9A-Za-z_-]*[0-9])|(?=[0-9A-Za-z_-]*[A-Z])(?=[0-9A-Za-z_-]*[a-z_]))[0-9A-Za-z_-]{8,})\.(?:js|mjs|css|woff2?|ttf|otf|eot|png|jpe?g|gif|webp|svg|ico)$/;

export function applyImmutableCache(
	req: IncomingMessage,
	status: number,
	outHeaders: Record<string, string | string[]>,
): void {
	if (String(req.method ?? "GET").toUpperCase() !== "GET") return;
	if (status !== 200) return;
	if (outHeaders["cache-control"] !== undefined) return;
	const pathname = pathnameOf(req.url);
	if (isApiPath(pathname)) return;
	if (!HASHED_ASSET.test(pathname)) return;
	outHeaders["cache-control"] = "public, max-age=31536000, immutable";
}

/** 可被网关侧即时压缩的内容类型（文本系；字体/图片二进制已压缩的不碰）。 */
const COMPRESSIBLE_CONTENT = /^(?:text\/|application\/(?:javascript|json|manifest\+json|xml|x-www-form-urlencoded)|image\/svg\+xml)/i;
const EVENT_STREAM_CONTENT = /^text\/event-stream(?:\s*;|$)/i;

/**
 * 解析 accept-encoding 为"被接受（q>0）的编码集合"（REVIEW-01：`br;q=0` 不得选中 br）。
 * 无效 q 值按接受处理（与浏览器缺省一致）。
 */
export function acceptedEncodings(acceptEncoding: unknown): Set<string> {
	const text = Array.isArray(acceptEncoding) ? acceptEncoding.join(",") : String(acceptEncoding ?? "");
	const out = new Set<string>();
	for (const part of text.split(",")) {
		const [name, ...params] = part.split(";");
		const token = name.trim().toLowerCase();
		if (token === "") continue;
		let q = 1;
		for (const param of params) {
			const [key, value] = param.split("=");
			if (key.trim().toLowerCase() === "q" && value !== undefined) {
				const parsed = Number.parseFloat(value.trim());
				if (Number.isFinite(parsed)) q = parsed;
			}
		}
		if (q > 0) out.add(token);
		else out.delete(token);
	}
	return out;
}

/** 从客户端 accept-encoding 选网关压缩编码：br > gzip > deflate；不支持返回 undefined。 */
export function selectGatewayEncoding(acceptEncoding: unknown): "br" | "gzip" | "deflate" | undefined {
	const accepted = acceptedEncodings(acceptEncoding);
	if (accepted.has("br")) return "br";
	// REVIEW-02：x-gzip 是 gzip 别名；裸 "*"（q>0）按最保守的 gzip 处理，
	// 只会少压不会错发（* 语义即"任意编码可接受"，gzip 最通用）。
	if (accepted.has("gzip") || accepted.has("x-gzip")) return "gzip";
	if (accepted.has("deflate")) return "deflate";
	if (accepted.has("*")) return "gzip";
	return undefined;
}

/**
 * 网关侧即时压缩判定（PERF-01）：只压"静态文本类 + 200 + 上游未压 + 非流式"。
 * 明确排除：/api/*（含 SSE text/event-stream/长流 JSON，压了反而加缓冲抖动）、
 * 非 GET、206/304/204、无内容类型或已带 content-encoding 的响应。
 */
export function shouldGatewayCompress(
	req: IncomingMessage,
	status: number,
	outHeaders: Record<string, string | string[]>,
): boolean {
	if (String(req.method ?? "GET").toUpperCase() !== "GET") return false;
	if (status !== 200) return false;
	// REVIEW-02：与 wantsHtmlIdentity 共用 pathname 判定（剥 query、精确 /api 覆盖）。
	if (isApiPath(pathnameOf(req.url))) return false;
	const contentEncoding = String(outHeaders["content-encoding"] ?? "").toLowerCase();
	if (contentEncoding !== "" && contentEncoding !== "identity") return false;
	const contentType = String(outHeaders["content-type"] ?? "");
	if (!COMPRESSIBLE_CONTENT.test(contentType)) return false;
	if (EVENT_STREAM_CONTENT.test(contentType)) return false;
	if (selectGatewayEncoding(req.headers["accept-encoding"]) === undefined) return false;
	return true;
}

/** GW-04：上游空闲超时（毫秒）。只约束"请求阶段/未响应"的空闲，详见 proxyHttp 内注释。 */
const UPSTREAM_IDLE_TIMEOUT_MS = 60_000;
/** 上游超时专用错误码：在 'error' 分支区分 504（超时）与一般 502（不可达）。 */
const UPSTREAM_TIMEOUT_CODE = "ERR_DSHR_UPSTREAM_TIMEOUT";

function authorityOf(upstream: Upstream): string {
	return `${upstream.host}:${String(upstream.port)}`;
}

/**
 * GW-05：上游重定向 Location 若为携带本网关上游 authority（host:port）的绝对地址，
 * 剥离为相对路径（保留 path+query），避免客户端浏览器直跳不可达的回环/内网地址而白屏。
 * 只匹配上游自身 authority，其余 Location（如外部绝对地址）原样放行。
 */
function rewriteUpstreamLocation(location: string, upstream: Upstream): string {
	const prefix = /^(?:[A-Za-z][A-Za-z0-9+.-]*:)?\/\//.exec(location);
	if (prefix === null) return location;
	const rest = location.slice(prefix[0].length);
	const restLower = rest.toLowerCase();
	// IPv6 主机在 URL 里带方括号，裸地址一并尝试。
	const candidates = upstream.host.includes(":")
		? [`[${upstream.host}]:${String(upstream.port)}`, authorityOf(upstream)]
		: [authorityOf(upstream)];
	for (const authority of candidates) {
		const authorityLower = authority.toLowerCase();
		if (restLower === authorityLower) return "/";
		if (restLower.startsWith(authorityLower) && rest[authority.length] === "/") {
			return rest.slice(authority.length);
		}
	}
	return location;
}

/** 生成发往上游的请求头：寻址头改写、逐跳头剥离、设备 Cookie 剥离、会话 Cookie 注入。 */
export function buildUpstreamHeaders(req: IncomingMessage, upstream: Upstream): http.OutgoingHttpHeaders {
	const authority = authorityOf(upstream);
	const headers: http.OutgoingHttpHeaders = {};
	for (const [key, value] of Object.entries(req.headers)) {
		const lower = key.toLowerCase();
		if (HOP_BY_HOP.has(lower) || lower === "host" || lower === "cookie") continue;
		// DSH 0.1.2+ 的 /api Host fence 拒绝 sec-fetch-site: cross-site（api-request-trust.ts）。
		// 手机浏览器发往本网关的请求可能是跨站导航/快捷方式启动，剥离后按
		// "无标记"处理（fence 注释明确无标记可接受，Host fence 仍然生效）。
		if (lower === "sec-fetch-site") continue;
		// PERF-01：accept-encoding 不盲拷，见下方按 wantsHtmlIdentity 决策。
		if (lower === "accept-encoding") continue;
		headers[key] = value as string | string[];
	}
	headers["host"] = authority;
	// DSH 0.1.2+：上游会话 cookie（为该 authority 铸造）。设备 Cookie 已在上方剥离，
	// 这里注入的是网关持有的上游浏览器会话，绝不透传手机端的任何 Cookie。
	if (upstream.sessionCookie !== undefined) headers["cookie"] = upstream.sessionCookie;
	// GW-10：仅当原请求携带 origin 时才改写。旧实现是死三元（两分支相同），
	// 会把 Origin 强注给本来无 origin 的请求。
	if (headers["origin"] !== undefined) headers["origin"] = `http://${authority}`;
	if (typeof headers["referer"] === "string" && headers["referer"].length > 0) {
		try {
			const refererUrl = new URL(headers["referer"]);
			headers["referer"] = `http://${authority}${refererUrl.pathname}${refererUrl.search}`;
		} catch {
			delete headers["referer"];
		}
	}
	headers["x-forwarded-host"] = req.headers.host ?? "";
	headers["x-forwarded-proto"] = "https";
	// PERF-01（替代旧 GW-06 一刀切 identity）：只有可能回 HTML 注入的导航
	// 才强制 identity（注入前无需解压）；静态/接口透传客户端编码。
	// REVIEW-01：客户端未声明 accept-encoding（curl/脚本类）时给上游 identity，
	// 否则上游的压缩字节会被原样透传给不支持解压的客户端。
	if (wantsHtmlIdentity(req)) {
		headers["accept-encoding"] = "identity";
	} else {
		const clientEncoding = req.headers["accept-encoding"];
		const forwarded = Array.isArray(clientEncoding)
			? clientEncoding.join(", ")
			: typeof clientEncoding === "string" && clientEncoding.trim() !== ""
				? clientEncoding
				: "identity";
		headers["accept-encoding"] = forwarded;
	}
	return headers;
}

// ---------- HTTP ----------

export function proxyHttp(
	req: IncomingMessage,
	res: ServerResponse,
	upstream: Upstream,
	transformHtml?: (body: Buffer) => Buffer,
	/** DIAG-30s：慢请求（>2s）与上游 401 打点，定位手机端白屏卡在哪一跳。 */
	log?: (line: string) => void,
): void {
	const useAssetCache = canUseImmutableCache(req);
	const preferredEnc = selectGatewayEncoding(req.headers["accept-encoding"]) ?? "identity";
	const cacheKey = useAssetCache
		? `${upstream.tls === true ? "https" : "http"}://${upstream.host}:${String(upstream.port)}${req.url ?? "/"}|enc=${preferredEnc}`
		: "";
	if (useAssetCache) {
		const hit = immutableCacheGet(cacheKey)
			?? (preferredEnc !== "identity"
				? immutableCacheGet(`${upstream.tls === true ? "https" : "http"}://${upstream.host}:${String(upstream.port)}${req.url ?? "/"}|enc=identity`)
				: undefined);
		if (hit !== undefined && !res.destroyed && !res.writableEnded) {
			res.writeHead(200, hit.headers);
			res.end(hit.body);
			return;
		}
	}
	const headers = buildUpstreamHeaders(req, upstream);
	const transport = upstream.tls === true ? https : http;
	/** 上游响应头是否已到达；GW-04 的空闲超时只在此之前生效。 */
	let upstreamResponded = false;
	// 旧一跳的 302 在后台排空，后续断流不能抢写已交给授权重试的响应。
	let handedOff = false;
	const fail = (message: string, status = 502) => {
		if (handedOff || res.destroyed || res.writableEnded) return;
		if (res.headersSent) {
			// 已提交状态码，不能用 end() 给截断的 chunked 响应补上成功结束标记。
			res.destroy();
			return;
		}
		res.writeHead(status, { "content-type": "text/plain; charset=utf-8" });
		res.end(message);
	};
	/** DIAG-30s：整跳耗时（网关收请求→响应写完），只报慢的不刷屏。 */
	const proxyStartMs = Date.now();
	if (log !== undefined) {
		res.on("finish", () => {
			try {
				const ms = Date.now() - proxyStartMs;
				if (ms > 2000) {
					log(`slow-proxy ${String(req.method ?? "GET")} ${pathnameOf(req.url)} → ${String(res.statusCode)} ${String(ms)}ms`);
				}
			} catch { /* 打点绝不影响代理主流程 */ }
		});
	}
	const upstreamReq = transport.request(
		{
			host: upstream.host,
			port: upstream.port,
			method: req.method,
			path: req.url,
			headers,
			...(upstream.tls === true ? {
				agent: insecureUpstreamAgent,
				// IP 不能当 SNI（RFC 6066）。证书校验本来就是关掉的。
				...(net.isIP(upstream.host) ? {} : { servername: upstream.host }),
			} : {
				agent: plainUpstreamAgent,
			}),
		},
		(upstreamRes) => {
			upstreamResponded = true;
			// GW-04：响应已到达，解除空闲超时——DSH 的 SSE/长流式响应允许长时间
			// 静默，这里不清掉会误杀活跃流（与下方 'timeout' 守卫互为双保险）。
			upstreamReq.setTimeout(0);
			// 头已到达后，提前断开可能只通知 IncomingMessage，而没有 ClientRequest error。
			// 监听生命周期而非正文空闲时间，允许 SSE 长时间静默。
			const interrupted = () => fail("dsh-remote: 上游响应中断");
			upstreamRes.once("aborted", interrupted);
			upstreamRes.once("error", interrupted);
			upstreamRes.once("close", () => {
				if (!upstreamRes.complete) interrupted();
			});
			if (upstreamRes.statusCode === undefined) {
				fail("dsh-remote: 上游无响应状态");
				return;
			}
			const status = upstreamRes.statusCode;
			// DSH 0.1.2+：会话 cookie 失效（DSH 重启换令牌/authority 漂移）时触发
			// 重铸；本请求按 401 透传，客户端重试一次即可恢复。
			// DIAG-30s：401 直接决定手机白屏（主帧拿 401 文本、无自动重试），打点。
			if (status === 401) {
				try {
					log?.(`upstream-401 ${String(req.method ?? "GET")} ${pathnameOf(req.url)}（有会话cookie=${String(upstream.sessionCookie !== undefined)}）`);
				} catch { /* 打点绝不影响代理主流程 */ }
			}
			const locationHeader = upstreamRes.headers.location;
			const peerLogin = status === 302
				&& !upstream.authRetried
				&& typeof locationHeader === "string"
				&& locationHeader.includes("/__dsh_remote__/login");
			if ((status === 401 || peerLogin) && upstream.sessionCookie !== undefined) {
				try {
					const renewed = upstream.onUnauthorized?.();
					if (renewed instanceof Promise && peerLogin && (req.method === "GET" || req.method === "HEAD")) {
						handedOff = true;
						upstreamRes.resume();
						void renewed.then((cookie) => {
							if (res.headersSent || res.destroyed) return;
							if (typeof cookie !== "string") {
								res.writeHead(502, { "content-type": "text/plain; charset=utf-8" });
								res.end("dsh-remote: 对端网关登录失败");
								return;
							}
							proxyHttp(req, res, {
								...upstream,
								sessionCookie: cookie,
								authRetried: true,
								onUnauthorized: undefined,
							}, transformHtml, log);
						}).catch(() => {
							if (!res.destroyed && !res.headersSent) {
								res.writeHead(502, { "content-type": "text/plain; charset=utf-8" });
								res.end("dsh-remote: 对端网关登录失败");
							}
						});
						return;
					}
					if (renewed instanceof Promise) renewed.catch(() => {});
				} catch { /* 回调异常不影响代理主流程 */ }
			}
			const outHeaders: Record<string, string | string[]> = {};
			for (const [key, value] of Object.entries(upstreamRes.headers)) {
				if (value === undefined) continue;
				// GW-17：逐跳响应头不得转发（RFC 7230 §6.1）。Node 的 http 客户端
				// 已把 transfer-encoding 解码为流、由本端 http 服务器按需重新分帧，
				// 故这些头只描述「客户端↔上游」那一跳。原样转发上游的
				// `connection: keep-alive` 会让客户端的 `connection: close` 语义
				// 失效——表现为响应读完后连接空挂到 keepAliveTimeout 才断开。
				if (HOP_BY_HOP.has(key)) continue;
				// 会话隔离：上游（0.1.2+ 可能下发/刷新它自己的浏览器会话 cookie）
				// 的 Set-Cookie 绝不下发给手机端；网关持有的会话只存在于本进程。
				if (key === "set-cookie") continue;
				// GW-05：剥离 Location 里的上游 authority 为相对路径。注入与非注入
				// 两条转发路径共用 outHeaders，在此统一改写。
				if (key === "location" && typeof value === "string") {
					outHeaders[key] = rewriteUpstreamLocation(value, upstream);
					continue;
				}
				outHeaders[key] = value;
			}

			const contentType = String(outHeaders["content-type"] ?? "");
			// REVIEW-02：未知编码（zstd 等）不进注入缓冲——删头不解码会乱码白屏，
			// 直接原样直通；HEAD 无 body，直接直通（旧实现会为空 body 算出注入长度）；
			// /api 与 wantsHtmlIdentity 保持一致：接口面永不注入（注释与行为统一）。
			const upstreamEncoding = String(outHeaders["content-encoding"] ?? "").toLowerCase();
			const decodable = upstreamEncoding === "" || upstreamEncoding === "identity"
				|| upstreamEncoding === "gzip" || upstreamEncoding === "deflate"
				|| upstreamEncoding === "br";
			const canInject =
				transformHtml !== undefined
				&& status === 200
				&& String(req.method ?? "GET").toUpperCase() !== "HEAD"
				&& contentType.includes("text/html")
				&& decodable
				&& !isApiPath(pathnameOf(req.url));

			if (!canInject) {
				// DIAG-30s：哈希静态补 immutable（杀后台后冷启动读盘，不再全量拉）。
				applyImmutableCache(req, status, outHeaders);
				const upstreamCc = String(outHeaders["cache-control"] ?? "").toLowerCase();
				const cacheableResponse = useAssetCache
					&& status === 200
					&& !EVENT_STREAM_CONTENT.test(contentType)
					&& !upstreamCc.includes("no-store")
					&& !upstreamCc.includes("private")
					&& upstreamRes.headers["set-cookie"] === undefined;
				// PERF-01：上游（回环 DSH）多半不压缩，手机隧道却很吃带宽。
				// 可压缩静态由网关即时压一次再下发；已压/SSE/接口原样直通。
				// REVIEW-01：变换字节必须剥 etag（上游 304/条件请求不得复用旧实体）。
				if (shouldGatewayCompress(req, status, outHeaders)) {
					const encoding = selectGatewayEncoding(req.headers["accept-encoding"]);
					if (encoding !== undefined) {
						delete outHeaders["content-length"];
						delete outHeaders["etag"];
						outHeaders["content-encoding"] = encoding;
						const vary = String(outHeaders["vary"] ?? "");
						outHeaders["vary"] = vary === ""
							? "Accept-Encoding"
							: (/accept-encoding/i.test(vary) ? vary : `${vary}, Accept-Encoding`);
						const cachedHeaders = cacheableResponse ? { ...outHeaders } : undefined;
						res.writeHead(status, outHeaders);
						// REVIEW-01：Brotli 质量 4（默认 11 首字节慢、手机隧道下不划算）；
						// 用 pipeline：任一段失败即销毁整链，绝不 end() 出截断包。
						const compressor = encoding === "br"
							? zlib.createBrotliCompress({
								params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 4 },
							})
							: encoding === "gzip"
								? zlib.createGzip()
								: zlib.createDeflate();
						if (cacheableResponse && cachedHeaders !== undefined) {
							const sink: Buffer[] = [];
							let sinkBytes = 0;
							let overflow = false;
							compressor.on("data", (chunk: Buffer) => {
								if (overflow) return;
								sinkBytes += chunk.length;
								if (sinkBytes > IMMUTABLE_CACHE_MAX_ENTRY_BYTES) {
									overflow = true;
									sink.length = 0;
									return;
								}
								sink.push(chunk);
							});
							pipeline(upstreamRes, compressor, res, (err) => {
								if (!err && !overflow && upstreamRes.complete && sinkBytes > 0) {
									const body = Buffer.concat(sink, sinkBytes);
									cachedHeaders["content-length"] = String(body.length);
									immutableCacheSet(
										`${upstream.tls === true ? "https" : "http"}://${upstream.host}:${String(upstream.port)}${req.url ?? "/"}|enc=${encoding}`,
										cachedHeaders,
										body,
									);
								}
							});
							return;
						}
						pipeline(upstreamRes, compressor, res, () => {});
						return;
					}
				}
				const rawEnc = String(outHeaders["content-encoding"] ?? "identity").toLowerCase() || "identity";
				if (cacheableResponse && (rawEnc === "identity" || rawEnc === "br" || rawEnc === "gzip" || rawEnc === "deflate")) {
					const cachedHeaders = { ...outHeaders };
					const sink: Buffer[] = [];
					let sinkBytes = 0;
					let overflow = false;
					upstreamRes.on("data", (chunk: Buffer) => {
						if (overflow) return;
						sinkBytes += chunk.length;
						if (sinkBytes > IMMUTABLE_CACHE_MAX_ENTRY_BYTES) {
							overflow = true;
							sink.length = 0;
							return;
						}
						sink.push(chunk);
					});
					res.writeHead(status, outHeaders);
					pipeline(upstreamRes, res, (err) => {
						if (!err && !overflow && upstreamRes.complete && sinkBytes > 0) {
							const body = Buffer.concat(sink, sinkBytes);
							cachedHeaders["content-length"] = String(body.length);
							immutableCacheSet(
								`${upstream.tls === true ? "https" : "http"}://${upstream.host}:${String(upstream.port)}${req.url ?? "/"}|enc=${rawEnc}`,
								cachedHeaders,
								body,
							);
						}
					});
					return;
				}
				res.writeHead(status, outHeaders);
				// SSE 可能长时间没有第一条事件，客户端需要先收到建流响应头。
				if (EVENT_STREAM_CONTENT.test(contentType)) res.flushHeaders();
				pipeline(upstreamRes, res, () => {});
				return;
			}

			// GW-16：content-length 已声明且超过注入上限时直接流式直通，
			// 不再像旧路径那样先累积全部分块、超限才发现（白白占用内存、GC 抖动）。
			// 注意：此分支不注入，故上游 CSP 原样保留（由下方真正注入的分支剥离）。
			const declaredLengthRaw = outHeaders["content-length"];
			const declaredLength = typeof declaredLengthRaw === "string" ? Number(declaredLengthRaw) : Number.NaN;
			if (Number.isFinite(declaredLength) && declaredLength > INJECT_MAX_BYTES) {
				res.writeHead(status, outHeaders);
				pipeline(upstreamRes, res, () => {});
				return;
			}

			// 只在真正注入时修改内容相关头部，缓冲超限、解压失败都保留原编码与 CSP。
			const chunks: Buffer[] = [];
			let total = 0;
			let overflow = false;
			const onChunk = (chunk: Buffer) => {
				total += chunk.length;
				chunks.push(chunk);
				if (total <= INJECT_MAX_BYTES) return;
				overflow = true;
				upstreamRes.pause();
				upstreamRes.off("data", onChunk);
				delete outHeaders["content-length"];
				res.writeHead(status, outHeaders);
				// P1-3：先转发已缓冲前缀（含触发超限的当前块），再读余下的流。
				// 让 pipeline 对两部分统一执行背压和错误清理，慢端不会积压整批 write。
				pipeline(upstreamRes, async function* prepend(source) {
					yield* chunks;
					chunks.length = 0;
					yield* source;
				}, res, () => {});
			};
			upstreamRes.on("data", onChunk);
			upstreamRes.once("end", () => {
				if (overflow || res.writableEnded || res.destroyed) return;
				if (!upstreamRes.complete) return interrupted();
				try {
					let html = Buffer.concat(chunks);
					if (upstreamEncoding === "gzip" || upstreamEncoding === "deflate" || upstreamEncoding === "br") {
						try {
							// REVIEW-01：maxOutputLength 防压缩炸弹；deflate 失败回退 raw。
							const cap = { maxOutputLength: INJECT_MAX_BYTES } as const;
							html = upstreamEncoding === "gzip"
								? zlib.gunzipSync(html, cap)
								: upstreamEncoding === "deflate"
									? (() => {
										try {
											return zlib.inflateSync(html, cap);
										} catch {
											return zlib.inflateRawSync(html, cap);
										}
									})()
									: zlib.brotliDecompressSync(html, cap);
						} catch {
							// 解压失败时原样透传压缩字节。
							outHeaders["content-length"] = String(html.length);
							res.writeHead(status, outHeaders);
							res.end(html);
							return;
						}
						if (html.length > INJECT_MAX_BYTES) {
							// 解后超限：同样回退直通，避免网关内存爆炸。
							const raw = Buffer.concat(chunks);
							outHeaders["content-length"] = String(raw.length);
							res.writeHead(status, outHeaders);
							res.end(raw);
							return;
						}
					}
					const injected = transformHtml(html);
					// GW-12：上游 CSP 可能拦截注入脚本，变换字节后也不能复用上游 ETag。
					delete outHeaders["content-security-policy"];
					delete outHeaders["content-security-policy-report-only"];
					delete outHeaders["content-encoding"];
					delete outHeaders["etag"];
					// T113：注入完成后再压一次（**顺序只可能是"先改字节再压"**，反了会注入失败）。
					// 为什么以前没压：`/` 必须让上游以 identity 回原文才能注入（wantsHtmlIdentity），
					// 于是它成了唯一不压缩的文本响应 —— 实测裸传 35,443 B（T111 §3.2）。
					// 现在 body 已在手里、注入已做完，按客户端 accept-encoding 压一次即可。
					// 判据：客户端声明了编码 ∧ 原文 ≥ GATEWAY_HTML_MIN_COMPRESS_BYTES ∧
					// 压完确实更小（小页面压了反而变大的不压，与 nginx gzip_min_length 同思路）。
					const injectedEncoding = selectGatewayEncoding(req.headers["accept-encoding"]);
					if (injectedEncoding !== undefined && injected.length >= GATEWAY_HTML_MIN_COMPRESS_BYTES) {
						let compressed: Buffer | undefined;
						try {
							const cap = { maxOutputLength: INJECT_MAX_BYTES } as const;
							compressed = injectedEncoding === "br"
								? zlib.brotliCompressSync(injected, {
									params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 4 },
									...cap,
								})
								: injectedEncoding === "gzip"
									? zlib.gzipSync(injected, cap)
									: zlib.deflateSync(injected, cap);
						} catch {
							compressed = undefined;
						}
						if (compressed !== undefined && compressed.length < injected.length) {
							outHeaders["content-encoding"] = injectedEncoding;
							outHeaders["content-length"] = String(compressed.length);
							const vary = String(outHeaders["vary"] ?? "");
							outHeaders["vary"] = vary === ""
								? "Accept-Encoding"
								: (/accept-encoding/i.test(vary) ? vary : `${vary}, Accept-Encoding`);
							res.writeHead(status, outHeaders);
							res.end(compressed);
							return;
						}
					}
					outHeaders["content-length"] = String(injected.length);
					res.writeHead(status, outHeaders);
					res.end(injected);
				} catch {
					fail("dsh-remote: 上游响应处理失败");
				}
			});
		},
	);

	upstreamReq.on("socket", (s) => {
		if (typeof s.setNoDelay === "function") s.setNoDelay(true);
	});
	// GW-04：上游请求空闲超时。Node 的 request.setTimeout 是 socket-idle 语义：
	// 套接字上任何读写活动（包括缓慢上传的请求体）都会重置计时，只有上游真正
	// 挂死（60s 内连响应头都没有）才触发 'timeout'；响应头一旦到达立即解除
	// （见响应回调里的 setTimeout(0)），不误杀 SSE/大响应等活跃长流。
	upstreamReq.setTimeout(UPSTREAM_IDLE_TIMEOUT_MS);
	upstreamReq.on("timeout", () => {
		if (upstreamResponded) return; // 双保险：绝不误杀已响应的流
		const timeoutError = new Error(`dsh-remote: 上游 ${String(UPSTREAM_IDLE_TIMEOUT_MS / 1000)}s 无响应`);
		(timeoutError as NodeJS.ErrnoException).code = UPSTREAM_TIMEOUT_CODE;
		upstreamReq.destroy(timeoutError);
	});

	upstreamReq.on("error", (error) => {
		if ((error as NodeJS.ErrnoException).code === UPSTREAM_TIMEOUT_CODE) {
			fail(`dsh-remote: 上游响应超时（${String(UPSTREAM_IDLE_TIMEOUT_MS / 1000)}s 无响应）`, 504);
		} else {
			fail(`dsh-remote: 上游不可达（${error.message}）`);
		}
	});
	req.on("error", () => upstreamReq.destroy());
	res.on("close", () => upstreamReq.destroy());
	req.pipe(upstreamReq);
}

// ---------- WebSocket / Upgrade 直通 ----------

/** proxyUpgrade 的可选参数。 */
export interface ProxyUpgradeOptions {
	/**
	 * T31-2：WS PING 保活间隔（毫秒），**双向**：往浏览器侧发服务端 PING、
	 * 往上游侧发客户端 PING（掩码）。≤0 或缺省视为调用方关闭（两边一起关）。
	 * 由 ws.ts 从 `config.ws.pingIntervalMs` 归一化后传入。
	 */
	wsPingIntervalMs?: number;
}

/** 上游 101 响应头超过这个长度就不可能是 WebSocket 握手（RFC 建议上限）——直接放弃保活。 */
const MAX_WS_HANDSHAKE_HEAD_BYTES = 16 * 1024;

/** 保活发生器的可观测计数；测试与排查用挂在这个 socket 上，不影响任何对外行为。 */
export interface WsKeepaliveStats {
	/** 真正写出的 PING 帧数（浏览器方向） */
	sent: number;
	/** 因"上游正在一帧中间"而跳过的拍数（浏览器方向） */
	skipped: number;
	/** 跟踪器判定字节流非法 / 握手非 101 而永久放弃的次数（正常应为 0） */
	aborted: number;
	/** 上游已完整确认的帧数 */
	upstreamFrames: number;
	/** 真正写出的 PING 帧数（上游方向，掩码） */
	sentUpstream: number;
	/** 因"浏览器正在一帧中间"而跳过的拍数（上游方向） */
	skippedUpstream: number;
	/** 上游方向跟踪器判非法后永久停发的标记（true = 上行保活已停，浏览器方向不受影响） */
	upstreamHalted: boolean;
}

/** 取 socket 上的保活计数；未挂保活返回 undefined。 */
export const WS_KEEPALIVE_STATS = Symbol.for("dsh-remote.wsKeepaliveStats");

export function wsKeepaliveStatsOf(socket: unknown): WsKeepaliveStats | undefined {
	if (typeof socket !== "object" || socket === null) return undefined;
	return (socket as Record<symbol, WsKeepaliveStats | undefined>)[WS_KEEPALIVE_STATS];
}

/**
 * T31-2：给已握手的 WebSocket 连接挂一个"只在帧边界插 PING"的保活发生器。
 *
 * T121：保活是**双向**的（同一节拍）——
 * 往浏览器侧发服务端 PING（不掩码），往上游侧发客户端 PING（掩码，RFC6455 §5.1
 * 要求客户端帧必须掩码）。原因是中继段（frp/运营商 NAT）掐的是**静默腿**：
 * 此前只有浏览器腿有流量，网关→上游腿在 mux 空闲期几分钟零字节，掐的就是它
 * （平板无 hook 自愈，每次微闪都可见；手机档 hook 几百毫秒就近自愈，用户无感）。
 *
 * 关键设计（为什么这不会破坏 mux 数据流）：
 * - 绝不改写任何透传字节；mux 载荷一个字节都不碰；只**追加**空载荷控制帧；
 * - 写入时机各自由一只 `WsFrameBoundaryTracker` 把关：浏览器方向看"上游→浏览器"
 *   字节流的边界，上游方向看"浏览器→上游"字节流的边界，永远不会把 PING 插进
 *   某个 mux 帧的中间造成帧损坏；
 * - 握手不是 `HTTP/1.1 101`，或任一方向字节流无法按 RFC6455 解释（如上游不是 WS），
 *   就永久退回纯字节管道（`stop()` 后不再写任何东西；上游方向非法只停上行，
 *   浏览器方向不受影响）；
 * - 定时器 `unref` + 两侧 close 时清理：不会给进程留挂钟句柄。
 *
 * 对应用层完全不可见：PING/PONG 是控制帧，浏览器的 WebSocket API 在
 * `message` 事件里永远不会看到它们，浏览器自动回 PONG；上游（DSH）同样自动回 PONG。
 */
function attachWsKeepalive(
	browser: net.Socket,
	upstreamSocket: net.Socket,
	intervalMs: number,
): void {
	if (intervalMs <= 0) return;
	const tracker = new WsFrameBoundaryTracker();
	// T121：浏览器→上游方向的边界跟踪器（网关自己是"客户端"，写上游必须看这条）。
	const upTracker = new WsFrameBoundaryTracker();
	let pendingHead: Buffer | undefined;
	let headBytes = 0;
	let handshaked = false;
	let timer: NodeJS.Timeout | undefined;
	const stats: WsKeepaliveStats = {
		sent: 0, skipped: 0, aborted: 0, upstreamFrames: 0,
		sentUpstream: 0, skippedUpstream: 0, upstreamHalted: false,
	};
	Object.defineProperty(browser, WS_KEEPALIVE_STATS, { value: stats, enumerable: false, configurable: true });

	const stop = () => {
		if (timer !== undefined) clearInterval(timer);
		timer = undefined;
		pendingHead = undefined;
		// 只卸载自己的观察器，双向 pipe 与隧道的异常清理仍须保留。
		browser.off("data", onBrowserData);
		upstreamSocket.off("data", onUpstreamData);
		for (const socket of [browser, upstreamSocket]) {
			socket.off("close", stop);
			socket.off("error", stop);
		}
	};

	function abortKeepalive(): void {
		stats.aborted += 1;
		stop();
	}

	function haltUpstream(): void {
		stats.upstreamHalted = true;
		browser.off("data", onBrowserData);
	}

	function onBrowserData(chunk: Buffer): void {
		if (!handshaked) return;
		upTracker.push(chunk);
		if (upTracker.invalid) haltUpstream();
	}

	function onUpstreamData(chunk: Buffer): void {
		if (!handshaked) {
			// 16 KiB 限制只约束 HTTP 头（含结束符）。首帧可与 101 合包，甚至比上限大。
			// 常见的完整头直接在 chunk 上查找；只有分片才分配暂存区，每次回看至多 3 字节。
			const part = chunk.subarray(0, MAX_WS_HANDSHAKE_HEAD_BYTES - headBytes);
			if (pendingHead !== undefined) part.copy(pendingHead, headBytes);
			const prefix = pendingHead?.subarray(0, headBytes + part.length) ?? part;
			const start = Math.max(0, headBytes - 3);
			const marker = findHttpHeadEnd(prefix.subarray(start));
			if (marker < 0) {
				if (prefix.length === MAX_WS_HANDSHAKE_HEAD_BYTES) return abortKeepalive();
				if (pendingHead === undefined) {
					pendingHead = Buffer.allocUnsafe(MAX_WS_HANDSHAKE_HEAD_BYTES);
					part.copy(pendingHead);
				}
				headBytes = prefix.length;
				return;
			}
			const headEnd = start + marker;
			if (!/^HTTP\/1\.1 101(?:[ \t\r]|$)/i.test(prefix.toString("latin1", 0, headEnd))) {
				return abortKeepalive();
			}
			chunk = chunk.subarray(headEnd + 4 - headBytes);
			pendingHead = undefined;
			handshaked = true;
			timer = setInterval(ping, intervalMs);
			timer.unref();
		}
		tracker.push(chunk);
		stats.upstreamFrames = tracker.frames;
		if (tracker.invalid) abortKeepalive();
	}

	function ping(): void {
		if (browser.destroyed || upstreamSocket.destroyed) return stop();
		// 两个方向各自只在完整帧之间插入控制帧，写端积压时跳过本拍。
		if (!tracker.atBoundary || browser.writableNeedDrain) {
			stats.skipped += 1;
		} else {
			try {
				browser.write(encodePingFrame());
				stats.sent += 1;
			} catch {
				return abortKeepalive();
			}
		}
		if (stats.upstreamHalted) return;
		if (!upTracker.atBoundary || upstreamSocket.writableNeedDrain) {
			stats.skippedUpstream += 1;
		} else {
			try {
				upstreamSocket.write(encodeClientFrame(OPCODE_PING, Buffer.alloc(0)));
				stats.sentUpstream += 1;
			} catch {
				haltUpstream();
			}
		}
	}

	for (const socket of [browser, upstreamSocket]) {
		socket.on("close", stop);
		socket.on("error", stop);
	}
	browser.on("data", onBrowserData);
	upstreamSocket.on("data", onUpstreamData);
}

/** 请求是否真的是 WebSocket 升级（非 WS 的 upgrade 一律不碰）。 */
function isWebSocketUpgrade(req: IncomingMessage): boolean {
	if (typeof req.headers["sec-websocket-key"] !== "string") return false;
	return String(req.headers["upgrade"] ?? "").toLowerCase() === "websocket";
}

/**
 * 把升级请求按原始字节转发到上游：重写 host/origin 后写回请求行+头部，
 * 之后双向管道透传（不解析、不改写 WebSocket 帧）。
 *
 * T31-2 起：WebSocket 升级且 `options.wsPingIntervalMs > 0` 时，会额外在
 * **帧边界**向浏览器侧发空载荷 PING 控制帧（见 attachWsKeepalive）；
 * T121 起同时向**上游侧**发掩码 PING（同一节拍，各自看各自方向的帧边界）；
 * 非 WebSocket 的 upgrade 路径与全部载荷字节的行为与此前完全一致。
 */
export function proxyUpgrade(
	req: IncomingMessage,
	socket: net.Socket,
	head: Buffer,
	upstream: Upstream,
	options: ProxyUpgradeOptions = {},
): void {
	const lines = [`${req.method} ${req.url} HTTP/1.1`];
	for (const [key, value] of Object.entries(req.headers)) {
		const lower = key.toLowerCase();
		// 注意：connection/upgrade 是升级跳的必需头，不能剥；只改写寻址头并剥离 Cookie
		if (lower === "host" || lower === "cookie") continue;
		// 与 HTTP 路径同理：剥离 sec-fetch-site，避免上游 /api 升级路径的 fence 误拒
		if (lower === "sec-fetch-site") continue;
		if (lower === "origin" && typeof value === "string") {
			lines.push(`origin: http://${authorityOf(upstream)}`);
			continue;
		}
		lines.push(`${key}: ${Array.isArray(value) ? value.join(", ") : value}`);
	}
	lines.push(`host: ${authorityOf(upstream)}`);
	// DSH 0.1.2+：WS 升级路径同样要求浏览器会话（401/403 与 HTTP 一致）
	if (upstream.sessionCookie !== undefined) lines.push(`cookie: ${upstream.sessionCookie}`);
	lines.push("\r\n");

	if (typeof socket.setNoDelay === "function") socket.setNoDelay(true);
	const connectOptions = { host: upstream.host, port: upstream.port };
	const upstreamSocket = upstream.tls === true
		? tls.connect({
			...connectOptions,
			rejectUnauthorized: false,
			...(net.isIP(upstream.host) ? {} : { servername: upstream.host }),
		}, () => {
			if (typeof upstreamSocket.setNoDelay === "function") upstreamSocket.setNoDelay(true);
			upstreamSocket.write(lines.join("\r\n"));
			if (head.length > 0) upstreamSocket.write(head);
			socket.pipe(upstreamSocket);
			upstreamSocket.pipe(socket);
		})
		: net.connect(connectOptions, () => {
			if (typeof upstreamSocket.setNoDelay === "function") upstreamSocket.setNoDelay(true);
			upstreamSocket.write(lines.join("\r\n"));
			if (head.length > 0) upstreamSocket.write(head);
			socket.pipe(upstreamSocket);
			upstreamSocket.pipe(socket);
		});

	const teardown = () => {
		socket.destroy();
		upstreamSocket.destroy();
	};
	upstreamSocket.on("error", teardown);
	socket.on("error", teardown);
	upstreamSocket.on("close", () => socket.destroy());
	socket.on("close", () => upstreamSocket.destroy());

	// 保活必须在 pipe 之前挂上 data 监听：跟踪器要先于透传看到同一批字节，
	// `atBoundary` 的判断才与"哪些字节已经写给浏览器"严格同序。
	if (isWebSocketUpgrade(req)) {
		attachWsKeepalive(socket, upstreamSocket, options.wsPingIntervalMs ?? 0);
	}
}
