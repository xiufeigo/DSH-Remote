package top.d1studio.dshremote;

import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicLong;

/**
 * T65：首屏静态资源的 **App 私有目录落盘缓存**。
 *
 * <h3>为什么需要它（T62 实测根因）</h3>
 * 首连时页面那 35 个资源（3 个 {@code /plugins/} 大包 + 4 个 {@code /assets/}，合计 ~6 MB）
 * <b>不经过 Service Worker</b>（首屏导航早于 SW 激活），走的是页面自己的网络栈，即
 * {@code MainActivity} 的 {@code WebViewClient}——而改前那个 WebViewClient
 * <b>没有 {@code shouldInterceptRequest}</b>。于是那批字节<b>无处可存</b>：
 * <ul>
 *   <li>SW 没看到 ⇒ 不进 {@code CacheStorage}；</li>
 *   <li>自签证书 ⇒ 不进 HTTP 磁盘缓存（T62 实测 {@code Cache_Data} 仅 32 KB）。</li>
 * </ul>
 * ⇒ 每次全新安装/升级，用户要<b>付两遍</b>这 ~6 MB（第一次纯浪费，第二次才灌进 SW 缓存）。
 * 仅 URL 含可靠指纹且响应允许复用时才落盘。稳定 URL 和要求重验的资源每次都走可信网络。
 *
 * <h3>键：完整 URL（含 {@code rev}）</h3>
 * 键 = {@code SHA-256(完整 URL 字符串)}，<b>含 query</b>。这一点不可省：
 * {@code /plugins/} 组合包的 URL 是 {@code /plugins/??…&rev=<内容指纹>}，pathname 恒为
 * {@code /plugins/}，<b>只有 query 里的 {@code rev} 能区分三个不同的包</b>。
 * 键若只取 pathname 或是 {@code origin+pathname}，先落盘的 5 MB 大包会被当成所有
 * {@code /plugins/} 请求的答案，喂给只想要 40 KB 的 {@code __ModuleLoader__.load()}
 * ⇒ <b>白屏</b>（T44 已证、T49 有负控制复现；pwa.ts 注释也把这条列为「必须同批改」的另一半）。
 * <p>键含 {@code rev} 同时让「DSH 升级 ⇒ 资源内容变 ⇒ URL 变 ⇒ 必然取到新资源」天然成立，
 * 读取时还要验证缓存格式、响应头和时效。
 *
 * <h3>落盘的是<b>解压后</b>的字节</h3>
 * 取数走 {@link PinnedFetch}，它已经自行解掉 gzip/deflate
 * （{@code PinnedFetch.java:237-250}），本类只负责把<b>已解码</b>的字节写下去。
 * 读回时构造的 {@code WebResourceResponse} <b>不声明任何 {@code content-encoding}</b>
 * ——声明了就是让 WebView 再解一次，喂进去的是垃圾（T60 已把这条路走过一次）。
 *
 * <h3>上限与淘汰：<b>真计量、真执行</b>（T53 教训）</h3>
 * T51 曾写过一句「有 {@code CACHE_MAX_BYTES} 上限」的注释而实现里没有，T53 把它当
 * 「假账」删掉了。T50 §8.1 之所以说 Cache API 查不到条目大小，是因为它在<b>浏览器侧</b>；
 * 本类在 <b>App 侧</b>，条目就是自己写的文件，{@code File.length()} 就是真字节数。
 * 所以这里的上限是<b>逐字节真的在执行</b>的：
 * <ul>
 *   <li>{@link #MAX_TOTAL_BYTES}：每次写入后统计全目录 {@code .bin} 真实长度之和，
 *       超了就按 {@code lastModified} 升序（最早写入）删到线内；</li>
 *   <li>{@link #MAX_ENTRIES}：条目数上限，同样真删。</li>
 * </ul>
 * 使用文件写入时间近似淘汰顺序，读命中不改动文件。
 * 每次淘汰都打一行 {@code dshr-perf}，把<b>删前/删后/删了几条/各省多少字节</b>全部记下来，
 * 这样「上限生效」是可从 logcat 直接验证的，不是注释承诺。
 *
 * <h3>与 SW 缓存的<b>双份占盘</b></h3>
 * 同一批字节会有两份：SW 的 {@code CacheStorage}（浏览器侧，跨进程存活，T62 §2.1 实测）
 * 与本目录（App 侧）。T62 §4.5 实测浏览器侧放大 <b>1.75×</b>（12,960,301 B 解码内容
 * 占盘 22,652 KB）——本目录是<b>解压后的原始字节</b>，放大系数为 1（1.00×）。
 * 两者相加即双份占用，取值与实测见 T65 报告 §3.3。
 */
