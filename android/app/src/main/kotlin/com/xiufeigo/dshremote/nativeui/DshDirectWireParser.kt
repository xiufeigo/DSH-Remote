package com.xiufeigo.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure Kotlin parser/mapper for standard DeepSeek Harness /api RPC and /api/remote.mux
 * wire formats (matching `contracts/v0/README.md` and `packages/gateway/src/native-api.ts`).
 *
 * Kept free of Android framework dependencies so every path is JVM-testable.
 */
object DshDirectWireParser {
	private const val MAX_ID = 256
	private const val MAX_TITLE = 256
	private const val MAX_CWD = 4_096
	private const val MAX_STATUS = 64
	private const val MAX_TIMESTAMP = 64
	private const val MAX_ENTRIES = 200
	private const val MAX_ENTRY_TEXT = 16_384
	private const val MAX_TOTAL_TEXT = 262_144
	private const val MAX_ATTACHMENTS = 16
	private const val MAX_ATTACHMENT_NAME = 256
	private const val MAX_QUESTIONS = 16
	private const val MAX_QUESTION_OPTIONS = 32
	private const val MAX_QUESTION_TEXT = 4_096
	private const val MAX_QUESTION_DETAIL = 16_384
	private const val MAX_QUESTION_OPTION = 512
	private const val MAX_MODEL_GROUPS = 64
	private const val MAX_MODELS_PER_GROUP = 128
	private const val MAX_REASONING_EFFORTS = 32
	private const val MAX_PERMISSION_OPTIONS = 64
	private const val MAX_DIRECTORY_ENTRIES = 500
	private const val MAX_DIRECTORY_CRUMBS = 128
	private const val MAX_WORKSPACE_ENTRIES = 500
	private const val MAX_WORKSPACE_NAME = 1_024
	private const val MAX_WORKSPACE_FILE_BYTES = 32L * 1024L * 1024L
	private const val MAX_SETTINGS_NAMESPACES = 128
	private const val MAX_SETTINGS_FIELDS = 256
	private const val MAX_SETTINGS_SECRETS = 512
	private const val MAX_SETTINGS_DEPTH = 12
	private const val MAX_SETTINGS_PATH_SEGMENTS = 16
	private const val MAX_SETTINGS_PATH_SEGMENT = 256
	private const val MAX_SETTINGS_VALUE = 16_384
	private const val MAX_SETTINGS_DESCRIPTION = 4_096
	private const val MAX_SETTINGS_OPTIONS = 64
	private const val MAX_SETTINGS_DETAIL_TEXT = 256 * 1024
	private const val MAX_MULTIPART_ATTACHMENTS = 16
	private const val MAX_DIAGNOSTIC_COUNT = 1_000_000
	private const val MAX_TOOL_CALL_META = 512
	private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L

	data class ToolCallMeta(val name: String, val arguments: String)

	private val sessionIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
	private val requestIdPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")
	private val imageMediaTypes = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
	private val controlInvalidationTypes = setOf("model/selection", "permission/preset", "sandbox/mode", "approval/policy")
	private val catalogInvalidationEvents = setOf("llm/models-updated", "permission-presets/catalog-changed", "agent-presets/changed")

	sealed interface MuxDispatch {
		data class ClientReady(val clientId: String) : MuxDispatch
		data class Timeline(val event: NativeTimelineEvent) : MuxDispatch
		data class SessionList(val event: NativeSessionListEvent) : MuxDispatch
		data class FatalError(val code: String, val message: String) : MuxDispatch
		data object Ignored : MuxDispatch
	}

	fun directHello(): NativeHello = NativeHello(
		apiVersion = "direct",
		sessionList = true,
		sessionDetail = true,
		sessionHistory = true,
		sessionEvents = true,
		sessionCreate = true,
		sessionPrompt = true,
		sessionCancel = true,
		eventAck = false,
		eventResume = false,
		realtimeTokenDelta = false,
		approvals = true,
		userQuestions = true,
		sessionControls = true,
		modelSelection = true,
		permissionSelection = true,
		attachmentUpload = true,
		imageDownload = true,
		directoryBrowser = true,
		workspaceFiles = true,
		hostSettings = true,
		hostSettingsMutation = true,
		fallbackToWebView = true,
		upstreamStatus = "ready",
		managedSession = true,
	)

	fun unwrapRpcValueAny(body: String, expectedRpcId: String): Any? {
		val parsed = try {
			JSONObject(body)
		} catch (_: JSONException) {
			throw NativeApiException("upstream-invalid-response", null, "Invalid RPC JSON response")
		}
		if (parsed.optString("type") != "server-response" || parsed.optString("rpcId") != expectedRpcId) {
			throw NativeApiException("upstream-invalid-response", null, "Unexpected RPC envelope")
		}
		val result = parsed.optJSONObject("result")
			?: throw NativeApiException("upstream-invalid-response", null, "Missing RPC result")
		if (result.optBoolean("ok", false) != true) {
			val err = result.optJSONObject("error")
			val rawCode = err?.opt("code") as? String
			val code = rawCode?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: "upstream-rpc-error"
			val msg = (err?.opt("message") as? String)?.takeIf { it.isNotBlank() }?.take(256)
				?: "Upstream RPC failed ($code)"
			throw NativeApiException(code, 200, msg)
		}
		return if (result.has("value") && !result.isNull("value")) result.opt("value") else null
	}

	fun unwrapRpcResult(body: String, expectedRpcId: String): JSONObject {
		val value = unwrapRpcValueAny(body, expectedRpcId)
		return value as? JSONObject
			?: throw NativeApiException("upstream-invalid-response", null, "Missing RPC value object")
	}

	fun unwrapRpcArray(body: String, expectedRpcId: String): JSONArray {
		val value = unwrapRpcValueAny(body, expectedRpcId)
		return value as? JSONArray
			?: throw NativeApiException("upstream-invalid-response", null, "Missing RPC value array")
	}

	fun unwrapRpcUnit(body: String, expectedRpcId: String) {
		unwrapRpcValueAny(body, expectedRpcId)
	}

	fun parseSessionList(value: JSONObject): List<NativeSessionSummary> {
		val items = value.optJSONArray("items")
			?: throw NativeContractException("session/list response missing items")
		val out = ArrayList<NativeSessionSummary>(items.length())
		for (index in 0 until items.length()) {
			val item = items.optJSONObject(index) ?: continue
			val id = boundedString(item, "sessionId", MAX_ID) ?: continue
			val projValues = item.optJSONObject("projections")?.optJSONObject("values")
			// 0.4 places standard titles under projections.values.title; fall back to top-level title for 0.3 compatibility.
			val title = projValues?.let { boundedString(it, "title", MAX_TITLE) }
				?: boundedString(item, "title", MAX_TITLE)
			val updatedAt = when (val rawUpdated = item.opt("updatedAt")) {
				is String -> rawUpdated.takeIf { it.isNotEmpty() && it.length <= MAX_TIMESTAMP }
				is Number -> rawUpdated.toDouble().takeIf { it.isFinite() }?.let {
					if (it == it.toLong().toDouble()) it.toLong().toString() else rawUpdated.toString()
				}
				else -> null
			}
			val lastTurnStatus = projValues?.let { boundedString(it, "lastTurnStatus", MAX_STATUS) }
				?: projValues?.optJSONObject("lastTurn")?.let { boundedString(it, "status", MAX_STATUS) }
				?: boundedString(item, "lastTurnStatus", MAX_STATUS)
			val pendingInteraction = projValues?.let { pv ->
				when {
					pv.optJSONObject("plan")?.optBoolean("pending", false) == true -> "plan-review"
					pv.optBoolean("pendingApproval", false) -> "approval"
					pv.optBoolean("pendingQuestion", false) -> "question"
					else -> boundedString(pv, "pendingInteraction", MAX_STATUS)
				}
			}
			val hasActiveSchedule = projValues?.optBoolean("hasActiveSchedule", false) == true ||
				projValues?.optJSONArray("schedules")?.let { it.length() > 0 } == true ||
				item.optBoolean("hasActiveSchedule", false)
			out += NativeSessionSummary(
				id = id,
				title = title,
				updatedAt = updatedAt,
				cwd = boundedString(item, "cwd", MAX_CWD),
				agentAvailable = optionalBoolean(item, "agentAvailable"),
				running = optionalBoolean(item, "running"),
				blank = optionalBoolean(item, "blank"),
				formatStatus = boundedString(item, "formatStatus", MAX_STATUS),
				origin = boundedString(item, "origin", MAX_STATUS),
				parentSessionId = boundedString(item, "parentSessionId", MAX_ID),
				lastTurnStatus = lastTurnStatus,
				pendingInteraction = pendingInteraction,
				hasActiveSchedule = hasActiveSchedule,
			)
		}
		return out
	}

	fun parseSessionSnapshot(
		raw: JSONObject,
		expectedSessionId: String,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
	): NativeTimelineSnapshot = parseSessionBootstrap(raw, expectedSessionId, toolCallMeta).snapshot

	fun parseSessionBootstrap(
		raw: JSONObject,
		expectedSessionId: String,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
	): NativeTimelineBootstrapEvent {
		if (raw.optString("type") != "snapshot") {
			throw NativeContractException("Expected snapshot frame")
		}
		val header = raw.optJSONObject("header")
			?: throw NativeContractException("Snapshot missing header")
		if (header.optString("id") != expectedSessionId) {
			throw NativeContractException("Snapshot session id mismatch")
		}
		val records = raw.optJSONArray("records")
			?: throw NativeContractException("Snapshot missing records")
		val snapshot = parseTimelineRecords(records, expectedSessionId, raw.opt("cursor"), raw.opt("hasMore"), toolCallMeta)
		val toolMetas = extractToolResultMetas(records)
		val turns = snapshot.pageTurns
		val projections = raw.optJSONObject("projections")?.let(::parseSessionProjections)
		val initialRunning = turns.lastOrNull()?.status == "running"
		val streamingDraft = raw.optJSONObject("assistantStream")?.let(::parseAssistantStreamBaseline)
		return NativeTimelineBootstrapEvent(
			sessionId = expectedSessionId,
			snapshot = snapshot,
			projections = projections,
			toolMetas = toolMetas,
			turns = turns,
			initialRunning = initialRunning,
			streamingDraft = streamingDraft,
		)
	}

	fun parseTimelineRecords(
		records: JSONArray,
		sessionId: String,
		rawCursor: Any?,
		rawHasMore: Any?,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
	): NativeTimelineSnapshot {
		val cursor = when (rawCursor) {
			is Number -> {
				val value = safeLong(rawCursor) ?: throw NativeContractException("Invalid cursor")
				if (value == -1L || value >= 0L) value else throw NativeContractException("Invalid cursor")
			}
			else -> throw NativeContractException("Invalid cursor")
		}
		if (rawHasMore !is Boolean) throw NativeContractException("Invalid hasMore flag")
		val metaMap = toolCallMeta ?: LinkedHashMap()
		var firstEventSeq: Long? = null
		for (index in 0 until records.length()) {
			val record = records.optJSONObject(index) ?: continue
			val seq = safeLong(record.optJSONObject("event")?.opt("seq"))
			if (seq != null && seq >= 0 && (firstEventSeq == null || seq < firstEventSeq)) firstEventSeq = seq
			collectToolCallMeta(record, metaMap)
		}
		val candidates = ArrayList<NativeTimelineMessage>(records.length())
		var ignoredRecords = 0
		for (index in 0 until records.length()) {
			val record = records.optJSONObject(index)
			val mapped = record?.let { mapTimelineRecord(it, allowReplace = false, toolCallMeta = metaMap) }
			if (mapped == null) {
				ignoredRecords = saturatingInc(ignoredRecords)
				continue
			}
			candidates += mapped
		}
		// Retain the newest tail so active/recent messages are never silently dropped on long sessions.
		val retainedReversed = ArrayList<NativeTimelineMessage>(candidates.size.coerceAtMost(MAX_ENTRIES))
		var omittedEntries = 0
		var truncatedTextEntries = 0
		var totalTextLength = 0
		for (index in candidates.size - 1 downTo 0) {
			val mapped = candidates[index]
			if (retainedReversed.size >= MAX_ENTRIES || (mapped.text.isNotEmpty() && totalTextLength >= MAX_TOTAL_TEXT)) {
				omittedEntries = saturatingInc(omittedEntries)
				continue
			}
			val remaining = MAX_TOTAL_TEXT - totalTextLength
			val limit = minOf(MAX_ENTRY_TEXT, remaining)
			val bounded = boundTimelineEntry(mapped, limit)
			if (bounded.textTruncated || bounded.reasoningTruncated || bounded.argumentsTruncated) {
				truncatedTextEntries = saturatingInc(truncatedTextEntries)
			}
			totalTextLength += bounded.text.length
			retainedReversed += bounded
		}
		retainedReversed.reverse()
		return NativeTimelineSnapshot(
			sessionId = sessionId,
			cursor = cursor,
			hasMore = rawHasMore || omittedEntries > 0,
			messages = retainedReversed,
			// A locally clipped page must leave the omitted prefix fetchable.
			pageStartSeq = if (omittedEntries > 0) retainedReversed.firstOrNull()?.seq else firstEventSeq,
			pageTurns = extractTurnMetas(records),
			ignoredRecords = ignoredRecords,
			omittedEntries = omittedEntries,
			truncatedTextEntries = truncatedTextEntries,
		)
	}

	fun parseLiveMuxFrame(
		frameJson: String,
		sessionId: String,
		followStreamId: String,
		eventsStreamId: String,
		currentClientId: String?,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
	): MuxDispatch = parseLiveMuxFrameEvents(
		frameJson = frameJson,
		sessionId = sessionId,
		followStreamId = followStreamId,
		eventsStreamId = eventsStreamId,
		currentClientId = currentClientId,
		toolCallMeta = toolCallMeta,
		emitBootstrap = false,
	).firstOrNull() ?: MuxDispatch.Ignored

	fun parseLiveMuxFrameEvents(
		frameJson: String,
		sessionId: String,
		followStreamId: String,
		eventsStreamId: String,
		currentClientId: String?,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
		emitBootstrap: Boolean = true,
	): List<MuxDispatch> {
		val parsed = try {
			JSONObject(frameJson)
		} catch (_: JSONException) {
			return listOf(MuxDispatch.FatalError("upstream-invalid-response", "Invalid mux JSON frame"))
		}
		val incomingStreamId = parsed.optString("streamId")
		if (incomingStreamId != followStreamId && incomingStreamId != eventsStreamId) {
			return emptyList()
		}
		return when (parsed.optString("type")) {
			"error" -> {
				val err = parsed.optJSONObject("error")
				val code = err?.optString("code").orEmpty()
				listOf(mapStreamError(code))
			}
			"end" -> listOf(MuxDispatch.FatalError("upstream-unavailable", "Upstream event stream ended"))
			"item" -> {
				val value = parsed.optJSONObject("value")
					?: return listOf(MuxDispatch.FatalError("upstream-invalid-response", "Invalid mux item"))
				parseLiveMuxItemEvents(
					streamId = incomingStreamId,
					value = value,
					sessionId = sessionId,
					followStreamId = followStreamId,
					eventsStreamId = eventsStreamId,
					currentClientId = currentClientId,
					toolCallMeta = toolCallMeta,
					emitBootstrap = emitBootstrap,
				)
			}
			else -> emptyList()
		}
	}

	fun parseLiveMuxItem(
		streamId: String,
		value: JSONObject,
		sessionId: String,
		followStreamId: String,
		eventsStreamId: String,
		currentClientId: String?,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
	): MuxDispatch = parseLiveMuxItemEvents(
		streamId = streamId,
		value = value,
		sessionId = sessionId,
		followStreamId = followStreamId,
		eventsStreamId = eventsStreamId,
		currentClientId = currentClientId,
		toolCallMeta = toolCallMeta,
		emitBootstrap = false,
	).firstOrNull() ?: MuxDispatch.Ignored

	fun parseLiveMuxItemEvents(
		streamId: String,
		value: JSONObject,
		sessionId: String,
		followStreamId: String,
		eventsStreamId: String,
		currentClientId: String?,
		toolCallMeta: MutableMap<String, ToolCallMeta>? = null,
		emitBootstrap: Boolean = true,
	): List<MuxDispatch> {
		val itemType = value.optString("type")
		if (itemType == "error") {
			return listOf(mapStreamError(value.optString("code")))
		}
		if (streamId == eventsStreamId) {
			return when (itemType) {
				"ready" -> {
					val clientId = boundedString(value, "clientId", MAX_ID) ?: return emptyList()
					listOf(MuxDispatch.ClientReady(clientId))
				}
				"emit" -> {
					val evName = value.optString("event")
					if (evName in catalogInvalidationEvents) {
						return listOf(MuxDispatch.Timeline(NativeControlsInvalidate(sessionId, catalog = true, seq = null)))
					}
					mapApiSessionEmitEvent(evName, value.optJSONArray("args"))
						?.let { listOf(MuxDispatch.SessionList(it)) } ?: emptyList()
				}
				"cancel" -> {
					val eventId = boundedString(value, "eventId", MAX_ID) ?: return emptyList()
					listOf(MuxDispatch.Timeline(NativeInteractionCancel(sessionId, eventId)))
				}
				"waterfall" -> {
					if (currentClientId == null || value.optString("agentId") != sessionId) {
						return emptyList()
					}
					when (value.optString("event")) {
						"approval/request" -> mapApprovalRequest(value, sessionId, currentClientId)
							?.let { listOf(MuxDispatch.Timeline(it)) } ?: emptyList()
						"user-questions/request" -> mapQuestionRequest(value, sessionId, currentClientId)
							?.let { listOf(MuxDispatch.Timeline(it)) } ?: emptyList()
						else -> emptyList()
					}
				}
				else -> emptyList()
			}
		}
		if (streamId != followStreamId) return emptyList()
		return when (itemType) {
			"snapshot" -> try {
				if (emitBootstrap) {
					listOf(MuxDispatch.Timeline(parseSessionBootstrap(value, sessionId, toolCallMeta)))
				} else {
					listOf(MuxDispatch.Timeline(NativeTimelineSnapshotEvent(parseSessionSnapshot(value, sessionId, toolCallMeta))))
				}
			} catch (error: NativeContractException) {
				listOf(MuxDispatch.FatalError("upstream-invalid-response", error.message ?: "Invalid snapshot"))
			}
			"assistant-stream" -> {
				val frame = value.optJSONObject("frame") ?: return emptyList()
				parseAssistantStreamFrame(sessionId, frame)
					?.let { listOf(MuxDispatch.Timeline(it)) } ?: emptyList()
			}
			"event" -> {
				val eventObj = value.optJSONObject("event") ?: return emptyList()
				if (toolCallMeta != null) collectToolCallMeta(value, toolCallMeta)
				val out = ArrayList<MuxDispatch>(3)
				val evType = eventObj.optString("type")
				val seq = safeLong(eventObj.opt("seq"))
				if (evType in controlInvalidationTypes && seq != null && seq >= 0L) {
					out += MuxDispatch.Timeline(NativeControlsInvalidate(sessionId, catalog = false, seq = seq))
					return out
				}
				if (evType == "session/title") {
					val title = eventObj.optJSONObject("data")?.let { boundedString(it, "title", MAX_TITLE) }
					if (title != null) out += MuxDispatch.Timeline(NativeTimelineTitleEvent(sessionId, title))
				}
				if (evType == "todo/write") {
					val todos = parseTodoArray(eventObj.optJSONObject("data")?.optJSONArray("todos"))
					out += MuxDispatch.Timeline(NativeTimelineProjectionsEvent(sessionId, NativeSessionProjections(todos = todos)))
				}
				if (evType == "plan/mode") {
					val active = eventObj.optJSONObject("data")?.optBoolean("active", false) ?: false
					out += MuxDispatch.Timeline(NativeTimelineProjectionsEvent(sessionId, NativeSessionProjections(plan = NativePlanProjection(active, pending = false))))
				}
				if (evType == "agent-preset/selected") {
					val preset = eventObj.optJSONObject("data")?.let { boundedString(it, "agentPreset", MAX_TITLE) }
					if (preset != null) {
						out += MuxDispatch.Timeline(NativeTimelineProjectionsEvent(sessionId, NativeSessionProjections(agentPreset = preset)))
					}
					if (seq != null && seq >= 0L) {
						out += MuxDispatch.Timeline(NativeControlsInvalidate(sessionId, catalog = false, seq = seq))
					}
				}
				mapLiveTimelineEvent(value, sessionId, toolCallMeta.orEmpty())?.let { out += MuxDispatch.Timeline(it) }
				if (evType == "tool/result") {
					val data = eventObj.optJSONObject("data")
					val msg = data?.optJSONObject("message")
					val callId = msg?.let { boundedString(it, "toolCallId", MAX_ID) }
					val meta = data?.let(::parseToolResultMeta)
					if (callId != null && meta != null) {
						out += MuxDispatch.Timeline(NativeTimelineToolMetaEvent(sessionId, callId, meta))
					}
				}
				mapTurnEvent(value, sessionId)?.let { out += MuxDispatch.Timeline(it) }
				mapSessionActivity(value, sessionId)?.let { out += MuxDispatch.Timeline(it) }
				out
			}
			else -> emptyList()
		}
	}

	fun mapLiveTimelineEvent(
		raw: JSONObject,
		sessionId: String,
		toolCallMeta: Map<String, ToolCallMeta> = emptyMap(),
	): NativeTimelineEntryEvent? {
		val mapped = mapTimelineRecord(raw, allowReplace = true, toolCallMeta = toolCallMeta) ?: return null
		val event = raw.optJSONObject("event") ?: return null
		val surfaceOp = event.opt("surfaceOp")
		val replacing = surfaceOp is JSONObject && surfaceOp.optString("op") == "replace"
		val startSeq = if (replacing) safeLong((surfaceOp as JSONObject).opt("startSeq")) else null
		val endSeq = if (replacing) safeLong((surfaceOp as JSONObject).opt("endSeq")) else null
		return NativeTimelineEntryEvent(
			sessionId = sessionId,
			operation = if (replacing) "replace" else "append",
			replaceStartSeq = startSeq,
			replaceEndSeq = endSeq,
			entry = boundTimelineEntry(mapped),
		)
	}

	fun mapSessionActivity(raw: JSONObject, sessionId: String): NativeTimelineActivityEvent? {
		if (raw.optString("type") != "event") return null
		val event = raw.optJSONObject("event") ?: return null
		val seq = safeLong(event.opt("seq")) ?: return null
		if (seq < 0L) return null
		val type = event.optString("type")
		val state = when (type) {
			"turn/start" -> "running"
			"turn/end" -> {
				val reasonKind = event.optJSONObject("data")?.optJSONObject("reason")?.optString("kind")
				if (reasonKind == "error") "error" else "idle"
			}
			else -> return null
		}
		return NativeTimelineActivityEvent(sessionId, seq, state)
	}

