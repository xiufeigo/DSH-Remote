package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject

/** Versioned Native prompt wire encoding kept JVM-testable; receipts are objects, never bare strings. */
internal fun encodeNativePromptPayload(
	clientRequestId: String,
	text: String,
	attachmentReceiptIds: List<String>,
): String {
	val attachments = JSONArray()
	val unique = HashSet<String>()
	for (receiptId in attachmentReceiptIds) {
		if (!REQUEST_ID_PATTERN.matches(receiptId) || !unique.add(receiptId)) {
			throw NativeApiException("invalid-request", 400, "Invalid attachment receipt")
		}
		attachments.put(JSONObject().put("receiptId", receiptId))
	}
	return JSONObject()
		.put("clientRequestId", clientRequestId)
		.put("text", text)
		.put("mode", "queue")
		.put("attachments", attachments)
		.toString()
}

private val REQUEST_ID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")
