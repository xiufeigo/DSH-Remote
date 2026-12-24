package top.d1studio.dshremote;

import android.net.Uri;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 持久化 App 壳缓存（filesDir/app-shell + 16 MB 进程内热 LRU）：
 * 1. 每台服务器最近一次已认证的 DSH 主文档 HTML 快照（绝不落盘登录/配对/401 页）；
 * 2. 内容寻址静态资源（/assets/*-<hash>.*、/plugins?...&rev=<hex>）与壳静态资源
 *    （突破 DSH 0.3 默认下发 Cache-Control: no-cache 导致无法秒开与断网进不了 App 的限制）。
 *
 * 与 StaticDiskCache 相互独立，不改动既有 Cache-Control 语义与单测契约。
 */
final class AppShellCache {
	private static final String TAG = "dshr-shell-cache";
	static final long MAX_MEM_BYTES = 16L * 1024L * 1024L;
	static final long MAX_DISK_BYTES = 64L * 1024L * 1024L;
	static final int MIN_HTML_BYTES = 128;
	static final int MAX_HTML_BYTES = 2 * 1024 * 1024;
	static final int MAX_ASSET_BYTES = 12 * 1024 * 1024;

	private static final String HTML_PREFIX = "html-";
	private static final String ASSET_PREFIX = "asset-";

	/** 与 pwa.ts HASHED_NAME / proxy.ts HASHED_ASSET 同源。 */
	private static final Pattern HASHED_ASSET = Pattern.compile(
		"/[^/]*[.-](?:[0-9a-f]{8,}|(?=[0-9A-Za-z_-]{8,}\\.)(?:(?=[0-9A-Za-z_-]*[0-9])|(?=[0-9A-Za-z_-]*[A-Z])(?=[0-9A-Za-z_-]*[a-z_]))[0-9A-Za-z_-]{8,})\\.(?:js|mjs|css|woff2?|ttf|otf|eot|png|jpe?g|gif|webp|svg|ico)$"
	);
	private static final Pattern PLUGIN_REV = Pattern.compile("(?:^|&)rev=[0-9a-f]{8,}(?:&|$)", Pattern.CASE_INSENSITIVE);
	private static final Pattern SHELL_REF = Pattern.compile(
		"(?:src|href)=[\"']((?:\\./|/)?(?:assets/[^\"'#]+|plugins/?(?:\\?[^\"'#]*)?))[\"']",
		Pattern.CASE_INSENSITIVE
	);

	static final class Hit {
		final String contentType;
		final byte[] body;
		final long responseTime;

		Hit(String contentType, byte[] body, long responseTime) {
			this.contentType = contentType;
			this.body = body;
			this.responseTime = responseTime;
		}
	}

	private static final LinkedHashMap<String, Hit> MEM = new LinkedHashMap<String, Hit>(32, 0.75f, true);
	private static long memBytes = 0L;

	private AppShellCache() {}