	fun parseSessionControls(
		sessionId: String,
		projection: JSONObject,
		models: JSONObject,
		permissions: JSONObject,
	): NativeSessionControls {
		val values = projection.optJSONObject("values")
		val asOfSeq = safeLong(projection.opt("asOfSeq"))?.takeIf { it >= 0L }
		val modelSel = values?.optJSONObject("modelSelection")
		val lastUsedModel = modelSel?.optJSONObject("lastUsed")?.let(::parseModelSelection)
		val pendingModel = (modelSel?.optJSONObject("next") ?: modelSel?.optJSONObject("pending"))?.let(::parseModelSelection)
		val currentPermission = values?.optJSONObject("permissions")?.let { boundedString(it, "currentValue", MAX_TITLE) }

		val defaultModel = models.optJSONObject("default")?.let(::parseModelSelection)
			?: throw NativeContractException("Model catalog missing default")
		val rawGroups = models.optJSONArray("groups")
			?: throw NativeContractException("Model catalog missing groups")
		if (rawGroups.length() > MAX_MODEL_GROUPS) throw NativeContractException("Too many model groups")
		val modelGroupsUnsorted = ArrayList<NativeModelCatalogGroup>(rawGroups.length())
		for (gIdx in 0 until rawGroups.length()) {
			val rawGroup = rawGroups.optJSONObject(gIdx) ?: continue
			val groupId = boundedString(rawGroup, "id", MAX_TITLE) ?: continue
			val rawGroupName = boundedString(rawGroup, "name", MAX_TITLE) ?: continue
			val groupName = if (groupId == "deepseek-account" && rawGroupName.equals("DeepSeek Account", ignoreCase = true)) {
				"DeepSeek 账号"
			} else {
				rawGroupName
			}
			val rawModels = rawGroup.optJSONArray("models") ?: continue
			if (rawModels.length() > MAX_MODELS_PER_GROUP) continue
			val list = ArrayList<NativeModelCatalogModel>(rawModels.length())
			for (mIdx in 0 until rawModels.length()) {
				val rawModel = rawModels.optJSONObject(mIdx) ?: continue
				val modelId = boundedString(rawModel, "id", MAX_TITLE) ?: continue
				val modelName = boundedString(rawModel, "name", MAX_TITLE) ?: continue
				val description = boundedString(rawModel, "description", MAX_CWD)
				val reasoning = rawModel.optJSONObject("reasoning")
				val efforts = ArrayList<NativeReasoningEffort>()
				var defaultEffort: String? = null
				if (reasoning != null) {
					val rawEfforts = reasoning.optJSONArray("efforts")
					if (rawEfforts != null && rawEfforts.length() <= MAX_REASONING_EFFORTS) {
						for (eIdx in 0 until rawEfforts.length()) {
							val rawEffort = rawEfforts.optJSONObject(eIdx) ?: continue
							val effortId = boundedString(rawEffort, "id", MAX_STATUS) ?: continue
							val effortName = boundedString(rawEffort, "name", MAX_TITLE) ?: continue
							efforts += NativeReasoningEffort(effortId, effortName)
						}
					}
					defaultEffort = boundedString(reasoning, "defaultEffort", MAX_STATUS)
				}
				list += NativeModelCatalogModel(modelId, modelName, description, efforts, defaultEffort)
			}
			modelGroupsUnsorted += NativeModelCatalogGroup(groupId, groupName, list)
		}
		val modelGroups = modelGroupsUnsorted.withIndex().sortedWith(
			compareBy<IndexedValue<NativeModelCatalogGroup>>(
				{
					when (it.value.id) {
						"deepseek-account" -> 0
						"deepseek-official" -> 1
						else -> 2
					}
				},
				{ it.index },
			),
		).map { it.value }
		val failures = models.optJSONArray("failures")
		val failureCount = failures?.length()?.coerceAtMost(MAX_DIAGNOSTIC_COUNT) ?: 0

		val defaultPermission = boundedString(permissions, "defaultPreset", MAX_TITLE)
			?: throw NativeContractException("Permission catalog missing defaultPreset")
		val rawOptions = permissions.optJSONArray("options")
			?: throw NativeContractException("Permission catalog missing options")
		if (rawOptions.length() > MAX_PERMISSION_OPTIONS) throw NativeContractException("Too many permission options")
		val permissionOptions = ArrayList<NativePermissionOption>(rawOptions.length())
		for (oIdx in 0 until rawOptions.length()) {
			val rawOpt = rawOptions.optJSONObject(oIdx) ?: continue
			val value = boundedString(rawOpt, "value", MAX_TITLE) ?: continue
			val name = boundedString(rawOpt, "name", MAX_TITLE) ?: continue
			val requiresConfirm = if (rawOpt.has("requiresConfirmation") && rawOpt.opt("requiresConfirmation") is Boolean) {
				rawOpt.optBoolean("requiresConfirmation", false)
			} else {
				value == "danger-full-access" || value == "auto"
			}
			permissionOptions += NativePermissionOption(value, name, boundedString(rawOpt, "description", MAX_CWD), requiresConfirm)
		}
		return NativeSessionControls(
			sessionId = sessionId,
			asOfSeq = asOfSeq,
			lastUsedModel = lastUsedModel,
			pendingModel = pendingModel,
			currentPermission = currentPermission,
			defaultModel = defaultModel,
			modelGroups = modelGroups,
			modelFailureCount = failureCount,
			defaultPermission = defaultPermission,
			permissionOptions = permissionOptions,
		)
	}

	fun parseModelSelection(obj: JSONObject): NativeModelSelection? {
		val provider = boundedString(obj, "provider", MAX_TITLE) ?: return null
		val model = boundedString(obj, "model", MAX_TITLE) ?: return null
		val effort = boundedString(obj, "reasoningEffort", MAX_STATUS)
		return NativeModelSelection(provider, model, effort)
	}

	fun parseDirectoryPickerList(value: JSONObject): NativeDirectoryListing {
		val path = boundedString(value, "path", MAX_CWD)
			?: throw NativeContractException("Directory listing missing path")
		val home = boundedString(value, "home", MAX_CWD)
			?: throw NativeContractException("Directory listing missing home")
		val rawCrumbs = value.optJSONArray("crumbs")
			?: throw NativeContractException("Directory listing missing crumbs")
		val rawEntries = value.optJSONArray("entries")
			?: throw NativeContractException("Directory listing missing entries")
		val truncated = value.opt("truncated") as? Boolean
			?: throw NativeContractException("Directory listing missing truncated")
		return NativeDirectoryListing(
			path = path,
			home = home,
			crumbs = parseDirectoryEntries(rawCrumbs, MAX_DIRECTORY_CRUMBS, defaultHidden = null),
			entries = parseDirectoryEntries(rawEntries, MAX_DIRECTORY_ENTRIES, defaultHidden = null),
			truncated = truncated || rawEntries.length() > MAX_DIRECTORY_ENTRIES,
		)
	}

	fun parseGatewayFsList(body: String): NativeDirectoryListing {
		val root = try {
			JSONObject(body)
		} catch (_: JSONException) {
			throw NativeContractException("Invalid fs/list JSON")
		}
		val path = boundedString(root, "path", MAX_CWD)
			?: throw NativeContractException("fs/list missing path")
		val home = boundedString(root, "home", MAX_CWD) ?: path
		val rawCrumbs = root.optJSONArray("crumbs") ?: JSONArray()
		val rawEntries = root.optJSONArray("entries") ?: JSONArray()
		val truncated = root.optBoolean("truncated", false)
		return NativeDirectoryListing(
			path = path,
			home = home,
			crumbs = parseDirectoryEntries(rawCrumbs, MAX_DIRECTORY_CRUMBS, defaultHidden = false),
			entries = parseDirectoryEntries(rawEntries, MAX_DIRECTORY_ENTRIES, defaultHidden = false),
			truncated = truncated || rawEntries.length() > MAX_DIRECTORY_ENTRIES,
		)
	}

	fun parseWorkspaceFilesList(
		sessionId: String,
		path: String,
		root: Boolean,
		value: JSONObject,
	): NativeWorkspaceFileListing {
		val rawEntries = value.optJSONArray("entries")
			?: throw NativeContractException("Workspace listing missing entries")
		val truncated = value.opt("truncated") as? Boolean
			?: throw NativeContractException("Workspace listing missing truncated")
		val limit = rawEntries.length().coerceAtMost(MAX_WORKSPACE_ENTRIES)
		val entries = ArrayList<NativeWorkspaceFileEntry>(limit)
		for (index in 0 until limit) {
			val raw = rawEntries.optJSONObject(index) ?: throw NativeContractException("Invalid workspace entry")
			val name = boundedString(raw, "name", MAX_WORKSPACE_NAME)
				?: throw NativeContractException("Invalid workspace entry name")
			val type = raw.optString("type")
			if (type != "file" && type != "directory" && type != "other") {
				throw NativeContractException("Invalid workspace entry type")
			}
			val size = if (raw.has("size") && !raw.isNull("size")) {
				safeLong(raw.opt("size"))?.takeIf { it >= 0L }
					?: throw NativeContractException("Invalid workspace entry size")
			} else {
				null
			}
			entries += NativeWorkspaceFileEntry(
				name = name,
				path = workspaceChildPath(path, name),
				type = type,
				size = size,
			)
		}
		return NativeWorkspaceFileListing(
			sessionId = sessionId,
			path = path,
			root = root,
			entries = entries,
			truncated = truncated || rawEntries.length() > MAX_WORKSPACE_ENTRIES,
		)
	}

	fun parseMultipartWorkspaceFileChunk(
		contentType: String,
		bodyBytes: ByteArray,
		expectedRpcId: String,
		expectedOffset: Long,
		expectedLength: Int,
	): NativeWorkspaceFileChunk {
		val boundary = extractMultipartBoundary(contentType)
			?: throw NativeContractException("Missing multipart boundary")
		val parts = splitMultipartParts(bodyBytes, boundary)
		if (parts.size > MAX_MULTIPART_ATTACHMENTS + 1) {
			throw NativeContractException("Too many multipart fields")
		}
		val metadataBytes = parts.remove("metadata")
			?: throw NativeContractException("Missing multipart metadata")
		val parsed = try {
			JSONObject(metadataBytes.toString(Charsets.UTF_8))
		} catch (_: JSONException) {
			throw NativeContractException("Invalid multipart metadata JSON")
		}
		val result = parsed.optJSONObject("result")
		val attachments = parsed.optJSONArray("attachments")
		if (parsed.optString("type") != "server-response" ||
			parsed.optString("rpcId") != expectedRpcId ||
			result == null || result.optBoolean("ok", false) != true ||
			attachments == null || attachments.length() == 0 || attachments.length() > MAX_MULTIPART_ATTACHMENTS
		) {
			throw NativeContractException("Invalid multipart RPC envelope")
		}
		val value = result.optJSONObject("value")
			?: throw NativeContractException("Missing multipart RPC value")
		var dataBytes: ByteArray? = null
		for (index in 0 until attachments.length()) {
			val att = attachments.optJSONObject(index) ?: throw NativeContractException("Invalid multipart attachment")
			if (att.optString("codec") != "bytes") throw NativeContractException("Unsupported attachment codec")
			val partName = att.optString("part")
			if (partName.isEmpty() || partName.length > 128) throw NativeContractException("Invalid part name")
			val bytes = parts.remove(partName) ?: throw NativeContractException("Missing attachment byte part")
			val path = att.optJSONArray("path") ?: throw NativeContractException("Missing attachment path")
			if (path.length() == 1 && path.optString(0) == "data") {
				dataBytes = bytes
			}
		}
		if (parts.isNotEmpty() || dataBytes == null) {
			throw NativeContractException("Unexpected or missing multipart byte fields")
		}
		val totalBytes = safeLong(value.opt("bytes"))?.takeIf { it >= 0L }
			?: throw NativeContractException("Invalid file bytes")
		val actualOffset = safeLong(value.opt("offset"))?.takeIf { it == expectedOffset }
			?: throw NativeContractException("File offset mismatch")
		val eof = value.opt("eof") as? Boolean
			?: throw NativeContractException("Missing file eof")
		val version = boundedString(value, "version", 4_096)
			?: throw NativeContractException("Missing file version")
		if (totalBytes > MAX_WORKSPACE_FILE_BYTES) {
			throw NativeApiException("workspace-file-too-large", 413, "Workspace file exceeds 32 MiB limit")
		}
		if (dataBytes.size > expectedLength || actualOffset + dataBytes.size > totalBytes ||
			(eof && actualOffset + dataBytes.size != totalBytes) ||
			(dataBytes.size < expectedLength && !eof)
		) {
			throw NativeContractException("File chunk range/EOF mismatch")
		}
		return NativeWorkspaceFileChunk(
			data = dataBytes,
			offset = actualOffset,
			size = totalBytes,
			eof = eof,
			version = sha256Hex(version.toByteArray(Charsets.UTF_8)),
		)
	}

	private data class RawSettingsSecret(val path: List<String>, val set: Boolean)
	private data class RawSettingsNamespace(
		val ns: String,
		val autoGenerate: Boolean,
		val schema: JSONObject,
		val value: JSONObject,
		val userPresent: Boolean,
		val user: Any?,
		val revision: Long,
		val secrets: List<RawSettingsSecret>,
	)
	private data class RawSettingsDocument(val writable: Boolean, val namespaces: List<RawSettingsNamespace>)

	fun parseSettingsDirectory(value: JSONObject): NativeHostSettingsDirectory {
		val doc = parseSettingsDocument(value)
		val list = doc.namespaces.map { ns ->
			NativeHostSettingsNamespace(
				ns = ns.ns,
				autoGenerate = ns.autoGenerate,
				revision = ns.revision,
				userOverride = ns.userPresent,
				secretCount = ns.secrets.size,
			)
		}
		val uiAgentPresetChatEnabled = doc.namespaces
			.firstOrNull { it.ns == "ui-agent-preset" }
			?.value
			?.let { v -> if (v.has("chatEnabled") && !v.isNull("chatEnabled")) v.optBoolean("chatEnabled") else null }
		return NativeHostSettingsDirectory(
			hostWritable = doc.writable,
			mutationsEnabled = doc.writable,
			namespaces = list,
			uiAgentPresetChatEnabled = uiAgentPresetChatEnabled,
		)
	}

	fun parseSettingsDetail(value: JSONObject, expectedNs: String): NativeHostSettingsDetail {
		val doc = parseSettingsDocument(value)
		val ns = doc.namespaces.firstOrNull { it.ns == expectedNs }
			?: throw NativeApiException("not-found", 404, "Host settings namespace not found")
		if (!ns.autoGenerate) {
			throw NativeApiException("capability-unavailable", 503, "This settings page requires plugin Web UI")
		}
		return buildSettingsDetail(ns, doc.writable)
	}

	fun parseSettingsMutatedDetail(
		written: JSONObject,
		expectedNs: String,
		hostWritable: Boolean,
		previousRevision: Long,
		path: List<String>,
		expectedValue: Any,
	): NativeHostSettingsDetail {
		val doc = parseSettingsDocument(
			JSONObject().put("writable", hostWritable).put("namespaces", JSONArray().put(written)),
		)
		val updated = doc.namespaces.firstOrNull { it.ns == expectedNs }
			?: throw NativeContractException("Mutated settings namespace missing")
		if (updated.revision < previousRevision) {
			throw NativeContractException("Mutated settings revision regressed")
		}
		val detail = buildSettingsDetail(updated, hostWritable)
		if (updated.revision == previousRevision) {
			val key = nativeHostSettingsPathKey(path)
			val field = detail.fields.firstOrNull { it.pathKey == key }
			val expectedJson = toJsonScalar(expectedValue)
			if (field == null || field.valueJson != expectedJson) {
				throw NativeContractException("No-op settings mutation mismatch")
			}
		}
		return detail
	}

	fun parseAttachmentUploadReceipt(body: String, expectedSessionId: String): NativeAttachmentUploadReceipt {
		val parsed = try {
			JSONObject(body)
		} catch (_: JSONException) {
			throw NativeContractException("Invalid attachment receipt JSON")
		}
		if (parsed.opt("ok") !is Boolean) throw NativeContractException("Invalid attachment receipt envelope")
		if (!parsed.optBoolean("ok", false)) {
			val errCode = parsed.optJSONObject("error")?.optString("code").orEmpty()
			when (errCode) {
				"session/not-found" -> throw NativeApiException("not-found", 404, "Session not found")
				"session/attachment-invalid", "subagent/attachment-invalid" ->
					throw NativeApiException("attachment-invalid", 422, "Attachment rejected by Host")
				else -> throw NativeApiException("upstream-rpc-error", 502, "Attachment upload failed")
			}
		}
		val value = parsed.optJSONObject("value")
			?: throw NativeContractException("Missing attachment value")
		val receiptId = boundedString(value, "receiptId", 36)
		if (receiptId == null || !requestIdPattern.matches(receiptId)) {
			throw NativeContractException("Invalid attachment receiptId")
		}
		val fileRef = value.optJSONObject("file")
		val imageRef = value.optJSONObject("image")
		val kind = when {
			fileRef != null -> "file"
			imageRef != null -> "image"
			else -> throw NativeContractException("Missing attachment ref")
		}
		val block = JSONObject().put("type", kind).put("attachment", fileRef ?: imageRef)
		val att = attachmentBlocks(JSONArray().put(block)).firstOrNull()
			?: throw NativeContractException("Invalid attachment ref")
		return NativeAttachmentUploadReceipt(
			sessionId = expectedSessionId,
			receiptId = receiptId,
			kind = att.kind,
			attachmentId = att.attachmentId,
			name = att.name,
			bytes = att.bytes,
			mediaType = att.mediaType,
			width = att.width,
			height = att.height,
		)
	}

	fun parseSessionImageResponse(value: JSONObject, expected: NativeTimelineAttachment): ByteArray {
		val attObj = value.optJSONObject("attachment")
			?: throw NativeContractException("Missing image attachment")
		val returned = attachmentBlocks(JSONArray().put(JSONObject().put("type", "image").put("attachment", attObj))).firstOrNull()
			?: throw NativeContractException("Invalid image attachment")
		if (returned.attachmentId != expected.attachmentId ||
			returned.mediaType != expected.mediaType ||
			returned.bytes != expected.bytes ||
			returned.width != expected.width ||
			returned.height != expected.height ||
			returned.name != expected.name
		) {
			throw NativeContractException("Image attachment metadata mismatch")
		}
		val encoded = value.opt("data") as? String
			?: throw NativeContractException("Missing base64 image data")
		val decoded = decodeBase64Strict(encoded)
		if (decoded.size.toLong() != expected.bytes) {
			throw NativeContractException("Image byte count mismatch")
		}
		return decoded
	}

	/** Pure RFC 4648 Base64 decoder (API 24 & JVM safe without android.util.Base64). */
	fun decodeBase64Strict(input: String): ByteArray {
		if (input.length % 4 != 0) throw NativeContractException("Invalid base64 length")
		if (input.isEmpty()) return ByteArray(0)
		val output = ByteArrayOutputStream((input.length / 4) * 3)
		var i = 0
		while (i < input.length) {
			val c0 = base64Value(input[i])
			val c1 = base64Value(input[i + 1])
			val pad2 = input[i + 2] == '='
			val pad3 = input[i + 3] == '='
			val c2 = if (pad2) 0 else base64Value(input[i + 2])
			val c3 = if (pad3) 0 else base64Value(input[i + 3])
			if (c0 < 0 || c1 < 0 || c2 < 0 || c3 < 0) throw NativeContractException("Invalid base64 char")
			if (pad2 && !pad3) throw NativeContractException("Invalid base64 padding")
			if ((pad2 || pad3) && i + 4 != input.length) throw NativeContractException("Invalid base64 padding position")
			val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
			output.write((triple ushr 16) and 0xFF)
			if (!pad2) output.write((triple ushr 8) and 0xFF)
			if (!pad3) output.write(triple and 0xFF)
			i += 4
		}
		return output.toByteArray()
	}

	private fun base64Value(ch: Char): Int = when (ch) {
		in 'A'..'Z' -> ch - 'A'
		in 'a'..'z' -> ch - 'a' + 26
		in '0'..'9' -> ch - '0' + 52
		'+' -> 62
		'/' -> 63
		else -> -1
	}

	private fun parseSettingsDocument(value: JSONObject): RawSettingsDocument {
		val writable = value.opt("writable") as? Boolean
			?: throw NativeContractException("Host settings missing writable")
		val rawNamespaces = value.optJSONArray("namespaces")
			?: throw NativeContractException("Host settings missing namespaces")
		if (rawNamespaces.length() > MAX_SETTINGS_NAMESPACES) {
			throw NativeContractException("Too many Host settings namespaces")
		}
		val namespaces = ArrayList<RawSettingsNamespace>(rawNamespaces.length())
		val ids = HashSet<String>()
		for (index in 0 until rawNamespaces.length()) {
			val raw = rawNamespaces.optJSONObject(index) ?: continue
			val ns = boundedString(raw, "ns", MAX_ID) ?: continue
			val revision = safeLong(raw.opt("revision"))?.takeIf { it >= 0L } ?: continue
			val autoGenerate = raw.opt("autoGenerate") as? Boolean ?: continue
			val schema = raw.optJSONObject("schema") ?: continue
			val valueObj = raw.optJSONObject("value") ?: continue
			val rawSecrets = raw.optJSONArray("secrets") ?: continue
			if (!sessionIdPattern.matches(ns) || !ids.add(ns) ||
				rawSecrets.length() > MAX_SETTINGS_SECRETS
			) {
				continue
			}
			val secrets = ArrayList<RawSettingsSecret>(rawSecrets.length())
			var valid = true
			for (sIdx in 0 until rawSecrets.length()) {
				val rawSecret = rawSecrets.optJSONObject(sIdx)
				val setFlag = rawSecret?.opt("set") as? Boolean
				val path = rawSecret?.optJSONArray("path")?.let { parseSettingsPath(it, allowEmpty = true) }
				if (setFlag == null || path == null) {
					valid = false
					break
				}
				secrets += RawSettingsSecret(path, setFlag)
			}
			if (!valid) continue
			namespaces += RawSettingsNamespace(
				ns = ns,
				autoGenerate = autoGenerate,
				schema = schema,
				value = valueObj,
				userPresent = raw.has("user") && !raw.isNull("user"),
				user = if (raw.has("user") && !raw.isNull("user")) raw.opt("user") else null,
				revision = revision,
				secrets = secrets,
			)
		}
		return RawSettingsDocument(writable, namespaces)
	}

