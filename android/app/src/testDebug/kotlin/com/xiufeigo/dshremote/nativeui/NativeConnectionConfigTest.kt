package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeConnectionConfigTest {
	@Test
	fun `requires root https endpoint valid pin and device cookie`() {
		val config = NativeConnectionConfig.create(
			rawBaseUrl = "https://127.0.0.1:18443/",
			rawCookie = "unrelated=discard; dr_device_test=fixture-secret",
			rawCertificateSha256 = CERTIFICATE_PIN,
		)
		assertEquals("https://127.0.0.1:18443/", config.baseUrl.toString())
		assertEquals("dr_device_test=fixture-secret", config.cookieHeader())
		assertFalse(config.toString().contains("fixture-secret"))
	}

	@Test
	fun `rejects cleartext non-root embedded credentials and malformed pin`() {
		for (url in listOf(
			"http://127.0.0.1:18443/",
			"https://127.0.0.1:18443/path",
			"https://user:pass@127.0.0.1:18443/",
		)) {
			assertThrows(NativeApiException::class.java) {
				NativeConnectionConfig.create(url, COOKIE, CERTIFICATE_PIN)
			}
		}
		assertThrows(NativeApiException::class.java) {
			NativeConnectionConfig.create("https://127.0.0.1:18443/", "other=secret", CERTIFICATE_PIN)
		}
		assertThrows(NativeApiException::class.java) {
			NativeConnectionConfig.create("https://127.0.0.1:18443/", COOKIE, "not-a-pin")
		}
	}

	@Test
	fun `stored App credential allows system trust but explicit fixture still requires pin`() {
		val stored = NativeConnectionConfig.fromStoredCredential(
			"https://gateway.example/",
			COOKIE,
			null,
		)
		assertTrue(stored.systemTrustAllowed())
		assertNull(stored.certificateSha256())
		val pinned = NativeConnectionConfig.fromStoredCredential(
			"https://gateway.example/",
			COOKIE,
			CERTIFICATE_PIN,
		)
		assertEquals(CERTIFICATE_PIN, pinned.certificateSha256())
		assertThrows(NativeApiException::class.java) {
			NativeConnectionConfig.create("https://gateway.example/", COOKIE, "")
		}
		assertThrows(NativeApiException::class.java) {
			NativeConnectionConfig.fromStoredCredential("https://gateway.example/", COOKIE, "bad-pin")
		}
	}

	@Test
	fun `filters sessions without mutating original order`() {
		val sessions = listOf(
			NativeSessionSummary("a", "Alpha", null, "/work/one", null, false, null, null),
			NativeSessionSummary("b", "Beta", null, "/work/two", null, false, null, null),
		)
		assertEquals(listOf("b"), filterNativeSessions(sessions, "TWO").map { it.id })
		assertEquals(listOf("a", "b"), filterNativeSessions(sessions, " ").map { it.id })
		assertTrue(filterNativeSessions(sessions, "missing").isEmpty())
	}

	private companion object {
		const val COOKIE = "dr_device_test=fixture-secret"
		const val CERTIFICATE_PIN = "abcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcd"
	}
}
