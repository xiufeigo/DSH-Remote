package top.d1studio.dshremote.nativeui

/** Native API v1 DTOs and pure timeline reducers. No Android dependencies: kept JVM-testable. */
data class NativeHello(
	val apiVersion: String,
	val sessionList: Boolean,
	val sessionDetail: Boolean,
	val sessionHistory: Boolean,
	val sessionEvents: Boolean,
	val sessionCreate: Boolean,
	val sessionPrompt: Boolean,
	val sessionCancel: Boolean,
	val eventAck: Boolean,
	val eventResume: Boolean,
	val realtimeTokenDelta: Boolean,
	val approvals: Boolean,
	val userQuestions: Boolean,
	val sessionControls: Boolean,
	val modelSelection: Boolean,
	val permissionSelection: Boolean,
	val attachmentUpload: Boolean,
	val imageDownload: Boolean,
	val directoryBrowser: Boolean,
	val workspaceFiles: Boolean,
	val hostSettings: Boolean,
	val hostSettingsMutation: Boolean,
	val fallbackToWebView: Boolean,
	val upstreamStatus: String,
	val managedSession: Boolean,
)

data class NativeSessionSummary(
	val id: String,
	val title: String?,
	val updatedAt: String?,
	val cwd: String?,
	val agentAvailable: Boolean?,
	val running: Boolean?,
	val blank: Boolean?,
	val formatStatus: String?,
) {
	val displayTitle: String
		get() = title?.takeIf { it.isNotBlank() }
			?: cwd?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
			?: id
}

data class NativeSessionsPage(
	val apiVersion: String,
	val sessions: List<NativeSessionSummary>,
)

data class NativeDirectoryEntry(val name: String, val path: String, val hidden: Boolean)

data class NativeDirectoryListing(
	val path: String,
	val home: String,
	val crumbs: List<NativeDirectoryEntry>,
	val entries: List<NativeDirectoryEntry>,
	val truncated: Boolean,
)

data class NativeHostSettingsNamespace(
	val ns: String,
	val autoGenerate: Boolean,
	val revision: Long,
	val userOverride: Boolean,
	val secretCount: Int,
)

data class NativeHostSettingsDirectory(
	val hostWritable: Boolean,
	val mutationsEnabled: Boolean,
	val namespaces: List<NativeHostSettingsNamespace>,
)

data class NativeHostSettingOption(val value: String, val label: String)

data class NativeHostSettingField(
	val path: List<String>,
	val label: String,
	val description: String?,
	val kind: String,
	val valueJson: String?,
	val options: List<NativeHostSettingOption>,
	val secretSet: Boolean?,
	val overridden: Boolean,
) {
	val pathKey: String get() = nativeHostSettingsPathKey(path)
	val editable: Boolean get() = kind in setOf("boolean", "number", "string", "enum")
}

data class NativeHostSettingsDetail(
	val ns: String,
	val revision: Long,
	val hostWritable: Boolean,
	val mutationsEnabled: Boolean,
	val fields: List<NativeHostSettingField>,
	val truncated: Boolean,
)

data class NativeWorkspaceFileEntry(
	val name: String,
	val path: String,
	val type: String,
	val size: Long? = null,
)

data class NativeWorkspaceFileListing(
	val sessionId: String,
	val path: String,
	val root: Boolean,
	val entries: List<NativeWorkspaceFileEntry>,
	val truncated: Boolean,
)

data class NativeWorkspaceFileChunk(
	val data: ByteArray,
	val offset: Long,
	val size: Long,
	val eof: Boolean,
	val version: String,
)

data class NativeSessionSnapshot(
	val hello: NativeHello,
	val sessions: List<NativeSessionSummary>,
)

data class NativeTimelineAttachment(
	val kind: String,
	val attachmentId: String,
	val name: String? = null,
	val bytes: Long,
	val mediaType: String? = null,
	val width: Long? = null,
	val height: Long? = null,
)

data class NativeTimelineMessage(
	val id: String,
	val seq: Long,
	val role: String,
	val timestamp: Long,
	val status: String,
	val text: String,
	val textTruncated: Boolean,
	val reasoning: String? = null,
	val reasoningTruncated: Boolean = false,
	val toolName: String? = null,
	val callId: String? = null,
	val arguments: String? = null,
	val argumentsTruncated: Boolean = false,
	val resultIsError: Boolean? = null,
	val requestId: String? = null,
	val attachments: List<NativeTimelineAttachment> = emptyList(),
)

data class NativeTimelineSnapshot(
	val sessionId: String,
	val cursor: Long,
	val hasMore: Boolean,
	val messages: List<NativeTimelineMessage>,
	val ignoredRecords: Int,
	val omittedEntries: Int,
	val truncatedTextEntries: Int,
)

data class NativeMutationReceipt(
	val sessionId: String,
	val requestId: String?,
	val accepted: Boolean,
)

data class NativeAttachmentUploadReceipt(
	val sessionId: String,
	val receiptId: String,
	val kind: String,
	val attachmentId: String,
	val name: String?,
	val bytes: Long,
	val mediaType: String?,
	val width: Long?,
	val height: Long?,
)

sealed interface NativeTimelineEvent

data class NativeTimelineSnapshotEvent(val snapshot: NativeTimelineSnapshot) : NativeTimelineEvent

data class NativeTimelineEntryEvent(
	val sessionId: String,
	val operation: String,
	val replaceStartSeq: Long?,
	val replaceEndSeq: Long?,
	val entry: NativeTimelineMessage,
) : NativeTimelineEvent