	private fun buildSettingsDetail(ns: RawSettingsNamespace, hostWritable: Boolean): NativeHostSettingsDetail {
		val refs = ns.schema.optJSONObject("refs")
		fun resolve(ref: Any?): JSONObject? {
			if (ref == null || refs == null) return null
			val key = ref.toString()
			if (key.isEmpty() || key.length > 32) return null
			val node = refs.optJSONObject(key) ?: return null
			return if (node.opt("type") is String) node else null
		}
		val secretMap = HashMap<String, Boolean>(ns.secrets.size)
		for (secret in ns.secrets) secretMap[nativeHostSettingsPathKey(secret.path)] = secret.set

		val fields = ArrayList<NativeHostSettingField>()
		var truncated = false
		var textLength = 0
		var exhausted = false
		fun addField(field: NativeHostSettingField) {
			if (exhausted) return
			val cost = field.label.length + (field.description?.length ?: 0) + (field.valueJson?.length ?: 0) + 64
			if (fields.size >= MAX_SETTINGS_FIELDS || textLength + cost > MAX_SETTINGS_DETAIL_TEXT) {
				truncated = true
				exhausted = true
				return
			}
			fields += field
			textLength += cost
		}
		fun visit(ref: Any?, path: List<String>, depth: Int) {
			if (exhausted) return
			if (fields.size >= MAX_SETTINGS_FIELDS || depth > MAX_SETTINGS_DEPTH || path.size > MAX_SETTINGS_PATH_SEGMENTS) {
				truncated = true
				return
			}
			val node = resolve(ref)
			val overridden = pathPresent(ns.user, path)
			if (node == null) {
				addField(NativeHostSettingField(path, path.lastOrNull() ?: ns.ns, null, "unsupported", null, emptyList(), null, overridden))
				return
			}
			val secretState = secretMap[nativeHostSettingsPathKey(path)]
			val meta = node.optJSONObject("meta")
			if (secretState != null || meta?.optString("role") == "secret") {
				addField(NativeHostSettingField(path, path.lastOrNull() ?: ns.ns, null, "secret", null, emptyList(), secretState, overridden))
				return
			}
			if (node.optString("type") == "object") {
				val dict = node.optJSONObject("dict")
				if (dict == null || dict.length() == 0) {
					addField(NativeHostSettingField(path, path.lastOrNull() ?: ns.ns, null, "unsupported", null, emptyList(), null, overridden))
					return
				}
				val keys = dict.keys()
				while (keys.hasNext()) {
					val childKey = keys.next()
					if (childKey.isEmpty() || childKey.length > MAX_SETTINGS_PATH_SEGMENT || childKey.contains('\u0000')) {
						truncated = true
						continue
					}
					visit(dict.opt(childKey), path + childKey, depth + 1)
				}
				return
			}
			val label = meta?.let { boundedString(it, "title", MAX_TITLE) } ?: path.lastOrNull() ?: ns.ns
			val description = meta?.let { boundedString(it, "description", MAX_SETTINGS_DESCRIPTION) }
			val current = valueAtPath(ns.value, path)
			when (node.optString("type")) {
				"boolean" -> if (current == null || current is Boolean) {
					addField(NativeHostSettingField(path, label, description, "boolean", toJsonScalar(current), emptyList(), null, overridden))
					return
				}
				"number" -> if (current == null || (current is Number && current.toDouble().isFinite())) {
					addField(NativeHostSettingField(path, label, description, "number", toJsonScalar(current), emptyList(), null, overridden))
					return
				}
				"string" -> if (current == null || (current is String && current.length <= MAX_SETTINGS_VALUE)) {
					addField(NativeHostSettingField(path, label, description, "string", toJsonScalar(current), emptyList(), null, overridden))
					return
				}
				"union" -> {
					val list = node.optJSONArray("list")
					if (list != null && list.length() in 1..MAX_SETTINGS_OPTIONS) {
						val options = ArrayList<NativeHostSettingOption>()
						val seen = HashSet<String>()
						var valid = true
						for (idx in 0 until list.length()) {
							val item = resolve(list.opt(idx))
							val optionValue = if (item?.optString("type") == "const") item.opt("value") as? String else null
							if (optionValue.isNullOrEmpty() || optionValue.length > MAX_SETTINGS_VALUE || !seen.add(optionValue)) {
								valid = false
								break
							}
							options += NativeHostSettingOption(optionValue, optionValue)
						}
						if (valid && (current == null || (current is String && current in seen))) {
							addField(NativeHostSettingField(path, label, description, "enum", toJsonScalar(current), options, null, overridden))
							return
						}
					}
				}
			}
			addField(NativeHostSettingField(path, label, description, "unsupported", null, emptyList(), null, overridden))
		}
		visit(ns.schema.opt("uid"), emptyList(), 0)
		return NativeHostSettingsDetail(
			ns = ns.ns,
			revision = ns.revision,
			hostWritable = hostWritable,
			mutationsEnabled = hostWritable,
			fields = fields,
			truncated = truncated,
		)
	}

	private fun parseSettingsPath(array: JSONArray, allowEmpty: Boolean): List<String>? {
		if ((!allowEmpty && array.length() == 0) || array.length() > MAX_SETTINGS_PATH_SEGMENTS) return null
		val out = ArrayList<String>(array.length())
		for (idx in 0 until array.length()) {
			val seg = array.opt(idx) as? String ?: return null
			if (seg.isEmpty() || seg.length > MAX_SETTINGS_PATH_SEGMENT || seg.contains('\u0000')) return null
			out += seg
		}
		return out
	}

	private fun pathPresent(root: Any?, path: List<String>): Boolean {
		var cur: Any? = root ?: return false
		for (seg in path) {
			if (cur !is JSONObject || !cur.has(seg)) return false
			cur = cur.opt(seg)
		}
		return true
	}

	private fun valueAtPath(root: Any?, path: List<String>): Any? {
		var cur: Any? = root ?: return null
		for (seg in path) {
			if (cur !is JSONObject || !cur.has(seg)) return null
			cur = cur.opt(seg)
		}
		return if (cur == null || cur === JSONObject.NULL) null else cur
	}

	private fun toJsonScalar(value: Any?): String = when (value) {
		null, JSONObject.NULL -> "null"
		is String -> JSONObject.quote(value)
		is Boolean -> value.toString()
		is Number -> JSONObject.numberToString(value)
		else -> "null"
	}

	private fun extractMultipartBoundary(contentType: String): String? {
		val semi = contentType.indexOf(';')
		if (semi < 0) return null
		val mediaType = contentType.substring(0, semi).trim().lowercase(Locale.US)
		if (mediaType != "multipart/form-data") return null
		val params = contentType.substring(semi + 1).split(';')
		for (param in params) {
			val eq = param.indexOf('=')
			if (eq <= 0) continue
			val key = param.substring(0, eq).trim().lowercase(Locale.US)
			if (key == "boundary") {
				return param.substring(eq + 1).trim().removeSurrounding("\"").takeIf { it.isNotEmpty() && it.length <= 200 }
			}
		}
		return null
	}

	private fun splitMultipartParts(body: ByteArray, boundary: String): MutableMap<String, ByteArray> {
		val delimiter = "--$boundary".toByteArray(Charsets.ISO_8859_1)
		val headerSep = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
		val map = LinkedHashMap<String, ByteArray>()
		var cursor = indexOfBytes(body, delimiter, 0)
		while (cursor >= 0) {
			val afterDelim = cursor + delimiter.size
			if (afterDelim + 1 < body.size && body[afterDelim] == '-'.code.toByte() && body[afterDelim + 1] == '-'.code.toByte()) {
				break
			}
			val partStart = when {
				afterDelim + 1 < body.size && body[afterDelim] == '\r'.code.toByte() && body[afterDelim + 1] == '\n'.code.toByte() -> afterDelim + 2
				afterDelim < body.size && body[afterDelim] == '\n'.code.toByte() -> afterDelim + 1
				else -> break
			}
			val nextDelim = indexOfBytes(body, delimiter, partStart)
			if (nextDelim < 0) break
			var partEnd = nextDelim
			if (partEnd >= 2 && body[partEnd - 2] == '\r'.code.toByte() && body[partEnd - 1] == '\n'.code.toByte()) {
				partEnd -= 2
			} else if (partEnd >= 1 && body[partEnd - 1] == '\n'.code.toByte()) {
				partEnd -= 1
			}
			val sepIdx = indexOfBytes(body, headerSep, partStart, partEnd)
			val altSep = "\n\n".toByteArray(Charsets.ISO_8859_1)
			val actualSep = if (sepIdx >= 0) sepIdx to 4 else indexOfBytes(body, altSep, partStart, partEnd) to 2
			if (actualSep.first >= 0) {
				val headersStr = String(body, partStart, actualSep.first - partStart, Charsets.UTF_8)
				val contentStart = actualSep.first + actualSep.second
				val partName = Regex("""name="([^"]+)"""").find(headersStr)?.groupValues?.get(1)
				if (partName != null) {
					if (map.containsKey(partName)) throw NativeContractException("Duplicate multipart field")
					map[partName] = body.copyOfRange(contentStart, partEnd)
				}
			}
			cursor = nextDelim
		}
		return map
	}

	private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int, to: Int = haystack.size): Int {
		if (needle.isEmpty()) return from
		val last = to - needle.size
		var i = from
		while (i <= last) {
			var matched = true
			for (j in needle.indices) {
				if (haystack[i + j] != needle[j]) {
					matched = false
					break
				}
			}
			if (matched) return i
			i++
		}
		return -1
	}

	private fun workspaceChildPath(parent: String, name: String): String {
		if (parent.endsWith('/') || parent.endsWith('\\')) return parent + name
		val sep = if (parent.contains('\\') && !parent.contains('/')) '\\' else '/'
		return parent + sep + name
	}

	private fun sha256Hex(bytes: ByteArray): String {
		val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
		val out = StringBuilder(64)
		for (b in digest) out.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
		return out.toString()
	}

	private fun parseDirectoryEntries(
		array: JSONArray,
		limit: Int,
		defaultHidden: Boolean?,
	): List<NativeDirectoryEntry> {
		val count = array.length().coerceAtMost(limit)
		val out = ArrayList<NativeDirectoryEntry>(count)
		for (index in 0 until count) {
			val raw = array.optJSONObject(index) ?: continue
			val name = boundedString(raw, "name", MAX_TITLE) ?: continue
			val path = boundedString(raw, "path", MAX_CWD) ?: continue
			val hidden = (raw.opt("hidden") as? Boolean) ?: defaultHidden ?: continue
			out += NativeDirectoryEntry(name = name, path = path, hidden = hidden)
		}
		return out
	}

	private fun mapStreamError(rawCode: String): MuxDispatch.FatalError = when (rawCode) {
		"session/not-found" -> MuxDispatch.FatalError("not-found", "Session not found")
		"gateway/service-unavailable" -> MuxDispatch.FatalError("upstream-rpc-unavailable", "Host stream unavailable")
		"unauthorized", "unauthenticated" -> MuxDispatch.FatalError("upstream-unauthorized", "Host sign-in required")
		else -> MuxDispatch.FatalError("upstream-rpc-error", rawCode.ifBlank { "Stream error" })
	}

	private fun mapApprovalRequest(value: JSONObject, sessionId: String, clientId: String): NativeApprovalRequest? {
		val eventId = boundedString(value, "eventId", MAX_ID) ?: return null
		val req = value.optJSONObject("request") ?: return null
		val toolName = boundedString(req, "toolName", MAX_TITLE) ?: return null
		return NativeApprovalRequest(
			sessionId = sessionId,
			clientId = clientId,
			eventId = eventId,
			toolName = toolName,
			callId = boundedString(req, "callId", MAX_ID),
			reason = boundedString(req, "reason", MAX_CWD),
		)
	}

	private fun mapQuestionRequest(value: JSONObject, sessionId: String, clientId: String): NativeQuestionRequest? {
		val eventId = boundedString(value, "eventId", MAX_ID) ?: return null
		val req = value.optJSONObject("request") ?: return null
		val rawQuestions = req.optJSONArray("questions") ?: return null
		if (rawQuestions.length() == 0 || rawQuestions.length() > MAX_QUESTIONS) return null
		val items = ArrayList<NativeQuestionItem>(rawQuestions.length())
		val ids = HashSet<String>()
		for (index in 0 until rawQuestions.length()) {
			val raw = rawQuestions.optJSONObject(index) ?: return null
			val id = boundedString(raw, "id", MAX_ID) ?: return null
			val question = boundedString(raw, "question", MAX_QUESTION_TEXT) ?: return null
			if (!ids.add(id)) return null
			val detail = boundedString(raw, "detail", MAX_QUESTION_DETAIL)
			val header = boundedString(raw, "header", MAX_TITLE)
			val rawOptions = raw.optJSONArray("options") ?: JSONArray()
			if (rawOptions.length() > MAX_QUESTION_OPTIONS) return null
			val options = ArrayList<NativeQuestionOption>(rawOptions.length())
			val labels = HashSet<String>()
			for (optIdx in 0 until rawOptions.length()) {
				val rawOpt = rawOptions.optJSONObject(optIdx) ?: return null
				val label = boundedString(rawOpt, "label", MAX_QUESTION_OPTION) ?: return null
				if (!labels.add(label)) return null
				options += NativeQuestionOption(label, boundedString(rawOpt, "description", MAX_QUESTION_TEXT))
			}
			val intent = raw.optJSONObject("intent")
			var approve: String? = null
			var callId: String? = null
			if (intent != null && intent.optString("kind") == "plan-review") {
				val candidate = boundedString(intent, "approve", MAX_QUESTION_OPTION)
				if (candidate != null && candidate in labels) {
					approve = candidate
					callId = boundedString(intent, "callId", MAX_ID)
				}
			}
			items += NativeQuestionItem(
				id = id,
				question = question,
				detail = detail,
				header = header,
				multiSelect = raw.optBoolean("multiSelect", false),
				options = options,
				planReviewApprove = approve,
				planReviewCallId = callId,
			)
		}
		return NativeQuestionRequest(sessionId, clientId, eventId, items)
	}

	private fun putToolCallMeta(out: MutableMap<String, ToolCallMeta>, id: String, name: String, arguments: String) {
		if (out.size >= MAX_TOOL_CALL_META && !out.containsKey(id)) {
			val oldest = out.keys.firstOrNull()
			if (oldest != null) out.remove(oldest)
		}
		out[id] = ToolCallMeta(name = name, arguments = arguments.take(MAX_ENTRY_TEXT))
	}

	/**
	 * Extracts tool call name and arguments from both DSH 0.4 `assistant/message` `tool-call`
	 * content blocks and legacy/direct `tool/call` records (regardless of `surfaceOp`).
	 */
	private fun collectToolCallMeta(record: JSONObject, out: MutableMap<String, ToolCallMeta>) {
		if (record.optString("type") != "event") return
		val event = record.optJSONObject("event") ?: return
		val data = event.optJSONObject("data") ?: return
		when (event.optString("type")) {
			"tool/call" -> {
				val callId = boundedString(data, "callId", MAX_ID) ?: return
				val toolName = boundedString(data, "name", MAX_TITLE) ?: return
				val args = data.opt("arguments") as? String ?: return
				putToolCallMeta(out, callId, toolName, args)
			}
			"assistant/message" -> {
				val content = data.optJSONObject("message")?.optJSONArray("content") ?: return
				for (index in 0 until content.length()) {
					val block = content.optJSONObject(index) ?: continue
					if (block.optString("type") != "tool-call") continue
					val callId = boundedString(block, "id", MAX_ID) ?: continue
					val toolName = boundedString(block, "name", MAX_TITLE) ?: continue
					val args = block.opt("arguments") as? String ?: ""
					putToolCallMeta(out, callId, toolName, args)
				}
			}
		}
	}

	private fun mapTimelineRecord(
		raw: JSONObject,
		allowReplace: Boolean,
		toolCallMeta: Map<String, ToolCallMeta> = emptyMap(),
	): NativeTimelineMessage? {
		if (raw.optString("type") != "event") return null
		val event = raw.optJSONObject("event") ?: return null
		val evType = event.optString("type")
		val surfaceOp = event.opt("surfaceOp")
		val isAppend = surfaceOp == "append"
		val isReplace = surfaceOp is JSONObject &&
			surfaceOp.optString("op") == "replace" &&
			safeLong(surfaceOp.opt("startSeq"))?.let { it >= 0L } == true &&
			safeLong(surfaceOp.opt("endSeq"))?.let { it >= 0L } == true
		// DSH 0.4 live `tool/call` records may omit `surfaceOp` while still running.
		if (evType != "tool/call" && !isAppend && !(allowReplace && isReplace)) return null
		val seq = safeLong(event.opt("seq"))?.takeIf { it >= 0L } ?: return null
		val time = safeLong(event.opt("time"))?.takeIf { it >= 0L } ?: return null
		val data = event.optJSONObject("data") ?: return null
		if (evType == "tool/call") {
			val callId = boundedString(data, "callId", MAX_ID) ?: return null
			val toolName = boundedString(data, "name", MAX_TITLE) ?: return null
			val args = data.opt("arguments") as? String ?: return null
			return NativeTimelineMessage(
				id = callId,
				seq = seq,
				role = "tool",
				timestamp = time,
				status = "running",
				text = "",
				textTruncated = false,
				toolName = toolName,
				callId = callId,
				arguments = args,
			)
		}
		val message = if (evType == "user/message") data else data.optJSONObject("message") ?: return null
		val id = boundedString(message, "id", MAX_ID) ?: return null
		val content = message.optJSONArray("content") ?: return null
		when (evType) {
			"tool/result" -> {
				val source = message.optJSONObject("source") ?: return null
				val callId = boundedString(message, "toolCallId", MAX_ID) ?: return null
				if (message.optString("role") != "tool" || source.optString("kind") != "tool" || source.optString("callId") != callId) {
					return null
				}
				val isError = message.optBoolean("isError", false)
				val callMeta = toolCallMeta[callId]
				return NativeTimelineMessage(
					id = id,
					seq = seq,
					role = "tool",
					timestamp = time,
					status = if (isError) "error" else "completed",
					text = textBlocks(content, null),
					textTruncated = false,
					toolName = callMeta?.name,
					callId = callId,
					arguments = callMeta?.arguments,
					resultIsError = isError,
					attachments = attachmentBlocks(content),
				)
			}
			"user/message" -> {
				val source = message.optJSONObject("source") ?: return null
				if (message.optString("role") != "user" || source.optString("kind") != "user") return null
				val rpcId = boundedString(source, "rpcId", 36)?.takeIf { requestIdPattern.matches(it) }
				return NativeTimelineMessage(
					id = id,
					seq = seq,
					role = "user",
					timestamp = time,
					status = "completed",
					text = textBlocks(content, null),
					textTruncated = false,
					requestId = rpcId,
					attachments = attachmentBlocks(content),
				)
			}
			"assistant/message" -> {
				val source = message.optJSONObject("source") ?: return null
				if (message.optString("role") != "assistant" || source.optString("kind") != "model") return null
				val text = textBlocks(content, null)
				val reasoning = reasoningBlocks(content).takeIf { it.isNotEmpty() }
				val attachments = attachmentBlocks(content)
				// Skip pure tool-call wrapper assistant messages so no empty bubble renders between tool rows.
				if (text.isBlank() && reasoning == null && attachments.isEmpty() && !data.optBoolean("interrupted", false)) {
					return null
				}
				return NativeTimelineMessage(
					id = id,
					seq = seq,
					role = "assistant",
					timestamp = time,
					status = if (data.optBoolean("interrupted", false)) "interrupted" else "completed",
					turnNumber = safeLong(data.opt("turn"))?.takeIf { it in 1..Int.MAX_VALUE }?.toInt(),
					text = text,
					textTruncated = false,
					reasoning = reasoning,
					attachments = attachments,
				)
			}
			"system/message" -> {
				if (message.optString("role") != "system") return null
				val notices = systemNoticeIndices(message) ?: return null
				return NativeTimelineMessage(
					id = id,
					seq = seq,
					role = "system",
					timestamp = time,
					status = "completed",
					text = textBlocks(content, notices),
					textTruncated = false,
				)
			}
			else -> return null
		}
	}

	private fun boundTimelineEntry(entry: NativeTimelineMessage, textLimit: Int = MAX_ENTRY_TEXT): NativeTimelineMessage {
		val text = textPrefix(entry.text, textLimit)
		val reasoning = entry.reasoning?.let { textPrefix(it, MAX_ENTRY_TEXT) }
		val args = entry.arguments?.let { textPrefix(it, MAX_ENTRY_TEXT) }
		return entry.copy(
			text = text,
			textTruncated = text.length != entry.text.length,
			reasoning = reasoning,
			reasoningTruncated = reasoning != null && reasoning.length != entry.reasoning.length,
			arguments = args,
			argumentsTruncated = args != null && args.length != entry.arguments.length,
		)
	}

	private fun textPrefix(value: String, maxLength: Int): String {
		if (value.length <= maxLength) return value
		var end = maxLength
		if (end > 0 && value[end - 1].isHighSurrogate()) end -= 1
		return value.substring(0, end)
	}

	private fun textBlocks(content: JSONArray, selectedIndices: Set<Int>?): String {
		val sb = StringBuilder()
		for (index in 0 until content.length()) {
			if (selectedIndices != null && index !in selectedIndices) continue
			val block = content.optJSONObject(index) ?: continue
			if (block.optString("type") == "text") {
				val text = block.opt("text") as? String ?: continue
				if (sb.isNotEmpty()) sb.append('\n')
				sb.append(text)
			}
		}
		return sb.toString()
	}

	private fun reasoningBlocks(content: JSONArray): String {
		val sb = StringBuilder()
		for (index in 0 until content.length()) {
			val block = content.optJSONObject(index) ?: continue
			if (block.optString("type") == "reasoning") {
				val text = block.opt("text") as? String ?: continue
				if (sb.isNotEmpty()) sb.append('\n')
				sb.append(text)
			}
		}
		return sb.toString()
	}

	private fun attachmentBlocks(content: JSONArray): List<NativeTimelineAttachment> {
		val out = ArrayList<NativeTimelineAttachment>()
		for (index in 0 until content.length()) {
			if (out.size >= MAX_ATTACHMENTS) break
			val block = content.optJSONObject(index) ?: continue
			val kind = block.optString("type")
			if (kind != "file" && kind != "image") continue
			val att = block.optJSONObject("attachment") ?: continue
			val attachmentId = boundedString(att, "attachmentId", MAX_ID) ?: continue
			val bytes = safeLong(att.opt("bytes"))?.takeIf { it >= 0L } ?: continue
			if (kind == "file") {
				val name = boundedString(att, "name", MAX_ATTACHMENT_NAME) ?: continue
				out += NativeTimelineAttachment(kind = kind, attachmentId = attachmentId, name = name, bytes = bytes)
				continue
			}
			val mediaType = att.optString("mediaType")
			if (mediaType !in imageMediaTypes) continue
			val width = safeLong(att.opt("width"))?.takeIf { it >= 0L } ?: continue
			val height = safeLong(att.opt("height"))?.takeIf { it >= 0L } ?: continue
			out += NativeTimelineAttachment(
				kind = kind,
				attachmentId = attachmentId,
				name = boundedString(att, "name", MAX_ATTACHMENT_NAME),
				bytes = bytes,
				mediaType = mediaType,
				width = width,
				height = height,
			)
		}
		return out
	}

	private fun systemNoticeIndices(message: JSONObject): Set<Int>? {
		val source = message.optJSONObject("source") ?: return null
		if (source.optString("kind") != "system-prompt") return null
		val sections = source.optJSONArray("sections") ?: return null
		val out = HashSet<Int>()
		for (i in 0 until sections.length()) {
			val sec = sections.optJSONObject(i) ?: continue
			val notices = sec.optJSONArray("noticeIndex") ?: continue
			for (j in 0 until notices.length()) {
				val idx = safeLong(notices.opt(j))?.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt() ?: continue
				out += idx
			}
		}
		return out.takeIf { it.isNotEmpty() }
	}

	private fun boundedString(obj: JSONObject, key: String, maxLen: Int): String? {
		val v = obj.opt(key) as? String ?: return null
		return v.takeIf { it.isNotEmpty() && it.length <= maxLen }
	}

	private fun optionalBoolean(obj: JSONObject, key: String): Boolean? = obj.opt(key) as? Boolean

	private fun safeLong(raw: Any?): Long? {
		if (raw !is Number) return null
		val d = raw.toDouble()
		if (!d.isFinite()) return null
		val l = raw.toLong()
		if (d != l.toDouble()) return null
		return l.takeIf { it in -MAX_SAFE_INTEGER..MAX_SAFE_INTEGER }
	}

	private fun saturatingInc(value: Int): Int = minOf(MAX_DIAGNOSTIC_COUNT, value + 1)

