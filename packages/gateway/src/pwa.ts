/**
 * 主屏/独立窗口支持：只补官方宿主没有的项 —— iOS 三件套 + 主题色 +
 * Service Worker 注册，外加 iOS 必需的 apple-touch-icon（PNG，运行时
 * 零依赖生成：node:zlib 手写 PNG 编码器）。
 *
 * **不注入 manifest**：官方 index 自带
 * `<link rel="manifest" href="/manifest.webmanifest">`（复核过 0.1.0-rc.8 →
 * 0.1.5-rc.1 每个版本都有），官方 manifest 提供 name/display/icons 全套；
 * 网关再注一份只会盖掉官方品牌与 `display: fullscreen` 设定。
 * 同理不再提供自有的 icon.svg / icon-512.png。
 *
 * SW 注册脚本的路径同时充当「本注入块是否已存在」的幂等标记。
 */

import { deflateSync } from "node:zlib";
import { mobileHeadTags } from "./mobile.ts";

/** Service Worker 路径：既是被注册的资源，也是注入幂等标记。 */
const SW_PATH = "/__dsh_remote__/sw.js";
/**
 * 公网入口把官方 connection 客户端认成「本机宿主」的幂等标记。
 * 官方用地址栏 hostname 计算 `connection.isLoopback`，非 127/8 时设置镜像
 * 停在 memory、模型页报 settings are unavailable in this browser。
 * 桌面壳靠 `__DSH_TRANSPORT__.ownsHost === true` 走同一条放行；网关侧在
 * 插件加载前补上这个标记。设备 Cookie 与 Host 改写仍是真正的门禁。
 */
const OWNS_HOST_MARK = "__DSHR_OWNS_HOST__";
/**
 * 远程目录选择器引导标记：在官方插件运行前挂载 `window.__DSH_DIRECTORY_PICKER__`，
 * 仅在未由桌面原生壳注入时生效，按需懒加载 `/__dsh_remote__/dir-picker.js`。
 */
const DIR_PICKER_MARK = "__DSHR_DIR_PICKER__";
/** apple-touch-icon（iOS 只认 PNG，不读 manifest 图标）。 */
export const APPLE_TOUCH_ICON_PATH = "/__dsh_remote__/icon-192.png";
/** 大图标：安装型 PWA 的 manifest 里给 512 一档（Chrome 的安装 UI 用）。 */
export const APP_ICON_LARGE_PATH = "/__dsh_remote__/icon-512.png";

/**
 * **未带设备凭据**时由网关自己回的壳 manifest（PWA 修复）。
 *
 * 为什么需要：浏览器取 `<link rel="manifest">` 的那条请求按规范**不带凭据**
 *（实测 initiator=parser、请求头里没有 Cookie），必然落到设备门禁的未认证分支
 * ⇒ 每次冷加载控制台两行红字，且「添加到主屏幕」永远拿不到 manifest。
 *
 * 这份壳 manifest **不含任何会话 / 设备 / 令牌字段**（只有应用名、起始地址与网关
 * 自产的图标），所以免凭据下发不扩大数据暴露面。带凭据的请求仍照原样反代官方那份，
 * 保留官方的 file handler 等能力。
 */
export function renderShellManifest(): string {
	return JSON.stringify({
		name: "DSH Remote",
		short_name: "DSH Remote",
		start_url: "/",
		scope: "/",
		display: "standalone",
		background_color: "#ffffff",
		theme_color: "#1b66ff",
		icons: [
			{ src: APPLE_TOUCH_ICON_PATH, sizes: "192x192", type: "image/png", purpose: "any" },
			{ src: APP_ICON_LARGE_PATH, sizes: "512x512", type: "image/png", purpose: "any" },
		],
	});
}

/** Android 配对页使用的轻量 DSH 鲸鱼标记；不携带配置、会话或认证信息。 */
export const BRAND_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" fill="none">
  <path fill="#111318" d="M56.1 15.5c-2.4 1.9-5 2.8-7.8 2.7-3.1-5.1-8.6-8.4-14.9-8.4-7.4 0-13.7 4.5-16.4 10.9-5.3.7-9.4 4.2-10.9 9.2-2.1 7 1.9 14.5 9 16.6 2.5.7 5.1.7 7.4.1 3.2 4.7 8.6 7.7 14.6 7.7 9.8 0 17.8-8 17.8-17.8 0-2.2-.4-4.3-1.1-6.2 2.2-3.5 3.1-8.1 2.3-14.8ZM19.3 35.8a2.8 2.8 0 1 1 0-5.6 2.8 2.8 0 0 1 0 5.6Zm23.7 8.8c-4.1 2.9-9.6 3.2-14 .8 4.4-.8 8.2-3.1 10.9-6.4 1.1 2.1 2.2 3.9 3.1 5.6Zm-4.9-17.2c-2.6 0-4.8-2.1-4.8-4.8s2.2-4.8 4.8-4.8 4.8 2.1 4.8 4.8-2.2 4.8-4.8 4.8Z"/>