final class StaticDiskCache {

	private StaticDiskCache() {
	}

	private static final String TAG = "dshr-perf";

	/**
	 * 总字节硬顶（<b>解压后</b>字节，真执行于 {@link #enforceLimits}）。
	 *
	 * <p>取值依据：一份首屏静态 ≈ 12.96 MB（3 个 {@code /plugins/} 11,477,184 B +
	 * 4 个 {@code /assets/} 1,479,483 B + favicon 3,634 B，T62 §2.2 实测）。
	 * 本目录是解压后原始字节 ⇒ 一份 ≈ 12.96 MB。取 48 MB = 约 3.7 份：
	 * 足够留住当前版本 + 上一版本（DSH 升级后旧 rev 条目必然变僵尸，删它们不亏），
	 * 又不会在没有 LRU 的浏览器侧之外再多撑出一份无界增长。
	 */
	static final long MAX_TOTAL_BYTES = 48L * 1024L * 1024L;

	/**
	 * 条目数上限，真执行。{@code /plugins/} 三个包 + {@code /assets/} 四个 = 7 条/轮，
	 * 64 条 ≈ 9 轮，与浏览器侧 {@code pwa.ts} 的 {@code CACHE_MAX_ENTRIES=64} 同量级。
	 */
	static final int MAX_ENTRIES = 64;

	/** 单条硬顶：与 {@code PinnedFetch.MAX_BODY_BYTES} 同值，不让单条把总量吃光。 */
	private static final long MAX_ENTRY_BYTES = 32L * 1024L * 1024L;

	// 计数器：每次 openGateway 由 MainActivity 归零（与 PinnedFetch.resetStats 同点）。
	private static final AtomicLong intercepted = new AtomicLong();
	private static final AtomicLong diskHit = new AtomicLong();
	private static final AtomicLong fetched = new AtomicLong();
	private static final AtomicLong stored = new AtomicLong();
	private static final AtomicLong evicted = new AtomicLong();
	private static final AtomicLong storeFailed = new AtomicLong();
	private static final AtomicLong hitBytes = new AtomicLong();
	private static final AtomicLong fetchBytes = new AtomicLong();

	/** 一轮新连接尝试的零点。MainActivity.openGateway 调用。 */
	static void resetStats() {
		intercepted.set(0);
		diskHit.set(0);
		fetched.set(0);
		stored.set(0);
		evicted.set(0);
		storeFailed.set(0);
		hitBytes.set(0);
		fetchBytes.set(0);
	}

	/** 设置页那行只读诊断用的摘要（纯展示、无点击、不新增控件）。 */
	static String statsSummary() {
		return "落盘缓存 拦 " + intercepted.get() + " · 命中 " + diskHit.get()
			+ " · 取回 " + fetched.get() + " · 淘汰 " + evicted.get()
			+ " · 落盘失败 " + storeFailed.get()
			+ " · 命中/取回字节 " + fmt(hitBytes.get()) + "/" + fmt(fetchBytes.get());
	}

	/** 一次命中的结果。{@code body} 是**解压后**字节。 */
	static final class Hit {
		final byte[] body;
		final String contentType;
		/**
		 * 落盘时**原样**记下的 cache-control。必须存：SW 侧（ServiceWorkerClient 那条路）
		 * 正是靠它决定「no-cache 响应不进自己的缓存」（T49 的原注释）。
		 * 命中时若拿不到它，SW 的缓存判定就会变。
		 */
		final String cacheControl;
		final long responseTime;