data class NativeTimelineActivityEvent(
	val sessionId: String,
	val seq: Long,
	val state: String,
) : NativeTimelineEvent

data class NativeTimelineStreamError(val code: String) : NativeTimelineEvent

data class NativeApprovalRequest(
	val sessionId: String,
	val clientId: String,
	val eventId: String,
	val toolName: String,
	val callId: String?,
	val reason: String?,
) : NativeTimelineEvent

data class NativeApprovalCancel(val sessionId: String, val eventId: String) : NativeTimelineEvent

data class NativeInteractionCancel(val sessionId: String, val eventId: String) : NativeTimelineEvent

data class NativeQuestionOption(val label: String, val description: String?)

data class NativeQuestionItem(
	val id: String,
	val question: String,
	val detail: String?,
	val header: String?,
	val multiSelect: Boolean,
	val options: List<NativeQuestionOption>,
	val planReviewApprove: String?,
	val planReviewCallId: String?,
)

data class NativeQuestionRequest(
	val sessionId: String,
	val clientId: String,
	val eventId: String,
	val questions: List<NativeQuestionItem>,
) : NativeTimelineEvent

data class NativeQuestionDraft(
	val selected: Set<String> = emptySet(),
	val custom: String = "",
)

data class NativeQuestionAnswer(
	val id: String,
	val selected: List<String>,
	val custom: String?,
)

data class NativeModelSelection(
	val provider: String,
	val model: String,
	val reasoningEffort: String? = null,
)

data class NativeReasoningEffort(val id: String, val name: String)

data class NativeModelCatalogModel(
	val id: String,
	val name: String,
	val description: String?,
	val reasoningEfforts: List<NativeReasoningEffort>,
	val defaultReasoningEffort: String?,
)

data class NativeModelCatalogGroup(val id: String, val name: String, val models: List<NativeModelCatalogModel>)

data class NativePermissionOption(val value: String, val name: String, val description: String?)

data class NativeSessionControls(
	val sessionId: String,
	val asOfSeq: Long?,
	val lastUsedModel: NativeModelSelection?,
	val pendingModel: NativeModelSelection?,
	val currentPermission: String?,
	val defaultModel: NativeModelSelection,
	val modelGroups: List<NativeModelCatalogGroup>,
	val modelFailureCount: Int,
	val defaultPermission: String,
	val permissionOptions: List<NativePermissionOption>,
) {
	val effectiveModel: NativeModelSelection
		get() = pendingModel ?: lastUsedModel ?: defaultModel
}

data class NativeModelMutationReceipt(val sessionId: String, val selected: NativeModelSelection)
data class NativePermissionMutationReceipt(val sessionId: String, val currentValue: String)

data class NativeControlsInvalidate(
	val sessionId: String,
	val catalog: Boolean,
	val seq: Long?,
) : NativeTimelineEvent

data class NativeInteractionReceipt(
	val sessionId: String,
	val eventId: String,
	val accepted: Boolean,
	val closureObserved: Boolean,
)

fun mergeNativeHistoryPage(
	current: NativeTimelineSnapshot,
	older: NativeTimelineSnapshot,
): NativeTimelineSnapshot {
	require(current.sessionId == older.sessionId)
	val existingIds = current.messages.mapTo(HashSet()) { it.id }
	val existingSeqs = current.messages.mapTo(HashSet()) { it.seq }
	val additions = older.messages.filterNot { it.id in existingIds || it.seq in existingSeqs }
	return current.copy(
		messages = (additions + current.messages).sortedBy { it.seq }.takeLast(MAX_NATIVE_LIVE_MESSAGES),
		hasMore = older.hasMore,
		ignoredRecords = current.ignoredRecords + older.ignoredRecords,
		truncatedTextEntries = current.truncatedTextEntries + older.truncatedTextEntries,
	)
}

fun applyNativeTimelineEntry(
	snapshot: NativeTimelineSnapshot,
	event: NativeTimelineEntryEvent,
): NativeTimelineSnapshot {
	require(snapshot.sessionId == event.sessionId)
	val remaining = snapshot.messages.filterNot { current ->
		current.id == event.entry.id || current.seq == event.entry.seq ||
			(event.operation == "replace" && event.replaceStartSeq != null && event.replaceEndSeq != null &&
				current.seq in event.replaceStartSeq..event.replaceEndSeq)
	}
	val messages = (remaining + event.entry).sortedBy { it.seq }.takeLast(MAX_NATIVE_LIVE_MESSAGES)
	return snapshot.copy(messages = messages, cursor = maxOf(snapshot.cursor, event.entry.seq))
}

private const val MAX_NATIVE_LIVE_MESSAGES = 500

/** Fixed, non-secret error information suitable for the read-only screen. */
class NativeApiException(
	val code: String,
	val httpStatus: Int?,
	message: String,
) : Exception(message)

class NativeContractException(message: String) : Exception(message)

fun filterNativeSessions(
	sessions: List<NativeSessionSummary>,
	query: String,
): List<NativeSessionSummary> {
	val needle = query.trim()
	if (needle.isEmpty()) return sessions
	return sessions.filter { session ->
		session.displayTitle.contains(needle, ignoreCase = true) ||
			session.id.contains(needle, ignoreCase = true) ||
			session.cwd?.contains(needle, ignoreCase = true) == true
	}
}