</svg>`;

/**
 * iPad / iPhone「添加到主屏幕」后独立打开：状态栏仍叠在页面上。
 * iPadOS 把 `black` 也画成全屏叠层，不会把 WebView 往下推，所以必须
 * `black-translucent` + `viewport-fit=cover` + 安全区让位——顶栏字让开，
 * 磨砂只糊到列自己的纯色底上。Safari 标签页不是 standalone，这段不生效。
 *
 * 公网映射走 PC 网关，desktop 角色不注入 mobile.js，让位必须写在主屏标记里。
 */
const STANDALONE_INSET_CSS = [
	"html.dshr-ios-standalone div:has(> [data-slot=\"sidebar\"]),",
	"html.dshr-ios-standalone div:has(> [data-slot=\"main\"]),",
	"html.dshr-ios-standalone div:has(> [data-slot=\"rightbar\"]),",
	"html.dshr-ios-standalone div:has(> [data-sidebar-right-panel=\"push\"]){",
	"box-sizing:border-box!important;",
	"padding-top:env(safe-area-inset-top,0px)!important;",
	"padding-bottom:env(safe-area-inset-bottom,0px)!important;",
	"padding-left:env(safe-area-inset-left,0px)!important;",
	"padding-right:env(safe-area-inset-right,0px)!important;",
	"}",
	"html.dshr-ios-standalone div:has(> [data-slot=\"sidebar\"]){",
	"background:var(--dsw-specific-sidebar-fill,var(--dsw-alias-bg-base,#f5f5f6))!important;",
	"}",
	"html.dshr-ios-standalone div:has(> [data-slot=\"main\"]),",
	"html.dshr-ios-standalone div:has(> [data-slot=\"rightbar\"]),",
	"html.dshr-ios-standalone div:has(> [data-sidebar-right-panel=\"push\"]){",
	"background:var(--dsw-alias-bg-base,var(--dsw-specific-background,#ffffff))!important;",
	"}",
	"html.dshr-ios-standalone [data-sidebar-right-panel=\"push\"]{",
	"top:env(safe-area-inset-top,0px)!important;",
	"bottom:env(safe-area-inset-bottom,0px)!important;",
	"right:env(safe-area-inset-right,0px)!important;",
	"}",
	"html.dshr-ios-standalone [data-sidebar-right-panel=\"fullscreen\"][data-sidebar-right-open]{",
	"box-sizing:border-box!important;",
	"padding-top:env(safe-area-inset-top,0px)!important;",
	"padding-bottom:env(safe-area-inset-bottom,0px)!important;",
	"}",
	"html.dshr-ios-standalone [data-sidebar-right-panel=\"fullscreen\"]:not([data-sidebar-right-open]){",
	"background:transparent!important;",
	"padding-top:0!important;",
	"padding-bottom:0!important;",
	"}",
].join("");

// DSH 0.3 默认按固定会话面板预留 348px，空面板也会挤偏正文和输入框。
// 平板只允许面板使用居中后的自然留白。空间不足时由宿主的尺寸探针切回浮层。
// 放在网关 HTML 中，让已安装的 Android 壳也能在下次打开页面时收到修复。
const ANDROID_SESSION_CSS = [
	'html.dshr-kimi [data-plugin*="dsh-experimental-inspector"] button[aria-haspopup="menu"][class*="_launcher"],',
	'html.dshr-kimi button[aria-haspopup="menu"][aria-label*="NodeJS"][aria-label*="CPU"]{display:none!important}',
	'html[data-dshr-kimi-mode="tablet"] [data-conversation-content]{--dsh-chat-end-reserve:0px!important}',
	'html[data-dshr-kimi-mode="tablet"] [data-session-panel-probe]{--dsh-session-panel-reserve-room:0px!important}',
	'html.dshr-kimi [data-sidebar-scrollport] [data-slot="sidebar.workspaces"]>div{max-height:none!important;height:auto!important}',
	'html.dshr-kimi [data-sidebar-scrollport] [data-slot="sidebar.workspaces"]>div:has(>[data-sidebar-workspace-header] input[tabindex="0"]){min-height:100cqh!important}',
	'html.dshr-kimi [data-sidebar-scrollport] [data-sidebar-workspace-header]{position:sticky!important;top:0!important;z-index:3!important;border-radius:0!important;background:var(--dsw-specific-sidebar-fill,var(--dshr-shell-canvas,#f6f6f7))!important;box-shadow:0 -2px 0 var(--dsw-specific-sidebar-fill,var(--dshr-shell-canvas,#f6f6f7))!important}',
	'html.dshr-kimi[data-dshr-dark="1"] [data-sidebar-scrollport] [data-sidebar-workspace-header],html.dshr-kimi body[data-ds-dark-theme] [data-sidebar-scrollport] [data-sidebar-workspace-header]{background:var(--dsw-specific-sidebar-fill,var(--dshr-shell-canvas,#18181a))!important;box-shadow:0 -2px 0 var(--dsw-specific-sidebar-fill,var(--dshr-shell-canvas,#18181a))!important}',
	'html.dshr-kimi [data-sidebar-scrollport] [data-sidebar-list-area]{overflow-y:visible!important;max-height:none!important;height:auto!important;scrollbar-gutter:auto!important;padding-right:calc(var(--dsh-sidebar-inline-padding,8px) - 2px)!important;padding-bottom:24px!important}',
	'html.dshr-kimi [data-slot="sidebar.settings"]>div:not(:last-child):not([hidden]){height:auto!important}',
	'html.dshr-kimi [data-slot="sidebar.settings"]>div:not(:last-child):not([hidden])>div{position:static!important}',
].join("");

/** 生成注入到上游 HTML <head> 的标记块（官方 manifest 之外的补充项）。 */
export function homeScreenHeadTags(): string {
	return [
		`<meta name="theme-color" content="#111318">`,
		`<meta name="theme-color" content="#ffffff" media="(prefers-color-scheme: light)">`,
		`<meta name="theme-color" content="#111318" media="(prefers-color-scheme: dark)">`,
		`<meta name="mobile-web-app-capable" content="yes">`,
		`<meta name="apple-mobile-web-app-capable" content="yes">`,
		`<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">`,
		`<meta name="apple-mobile-web-app-title" content="DSH">`,
		`<script>(function(){var s=navigator.standalone===true;try{s=s||window.matchMedia("(display-mode:standalone),(display-mode:fullscreen)").matches}catch(e){}if(s)document.documentElement.classList.add("dshr-ios-standalone")})();</script>`,
		`<style id="dshr-standalone-inset">${STANDALONE_INSET_CSS}</style>`,
		`<style id="dshr-android-session">${ANDROID_SESSION_CSS}</style>`,
		`<link rel="apple-touch-icon" href="${APPLE_TOUCH_ICON_PATH}">`,
		// WEB-01：注册网关 Service Worker（白名单缓存策略，源码见 renderServiceWorker）。
		// SW 文件位于 /__dsh_remote__/sw.js（server.ts 内部路由，响应需带
		// Service-Worker-Allowed: /），注册时 scope:"/" 把拦截面扩到全站。
		//
		// T49：原来这里是 `.catch(function(){})` —— 注册失败的原因被丢进黑洞，
		// 控制台零报错、getRegistrations() 只说「没有」不说「为什么没有」，
		// T44/T45 连续两轮都因此只能靠排除法列假设（真因是设备 WebView 上
		// SW 脚本抓取不经 WebViewClient、拿不到 SslErrorHandler 放行）。
		// 静默降级本身仍要保留（非安全上下文/不支持的浏览器不该影响页面），
		// 但失败必须留痕：console.error 一行 + window.__DSH_SW_ERROR__ 供
		// CDP/自动化直接读真值，不必再猜。
		`<script>if("serviceWorker"in navigator){navigator.serviceWorker.register("${SW_PATH}",{scope:"/"}).catch(function(e){var d=(e&&e.name||"Error")+": "+(e&&e.message||e);window.__DSH_SW_ERROR__=d;console.error("[dsh-remote] sw register failed: "+d);});}else{window.__DSH_SW_ERROR__="unsupported";}</script>`,
	].join("");
}