	fun parseSessionProjections(raw: JSONObject): NativeSessionProjections {
		val values = raw.optJSONObject("values") ?: raw
		val title = boundedString(values, "title", MAX_TITLE)
		val agentPreset = boundedString(values, "agentPreset", MAX_TITLE)
		val agentPresetSelectable = when (val rawSel = values.opt("agentPresetSelectable")) {
			is String -> rawSel.takeIf { it in setOf("unrecorded", "recorded", "started") }
			is Boolean -> if (rawSel) "recorded" else "started"
			else -> null
		}
		val wd = values.optJSONObject("workingDirectory")
		val workingDirectory = wd?.let { boundedString(it, "cwd", MAX_CWD) }
			?: boundedString(values, "workingDirectory", MAX_CWD)
		val workingDirectoryHost = wd?.let { boundedString(it, "host", MAX_TITLE) }
			?: boundedString(values, "workingDirectoryHost", MAX_TITLE)
		val tokenUsage = values.optJSONObject("tokenUsage")?.let { u ->
			val uncached = safeLong(u.opt("uncachedInputTokens")) ?: safeLong(u.opt("inputTokens")) ?: 0L
			val output = safeLong(u.opt("outputTokens")) ?: 0L
			val cacheRead = safeLong(u.opt("cacheReadTokens")) ?: 0L
			val cacheWrite = safeLong(u.opt("cacheWriteTokens")) ?: 0L
			val total = safeLong(u.opt("totalTokens")) ?: (uncached + output + cacheRead + cacheWrite)
			NativeTokenUsageProjection(uncached, output, cacheRead, cacheWrite, total)
		}
		val sessionStats = values.optJSONObject("sessionStats")?.let { s ->
			NativeSessionStatsProjection(
				turns = safeLong(s.opt("turns"))?.toInt()?.coerceAtLeast(0) ?: 0,
				steps = safeLong(s.opt("steps"))?.toInt()?.coerceAtLeast(0) ?: 0,
				llmMs = safeLong(s.opt("llmMs"))?.coerceAtLeast(0L) ?: 0L,
				toolMs = safeLong(s.opt("toolMs"))?.coerceAtLeast(0L) ?: 0L,
				ttftMs = safeLong(s.opt("ttftMs"))?.coerceAtLeast(0L) ?: 0L,
				ttftSteps = safeLong(s.opt("ttftSteps"))?.toInt()?.coerceAtLeast(0) ?: 0,
				decodeMs = safeLong(s.opt("decodeMs"))?.coerceAtLeast(0L) ?: 0L,
				decodeTokens = safeLong(s.opt("decodeTokens"))?.coerceAtLeast(0L) ?: 0L,
			)
		}
		val contextPressure = values.optJSONObject("contextPressure")?.let { cp ->
			val used = safeLong(cp.opt("projectedTokens"))
				?: safeLong(cp.opt("pressureTokens"))
				?: safeLong(cp.opt("usedTokens"))
				?: safeLong(cp.opt("used"))
				?: 0L
			val limit = safeLong(cp.opt("contextWindow"))
				?: safeLong(cp.opt("limitTokens"))
				?: safeLong(cp.opt("maxTokens"))
				?: safeLong(cp.opt("window"))
				?: 0L
			val rawRatio = if (limit > 0L) {
				used.toDouble() / limit.toDouble()
			} else {
				(cp.opt("ratio") as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: 0.0
			}
			NativeContextPressureProjection(used.coerceAtLeast(0L), limit.coerceAtLeast(0L), rawRatio.coerceIn(0.0, 1.0))
		}
		val breakdownObj = values.optJSONObject("contextBreakdown")
		val breakdown = ArrayList<NativeContextBreakdownItem>()
		if (breakdownObj != null && (breakdownObj.has("systemTokens") || breakdownObj.has("toolsTokens") || breakdownObj.has("messageTokens"))) {
			val sysTokens = safeLong(breakdownObj.opt("systemTokens"))?.coerceAtLeast(0L) ?: 0L
			val toolsTokens = safeLong(breakdownObj.opt("toolsTokens"))?.coerceAtLeast(0L) ?: 0L
			val msgTokens = safeLong(breakdownObj.opt("messageTokens"))?.coerceAtLeast(0L) ?: 0L
			breakdown += NativeContextBreakdownItem("system", "系统提示词", sysTokens)
			breakdown += NativeContextBreakdownItem("tools", "工具定义", toolsTokens)
			breakdown += NativeContextBreakdownItem("messages", "对话消息", msgTokens)
		} else {
			val breakdownArr = breakdownObj?.optJSONArray("categories")
				?: values.optJSONArray("contextBreakdown")
			if (breakdownArr != null) {
				for (i in 0 until breakdownArr.length().coerceAtMost(32)) {
					val item = breakdownArr.optJSONObject(i) ?: continue
					val key = boundedString(item, "key", MAX_STATUS) ?: boundedString(item, "id", MAX_STATUS) ?: continue
					val label = boundedString(item, "label", MAX_TITLE) ?: key
					val tokens = safeLong(item.opt("tokens"))?.coerceAtLeast(0L) ?: 0L
					breakdown += NativeContextBreakdownItem(key, label, tokens)
				}
			}
		}
		val turnOutlineArr = values.optJSONArray("turnOutline")
		val turnOutline = ArrayList<NativeTurnOutlineEntry>()
		if (turnOutlineArr != null) {
			for (i in 0 until turnOutlineArr.length().coerceAtMost(500)) {
				val item = turnOutlineArr.optJSONObject(i) ?: continue
				val turn = safeLong(item.opt("turn"))?.toInt() ?: continue
				val seq = safeLong(item.opt("seq")) ?: continue
				turnOutline += NativeTurnOutlineEntry(
					turn = turn,
					seq = seq,
					prompt = item.optString("prompt").take(240),
					response = item.optString("response").take(480),
				)
			}
		}
		val todos = parseTodoArray(values.optJSONArray("todos"))
		val plan = values.optJSONObject("plan")?.let { p ->
			NativePlanProjection(active = p.optBoolean("active", false), pending = p.optBoolean("pending", false))
		}
		val subArr = values.optJSONObject("subagentCatalog")?.optJSONArray("items")
			?: values.optJSONArray("subagentCatalog")
		val subagents = ArrayList<NativeSubagentSummary>()
		if (subArr != null) {
			for (i in 0 until subArr.length().coerceAtMost(64)) {
				val item = subArr.optJSONObject(i) ?: continue
				val childId = boundedString(item, "childSessionId", MAX_ID) ?: boundedString(item, "sessionId", MAX_ID) ?: continue
				subagents += NativeSubagentSummary(
					childSessionId = childId,
					title = boundedString(item, "title", MAX_TITLE),
					running = item.optBoolean("running", false),
					mode = boundedString(item, "mode", MAX_STATUS),
				)
			}
		}
		val timelineProj = values.optJSONObject("timeline")?.let(::parseTimelineProjection)
		val hasAutoReview = values.has("autoReview") && !values.isNull("autoReview")
		val autoReviewMap = if (hasAutoReview) parseAutoReviewProjection(values.optJSONObject("autoReview")) else emptyMap()
		val hasInbox = values.has("inbox") && !values.isNull("inbox")
		val inboxItems = if (hasInbox) parseInboxProjection(values.optJSONObject("inbox")) else emptyList()
		val hasAdmitting = values.has("admitting") && !values.isNull("admitting")
		val admittingMessages = if (hasAdmitting) parseAdmittingProjection(values.optJSONObject("admitting")) else emptyList()
		return NativeSessionProjections(
			title = title,
			agentPreset = agentPreset,
			agentPresetSelectable = agentPresetSelectable,
			workingDirectory = workingDirectory,
			workingDirectoryHost = workingDirectoryHost,
			tokenUsage = tokenUsage,
			sessionStats = sessionStats,
			contextPressure = contextPressure,
			contextBreakdown = breakdown,
			turnOutline = turnOutline,
			todos = todos,
			plan = plan,
			subagents = subagents,
			timeline = timelineProj,
			autoReviewByCallId = autoReviewMap,
			hasAutoReviewProjection = hasAutoReview,
			inboxItems = inboxItems,
			hasInboxProjection = hasInbox,
			admittingMessages = admittingMessages,
			hasAdmittingProjection = hasAdmitting,
		)
	}

	fun parseAgentPresetRoster(raw: JSONObject): NativeAgentPresetRoster {
		val arr = raw.optJSONArray("presets") ?: JSONArray()
		val out = ArrayList<NativeAgentPresetOption>(arr.length().coerceAtMost(64))
		for (i in 0 until arr.length().coerceAtMost(64)) {
			val item = arr.optJSONObject(i) ?: continue
			val id = boundedString(item, "id", MAX_TITLE) ?: continue
			out += NativeAgentPresetOption(
				id = id,
				isDefault = item.optBoolean("isDefault", false),
				name = boundedString(item, "name", MAX_TITLE),
				description = boundedString(item, "description", MAX_CWD),
				broken = boundedString(item, "broken", MAX_CWD),
			)
		}
		return NativeAgentPresetRoster(
			presets = out,
			legacyEnabled = raw.optBoolean("legacyEnabled", false),
			legacyAvailable = raw.has("legacyEnabled") && !raw.isNull("legacyEnabled"),
		)
	}

	fun parseAutoReviewProjection(raw: JSONObject?): Map<String, NativeAutoReviewBadge> {
		val responses = raw?.optJSONArray("responses") ?: return emptyMap()
		val out = LinkedHashMap<String, NativeAutoReviewBadge>()
		fun riskZh(risk: String?): String = when (risk) {
			"low" -> "低风险"
			"medium" -> "中风险"
			"high" -> "高风险"
			else -> "风险未知"
		}
		for (i in 0 until responses.length().coerceAtMost(500)) {
			val resp = responses.optJSONObject(i) ?: continue
			val kind = resp.optString("kind")
			val calls = resp.optJSONArray("calls") ?: continue
			when (kind) {
				"exempt" -> {
					for (c in 0 until calls.length().coerceAtMost(64)) {
						val call = calls.optJSONObject(c) ?: continue
						val callId = boundedString(call, "callId", MAX_ID) ?: continue
						out[callId] = NativeAutoReviewBadge(
							decider = "safe-call",
							outcome = "allowed",
							summary = "已允许：安全操作",
						)
					}
				}
				"reviewed" -> {
					var anyDenied = false
					for (c in 0 until calls.length().coerceAtMost(64)) {
						val call = calls.optJSONObject(c) ?: continue
						if (call.optString("outcome") == "deny") {
							anyDenied = true
							break
						}
					}
					for (c in 0 until calls.length().coerceAtMost(64)) {
						val call = calls.optJSONObject(c) ?: continue
						val callId = boundedString(call, "callId", MAX_ID) ?: continue
						val outcome = call.optString("outcome")
						val risk = boundedString(call, "risk", MAX_STATUS)
						val approval = boundedString(call, "userApproval", MAX_STATUS)
						val badge = when {
							outcome == "deny" -> NativeAutoReviewBadge(
								decider = "reviewer",
								outcome = "rejected",
								risk = risk,
								markLabel = "已拒绝",
								summary = if (approval == "forbidden") "已拒绝：与指令冲突" else "已拒绝：${riskZh(risk)}",
							)
							anyDenied -> NativeAutoReviewBadge(
								decider = "reviewer",
								outcome = "stopped",
								risk = risk,
								markLabel = "已停止",
								summary = "已停止：另一个调用被拒绝",
							)
							else -> NativeAutoReviewBadge(
								decider = "reviewer",
								outcome = "allowed",
								risk = risk,
								summary = "已允许：${riskZh(risk)}",
							)
						}
						out[callId] = badge
					}
				}
				"failed" -> {
					val userDecision = boundedString(resp, "userDecision", MAX_STATUS)
					val attended = resp.optBoolean("attended", true)
					val badge = when {
						userDecision == "allowed" -> NativeAutoReviewBadge(
							decider = "user",
							outcome = "allowed",
							summary = "用户已允许",
						)
						userDecision == "rejected" -> NativeAutoReviewBadge(
							decider = "user",
							outcome = "rejected",
							markLabel = "已拒绝",
							summary = "用户已拒绝",
						)
						userDecision == "unavailable" || (userDecision == null && !attended) -> NativeAutoReviewBadge(
							decider = "nobody",
							outcome = "failed",
							markLabel = "失败",
							summary = "自动授权失败",
						)
						else -> NativeAutoReviewBadge(
							decider = "user",
							outcome = "failed",
							summary = "自动授权失败",
						)
					}
					for (c in 0 until calls.length().coerceAtMost(64)) {
						val call = calls.optJSONObject(c) ?: continue
						val callId = boundedString(call, "callId", MAX_ID) ?: continue
						out[callId] = badge
					}
				}
			}
		}
		return out
	}

	fun synthesizeAutoReviewFallback(meta: NativeToolResultMeta?): NativeAutoReviewBadge? = when (meta?.errorCode) {
		"AUTO_REVIEW_DENIED" -> NativeAutoReviewBadge(decider = "reviewer", outcome = "rejected", markLabel = "已拒绝", summary = "自动审查已拒绝")
		"AUTO_REVIEW_STOPPED" -> NativeAutoReviewBadge(decider = "reviewer", outcome = "stopped", markLabel = "已停止", summary = "已停止：另一个调用被拒绝")
		"AUTO_REVIEW_USER_REJECTED" -> NativeAutoReviewBadge(decider = "user", outcome = "rejected", markLabel = "已拒绝", summary = "用户已拒绝")
		"AUTO_REVIEW_FAILED" -> NativeAutoReviewBadge(decider = "nobody", outcome = "failed", markLabel = "失败", summary = "自动授权失败")
		else -> null
	}

	private fun parseInboxProjection(raw: JSONObject?): List<NativeQueuedMessageItem> {
		if (raw == null) return emptyList()
		val out = ArrayList<NativeQueuedMessageItem>()
		for (lane in listOf("next-step", "next-turn")) {
			val arr = raw.optJSONArray(lane) ?: continue
			for (i in 0 until arr.length().coerceAtMost(64)) {
				val msg = arr.optJSONObject(i) ?: continue
				val id = boundedString(msg, "id", MAX_ID) ?: continue
				val content = msg.optJSONArray("content") ?: JSONArray()
				var allText = true
				for (b in 0 until content.length()) {
					if (content.optJSONObject(b)?.optString("type") != "text") {
						allText = false
						break
					}
				}
				val text = textBlocks(content, null).take(MAX_ENTRY_TEXT)
				val attachments = attachmentBlocks(content)
				out += NativeQueuedMessageItem(
					id = id,
					lane = lane,
					text = text,
					hasNonText = !allText,
					attachments = attachments,
				)
			}
		}
		return out
	}

	private fun parseAdmittingProjection(raw: JSONObject?): List<NativeTimelineMessage> {
		val arr = raw?.optJSONArray("admitting") ?: return emptyList()
		val out = ArrayList<NativeTimelineMessage>(arr.length().coerceAtMost(32))
		for (i in 0 until arr.length().coerceAtMost(32)) {
			val msg = arr.optJSONObject(i) ?: continue
			val id = boundedString(msg, "id", MAX_ID) ?: continue
			val content = msg.optJSONArray("content") ?: JSONArray()
			val text = textBlocks(content, null).take(MAX_ENTRY_TEXT)
			val attachments = attachmentBlocks(content)
			val reqId = msg.optJSONObject("source")?.let { boundedString(it, "requestId", MAX_ID) }
				?: boundedString(msg, "requestId", MAX_ID)
			val ts = safeLong(msg.opt("timestamp")) ?: safeLong(msg.opt("time")) ?: 0L
			out += NativeTimelineMessage(
				id = id,
				seq = Long.MAX_VALUE - 1_000L + i,
				role = "user",
				timestamp = ts,
				status = "admitting",
				text = text,
				textTruncated = false,
				requestId = reqId,
				attachments = attachments,
			)
		}
		return out
	}

	fun parseAccountNotifications(raw: Any?, nowMs: Long = System.currentTimeMillis()): List<NativeAccountNotification> {
		val arr = when (raw) {
			is JSONObject -> raw.optJSONArray("notifications") ?: raw.optJSONArray("items")
			is JSONArray -> raw
			else -> null
		} ?: return emptyList()
		val out = ArrayList<NativeAccountNotification>(arr.length().coerceAtMost(20))
		for (i in 0 until arr.length().coerceAtMost(20)) {
			val item = arr.optJSONObject(i) ?: continue
			val id = boundedString(item, "id", MAX_ID) ?: continue
			val title = boundedString(item, "title", MAX_TITLE)
				?: boundedString(item, "message", MAX_TITLE)
				?: continue
			val displayUntil = boundedString(item, "displayUntil", MAX_TIMESTAMP)
			if (displayUntil != null) {
				val expiresMs = parseIsoTimestampMs(displayUntil)
				if (expiresMs != null && expiresMs <= nowMs) continue
			}
			val body = boundedString(item, "body", MAX_CWD)
				?: boundedString(item, "content", MAX_CWD)
				?: if (item.has("title")) boundedString(item, "message", MAX_CWD) else null
			val actions = ArrayList<NativeAccountNotificationAction>()
			val rawActions = item.optJSONArray("actions")
			if (rawActions != null) {
				for (a in 0 until rawActions.length().coerceAtMost(6)) {
					val act = rawActions.optJSONObject(a) ?: continue
					val label = boundedString(act, "label", MAX_TITLE) ?: continue
					val style = boundedString(act, "style", MAX_STATUS) ?: "outline"
					val targetType = act.optJSONObject("target")?.let { boundedString(it, "type", MAX_STATUS) } ?: "dismiss"
					actions += NativeAccountNotificationAction(label = label, style = style, targetType = targetType)
				}
			}
			out += NativeAccountNotification(
				id = id,
				title = title,
				body = body,
				displayUntil = displayUntil,
				actions = actions,
			)
		}
		return out
	}

	private fun parseIsoTimestampMs(iso: String): Long? {
		val normalized = iso.trim()
		if (normalized.isEmpty()) return null
		val patterns = listOf(
			"yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
			"yyyy-MM-dd'T'HH:mm:ssXXX",
			"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
			"yyyy-MM-dd'T'HH:mm:ss'Z'",
		)
		for (pattern in patterns) {
			val parsed = try {
				java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
					timeZone = java.util.TimeZone.getTimeZone("UTC")
				}.parse(normalized)?.time
			} catch (_: Exception) {
				null
			}
			if (parsed != null) return parsed
		}
		return null
	}

	fun parseMultipartOfficePdf(
		contentType: String,
		bodyBytes: ByteArray,
		expectedRpcId: String,
	): ByteArray? {
		val boundary = extractMultipartBoundary(contentType) ?: return null
		val parts = splitMultipartParts(bodyBytes, boundary)
		val metadataBytes = parts.remove("metadata") ?: return null
		val parsed = try {
			JSONObject(metadataBytes.toString(Charsets.UTF_8))
		} catch (_: JSONException) {
			return null
		}
		val result = parsed.optJSONObject("result")
		val attachments = parsed.optJSONArray("attachments")
		if (parsed.optString("type") != "server-response" ||
			parsed.optString("rpcId") != expectedRpcId ||
			result == null || result.optBoolean("ok", false) != true ||
			attachments == null || attachments.length() == 0
		) {
			return null
		}
		for (i in 0 until attachments.length()) {
			val att = attachments.optJSONObject(i) ?: continue
			if (att.optString("codec") != "bytes") continue
			val partName = att.optString("part").takeIf { it.isNotEmpty() } ?: continue
			val path = att.optJSONArray("path")
			val key = if (path != null && path.length() == 1) path.optString(0) else ""
			if (key == "pdf" || key == "data" || attachments.length() == 1) {
				parts[partName]?.takeIf { it.size >= 4 }?.let { return it }
			}
		}
		return null
	}

	private fun parseTimelineProjection(raw: JSONObject): NativeTimelineProjection {
		val treesArr = raw.optJSONArray("trees")
		val trees = ArrayList<NativeTimelineTaskTree>()
		if (treesArr != null) {
			for (i in 0 until treesArr.length().coerceAtMost(32)) {
				val tObj = treesArr.optJSONObject(i) ?: continue
				val id = boundedString(tObj, "id", MAX_ID) ?: continue
				val title = boundedString(tObj, "title", MAX_TITLE) ?: id
				val desc = tObj.optString("description").take(MAX_CWD)
				val tasksArr = tObj.optJSONArray("tasks")
				val tasks = ArrayList<NativeTimelineTask>()
				if (tasksArr != null) {
					for (j in 0 until tasksArr.length().coerceAtMost(200)) {
						val task = tasksArr.optJSONObject(j) ?: continue
						val taskId = boundedString(task, "id", MAX_ID) ?: continue
						val taskTitle = boundedString(task, "title", MAX_TITLE) ?: taskId
						val doneArr = task.optJSONArray("done")
						val doneUnits = doneArr?.optDouble(0, 0.0)?.takeIf { it.isFinite() } ?: 0.0
						val totalUnits = doneArr?.optDouble(1, 1.0)?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
						tasks += NativeTimelineTask(
							id = taskId,
							parent = if (task.isNull("parent")) null else boundedString(task, "parent", MAX_ID),
							title = taskTitle,
							description = task.optString("description").take(MAX_CWD),
							status = boundedString(task, "status", MAX_STATUS) ?: "pending",
							doneUnits = doneUnits,
							totalUnits = totalUnits,
							timeShare = task.optDouble("timeShare", 1.0).takeIf { it.isFinite() && it > 0.0 } ?: 1.0,
							note = task.optString("note").take(MAX_CWD),
						)
					}
				}
				trees += NativeTimelineTaskTree(id, title, desc, tasks)
			}
		}
		val reportsArr = raw.optJSONArray("reports")
		val reports = ArrayList<NativeTimelineReport>()
		if (reportsArr != null) {
			for (i in 0 until reportsArr.length().coerceAtMost(100)) {
				val rObj = reportsArr.optJSONObject(i) ?: continue
				val id = boundedString(rObj, "id", MAX_ID) ?: continue
				val summary = rObj.optJSONObject("summary")
				reports += NativeTimelineReport(
					id = id,
					level = safeLong(rObj.opt("level"))?.toInt() ?: 0,
					startMs = safeLong(rObj.opt("start")) ?: 0L,
					endMs = safeLong(rObj.opt("end")) ?: 0L,
					source = boundedString(rObj, "source", MAX_STATUS) ?: "model",
					toolCount = safeLong(rObj.opt("toolCount"))?.toInt() ?: 0,
					progressItems = parseStringArray(summary?.optJSONArray("progress"), 8),
					uncertainties = parseStringArray(summary?.optJSONArray("uncertainties"), 8),
					userActions = parseStringArray(summary?.optJSONArray("userActions"), 8),
				)
			}
		}
		val activeTreeId = if (raw.isNull("activeTreeId")) null else boundedString(raw, "activeTreeId", MAX_ID)
		val error = if (raw.isNull("error")) null else boundedString(raw, "error", MAX_CWD)
		return NativeTimelineProjection(trees, activeTreeId, reports, error)
	}

	private fun parseTodoArray(array: JSONArray?): List<NativeTodoItem> {
		if (array == null) return emptyList()
		val out = ArrayList<NativeTodoItem>(array.length().coerceAtMost(100))
		for (i in 0 until array.length().coerceAtMost(100)) {
			val item = array.optJSONObject(i) ?: continue
			val content = boundedString(item, "content", MAX_CWD) ?: boundedString(item, "title", MAX_CWD) ?: continue
			val status = boundedString(item, "status", MAX_STATUS) ?: "pending"
			out += NativeTodoItem(content = content, status = status)
		}
		return out
	}

