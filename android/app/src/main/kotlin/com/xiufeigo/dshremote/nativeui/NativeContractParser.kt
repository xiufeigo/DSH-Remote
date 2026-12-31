package com.xiufeigo.dshremote.nativeui

import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject

/** Strict Native v1 envelope validation with forward-compatible unknown-field ignoring. */
object NativeContractParser {
	private const val MAX_SESSIONS = 5_000
	private const val MAX_ID = 256
	private const val MAX_TITLE = 256
	private const val MAX_CWD = 4_096
	private const val MAX_STATUS = 64
	private const val MAX_TIMESTAMP = 64
	private const val MAX_ENTRIES = 100
	private const val MAX_ENTRY_TEXT = 16_384
	private const val MAX_TOTAL_TEXT = 131_072
	private const val MAX_SETTINGS_NAMESPACES = 128
	private const val MAX_SETTINGS_FIELDS = 256
	private const val MAX_SETTINGS_PATH_SEGMENTS = 16
	private const val MAX_SETTINGS_PATH_SEGMENT = 256
	private const val MAX_SETTINGS_VALUE = 16_384
	private const val MAX_SETTINGS_DESCRIPTION = 4_096
	private const val MAX_SETTINGS_OPTIONS = 64
	private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
	private val timelineRoles = setOf("user", "assistant", "system", "tool")
	private val timelineStatuses = setOf("running", "completed", "interrupted", "error")
	private val sessionIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
	private val upstreamStates = setOf("idle", "no-token", "pending", "ready", "failed")
	private val imageMediaTypes = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
	private val requestIdPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")

	fun parseHello(body: String): NativeHello = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val features = requiredObject(root, "features")
		val sessions = requiredObject(features, "sessions")
		val upstream = requiredObject(root, "upstream")
		val upstreamStatus = requiredString(upstream, "status", MAX_STATUS)
		if (upstreamStatus !in upstreamStates) throw NativeContractException("Unknown upstream status")
		NativeHello(
			apiVersion = "v1",
			sessionList = requiredBoolean(sessions, "list"),
			sessionDetail = requiredBoolean(sessions, "detail"),
			sessionHistory = optionalCapability(sessions, "history"),
			sessionEvents = requiredBoolean(sessions, "events"),
			sessionCreate = optionalCapability(sessions, "create"),
			sessionPrompt = optionalCapability(sessions, "prompt"),
			sessionCancel = optionalCapability(sessions, "cancel"),
			eventAck = requiredBoolean(features, "eventAck"),
			eventResume = requiredBoolean(features, "eventResume"),
			realtimeTokenDelta = requiredBoolean(features, "realtimeTokenDelta"),
			approvals = optionalCapability(features, "approvals"),
			userQuestions = optionalCapability(features, "userQuestions"),
			sessionControls = optionalCapability(features, "sessionControls"),
			modelSelection = optionalCapability(features, "modelSelection"),
			permissionSelection = optionalCapability(features, "permissionSelection"),
			attachmentUpload = optionalCapability(features, "attachmentUpload"),
			imageDownload = optionalCapability(features, "imageDownload"),
			directoryBrowser = optionalCapability(features, "directoryBrowser"),
			workspaceFiles = optionalCapability(features, "workspaceFiles"),
			hostSettings = optionalCapability(features, "hostSettings"),
			hostSettingsMutation = optionalCapability(features, "hostSettingsMutation"),
			fallbackToWebView = requiredBoolean(root, "fallbackToWebView"),
			upstreamStatus = upstreamStatus,
			managedSession = requiredBoolean(upstream, "managedSession"),
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid hello response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid hello response")
	}