/**
 * 插在 `<head>` 最前、官方脚本之前。已有 transport 只补 ownsHost，
 * 避免盖掉 fetch / openStream / streamBaseUrl。
 */
export function ownsHostHeadTag(): string {
	return `<script>window.${OWNS_HOST_MARK}=1;(function(){var t=window.__DSH_TRANSPORT__;if(t&&typeof t==="object"){t.ownsHost=true;}else{window.__DSH_TRANSPORT__={ownsHost:true};}})();</script>`;
}

/**
 * 插在 `<head>` 中、`__DSH_BOOT__` 之前：若未由 Electron 原生壳注入
 * `__DSH_DIRECTORY_PICKER__`，则挂载远程目录选择器懒加载代理。
 */
export function dirPickerHeadTag(): string {
	return `<script>window.${DIR_PICKER_MARK}=1;(function(){if(window.__DSH_DIRECTORY_PICKER__&&typeof window.__DSH_DIRECTORY_PICKER__.pick==="function")return;var pending=null;function loadPicker(){if(window.__dshRemoteDirPicker&&typeof window.__dshRemoteDirPicker.pick==="function"){return Promise.resolve(window.__dshRemoteDirPicker);}if(pending)return pending;pending=new Promise(function(resolve,reject){var s=document.createElement("script");s.src="/__dsh_remote__/dir-picker.js";s.async=true;s.onload=function(){var api=window.__dshRemoteDirPicker;if(api&&typeof api.pick==="function"){resolve(api);}else{pending=null;reject(new Error("目录选择器初始化失败"));}};s.onerror=function(){pending=null;s.remove();reject(new Error("目录选择器加载失败"));};(document.head||document.documentElement).appendChild(s);});return pending;}window.__DSH_DIRECTORY_PICKER__={pick:function(){return loadPicker().then(function(api){return api.pick();});}};})();</script>`;
}

/**
 * 在 HTML 里注入主屏标记：优先插到 <head…> 开标签之后；
 * 没有 head 标签时插到文档最前（宽松处理，避免破坏上游页面）。
 */
export function injectIntoHtml(html: Buffer): Buffer {
	return makeHtmlInjector()(html);
}

export interface HtmlInjectOptions {
	/** 移动 hook 注入（edge 角色）：提供时追加断点变量 + mobile.js 脚本标记。 */
	mobile?: { enabled: boolean; breakpointPx: number };
}

