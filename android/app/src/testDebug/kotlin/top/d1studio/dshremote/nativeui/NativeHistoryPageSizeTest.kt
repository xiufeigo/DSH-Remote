package top.d1studio.dshremote.nativeui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeHistoryPageSizeTest {
	@Test
	fun `oversized page retries at a smaller size and stops after success`() {
		val page = JSONObject()
		val attempts = mutableListOf<Int>()
		val result = readBoundedHistoryPage { size ->
			attempts += size
			if (size > 25) throw NativeApiException("response-too-large", null, "")
			page
		}
		assertSame(page, result)
		assertEquals(listOf(100, 25), attempts)
	}

	@Test
	fun `never retries arbitrary failures or an oversized single message`() {
		for (code in listOf("response-too-large", "unauthorized", "timeout")) {
			val attempts = mutableListOf<Int>()
			val failure = NativeApiException(code, null, "")
			val thrown = assertThrows(NativeApiException::class.java) {
				readBoundedHistoryPage { size ->
					attempts += size
					throw failure
				}
			}
			assertSame(failure, thrown)
			assertEquals(if (code == "response-too-large") listOf(100, 25, 6, 1) else listOf(100), attempts)
		}
	}
}