		Hit(byte[] body, String contentType, String cacheControl, long responseTime) {
			this.responseTime = responseTime;
			this.body = body;
			this.contentType = contentType;
			this.cacheControl = cacheControl;
		}
	}

	// 复用条件比 MainActivity 的取数白名单更窄。指纹与 proxy.ts、pwa.ts 配套，
	// /plugins/ 本身和带任意查询串的稳定文件都不能证明内容不变。
	private static final String EXT = "\\.(?:js|mjs|css|woff2?|ttf|otf|eot|png|jpe?g|gif|webp|svg|ico)$";
	private static final Pattern STATIC_NAME = Pattern.compile(EXT, Pattern.CASE_INSENSITIVE);
	private static final Pattern HASHED_NAME = Pattern.compile("/[^/]*[.-](?:[0-9a-f]{8,}|"
		+ "(?=[0-9A-Za-z_-]{8,}\\.)(?:(?=[0-9A-Za-z_-]*[0-9])|"
		+ "(?=[0-9A-Za-z_-]*[A-Z])(?=[0-9A-Za-z_-]*[a-z_]))[0-9A-Za-z_-]{8,})" + EXT);
	private static final Pattern REV = Pattern.compile("rev=[0-9a-fA-F]{8,}");
	private static final Pattern AGE = Pattern.compile("(?:max-age|s-maxage)\\s*=\\s*(?:\"([0-9]{1,12})\"|([0-9]{1,12}))");

	private static boolean fingerprinted(String url) {
		try {
			URI uri = URI.create(url);
			String path = uri.getRawPath();
			if (!"https".equalsIgnoreCase(uri.getScheme()) || path == null) return false;
			if (path.startsWith("/assets/") && STATIC_NAME.matcher(path).find()) {
				if (HASHED_NAME.matcher(path).find()) return true;
			} else if (!"/plugins".equals(path) && !"/plugins/".equals(path)) return false;
			String query = uri.getRawQuery();
			if (query == null) return false;
			boolean found = false;
			for (String part : query.split("&")) {
				int eq = part.indexOf('=');
				String name = eq < 0 ? part : part.substring(0, eq);
				if (!"rev".equals(URLDecoder.decode(name, "UTF-8"))) continue;
				if (found || !REV.matcher(part).matches()) return false;
				found = true;
			}
			return found;
		} catch (IllegalArgumentException | java.io.UnsupportedEncodingException malformed) {
			return false;
		}
	}

	/** 返回可免重验的毫秒数。无法遵守的限制一律回源，即使还带 immutable。 */
	private static long lifetime(String cacheControl) {
		long millis = Long.MAX_VALUE;
		if (cacheControl == null) return millis;
		for (String field : cacheControl.toLowerCase(Locale.US).split(",")) {
			String directive = field.trim();
			String name = directive.split("=", 2)[0].trim();
			switch (name) {
				case "no-store":
				case "no-cache":
				case "private":
				case "must-revalidate":
				case "proxy-revalidate":
					return 0;
				case "max-age":
				case "s-maxage":
					Matcher match = AGE.matcher(directive);
					if (!match.matches()) return 0;
					millis = Math.min(millis, Long.parseLong(match.group(1) != null ? match.group(1) : match.group(2)) * 1000L);
					break;
			}
		}
		return millis;
	}

	static boolean bypass(Map<String, String> headers) {
		if (headers == null) return false;
		for (Map.Entry<String, String> header : headers.entrySet()) {
			if (("Cache-Control".equalsIgnoreCase(header.getKey()) || "Pragma".equalsIgnoreCase(header.getKey()))
					&& lifetime(header.getValue()) == 0) return true;
		}
		return false;
	}