/**
 * 构造 HTML 注入器：desktop 角色等价于历史 injectIntoHtml；
 * edge 且 mobile.enabled 时额外注入移动 hook 标记，并在上游缺失
 * viewport meta 时补一个（避免 iOS Safari 按桌面 980px 布局渲染）。
 *
 * 幂等按标记独立判断：edge 的上游是另一台 dsh-remote 网关时，
 * 响应里可能已有它注入的主屏标记——此时只补移动 hook 块，不重复注。
 * ownsHost 引导同样单独幂等：旧网关只有主屏标记时仍要补上，已有则不重复。
 *
 * WEB-08：viewport 一律在网关侧写成带 `viewport-fit=cover`（官方页面已有
 * viewport、只缺这一项时也要改，不能只在「完全没有 viewport」时才补）。
 * iOS 对 JS 事后改 viewport 经常不认，`env(safe-area-inset-top)` 会一直是 0。
 * 缺整个 viewport 标签时，edge 一次性带上 `interactive-widget=resizes-content`；
 * 已有标签只追加 cover，interactive-widget 仍由 mobile.js 运行时兜底。
 */
export function makeHtmlInjector(options: HtmlInjectOptions = {}): (body: Buffer) => Buffer {
	const extraTags = options.mobile?.enabled === true ? mobileHeadTags(options.mobile.breakpointPx) : "";
	const insertViewport = extraTags === ""
		? "width=device-width, initial-scale=1, viewport-fit=cover"
		: "width=device-width, initial-scale=1, viewport-fit=cover, interactive-widget=resizes-content";
	return function inject(body: Buffer): Buffer {
		const text = body.toString("utf8");
		const needHome = !text.includes(SW_PATH);
		const needMobile = extraTags !== "" && !text.includes("/__dsh_remote__/mobile.js");
		const needOwnsHost = !text.includes(OWNS_HOST_MARK);
		const needDirPicker = !text.includes(DIR_PICKER_MARK);
		let html = text;
		if (needHome || needMobile || needOwnsHost || needDirPicker) {
			const payload =
				(needOwnsHost ? ownsHostHeadTag() : "")
				+ (needDirPicker ? dirPickerHeadTag() : "")
				+ (needHome ? homeScreenHeadTags() : "")
				+ (needMobile ? extraTags : "");
			const headOpen = /<head(?:\s[^>]*)?>/i.exec(html);
			if (headOpen === null) html = payload + html;
			else {
				const at = headOpen.index + headOpen[0].length;
				html = html.slice(0, at) + payload + html.slice(at);
			}
		}
		const covered = withViewportFitCover(html, insertViewport);
		if (covered === text) return body;
		return Buffer.from(covered, "utf8");
	};
}

