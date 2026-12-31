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
	val origin: String? = null,
	val parentSessionId: String? = null,
	val lastTurnStatus: String? = null,
	val pendingInteraction: String? = null,
	val hasActiveSchedule: Boolean = false,
) {
	val displayTitle: String
		get() = if (blank == true) "新会话" else title?.takeIf { it.isNotBlank() } ?: "未命名"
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
	val uiAgentPresetChatEnabled: Boolean? = null,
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
	val turnNumber: Int? = null,
)

data class NativeTimelineSnapshot(
	val sessionId: String,
	val cursor: Long,
	val hasMore: Boolean,
	val messages: List<NativeTimelineMessage>,
	val ignoredRecords: Int,
	val omittedEntries: Int,
	val truncatedTextEntries: Int,
	val pageStartSeq: Long? = null,
	val pageTurns: List<NativeTurnEventMeta> = emptyList(),
	val historyExpanded: Boolean = false,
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

data class NativePermissionOption(
	val value: String,
	val name: String,
	val description: String?,
	val requiresConfirmation: Boolean = false,
)

data class NativeAgentPresetOption(
	val id: String,
	val isDefault: Boolean,
	val name: String? = null,
	val description: String? = null,
	val broken: String? = null,
)

data class NativeAgentPresetRoster(
	val presets: List<NativeAgentPresetOption> = emptyList(),
	val legacyEnabled: Boolean = false,
	val legacyAvailable: Boolean = false,
)

data class NativeAutoReviewBadge(
	val decider: String,
	val outcome: String,
	val risk: String? = null,
	val markLabel: String? = null,
	val summary: String,
)

data class NativeQueuedMessageItem(
	val id: String,
	val lane: String,
	val text: String,
	val hasNonText: Boolean = false,
	val attachments: List<NativeTimelineAttachment> = emptyList(),
)

data class NativeAccountNotificationAction(
	val label: String,
	val style: String = "outline",
	val targetType: String = "dismiss",
)

data class NativeAccountNotification(
	val id: String,
	val title: String,
	val body: String? = null,
	val displayUntil: String? = null,
	val actions: List<NativeAccountNotificationAction> = emptyList(),
)

private val BUILT_IN_AGENT_PRESET_IDS = setOf("ptc", "chat", "standard", "cordis", "minimal")

fun isBuiltInAgentPreset(option: NativeAgentPresetOption): Boolean =
	option.id.trim() in BUILT_IN_AGENT_PRESET_IDS

fun selectableAgentPresets(roster: NativeAgentPresetRoster?): List<NativeAgentPresetOption> {
	val healthy = roster?.presets?.filter { it.broken == null }.orEmpty()
	if (healthy.isNotEmpty()) return healthy
	return listOf(
		NativeAgentPresetOption(id = "standard", isDefault = true),
		NativeAgentPresetOption(id = "chat", isDefault = false),
	)
}

fun resolveAgentPresetLabel(presetId: String?, roster: NativeAgentPresetRoster? = null): String {
	val id = presetId?.trim().orEmpty()
	if (id.isEmpty()) {
		val defId = roster?.presets?.firstOrNull { it.isDefault && it.broken == null }?.id
		return if (defId != null) resolveAgentPresetLabel(defId, roster) else "标准模式"
	}
	return when (id) {
		"ptc" -> "智能体模式"
		"chat" -> "聊天模式"
		"minimal" -> "极简模式"
		"standard", "cordis" -> if (roster?.presets?.any { it.id == "ptc" } == true) "传统模式" else "标准模式"
		else -> roster?.presets?.firstOrNull { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: id
	}
}

fun resolveAgentPresetDescription(presetId: String, roster: NativeAgentPresetRoster? = null): String = when (presetId.trim()) {
	"ptc" -> "编写代码、撰写文档、分析数据。开启「自动电脑操作」后，智能体还可以操作你授权的应用。"
	"chat" -> "接近 DeepSeek 网页端的对话体验：按需联网搜索、阅读链接后作答。不读写文件，也不运行命令。"
	"minimal" -> "Agent 使用终端和图片读取工具，并支持上下文压缩，适合测试和对比其基础表现。"
	"standard", "cordis" -> if (roster?.presets?.any { it.id == "ptc" } == true) {
		"Agent 直接调用工具来检索资料、编辑文件和运行命令，适用于依赖直接调用工具的工作流。"
	} else {
		"读写文件、运行命令并完成任务"
	}
	else -> roster?.presets?.firstOrNull { it.id == presetId }?.description?.takeIf { it.isNotBlank() } ?: "暂无描述。"
}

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

data class NativeToolDiffHunk(
	val path: String,
	val oldText: String? = null,
	val newText: String? = null,
)

data class NativeToolWebSource(
	val title: String? = null,
	val url: String,
)

data class NativeToolResultMeta(
	val diffs: List<NativeToolDiffHunk> = emptyList(),
	val lines: Int? = null,
	val totalLines: Int? = null,
	val files: List<String> = emptyList(),
	val sources: List<NativeToolWebSource> = emptyList(),
	val answer: String? = null,
	val statusCode: Int? = null,
	val cwd: String? = null,
	val errorCode: String? = null,
	val errorMessage: String? = null,
	val exitCode: Int? = null,
	val truncated: Boolean = false,
)

data class NativeDelivery(val path: String, val description: String? = null)

internal fun List<NativeDelivery>.mergeDeliveries(newer: List<NativeDelivery>): List<NativeDelivery> =
	if (isEmpty()) newer else if (newer.isEmpty()) this else (this + newer).associateBy { it.path }.values.toList().takeLast(100)

data class NativeTurnEventMeta(
	val turn: Int,
	val seq: Long,
	val startedAt: Long? = null,
	val endedAt: Long? = null,
	val status: String = "running",
	val errorCode: String? = null,
	val errorMessage: String? = null,
	val retryable: Boolean = false,
	val inputTokens: Long = 0L,
	val outputTokens: Long = 0L,
	val cacheReadTokens: Long = 0L,
	val cacheWriteTokens: Long = 0L,
	val reasoningTokens: Long? = null,
	val totalTokens: Long = 0L,
	val routes: List<Pair<String, String>> = emptyList(),
	val stepCount: Int = 0,
	val toolMs: Long = 0L,
	val llmMs: Long = 0L,
	val deliveries: List<NativeDelivery> = emptyList(),
)

data class NativeTokenUsageProjection(
	val uncachedInputTokens: Long = 0L,
	val outputTokens: Long = 0L,
	val cacheReadTokens: Long = 0L,
	val cacheWriteTokens: Long = 0L,
	val totalTokens: Long = 0L,
) {
	val billedInputTokens: Long get() = uncachedInputTokens + cacheReadTokens + cacheWriteTokens
	val cacheHitPercent: Int?
		get() = if (billedInputTokens <= 0L) null else ((cacheReadTokens * 100.0) / billedInputTokens).toInt().coerceIn(0, 100)
}

data class NativeSessionStatsProjection(
	val turns: Int = 0,
	val steps: Int = 0,
	val llmMs: Long = 0L,
	val toolMs: Long = 0L,
	val ttftMs: Long = 0L,
	val ttftSteps: Int = 0,
	val decodeMs: Long = 0L,
	val decodeTokens: Long = 0L,
) {
	val tokensPerSecond: Double?
		get() = if (decodeMs <= 0L || decodeTokens <= 0L) null else decodeTokens / (decodeMs / 1_000.0)
}

data class NativeContextPressureProjection(
	val usedTokens: Long = 0L,
	val limitTokens: Long = 0L,
	val ratio: Double = 0.0,
) {
	val percent: Int get() = (ratio * 100.0).toInt().coerceIn(0, 100)
}

data class NativeContextBreakdownItem(
	val key: String,
	val label: String,
	val tokens: Long,
)

data class NativeTurnOutlineEntry(
	val turn: Int,
	val seq: Long,
	val prompt: String,
	val response: String,
)

data class NativeTodoItem(
	val content: String,
	val status: String,
)

data class NativePlanProjection(
	val active: Boolean,
	val pending: Boolean,
)

data class NativeSubagentSummary(
	val childSessionId: String,
	val title: String?,
	val running: Boolean,
	val mode: String?,
)

data class NativeTimelineTask(
	val id: String,
	val parent: String? = null,
	val title: String,
	val description: String = "",
	val status: String = "pending",
	val doneUnits: Double = 0.0,
	val totalUnits: Double = 1.0,
	val timeShare: Double = 1.0,
	val note: String = "",
)

data class NativeTimelineTaskTree(
	val id: String,
	val title: String,
	val description: String = "",
	val tasks: List<NativeTimelineTask> = emptyList(),
)

data class NativeTimelineReport(
	val id: String,
	val level: Int = 0,
	val startMs: Long = 0L,
	val endMs: Long = 0L,
	val source: String = "model",
	val toolCount: Int = 0,
	val progressItems: List<String> = emptyList(),
	val uncertainties: List<String> = emptyList(),
	val userActions: List<String> = emptyList(),
)

data class NativeTimelineProjection(
	val trees: List<NativeTimelineTaskTree> = emptyList(),
	val activeTreeId: String? = null,
	val reports: List<NativeTimelineReport> = emptyList(),
	val error: String? = null,
)

data class NativeSessionProjections(
	val title: String? = null,
	val agentPreset: String? = null,
	val agentPresetSelectable: String? = null,
	val workingDirectory: String? = null,
	val workingDirectoryHost: String? = null,
	val tokenUsage: NativeTokenUsageProjection? = null,
	val sessionStats: NativeSessionStatsProjection? = null,
	val contextPressure: NativeContextPressureProjection? = null,
	val contextBreakdown: List<NativeContextBreakdownItem> = emptyList(),
	val turnOutline: List<NativeTurnOutlineEntry> = emptyList(),
	val todos: List<NativeTodoItem> = emptyList(),
	val plan: NativePlanProjection? = null,
	val subagents: List<NativeSubagentSummary> = emptyList(),
	val timeline: NativeTimelineProjection? = null,
	val autoReviewByCallId: Map<String, NativeAutoReviewBadge> = emptyMap(),
	val hasAutoReviewProjection: Boolean = false,
	val inboxItems: List<NativeQueuedMessageItem> = emptyList(),
	val hasInboxProjection: Boolean = false,
	val admittingMessages: List<NativeTimelineMessage> = emptyList(),
	val hasAdmittingProjection: Boolean = false,
)

data class NativeStreamingDraft(
	val attemptId: String,
	val startedAfterSeq: Long,
	val turn: Int,
	val step: Int,
	val text: String = "",
	val reasoning: String = "",
	val toolCallNames: List<String> = emptyList(),
	val active: Boolean = true,
)

data class NativeWorkspaceView(
	val workspaceId: String,
	val path: String,
	val title: String,
	val sessionIds: List<String>,
	val createdAt: String? = null,
	val updatedAt: String? = null,
)

data class NativeWorkspaceState(
	val items: List<NativeWorkspaceView> = emptyList(),
	val archivedSessionIds: Set<String> = emptySet(),
	val pinnedSessionIds: List<String> = emptyList(),
	val ready: Boolean = false,
)

sealed interface NativeWorkspaceFollowEvent {
	data class Baseline(val state: NativeWorkspaceState) : NativeWorkspaceFollowEvent
	data class Replace(val state: NativeWorkspaceState) : NativeWorkspaceFollowEvent
	data class Upsert(val workspace: NativeWorkspaceView) : NativeWorkspaceFollowEvent
	data class Remove(val workspaceId: String) : NativeWorkspaceFollowEvent
	data class Order(val workspaceIds: List<String>) : NativeWorkspaceFollowEvent
	data class Archived(val archivedSessionIds: Set<String>) : NativeWorkspaceFollowEvent
	data class Pinned(val pinnedSessionIds: List<String>) : NativeWorkspaceFollowEvent
}

data class NativeTimelineProjectionsEvent(
	val sessionId: String,
	val projections: NativeSessionProjections,
) : NativeTimelineEvent

data class NativeTimelineTitleEvent(
	val sessionId: String,
	val title: String,
) : NativeTimelineEvent

data class NativeTimelineAssistantStreamEvent(
	val sessionId: String,
	val kind: String,
	val attemptId: String,
	val startedAfterSeq: Long = -1L,
	val turn: Int = 0,
	val step: Int = 0,
	val textDelta: String? = null,
	val reasoningDelta: String? = null,
	val toolCallName: String? = null,
	val committedSeq: Long? = null,
) : NativeTimelineEvent

data class NativeTimelineToolMetaEvent(
	val sessionId: String,
	val callId: String,
	val meta: NativeToolResultMeta,
) : NativeTimelineEvent

data class NativeTimelineTurnEvent(
	val sessionId: String,
	val phase: String,
	val meta: NativeTurnEventMeta,
) : NativeTimelineEvent

data class NativeTimelineBootstrapEvent(
	val sessionId: String,
	val snapshot: NativeTimelineSnapshot,
	val projections: NativeSessionProjections? = null,
	val toolMetas: Map<String, NativeToolResultMeta> = emptyMap(),
	val turns: List<NativeTurnEventMeta> = emptyList(),
	val initialRunning: Boolean = false,
	val streamingDraft: NativeStreamingDraft? = null,
) : NativeTimelineEvent

data class NativeWorkspaceFileText(
	val absolutePath: String,
	val version: String,
	val offset: Int,
	val text: String,
	val lines: Int,
	val eof: Boolean,
	val totalBytes: Long? = null,
)

data class NativeWorkspaceSearchMatch(
	val path: String,
	val type: String,
)

data class NativeWorkspaceSearchResult(
	val matches: List<NativeWorkspaceSearchMatch>,
	val truncated: Boolean,
	val incomplete: Boolean,
)

data class NativeAccountState(
	val status: String,
	val usageUrl: String? = null,
	val topUpUrl: String? = null,
)

data class NativeAccountProfile(
	val id: String? = null,
	val name: String? = null,
	val contact: String? = null,
	val avatarUrl: String? = null,
)

data class NativeAccountWallet(
	val currency: String,
	val balance: String,
	val bonus: Boolean = false,
)

data class NativeAccountBalance(
	val wallets: List<NativeAccountWallet> = emptyList(),
)

data class NativeCredentialRefInfo(
	val ref: String,
	val configured: Boolean,
	val source: String? = null,
	val writable: Boolean = false,
	val masked: String? = null,
)

data class NativeConfigurableProvider(
	val id: String,
	val name: String,
	val envRef: String? = null,
	val baseUrl: String? = null,
	val configured: Boolean = false,
)

data class NativePluginRowInfo(
	val rowId: String,
	val moduleName: String,
	val displayName: String,
	val description: String? = null,
	val iconDataUrl: String? = null,
	val entryId: String? = null,
)

data class NativeRuntimePluginInfo(
	val entryId: String,
	val moduleName: String,
	val enabled: Boolean,
	val phase: String? = null,
	val patchId: String? = null,
	val readOnlyReason: String? = null,
)

data class NativePluginBundleInfo(
	val name: String,
	val displayName: String,
	val description: String? = null,
	val iconDataUrl: String? = null,
	val version: String? = null,
	val enabled: Boolean,
	val installed: Boolean,
	val official: Boolean,
	val optional: Boolean,
	val removable: Boolean = false,
	val availability: String,
	val source: String? = null,
	val installTargetSpec: String? = null,
	val installTargetVersion: String? = null,
	val updateKind: String? = null,
	val listedByDefault: Boolean = true,
	val errorCode: String? = null,
	val errorDiagnostic: String? = null,
	val rows: List<NativePluginRowInfo> = emptyList(),
)

data class NativePluginBundleDetail(
	val found: Boolean,
	val markdown: String? = null,
	val path: String? = null,
)

data class NativePluginChangeResult(
	val changed: Boolean,
	val application: String,
	val stage: String? = null,
	val target: String? = null,
	val bundle: String? = null,
	val version: String? = null,
	val restartReason: String? = null,
	val errorCode: String? = null,
	val errorDiagnostic: String? = null,
)

data class NativeMarketIndexSummary(
	val url: String,
	val title: String? = null,
	val description: String? = null,
	val error: String? = null,
)

data class NativeMarketEntry(
	val name: String,
	val title: String,
	val description: String? = null,
	val author: String? = null,
	val iconUrl: String? = null,
	val defaultVersion: String,
	val installSpec: String? = null,
	val status: String = "not-installed",
)

data class NativeScheduleEntry(
	val id: String,
	val title: String,
	val prompt: String? = null,
	val ruleSummary: String? = null,
	val status: String = "active",
	val nextRunAt: String? = null,
	val updatedAt: String? = null,
	val kind: String = "cron",
	val scheduledAt: String? = null,
	val everySeconds: Long? = null,
	val time: String? = null,
	val timeZone: String? = null,
	val weekdays: List<Int> = emptyList(),
	val expression: String? = null,
	val targetKind: String? = null,
	val targetSessionId: String? = null,
	val executionActive: Boolean = false,
	val createdAt: String? = null,
	val lastDeliveryAt: String? = null,
)

data class NativeScheduleDeliveryRecord(
	val scheduledAt: String,
	val deliveredAt: String,
	val messageId: String,
	val targetSessionId: String,
	val prompt: String? = null,
)

data class NativeConfiguredModelDraft(
	val id: String,
	val name: String? = null,
	val contextWindow: Long? = null,
	val maxTokens: Long? = null,
	val inputModalities: List<String> = emptyList(),
	val rawExtraJson: String? = null,
)

data class NativeDiscoveredModel(
	val id: String,
	val name: String? = null,
	val contextWindow: Long? = null,
	val maxTokens: Long? = null,
	val inputModalities: List<String> = emptyList(),
)

data class NativeProviderStatusInfo(
	val provider: String,
	val displayName: String,
	val settingsNs: String = "",
	val settingsPath: List<String> = emptyList(),
	val active: Boolean = false,
	val configured: Boolean = false,
	val declared: Boolean = false,
	val apiKeyEnv: String? = null,
	val keyConfigured: Boolean = false,
	val defaultBaseUrl: String? = null,
	val removable: Boolean = false,
	val adapterNs: String = settingsNs,
	val explicitApiKeyEnv: String? = null,
	val derivedApiKeyEnv: String = "",
	val credentialMissing: Boolean = false,
	val derivedKeyConfigured: Boolean = false,
	val nativeAuthEnvs: List<String> = emptyList(),
	val detectedEnvRef: String? = null,
	val baseUrlEnvs: List<String> = emptyList(),
	val effectiveBaseUrl: String? = null,
	val userBaseUrl: String? = null,
	val effectiveApiProtocol: String? = null,
	val userApiProtocol: String? = null,
	val userDisplayName: String? = null,
	val models: List<NativeConfiguredModelDraft> = emptyList(),
	val inheritedModels: List<NativeConfiguredModelDraft> = emptyList(),
	val modelsOverridden: Boolean = false,
	val defaultContextWindow: Long? = null,
	val defaultMaxTokens: Long? = null,
	val namespaceRevision: Long = -1L,
	val error: String? = null,
)

data class NativeAuxiliaryModelState(
	val namespaceRevision: Long = -1L,
	val selectionKind: String = "automatic",
	val selectedProvider: String? = null,
	val selectedModel: String? = null,
	val reasoningEffort: String? = null,
	val groups: List<NativeModelCatalogGroup> = emptyList(),
)

data class NativeModelsSettingsSnapshot(
	val writable: Boolean = true,
	val piAiMounted: Boolean = false,
	val piAiRevision: Long = -1L,
	val protocols: List<String> = listOf(
		"openai-completions",
		"openai-responses",
		"anthropic-messages",
		"google-generative-ai",
	),
	val providers: List<NativeProviderStatusInfo> = emptyList(),
	val auxiliary: NativeAuxiliaryModelState? = null,
)

data class NativeStallCaptureSummary(
	val id: String,
	val capturedAtMs: Long,
	val durationMs: Long,
	val summary: String? = null,
)

data class NativeTerminalShell(
	val path: String,
	val args: List<String> = emptyList(),
	val name: String,
)

data class NativeTerminalInfo(
	val id: String,
	val title: String,
	val shellName: String,
	val shellPath: String,
	val cwd: String,
	val cols: Int,
	val rows: Int,
	val state: String,
	val exitCode: Int? = null,
	val origin: String = "user",
	val control: String = "user",
)

sealed interface NativeTerminalFrame {
	data class Snapshot(val sequence: Long, val screen: String, val info: NativeTerminalInfo, val writable: Boolean) : NativeTerminalFrame
	data class Output(val sequence: Long, val data: String) : NativeTerminalFrame
	data class State(val info: NativeTerminalInfo, val writable: Boolean) : NativeTerminalFrame
	data class Ack(val sequence: Long, val refusal: String? = null) : NativeTerminalFrame
	data class Error(val code: String, val message: String) : NativeTerminalFrame
}

interface NativeTerminalConnection {
	val frames: kotlinx.coroutines.flow.Flow<NativeTerminalFrame>
	fun write(data: String, typed: Boolean = true): Boolean
	fun resize(cols: Int, rows: Int): Boolean
	fun disconnect()
}

data class NativeQuotaWindow(
	val key: String,
	val usedPercent: Double? = null,
	val resetsAtIso: String? = null,
	val text: String? = null,
	val detail: String? = null,
) {
	val remainingPercent: Double?
		get() = usedPercent?.let { (100.0 - it).coerceIn(0.0, 100.0) }
}

data class NativeQuotaReading(
	val status: String,
	val family: String? = null,
	val provider: String? = null,
	val providerLabel: String? = null,
	val stepfunSource: String? = null,
	val stepfunError: String? = null,
	val mimoSource: String? = null,
	val mimoError: String? = null,
	val message: String? = null,
	val windows: List<NativeQuotaWindow> = emptyList(),
	val fetchedAtMs: Long? = null,
)

data class NativeQuotaProviderEntry(
	val id: String,
	val family: String? = null,
	val source: String? = null,
	val baseUrl: String? = null,
	val builtin: Boolean = false,
)

data class NativePluginEntryInfo(
	val id: String,
	val name: String,
	val displayName: String,
	val enabled: Boolean,
	val readOnly: Boolean,
	val patchId: String? = null,
)

data class NativePluginSidebarPanel(
	val panelId: String,
	val packageName: String,
	val label: String,
	val order: Int = 50,
	val svgMarkup: String? = null,
)

data class NativePluginRightTabSpec(
	val tabKindId: String,
	val packageName: String,
	val title: String,
)

data class NativePluginDetailActionSpec(
	val actionId: String,
	val packageName: String,
	val label: String,
	val slotKind: String,
)

data class NativePluginToolViewSpec(
	val toolName: String,
	val packageName: String,
	val targetPanelId: String? = null,
	val targetRightTabId: String? = null,
)

data class NativePluginUiCatalog(
	val bootRev: String = "",
	val sidebarPanels: List<NativePluginSidebarPanel> = emptyList(),
	val rightTabs: List<NativePluginRightTabSpec> = emptyList(),
	val detailActions: List<NativePluginDetailActionSpec> = emptyList(),
	val toolViews: List<NativePluginToolViewSpec> = emptyList(),
) {
	fun isEmpty(): Boolean =
		sidebarPanels.isEmpty() && rightTabs.isEmpty() && detailActions.isEmpty() && toolViews.isEmpty()
}

data class NativeFeedbackItem(
	val messageId: String,
	val rating: String,
	val note: String? = null,
	val version: String,
)

data class NativeSessionListEvent(
	val sessionId: String,
	val eventType: String,
	val running: Boolean? = null,
	val title: String? = null,
	val summary: NativeSessionSummary? = null,
)

data class NativeInteractionReceipt(
	val sessionId: String,
	val eventId: String,
	val accepted: Boolean,
	val closureObserved: Boolean,
)

internal fun NativeTimelineSnapshot.historyBoundary(): Long =
	pageStartSeq ?: messages.minOfOrNull { it.seq } ?: cursor

internal fun mergeHistoryTurns(
	current: List<NativeTurnEventMeta>,
	older: List<NativeTurnEventMeta>,
): List<NativeTurnEventMeta> {
	if (older.isEmpty()) return current
	val turns = older.associateByTo(linkedMapOf()) { it.turn }
	for (recent in current) {
		val first = turns[recent.turn]
		turns[recent.turn] = if (first != null && first.seq < recent.seq) {
			recent.copy(seq = first.seq, startedAt = first.startedAt ?: recent.startedAt,
				deliveries = first.deliveries.mergeDeliveries(recent.deliveries))
		} else recent
	}
	return turns.values.sortedBy { it.seq }
}

/** Preserve a user-expanded prefix only when an authoritative refresh overlaps the same history. */
internal fun NativeTimelineSnapshot.withLoadedPrefix(previous: NativeTimelineSnapshot?): NativeTimelineSnapshot {
	if (previous == null || !previous.historyExpanded || previous.sessionId != sessionId ||
		!hasMore || previous.cursor > cursor || previous.historyBoundary() >= historyBoundary()
	) return this
	val anchor = messages.firstOrNull() ?: return this
	if (previous.messages.none { it.seq == anchor.seq && it.id == anchor.id }) return this
	val boundary = historyBoundary()
	val ids = messages.mapTo(hashSetOf()) { it.id }
	val prefix = previous.messages.filter { it.seq < boundary && it.id !in ids }
	return copy(
		messages = prefix + messages,
		pageStartSeq = previous.historyBoundary(),
		hasMore = previous.hasMore,
		historyExpanded = true,
	)
}

fun mergeNativeHistoryPage(
	current: NativeTimelineSnapshot,
	older: NativeTimelineSnapshot,
): NativeTimelineSnapshot {
	require(current.sessionId == older.sessionId)
	val existingIds = current.messages.mapTo(HashSet()) { it.id }
	val existingSeqs = current.messages.mapTo(HashSet()) { it.seq }
	val boundary = current.historyBoundary()
	val next = older.historyBoundary()
	if (older.hasMore && (next < 0 || next >= boundary || (older.pageStartSeq == null && older.messages.isEmpty()))) {
		throw NativeApiException("history-no-progress", null, "未能获取更早的记录，请重试")
	}
	val additions = older.messages.filter { it.seq < boundary && existingIds.add(it.id) && existingSeqs.add(it.seq) }
	return current.copy(
		messages = additions.sortedBy { it.seq } + current.messages,
		pageStartSeq = if (next in 0 until boundary) next else boundary,
		historyExpanded = true,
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
	val sorted = if (remaining.isEmpty() || remaining.last().seq < event.entry.seq) remaining + event.entry
		else (remaining + event.entry).sortedBy { it.seq }
	val trimLive = !snapshot.historyExpanded && sorted.size > MAX_NATIVE_LIVE_MESSAGES
	val messages = if (trimLive) sorted.takeLast(MAX_NATIVE_LIVE_MESSAGES) else sorted
	return snapshot.copy(
		messages = messages, cursor = maxOf(snapshot.cursor, event.entry.seq),
		hasMore = trimLive || snapshot.hasMore,
		pageStartSeq = if (trimLive) messages.first().seq else snapshot.pageStartSeq,
	)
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