	private static boolean reusable(String url, String type, String cc, long elapsed) {
		if (elapsed < 0 || elapsed >= lifetime(cc) || !fingerprinted(url)) return false;
		String mime = type == null ? "" : type.split(";", 2)[0].trim();
		// 200 的登录页或错误页也不能代替脚本。
		return !"text/html".equalsIgnoreCase(mime) && !"application/xhtml+xml".equalsIgnoreCase(mime);
	}

	// v1 是裸 .bin + 可缺失的 .meta，无法确认响应头和正文属于同一份响应。
	// v2 把版本、写入时间、响应头和正文一起原子发布，访问旧键时顺带清理。
	private static final int FORMAT = 0x44535202;

	private static void discard(File dir, String key) {
		File body = bodyFile(dir, key);
		File meta = metaFile(dir, key);
		if (body.exists() && !body.delete()) Log.w(TAG, "无法清理失效缓存 " + key);
		if (meta.exists() && !meta.delete()) Log.w(TAG, "无法清理旧缓存头 " + key);
	}

	/** 先复核 URL、缓存指令和时效，禁存、过期、旧格式或不完整的缓存都按未命中处理。 */
	static synchronized Hit get(File dir, String url) {
		intercepted.incrementAndGet();
		String key = keyOf(url);
		if (key == null) return null;
		File body = bodyFile(dir, key);
		if (!body.isFile()) return null;
		try (DataInputStream in = new DataInputStream(new FileInputStream(body))) {
			if (in.readInt() == FORMAT && !metaFile(dir, key).exists()) {
				long responseTime = in.readLong();
				long elapsed = System.currentTimeMillis() - responseTime;
				String ct = in.readUTF();
				String cc = in.readUTF();
				int length = in.readInt();
				if (length > 0 && length <= MAX_ENTRY_BYTES && reusable(url, ct, cc, elapsed)) {
					byte[] data = new byte[length];
					in.readFully(data);
					if (in.read() != -1) throw new IOException("缓存长度异常");
					diskHit.incrementAndGet();
					hitBytes.addAndGet(data.length);
					return new Hit(data, ct, cc, responseTime);
				}
			}
		} catch (IOException e) {
			Log.w(TAG, "落盘缓存 读失败（按未命中处理）：" + e + " key=" + key);
		}
		discard(dir, key);
		return null;
	}

	/** 两条拦截通道可能同时访问同一个 URL，串行发布，网络请求始终在锁外。 */
	static synchronized void put(File dir, String url, byte[] body, String contentType, String cacheControl,
			long responseTime) {
		String key = keyOf(url);
		if (key == null) return;
		if (!reusable(url, contentType, cacheControl, System.currentTimeMillis() - responseTime)) {
			discard(dir, key);
			return;
		}
		if (body == null || body.length == 0 || body.length > MAX_ENTRY_BYTES) return;
		File sub = subDir(dir, key);
		File tmp = new File(sub, key + ".bin.tmp");
		try {
			if (!sub.isDirectory() && !sub.mkdirs()) throw new IOException("建目录失败 " + sub);
			try (FileOutputStream file = new FileOutputStream(tmp);
					DataOutputStream out = new DataOutputStream(file)) {
				out.writeInt(FORMAT);
				out.writeLong(responseTime);
				out.writeUTF(contentType == null ? "" : contentType);
				out.writeUTF(cacheControl == null ? "" : cacheControl);
				out.writeInt(body.length);
				out.write(body);
				out.flush();
				file.getFD().sync();
			}
			discard(dir, key);
			if (!tmp.renameTo(bodyFile(dir, key))) throw new IOException("缓存重命名失败 " + key);
			stored.incrementAndGet();
			enforceLimits(dir, url);
		} catch (IOException e) {
			if (tmp.exists() && !tmp.delete()) Log.w(TAG, "无法清理临时缓存 " + key);
			storeFailed.incrementAndGet();
			Log.w(TAG, "落盘缓存 写入失败：" + e + " key=" + key);
		}
	}

	/** 记一次「从网络取回」的字节数，供诊断与验收对照。 */
	static void noteFetched(long bytes) {
		fetched.incrementAndGet();
		fetchBytes.addAndGet(bytes);
	}