const VIEWPORT_TAG = /<meta\b[^>]*\bname=["']viewport["'][^>]*>/gi;

/** 已有 viewport 补上 `viewport-fit=cover`；没有则插入 `insertContent` 这一份。 */
export function withViewportFitCover(html: string, insertContent: string): string {
	VIEWPORT_TAG.lastIndex = 0;
	let found = false;
	const next = html.replace(VIEWPORT_TAG, (tag) => {
		found = true;
		if (/viewport-fit\s*=\s*cover/i.test(tag)) return tag;
		if (!/\bcontent=/i.test(tag)) {
			return tag.replace(/\/?>$/, ` content="${insertContent}">`);
		}
		return tag.replace(/\bcontent=(["'])([\s\S]*?)\1/i, (_all, quote: string, content: string) => {
			const trimmed = content.trim();
			const value = trimmed.length === 0 ? "viewport-fit=cover" : `${trimmed}, viewport-fit=cover`;
			return `content=${quote}${value}${quote}`;
		});
	});
	if (found) return next;
	const tag = `<meta name="viewport" content="${insertContent}">`;
	const headOpen = /<head(?:\s[^>]*)?>/i.exec(next);
	if (headOpen === null) return tag + next;
	const at = headOpen.index + headOpen[0].length;
	return next.slice(0, at) + tag + next.slice(at);
}

/**
 * WEB-01：Service Worker 源码（白名单缓存策略，PERF-02 stale-while-revalidate）。
 *
 * 历史策略是「网络优先、失败回退缓存」且不区分请求类别：瞬断时
 * `/api/*`、`/__dsh_remote__/*` 动态接口可能命中过期缓存；未认证 +
 * 网络异常时还会命中缓存里的受保护 HTML → WS 401 → 白屏死锁，连登录页
 * 都回不去。现改为白名单制：
 *
 *   - 只有静态资源扩展名或精确匹配 `/plugins`、`/plugins/` 的同源 GET 请求可进缓存；
 *   - 导航请求、`/api/*`、`/__dsh_remote__/*`（登录/配对页、配对码、
 *     管理端点等）一律穿透网络，失败不回退缓存——认证相关的响应
 *     永远拿网关的实时判定，离线/瞬断时不会把过期受保护页面糊回给用户；
 *     网络恢复后导航自然回到登录页，不再有缓存造成的死锁。
 *
 * PERF-02：静态走 stale-while-revalidate —— 有缓存先秒渲染旧版，
 * 后台 revalidate 成功后更新缓存（下次打开即新版）；无缓存才等网络，
 * 失败回退缓存。二次打开不再被隧道全量下载卡住。
 *
 * T49：`/plugins/` 组合包的 URL 是 `plugins/??@…&rev=…`——第一个 `?` 就开始 query，
 * `url.pathname` 退化成 `/plugins/`。由此有三件事**必须同批**改，少一半就坏，
 * 其中两半组合起来直接白屏：
 *
 *   1. **白名单**：只按扩展名判 ⇒ `/plugins/` 被整条判掉，5.14MB 每轮满额重下
 *      （设备与桌面同病，与证书无关——见 T45 §3.6 / §5-9）。
 *   2. **cacheKey 必须是完整 URL（含 `rev`）且不带 `ignoreSearch`**：旧的
 *      `origin + pathname` + `ignoreSearch:true` 让三个包塌成同一个 key，先落
 *      缓存的 5MB 大包会被当成所有 `/plugins/` 请求的答案，喂给只想要 40KB 的
 *      `__ModuleLoader__.load()` ⇒ **白屏**（T44 已证，T49 有负控制复现）。
 *   3. **带有效 `rev` 的组合包命中后不重验**：`rev` 是内容指纹，重验只会重下相同字节。
 *
 * T63 / 审查 #15：白名单只决定是否接管请求。唯一且至少 8 位十六进制的 `rev` 或构建期
 * 哈希文件名表示内容寻址。稳定 URL（含无 rev 的 `/plugins/`）即使带 `immutable`
 * 也走 SWR，避免在不自动执行 HTTP 过期策略的 CacheStorage 中永久停留在旧版。
 * 读写采用同一套响应限制，禁止存储、需要先校验或仅限私有缓存的响应交给浏览器处理。
 *
 * **「DSH 升级后拿不到新版」为什么不成问题（本轮最关键的一条论证）**：
 * 正确性**从不依赖**后台重验，因为**主文档永远不走缓存**——
 * `request.mode === "navigate"` 在下面直接 `return`，每次进入都从网络拿新文档，
 * 而**只有主文档会说出新版的资源 URL**（Vite 构建产物 `index-<hash>.js` 的
 * 哈希随内容变；`/plugins/??…&rev=<指纹>` 的 rev 也是内容指纹，T50 §2.3 实测
 * 三个包 rev 互异且随上游插件集合变化）。于是：
 *   - 变了的内容 ⇒ **新 URL** ⇒ SW 缓存必然未命中 ⇒ 从网络取到新版；
 *   - 没变的内容 ⇒ 哈希/rev 不变 ⇒ 继续命中旧缓存（这正是省流量的目的）。
 * 换句话说，**版本信号在主文档里，而主文档永远新鲜**，所以「内容寻址 ⇒ 不重验」
 * 不牺牲任何正确性。T63 §C.3 用「改 rev ⇒ 必然回源」做了实测。
 *
 * 缓存名保留 v3，完整 URL 的键语义不变。命中时校验旧条目的响应头，按需清理，
 * 避免升级时把仍可使用的 11.5MB 组合包一起清空。
 *
 * 不在白名单内的请求不调用 respondWith，等价于完全不拦截。
 * 缓存名带版本号：策略/资源结构变更时改名即可在 activate 时清旧缓存。
 */
export function renderServiceWorker(): string {
	return `/* DSH-Remote Service Worker —— 静态资源白名单缓存（WEB-01 + PERF-02 SWR + T49） */
"use strict";
var CACHE_NAME = "dsh-remote-static-v3";
var CACHEABLE = /\\.(?:js|mjs|css|png|jpe?g|gif|webp|svg|woff2?|ttf|otf|eot|ico)$/i;

// T49：/plugins/ 组合包。包体由 query 选、版本由 query 里的 rev=<内容指纹> 选
// ⇒ pathname 永远只剩 /plugins/，扩展名正则看不见它（所以白名单要单开一条）。
var PLUGIN_PATH = /^\\/plugins\\/?$/;

// 文件名哈希判据与 proxy.ts 的 HASHED_ASSET 逐字相同。
var HASHED_NAME = /\\/[^/]*[.-](?:[0-9a-f]{8,}|(?=[0-9A-Za-z_-]{8,}\\.)(?:(?=[0-9A-Za-z_-]*[0-9])|(?=[0-9A-Za-z_-]*[A-Z])(?=[0-9A-Za-z_-]*[a-z_]))[0-9A-Za-z_-]{8,})\\.(?:js|mjs|css|woff2?|ttf|otf|eot|png|jpe?g|gif|webp|svg|ico)$/;

// v3 也有短版本号，仍按 rev 分组淘汰。只有真实指纹可以免重验。
function revOf(url) {
	var values = url.searchParams.getAll("rev");
	return values.length === 1 && /^[0-9A-Za-z_.-]+$/.test(values[0]) ? values[0] : "";
}

function isContentAddressed(url) {
	return HASHED_NAME.test(url.pathname) || /^[0-9a-f]{8,}$/i.test(revOf(url));
}

// CacheStorage 不执行 HTTP 缓存指令。需要先校验或无法确定期限的响应交给浏览器。
function maxAgeMs(cc) {
	var ttl = Infinity;
	for (var field of (cc || "").toLowerCase().split(",")) {
		var name = field.split("=", 1)[0].trim();
		if (["no-store", "private", "no-cache", "must-revalidate", "proxy-revalidate"].includes(name)) return 0;
		if (name === "max-age" || name === "s-maxage") {
			var age = /^(?:max-age|s-maxage)\\s*=\\s*(?:"([0-9]{1,12})"|([0-9]{1,12}))$/.exec(field.trim());
			if (!age) return 0;
			ttl = Math.min(ttl, Number(age[1] || age[2]) * 1000);
		}
	}
	return ttl;
}

function canCache(response, stored) {
	if (response.status !== 200 || response.redirected) return false;
	var headers = response.headers;
	// 登录页或错误页即使返回 200 也不能冒充脚本。
	if (/^(?:text\\/html|application\\/xhtml\\+xml)\\s*(?:;|$)/i.test(headers.get("content-type") || "")) return false;
	if (/(?:^|,)\\s*\\*\\s*(?:,|$)/.test(headers.get("vary") || "")) return false;
	var ttl = maxAgeMs(headers.get("cache-control"));
	if (ttl === Infinity) {
		var expires = headers.get("expires");
		return !expires || Date.parse(expires) > Date.now();
	}
	var date = Date.parse(headers.get("date"));
	if (!Number.isFinite(date) && stored) return false;
	var elapsed = Number.isFinite(date) ? Date.now() - date : 0;
	return Math.max(0, elapsed, Number(headers.get("age")) * 1000) < ttl;
}

// ── T51（R6）：缓存上限 + 淘汰 + 写入失败可见 ──
//
// T50 §8 实测的退化曲线：每次上游插件集合变化 ⇒ 三个 /plugins/ 的 rev 全变 ⇒
// 新增 3 条 = 11,477,184 B 僵尸。旧的 rev 条目**永远不会再被命中**（cacheKey 含 rev），
// 而 activate 的清理只在**缓存名**变化时触发（pwa.ts:164 过滤 key !== CACHE_NAME），
// rev 变化不触发任何清理 ⇒ 无上限、无 LRU、每次变更 +11.5 MB。
//
// 这里补两样：
//   1. /plugins/ 按 **rev 个数**淘汰：只留最新的 PLUGIN_KEEP_REVS 个不同 rev，
//      旧 rev 条目先走（它们本来就再也命中不了）。
//   2. cache.put 失败**必须可见**：T50 §8.1 指出「静默吞掉 QuotaExceededError ⇒
//      用户从此每轮重下 5.6MB、控制台无任何提示」比白屏更难被发现。
//
// ⚠️ **没有字节数上限**（T53 修正 T51 的假承诺）：T51 声明过
// 「全缓存的条目数/**字节数**硬上限」并留了个 CACHE_MAX_BYTES 常量，但
// **全仓零引用** —— pruneCache 只用了 PLUGIN_KEEP_REVS 与 CACHE_MAX_ENTRIES。
// 注释在说谎，比没有上限更糟。现在把常量和这句话一起删掉，理由与替代手段：
//   - Cache API **不提供任何条目大小查询**（没有 sizeOf、没有 Content-Length 索引），
//     真要按字节计量就得在 put 时把长度另存（克隆响应加自定义头）、
//     再在每次淘汰时逐条 cache.match() 把头读回来 —— 那是每写一条多 N 次缓存读，
//     而 /plugins/ 单条 5.6MB、写入本来就贵，代价与风险都不小。
//   - 字节数并不是**唯一**的闸门：/plugins/ 的增长是 rev 驱动且 rev 已被 PLUGIN_KEEP_REVS
//     封顶（3 包/轮 × 9 rev），其余资源由 CACHE_MAX_ENTRIES 封顶条目数。
//   - 真到了浏览器配额，行为**不再是静默的**：reportCacheWriteFailure() 会 console.warn
//     + postMessage（见下），至少可观测。
//   ⇒ 实际生效的上限只有下面两个，文档与实现现在一致。
//
// ⚠️ PLUGIN_KEEP_REVS 的单位是**rev 个数**，不是「代」。
// T50 §2.3 实测：**同一次页面加载**里的三个 /plugins/ 包 rev 互异
// （10ddc612f195 / 34b08f499984 / 997566eab253）——它们是三个不同插件、三个不同指纹，
// 不是「同一代的三个包」。T50 §8.1 建议的「保留最新 2 代」若照字面实现成 2 个 rev，
// 就会在第一次加载就把三个包里的一个删掉 ⇒ **正是 T49 修掉的那个白屏**。
// 本轮把上限按「加载轮次」取：每次加载 3 个 rev，留 3 轮 = 9 个 rev。
// 真被改坏过一次：test:perf 的 T49「三个包各存各的」用例当场翻红（见 T51 报告 §4.2）。
var PLUGIN_KEEP_REVS = 9;
var CACHE_MAX_ENTRIES = 64;

/** 缓存写入失败要吵：console.warn + postMessage，绝不静默。 */
function reportCacheWriteFailure(url, err) {
	var name = (err && err.name) ? err.name : "Error";
	var text = String((err && err.message) || err);
	var msg = "[dsh-remote sw] 缓存写入失败 " + name + ": " + String(url) + " -- " + text
		+ "（本次不进缓存；配额不足时会退化成每次进入都重下，请检查存储配额）";
	try { console.warn(msg); } catch (ignoredConsole) { /* 老引擎没有 console */ }
	try {
		if (typeof self.postMessage === "function") {
			self.postMessage({ type: "dshr-cache-write-failed", url: String(url), name: String(name) });
		}
	} catch (ignoredPost) { /* 没有 postMessage 就算了，console 已经喊过 */ }
}

/**
 * 淘汰：/plugins/ 留最新 N 个不同 rev，同时限制全缓存条目数。
 * 依赖 cache.keys() 的插入顺序（Cache API 规范保证按插入序返回）。
 *
 * ⚠️ 这里**没有**字节数上限（T53 删掉了 T51 那句假承诺与 CACHE_MAX_BYTES 常量，
 * 理由见常量定义处的注释：Cache API 查不到条目大小，真计量代价与风险都不小）。
 * 实际生效的上限只有：/plugins/ 的 PLUGIN_KEEP_REVS 个 rev + 全缓存 CACHE_MAX_ENTRIES 条。
 */
function pruneCache(cache) {
	return cache.keys().then(function (keys) {
		// Cache.keys() 返回按插入顺序排列的 Request[]。倒序扫描一次，
		// 已淘汰的 rev 不占全局名额；删除用原 Request，保留完整 query。
		var revs = new Set();
		var kept = 0;
		var pending = [];
		for (var i = keys.length - 1; i >= 0; i--) {
			var key = keys[i];
			var url = new URL(key.url);
			var rev = PLUGIN_PATH.test(url.pathname) && revOf(url);
			if (kept >= CACHE_MAX_ENTRIES || (rev && !revs.has(rev) && revs.size >= PLUGIN_KEEP_REVS)) {
				pending.push(cache.delete(key));
				continue;
			}
			if (rev) revs.add(rev);
			kept++;
		}
		if (!pending.length) return;
		return Promise.all(pending).then(function (deleted) {
			console.warn("[dsh-remote sw] 缓存淘汰 " + deleted.filter(Boolean).length + " 条（/plugins/ 保留最新 "
				+ PLUGIN_KEEP_REVS + " 个 rev）");
		});
	});
}

/** 统一的写入口：写成功后顺带淘汰，写失败则**可见**。 */
function putCached(cache, key, res) {
	// Android 本地供给的响应可能没有 Date。只给需要计时的缓存副本补时间，
	// 使用原响应流，避免把整个组合包读入内存。
	if (!res.headers.has("date") && maxAgeMs(res.headers.get("cache-control")) !== Infinity) {
		res = new Response(res.body, res);
		res.headers.set("date", new Date(Date.now() - Number(res.headers.get("age")) * 1000).toUTCString());
	}
	return cache.put(key, res).then(function () {
		return pruneCache(cache).catch(function (err) {
			console.warn("[dsh-remote sw] 缓存淘汰失败", err);
		});
	}).catch(function (err) {
		reportCacheWriteFailure(key, err);
	});
}

self.addEventListener("install", function (event) {
	event.waitUntil(self.skipWaiting());
});

self.addEventListener("activate", function (event) {
	event.waitUntil(
		caches.keys().then(function (keys) {
			return Promise.all(
				keys
					.filter(function (key) { return key.indexOf("dsh-remote-") === 0 && key !== CACHE_NAME; })
					.map(function (key) { return caches.delete(key); })
			);
		}).then(function () { return self.clients.claim(); })
	);
});

// 个别引擎在异步回调里调用 waitUntil 会抛 InvalidStateError，不能影响当前响应。
function keepAlive(event, work) {
	try { event.waitUntil(work); } catch (waitErr) {}
}

async function serveStatic(event, url) {
	var request = event.request;
	// T49：完整 URL（含 query）区分组合包，不使用 ignoreSearch。
	var cacheKey = request.url;
	var cache, cached;
	try {
		cache = await caches.open(CACHE_NAME);
		cached = await cache.match(cacheKey);
		// 旧 v3 可能保存过禁止复用的指纹响应，离线也不能返回它。
		if (cached && !canCache(cached, true)) {
			await cache.delete(cacheKey);
			cached = undefined;
		}
	} catch (err) {
		// 只有 CacheStorage 出错才降级。网络本身失败时不能重复发起同一请求。
		return fetch(request);
	}

	var addressed = isContentAddressed(url);
	if (cached && addressed) return cached;
	var network = addressed ? fetch(request) : fetch(request, { cache: "no-cache" });
	if (cached) {
		// 稳定 URL：先返回缓存，网络中断或上游暂时不可用时保留最后一次成功的版本。
		keepAlive(event, network.then(function (fresh) {
			if (canCache(fresh)) return putCached(cache, cacheKey, fresh);
			// 上游改为 no-store/no-cache 等，或不再提供该资源，不能留下旧副本。
			if (fresh.ok || [401, 403, 404, 410].includes(fresh.status)) return cache.delete(cacheKey);
		}).catch(function () {}));
		return cached;
	}

	var fresh = await network;
	if (canCache(fresh)) keepAlive(event, putCached(cache, cacheKey, fresh.clone()));
	return fresh;
}

self.addEventListener("fetch", function (event) {
	var request = event.request;
	if (request.method !== "GET") return;
	var url;
	try { url = new URL(request.url); } catch (err) { return; }
	if (url.origin !== self.location.origin) return;
	// 导航请求：一律穿透网络，失败不回退缓存（绝不把过期受保护 HTML 糊回去）。
	if (request.mode === "navigate") return;
	// 动态接口：认证/配对/管理/上游 API，永不缓存、永不拦截。
	if (url.pathname.indexOf("/api/") === 0 || url.pathname.indexOf("/__dsh_remote__/") === 0) return;
	// T49：无扩展名的组合包也在白名单内，路径本身不保证内容寻址。
	if (!CACHEABLE.test(url.pathname) && !PLUGIN_PATH.test(url.pathname)) return;
	if (["no-store", "no-cache", "reload", "only-if-cached"].includes(request.cache)) return;
	if (maxAgeMs(request.headers.get("cache-control")) === 0 || maxAgeMs(request.headers.get("pragma")) === 0) return;
	event.respondWith(serveStatic(event, url));
});
`;
}

// ============================================================================
// 零依赖 PNG 生成：圆角方块 + 白色闪电。仅用 node:zlib。
// ============================================================================

const crcTable = (() => {
	const table = new Uint32Array(256);
	for (let n = 0; n < 256; n += 1) {
		let c = n;
		for (let k = 0; k < 8; k += 1) c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
		table[n] = c >>> 0;
	}
	return table;
})();

function crc32(buf: Uint8Array): number {
	let c = 0xffffffff;
	for (let i = 0; i < buf.length; i += 1) c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
	return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type: string, data: Uint8Array): Buffer {
	const length = Buffer.alloc(4);
	length.writeUInt32BE(data.length, 0);
	const body = Buffer.concat([Buffer.from(type, "latin1"), Buffer.from(data)]);
	const crc = Buffer.alloc(4);
	crc.writeUInt32BE(crc32(body), 0);
	return Buffer.concat([length, body, crc]);
}

/** 点是否在闪电多边形内（射线法），坐标基于 512 viewBox。 */
const BOLT: Array<[number, number]> = [
	[286, 84],
	[148, 292],
	[234, 292],
	[210, 428],
	[362, 212],
	[272, 212],
];

function pointInBolt(x: number, y: number): boolean {
	let inside = false;
	for (let i = 0, j = BOLT.length - 1; i < BOLT.length; j = i, i += 1) {
		const [xi, yi] = BOLT[i];
		const [xj, yj] = BOLT[j];
		if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}

function drawIconRgba(size: number): Uint8Array {
	const rgba = new Uint8Array(size * size * 4);
	const radius = size * 0.22;
	const inset = size * 0.03125; // 对应 SVG 的 16/512 边距
	const r = 0x1b, g = 0x66, b = 0xff;
	for (let py = 0; py < size; py += 1) {
		for (let px = 0; px < size; px += 1) {
			const offset = (py * size + px) * 4;
			// 圆角矩形内测试（局部坐标，含边距）
			const lx = px - inset;
			const ly = py - inset;
			const w = size - inset * 2;
			const h = size - inset * 2;
			const inRect =
				lx >= 0 && lx <= w && ly >= 0 && ly <= h &&
				(() => {
					// 四角圆弧判定
					const cornerX = lx < radius ? radius : lx > w - radius ? w - radius : null;
					const cornerY = ly < radius ? radius : ly > h - radius ? h - radius : null;
					if (cornerX === null || cornerY === null) return true;
					return (lx - cornerX) ** 2 + (ly - cornerY) ** 2 <= radius ** 2;
				})();
			if (!inRect) continue;
			rgba[offset] = r;
			rgba[offset + 1] = g;
			rgba[offset + 2] = b;
			rgba[offset + 3] = 255;
			if (pointInBolt((px / size) * 512, (py / size) * 512)) {
				rgba[offset] = 255;
				rgba[offset + 1] = 255;
				rgba[offset + 2] = 255;
			}
		}
	}
	return rgba;
}

const pngCache = new Map<number, Buffer>();

/** 生成指定尺寸的图标 PNG（带缓存）。 */
export function iconPng(size: number): Buffer {
	const cached = pngCache.get(size);
	if (cached !== undefined) return cached;

	const rgba = drawIconRgba(size);
	// 每行前置 filter byte 0
	const raw = Buffer.alloc(size * (size * 4 + 1));
	for (let row = 0; row < size; row += 1) {
		raw[row * (size * 4 + 1)] = 0;
		Buffer.from(rgba.buffer, row * size * 4, size * 4).copy(raw, row * (size * 4 + 1) + 1);
	}

	const ihdr = Buffer.alloc(13);
	ihdr.writeUInt32BE(size, 0);
	ihdr.writeUInt32BE(size, 4);
	ihdr[8] = 8; // bit depth
	ihdr[9] = 6; // color type RGBA
	const png = Buffer.concat([
		// 字节数组重载不接受编码参数（@types/node 24 严格化；字节序列本身即签名）
		Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
		pngChunk("IHDR", ihdr),
		pngChunk("IDAT", deflateSync(raw, { level: 9 })),
		pngChunk("IEND", new Uint8Array(0)),
	]);
	pngCache.set(size, png);
	return png;
}