	private fun parseAssistantStreamBaseline(raw: JSONObject): NativeStreamingDraft? {
		val active = raw.optJSONObject("activeAttempt") ?: return null
		val attemptId = boundedString(active, "attemptId", MAX_ID) ?: return null
		val startedAfterSeq = safeLong(active.opt("startedAfterSeq")) ?: -1L
		val turn = safeLong(active.opt("turn"))?.toInt() ?: 0
		val step = safeLong(active.opt("step"))?.toInt() ?: 0
		val textSb = StringBuilder()
		val reasoningSb = StringBuilder()
		val toolNames = LinkedHashSet<String>()
		val stream = active.optJSONArray("stream")
		if (stream != null) {
			for (i in 0 until stream.length().coerceAtMost(500)) {
				val rec = stream.optJSONObject(i) ?: continue
				when (rec.optString("type")) {
					"text-chunks" -> {
						val texts = rec.optJSONArray("texts") ?: continue
						for (j in 0 until texts.length()) textSb.append(texts.optString(j))
					}
					"reasoning-chunks" -> {
						val texts = rec.optJSONArray("texts") ?: continue
						for (j in 0 until texts.length()) reasoningSb.append(texts.optString(j))
					}
					"tool-call-chunks" -> {
						boundedString(rec, "name", MAX_TITLE)?.let { toolNames += it }
					}
					"chunk" -> {
						val chunk = rec.optJSONObject("chunk") ?: continue
						when (chunk.optString("type")) {
							"text-delta" -> textSb.append(chunk.optString("text"))
							"reasoning-delta" -> reasoningSb.append(chunk.optString("text"))
							"tool-call-delta" -> boundedString(chunk, "name", MAX_TITLE)?.let { toolNames += it }
						}
					}
				}
			}
		}
		return NativeStreamingDraft(
			attemptId = attemptId,
			startedAfterSeq = startedAfterSeq,
			turn = turn,
			step = step,
			text = textSb.toString().take(MAX_ENTRY_TEXT),
			reasoning = reasoningSb.toString().take(MAX_ENTRY_TEXT),
			toolCallNames = toolNames.toList(),
			active = true,
		)
	}

	private fun parseAssistantStreamFrame(sessionId: String, frame: JSONObject): NativeTimelineAssistantStreamEvent? {
		val kind = boundedString(frame, "type", MAX_STATUS) ?: return null
		val attemptId = boundedString(frame, "attemptId", MAX_ID) ?: return null
		return when (kind) {
			"start" -> NativeTimelineAssistantStreamEvent(
				sessionId = sessionId,
				kind = "start",
				attemptId = attemptId,
				startedAfterSeq = safeLong(frame.opt("startedAfterSeq")) ?: -1L,
				turn = safeLong(frame.opt("turn"))?.toInt() ?: 0,
				step = safeLong(frame.opt("step"))?.toInt() ?: 0,
			)
			"chunk" -> {
				val chunk = frame.optJSONObject("chunk") ?: return null
				when (chunk.optString("type")) {
					"text-delta" -> {
						val delta = chunk.opt("text") as? String ?: return null
						NativeTimelineAssistantStreamEvent(sessionId, "chunk", attemptId, textDelta = delta)
					}
					"reasoning-delta" -> {
						val delta = chunk.opt("text") as? String ?: return null
						NativeTimelineAssistantStreamEvent(sessionId, "chunk", attemptId, reasoningDelta = delta)
					}
					"tool-call-delta" -> {
						val name = boundedString(chunk, "name", MAX_TITLE) ?: return null
						NativeTimelineAssistantStreamEvent(sessionId, "chunk", attemptId, toolCallName = name)
					}
					else -> null
				}
			}
			"end" -> {
				val committedSeq = frame.optJSONObject("outcome")?.let { safeLong(it.opt("seq")) }
				NativeTimelineAssistantStreamEvent(sessionId, "end", attemptId, committedSeq = committedSeq)
			}
			else -> null
		}
	}

	private fun extractToolResultMetas(records: JSONArray): Map<String, NativeToolResultMeta> {
		val out = LinkedHashMap<String, NativeToolResultMeta>()
		for (index in 0 until records.length()) {
			val rec = records.optJSONObject(index) ?: continue
			if (rec.optString("type") != "event") continue
			val ev = rec.optJSONObject("event") ?: continue
			if (ev.optString("type") != "tool/result") continue
			val data = ev.optJSONObject("data") ?: continue
			val callId = data.optJSONObject("message")?.let { boundedString(it, "toolCallId", MAX_ID) } ?: continue
			val meta = parseToolResultMeta(data) ?: continue
			out[callId] = meta
		}
		return out
	}

	fun parseToolResultMeta(data: JSONObject): NativeToolResultMeta? {
		val meta = data.optJSONObject("meta")
		val errObj = data.optJSONObject("error")
		val errCode = errObj?.let { boundedString(it, "code", MAX_STATUS) }
		val errStr = (data.opt("error") as? String)?.takeIf { it.isNotBlank() }?.take(MAX_CWD)
			?: errObj?.let { boundedString(it, "message", MAX_CWD) }
		if (meta == null && errStr == null && errCode == null) return null
		val diffs = ArrayList<NativeToolDiffHunk>()
		val rawDiffs = meta?.optJSONArray("diffs")
		if (rawDiffs != null) {
			for (i in 0 until rawDiffs.length().coerceAtMost(32)) {
				val d = rawDiffs.optJSONObject(i) ?: continue
				val path = boundedString(d, "path", MAX_CWD) ?: continue
				val oldText = (d.opt("oldText") as? String)?.take(MAX_ENTRY_TEXT)
				val newText = (d.opt("newText") as? String)?.take(MAX_ENTRY_TEXT)
				diffs += NativeToolDiffHunk(path, oldText, newText)
			}
		}
		val files = ArrayList<String>()
		val rawFiles = meta?.optJSONArray("files") ?: meta?.optJSONArray("paths")
		if (rawFiles != null) {
			for (i in 0 until rawFiles.length().coerceAtMost(200)) {
				val item = rawFiles.opt(i)
				val p = when (item) {
					is String -> item.takeIf { it.isNotBlank() }?.take(MAX_CWD)
					is JSONObject -> boundedString(item, "path", MAX_CWD)
					else -> null
				}
				if (p != null) files += p
			}
		}
		val sources = ArrayList<NativeToolWebSource>()
		val rawSources = meta?.optJSONArray("sources") ?: meta?.optJSONArray("results")
		if (rawSources != null) {
			for (i in 0 until rawSources.length().coerceAtMost(50)) {
				val s = rawSources.optJSONObject(i) ?: continue
				val url = boundedString(s, "url", MAX_CWD) ?: continue
				sources += NativeToolWebSource(title = boundedString(s, "title", MAX_TITLE), url = url)
			}
		}
		return NativeToolResultMeta(
			diffs = diffs,
			lines = meta?.let { safeLong(it.opt("lines"))?.toInt() },
			totalLines = meta?.let { safeLong(it.opt("totalLines"))?.toInt() },
			files = files,
			sources = sources,
			answer = meta?.let { boundedString(it, "answer", MAX_ENTRY_TEXT) },
			statusCode = meta?.let { safeLong(it.opt("statusCode"))?.toInt() },
			cwd = meta?.let { boundedString(it, "cwd", MAX_CWD) },
			errorCode = errCode,
			errorMessage = errStr ?: meta?.let { boundedString(it, "error", MAX_CWD) },
			exitCode = meta?.let { safeLong(it.opt("exitCode"))?.toInt() },
			truncated = meta?.optBoolean("truncated", false) ?: false,
		)
	}

	private fun extractStreamUsage(stream: JSONArray?): JSONObject? {
		if (stream == null) return null
		for (i in stream.length() - 1 downTo 0) {
			val rec = stream.optJSONObject(i) ?: continue
			if (rec.optString("type") == "usage") {
				rec.optJSONObject("usage")?.let { return it }
			}
			val chunk = rec.optJSONObject("chunk")
			if (chunk?.optString("type") == "usage") {
				chunk.optJSONObject("usage")?.let { return it }
			}
		}
		return null
	}

	private fun deliveryMeta(data: JSONObject, seq: Long): NativeTurnEventMeta? {
		val turn = safeLong(data.opt("turn"))?.takeIf { it in 1..Int.MAX_VALUE }?.toInt() ?: return null
		if (boundedString(data, "callId", MAX_ID).isNullOrBlank()) return null
		val files = data.optJSONArray("files") ?: return null
		val byPath = linkedMapOf<String, NativeDelivery>()
		for (i in 0 until files.length().coerceAtMost(100)) {
			val file = files.optJSONObject(i) ?: continue
			val path = boundedString(file, "path", MAX_CWD)?.takeIf { it.isNotBlank() } ?: continue
			if (file.has("description") && file.opt("description") !is String) continue
			byPath[path] = NativeDelivery(path, boundedString(file, "description", 1024))
		}
		if (byPath.isEmpty()) return null
		return NativeTurnEventMeta(turn, seq, deliveries = byPath.values.toList())
	}

	private fun extractTurnMetas(records: JSONArray): List<NativeTurnEventMeta> {
		val byTurn = LinkedHashMap<Int, NativeTurnEventMeta>()
		val stepCountByTurn = HashMap<Int, Int>()
		val routesByTurn = HashMap<Int, LinkedHashSet<Pair<String, String>>>()
		val hasReasoningByTurn = HashMap<Int, Boolean>()
		for (index in 0 until records.length()) {
			val rec = records.optJSONObject(index) ?: continue
			if (rec.optString("type") != "event") continue
			val ev = rec.optJSONObject("event") ?: continue
			val seq = safeLong(ev.opt("seq")) ?: continue
			val time = safeLong(ev.opt("time"))
			val data = ev.optJSONObject("data") ?: continue
			when (ev.optString("type")) {
				"deliverables/presented" -> {
					val delivery = deliveryMeta(data, seq) ?: continue
					val prev = byTurn[delivery.turn]
					byTurn[delivery.turn] = prev?.copy(deliveries = prev.deliveries.mergeDeliveries(delivery.deliveries)) ?: delivery
				}
				"turn/start" -> {
					val turn = safeLong(data.opt("turn"))?.toInt() ?: byTurn.size + 1
					byTurn[turn] = NativeTurnEventMeta(turn = turn, seq = seq, startedAt = time, status = "running")
				}
				"assistant/message" -> {
					val turn = safeLong(data.opt("turn"))?.toInt() ?: byTurn.keys.lastOrNull() ?: continue
					val prev = byTurn[turn] ?: NativeTurnEventMeta(turn = turn, seq = seq)
					val usage = data.optJSONObject("usage") ?: extractStreamUsage(data.optJSONArray("stream"))
					val msgSrc = data.optJSONObject("message")?.optJSONObject("source")
					val provider = msgSrc?.let { boundedString(it, "provider", MAX_TITLE) }
					val model = msgSrc?.let { boundedString(it, "model", MAX_TITLE) }
					if (!provider.isNullOrBlank() && !model.isNullOrBlank()) {
						routesByTurn.getOrPut(turn) { LinkedHashSet() } += (provider to model)
					}
					if (usage != null) {
						val inp = safeLong(usage.opt("inputTokens"))?.coerceAtLeast(0L) ?: 0L
						val out = safeLong(usage.opt("outputTokens"))?.coerceAtLeast(0L) ?: 0L
						val cr = safeLong(usage.opt("cacheReadTokens"))?.coerceAtLeast(0L) ?: 0L
						val cw = safeLong(usage.opt("cacheWriteTokens"))?.coerceAtLeast(0L) ?: 0L
						val reas = if (usage.has("reasoningTokens") && !usage.isNull("reasoningTokens")) {
							safeLong(usage.opt("reasoningTokens"))?.coerceAtLeast(0L)
						} else null
						if (reas != null) hasReasoningByTurn[turn] = true
						val tot = safeLong(usage.opt("totalTokens"))?.coerceAtLeast(0L) ?: (inp + out + cr + cw)
						byTurn[turn] = prev.copy(
							inputTokens = prev.inputTokens + inp,
							outputTokens = prev.outputTokens + out,
							cacheReadTokens = prev.cacheReadTokens + cr,
							cacheWriteTokens = prev.cacheWriteTokens + cw,
							reasoningTokens = if (hasReasoningByTurn[turn] == true) (prev.reasoningTokens ?: 0L) + (reas ?: 0L) else null,
							totalTokens = prev.totalTokens + tot,
							routes = routesByTurn[turn]?.toList().orEmpty(),
						)
					}
				}
				"step/end" -> {
					val turn = safeLong(data.opt("turn"))?.toInt() ?: byTurn.keys.lastOrNull() ?: continue
					stepCountByTurn[turn] = (stepCountByTurn[turn] ?: 0) + 1
				}
				"turn/end" -> {
					val turn = safeLong(data.opt("turn"))?.toInt() ?: byTurn.keys.lastOrNull() ?: continue
					val prev = byTurn[turn] ?: NativeTurnEventMeta(turn = turn, seq = seq)
					val reason = data.optJSONObject("reason")
					val kind = reason?.optString("kind").orEmpty()
					val status = when (kind) {
						"error" -> "error"
						"cancelled", "aborted", "interrupted" -> "interrupted"
						else -> "completed"
					}
					val errCode = reason?.let { boundedString(it, "code", MAX_STATUS) }
						?: reason?.optJSONObject("error")?.let { boundedString(it, "code", MAX_STATUS) }
					val errMsg = reason?.let { boundedString(it, "message", MAX_CWD) }
						?: reason?.optJSONObject("error")?.let { boundedString(it, "message", MAX_CWD) }
					val retryable = reason?.optBoolean("retryable", false) ?: false
					byTurn[turn] = prev.copy(
						endedAt = time,
						status = status,
						errorCode = errCode,
						errorMessage = errMsg,
						retryable = retryable,
						stepCount = stepCountByTurn[turn] ?: prev.stepCount,
						routes = routesByTurn[turn]?.toList() ?: prev.routes,
					)
				}
			}
		}
		return byTurn.values.toList()
	}

	private fun mapTurnEvent(raw: JSONObject, sessionId: String): NativeTimelineTurnEvent? {
		if (raw.optString("type") != "event") return null
		val ev = raw.optJSONObject("event") ?: return null
		val seq = safeLong(ev.opt("seq")) ?: return null
		val time = safeLong(ev.opt("time"))
		val data = ev.optJSONObject("data") ?: return null
		return when (ev.optString("type")) {
			"deliverables/presented" -> deliveryMeta(data, seq)?.let { NativeTimelineTurnEvent(sessionId, "delivery", it) }
			"turn/start" -> {
				val turn = safeLong(data.opt("turn"))?.toInt() ?: 0
				NativeTimelineTurnEvent(sessionId, "start", NativeTurnEventMeta(turn = turn, seq = seq, startedAt = time, status = "running"))
			}
			"turn/end" -> {
				val turn = safeLong(data.opt("turn"))?.toInt() ?: 0
				val reason = data.optJSONObject("reason")
				val kind = reason?.optString("kind").orEmpty()
				val status = when (kind) {
					"error" -> "error"
					"cancelled", "aborted", "interrupted" -> "interrupted"
					else -> "completed"
				}
				val errCode = reason?.let { boundedString(it, "code", MAX_STATUS) }
					?: reason?.optJSONObject("error")?.let { boundedString(it, "code", MAX_STATUS) }
				val errMsg = reason?.let { boundedString(it, "message", MAX_CWD) }
					?: reason?.optJSONObject("error")?.let { boundedString(it, "message", MAX_CWD) }
				val retryable = reason?.optBoolean("retryable", false) ?: false
				NativeTimelineTurnEvent(sessionId, "end", NativeTurnEventMeta(turn = turn, seq = seq, endedAt = time, status = status, errorCode = errCode, errorMessage = errMsg, retryable = retryable))
			}
			else -> null
		}
	}

	private fun mapApiSessionEmitEvent(eventName: String, args: JSONArray?): NativeSessionListEvent? {
		if (args == null || args.length() == 0) return null
		return when (eventName) {
			"api-session/added" -> {
				val raw = args.optJSONObject(0) ?: return null
				val id = boundedString(raw, "sessionId", MAX_ID) ?: return null
				val summary = parseSessionList(JSONObject().put("items", JSONArray().put(raw))).firstOrNull() ?: return null
				NativeSessionListEvent(sessionId = id, eventType = "added", running = summary.running, title = summary.title, summary = summary)
			}
			"api-session/removed" -> {
				val id = (args.opt(0) as? String)?.takeIf { it.isNotEmpty() && it.length <= MAX_ID } ?: return null
				NativeSessionListEvent(sessionId = id, eventType = "removed")
			}
			"api-session/status" -> {
				val id = (args.opt(0) as? String)?.takeIf { it.isNotEmpty() && it.length <= MAX_ID } ?: return null
				val running = args.opt(1) as? Boolean ?: return null
				NativeSessionListEvent(sessionId = id, eventType = "status", running = running)
			}
			else -> null
		}
	}

	fun parseWorkspaceFollowFrame(frameJson: String, streamId: String): NativeWorkspaceFollowEvent? {
		val parsed = try {
			JSONObject(frameJson)
		} catch (_: JSONException) {
			return null
		}
		if (parsed.optString("streamId") != streamId || parsed.optString("type") != "item") return null
		val value = parsed.optJSONObject("value") ?: return null
		return when (value.optString("type")) {
			"baseline" -> value.optJSONObject("value")?.let(::parseWorkspaceBaseline)?.let(NativeWorkspaceFollowEvent::Baseline)
			"replace" -> value.optJSONObject("value")?.let(::parseWorkspaceBaseline)?.let(NativeWorkspaceFollowEvent::Replace)
			"upsert" -> value.optJSONObject("workspace")?.let(::parseWorkspaceView)?.let(NativeWorkspaceFollowEvent::Upsert)
			"remove" -> boundedString(value, "workspaceId", MAX_ID)?.let(NativeWorkspaceFollowEvent::Remove)
			"order" -> {
				val ids = parseStringArray(value.optJSONArray("workspaceIds"), MAX_DIRECTORY_ENTRIES)
				NativeWorkspaceFollowEvent.Order(ids)
			}
			"archived" -> {
				val ids = parseStringArray(value.optJSONArray("archivedSessionIds"), 5_000).toSet()
				NativeWorkspaceFollowEvent.Archived(ids)
			}
			"pinned" -> {
				val ids = parseStringArray(value.optJSONArray("pinnedSessionIds"), 1_000)
				NativeWorkspaceFollowEvent.Pinned(ids)
			}
			else -> null
		}
	}

	fun parseWorkspaceBaseline(obj: JSONObject): NativeWorkspaceState {
		val itemsArr = obj.optJSONArray("items") ?: JSONArray()
		val items = ArrayList<NativeWorkspaceView>(itemsArr.length().coerceAtMost(500))
		for (i in 0 until itemsArr.length().coerceAtMost(500)) {
			val raw = itemsArr.optJSONObject(i) ?: continue
			parseWorkspaceView(raw)?.let { items += it }
		}
		val archived = parseStringArray(obj.optJSONArray("archivedSessionIds"), 5_000).toSet()
		val pinned = parseStringArray(obj.optJSONArray("pinnedSessionIds"), 1_000)
		return NativeWorkspaceState(items = items, archivedSessionIds = archived, pinnedSessionIds = pinned, ready = true)
	}

	fun parseWorkspaceView(obj: JSONObject): NativeWorkspaceView? {
		val id = boundedString(obj, "workspaceId", MAX_ID) ?: return null
		val path = boundedString(obj, "path", MAX_CWD) ?: return null
		val title = boundedString(obj, "title", MAX_TITLE) ?: path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
		val sessionIds = parseStringArray(obj.optJSONArray("sessionIds"), 5_000)
		return NativeWorkspaceView(
			workspaceId = id,
			path = path,
			title = title,
			sessionIds = sessionIds,
			createdAt = boundedString(obj, "createdAt", MAX_TIMESTAMP),
			updatedAt = boundedString(obj, "updatedAt", MAX_TIMESTAMP),
		)
	}

	fun parseWorkspaceFileText(value: JSONObject): NativeWorkspaceFileText {
		val absolutePath = boundedString(value, "absolutePath", MAX_CWD)
			?: throw NativeContractException("File text missing absolutePath")
		val version = boundedString(value, "version", 4_096)
			?: throw NativeContractException("File text missing version")
		val offset = safeLong(value.opt("offset"))?.toInt() ?: 1
		val text = value.optString("text")
		val lines = safeLong(value.opt("lines"))?.toInt() ?: 0
		val eof = value.optBoolean("eof", true)
		val bytes = if (value.has("bytes") && !value.isNull("bytes")) safeLong(value.opt("bytes")) else null
		return NativeWorkspaceFileText(absolutePath, version, offset, text, lines, eof, bytes)
	}

