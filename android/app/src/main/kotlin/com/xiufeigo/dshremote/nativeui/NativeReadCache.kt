package com.xiufeigo.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject

/** Rebuildable, already-redacted Native BFF read models. Never stores credentials or interaction generations. */
data class NativeCacheEntry<T>(
	val value: T,
	val savedAt: Long,
)

interface NativeReadCache {
	fun loadSessions(): NativeCacheEntry<List<NativeSessionSummary>>?
	fun saveSessions(sessions: List<NativeSessionSummary>, savedAt: Long)
	fun loadTimeline(sessionId: String): NativeCacheEntry<NativeTimelineSnapshot>?
	fun saveTimeline(snapshot: NativeTimelineSnapshot, savedAt: Long)
	fun loadWorkspaceState(): NativeCacheEntry<NativeWorkspaceState>? = null
	fun saveWorkspaceState(state: NativeWorkspaceState, savedAt: Long) {}
}

internal class NativeReadCacheException(message: String) : Exception(message)

/** Cached capabilities never authorize a write or a live-only workflow. */
internal fun nativeCachedReadOnlyHello(): NativeHello = NativeHello(
	apiVersion = "v1",
	sessionList = true,
	sessionDetail = true,
	sessionHistory = false,
	sessionEvents = false,
	sessionCreate = false,
	sessionPrompt = false,
	sessionCancel = false,
	eventAck = false,
	eventResume = false,
	realtimeTokenDelta = false,
	approvals = false,
	userQuestions = false,
	sessionControls = false,
	modelSelection = false,
	permissionSelection = false,
	attachmentUpload = false,
	imageDownload = false,
	directoryBrowser = false,
	workspaceFiles = false,
	hostSettings = false,
	hostSettingsMutation = false,
	fallbackToWebView = true,
	upstreamStatus = "idle",
	managedSession = true,
)

internal fun nativeTimelineCacheProjection(snapshot: NativeTimelineSnapshot): NativeTimelineSnapshot {
	val retained = snapshot.messages.sortedBy { it.seq }.takeLast(NativeReadCacheCodec.MAX_CACHED_MESSAGES)
	return snapshot.copy(
		messages = retained,
		hasMore = snapshot.hasMore || retained.size < snapshot.messages.size,
	)
}

/** Re-encodes only public DTO fields, then validates with the same strict parser used for network responses. */
internal object NativeReadCacheCodec {
	private const val MAX_PAYLOAD_BYTES = 1_048_576
	const val MAX_CACHED_MESSAGES = 100

	fun encodeSessions(sessions: List<NativeSessionSummary>): String {
		val array = JSONArray()
		for (session in sessions) {
			array.put(JSONObject().apply {
				put("id", session.id)
				putOptional("title", session.title)
				putOptional("updatedAt", session.updatedAt)
				putOptional("cwd", session.cwd)
				putOptional("agentAvailable", session.agentAvailable)
				putOptional("running", session.running)
				putOptional("blank", session.blank)
				putOptional("formatStatus", session.formatStatus)
				putOptional("origin", session.origin)
				putOptional("parentSessionId", session.parentSessionId)
			})
		}
		val encoded = JSONObject()
			.put("ok", true)
			.put("apiVersion", "v1")
			.put("count", sessions.size)
			.put("sessions", array)
			.toString()
		decodeSessions(encoded)
		return encoded
	}

	fun decodeSessions(payload: String): List<NativeSessionSummary> = try {
		requirePayloadSize(payload)
		NativeContractParser.parseSessions(payload).sessions
	} catch (_: Exception) {
		throw NativeReadCacheException("Invalid cached session list")
	}

	fun encodeTimeline(snapshot: NativeTimelineSnapshot): String {
		val projected = nativeTimelineCacheProjection(snapshot)
		val entries = JSONArray()
		for (message in projected.messages) {
			entries.put(JSONObject().apply {
				put("id", message.id)
				put("seq", message.seq)
				put("role", message.role)
				put("timestamp", message.timestamp)
				put("status", message.status)
				put("text", message.text)
				put("textTruncated", message.textTruncated)
				putOptional("reasoning", message.reasoning)
				put("reasoningTruncated", message.reasoningTruncated)
				putOptional("toolName", message.toolName)
				putOptional("callId", message.callId)
				putOptional("arguments", message.arguments)
				put("argumentsTruncated", message.argumentsTruncated)
				putOptional("resultIsError", message.resultIsError)
				putOptional("requestId", message.requestId)
				if (message.attachments.isNotEmpty()) {
					put("attachments", JSONArray().apply {
						for (attachment in message.attachments) {
							put(JSONObject().apply {
								put("kind", attachment.kind)
								put("attachmentId", attachment.attachmentId)
								putOptional("name", attachment.name)
								put("bytes", attachment.bytes)
								putOptional("mediaType", attachment.mediaType)
								putOptional("width", attachment.width)
								putOptional("height", attachment.height)
							})
						}
					})
				}
			})
		}
		val encoded = JSONObject()
			.put("ok", true)
			.put("apiVersion", "v1")
			.put("sessionId", projected.sessionId)
			.put("cursor", projected.cursor)
			.put("hasMore", projected.hasMore)
			.put("count", projected.messages.size)
			.put("entries", entries)
			.put("diagnostics", JSONObject()
				.put("ignoredRecords", projected.ignoredRecords)
				.put("omittedEntries", projected.omittedEntries)
				.put("truncatedTextEntries", projected.truncatedTextEntries))
			.toString()
		decodeTimeline(encoded, projected.sessionId)
		return encoded
	}

	fun decodeTimeline(payload: String, expectedSessionId: String): NativeTimelineSnapshot = try {
		requirePayloadSize(payload)
		NativeContractParser.parseSessionSnapshot(payload, expectedSessionId)
	} catch (_: Exception) {
		throw NativeReadCacheException("Invalid cached session timeline")
	}

	fun encodeWorkspaceState(state: NativeWorkspaceState): String {
		val itemsArr = JSONArray()
		for (item in state.items.take(500)) {
			itemsArr.put(JSONObject().apply {
				put("workspaceId", item.workspaceId)
				put("path", item.path)
				put("title", item.title)
				put("sessionIds", JSONArray(item.sessionIds.take(5_000)))
				putOptional("createdAt", item.createdAt)
				putOptional("updatedAt", item.updatedAt)
			})
		}
		val encoded = JSONObject()
			.put("items", itemsArr)
			.put("archivedSessionIds", JSONArray(state.archivedSessionIds.take(5_000)))
			.put("pinnedSessionIds", JSONArray(state.pinnedSessionIds.take(1_000)))
			.toString()
		decodeWorkspaceState(encoded)
		return encoded
	}

	fun decodeWorkspaceState(payload: String): NativeWorkspaceState = try {
		requirePayloadSize(payload)
		DshDirectWireParser.parseWorkspaceBaseline(JSONObject(payload))
	} catch (_: Exception) {
		throw NativeReadCacheException("Invalid cached workspace state")
	}

	private fun requirePayloadSize(payload: String) {
		if (payload.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES) {
			throw NativeReadCacheException("Cached read model is too large")
		}
	}
}

private fun JSONObject.putOptional(name: String, value: Any?) {
	if (value != null) put(name, value)
}
