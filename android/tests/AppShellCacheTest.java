package top.d1studio.dshremote;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** JVM regression tests for AppShellCache. */
public final class AppShellCacheTest {
	private static int checks = 0;

	private static void check(boolean cond, String label) {
		if (!cond) throw new AssertionError(label);
		checks++;
		System.out.println("ok " + label);
	}

	public static void main(String[] args) throws Exception {
		File dir = new File(args.length > 0 ? args[0] : System.getProperty("java.io.tmpdir"),
			"app-shell-test-" + System.nanoTime());
		try {
			String validHtml = "<!doctype html><html><head>"
				+ "<script type=\"module\" src=\"/assets/index-DhwETCdw.js\"></script>"
				+ "<link rel=\"stylesheet\" href=\"/assets/index-B-Ft6Qw2.css\">"
				+ "<script src=\"/plugins?rev=deadbeef01\"></script>"
				+ "</head><body><div id=\"root\"></div></body></html>";
			byte[] validBytes = validHtml.getBytes(StandardCharsets.UTF_8);
			check(AppShellCache.isCacheableAppHtml(validBytes, "text/html; charset=utf-8"),
				"valid DSH HTML is cacheable");

			String loginHtml = "<!doctype html><html><body><form action=\"/__dsh_remote__/login\">"
				+ "<input name=\"visitorKey\"><div id=\"root\"></div>"
				+ "padding padding padding padding padding padding padding padding</form></body></html>";
			check(!AppShellCache.isCacheableAppHtml(loginHtml.getBytes(StandardCharsets.UTF_8), "text/html"),
				"login page HTML is rejected");

			String pairHtml = "<!doctype html><html><body><form action=\"/__dsh_remote__/pair\">"
				+ "padding padding padding padding padding padding padding padding"
				+ "padding padding padding padding padding padding padding padding</form></body></html>";
			check(!AppShellCache.isCacheableAppHtml(pairHtml.getBytes(StandardCharsets.UTF_8), "text/html"),
				"pair page HTML is rejected");

			check(!AppShellCache.isCacheableAppHtml("<html>401</html>".getBytes(StandardCharsets.UTF_8), "text/html"),
				"short 401 HTML is rejected");
			check(!AppShellCache.isCacheableAppHtml(validBytes, "application/json"),
				"non-HTML content-type is rejected");

			String upgradedHtml = validHtml.replace("index-DhwETCdw.js", "index-NewHash99.js");
			String dotRelHtml = validHtml.replace("\"/assets/", "\"./assets/");
			String sig1 = AppShellCache.extractShellSignature(validBytes);
			String sig2 = AppShellCache.extractShellSignature(validBytes);
			String sigDot = AppShellCache.extractShellSignature(dotRelHtml.getBytes(StandardCharsets.UTF_8));
			String sig3 = AppShellCache.extractShellSignature(upgradedHtml.getBytes(StandardCharsets.UTF_8));
			check(!sig1.isEmpty() && sig1.equals(sig2), "shell signature is deterministic");
			check(sig1.equals(sigDot), "shell signature normalizes DSH 0.3 relative ./assets/ URLs");
			check(!sig1.equals(sig3), "shell signature changes when hashed asset changes");

			String rel04Html = "<!doctype html><html><head><base href=\"./\">"
				+ "<link rel=\"preload\" as=\"script\" href=\"plugins/??@deepseek-ai/dsh-api-gateway/client.js&amp;rev=ac3f8491c45a\">"
				+ "<script src=\"plugins/??@deepseek-ai/dsh-client-modules/client.js&amp;rev=51a27d3f0683\"></script>"
				+ "<script type=\"module\" src=\"./assets/index-DhkunP1Z.js\"></script>"
				+ "</head><body><div id=\"root\"></div></body></html>";
			String rel04Upgraded = rel04Html.replace("rev=51a27d3f0683", "rev=999999999999");
			String sig04a = AppShellCache.extractShellSignature(rel04Html.getBytes(StandardCharsets.UTF_8));
			String sig04b = AppShellCache.extractShellSignature(rel04Upgraded.getBytes(StandardCharsets.UTF_8));
			check(!sig04a.isEmpty() && !sig04a.equals(sig04b),
				"shell signature tracks DSH 0.4 relative plugins/??...&amp;rev= changes");

			String keyTunnel = AppShellCache.serverKey("prof-a", "");
			String keyDirect = AppShellCache.serverKey("", "https://192.168.1.9:18443/workspace");
			check("tunnel:prof-a".equals(keyTunnel), "tunnel serverKey uses profile id");
			check("direct:https://192.168.1.9:18443".equals(keyDirect), "direct serverKey normalizes origin");

			AppShellCache.putHtml(dir, keyTunnel, validBytes, "text/html; charset=utf-8");
			check(Arrays.equals(AppShellCache.getHtml(dir, keyTunnel), validBytes),
				"HTML snapshot hits memory cache");
			// Clear memory only via a fresh read check by clearing via clearAll? Instead verify disk fallback:
			check(AppShellCache.getHtml(dir, "tunnel:other") == null,
				"HTML snapshot is isolated per server key");

			// Content-addressed immutable asset is shared across ports and servers.
			byte[] jsBody = "console.log('bundle');".getBytes(StandardCharsets.UTF_8);
			AppShellCache.putAsset(dir, keyTunnel, "https://127.0.0.1:18443/assets/index-DhwETCdw.js",
				jsBody, "text/javascript; charset=utf-8");
			AppShellCache.Hit immHit = AppShellCache.getAsset(dir, keyDirect,
				"https://192.168.1.9:19443/assets/index-DhwETCdw.js");
			check(immHit != null && Arrays.equals(immHit.body, jsBody),
				"immutable hashed asset is shared across servers and ports");

			byte[] pluginBody = "window.plugin=1;".getBytes(StandardCharsets.UTF_8);
			AppShellCache.putAsset(dir, keyTunnel, "https://127.0.0.1:18443/plugins?rev=deadbeef01",
				pluginBody, "text/javascript");
			AppShellCache.Hit pluginHit = AppShellCache.getAsset(dir, keyDirect,
				"https://192.168.1.9:19443/plugins?rev=deadbeef01");
			check(pluginHit != null && Arrays.equals(pluginHit.body, pluginBody),
				"immutable /plugins?rev=... is shared across servers and ports");

			// Non-hashed shell asset is isolated per server key.
			byte[] iconBody = "<svg></svg>".getBytes(StandardCharsets.UTF_8);
			AppShellCache.putAsset(dir, keyTunnel, "https://127.0.0.1:18443/favicon.svg",
				iconBody, "image/svg+xml");
			check(AppShellCache.getAsset(dir, keyTunnel, "https://127.0.0.1:18443/favicon.svg") != null,
				"non-hashed shell asset hits same server key");
			check(AppShellCache.getAsset(dir, keyDirect, "https://192.168.1.9:18443/favicon.svg") == null,
				"non-hashed shell asset is isolated across server keys");

			check(!AppShellCache.isShellAssetPath("/api/remote.mux"), "API path excluded from shell cache");
			check(!AppShellCache.isShellAssetPath("/api/sessions"), "API sessions excluded from shell cache");
			check(!AppShellCache.isShellAssetPath("/plugins/events"), "SSE path excluded from shell cache");
			check(!AppShellCache.isShellAssetPath("/__dsh_remote__/sw.js"), "SW script excluded from shell cache");
			check(!AppShellCache.isShellAssetPath("/__dsh_remote__/login"), "login path excluded from shell cache");
			check(AppShellCache.isShellAssetPath("/manifest.webmanifest"), "manifest.webmanifest included in shell cache");
			check(AppShellCache.isShellAssetPath("/__dsh_remote__/dir-picker.js"), "dir-picker.js included in shell cache");
			check(AppShellCache.isShellAssetPath("/__dsh_remote__/icon-192.png"), "icon-192.png included in shell cache");
			check(AppShellCache.isShellAssetPath("/__dsh_remote__/icon-512.png"), "icon-512.png included in shell cache");

			AppShellCache.clearAll(dir);
			check(AppShellCache.getHtml(dir, keyTunnel) == null, "clearAll wipes HTML snapshots");
			check(AppShellCache.getAsset(dir, keyDirect, "https://192.168.1.9:19443/assets/index-DhwETCdw.js") == null,
				"clearAll wipes assets");

			System.out.println("AppShellCache tests passed: " + checks);
		} finally {
			AppShellCache.clearAll(dir);
			//noinspection ResultOfMethodCallIgnored
			dir.delete();
		}
	}
}