	fun parseStallCaptures(text: String): List<NativeStallCaptureSummary> {
		val arr = if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text).optJSONArray("items")
			?: throw NativeContractException("Missing stall captures")
		return List(arr.length().coerceAtMost(50)) { i ->
			val s = arr.optJSONObject(i) ?: throw NativeContractException("Invalid stall capture")
			NativeStallCaptureSummary(
				id = boundedString(s, "id", 256)?.takeIf { it.isNotBlank() } ?: throw NativeContractException("Missing capture id"),
				capturedAtMs = s.optLong("capturedAt", 0L),
				durationMs = s.optLong("durationMs", 0L),
				summary = boundedString(s, "summary", 1024)?.takeIf { it.isNotBlank() },
			)
		}
	}

	fun parseWorkspaceSearchResult(value: JSONObject): NativeWorkspaceSearchResult {
		val arr = value.optJSONArray("matches") ?: throw NativeContractException("Missing search matches")
		val matches = ArrayList<NativeWorkspaceSearchMatch>(arr.length().coerceAtMost(500))
		for (i in 0 until arr.length().coerceAtMost(500)) {
			val m = arr.optJSONObject(i) ?: continue
			val path = boundedString(m, "path", MAX_CWD)?.takeIf { it.isNotBlank() } ?: continue
			val type = boundedString(m, "type", 16) ?: "file"
			matches += NativeWorkspaceSearchMatch(path, type)
		}
		return NativeWorkspaceSearchResult(
			matches = matches.distinctBy { it.path },
			truncated = arr.length() > 500 || value.optBoolean("truncated", false),
			incomplete = matches.size < arr.length().coerceAtMost(500) || value.optBoolean("incomplete", false),
		)
	}

	fun parseAccountState(value: JSONObject): NativeAccountState {
		val links = value.optJSONObject("links")
		return NativeAccountState(
			status = boundedString(value, "status", MAX_STATUS) ?: "signed-out",
			usageUrl = links?.let { boundedString(it, "usageUrl", MAX_CWD) },
			topUpUrl = links?.let { boundedString(it, "topUpUrl", MAX_CWD) },
		)
	}

	fun parseAccountProfile(value: JSONObject): NativeAccountProfile? {
		if (value.optString("status") == "failed") return null
		val profile = value.optJSONObject("value") ?: value
		return NativeAccountProfile(
			id = boundedString(profile, "id", MAX_ID),
			name = boundedString(profile, "name", MAX_TITLE),
			contact = boundedString(profile, "contact", MAX_TITLE),
			avatarUrl = boundedString(profile, "avatarUrl", MAX_CWD),
		)
	}

	fun parseAccountBalance(value: JSONObject): NativeAccountBalance? {
		if (value.optString("status") == "failed") return null
		val wallets = ArrayList<NativeAccountWallet>()
		value.optJSONArray("value")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(16)) {
				val w = arr.optJSONObject(i) ?: continue
				val cur = boundedString(w, "currency", 16) ?: continue
				val bal = boundedString(w, "balance", 64) ?: continue
				wallets += NativeAccountWallet(cur, bal, bonus = false)
			}
		}
		value.optJSONArray("bonusWallets")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(16)) {
				val w = arr.optJSONObject(i) ?: continue
				val cur = boundedString(w, "currency", 16) ?: continue
				val bal = boundedString(w, "balance", 64) ?: continue
				wallets += NativeAccountWallet(cur, bal, bonus = true)
			}
		}
		return NativeAccountBalance(wallets)
	}

	private const val MAX_PLUGIN_ICON_BYTES = 384 * 1024

	fun parseLocalizedText(raw: Any?, preferredLocale: String = "zh", maxLen: Int = MAX_SETTINGS_DESCRIPTION): String? {
		if (raw is String) return raw.trim().takeIf { it.isNotEmpty() }?.take(maxLen)
		if (raw !is JSONObject) return null
		val candidates = listOf(preferredLocale, "zh-CN", "zh-cn", "zh", "en")
		for (key in candidates) {
			val v = raw.opt(key) as? String
			if (!v.isNullOrBlank()) return v.trim().take(maxLen)
		}
		val keys = raw.keys()
		while (keys.hasNext()) {
			val k = keys.next()
			if (k.startsWith("zh", ignoreCase = true)) {
				val v = raw.opt(k) as? String
				if (!v.isNullOrBlank()) return v.trim().take(maxLen)
			}
		}
		val fallback = raw.opt("en") as? String
		return fallback?.trim()?.takeIf { it.isNotEmpty() }?.take(maxLen)
	}

	private fun boundedIconDataUrl(obj: JSONObject?): String? {
		val icon = obj?.opt("icon") as? String ?: return null
		if (!icon.startsWith("data:image/")) return null
		return if (icon.length <= MAX_PLUGIN_ICON_BYTES) icon else null
	}

	fun parsePluginBundles(raw: Any?): List<NativePluginBundleInfo> {
		val arr = when (raw) {
			is JSONArray -> raw
			is JSONObject -> raw.optJSONArray("bundles") ?: raw.optJSONArray("items")
			else -> null
		} ?: return emptyList()
		val out = ArrayList<NativePluginBundleInfo>(arr.length().coerceAtMost(200))
		for (i in 0 until arr.length().coerceAtMost(200)) {
			val b = arr.optJSONObject(i) ?: continue
			val name = boundedString(b, "name", MAX_TITLE) ?: continue
			val meta = b.optJSONObject("meta")
			val rawDisplayName = parseLocalizedText(meta?.opt("title"), maxLen = MAX_TITLE)
				?: parseLocalizedText(meta?.opt("displayName"), maxLen = MAX_TITLE)
				?: boundedString(b, "displayName", MAX_TITLE)
				?: name
			val displayName = if (name == "dsh-remote-plugin" && (rawDisplayName.isBlank() || rawDisplayName == "dsh-remote-plugin")) {
				"DSH Remote 远程网关"
			} else {
				rawDisplayName
			}
			val rawDescription = parseLocalizedText(meta?.opt("description"), maxLen = MAX_SETTINGS_DESCRIPTION)
				?: boundedString(b, "description", MAX_SETTINGS_DESCRIPTION)
			val description = if (name == "dsh-remote-plugin" && rawDescription.isNullOrBlank()) {
				"为 DSH Desktop 提供移动端与平板端远程访问网关连接支持。"
			} else {
				rawDescription
			}
			val installTarget = b.optJSONObject("installTarget")
			val errObj = b.optJSONObject("error")
			val rawRows = b.optJSONArray("rows")
			val rows = ArrayList<NativePluginRowInfo>()
			if (rawRows != null) {
				for (r in 0 until rawRows.length().coerceAtMost(100)) {
					val row = rawRows.optJSONObject(r) ?: continue
					val rowId = boundedString(row, "rowId", MAX_TITLE) ?: continue
					val moduleName = boundedString(row, "moduleName", MAX_TITLE) ?: continue
					val rMeta = row.optJSONObject("meta")
					val rTitle = parseLocalizedText(rMeta?.opt("title"), maxLen = MAX_TITLE)
						?: moduleName.substringAfterLast('/')
					val rDesc = parseLocalizedText(rMeta?.opt("description"), maxLen = MAX_SETTINGS_DESCRIPTION)
					rows += NativePluginRowInfo(
						rowId = rowId,
						moduleName = moduleName,
						displayName = rTitle,
						description = rDesc,
						iconDataUrl = boundedIconDataUrl(rMeta),
						entryId = boundedString(row, "entryId", MAX_ID),
					)
				}
			}
			val listedByDefault = if (b.has("listedByDefault") && b.opt("listedByDefault") is Boolean) {
				b.optBoolean("listedByDefault", true)
			} else {
				true
			}
			out += NativePluginBundleInfo(
				name = name,
				displayName = displayName,
				description = description,
				iconDataUrl = boundedIconDataUrl(meta),
				version = boundedString(b, "version", MAX_STATUS),
				enabled = b.optBoolean("enabled", false),
				installed = b.optBoolean("installed", false),
				official = b.optBoolean("official", false),
				optional = b.optBoolean("optional", false),
				removable = b.optBoolean("removable", false),
				availability = boundedString(b, "availability", MAX_STATUS) ?: "installation",
				source = boundedString(b, "source", MAX_CWD),
				installTargetSpec = installTarget?.let { boundedString(it, "spec", MAX_CWD) },
				installTargetVersion = installTarget?.let { boundedString(it, "version", MAX_STATUS) },
				updateKind = boundedString(b, "update", MAX_STATUS),
				listedByDefault = listedByDefault,
				errorCode = errObj?.let { boundedString(it, "code", MAX_STATUS) },
				errorDiagnostic = errObj?.let { boundedString(it, "diagnostic", MAX_SETTINGS_DESCRIPTION) },
				rows = rows,
			)
		}
		return out
	}

	fun parseRuntimePlugins(arr: JSONArray): List<NativeRuntimePluginInfo> {
		val out = ArrayList<NativeRuntimePluginInfo>(arr.length().coerceAtMost(400))
		for (i in 0 until arr.length().coerceAtMost(400)) {
			val p = arr.optJSONObject(i) ?: continue
			val entryId = boundedString(p, "entryId", MAX_ID) ?: continue
			val moduleName = boundedString(p, "moduleName", MAX_TITLE) ?: continue
			out += NativeRuntimePluginInfo(
				entryId = entryId,
				moduleName = moduleName,
				enabled = p.optBoolean("enabled", false),
				phase = boundedString(p, "phase", MAX_STATUS),
				patchId = boundedString(p, "patchId", MAX_ID),
				readOnlyReason = boundedString(p, "readOnlyReason", MAX_STATUS),
			)
		}
		return out
	}

	fun parsePluginBundleDetail(value: JSONObject): NativePluginBundleDetail {
		val status = value.optString("status")
		if (status != "found") return NativePluginBundleDetail(found = false)
		val markdown = value.optString("markdown").takeIf { it.isNotBlank() }?.take(MAX_SETTINGS_DETAIL_TEXT)
		return NativePluginBundleDetail(
			found = markdown != null,
			markdown = markdown,
			path = boundedString(value, "path", MAX_CWD),
		)
	}

	fun parsePluginChangeResult(value: JSONObject): NativePluginChangeResult {
		val errObj = value.optJSONObject("error")
		return NativePluginChangeResult(
			changed = value.optBoolean("changed", false),
			application = boundedString(value, "application", MAX_STATUS) ?: "unknown",
			stage = boundedString(value, "stage", MAX_STATUS),
			target = boundedString(value, "target", MAX_CWD),
			bundle = boundedString(value, "bundle", MAX_TITLE),
			version = boundedString(value, "version", MAX_STATUS),
			restartReason = boundedString(value, "restartReason", MAX_STATUS),
			errorCode = errObj?.let { boundedString(it, "code", MAX_STATUS) },
			errorDiagnostic = errObj?.let { boundedString(it, "diagnostic", MAX_SETTINGS_DESCRIPTION) },
		)
	}

	fun parseMarketIndexes(arr: JSONArray): List<NativeMarketIndexSummary> {
		val out = ArrayList<NativeMarketIndexSummary>(arr.length().coerceAtMost(50))
		for (i in 0 until arr.length().coerceAtMost(50)) {
			val item = arr.optJSONObject(i) ?: continue
			val url = boundedString(item, "url", MAX_CWD) ?: continue
			out += NativeMarketIndexSummary(
				url = url,
				title = parseLocalizedText(item.opt("title"), maxLen = MAX_TITLE),
				description = parseLocalizedText(item.opt("description"), maxLen = MAX_SETTINGS_DESCRIPTION),
				error = boundedString(item, "error", MAX_SETTINGS_DESCRIPTION),
			)
		}
		return out
	}

	fun parseMarketEntries(value: JSONObject): List<NativeMarketEntry> {
		val arr = value.optJSONArray("entries") ?: return emptyList()
		val out = ArrayList<NativeMarketEntry>(arr.length().coerceAtMost(100))
		for (i in 0 until arr.length().coerceAtMost(100)) {
			val e = arr.optJSONObject(i) ?: continue
			val name = boundedString(e, "name", MAX_TITLE) ?: continue
			val defaultVersion = boundedString(e, "defaultVersion", MAX_STATUS) ?: continue
			val title = parseLocalizedText(e.opt("title"), maxLen = MAX_TITLE) ?: name
			val description = parseLocalizedText(e.opt("description"), maxLen = MAX_SETTINGS_DESCRIPTION)
			val installation = e.optJSONObject("installation")
			val versions = e.optJSONArray("versions")
			var installSpec: String? = null
			if (versions != null) {
				for (v in 0 until versions.length()) {
					val verObj = versions.optJSONObject(v) ?: continue
					if (verObj.optString("version") == defaultVersion) {
						installSpec = verObj.optJSONObject("install")?.let { boundedString(it, "spec", MAX_CWD) }
						break
					}
				}
			}
			out += NativeMarketEntry(
				name = name,
				title = title,
				description = description,
				author = boundedString(e, "author", MAX_TITLE),
				iconUrl = boundedString(e, "icon", MAX_CWD),
				defaultVersion = defaultVersion,
				installSpec = installSpec ?: "$name@$defaultVersion",
				status = installation?.let { boundedString(it, "status", MAX_STATUS) } ?: "not-installed",
			)
		}
		return out
	}

	fun parseScheduleEntry(item: JSONObject): NativeScheduleEntry? {
		val id = boundedString(item, "id", MAX_ID) ?: return null
		val record = item.optJSONObject("record") ?: item
		val title = boundedString(record, "title", MAX_TITLE)
			?: boundedString(record, "name", MAX_TITLE)
			?: boundedString(item, "title", MAX_TITLE)
			?: boundedString(record, "prompt", MAX_TITLE)
			?: id
		val prompt = boundedString(record, "prompt", MAX_CWD) ?: boundedString(item, "prompt", MAX_CWD)
		val kind = boundedString(record, "kind", MAX_STATUS) ?: boundedString(item, "kind", MAX_STATUS) ?: "cron"
		val scheduledAt = boundedString(record, "scheduledAt", MAX_TIMESTAMP) ?: boundedString(item, "nextRunAt", MAX_TIMESTAMP)
		val everySeconds = if (record.has("everySeconds")) safeLong(record.opt("everySeconds")) else null
		val timeStr = boundedString(record, "time", MAX_STATUS)
		val tz = boundedString(record, "timeZone", MAX_TITLE)
		val expression = boundedString(record, "expression", MAX_TITLE)
		val weekdaysArr = record.optJSONArray("weekdays")
		val weekdays = ArrayList<Int>()
		if (weekdaysArr != null) {
			for (w in 0 until weekdaysArr.length().coerceAtMost(7)) {
				weekdays += weekdaysArr.optInt(w)
			}
		}
		val ruleSummary = when {
			kind == "daily" && timeStr != null -> "每天 ${timeStr.take(5)}"
			kind == "weekly" && timeStr != null -> "每周 ${timeStr.take(5)}"
			kind == "every" && everySeconds != null -> if (everySeconds % 3600L == 0L) "每 ${everySeconds / 3600L} 小时" else "每 ${everySeconds / 60L} 分钟"
			kind == "cron" && expression != null -> expression
			kind == "after" || kind == "at" -> "单次"
			else -> {
				val ruleObj = record.opt("rule") ?: record.opt("schedule") ?: item.opt("rule")
				when (ruleObj) {
					is String -> ruleObj.take(MAX_TITLE)
					is JSONObject -> boundedString(ruleObj, "cron", MAX_TITLE)
						?: boundedString(ruleObj, "expression", MAX_TITLE)
						?: boundedString(ruleObj, "kind", MAX_STATUS)
					else -> null
				}
			}
		}
		val targetObj = item.optJSONObject("target")
		val lastDelivery = item.optJSONObject("lastDelivery")
		return NativeScheduleEntry(
			id = id,
			title = title,
			prompt = prompt,
			ruleSummary = ruleSummary,
			status = boundedString(item, "status", MAX_STATUS) ?: "active",
			nextRunAt = scheduledAt,
			updatedAt = boundedString(item, "updatedAt", MAX_TIMESTAMP),
			kind = kind,
			scheduledAt = scheduledAt,
			everySeconds = everySeconds,
			time = timeStr,
			timeZone = tz,
			weekdays = weekdays,
			expression = expression,
			targetKind = targetObj?.let { boundedString(it, "kind", MAX_STATUS) },
			targetSessionId = targetObj?.let { boundedString(it, "sessionId", MAX_ID) },
			executionActive = item.optBoolean("executionActive", false),
			createdAt = boundedString(item, "createdAt", MAX_TIMESTAMP),
			lastDeliveryAt = lastDelivery?.let { boundedString(it, "deliveredAt", MAX_TIMESTAMP) },
		)
	}

	fun parseScheduleCatalog(arr: JSONArray): List<NativeScheduleEntry> {
		val out = ArrayList<NativeScheduleEntry>(arr.length().coerceAtMost(200))
		for (i in 0 until arr.length().coerceAtMost(200)) {
			val item = arr.optJSONObject(i) ?: continue
			parseScheduleEntry(item)?.let { out += it }
		}
		return out
	}

	fun parseScheduleHistory(value: JSONObject): List<NativeScheduleDeliveryRecord> {
		val arr = value.optJSONArray("records") ?: return emptyList()
		val out = ArrayList<NativeScheduleDeliveryRecord>(arr.length().coerceAtMost(100))
		for (i in 0 until arr.length().coerceAtMost(100)) {
			val rec = arr.optJSONObject(i) ?: continue
			val msgId = boundedString(rec, "messageId", MAX_ID) ?: continue
			val delivAt = boundedString(rec, "deliveredAt", MAX_TIMESTAMP) ?: continue
			out += NativeScheduleDeliveryRecord(
				scheduledAt = boundedString(rec, "scheduledAt", MAX_TIMESTAMP) ?: delivAt,
				deliveredAt = delivAt,
				messageId = msgId,
				targetSessionId = boundedString(rec, "targetSessionId", MAX_ID).orEmpty(),
				prompt = boundedString(rec, "prompt", MAX_CWD),
			)
		}
		return out
	}

	fun deriveProviderKeyRef(provider: String): String =
		if (provider == "deepseek-official") "DEEPSEEK_API_KEY"
		else "${provider.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]+"), "_")}_API_KEY"

	private val defaultWireProtocols = listOf(
		"openai-completions",
		"openai-responses",
		"anthropic-messages",
		"google-generative-ai",
	)

	fun parseModelCatalogGroups(models: JSONObject): List<NativeModelCatalogGroup> {
		val rawGroups = models.optJSONArray("groups") ?: return emptyList()
		if (rawGroups.length() > MAX_MODEL_GROUPS) return emptyList()
		val modelGroupsUnsorted = ArrayList<NativeModelCatalogGroup>(rawGroups.length())
		for (gIdx in 0 until rawGroups.length()) {
			val rawGroup = rawGroups.optJSONObject(gIdx) ?: continue
			val groupId = boundedString(rawGroup, "id", MAX_TITLE) ?: continue
			val rawGroupName = boundedString(rawGroup, "name", MAX_TITLE) ?: continue
			val groupName = if (groupId == "deepseek-account" && rawGroupName.equals("DeepSeek Account", ignoreCase = true)) {
				"DeepSeek 账号"
			} else {
				rawGroupName
			}
			val rawModels = rawGroup.optJSONArray("models") ?: continue
			if (rawModels.length() > MAX_MODELS_PER_GROUP) continue
			val list = ArrayList<NativeModelCatalogModel>(rawModels.length())
			for (mIdx in 0 until rawModels.length()) {
				val rawModel = rawModels.optJSONObject(mIdx) ?: continue
				val modelId = boundedString(rawModel, "id", MAX_TITLE) ?: continue
				val modelName = boundedString(rawModel, "name", MAX_TITLE) ?: continue
				val description = boundedString(rawModel, "description", MAX_CWD)
				val reasoning = rawModel.optJSONObject("reasoning")
				val efforts = ArrayList<NativeReasoningEffort>()
				var defaultEffort: String? = null
				if (reasoning != null) {
					val rawEfforts = reasoning.optJSONArray("efforts")
					if (rawEfforts != null && rawEfforts.length() <= MAX_REASONING_EFFORTS) {
						for (eIdx in 0 until rawEfforts.length()) {
							val rawEffort = rawEfforts.optJSONObject(eIdx) ?: continue
							val effortId = boundedString(rawEffort, "id", MAX_STATUS) ?: continue
							val effortName = boundedString(rawEffort, "name", MAX_TITLE) ?: continue
							efforts += NativeReasoningEffort(effortId, effortName)
						}
					}
					defaultEffort = boundedString(reasoning, "defaultEffort", MAX_STATUS)
				}
				list += NativeModelCatalogModel(modelId, modelName, description, efforts, defaultEffort)
			}
			modelGroupsUnsorted += NativeModelCatalogGroup(groupId, groupName, list)
		}
		return modelGroupsUnsorted.withIndex().sortedWith(
			compareBy<IndexedValue<NativeModelCatalogGroup>>(
				{
					when (it.value.id) {
						"deepseek-account" -> 0
						"deepseek-official" -> 1
						else -> 2
					}
				},
				{ it.index },
			),
		).map { it.value }
	}

	private fun parseConfiguredModelsArray(arr: JSONArray?): List<NativeConfiguredModelDraft> {
		if (arr == null) return emptyList()
		val out = ArrayList<NativeConfiguredModelDraft>(arr.length().coerceAtMost(128))
		for (i in 0 until arr.length().coerceAtMost(128)) {
			val obj = arr.optJSONObject(i) ?: continue
			val id = boundedString(obj, "id", MAX_TITLE).orEmpty()
			val name = boundedString(obj, "name", MAX_TITLE)
			val ctx = safeLong(obj.opt("contextWindow"))?.takeIf { it > 0L }
			val maxTok = safeLong(obj.opt("maxTokens"))?.takeIf { it > 0L }
			val inputArr = obj.optJSONArray("inputModalities") ?: obj.optJSONArray("input")
			val inputs = parseStringArray(inputArr, 8)
			out += NativeConfiguredModelDraft(
				id = id,
				name = name,
				contextWindow = ctx,
				maxTokens = maxTok,
				inputModalities = inputs,
				rawExtraJson = obj.toString(),
			)
		}
		return out
	}

	private fun extractProtocolChoicesFromSchema(nsObj: JSONObject?): List<String> {
		if (nsObj == null) return defaultWireProtocols
		val schema = nsObj.optJSONObject("schema") ?: return defaultWireProtocols
		val refs = schema.optJSONObject("refs")
		val out = ArrayList<String>()
		fun checkApiDict(dict: JSONObject?) {
			if (dict == null || out.isNotEmpty()) return
			val apiNode = dict.optJSONObject("api") ?: refs?.let { dict.opt("api")?.toString()?.let(it::optJSONObject) }
			val list = apiNode?.optJSONArray("list")
			if (apiNode?.optString("type") == "union" && list != null) {
				val found = ArrayList<String>()
				for (i in 0 until list.length()) {
					val item = list.optJSONObject(i) ?: refs?.let { list.opt(i)?.toString()?.let(it::optJSONObject) }
					val v = item?.opt("value") as? String
					if (!v.isNullOrBlank()) found += v
				}
				if (found.isNotEmpty()) out.addAll(found)
			}
		}
		if (refs != null) {
			val keys = refs.keys()
			while (keys.hasNext() && out.isEmpty()) {
				val node = refs.optJSONObject(keys.next()) ?: continue
				checkApiDict(node.optJSONObject("dict"))
			}
			if (out.isNotEmpty()) return out
		}
		fun scanNode(node: Any?, depth: Int) {
			if (node !is JSONObject || depth > 10 || out.isNotEmpty()) return
			val dict = node.optJSONObject("dict")
			if (dict != null) {
				checkApiDict(dict)
				val keys = dict.keys()
				while (keys.hasNext() && out.isEmpty()) {
					scanNode(dict.opt(keys.next()), depth + 1)
				}
			}
			val valueNode = node.optJSONObject("value")
			if (valueNode != null && out.isEmpty()) scanNode(valueNode, depth + 1)
			val innerNode = node.optJSONObject("inner")
			if (innerNode != null && out.isEmpty()) scanNode(innerNode, depth + 1)
		}
		scanNode(schema, 0)
		return if (out.isNotEmpty()) out else defaultWireProtocols
	}

	fun parseDiscoveredModels(arr: JSONArray?): List<NativeDiscoveredModel> {
		if (arr == null) return emptyList()
		val seen = HashSet<String>()
		val out = ArrayList<NativeDiscoveredModel>(arr.length().coerceAtMost(500))
		for (i in 0 until arr.length().coerceAtMost(500)) {
			val m = arr.optJSONObject(i) ?: continue
			val id = boundedString(m, "id", MAX_TITLE) ?: continue
			if (!seen.add(id)) continue
			out += NativeDiscoveredModel(
				id = id,
				name = boundedString(m, "name", MAX_TITLE),
				contextWindow = safeLong(m.opt("contextWindow"))?.takeIf { it > 0L },
				maxTokens = safeLong(m.opt("maxTokens"))?.takeIf { it > 0L },
				inputModalities = parseStringArray(m.optJSONArray("inputModalities"), 8),
			)
		}
		return out
	}

	fun parseProviderStatuses(
		registeredArr: JSONArray?,
		configurableArr: JSONArray?,
		credentialsArr: JSONArray?,
		settingsValue: JSONObject?,
	): List<NativeProviderStatusInfo> = parseProviderStatusesRaw(registeredArr, configurableArr, credentialsArr, settingsValue)

	fun parseProviderStatusesRaw(
		registeredArr: JSONArray?,
		configurableArr: JSONArray?,
		credentialsRaw: Any?,
		settingsValue: JSONObject?,
		catalogValue: JSONObject? = null,
	): List<NativeProviderStatusInfo> = parseModelsSettingsSnapshot(
		registeredArr = registeredArr,
		configurableArr = configurableArr,
		credentialsRaw = credentialsRaw,
		settingsValue = settingsValue,
		catalogValue = catalogValue,
	).providers

	fun parseModelsSettingsSnapshot(
		registeredArr: JSONArray?,
		configurableArr: JSONArray?,
		credentialsRaw: Any?,
		settingsValue: JSONObject?,
		catalogValue: JSONObject? = null,
	): NativeModelsSettingsSnapshot {
		val activeIds = HashSet<String>()
		val registeredNames = LinkedHashMap<String, String>()
		if (registeredArr != null) {
			for (i in 0 until registeredArr.length().coerceAtMost(100)) {
				val p = registeredArr.optJSONObject(i) ?: continue
				val id = boundedString(p, "id", MAX_TITLE) ?: continue
				activeIds += id
				registeredNames[id] = boundedString(p, "name", MAX_TITLE) ?: id
			}
		}
		val credConfigured = HashMap<String, Boolean>()
		fun isCredentialInfoConfigured(c: JSONObject): Boolean {
			if (c.optBoolean("configured", false) || c.optBoolean("set", false) || c.optBoolean("present", false)) {
				return true
			}
			val status = c.optString("status").trim().lowercase(Locale.ROOT)
			if (status == "configured") return true
			val source = c.optString("source").trim().lowercase(Locale.ROOT)
			return source.isNotEmpty() && source != "missing" && source != "none" && source != "unset"
		}
		when (credentialsRaw) {
			is JSONArray -> {
				for (i in 0 until credentialsRaw.length().coerceAtMost(200)) {
					val c = credentialsRaw.optJSONObject(i) ?: continue
					val ref = boundedString(c, "ref", MAX_TITLE) ?: continue
					credConfigured[ref] = isCredentialInfoConfigured(c)
				}
			}
			is JSONObject -> {
				val wrappedArr = credentialsRaw.optJSONArray("items") ?: credentialsRaw.optJSONArray("credentials")
				if (wrappedArr != null) {
					for (i in 0 until wrappedArr.length().coerceAtMost(200)) {
						val c = wrappedArr.optJSONObject(i) ?: continue
						val ref = boundedString(c, "ref", MAX_TITLE) ?: continue
						credConfigured[ref] = isCredentialInfoConfigured(c)
					}
				} else {
					val keys = credentialsRaw.keys()
					var count = 0
					while (keys.hasNext() && count < 256) {
						val ref = keys.next()
						count++
						val info = credentialsRaw.optJSONObject(ref) ?: continue
						credConfigured[ref] = isCredentialInfoConfigured(info)
					}
				}
			}
		}
		val nsMap = HashMap<String, JSONObject>()
		settingsValue?.optJSONArray("namespaces")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(MAX_SETTINGS_NAMESPACES)) {
				val nsObj = arr.optJSONObject(i) ?: continue
				val ns = boundedString(nsObj, "ns", MAX_ID) ?: continue
				nsMap[ns] = nsObj
			}
		}
		val catalogGroups = catalogValue?.let(::parseModelCatalogGroups).orEmpty()
		val accountAvailable = if (catalogValue != null) {
			catalogGroups.any { it.id == "deepseek-account" && it.models.isNotEmpty() }
		} else {
			"deepseek-account" in activeIds
		}
		val piAiNs = nsMap["llm-pi-ai"]
		val piAiMounted = piAiNs != null
		val piAiRev = piAiNs?.let { safeLong(it.opt("revision")) } ?: -1L
		val protocols = extractProtocolChoicesFromSchema(piAiNs)
		val writable = settingsValue?.optBoolean("writable", true) ?: true

		fun resolveSchemaNode(nsObj: JSONObject?, refOrObj: Any?): JSONObject? {
			if (refOrObj is JSONObject) return refOrObj
			val refs = nsObj?.optJSONObject("schema")?.optJSONObject("refs") ?: return null
			val key = refOrObj?.toString() ?: return null
			return refs.optJSONObject(key)
		}
		fun dictFieldSig(nsObj: JSONObject?, node: JSONObject?): String {
			val dict = node?.optJSONObject("dict") ?: return ""
			val keys = ArrayList<String>()
			val it = dict.keys()
			while (it.hasNext()) keys += it.next()
			return keys.sorted().joinToString("\n")
		}
		val piAiProfileFieldSig = run {
			val schema = piAiNs?.optJSONObject("schema") ?: return@run ""
			val rootNode = resolveSchemaNode(piAiNs, schema.opt("root")) ?: schema
			val providersRef = rootNode.optJSONObject("dict")?.opt("providers") ?: return@run ""
			val providersNode = resolveSchemaNode(piAiNs, providersRef) ?: return@run ""
			val valueNode = resolveSchemaNode(piAiNs, providersNode.opt("value")) ?: return@run ""
			dictFieldSig(piAiNs, valueNode)
		}
		fun adapterNsFor(nsObj: JSONObject?, fallbackNs: String): String {
			if (nsObj == null || piAiNs == null || fallbackNs == "llm-pi-ai") return fallbackNs
			if (piAiProfileFieldSig.isEmpty()) return fallbackNs
			val schema = nsObj.optJSONObject("schema") ?: return fallbackNs
			val rootNode = resolveSchemaNode(nsObj, schema.opt("root")) ?: schema
			return if (dictFieldSig(nsObj, rootNode) == piAiProfileFieldSig) "llm-pi-ai" else fallbackNs
		}

		val seen = HashSet<String>()
		val out = ArrayList<NativeProviderStatusInfo>()
		if (configurableArr != null) {
			for (i in 0 until configurableArr.length().coerceAtMost(100)) {
				val c = configurableArr.optJSONObject(i) ?: continue
				val id = boundedString(c, "provider", MAX_TITLE) ?: continue
				seen += id
				if (id == "deepseek-account" && !accountAvailable) continue
				val displayName = boundedString(c, "displayName", MAX_TITLE) ?: id
				val settingsNs = boundedString(c, "settingsNs", MAX_ID).orEmpty()
				val settingsPath = parseStringArray(c.optJSONArray("settingsPath"), 16)
				val nsObj = nsMap[settingsNs]
				val resolvedProfile = nsObj?.optJSONObject("value")?.let { v -> valueAtPath(v, settingsPath) as? JSONObject }
				val userProfile = nsObj?.opt("user")?.let { u -> valueAtPath(u, settingsPath) as? JSONObject }
				val baseProfile = nsObj?.opt("base")?.let { b -> valueAtPath(b, settingsPath) as? JSONObject }
				// Match official ui-settings-models/src/client/store.ts:380-387 verbatim.
				val configured = nsObj != null && (settingsPath.isEmpty() || valueAtPath(nsObj.opt("value"), settingsPath) != null)
				val userHasPath = nsObj?.opt("user")?.let { u -> pathPresent(u, settingsPath) } == true
				val baseHasPath = nsObj?.opt("base")?.let { b -> pathPresent(b, settingsPath) } == true
				val removable = nsObj != null && settingsPath.isNotEmpty() && userHasPath && !baseHasPath
				val derivedRef = deriveProviderKeyRef(id)
				val explicitApiKeyEnv = if (id == "deepseek-account") null else resolvedProfile?.let { boundedString(it, "apiKeyEnv", MAX_TITLE) }
				val nativeAuthEnvs = parseStringArray(c.optJSONObject("nativeAuth")?.optJSONArray("env"), 16)
				val baseUrlEnvs = parseStringArray(c.optJSONArray("baseURLEnv"), 16)
				val secretSlotSet = nsObj?.optJSONArray("secrets")?.let { secArr ->
					var found: Boolean? = null
					for (s in 0 until secArr.length()) {
						val sec = secArr.optJSONObject(s) ?: continue
						val p = sec.optJSONArray("path")?.let { parseSettingsPath(it, true) } ?: continue
						if (p == settingsPath + "apiKey") {
							found = sec.optBoolean("set", false)
							break
						}
					}
					found
				}
				val keyConfigured = when {
					id == "deepseek-account" -> accountAvailable
					explicitApiKeyEnv != null -> credConfigured[explicitApiKeyEnv] == true || secretSlotSet == true
					else -> false
				}
				val credentialMissing = id != "deepseek-account" &&
					!keyConfigured &&
					explicitApiKeyEnv != null &&
					credConfigured[explicitApiKeyEnv] == false
				val derivedKeyConfigured = credConfigured[derivedRef] == true
				val detectedEnvRef = (if (explicitApiKeyEnv != null) listOf(explicitApiKeyEnv) else nativeAuthEnvs)
					.firstOrNull { credConfigured[it] == true }
				val modelsOverridden = userProfile != null && userProfile.has("models") && !userProfile.isNull("models")
				val userModels = parseConfiguredModelsArray(userProfile?.optJSONArray("models"))
				val inheritedModels = parseConfiguredModelsArray(baseProfile?.optJSONArray("models"))
				val effectiveModels = parseConfiguredModelsArray(resolvedProfile?.optJSONArray("models"))
				out += NativeProviderStatusInfo(
					provider = id,
					displayName = if (id == "deepseek-account" && displayName.equals("DeepSeek Account", ignoreCase = true)) "DeepSeek 账号" else displayName,
					settingsNs = settingsNs,
					settingsPath = settingsPath,
					active = id in activeIds,
					configured = configured,
					declared = c.optBoolean("declared", false),
					apiKeyEnv = explicitApiKeyEnv ?: derivedRef,
					keyConfigured = keyConfigured,
					defaultBaseUrl = boundedString(c, "defaultBaseURL", MAX_CWD),
					removable = removable,
					adapterNs = adapterNsFor(nsObj, settingsNs),
					explicitApiKeyEnv = explicitApiKeyEnv,
					derivedApiKeyEnv = derivedRef,
					credentialMissing = credentialMissing,
					derivedKeyConfigured = derivedKeyConfigured,
					nativeAuthEnvs = nativeAuthEnvs,
					detectedEnvRef = detectedEnvRef,
					baseUrlEnvs = baseUrlEnvs,
					effectiveBaseUrl = resolvedProfile?.let { boundedString(it, "baseURL", MAX_CWD) },
					userBaseUrl = userProfile?.let { boundedString(it, "baseURL", MAX_CWD) },
					effectiveApiProtocol = resolvedProfile?.let { boundedString(it, "api", MAX_STATUS) },
					userApiProtocol = userProfile?.let { boundedString(it, "api", MAX_STATUS) },
					userDisplayName = userProfile?.let { boundedString(it, "displayName", MAX_TITLE) },
					models = if (modelsOverridden) userModels else effectiveModels,
					inheritedModels = inheritedModels,
					modelsOverridden = modelsOverridden,
					defaultContextWindow = resolvedProfile?.let { safeLong(it.opt("defaultContextWindow")) },
					defaultMaxTokens = resolvedProfile?.let { safeLong(it.opt("maxTokens")) },
					namespaceRevision = nsObj?.let { safeLong(it.opt("revision")) } ?: -1L,
					error = boundedString(c, "error", MAX_CWD),
				)
			}
		}
		for ((id, name) in registeredNames) {
			if (id !in seen) {
				if (id == "deepseek-account" && !accountAvailable) continue
				val derivedRef = deriveProviderKeyRef(id)
				out += NativeProviderStatusInfo(
					provider = id,
					displayName = if (id == "deepseek-account" && name.equals("DeepSeek Account", ignoreCase = true)) "DeepSeek 账号" else name,
					active = true,
					configured = true,
					apiKeyEnv = derivedRef,
					keyConfigured = id == "deepseek-account" || credConfigured[derivedRef] == true,
					derivedApiKeyEnv = derivedRef,
					derivedKeyConfigured = credConfigured[derivedRef] == true,
				)
			}
		}
		val ordered = out.withIndex().sortedWith(
			compareBy<IndexedValue<NativeProviderStatusInfo>>(
				{
					when (it.value.provider) {
						"deepseek-account" -> 0
						"deepseek-official" -> 1
						else -> 2
					}
				},
				{ it.index },
			),
		).map { it.value }

		val auxNs = nsMap["auxiliary-model"]
		val auxiliary = auxNs?.let { ns ->
			val rev = safeLong(ns.opt("revision")) ?: -1L
			val valObj = ns.optJSONObject("value")
			val rawModel = valObj?.opt("model")
			val selKind: String
			var selProv: String? = null
			var selModel: String? = null
			if (rawModel is JSONObject) {
				selKind = "route"
				selProv = boundedString(rawModel, "provider", MAX_TITLE)
				selModel = boundedString(rawModel, "model", MAX_TITLE)
			} else {
				selKind = "automatic"
			}
			val effort = valObj?.let { boundedString(it, "reasoningEffort", MAX_STATUS) }
			NativeAuxiliaryModelState(
				namespaceRevision = rev,
				selectionKind = selKind,
				selectedProvider = selProv,
				selectedModel = selModel,
				reasoningEffort = effort,
				groups = catalogGroups,
			)
		}

		return NativeModelsSettingsSnapshot(
			writable = writable,
			piAiMounted = piAiMounted,
			piAiRevision = piAiRev,
			protocols = protocols,
			providers = ordered,
			auxiliary = auxiliary,
		)
	}

	fun parseTerminalShells(arr: JSONArray): List<NativeTerminalShell> {
		val out = ArrayList<NativeTerminalShell>(arr.length().coerceAtMost(24))
		for (i in 0 until arr.length().coerceAtMost(24)) {
			val s = arr.optJSONObject(i) ?: continue
			val path = boundedString(s, "path", MAX_CWD) ?: continue
			val name = boundedString(s, "name", MAX_TITLE) ?: path.substringAfterLast('/').substringAfterLast('\\')
			out += NativeTerminalShell(path = path, args = parseStringArray(s.optJSONArray("args"), 16), name = name)
		}
		return out
	}

	fun parseTerminalInfo(obj: JSONObject): NativeTerminalInfo? {
		val id = boundedString(obj, "id", MAX_ID) ?: return null
		val shell = obj.optJSONObject("shell")
		val shellName = shell?.let { boundedString(it, "name", MAX_TITLE) } ?: "shell"
		val shellPath = shell?.let { boundedString(it, "path", MAX_CWD) } ?: ""
		return NativeTerminalInfo(
			id = id,
			title = boundedString(obj, "title", MAX_TITLE) ?: shellName,
			shellName = shellName,
			shellPath = shellPath,
			cwd = boundedString(obj, "cwd", MAX_CWD) ?: "",
			cols = safeLong(obj.opt("cols"))?.toInt() ?: 80,
			rows = safeLong(obj.opt("rows"))?.toInt() ?: 24,
			state = boundedString(obj, "state", MAX_STATUS) ?: "running",
			exitCode = if (obj.has("exitCode") && !obj.isNull("exitCode")) safeLong(obj.opt("exitCode"))?.toInt() else null,
			origin = boundedString(obj, "origin", MAX_STATUS) ?: "user",
			control = boundedString(obj, "control", MAX_STATUS) ?: "user",
		)
	}

	fun parseTerminalList(arr: JSONArray): List<NativeTerminalInfo> {
		val out = ArrayList<NativeTerminalInfo>(arr.length().coerceAtMost(32))
		for (i in 0 until arr.length().coerceAtMost(32)) {
			val item = arr.optJSONObject(i) ?: continue
			parseTerminalInfo(item)?.let { out += it }
		}
		return out
	}

	fun parseTerminalWatchFrame(frameJson: String, expectedStreamId: String): List<NativeTerminalInfo>? {
		val parsed = try {
			JSONObject(frameJson)
		} catch (_: JSONException) {
			return null
		}
		if (parsed.optString("streamId") != expectedStreamId || parsed.optString("type") != "item") return null
		val arr = parsed.optJSONArray("value") ?: return null
		return parseTerminalList(arr)
	}

	fun parseQuotaReading(rawJson: String): NativeQuotaReading {
		val obj = JSONObject(rawJson)
		val windowsArr = obj.optJSONArray("windows")
		val windows = ArrayList<NativeQuotaWindow>()
		if (windowsArr != null) {
			for (i in 0 until windowsArr.length().coerceAtMost(32)) {
				val w = windowsArr.optJSONObject(i) ?: continue
				val key = boundedString(w, "key", MAX_STATUS) ?: continue
				val pct = if (w.has("percent") && !w.isNull("percent")) {
					(w.opt("percent") as? Number)?.toDouble()?.takeIf { it.isFinite() }
				} else {
					null
				}
				windows += NativeQuotaWindow(
					key = key,
					usedPercent = pct,
					resetsAtIso = if (w.isNull("resetsAt")) null else boundedString(w, "resetsAt", MAX_TIMESTAMP),
					text = if (w.isNull("text")) null else boundedString(w, "text", MAX_TITLE),
					detail = if (w.isNull("detail")) null else boundedString(w, "detail", MAX_TITLE),
				)
			}
		}
		val fetchedAt = safeLong(obj.opt("fetchedAt"))
		return NativeQuotaReading(
			status = boundedString(obj, "status", MAX_STATUS) ?: "error",
			family = if (obj.isNull("family")) null else boundedString(obj, "family", MAX_STATUS),
			provider = if (obj.isNull("provider")) null else boundedString(obj, "provider", MAX_TITLE),
			providerLabel = if (obj.isNull("providerLabel")) null else boundedString(obj, "providerLabel", MAX_TITLE),
			stepfunSource = if (obj.isNull("stepfunSource")) null else boundedString(obj, "stepfunSource", MAX_STATUS),
			stepfunError = if (obj.isNull("stepfunError")) null else boundedString(obj, "stepfunError", MAX_STATUS),
			mimoSource = if (obj.isNull("mimoSource")) null else boundedString(obj, "mimoSource", MAX_STATUS),
			mimoError = if (obj.isNull("mimoError")) null else boundedString(obj, "mimoError", MAX_STATUS),
			message = if (obj.isNull("message")) null else boundedString(obj, "message", MAX_CWD),
			windows = windows,
			fetchedAtMs = fetchedAt,
		)
	}

	fun parseQuotaProviders(rawJson: String): List<NativeQuotaProviderEntry> {
		val obj = JSONObject(rawJson)
		val arr = obj.optJSONArray("providers") ?: return emptyList()
		val out = ArrayList<NativeQuotaProviderEntry>(arr.length().coerceAtMost(100))
		for (i in 0 until arr.length().coerceAtMost(100)) {
			val p = arr.optJSONObject(i) ?: continue
			val id = boundedString(p, "id", MAX_TITLE) ?: continue
			out += NativeQuotaProviderEntry(
				id = id,
				family = if (p.isNull("family")) null else boundedString(p, "family", MAX_STATUS),
				source = if (p.isNull("source")) null else boundedString(p, "source", MAX_STATUS),
				baseUrl = if (p.isNull("baseURL")) null else boundedString(p, "baseURL", MAX_CWD),
				builtin = p.optBoolean("builtin", false),
			)
		}
		return out
	}

	fun parseTerminalMuxFrame(frameJson: String, expectedStreamId: String): NativeTerminalFrame? {
		val parsed = try {
			JSONObject(frameJson)
		} catch (_: JSONException) {
			return NativeTerminalFrame.Error("invalid-json", "Invalid terminal mux frame")
		}
		if (parsed.optString("streamId") != expectedStreamId) return null
		return when (parsed.optString("type")) {
			"error" -> {
				val err = parsed.optJSONObject("error")
				NativeTerminalFrame.Error(
					err?.optString("code").orEmpty().ifBlank { "terminal-error" },
					err?.optString("message").orEmpty().ifBlank { "Terminal stream error" },
				)
			}
			"end" -> NativeTerminalFrame.Error("stream-ended", "终端连接已断开")
			"item" -> {
				val value = parsed.optJSONObject("value") ?: return null
				when (value.optString("type")) {
					"snapshot" -> {
						val info = value.optJSONObject("info")?.let(::parseTerminalInfo) ?: return null
						NativeTerminalFrame.Snapshot(
							sequence = safeLong(value.opt("sequence")) ?: 0L,
							screen = value.optString("screen"),
							info = info,
							writable = value.optBoolean("writable", false),
						)
					}
					"output" -> NativeTerminalFrame.Output(
						sequence = safeLong(value.opt("sequence")) ?: 0L,
						data = value.optString("data"),
					)
					"state" -> {
						val info = value.optJSONObject("info")?.let(::parseTerminalInfo) ?: return null
						NativeTerminalFrame.State(info = info, writable = value.optBoolean("writable", false))
					}
					"ack" -> NativeTerminalFrame.Ack(
						sequence = safeLong(value.opt("sequence")) ?: 0L,
						refusal = boundedString(value, "refusal", MAX_STATUS),
					)
					else -> null
				}
			}
			else -> null
		}
	}

	fun parseMessageFeedbackList(value: JSONObject): Map<String, NativeFeedbackItem> {
		val arr = value.optJSONArray("items") ?: return emptyMap()
		val out = LinkedHashMap<String, NativeFeedbackItem>()
		for (i in 0 until arr.length().coerceAtMost(500)) {
			val item = arr.optJSONObject(i) ?: continue
			val messageId = boundedString(item, "messageId", MAX_ID) ?: continue
			val rating = boundedString(item, "rating", 16) ?: continue
			val version = boundedString(item, "version", MAX_ID) ?: continue
			out[messageId] = NativeFeedbackItem(messageId, rating, boundedString(item, "note", MAX_CWD), version)
		}
		return out
	}

	private fun parseStringArray(array: JSONArray?, limit: Int): List<String> {
		if (array == null) return emptyList()
		val out = ArrayList<String>(array.length().coerceAtMost(limit))
		for (i in 0 until array.length().coerceAtMost(limit)) {
			val s = array.opt(i) as? String ?: continue
			if (s.isNotEmpty() && s.length <= MAX_ID) out += s
		}
		return out
	}

	// ── Third-party DSH Web UI Plugin Discovery (Zero-WebView) ─────────────────

	data class BootGraphEntry(
		val id: String,
		val url: String,
		val rev: String,
	)

	data class BootGraphManifest(
		val rev: String,
		val thirdPartyEntries: List<BootGraphEntry>,
	)

	private val ignoredPluginIds = setOf(
		"plugins",
		"plugin-manager",
		"automations",
		"schedules",
		"schedule",
		"dsh-remote",
		"dsh-remote-plugin",
		"dsh-meter",
	)

	fun isIgnoredExtensionId(id: String): Boolean {
		val clean = id.trim()
		return clean.isEmpty() || clean.startsWith("@deepseek-ai/") || clean in ignoredPluginIds
	}

	private fun sanitizeExtensionSvg(raw: String?): String? {
		if (raw.isNullOrBlank()) return null
		val trimmed = raw.trim()
		if (!trimmed.startsWith("<svg") || trimmed.length > 8_192) return null
		if (Regex("""<script|on\w+\s*=|javascript:|<foreignObject""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) return null
		return trimmed
	}

	private fun normalizeBootEntryUrl(rawUrl: String): String? {
		val clean = rawUrl.trim()
		if (clean.isEmpty() || clean.startsWith("//") || clean.contains("://") || clean.contains("..")) return null
		if (clean.contains('\r') || clean.contains('\n') || clean.contains('\u0000')) return null
		val normalized = when {
			clean.startsWith("./") -> "/${clean.removePrefix("./")}"
			clean.startsWith("/") -> clean
			else -> "/$clean"
		}
		return normalized.takeIf { it.startsWith("/plugins/") }
	}

	fun parseBootManifestFromIndexHtml(html: String): BootGraphManifest? {
		val markers = listOf(
			"""globalThis["__DSH_BOOT__"]""",
			"""globalThis['__DSH_BOOT__']""",
			"globalThis.__DSH_BOOT__",
			"window.__DSH_BOOT__",
			"""window["__DSH_BOOT__"]""",
		)
		var jsonStart = -1
		for (marker in markers) {
			val idx = html.indexOf(marker)
			if (idx < 0) continue
			val eqIdx = html.indexOf('=', idx + marker.length)
			if (eqIdx < 0 || eqIdx - idx > marker.length + 12) continue
			val braceIdx = html.indexOf('{', eqIdx + 1)
			if (braceIdx >= 0 && braceIdx - eqIdx < 16) {
				jsonStart = braceIdx
				break
			}
		}
		if (jsonStart < 0) return null
		val jsonEnd = findMatchingJsonBraceEnd(html, jsonStart) ?: return null
		val obj = try {
			JSONObject(html.substring(jsonStart, jsonEnd + 1))
		} catch (_: JSONException) {
			return null
		}
		val rev = boundedString(obj, "rev", 128) ?: ""
		val entries = obj.optJSONArray("entries") ?: return BootGraphManifest(rev, emptyList())
		val thirdParty = ArrayList<BootGraphEntry>()
		for (i in 0 until entries.length().coerceAtMost(512)) {
			val item = entries.optJSONObject(i) ?: continue
			val id = boundedString(item, "id", MAX_ID) ?: continue
			val url = boundedString(item, "url", MAX_CWD) ?: continue
			val entryRev = boundedString(item, "rev", 128) ?: ""
			if (isIgnoredExtensionId(id)) continue
			val normalizedUrl = normalizeBootEntryUrl(url) ?: continue
			thirdParty += BootGraphEntry(id = id, url = normalizedUrl, rev = entryRev)
		}
		return BootGraphManifest(rev = rev, thirdPartyEntries = thirdParty)
	}

	private fun findMatchingJsonBraceEnd(text: String, startBrace: Int): Int? {
		var depth = 0
		var inString = false
		var escaped = false
		for (i in startBrace until text.length) {
			val ch = text[i]
			if (inString) {
				if (escaped) {
					escaped = false
				} else if (ch == '\\') {
					escaped = true
				} else if (ch == '"') {
					inString = false
				}
				continue
			}
			when (ch) {
				'"' -> inString = true
				'{' -> depth += 1
				'}' -> {
					depth -= 1
					if (depth == 0) return i
				}
			}
		}
		return null
	}

	fun parseUiExtensionsCatalogJson(rawJson: String): NativePluginUiCatalog? {
		if (rawJson.isBlank() || rawJson.length > 512 * 1024) return null
		val root = try {
			JSONObject(rawJson)
		} catch (_: JSONException) {
			return null
		}
		val catalogObj = if (root.has("catalog")) {
			if (root.isNull("catalog")) return null
			root.optJSONObject("catalog") ?: return null
		} else {
			root
		}
		val bootRev = boundedString(catalogObj, "bootRev", 128) ?: ""
		val panels = ArrayList<NativePluginSidebarPanel>()
		val seenPanels = HashSet<String>()
		catalogObj.optJSONArray("sidebarPanels")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(64)) {
				val p = arr.optJSONObject(i) ?: continue
				val panelId = boundedString(p, "panelId", 160) ?: continue
				val packageName = boundedString(p, "packageName", 160) ?: panelId
				val label = boundedString(p, "label", 80) ?: continue
				if (isIgnoredExtensionId(panelId) || isIgnoredExtensionId(packageName)) continue
				if (!seenPanels.add(panelId)) continue
				val order = if (p.has("order") && !p.isNull("order")) p.optInt("order", 50) else 50
				val svg = sanitizeExtensionSvg(p.optString("svgMarkup").takeIf { it.isNotBlank() && !p.isNull("svgMarkup") })
				panels += NativePluginSidebarPanel(
					panelId = panelId,
					packageName = packageName,
					label = label,
					order = order,
					svgMarkup = svg,
				)
			}
		}
		panels.sortBy { it.order }

		val rightTabs = ArrayList<NativePluginRightTabSpec>()
		val seenTabs = HashSet<String>()
		catalogObj.optJSONArray("rightTabs")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(64)) {
				val t = arr.optJSONObject(i) ?: continue
				val tabKindId = boundedString(t, "tabKindId", 160) ?: continue
				val packageName = boundedString(t, "packageName", 160) ?: tabKindId
				val title = boundedString(t, "title", 80) ?: continue
				if (isIgnoredExtensionId(packageName) || !seenTabs.add(tabKindId)) continue
				rightTabs += NativePluginRightTabSpec(tabKindId = tabKindId, packageName = packageName, title = title)
			}
		}

		val detailActions = ArrayList<NativePluginDetailActionSpec>()
		val seenActions = HashSet<String>()
		catalogObj.optJSONArray("detailActions")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(64)) {
				val a = arr.optJSONObject(i) ?: continue
				val actionId = boundedString(a, "actionId", 160) ?: continue
				val packageName = boundedString(a, "packageName", 160) ?: actionId
				val label = boundedString(a, "label", 80) ?: "配置"
				val slotKind = boundedString(a, "slotKind", 64) ?: "plugins.detail.actions"
				if (isIgnoredExtensionId(packageName)) continue
				if (!seenActions.add("$slotKind:$packageName:$actionId")) continue
				detailActions += NativePluginDetailActionSpec(
					actionId = actionId,
					packageName = packageName,
					label = label,
					slotKind = slotKind,
				)
			}
		}

		val toolViews = ArrayList<NativePluginToolViewSpec>()
		val seenTools = HashSet<String>()
		catalogObj.optJSONArray("toolViews")?.let { arr ->
			for (i in 0 until arr.length().coerceAtMost(256)) {
				val tv = arr.optJSONObject(i) ?: continue
				val toolName = boundedString(tv, "toolName", 160) ?: continue
				val packageName = boundedString(tv, "packageName", 160) ?: continue
				if (isIgnoredExtensionId(packageName) || !seenTools.add(toolName)) continue
				val targetPanelId = if (tv.isNull("targetPanelId")) null else boundedString(tv, "targetPanelId", 160)
				val targetRightTabId = if (tv.isNull("targetRightTabId")) null else boundedString(tv, "targetRightTabId", 160)
				toolViews += NativePluginToolViewSpec(
					toolName = toolName,
					packageName = packageName,
					targetPanelId = targetPanelId,
					targetRightTabId = targetRightTabId,
				)
			}
		}

		return NativePluginUiCatalog(
			bootRev = bootRev,
			sidebarPanels = panels,
			rightTabs = rightTabs,
			detailActions = detailActions,
			toolViews = toolViews,
		)
	}

	private val jsStringLiteralExpr = """(?:"((?:\\.|[^"\\])*)"|'((?:\\.|[^'\\])*)'|`((?:\\.|[^`\\$])*)`)"""
	private val jsIdentPattern = """[A-Za-z_$][A-Za-z0-9_$]*"""

	private fun extractQuotedValue(m: MatchResult, startGroup: Int): String? {
		val raw = m.groupValues.getOrNull(startGroup)?.takeIf { it.isNotEmpty() }
			?: m.groupValues.getOrNull(startGroup + 1)?.takeIf { it.isNotEmpty() }
			?: m.groupValues.getOrNull(startGroup + 2)?.takeIf { it.isNotEmpty() }
			?: return null
		return unescapeSimpleJsString(raw)
	}

	private fun unescapeSimpleJsString(raw: String): String =
		raw.replace("\\n", "\n")
			.replace("\\\"", "\"")
			.replace("\\'", "'")
			.replace("\\`", "`")
			.replace("\\\\", "\\")

	private fun hasCjk(value: String): Boolean = value.any { it in '\u4e00'..'\u9fff' }

	private fun isJsIdentBoundary(text: String, idx: Int): Boolean {
		if (idx < 0 || idx >= text.length) return true
		val ch = text[idx]
		return !(ch.isLetterOrDigit() || ch == '_' || ch == '$')
	}

	private fun resolveJsStringBinding(js: String, ident: String): String? {
		if (!Regex("^$jsIdentPattern$").matches(ident)) return null
		val assignRegex = Regex("""(?:^|[^A-Za-z0-9_$!=<>])${Regex.escape(ident)}\s*=\s*(?!=)""")
		val valueRegex = Regex("""^$jsStringLiteralExpr""")
		for (m in assignRegex.findAll(js)) {
			val start = m.range.last + 1
			val tail = js.substring(start, (start + 200).coerceAtMost(js.length))
			val vm = valueRegex.find(tail) ?: continue
			val value = extractQuotedValue(vm, 1) ?: continue
			if (value.isNotBlank() && value.length <= 160) return value
		}
		return null
	}

	private fun resolveJsStringArrayBinding(js: String, ident: String): List<String> {
		if (!Regex("^$jsIdentPattern$").matches(ident)) return emptyList()
		val assignRegex = Regex("""(?:^|[^A-Za-z0-9_$!=<>])${Regex.escape(ident)}\s*=\s*(?!=)""")
		val itemRegex = Regex(jsStringLiteralExpr)
		for (m in assignRegex.findAll(js)) {
			val p = m.range.last + 1
			if (p >= js.length || js[p] != '[') continue
			val endBracket = js.indexOf(']', p + 1)
			if (endBracket < 0 || endBracket - p > 2_000) continue
			val body = js.substring(p + 1, endBracket)
			val values = itemRegex.findAll(body)
				.mapNotNull { extractQuotedValue(it, 1) }
				.filter { it.isNotBlank() && it.length <= 120 }
				.toList()
			if (values.isNotEmpty()) return values
		}
		return emptyList()
	}

	private fun resolveJsLocaleProp(js: String, propKey: String): String? {
		if (!Regex("^$jsIdentPattern$").matches(propKey)) return null
		val escaped = Regex.escape(propKey)
		val propRegex = Regex("""(?:^|[,{\s])(?:"$escaped"|'$escaped'|$escaped)\s*:\s*$jsStringLiteralExpr""")
		var asciiFallback: String? = null
		for (m in propRegex.findAll(js)) {
			val value = extractQuotedValue(m, 1)?.trim() ?: continue
			if (value.isEmpty() || value.length > 80) continue
			if (hasCjk(value)) return value
			if (asciiFallback == null) asciiFallback = value
		}
		return asciiFallback
	}

	private fun resolveJsExprToString(js: String, expr: String?): String? {
		val clean = expr?.trim().orEmpty()
		if (clean.isEmpty()) return null
		val litMatch = Regex("""^$jsStringLiteralExpr$""").find(clean)
		if (litMatch != null) return extractQuotedValue(litMatch, 1)
		// e.g. () => ot().panelLabel or () => translations.config("configureAction")
		Regex("""\.($jsIdentPattern)\s*$""").find(clean)?.groupValues?.getOrNull(1)?.let { prop ->
			resolveJsLocaleProp(js, prop)?.let { return it }
		}
		Regex("""\(\s*$jsStringLiteralExpr\s*\)\s*$""").find(clean)?.let { callM ->
			val key = extractQuotedValue(callM, 1)
			if (key != null) {
				resolveJsLocaleProp(js, key)?.let { return it }
				if (!key.contains('.') && key.length <= 40) return key
			}
		}
		if (Regex("^$jsIdentPattern$").matches(clean)) {
			resolveJsStringBinding(js, clean)?.let { return it }
		}
		return null
	}

	private fun extractJsSvgFromRegion(region: String): String? {
		val svgIdx = region.indexOf("`svg`")
			.takeIf { it >= 0 }
			?: region.indexOf("\"svg\"").takeIf { it >= 0 }
			?: region.indexOf("'svg'").takeIf { it >= 0 }
			?: return null
		val snippet = region.substring(svgIdx, (svgIdx + 1_800).coerceAtMost(region.length))
		val viewBox = Regex("""viewBox\s*:\s*$jsStringLiteralExpr""").find(snippet)
			?.let { extractQuotedValue(it, 1) }
			?.takeIf { Regex("""^[0-9.\s-]+$""").matches(it) }
			?: "0 0 16 16"
		val sb = StringBuilder()
		sb.append("<svg viewBox=\"").append(viewBox).append("\">")
		var count = 0
		val elemRegex = Regex("""(?:jsx|jsxs|createElement)\s*\)?\s*\(\s*(?:"(rect|path|circle|line|polyline)"|'(rect|path|circle|line|polyline)'|`(rect|path|circle|line|polyline)`)\s*,\s*\{([^}]{1,600})\}""")
		for (m in elemRegex.findAll(snippet)) {
			val tag = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
			val attrs = m.groupValues[4]
			// Skip dynamic notification badge dots (e.g. data-dt2-due).
			if (attrs.contains("due") && tag == "circle") continue
			fun attr(name: String): String? =
				Regex("""(?:^|[,{\s])$name\s*:\s*$jsStringLiteralExpr""").find(attrs)
					?.let { extractQuotedValue(it, 1) }
					?.takeIf { it.isNotBlank() && !it.contains('"') && !it.contains('<') && !it.contains('>') }
			when (tag) {
				"rect" -> {
					val w = attr("width") ?: continue
					val h = attr("height") ?: continue
					sb.append("<rect")
					attr("x")?.let { sb.append(" x=\"").append(it).append("\"") }
					attr("y")?.let { sb.append(" y=\"").append(it).append("\"") }
					sb.append(" width=\"").append(w).append("\" height=\"").append(h).append("\"")
					attr("rx")?.let { sb.append(" rx=\"").append(it).append("\"") }
					sb.append("/>")
					count += 1
				}
				"path" -> {
					val d = attr("d") ?: continue
					sb.append("<path d=\"").append(d).append("\"/>")
					count += 1
				}
				"circle" -> {
					val cx = attr("cx") ?: continue
					val cy = attr("cy") ?: continue
					val r = attr("r") ?: continue
					sb.append("<circle cx=\"").append(cx).append("\" cy=\"").append(cy).append("\" r=\"").append(r).append("\"/>")
					count += 1
				}
				"line" -> {
					val x1 = attr("x1") ?: continue
					val y1 = attr("y1") ?: continue
					val x2 = attr("x2") ?: continue
					val y2 = attr("y2") ?: continue
					sb.append("<line x1=\"").append(x1).append("\" y1=\"").append(y1)
						.append("\" x2=\"").append(x2).append("\" y2=\"").append(y2).append("\"/>")
					count += 1
				}
				"polyline" -> {
					val pts = attr("points") ?: continue
					sb.append("<polyline points=\"").append(pts).append("\"/>")
					count += 1
				}
			}
		}
		if (count == 0) return null
		sb.append("</svg>")
		return sanitizeExtensionSvg(sb.toString())
	}

	private fun extractIconSvgForPanel(js: String, afterRegisterBlock: String): String? {
		// Direct inline SVG right inside the register callback
		extractJsSvgFromRegion(afterRegisterBlock)?.let { return it }
		// Component reference e.g. jsx(Ije,{...})
		val compName = Regex("""(?:jsx|jsxs|createElement)\s*\)?\s*\(\s*($jsIdentPattern)\s*,""").find(afterRegisterBlock)
			?.groupValues?.getOrNull(1)
			?.takeIf { it !in setOf("div", "span", "svg", "button", "a", "Fragment") }
			?: return null
		val fnIdx = js.indexOf("function $compName(").takeIf { it >= 0 }
			?: js.indexOf("function $compName (").takeIf { it >= 0 }
			?: Regex("""(?:const|let|var)\s+${Regex.escape(compName)}\s*=""").find(js)?.range?.first
			?: return null
		val body = js.substring(fnIdx, (fnIdx + 2_000).coerceAtMost(js.length))
		return extractJsSvgFromRegion(body)
	}

	fun scanClientBundleUiExtensions(
		packageName: String,
		fallbackDisplayName: String?,
		jsSource: String,
	): NativePluginUiCatalog {
		if (isIgnoredExtensionId(packageName) || jsSource.isEmpty()) {
			return NativePluginUiCatalog()
		}
		val panels = ArrayList<NativePluginSidebarPanel>()
		val seenPanels = HashSet<String>()
		val rightTabs = ArrayList<NativePluginRightTabSpec>()
		val seenTabs = HashSet<String>()
		val detailActions = ArrayList<NativePluginDetailActionSpec>()
		val seenActions = HashSet<String>()
		val toolViews = ArrayList<NativePluginToolViewSpec>()
		val seenTools = HashSet<String>()

		// 1. sidebar.panellist registrations
		var cursor = 0
		val panelSlotNeedle = "sidebar.panellist"
		while (cursor < jsSource.length && panels.size < 16) {
			val hit = jsSource.indexOf(panelSlotNeedle, cursor)
			if (hit < 0) break
			cursor = hit + panelSlotNeedle.length
			val window = jsSource.substring((hit - 40).coerceAtLeast(0), (hit + 520).coerceAtMost(jsSource.length))
			val nameCheck = Regex("""name\s*:\s*["'`]sidebar\.panellist["'`]""").find(window) ?: continue
			val objStart = nameCheck.range.first
			val objText = window.substring(objStart, (objStart + 360).coerceAtMost(window.length))
			val closeBrace = objText.indexOf('}').takeIf { it > 0 } ?: continue
			val optBody = objText.substring(0, closeBrace)
			val rawId = Regex("""(?:^|[,{\s])id\s*:\s*($jsStringLiteralExpr|$jsIdentPattern)""").find(optBody)?.groupValues?.getOrNull(1)
			val panelId = resolveJsExprToString(jsSource, rawId) ?: continue
			if (isIgnoredExtensionId(panelId) || !seenPanels.add(panelId)) continue
			val order = Regex("""(?:^|[,{\s])order\s*:\s*(-?\d+)""").find(optBody)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 50
			val rawLabel = Regex("""(?:^|[,{\s])label\s*:\s*(?:\(\s*\)\s*=>\s*)?([^,}]+)""").find(optBody)?.groupValues?.getOrNull(1)
			val label = resolveJsExprToString(jsSource, rawLabel)
				?.takeIf { it.isNotBlank() && it.length <= 40 }
				?: fallbackDisplayName?.takeIf { it.isNotBlank() }
				?: packageName
			val afterBlock = objText.substring(closeBrace, objText.length.coerceAtMost(closeBrace + 260))
			val svgMarkup = extractIconSvgForPanel(jsSource, afterBlock)
			panels += NativePluginSidebarPanel(
				panelId = panelId,
				packageName = packageName,
				label = label,
				order = order,
				svgMarkup = svgMarkup,
			)
		}
		panels.sortBy { it.order }

		// 2. sidebarRightTabs.register({...})
		cursor = 0
		val rightTabNeedle = "sidebarRightTabs.register"
		while (cursor < jsSource.length && rightTabs.size < 16) {
			val hit = jsSource.indexOf(rightTabNeedle, cursor)
			if (hit < 0) break
			cursor = hit + rightTabNeedle.length
			val window = jsSource.substring(hit, (hit + 360).coerceAtMost(jsSource.length))
			val openBrace = window.indexOf('{').takeIf { it > 0 } ?: continue
			val closeBrace = window.indexOf('}', openBrace).takeIf { it > openBrace } ?: continue
			val optBody = window.substring(openBrace + 1, closeBrace)
			val rawId = Regex("""(?:^|[,{\s])(?:id|kind)\s*:\s*($jsStringLiteralExpr|$jsIdentPattern)""").find(optBody)?.groupValues?.getOrNull(1)
			val tabKindId = resolveJsExprToString(jsSource, rawId) ?: continue
			if (isIgnoredExtensionId(tabKindId) || !seenTabs.add(tabKindId)) continue
			val rawTitle = Regex("""(?:^|[,{\s])title\s*:\s*(?:\(\s*\)\s*=>\s*)?([^,}]+)""").find(optBody)?.groupValues?.getOrNull(1)
			val title = resolveJsExprToString(jsSource, rawTitle)
				?.takeIf { it.isNotBlank() && it.length <= 40 }
				?: tabKindId
			rightTabs += NativePluginRightTabSpec(tabKindId = tabKindId, packageName = packageName, title = title)
		}

		// 3. plugins.detail.actions / plugins.bundle.config / settings.plugins.tab
		for (slotName in listOf("plugins.detail.actions", "plugins.bundle.config", "settings.plugins.tab")) {
			cursor = 0
			while (cursor < jsSource.length && detailActions.size < 16) {
				val hit = jsSource.indexOf(slotName, cursor)
				if (hit < 0) break
				cursor = hit + slotName.length
				val window = jsSource.substring((hit - 40).coerceAtLeast(0), (hit + 320).coerceAtMost(jsSource.length))
				val nameRegex = Regex("""name\s*:\s*["'`]""" + Regex.escape(slotName) + """["'`]""")
				val nameCheck = nameRegex.find(window) ?: continue
				val objText = window.substring(nameCheck.range.first)
				val closeBrace = objText.indexOf('}').takeIf { it > 0 } ?: continue
				val optBody = objText.substring(0, closeBrace)
				val rawId = Regex("""(?:^|[,{\s])(?:id|key)\s*:\s*($jsStringLiteralExpr|$jsIdentPattern)""").find(optBody)?.groupValues?.getOrNull(1)
				val actionId = resolveJsExprToString(jsSource, rawId) ?: packageName
				val rawLabel = Regex("""(?:^|[,{\s])label\s*:\s*(?:\(\s*\)\s*=>\s*)?([^,}]+)""").find(optBody)?.groupValues?.getOrNull(1)
				val label = resolveJsExprToString(jsSource, rawLabel)
					?.takeIf { it.isNotBlank() && it.length <= 40 }
					?: "配置"
				if (seenActions.add("$slotName:$packageName:$actionId")) {
					detailActions += NativePluginDetailActionSpec(
						actionId = actionId,
						packageName = packageName,
						label = label,
						slotKind = slotName,
					)
				}
			}
		}

		// 4. tool.call.toolview registrations (direct literal + array.map)
		val primaryPanelId = panels.firstOrNull()?.panelId
		val primaryRightTabId = rightTabs.firstOrNull()?.tabKindId
		cursor = 0
		val toolNeedle = "tool.call.toolview"
		while (cursor < jsSource.length && toolViews.size < 64) {
			val hit = jsSource.indexOf(toolNeedle, cursor)
			if (hit < 0) break
			cursor = hit + toolNeedle.length
			val afterHit = jsSource.substring((hit - 12).coerceAtLeast(0), (hit + 160).coerceAtMost(jsSource.length))
			val keyMatch = Regex("""name\s*:\s*["'`]tool\.call\.toolview["'`]\s*,\s*key\s*:\s*($jsStringLiteralExpr|$jsIdentPattern)""").find(afterHit)
			if (keyMatch != null) {
				val rawKey = keyMatch.groupValues[1]
				val litKey = resolveJsExprToString(jsSource, rawKey)
				if (litKey != null && Regex("""^[a-zA-Z0-9_.-]{2,80}$""").matches(litKey)) {
					if (seenTools.add(litKey)) {
						toolViews += NativePluginToolViewSpec(
							toolName = litKey,
							packageName = packageName,
							targetPanelId = primaryPanelId,
							targetRightTabId = primaryRightTabId,
						)
					}
					continue
				}
				// Check `<arrIdent>.map(<param> => ... key:<param>)` immediately preceding this hit
				val beforeHit = jsSource.substring((hit - 90).coerceAtLeast(0), hit)
				val mapMatch = Regex("""($jsIdentPattern)\.map\(\s*($jsIdentPattern)\s*=>""").findAll(beforeHit).lastOrNull()
				if (mapMatch != null && mapMatch.groupValues[2] == rawKey) {
					val arrName = mapMatch.groupValues[1]
					for (toolName in resolveJsStringArrayBinding(jsSource, arrName)) {
						if (toolViews.size < 64 && seenTools.add(toolName)) {
							toolViews += NativePluginToolViewSpec(
								toolName = toolName,
								packageName = packageName,
								targetPanelId = primaryPanelId,
								targetRightTabId = primaryRightTabId,
							)
						}
					}
				}
			}
		}

		return NativePluginUiCatalog(
			sidebarPanels = panels,
			rightTabs = rightTabs,
			detailActions = detailActions,
			toolViews = toolViews,
		)
	}
}
