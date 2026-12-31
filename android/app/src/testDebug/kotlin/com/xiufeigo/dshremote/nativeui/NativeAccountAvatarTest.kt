package com.xiufeigo.dshremote.nativeui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NativeAccountAvatarTest {
	private val profile = NativeAccountProfile("u1", "Alice", avatarUrl = "https://cdn.example.org/picture?signature=private")

	@Test fun `read the signed profile URL without persisting it`() {
		val wire = JSONObject().put("status", "ready").put("value", JSONObject()
			.put("id", "u1").put("name", "Alice").put("avatarUrl", profile.avatarUrl))
		assertEquals(profile, DshDirectWireParser.parseAccountProfile(wire))
		val stored = NativeAccountSnapshotCache.encode(NativeAccountState("credential-stored"), profile, null, 1)
		assertFalse(stored.contains("cdn.example.org"))
		assertFalse(stored.contains("signature"))
		assertNull(NativeAccountSnapshotCache.decode(stored)?.profile?.avatarUrl)
	}

	@Test fun `only hand off the live profile to settings on the same connection and identity`() {
		NativeAccountSnapshotCache.updateLiveProfile("server-a", profile)
		assertNull(NativeAccountSnapshotCache.initialProfile("server-b", "Alice", null))
		assertNull(NativeAccountSnapshotCache.initialProfile("server-a", "other", null))
		assertEquals(profile, NativeAccountSnapshotCache.initialProfile("server-a", "Alice", null))
		NativeAccountSnapshotCache.updateLiveProfile("server-a", null)
		assertNull(NativeAccountSnapshotCache.initialProfile("server-a", "Alice", null))
	}

	@Test fun `avatar requests carry no gateway credentials and require https`() {
		val request = requireNotNull(accountAvatarRequest(profile.avatarUrl))
		assertEquals(profile.avatarUrl, request.url.toString())
		assertEquals(setOf("Accept"), request.headers.names())
		for (raw in listOf(null, "", "not a URL", "http://example.org/a", "file:///tmp/a", "https://user:pw@example.org/a")) {
			assertNull(accountAvatarRequest(raw))
		}
	}

	@Test fun `exclude private and local addresses for profile images`() {
		for (ip in listOf("0.0.0.0", "127.0.0.1", "192.168.1.2", "10.1.2.3", "169.254.1.1", "100.64.1.2", "::1", "fc00::1")) {
			assertFalse(ip, publicAvatarAddress(InetAddress.getByName(ip)))
		}
		assertTrue(publicAvatarAddress(InetAddress.getByName("1.1.1.1")))
	}

	@Test fun `bound declared and streamed sizes before decoding`() {
		val bytes = byteArrayOf(1, 2, 3)
		assertArrayEquals(bytes, readAvatarBytes(-1, Buffer().write(bytes)))
		assertNull(readAvatarBytes(-1, Buffer()))
		assertNull(readAvatarBytes(3_000_000, Buffer().write(bytes)))
		assertNull(readAvatarBytes(-1, Buffer().write(ByteArray(2 * 1024 * 1024 + 1))))
	}

	@Test fun `reuse a successful load across surfaces and retry failure without showing a stale identity`() = runBlocking {
		val cache = AccountAvatarCache<String>()
		assertNull(cache.load(profile.copy(avatarUrl = null)) { error("missing URL") })
		assertNull(cache.load(profile) { null })
		assertEquals("face", cache.load(profile) { "face" })
		assertEquals("face", cache.load(profile) { error("already loaded") })
		assertNull(cache.peek(profile.copy(id = "u2")))
		val changed = profile.copy(avatarUrl = "https://cdn.example.org/other")
		assertNull(cache.peek(changed))
		assertEquals("new face", cache.load(changed) { "new face" })
		assertNull(cache.peek(profile))
	}

	@Test fun `late image cannot repopulate the cache after logout`() = runBlocking {
		val cache = AccountAvatarCache<String>()
		val started = CompletableDeferred<Unit>()
		val release = CompletableDeferred<Unit>()
		val pending = async {
			cache.load(profile) {
				started.complete(Unit)
				release.await()
				"old face"
			}
		}
		started.await()
		cache.clear()
		release.complete(Unit)
		assertNull(pending.await())
		assertNull(cache.peek(profile))
	}

	@Test fun `sidebar and settings share an in flight download`() = runBlocking {
		val cache = AccountAvatarCache<String>()
		val started = CompletableDeferred<Unit>()
		val release = CompletableDeferred<Unit>()
		val sidebar = async {
			cache.load(profile) {
				started.complete(Unit)
				release.await()
				"avatar"
			}
		}
		started.await()
		val settings = async { cache.load(profile) { error("second download") } }
		release.complete(Unit)
		assertEquals("avatar", sidebar.await())
		assertEquals("avatar", settings.await())
	}
}