	fun parseSessions(body: String): NativeSessionsPage = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val countValue = root.opt("count")
		if (countValue !is Number) throw NativeContractException("Invalid sessions count")
		val count = countValue.toInt()
		val array = root.optJSONArray("sessions") ?: throw NativeContractException("Missing sessions array")
		if (array.length() > MAX_SESSIONS || count != array.length()) {
			throw NativeContractException("Invalid sessions count")
		}
		val sessions = ArrayList<NativeSessionSummary>(array.length())
		for (index in 0 until array.length()) {
			val item = array.optJSONObject(index) ?: throw NativeContractException("Invalid session item")
			sessions += parseSession(item)
		}
		NativeSessionsPage(apiVersion = "v1", sessions = sessions)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid sessions response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid sessions response")
	}

	fun parseDirectoryListing(body: String): NativeDirectoryListing = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val crumbs = parseDirectoryEntries(requiredObjectArray(root, "crumbs"), 128)
		val entries = parseDirectoryEntries(requiredObjectArray(root, "entries"), 500)
		NativeDirectoryListing(
			path = requiredString(root, "path", MAX_CWD),
			home = requiredString(root, "home", MAX_CWD),
			crumbs = crumbs,
			entries = entries,
			truncated = requiredBoolean(root, "truncated"),
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid directory listing response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid directory listing response")
	}

	fun parseWorkspaceFileListing(body: String, expectedSessionId: String): NativeWorkspaceFileListing = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (sessionId != expectedSessionId || !sessionIdPattern.matches(sessionId)) {
			throw NativeContractException("Workspace listing session id mismatch")
		}
		val array = requiredObjectArray(root, "entries")
		if (array.length() > 500 || requiredInt(root, "count", 0, 500) != array.length()) {
			throw NativeContractException("Invalid workspace entry count")
		}
		val entries = ArrayList<NativeWorkspaceFileEntry>(array.length())
		for (index in 0 until array.length()) {
			val entry = array.optJSONObject(index) ?: throw NativeContractException("Invalid workspace entry")
			val type = requiredString(entry, "type", 16)
			if (type !in setOf("file", "directory", "other")) throw NativeContractException("Invalid workspace entry type")
			entries += NativeWorkspaceFileEntry(
				name = requiredString(entry, "name", 1_024),
				path = requiredString(entry, "path", MAX_CWD),
				type = type,
				size = optionalSequence(entry, "size"),
			)
		}
		NativeWorkspaceFileListing(
			sessionId = sessionId,
			path = requiredString(root, "path", MAX_CWD),
			root = requiredBoolean(root, "root"),
			entries = entries,
			truncated = requiredBoolean(root, "truncated"),
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid workspace file listing")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid workspace file listing")
	}

	fun parseHostSettingsDirectory(body: String): NativeHostSettingsDirectory = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val array = requiredObjectArray(root, "namespaces")
		val count = requiredInt(root, "count", 0, MAX_SETTINGS_NAMESPACES)
		if (array.length() > MAX_SETTINGS_NAMESPACES || count != array.length()) {
			throw NativeContractException("Invalid Host settings count")
		}
		val namespaces = ArrayList<NativeHostSettingsNamespace>(array.length())
		val ids = HashSet<String>()
		for (index in 0 until array.length()) {
			val item = array.optJSONObject(index) ?: throw NativeContractException("Invalid Host settings namespace")
			val ns = requiredString(item, "ns", MAX_ID)
			if (!sessionIdPattern.matches(ns) || !ids.add(ns)) throw NativeContractException("Invalid or duplicate Host settings namespace")
			namespaces += NativeHostSettingsNamespace(
				ns = ns,
				autoGenerate = requiredBoolean(item, "autoGenerate"),
				revision = requiredLong(item, "revision", 0L, MAX_SAFE_INTEGER),
				userOverride = requiredBoolean(item, "userOverride"),
				secretCount = requiredInt(item, "secretCount", 0, 512),
			)
		}
		NativeHostSettingsDirectory(
			hostWritable = requiredBoolean(root, "hostWritable"),
			mutationsEnabled = requiredBoolean(root, "mutationsEnabled"),
			namespaces = namespaces,
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid Host settings directory")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid Host settings directory")
	}

	fun parseHostSettingsDetail(body: String, expectedNamespace: String): NativeHostSettingsDetail = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val ns = requiredString(root, "ns", MAX_ID)
		if (ns != expectedNamespace || !sessionIdPattern.matches(ns)) throw NativeContractException("Host settings namespace mismatch")
		val array = requiredObjectArray(root, "fields")
		if (array.length() > MAX_SETTINGS_FIELDS) throw NativeContractException("Too many Host settings fields")
		val fields = ArrayList<NativeHostSettingField>(array.length())
		val paths = HashSet<String>()
		for (index in 0 until array.length()) {
			val item = array.optJSONObject(index) ?: throw NativeContractException("Invalid Host settings field")
			val pathArray = item.optJSONArray("path") ?: throw NativeContractException("Missing Host settings path")
			if (pathArray.length() > MAX_SETTINGS_PATH_SEGMENTS) throw NativeContractException("Host settings path is too deep")
			val path = ArrayList<String>(pathArray.length())
			for (pathIndex in 0 until pathArray.length()) {
				val segment = pathArray.opt(pathIndex) as? String ?: throw NativeContractException("Invalid Host settings path")
				if (segment.isEmpty() || segment.length > MAX_SETTINGS_PATH_SEGMENT || segment.contains('\u0000')) {
					throw NativeContractException("Invalid Host settings path")
				}
				path += segment
			}
			if (!paths.add(nativeHostSettingsPathKey(path))) throw NativeContractException("Duplicate Host settings path")
			val kind = requiredString(item, "kind", 16)
			if (kind !in setOf("boolean", "number", "string", "enum", "secret", "unsupported")) {
				throw NativeContractException("Unknown Host settings field kind")
			}
			val options = ArrayList<NativeHostSettingOption>()
			if (kind == "enum") {
				val rawOptions = item.optJSONArray("options") ?: throw NativeContractException("Missing Host setting options")
				if (rawOptions.length() !in 1..MAX_SETTINGS_OPTIONS) throw NativeContractException("Invalid Host setting options")
				val optionValues = HashSet<String>()
				for (optionIndex in 0 until rawOptions.length()) {
					val option = rawOptions.optJSONObject(optionIndex) ?: throw NativeContractException("Invalid Host setting option")
					val value = requiredString(option, "value", MAX_SETTINGS_VALUE)
					val label = requiredString(option, "label", MAX_SETTINGS_VALUE)
					if (!optionValues.add(value)) throw NativeContractException("Duplicate Host setting option")
					options += NativeHostSettingOption(value, label)
				}
			}
			var valueJson: String? = null
			if (kind == "secret" || kind == "unsupported") {
				if (item.has("value")) throw NativeContractException("Protected Host setting leaked a value")
			} else {
				if (!item.has("value")) throw NativeContractException("Missing Host setting value")
				val value = item.opt("value")
				valueJson = when (value) {
					JSONObject.NULL -> "null"
					is String -> {
						if (value.length > MAX_SETTINGS_VALUE) throw NativeContractException("Host setting string is too long")
						if (kind == "enum" && options.none { it.value == value }) throw NativeContractException("Host setting enum value is unknown")
						if (kind != "string" && kind != "enum") throw NativeContractException("Host setting scalar type mismatch")
						JSONObject.quote(value)
					}
					is Boolean -> {
						if (kind != "boolean") throw NativeContractException("Host setting scalar type mismatch")
						value.toString()
					}
					is Number -> {
						if (kind != "number" || !value.toDouble().isFinite()) throw NativeContractException("Host setting scalar type mismatch")
						JSONObject.numberToString(value)
					}
					else -> throw NativeContractException("Invalid Host setting value")
				}
			}
			fields += NativeHostSettingField(
				path = path,
				label = requiredString(item, "label", MAX_TITLE),
				description = optionalText(item, "description", MAX_SETTINGS_DESCRIPTION),
				kind = kind,
				valueJson = valueJson,
				options = options,
				secretSet = optionalBoolean(item, "secretSet"),
				overridden = requiredBoolean(item, "overridden"),
			)
		}
		NativeHostSettingsDetail(
			ns = ns,
			revision = requiredLong(root, "revision", 0L, MAX_SAFE_INTEGER),
			hostWritable = requiredBoolean(root, "hostWritable"),
			mutationsEnabled = requiredBoolean(root, "mutationsEnabled"),
			fields = fields,
			truncated = requiredBoolean(root, "truncated"),
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid Host settings detail")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid Host settings detail")
	}

	fun parseTimelineEvent(eventName: String, body: String, expectedSessionId: String): NativeTimelineEvent {
		return try {
		if (eventName == "stream-error") {
			val root = JSONObject(body)
			val code = requiredString(root, "code", MAX_STATUS)
			if (!Regex("[a-z0-9-]+").matches(code)) throw NativeContractException("Invalid stream error code")
			return NativeTimelineStreamError(code)
		}
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (sessionId != expectedSessionId || !sessionIdPattern.matches(sessionId)) {
			throw NativeContractException("Live event session id mismatch")
		}
		when (eventName) {
			"snapshot" -> NativeTimelineSnapshotEvent(parseSessionSnapshot(body, expectedSessionId))
			"entry" -> {
				if (requiredString(root, "type", 16) != "entry") throw NativeContractException("Invalid live entry type")
				val operation = requiredString(root, "operation", 16)
				if (operation != "append" && operation != "replace") throw NativeContractException("Invalid live operation")
				val replaceStart = optionalSequence(root, "replaceStartSeq")
				val replaceEnd = optionalSequence(root, "replaceEndSeq")
				if (operation == "replace" && (replaceStart == null || replaceEnd == null || replaceStart > replaceEnd)) {
					throw NativeContractException("Invalid replacement range")
				}
				val entry = requiredObject(root, "entry")
				val role = requiredString(entry, "role", 16)
				val status = requiredString(entry, "status", 16)
				if (role !in timelineRoles || status !in timelineStatuses) throw NativeContractException("Invalid live entry role/status")
				val text = entry.opt("text") as? String ?: throw NativeContractException("Missing live entry text")
				if (text.length > MAX_ENTRY_TEXT) throw NativeContractException("Live entry text too large")
				val message = NativeTimelineMessage(
					id = requiredString(entry, "id", MAX_ID),
					seq = requiredLong(entry, "seq", 0L, MAX_SAFE_INTEGER),
					role = role,
					timestamp = requiredLong(entry, "timestamp", 0L, MAX_SAFE_INTEGER),
					status = status,
					text = text,
					textTruncated = requiredBoolean(entry, "textTruncated"),
					reasoning = optionalText(entry, "reasoning", MAX_ENTRY_TEXT),
					reasoningTruncated = optionalBoolean(entry, "reasoningTruncated") == true,
					toolName = optionalString(entry, "toolName", MAX_TITLE),
					callId = optionalString(entry, "callId", MAX_ID),
					arguments = optionalText(entry, "arguments", MAX_ENTRY_TEXT),
					argumentsTruncated = optionalBoolean(entry, "argumentsTruncated") == true,
					resultIsError = optionalBoolean(entry, "resultIsError"),
					requestId = optionalRequestId(entry, "requestId"),
					attachments = parseTimelineAttachments(entry),
				)
				NativeTimelineEntryEvent(sessionId, operation, replaceStart, replaceEnd, message)
			}
			"activity" -> {
				if (requiredString(root, "type", 16) != "activity") throw NativeContractException("Invalid activity type")
				val state = requiredString(root, "state", 16)
				if (state !in setOf("running", "idle", "error")) throw NativeContractException("Invalid activity state")
				NativeTimelineActivityEvent(sessionId, requiredLong(root, "seq", 0L, MAX_SAFE_INTEGER), state)
			}
			"approval" -> {
				if (requiredString(root, "type", 16) != "approval") throw NativeContractException("Invalid approval type")
				NativeApprovalRequest(
					sessionId = sessionId,
					clientId = requiredString(root, "clientId", MAX_ID),
					eventId = requiredString(root, "eventId", MAX_ID),
					toolName = requiredString(root, "toolName", MAX_TITLE),
					callId = optionalString(root, "callId", MAX_ID),
					reason = optionalText(root, "reason", MAX_CWD),
				)
			}
			"approval-cancel" -> {
				if (requiredString(root, "type", 24) != "approval-cancel") throw NativeContractException("Invalid approval cancel type")
				NativeApprovalCancel(sessionId, requiredString(root, "eventId", MAX_ID))
			}
			"question" -> {
				if (requiredString(root, "type", 16) != "question") throw NativeContractException("Invalid question type")
				NativeQuestionRequest(
					sessionId = sessionId,
					clientId = requiredString(root, "clientId", MAX_ID),
					eventId = requiredString(root, "eventId", MAX_ID),
					questions = parseQuestionItems(root),
				)
			}
			"interaction-cancel" -> {
				if (requiredString(root, "type", 24) != "interaction-cancel") throw NativeContractException("Invalid interaction cancel type")
				NativeInteractionCancel(sessionId, requiredString(root, "eventId", MAX_ID))
			}
			"controls-invalidate", "catalog-invalidate" -> {
				val type = requiredString(root, "type", 24)
				if (type != eventName) throw NativeContractException("Invalid controls invalidation type")
				NativeControlsInvalidate(sessionId, eventName == "catalog-invalidate", optionalSequence(root, "seq"))
			}
			else -> throw NativeContractException("Unknown Native timeline event")
		}
	} catch (error: JSONException) {
		throw NativeContractException("Invalid Native timeline event")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid Native timeline event")
	}
	}

	fun parseSessionControls(body: String, expectedSessionId: String): NativeSessionControls = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (sessionId != expectedSessionId) throw NativeContractException("Controls session id mismatch")
		val groupArray = root.optJSONArray("modelGroups") ?: throw NativeContractException("Missing model groups")
		if (groupArray.length() > 64) throw NativeContractException("Too many model groups")
		val groups = ArrayList<NativeModelCatalogGroup>(groupArray.length())
		for (groupIndex in 0 until groupArray.length()) {
			val group = groupArray.optJSONObject(groupIndex) ?: throw NativeContractException("Invalid model group")
			val modelArray = group.optJSONArray("models") ?: throw NativeContractException("Missing models")
			if (modelArray.length() > 128) throw NativeContractException("Too many models")
			val models = ArrayList<NativeModelCatalogModel>(modelArray.length())
			for (modelIndex in 0 until modelArray.length()) {
				val model = modelArray.optJSONObject(modelIndex) ?: throw NativeContractException("Invalid model")
				val effortArray = model.optJSONArray("reasoningEfforts") ?: throw NativeContractException("Missing reasoning efforts")
				if (effortArray.length() > 32) throw NativeContractException("Too many reasoning efforts")
				val efforts = ArrayList<NativeReasoningEffort>(effortArray.length())
				for (effortIndex in 0 until effortArray.length()) {
					val effort = effortArray.optJSONObject(effortIndex) ?: throw NativeContractException("Invalid effort")
					efforts += NativeReasoningEffort(requiredString(effort, "id", MAX_STATUS), requiredString(effort, "name", MAX_TITLE))
				}
				models += NativeModelCatalogModel(
					id = requiredString(model, "id", MAX_TITLE),
					name = requiredString(model, "name", MAX_TITLE),
					description = optionalText(model, "description", MAX_CWD),
					reasoningEfforts = efforts,
					defaultReasoningEffort = optionalString(model, "defaultReasoningEffort", MAX_STATUS),
				)
			}
			groups += NativeModelCatalogGroup(requiredString(group, "id", MAX_TITLE), requiredString(group, "name", MAX_TITLE), models)
		}
		val optionArray = root.optJSONArray("permissionOptions") ?: throw NativeContractException("Missing permission options")
		if (optionArray.length() > 64) throw NativeContractException("Too many permission options")
		val options = ArrayList<NativePermissionOption>(optionArray.length())
		for (index in 0 until optionArray.length()) {
			val option = optionArray.optJSONObject(index) ?: throw NativeContractException("Invalid permission option")
			options += NativePermissionOption(
				requiredString(option, "value", MAX_TITLE), requiredString(option, "name", MAX_TITLE), optionalText(option, "description", MAX_CWD),
			)
		}
		NativeSessionControls(
			sessionId = sessionId,
			asOfSeq = optionalSequence(root, "asOfSeq"),
			lastUsedModel = optionalModelSelection(root, "lastUsedModel"),
			pendingModel = optionalModelSelection(root, "pendingModel"),
			currentPermission = optionalString(root, "currentPermission", MAX_TITLE),
			defaultModel = requiredModelSelection(root, "defaultModel"),
			modelGroups = groups,
			modelFailureCount = requiredInt(root, "modelFailureCount", 0, 1_000_000),
			defaultPermission = requiredString(root, "defaultPermission", MAX_TITLE),
			permissionOptions = options,
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid session controls response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid session controls response")
	}

	fun parseModelMutation(body: String, expectedSessionId: String): NativeModelMutationReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		if (requiredString(root, "sessionId", MAX_ID) != expectedSessionId || !requiredBoolean(root, "accepted")) {
			throw NativeContractException("Invalid model receipt")
		}
		NativeModelMutationReceipt(expectedSessionId, requiredModelSelection(root, "selected"))
	} catch (error: JSONException) {
		throw NativeContractException("Invalid model mutation response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid model mutation response")
	}

	fun parsePermissionMutation(body: String, expectedSessionId: String): NativePermissionMutationReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		if (requiredString(root, "sessionId", MAX_ID) != expectedSessionId || !requiredBoolean(root, "accepted")) {
			throw NativeContractException("Invalid permission receipt")
		}
		NativePermissionMutationReceipt(expectedSessionId, requiredString(root, "currentValue", MAX_TITLE))
	} catch (error: JSONException) {
		throw NativeContractException("Invalid permission mutation response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid permission mutation response")
	}

	fun parseCreatedSession(body: String): NativeMutationReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (!sessionIdPattern.matches(sessionId) || !requiredBoolean(root, "accepted")) {
			throw NativeContractException("Invalid create receipt")
		}
		NativeMutationReceipt(sessionId = sessionId, requestId = null, accepted = true)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid create response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid create response")
	}

	fun parseInteractionReceipt(body: String, expectedSessionId: String, expectedEventId: String): NativeInteractionReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		val eventId = requiredString(root, "eventId", MAX_ID)
		if (sessionId != expectedSessionId || eventId != expectedEventId || !requiredBoolean(root, "accepted")
			|| requiredBoolean(root, "closureObserved")) {
			throw NativeContractException("Invalid interaction receipt")
		}
		NativeInteractionReceipt(sessionId, eventId, accepted = true, closureObserved = false)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid interaction response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid interaction response")
	}

	fun parseMutation(body: String, expectedSessionId: String, expectedRequestId: String? = null): NativeMutationReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (sessionId != expectedSessionId || !sessionIdPattern.matches(sessionId) || requiredBoolean(root, "accepted") != true) {
			throw NativeContractException("Invalid mutation receipt")
		}
		val requestId = optionalString(root, "requestId", 36)
		if (requestId != expectedRequestId) throw NativeContractException("Mutation request id mismatch")
		NativeMutationReceipt(sessionId = sessionId, requestId = requestId, accepted = true)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid mutation response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid mutation response")
	}

	fun parseAttachmentUpload(body: String, expectedSessionId: String): NativeAttachmentUploadReceipt = try {
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		val receiptId = optionalRequestId(root, "receiptId")
		if (sessionId != expectedSessionId || receiptId == null) throw NativeContractException("Invalid attachment receipt identity")
		val attachment = parseTimelineAttachment(root)
		NativeAttachmentUploadReceipt(
			sessionId = sessionId,
			receiptId = receiptId,
			kind = attachment.kind,
			attachmentId = attachment.attachmentId,
			name = attachment.name,
			bytes = attachment.bytes,
			mediaType = attachment.mediaType,
			width = attachment.width,
			height = attachment.height,
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid attachment upload response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid attachment upload response")
	}

	fun parseSessionSnapshot(body: String, expectedSessionId: String): NativeTimelineSnapshot = try {
		if (!sessionIdPattern.matches(expectedSessionId)) throw NativeContractException("Invalid session id")
		val root = JSONObject(body)
		requireEnvelope(root)
		val sessionId = requiredString(root, "sessionId", MAX_ID)
		if (sessionId != expectedSessionId || !sessionIdPattern.matches(sessionId)) {
			throw NativeContractException("Snapshot session id mismatch")
		}
		val cursor = requiredLong(root, "cursor", -1L, MAX_SAFE_INTEGER)
		val hasMore = requiredBoolean(root, "hasMore")
		val entries = root.optJSONArray("entries") ?: throw NativeContractException("Missing snapshot entries")
		val count = requiredInt(root, "count", 0, MAX_ENTRIES)
		if (entries.length() > MAX_ENTRIES || entries.length() != count) {
			throw NativeContractException("Invalid snapshot entry count")
		}
		val diagnostics = requiredObject(root, "diagnostics")
		val ignoredRecords = requiredInt(diagnostics, "ignoredRecords", 0, 1_000_000)
		val omittedEntries = requiredInt(diagnostics, "omittedEntries", 0, 1_000_000)
		val truncatedTextEntries = requiredInt(diagnostics, "truncatedTextEntries", 0, MAX_ENTRIES)
		val messages = ArrayList<NativeTimelineMessage>(entries.length())
		var totalText = 0
		for (index in 0 until entries.length()) {
			val entry = entries.optJSONObject(index) ?: throw NativeContractException("Invalid snapshot entry")
			val role = requiredString(entry, "role", 16)
			val status = requiredString(entry, "status", 16)
			if (role !in timelineRoles || status !in timelineStatuses) {
				throw NativeContractException("Invalid snapshot entry role/status")
			}
			val text = entry.opt("text") as? String ?: throw NativeContractException("Missing snapshot text")
			if (text.length > MAX_ENTRY_TEXT) throw NativeContractException("Snapshot entry text too large")
			totalText += text.length
			if (totalText > MAX_TOTAL_TEXT) throw NativeContractException("Snapshot text too large")
			messages += NativeTimelineMessage(
				id = requiredString(entry, "id", MAX_ID),
				seq = requiredLong(entry, "seq", 0L, MAX_SAFE_INTEGER),
				role = role,
				timestamp = requiredLong(entry, "timestamp", 0L, MAX_SAFE_INTEGER),
				status = status,
				text = text,
				textTruncated = requiredBoolean(entry, "textTruncated"),
				reasoning = optionalText(entry, "reasoning", MAX_ENTRY_TEXT),
				reasoningTruncated = optionalBoolean(entry, "reasoningTruncated") == true,
				toolName = optionalString(entry, "toolName", MAX_TITLE),
				callId = optionalString(entry, "callId", MAX_ID),
				arguments = optionalText(entry, "arguments", MAX_ENTRY_TEXT),
				argumentsTruncated = optionalBoolean(entry, "argumentsTruncated") == true,
				resultIsError = optionalBoolean(entry, "resultIsError"),
				requestId = optionalRequestId(entry, "requestId"),
				attachments = parseTimelineAttachments(entry),
			)
		}
		NativeTimelineSnapshot(
			sessionId = sessionId,
			cursor = cursor,
			hasMore = hasMore,
			messages = messages,
			ignoredRecords = ignoredRecords,
			omittedEntries = omittedEntries,
			truncatedTextEntries = truncatedTextEntries,
		)
	} catch (error: JSONException) {
		throw NativeContractException("Invalid session snapshot response")
	} catch (error: IllegalArgumentException) {
		throw NativeContractException("Invalid session snapshot response")
	}

	/** Extract only a fixed error code; never surface or log an upstream response body. */
	fun errorCode(body: String, httpStatus: Int): String = try {
		val root = JSONObject(body)
		val error = root.optJSONObject("error")
		val code = error?.opt("code") as? String
		if (root.optBoolean("ok", true) == false && code != null && code.length in 1..MAX_STATUS) {
			code
		} else {
			"http-$httpStatus"
		}
	} catch (_: Exception) {
		"http-$httpStatus"
	}

	private fun parseTimelineAttachments(root: JSONObject): List<NativeTimelineAttachment> {
		val array = root.optJSONArray("attachments") ?: return emptyList()
		if (array.length() > 16) throw NativeContractException("Too many timeline attachments")
		return ArrayList<NativeTimelineAttachment>(array.length()).apply {
			for (index in 0 until array.length()) {
				val value = array.optJSONObject(index) ?: throw NativeContractException("Invalid timeline attachment")
				add(parseTimelineAttachment(value))
			}
		}
	}

	private fun parseTimelineAttachment(root: JSONObject): NativeTimelineAttachment {
		val kind = requiredString(root, "kind", 8)
		if (kind != "file" && kind != "image") throw NativeContractException("Invalid attachment kind")
		val name = optionalString(root, "name", MAX_TITLE)
		val mediaType = optionalString(root, "mediaType", 32)
		val width = optionalSequence(root, "width")
		val height = optionalSequence(root, "height")
		if (kind == "file" && name == null) throw NativeContractException("File attachment requires a name")
		if (kind == "image" && (mediaType !in imageMediaTypes || width == null || height == null)) {
			throw NativeContractException("Invalid image attachment metadata")
		}
		return NativeTimelineAttachment(
			kind = kind,
			attachmentId = requiredString(root, "attachmentId", MAX_ID),
			name = name,
			bytes = requiredLong(root, "bytes", 0L, MAX_SAFE_INTEGER),
			mediaType = mediaType,
			width = width,
			height = height,
		)
	}

	private fun optionalRequestId(root: JSONObject, name: String): String? {
		val value = optionalString(root, name, 36) ?: return null
		if (!requestIdPattern.matches(value)) throw NativeContractException("Invalid $name")
		return value
	}

	private fun parseModelSelection(value: JSONObject): NativeModelSelection = NativeModelSelection(
		provider = requiredString(value, "provider", MAX_TITLE),
		model = requiredString(value, "model", MAX_TITLE),
		reasoningEffort = optionalString(value, "reasoningEffort", MAX_STATUS),
	)

	private fun requiredModelSelection(root: JSONObject, name: String): NativeModelSelection =
		parseModelSelection(requiredObject(root, name))

	private fun optionalModelSelection(root: JSONObject, name: String): NativeModelSelection? =
		if (!root.has(name) || root.isNull(name)) null else parseModelSelection(requiredObject(root, name))

	private fun parseQuestionItems(root: JSONObject): List<NativeQuestionItem> {
		val array = root.optJSONArray("questions") ?: throw NativeContractException("Missing questions")
		if (array.length() !in 1..16) throw NativeContractException("Invalid question count")
		val result = ArrayList<NativeQuestionItem>(array.length())
		val ids = HashSet<String>()
		for (index in 0 until array.length()) {
			val item = array.optJSONObject(index) ?: throw NativeContractException("Invalid question item")
			val id = requiredString(item, "id", MAX_ID)
			if (!ids.add(id)) throw NativeContractException("Duplicate question id")
			val optionArray = item.optJSONArray("options") ?: throw NativeContractException("Missing question options")
			if (optionArray.length() > 32) throw NativeContractException("Too many question options")
			val options = ArrayList<NativeQuestionOption>(optionArray.length())
			val labels = HashSet<String>()
			for (optionIndex in 0 until optionArray.length()) {
				val option = optionArray.optJSONObject(optionIndex) ?: throw NativeContractException("Invalid question option")
				val label = requiredString(option, "label", 512)
				if (!labels.add(label)) throw NativeContractException("Duplicate option label")
				options += NativeQuestionOption(label, optionalText(option, "description", 4_096))
			}
			val plan = item.optJSONObject("planReview")
			val approve = if (plan == null) null else requiredString(plan, "approve", 512)
			if (approve != null && approve !in labels) throw NativeContractException("Invalid plan approve option")
			result += NativeQuestionItem(
				id = id,
				question = requiredString(item, "question", 4_096),
				detail = optionalText(item, "detail", 16_384),
				header = optionalString(item, "header", MAX_TITLE),
				multiSelect = requiredBoolean(item, "multiSelect"),
				options = options,
				planReviewApprove = approve,
				planReviewCallId = if (plan == null) null else optionalString(plan, "callId", MAX_ID),
			)
		}
		return result
	}

	private fun parseDirectoryEntries(array: JSONArray, maximum: Int): List<NativeDirectoryEntry> {
		if (array.length() > maximum) throw NativeContractException("Too many directory entries")
		val result = ArrayList<NativeDirectoryEntry>(array.length())
		for (index in 0 until array.length()) {
			val entry = array.optJSONObject(index) ?: throw NativeContractException("Invalid directory entry")
			result += NativeDirectoryEntry(
				name = requiredString(entry, "name", MAX_TITLE),
				path = requiredString(entry, "path", MAX_CWD),
				hidden = requiredBoolean(entry, "hidden"),
			)
		}
		return result
	}

	private fun parseSession(item: JSONObject): NativeSessionSummary {
		val id = requiredString(item, "id", MAX_ID)
		return NativeSessionSummary(
			id = id,
			title = optionalString(item, "title", MAX_TITLE),
			updatedAt = optionalTimestamp(item),
			cwd = optionalString(item, "cwd", MAX_CWD),
			agentAvailable = optionalBoolean(item, "agentAvailable"),
			running = optionalBoolean(item, "running"),
			blank = optionalBoolean(item, "blank"),
			formatStatus = optionalString(item, "formatStatus", MAX_STATUS),
			origin = optionalString(item, "origin", MAX_STATUS),
			parentSessionId = optionalString(item, "parentSessionId", MAX_ID),
		)
	}

	private fun requireEnvelope(root: JSONObject) {
		if (root.opt("ok") != true || root.opt("apiVersion") != "v1") {
			throw NativeContractException("Unsupported Native API envelope")
		}
	}

	private fun requiredObject(root: JSONObject, name: String): JSONObject =
		root.optJSONObject(name) ?: throw NativeContractException("Missing $name")

	private fun requiredObjectArray(root: JSONObject, name: String): JSONArray =
		root.optJSONArray(name) ?: throw NativeContractException("Missing $name")

	private fun optionalCapability(root: JSONObject, name: String): Boolean =
		if (root.has(name)) requiredBoolean(root, name) else false

	private fun requiredString(root: JSONObject, name: String, maxLength: Int): String {
		val value = root.opt(name) as? String ?: throw NativeContractException("Missing $name")
		if (value.isEmpty() || value.length > maxLength) throw NativeContractException("Invalid $name")
		return value
	}

	private fun optionalText(root: JSONObject, name: String, maxLength: Int): String? {
		if (!root.has(name) || root.isNull(name)) return null
		val value = root.opt(name) as? String ?: throw NativeContractException("Invalid $name")
		if (value.length > maxLength) throw NativeContractException("Invalid $name")
		return value
	}

	private fun optionalString(root: JSONObject, name: String, maxLength: Int): String? {
		if (!root.has(name) || root.isNull(name)) return null
		val value = root.opt(name) as? String ?: throw NativeContractException("Invalid $name")
		if (value.isEmpty() || value.length > maxLength) throw NativeContractException("Invalid $name")
		return value
	}

	private fun requiredLong(root: JSONObject, name: String, min: Long, max: Long): Long {
		val number = root.opt(name) as? Number ?: throw NativeContractException("Missing $name")
		val doubleValue = number.toDouble()
		if (!doubleValue.isFinite() || doubleValue % 1.0 != 0.0) {
			throw NativeContractException("Invalid $name")
		}
		val value = number.toLong()
		if (value < min || value > max || doubleValue != value.toDouble()) {
			throw NativeContractException("Invalid $name")
		}
		return value
	}

	private fun requiredInt(root: JSONObject, name: String, min: Int, max: Int): Int =
		requiredLong(root, name, min.toLong(), max.toLong()).toInt()

	private fun optionalSequence(root: JSONObject, name: String): Long? =
		if (!root.has(name) || root.isNull(name)) null else requiredLong(root, name, 0L, MAX_SAFE_INTEGER)

	private fun requiredBoolean(root: JSONObject, name: String): Boolean =
		root.opt(name) as? Boolean ?: throw NativeContractException("Missing $name")

	private fun optionalBoolean(root: JSONObject, name: String): Boolean? {
		if (!root.has(name) || root.isNull(name)) return null
		return root.opt(name) as? Boolean ?: throw NativeContractException("Invalid $name")
	}

	private fun optionalTimestamp(root: JSONObject): String? {
		if (!root.has("updatedAt") || root.isNull("updatedAt")) return null
		return when (val value = root.opt("updatedAt")) {
			is String -> value.takeIf { it.length <= MAX_TIMESTAMP }
				?: throw NativeContractException("Invalid updatedAt")
			is Number -> value.toString()
			else -> throw NativeContractException("Invalid updatedAt")
		}
	}
}
