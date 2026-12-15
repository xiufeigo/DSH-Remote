package top.d1studio.dshremote;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;

import static java.nio.charset.StandardCharsets.UTF_8;

/** JVM 上使用真实临时缓存目录。所有请求都取自内存中的两版静态资源。 */
public final class StaticDiskCacheTest {
	private static final String BASE = "https://gateway.invalid";
	private static final String JS = "application/javascript";
	private static final String PUBLIC = "public, max-age=600, immutable";
	private static final String BUNDLE = "/plugins/??@dsh/core,@dsh/editor&rev=10ddc612f195";
	private static File dir;
	private static int requests;

	private static void check(boolean ok, String reason) {
		if (!ok) throw new AssertionError(reason);
	}

	private static String fetch(String path, String version, String cc) {
		String url = BASE + path;
		StaticDiskCache.Hit hit = StaticDiskCache.get(dir, url);
		if (hit != null) return new String(hit.body, UTF_8);
		requests++;
		StaticDiskCache.put(dir, url, version.getBytes(UTF_8), JS, cc, System.currentTimeMillis());
		return version;
	}

	private static Path file(String path, String suffix) throws Exception {
		byte[] hash = MessageDigest.getInstance("SHA-256").digest((BASE + path).getBytes(UTF_8));
		StringBuilder key = new StringBuilder();
		for (byte b : hash) key.append(String.format("%02x", b));
		return dir.toPath().resolve(key.substring(0, 2)).resolve(key + suffix);
	}

	private static void expectNetwork(String path, String cc) throws Exception {
		int before = requests;
		check("v1".equals(fetch(path, "v1", cc)), path);
		check(!Files.exists(file(path, ".bin")), "unexpected disk entry " + path + " " + cc);
		check("v2".equals(fetch(path, "v2", cc)) && requests == before + 2, "stale " + path + " " + cc);
	}

	public static void main(String[] args) throws Exception {
		dir = Files.createTempDirectory(new File(args[0]).toPath(), "static-").toFile();
		for (String path : new String[]{
				"/assets/app.js", "/assets/index-abcdefgh.js", "/assets/menu-list.css?rev=latest",
				"/assets/banner.js?return=/?rev=deadbeef", "/plugins/", "/plugins/??bundle",
				"/plugins/?rev=", "/plugins/?rev=deadbeef&rev=deafbabe", "/plugins/?rev=abcd1234x",
				"/plugins/?rev=deadbeef&%72ev=deafbabe", "/plugins/events?rev=deafbabe",
				"/api/app-12345678.js", "/assets/data.json?rev=deadbeef"}) {
			expectNetwork(path, PUBLIC);
		}
		for (String cc : new String[]{"no-store", "public, No-Cache", "NO-CACHE=\"Set-Cookie\"",
				"private", "must-revalidate", "proxy-revalidate", "max-age = \"000\"",
				"max-age=oops", "max-age=\"3", "s-maxage=0", "no-store, immutable, max-age=3600"}) {
			expectNetwork(BUNDLE, cc);
			expectNetwork("/assets/index-BPHePDI_.js", cc);
		}
		check(StaticDiskCache.bypass(Collections.singletonMap("cache-control", "max-age=0")), "reload");
		check(StaticDiskCache.bypass(Collections.singletonMap("Pragma", "no-cache")), "pragma");
		for (String path : new String[]{BUNDLE, "/assets/index-BPHePDI_.js", "/assets/app-deadbeef.js",
				"/assets/theme.css?rev=ABCD1234", "/plugins?rev=abcdef012345"}) {
			int before = requests;
			check("v1".equals(fetch(path, "v1", PUBLIC)), path);
			check("v1".equals(fetch(path, "v2", PUBLIC)) && requests == before + 1, "miss " + path);
		}
		check("v2".equals(fetch(BUNDLE.replace("10ddc612f195", "012345abcdef"), "v2", PUBLIC)), "upgrade");
		check("other".equals(fetch(BUNDLE.replace("core", "other"), "other", PUBLIC)), "full URL key");

		String url = BASE + BUNDLE;
		StaticDiskCache.put(dir, url, new byte[]{1}, JS, "no-store", System.currentTimeMillis());
		check(StaticDiskCache.get(dir, url) == null && !Files.exists(file(BUNDLE, ".bin")), "no-store invalidation");
		StaticDiskCache.put(dir, url, new byte[]{1}, "Text/HTML; charset=utf-8", PUBLIC, System.currentTimeMillis());
		check(StaticDiskCache.get(dir, url) == null, "200 login page");
		StaticDiskCache.put(dir, url, new byte[]{1}, JS, PUBLIC, System.currentTimeMillis() - 601000);
		check(StaticDiskCache.get(dir, url) == null, "already expired at origin");
		fetch(BUNDLE, "fresh", PUBLIC);
		try (RandomAccessFile bin = new RandomAccessFile(file(BUNDLE, ".bin").toFile(), "rw")) {
			bin.seek(4);
			bin.writeLong(System.currentTimeMillis() - 601000);
		}
		check(StaticDiskCache.get(dir, url) == null, "expired while stored");
		fetch(BUNDLE, "fresh", PUBLIC);
		try (RandomAccessFile bin = new RandomAccessFile(file(BUNDLE, ".bin").toFile(), "rw")) {
			bin.seek(12);
			bin.readUTF();
			bin.writeUTF(String.format("%-" + PUBLIC.length() + "s", "no-cache"));
		}
		check(StaticDiskCache.get(dir, url) == null, "recheck stored cache-control");
		for (String path : new String[]{BUNDLE, "/assets/app.js"}) {
			Path body = file(path, ".bin"), meta = file(path, ".meta");
			Files.createDirectories(body.getParent());
			Files.write(body, "legacy-v1".getBytes(UTF_8));
			Files.write(meta, (JS + "\nno-store").getBytes(UTF_8));
			check(StaticDiskCache.get(dir, BASE + path) == null && !Files.exists(body)
					&& !Files.exists(meta), "legacy cache " + path);
			Files.write(body, "legacy-v1".getBytes(UTF_8));
			check("v2".equals(fetch(path, "v2", PUBLIC)), "legacy without metadata");
		}
		System.out.println("OK static cache, refresh, directives, expiry and upgrade");
	}
}
