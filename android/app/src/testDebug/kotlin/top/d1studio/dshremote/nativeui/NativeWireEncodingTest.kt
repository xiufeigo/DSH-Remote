package top.d1studio.dshremote.nativeui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeWireEncodingTest {
	@Test
	fun `attachment only prompt uses receipt objects and stable request id`() {
		val requestId = "11111111-1111-4111-8111-111111111111"
		val receiptId = "22222222-2222-4222-8222-222222222222"
		val root = JSONObject(encodeNativePromptPayload(requestId, "", listOf(receiptId)))
		assertEquals(requestId, root.getString("clientRequestId"))
		assertEquals("", root.getString("text"))
		assertEquals("queue", root.getString("mode"))
		assertEquals(receiptId, root.getJSONArray("attachments").getJSONObject(0).getString("receiptId"))
		assertThrows(NativeApiException::class.java) {
			encodeNativePromptPayload(requestId, "", listOf(receiptId, receiptId))
		}
	}
}
