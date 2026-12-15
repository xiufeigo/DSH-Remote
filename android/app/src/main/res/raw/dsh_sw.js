/* DSH-Remote Service Worker —— 静态资源白名单缓存（WEB-01 + PERF-02 SWR + T49） */
"use strict";
var CACHE_NAME = "dsh-remote-static-v3";
var CACHEABLE = /\.(?:js|mjs|css|png|jpe?g|gif|webp|svg|woff2?|ttf|otf|eot|ico)$/i;

// T49：/plugins/ 组合包。包体由 query 选、版本由 query 里的 rev=<内容指纹> 选
// ⇒ pathname 永远只剩 /plugins/，扩展名正则看不见它（所以白名单要单开一条）。
var PLUGIN_PATH = /^\/plugins\/?$/;

// 文件名哈希判据与 proxy.ts 的 HASHED_ASSET 逐字相同。
var HASHED_NAME = /\/[^/]*[.-](?:[0-9a-f]{8,}|(?=[0-9A-Za-z_-]{8,}\.)(?:(?=[0-9A-Za-z_-]*[0-9])|(?=[0-9A-Za-z_-]*[A-Z])(?=[0-9A-Za-z_-]*[a-z_]))[0-9A-Za-z_-]{8,})\.(?:js|mjs|css|woff2?|ttf|otf|eot|png|jpe?g|gif|webp|svg|ico)$/;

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
			var age = /^(?:max-age|s-maxage)\s*=\s*(?:"([0-9]{1,12})"|([0-9]{1,12}))$/.exec(field.trim());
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
	if (/^(?:text\/html|application\/xhtml\+xml)\s*(?:;|$)/i.test(headers.get("content-type") || "")) return false;
	if (/(?:^|,)\s*\*\s*(?:,|$)/.test(headers.get("vary") || "")) return false;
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