	/**
	 * T65：**真**上限。真去 {@code File.length()} 逐条累加，超线就按最久未命中删。
	 *
	 * <p>为什么必须真删：{@code /plugins/} 的 rev 变化会让旧 rev 条目**永远命中不了**
	 * （键含 rev），而没有任何东西会清它们——这正是 T50 §8.1 记录的无上限增长
	 * （「每次上游插件集合变化 +11.5 MB 僵尸」）。浏览器侧 T51 用「按 rev 个数淘汰」
	 * 封住了同样的洞，本目录没有 rev 语义可依赖，<b>只能</b>用字节 + 条目两条真上限。
	 */
	private static void enforceLimits(File dir, String whyUrl) {
		List<File> bodies = new ArrayList<File>();
		long total = 0L;
		File[] subs = dir.listFiles();
		if (subs == null) return;
		for (File s : subs) {
			File[] fs = s.listFiles();
			if (fs == null) continue;
			for (File f : fs) {
				if (!f.getName().endsWith(".bin")) continue;
				bodies.add(f);
				total += f.length();
			}
		}
		boolean overBytes = total > MAX_TOTAL_BYTES;
		boolean overCount = bodies.size() > MAX_ENTRIES;
		if (!overBytes && !overCount) return;

		// 旧版本先走。
		Collections.sort(bodies, new Comparator<File>() {
			@Override
			public int compare(File a, File b) {
				long ta = a.lastModified();
				long tb = b.lastModified();
				return ta < tb ? -1 : (ta > tb ? 1 : 0);
			}
		});
		long before = total;
		int beforeCount = bodies.size();
		int deleted = 0;
		for (int i = 0; i < bodies.size(); i++) {
			if (total <= MAX_TOTAL_BYTES && bodies.size() - deleted <= MAX_ENTRIES) break;
			File victim = bodies.get(i);
			long len = victim.length();
			//noinspection ResultOfMethodCallIgnored
			victim.delete();
			//noinspection ResultOfMethodCallIgnored
			new File(victim.getParentFile(), victim.getName().replace(".bin", ".meta")).delete();
			total -= len;
			deleted++;
		}
		evicted.addAndGet(deleted);
		// 删前/删后/条数/字节全部打出来——「上限生效」要能从 logcat 直接读出来。
		Log.i(TAG, "落盘缓存 淘汰 " + deleted + " 条（触发=" + (overBytes ? "字节" : "条数")
			+ "）字节 " + before + " -> " + total + " / 上限 " + MAX_TOTAL_BYTES
			+ "，条数 " + beforeCount + " -> " + (beforeCount - deleted) + " / 上限 " + MAX_ENTRIES
			+ "，触发于 url=" + whyUrl);
	}

	// ---------- 内部工具 ----------

	/** 键 = SHA-256(完整 URL 含 query)。绝不用 pathname——见类注释「键」一节。 */
	private static String keyOf(String url) {
		if (url == null || url.isEmpty()) return null;
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] d = md.digest(url.getBytes("UTF-8"));
			StringBuilder sb = new StringBuilder(d.length * 2);
			for (byte b : d) sb.append(String.format(Locale.US, "%02x", b));
			return sb.toString();
		} catch (Exception e) {
			return null;
		}
	}

	/** 前 2 位十六进制做一级分桶，避免单个目录堆几百个文件。 */
	private static File subDir(File dir, String key) {
		return new File(dir, key.substring(0, 2));
	}

	private static File bodyFile(File dir, String key) {
		return new File(subDir(dir, key), key + ".bin");
	}

	private static File metaFile(File dir, String key) {
		return new File(subDir(dir, key), key + ".meta");
	}

	static String fmt(long n) {
		if (n >= 1024L * 1024L) return (n / (1024 * 1024)) + "." + ((n % (1024 * 1024)) / (1024 * 10)) + "MB";
		if (n >= 1024L) return (n / 1024) + "KB";
		return n + "B";
	}
}