	static String serverKey(String profileId, String gatewayUrl) {
		if (profileId != null && !profileId.isEmpty()) {
			return "tunnel:" + profileId;
		}
		if (gatewayUrl == null || gatewayUrl.isEmpty()) return "";
		try {
			Uri uri = Uri.parse(gatewayUrl);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null || host.isEmpty()) return "";
			int port = uri.getPort();
			if (port <= 0) port = "http".equalsIgnoreCase(scheme) ? 80 : 443;
			return "direct:" + scheme.toLowerCase(Locale.US) + "://" + host.toLowerCase(Locale.US) + ":" + port;
		} catch (Exception ignored) {
			return "";
		}
	}

	static boolean isCacheableAppHtml(byte[] body, String contentType) {
		if (body == null || body.length < MIN_HTML_BYTES || body.length > MAX_HTML_BYTES) return false;
		if (contentType == null || !contentType.toLowerCase(Locale.US).contains("text/html")) return false;
		String text = new String(body, StandardCharsets.UTF_8);
		String lower = text.toLowerCase(Locale.US);
		// 严禁落盘任何网关登录页、配对页或 401 提示页。
		if (lower.contains("/__dsh_remote__/login")
				|| lower.contains("/__dsh_remote__/pair")
				|| lower.contains("name=\"visitorkey\"")
				|| lower.contains("name='visitorkey'")
				|| lower.contains("unpaired-device")) {
			return false;
		}
		return lower.contains("id=\"app\"")
			|| lower.contains("id='app'")
			|| lower.contains("id=\"root\"")
			|| lower.contains("id='root'")
			|| lower.contains("/assets/");
	}

	static String extractShellSignature(byte[] html) {
		if (html == null || html.length == 0) return "";
		String text = new String(html, StandardCharsets.UTF_8);
		Matcher m = SHELL_REF.matcher(text);
		List<String> refs = new ArrayList<String>();
		while (m.find()) {
			String ref = m.group(1);
			if (ref.startsWith("./")) ref = ref.substring(1);
			if (!ref.startsWith("/")) ref = "/" + ref;
			ref = ref.replace("&amp;", "&");
			refs.add(ref);
		}
		Collections.sort(refs);
		StringBuilder joined = new StringBuilder();
		for (int i = 0; i < refs.size(); i++) {
			if (i > 0) joined.append('\n');
			joined.append(refs.get(i));
		}
		return sha256Hex(joined.toString());
	}

	static boolean isImmutableAssetUrl(String path, String query) {
		if (path == null || path.isEmpty()) return false;
		if (HASHED_ASSET.matcher(path).find()) return true;
		if ("/plugins".equals(path) || "/plugins/".equals(path)) {
			return query != null && PLUGIN_REV.matcher(query).find();
		}
		return false;
	}

	static boolean isShellAssetPath(String path) {
		if (path == null || path.isEmpty()) return false;
		if ("/plugins/events".equals(path) || path.startsWith("/api/")) {
			return false;
		}
		if ("/manifest.webmanifest".equals(path)
				|| "/__dsh_remote__/dir-picker.js".equals(path)
				|| "/__dsh_remote__/icon-192.png".equals(path)
				|| "/__dsh_remote__/icon-512.png".equals(path)) {
			return true;
		}
		if (path.startsWith("/__dsh_remote__/")) {
			return false;
		}
		if (path.startsWith("/assets/")) return true;
		if ("/plugins".equals(path) || "/plugins/".equals(path)) return true;
		return "/favicon.svg".equals(path)
			|| "/favicon-dark.svg".equals(path)
			|| "/apple-touch-icon.png".equals(path);
	}

	private static String assetCacheKey(String serverKey, String url) {
		if (url == null || url.isEmpty()) return "";
		try {
			int schemeEnd = url.indexOf("://");
			if (schemeEnd < 0) return "";
			int pathStart = url.indexOf('/', schemeEnd + 3);
			if (pathStart < 0) return "";
			int frag = url.indexOf('#', pathStart);
			String rest = frag >= 0 ? url.substring(pathStart, frag) : url.substring(pathStart);
			int qIdx = rest.indexOf('?');
			String path = qIdx >= 0 ? rest.substring(0, qIdx) : rest;
			if (!isShellAssetPath(path)) return "";
			String query = qIdx >= 0 ? rest.substring(qIdx + 1) : "";
			String pathAndQuery = query.isEmpty() ? path : (path + "?" + query);
			if (isImmutableAssetUrl(path, query)) {
				return "imm:" + pathAndQuery;
			}
			if (serverKey == null || serverKey.isEmpty()) return "";
			return "srv:" + serverKey + ":" + pathAndQuery;
		} catch (Exception ignored) {
			return "";
		}
	}

	static byte[] getHtml(File dir, String serverKey) {
		if (serverKey == null || serverKey.isEmpty()) return null;
		String memKey = HTML_PREFIX + serverKey;
		Hit hit = memGet(memKey);
		if (hit != null && isCacheableAppHtml(hit.body, hit.contentType)) {
			return hit.body;
		}
		if (dir == null || !dir.isDirectory()) return null;
		Hit disk = readEntry(new File(dir, HTML_PREFIX + sha256Hex(serverKey)));
		if (disk == null || !isCacheableAppHtml(disk.body, disk.contentType)) return null;
		memPut(memKey, disk);
		return disk.body;
	}

	static void putHtml(File dir, String serverKey, byte[] body, String contentType) {
		if (serverKey == null || serverKey.isEmpty()) return;
		if (!isCacheableAppHtml(body, contentType)) return;
		Hit entry = new Hit(contentType, body, System.currentTimeMillis());
		memPut(HTML_PREFIX + serverKey, entry);
		if (dir == null) return;
		writeEntry(dir, HTML_PREFIX + sha256Hex(serverKey), entry);
	}

	static Hit getAsset(File dir, String serverKey, String url) {
		String key = assetCacheKey(serverKey, url);
		if (key.isEmpty()) return null;
		String memKey = ASSET_PREFIX + key;
		Hit hit = memGet(memKey);
		if (hit != null) return hit;
		if (dir == null || !dir.isDirectory()) return null;
		File file = new File(dir, ASSET_PREFIX + sha256Hex(key));
		Hit disk = readEntry(file);
		if (disk == null) return null;
		file.setLastModified(System.currentTimeMillis());
		memPut(memKey, disk);
		return disk;
	}

	static void putAsset(File dir, String serverKey, String url, byte[] body, String contentType) {
		if (body == null || body.length == 0 || body.length > MAX_ASSET_BYTES) return;
		String key = assetCacheKey(serverKey, url);
		if (key.isEmpty()) return;
		Hit entry = new Hit(contentType == null ? "application/octet-stream" : contentType, body, System.currentTimeMillis());
		memPut(ASSET_PREFIX + key, entry);
		if (dir == null) return;
		writeEntry(dir, ASSET_PREFIX + sha256Hex(key), entry);
		pruneDiskIfNeeded(dir);
	}

	static void clearAll(File dir) {
		synchronized (MEM) {
			MEM.clear();
			memBytes = 0L;
		}
		if (dir == null || !dir.isDirectory()) return;
		File[] files = dir.listFiles();
		if (files == null) return;
		for (File file : files) {
			//noinspection ResultOfMethodCallIgnored
			file.delete();
		}
	}

	private static Hit memGet(String key) {
		synchronized (MEM) {
			return MEM.get(key);
		}
	}

	private static void memPut(String key, Hit hit) {
		if (hit == null || hit.body == null || hit.body.length > MAX_MEM_BYTES) return;
		synchronized (MEM) {
			Hit prev = MEM.remove(key);
			if (prev != null) memBytes -= prev.body.length;
			while (memBytes + hit.body.length > MAX_MEM_BYTES && !MEM.isEmpty()) {
				Iterator<Map.Entry<String, Hit>> it = MEM.entrySet().iterator();
				if (!it.hasNext()) break;
				Map.Entry<String, Hit> oldest = it.next();
				memBytes -= oldest.getValue().body.length;
				it.remove();
			}
			MEM.put(key, hit);
			memBytes += hit.body.length;
		}
	}

	private static void writeEntry(File dir, String name, Hit entry) {
		if (!dir.isDirectory()) //noinspection ResultOfMethodCallIgnored
			dir.mkdirs();
		File target = new File(dir, name);
		File tmp = new File(dir, name + ".tmp-" + Thread.currentThread().getId());
		byte[] meta = (entry.contentType + "\n" + entry.responseTime + "\n").getBytes(StandardCharsets.UTF_8);
		if (meta.length > 4096) return;
		FileOutputStream out = null;
		try {
			out = new FileOutputStream(tmp);
			out.write((meta.length >>> 24) & 0xff);
			out.write((meta.length >>> 16) & 0xff);
			out.write((meta.length >>> 8) & 0xff);
			out.write(meta.length & 0xff);
			out.write(meta);
			out.write(entry.body);
			out.flush();
			out.close();
			out = null;
			if (!tmp.renameTo(target)) {
				//noinspection ResultOfMethodCallIgnored
				target.delete();
				if (!tmp.renameTo(target)) {
					Log.w(TAG, "rename failed for " + name);
				}
			}
		} catch (IOException e) {
			Log.w(TAG, "write failed for " + name + ": " + e);
		} finally {
			if (out != null) {
				try { out.close(); } catch (IOException ignored) {}
			}
			if (tmp.exists()) {
				//noinspection ResultOfMethodCallIgnored
				tmp.delete();
			}
		}
	}

	private static Hit readEntry(File file) {
		if (file == null || !file.isFile()) return null;
		long len = file.length();
		if (len <= 4 || len > MAX_ASSET_BYTES + 4096L) return null;
		FileInputStream in = null;
		try {
			in = new FileInputStream(file);
			byte[] hdr = new byte[4];
			if (readFully(in, hdr, 0, 4) != 4) return null;
			int metaLen = ((hdr[0] & 0xff) << 24)
				| ((hdr[1] & 0xff) << 16)
				| ((hdr[2] & 0xff) << 8)
				| (hdr[3] & 0xff);
			if (metaLen <= 0 || metaLen > 4096 || 4L + metaLen >= len) return null;
			byte[] metaBytes = new byte[metaLen];
			if (readFully(in, metaBytes, 0, metaLen) != metaLen) return null;
			String meta = new String(metaBytes, StandardCharsets.UTF_8);
			int nl = meta.indexOf('\n');
			if (nl < 0) return null;
			String contentType = meta.substring(0, nl);
			String timeStr = meta.substring(nl + 1).trim();
			long responseTime = timeStr.isEmpty() ? file.lastModified() : Long.parseLong(timeStr);
			int bodyLen = (int) (len - 4L - metaLen);
			byte[] body = new byte[bodyLen];
			if (readFully(in, body, 0, bodyLen) != bodyLen) return null;
			return new Hit(contentType, body, responseTime);
		} catch (Exception ignored) {
			return null;
		} finally {
			if (in != null) {
				try { in.close(); } catch (IOException ignored) {}
			}
		}
	}

	private static int readFully(FileInputStream in, byte[] buf, int off, int len) throws IOException {
		int total = 0;
		while (total < len) {
			int n = in.read(buf, off + total, len - total);
			if (n < 0) break;
			total += n;
		}
		return total;
	}

	private static void pruneDiskIfNeeded(File dir) {
		File[] files = dir.listFiles();
		if (files == null) return;
		long total = 0L;
		List<File> assets = new ArrayList<File>();
		for (File f : files) {
			if (!f.isFile()) continue;
			total += f.length();
			if (f.getName().startsWith(ASSET_PREFIX)) assets.add(f);
		}
		if (total <= MAX_DISK_BYTES) return;
		Collections.sort(assets, new Comparator<File>() {
			@Override public int compare(File a, File b) {
				return Long.compare(a.lastModified(), b.lastModified());
			}
		});
		for (File f : assets) {
			if (total <= MAX_DISK_BYTES * 3L / 4L) break;
			long sz = f.length();
			if (f.delete()) total -= sz;
		}
	}

	static String sha256Hex(String input) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder(digest.length * 2);
			for (byte b : digest) {
				sb.append(Character.forDigit((b >>> 4) & 0xf, 16));
				sb.append(Character.forDigit(b & 0xf, 16));
			}
			return sb.toString();
		} catch (Exception e) {
			return Integer.toHexString(input.hashCode());
		}
	}
}
