package com.xiufeigo.dshremote.nativeui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Direct-first transport adapter: speaks standard DSH /api RPC + /api/remote.mux directly through
 * DSH-Remote's transparent proxy so every existing/default gateway works without `nativeApi.enabled`.
 * Falls back to the legacy BFF client ONLY when /api RPC returns 404 (`upstream-rpc-unavailable`),
 * e.g., against BFF-only isolated test fixtures.
 */
class HybridNativeSessionApi(
	private val config: NativeConnectionConfig,
) : NativeSessionApi, NativeTimelineApi {
	enum class TransportMode { DIRECT, BFF }

	private val namespace = config.storageNamespace()
	private val modeRef: AtomicReference<TransportMode> =
		modeCache.getOrPut(namespace) { AtomicReference(TransportMode.DIRECT) }
	private val direct = DshDirectSessionApi(config)
	private val bffLazy = lazy { OkHttpNativeSessionApi(config) }

	private fun activeSessionApi(): NativeSessionApi =
		if (modeRef.get() == TransportMode.BFF) bffLazy.value else direct

	private fun activeTimelineApi(): NativeTimelineApi =
		if (modeRef.get() == TransportMode.BFF) bffLazy.value else direct

	private suspend fun <T> withDirectFallback(block: suspend (NativeSessionApi, NativeTimelineApi) -> T): T {
		if (modeRef.get() == TransportMode.BFF) {
			return block(bffLazy.value, bffLazy.value)
		}
		return try {
			block(direct, direct)
		} catch (error: NativeApiException) {
			if (error.code == "upstream-rpc-unavailable") {
				val bff = bffLazy.value
				val result = block(bff, bff)
				modeRef.set(TransportMode.BFF)
				result
			} else {
				throw error
			}
		}
	}

	override suspend fun loadSnapshot(): NativeSessionSnapshot = withDirectFallback { api, _ -> api.loadSnapshot() }
	override suspend fun listDirectories(path: String?): NativeDirectoryListing = withDirectFallback { api, _ -> api.listDirectories(path) }
	override suspend fun createDirectory(path: String, name: String): String = withDirectFallback { api, _ -> api.createDirectory(path, name) }
	override suspend fun createSession(cwd: String): NativeMutationReceipt = withDirectFallback { api, _ -> api.createSession(cwd) }
	override suspend fun createSessionInWorkspace(workspaceId: String?, cwd: String?, agentPreset: String?): NativeMutationReceipt =
		withDirectFallback { api, _ -> api.createSessionInWorkspace(workspaceId, cwd, agentPreset) }
	override suspend fun loadHostSettingsDirectory(): NativeHostSettingsDirectory = withDirectFallback { api, _ -> api.loadHostSettingsDirectory() }
	override suspend fun loadHostSettingsDetail(ns: String): NativeHostSettingsDetail = withDirectFallback { api, _ -> api.loadHostSettingsDetail(ns) }
	override suspend fun mutateHostSetting(ns: String, path: List<String>, valueJson: String, expectedRevision: Long): NativeHostSettingsDetail =
		withDirectFallback { api, _ -> api.mutateHostSetting(ns, path, valueJson, expectedRevision) }
	override suspend fun unsetHostSetting(ns: String, path: List<String>, expectedRevision: Long): NativeHostSettingsDetail =
		withDirectFallback { api, _ -> api.unsetHostSetting(ns, path, expectedRevision) }
	override fun streamWorkspaces(): Flow<NativeWorkspaceFollowEvent> = flow { emitAll(activeSessionApi().streamWorkspaces()) }
	override fun streamSessionListEvents(): Flow<NativeSessionListEvent> = flow { emitAll(activeSessionApi().streamSessionListEvents()) }
	override suspend fun createWorkspace(path: String, acceptInstallationDirectory: Boolean): NativeWorkspaceView? =
		withDirectFallback { api, _ -> api.createWorkspace(path, acceptInstallationDirectory) }
	override suspend fun loadAgentPresets(): NativeAgentPresetRoster? =
		withDirectFallback { api, _ -> api.loadAgentPresets() }
	override suspend fun readAgentPresetSource(id: String): String? =
		withDirectFallback { api, _ -> api.readAgentPresetSource(id) }
	override suspend fun loadAccountNotifications(locale: String): List<NativeAccountNotification> =
		withDirectFallback { api, _ -> api.loadAccountNotifications(locale) }
	override suspend fun dismissAccountNotification(id: String): Boolean =
		withDirectFallback { api, _ -> api.dismissAccountNotification(id) }
	override suspend fun loadAutoReviewSafeCalls(): Pair<Boolean, Boolean>? =
		if (modeRef.get() == TransportMode.BFF) null else direct.loadAutoReviewSafeCalls()
	override suspend fun setAutoReviewSafeCalls(enabled: Boolean): Boolean =
		if (modeRef.get() == TransportMode.BFF) false else direct.setAutoReviewSafeCalls(enabled)
	override suspend fun renameWorkspace(workspaceId: String, title: String): NativeWorkspaceView? = withDirectFallback { api, _ -> api.renameWorkspace(workspaceId, title) }
	override suspend fun deleteWorkspace(workspaceId: String): Boolean = withDirectFallback { api, _ -> api.deleteWorkspace(workspaceId) }
	override suspend fun archiveAllWorkspaceSessions(workspaceId: String): Set<String>? = withDirectFallback { api, _ -> api.archiveAllWorkspaceSessions(workspaceId) }
	override suspend fun pinSession(sessionId: String): List<String>? = withDirectFallback { api, _ -> api.pinSession(sessionId) }
	override suspend fun unpinSession(sessionId: String): List<String>? = withDirectFallback { api, _ -> api.unpinSession(sessionId) }
	override suspend fun archiveSession(sessionId: String, stopActivity: Boolean): Set<String>? = withDirectFallback { api, _ -> api.archiveSession(sessionId, stopActivity) }
	override suspend fun unarchiveSession(sessionId: String): Set<String>? = withDirectFallback { api, _ -> api.unarchiveSession(sessionId) }
	override suspend fun renameSession(sessionId: String, title: String): String? = withDirectFallback { api, _ -> api.renameSession(sessionId, title) }
	override suspend fun renameTimelineSession(sessionId: String, title: String): String? = withDirectFallback { _, api -> api.renameTimelineSession(sessionId, title) }
	override suspend fun forkSession(sessionId: String, atSeq: Long?): String? = withDirectFallback { api, _ -> api.forkSession(sessionId, atSeq) }
	override suspend fun forkTimelineSession(sessionId: String, atSeq: Long?): String? = withDirectFallback { _, api -> api.forkTimelineSession(sessionId, atSeq) }
	override suspend fun loadAccountState(): NativeAccountState? = withDirectFallback { api, _ -> api.loadAccountState() }
	override suspend fun loadAccountProfile(locale: String): NativeAccountProfile? = withDirectFallback { api, _ -> api.loadAccountProfile(locale) }
	override suspend fun loadAccountBalance(locale: String): NativeAccountBalance? = withDirectFallback { api, _ -> api.loadAccountBalance(locale) }
	override suspend fun signOutAccount(): Boolean = withDirectFallback { api, _ -> api.signOutAccount() }
	override suspend fun listPluginBundles(): List<NativePluginBundleInfo> = withDirectFallback { api, _ -> api.listPluginBundles() }
	override suspend fun listRuntimePlugins(): List<NativeRuntimePluginInfo> = withDirectFallback { api, _ -> api.listRuntimePlugins() }
	override suspend fun readPluginBundleDetail(name: String, language: String): NativePluginBundleDetail =
		withDirectFallback { api, _ -> api.readPluginBundleDetail(name, language) }
	override suspend fun setPluginBundleEnabled(name: String, enabled: Boolean): Boolean = withDirectFallback { api, _ -> api.setPluginBundleEnabled(name, enabled) }
	override suspend fun setPluginRowEnabled(entryId: String, enabled: Boolean): Boolean = withDirectFallback { api, _ -> api.setPluginRowEnabled(entryId, enabled) }
	override suspend fun installPluginBundle(spec: String, registry: String?): NativePluginChangeResult =
		withDirectFallback { api, _ -> api.installPluginBundle(spec, registry) }
	override suspend fun removePluginBundle(name: String): NativePluginChangeResult =
		withDirectFallback { api, _ -> api.removePluginBundle(name) }
	override suspend fun listPluginMarketIndexes(): List<NativeMarketIndexSummary> = withDirectFallback { api, _ -> api.listPluginMarketIndexes() }
	override suspend fun searchPluginMarket(url: String, queryText: String, offset: Int, limit: Int): List<NativeMarketEntry> =
		withDirectFallback { api, _ -> api.searchPluginMarket(url, queryText, offset, limit) }
	override suspend fun readPluginMarketDetail(url: String, name: String, version: String, language: String): NativePluginBundleDetail =
		withDirectFallback { api, _ -> api.readPluginMarketDetail(url, name, version, language) }
	override suspend fun listSchedules(): List<NativeScheduleEntry> = withDirectFallback { api, _ -> api.listSchedules() }
	override suspend fun createSchedule(title: String, prompt: String, timingJson: String, targetJson: String?): NativeScheduleEntry? =
		withDirectFallback { api, _ -> api.createSchedule(title, prompt, timingJson, targetJson) }
	override suspend fun editSchedule(id: String, action: String, patchJson: String?, expectedUpdatedAt: String?): Boolean =
		withDirectFallback { api, _ -> api.editSchedule(id, action, patchJson, expectedUpdatedAt) }
	override suspend fun runSchedule(id: String): Boolean =
		withDirectFallback { api, _ -> api.runSchedule(id) }
	override suspend fun loadScheduleHistory(id: String, limit: Int): List<NativeScheduleDeliveryRecord> =
		withDirectFallback { api, _ -> api.loadScheduleHistory(id, limit) }
	override suspend fun deleteInactiveSchedules(): Int =
		withDirectFallback { api, _ -> api.deleteInactiveSchedules() }
	override suspend fun setPluginMarketIndexes(urls: List<String>): Boolean =
		withDirectFallback { api, _ -> api.setPluginMarketIndexes(urls) }
	override suspend fun loadProviderStatuses(): List<NativeProviderStatusInfo> =
		withDirectFallback { api, _ -> api.loadProviderStatuses() }
	override suspend fun loadModelsSettingsSnapshot(): NativeModelsSettingsSnapshot =
		withDirectFallback { api, _ -> api.loadModelsSettingsSnapshot() }
	override suspend fun mutateSettingsOps(ns: String, opsJsonArray: String, expectedRevision: Long?): Pair<Boolean, String?> =
		withDirectFallback { api, _ -> api.mutateSettingsOps(ns, opsJsonArray, expectedRevision) }
	override suspend fun discoverProviderModels(
		settingsNs: String,
		provider: String?,
		baseUrl: String?,
		apiProtocol: String?,
		apiKey: String?,
	): Result<List<NativeDiscoveredModel>> =
		withDirectFallback { api, _ -> api.discoverProviderModels(settingsNs, provider, baseUrl, apiProtocol, apiKey) }
	override suspend fun saveCustomProvider(providerId: String, apiProtocol: String, baseUrl: String, apiKeyRef: String?, modelId: String): Boolean =
		withDirectFallback { api, _ -> api.saveCustomProvider(providerId, apiProtocol, baseUrl, apiKeyRef, modelId) }
	override suspend fun removeCustomProvider(providerId: String): Boolean =
		withDirectFallback { api, _ -> api.removeCustomProvider(providerId) }
	override suspend fun loadStallCaptures(): List<NativeStallCaptureSummary> =
		withDirectFallback { api, _ -> api.loadStallCaptures() }
	override suspend fun loadGlobalControls(): NativeSessionControls? = withDirectFallback { api, _ -> api.loadGlobalControls() }
	override suspend fun setCredential(ref: String, value: String): Boolean = withDirectFallback { api, _ -> api.setCredential(ref, value) }
	override suspend fun unsetCredential(ref: String): Boolean = withDirectFallback { api, _ -> api.unsetCredential(ref) }
	override suspend fun loadQuotaMeterProviders(probe: Boolean): List<NativeQuotaProviderEntry>? =
		if (modeRef.get() == TransportMode.BFF) null else direct.loadQuotaMeterProviders(probe)
	override suspend fun mutateQuotaMeterGateway(provider: String?, family: String?, resetSuppressed: Boolean): List<NativeQuotaProviderEntry>? =
		if (modeRef.get() == TransportMode.BFF) null else direct.mutateQuotaMeterGateway(provider, family, resetSuppressed)
	override suspend fun loadPluginUiCatalog(
		cachedFragments: Map<String, NativePluginUiCatalog>,
	): Pair<NativePluginUiCatalog, Map<String, NativePluginUiCatalog>> =
		if (modeRef.get() == TransportMode.BFF) NativePluginUiCatalog() to cachedFragments else direct.loadPluginUiCatalog(cachedFragments)

	override suspend fun loadCapabilities(): NativeHello = withDirectFallback { _, api -> api.loadCapabilities() }
	override suspend fun loadTimeline(sessionId: String): NativeTimelineSnapshot = withDirectFallback { _, api -> api.loadTimeline(sessionId) }
	override suspend fun loadHistory(sessionId: String, beforeSeq: Long, throughSeq: Long): NativeTimelineSnapshot =
		withDirectFallback { _, api -> api.loadHistory(sessionId, beforeSeq, throughSeq) }
	override suspend fun loadControls(sessionId: String): NativeSessionControls = withDirectFallback { _, api -> api.loadControls(sessionId) }
	override suspend fun selectModel(sessionId: String, selection: NativeModelSelection): NativeModelMutationReceipt =
		withDirectFallback { _, api -> api.selectModel(sessionId, selection) }
	override suspend fun selectPermission(sessionId: String, preset: String, dangerConfirmed: Boolean): NativePermissionMutationReceipt =
		withDirectFallback { _, api -> api.selectPermission(sessionId, preset, dangerConfirmed) }
	override suspend fun selectAgentPreset(sessionId: String, agentPreset: String): String? =
		withDirectFallback { _, api -> api.selectAgentPreset(sessionId, agentPreset) }
	override suspend fun loadSessionProjections(sessionId: String): NativeSessionProjections? =
		withDirectFallback { _, api -> api.loadSessionProjections(sessionId) }
	override suspend fun updateQueueItem(sessionId: String, itemId: String, actionKind: String, editedText: String?): Boolean =
		withDirectFallback { _, api -> api.updateQueueItem(sessionId, itemId, actionKind, editedText) }
	override suspend fun resumeQueue(sessionId: String): Boolean =
		withDirectFallback { _, api -> api.resumeQueue(sessionId) }
	override suspend fun renderOfficeDocumentPdf(sessionId: String, path: String): ByteArray? =
		if (modeRef.get() == TransportMode.BFF) null else direct.renderOfficeDocumentPdf(sessionId, path)
	override suspend fun sendPrompt(sessionId: String, text: String, clientRequestId: String, attachmentReceiptIds: List<String>): NativeMutationReceipt =
		withDirectFallback { _, api -> api.sendPrompt(sessionId, text, clientRequestId, attachmentReceiptIds) }
	override suspend fun sendPromptWithMode(sessionId: String, text: String, clientRequestId: String, attachmentReceiptIds: List<String>, mode: String): NativeMutationReceipt =
		withDirectFallback { _, api -> api.sendPromptWithMode(sessionId, text, clientRequestId, attachmentReceiptIds, mode) }
	override suspend fun uploadAttachment(sessionId: String, file: File, name: String, imageMediaType: String?): NativeAttachmentUploadReceipt =
		withDirectFallback { _, api -> api.uploadAttachment(sessionId, file, name, imageMediaType) }
	override suspend fun loadImage(sessionId: String, attachment: NativeTimelineAttachment): ByteArray =
		withDirectFallback { _, api -> api.loadImage(sessionId, attachment) }
	override suspend fun loadLocalMedia(path: String): ByteArray? =
		if (modeRef.get() == TransportMode.BFF) null else direct.loadLocalMedia(path)
	override suspend fun listWorkspaceFiles(sessionId: String, path: String?): NativeWorkspaceFileListing =
		withDirectFallback { _, api -> api.listWorkspaceFiles(sessionId, path) }
	override suspend fun readWorkspaceFile(sessionId: String, path: String, offset: Long, length: Int): NativeWorkspaceFileChunk =
		withDirectFallback { _, api -> api.readWorkspaceFile(sessionId, path, offset, length) }
	override suspend fun readWorkspaceFileText(sessionId: String, path: String, offset: Int, limit: Int): NativeWorkspaceFileText? =
		withDirectFallback { _, api -> api.readWorkspaceFileText(sessionId, path, offset, limit) }
	override suspend fun searchWorkspaceFiles(sessionId: String, rootPath: String, query: String, includeHidden: Boolean): NativeWorkspaceSearchResult? =
		withDirectFallback { _, api -> api.searchWorkspaceFiles(sessionId, rootPath, query, includeHidden) }
	override suspend fun listMessageFeedback(sessionId: String): Map<String, NativeFeedbackItem> =
		withDirectFallback { _, api -> api.listMessageFeedback(sessionId) }
	override suspend fun putMessageFeedback(sessionId: String, messageId: String, rating: String, ifVersion: String?): NativeFeedbackItem? =
		withDirectFallback { _, api -> api.putMessageFeedback(sessionId, messageId, rating, ifVersion) }
	override suspend fun deleteMessageFeedback(sessionId: String, messageId: String, ifVersion: String): Boolean =
		withDirectFallback { _, api -> api.deleteMessageFeedback(sessionId, messageId, ifVersion) }
	override suspend fun listTerminals(sessionId: String): List<NativeTerminalInfo> =
		withDirectFallback { _, api -> api.listTerminals(sessionId) }
	override suspend fun listTerminalShells(sessionId: String): List<NativeTerminalShell> =
		withDirectFallback { _, api -> api.listTerminalShells(sessionId) }
	override suspend fun createTerminal(sessionId: String, id: String, cols: Int, rows: Int, shellPath: String?): NativeTerminalInfo =
		withDirectFallback { _, api -> api.createTerminal(sessionId, id, cols, rows, shellPath) }
	override suspend fun closeTerminal(sessionId: String, id: String): Boolean =
		withDirectFallback { _, api -> api.closeTerminal(sessionId, id) }
	override suspend fun handBackTerminal(sessionId: String, id: String, confirmed: Boolean): String =
		if (modeRef.get() == TransportMode.BFF) "unavailable" else direct.handBackTerminal(sessionId, id, confirmed)
	override fun watchTerminals(sessionId: String): Flow<List<NativeTerminalInfo>> = flow {
		emitAll(activeTimelineApi().watchTerminals(sessionId))
	}
	override fun attachTerminal(sessionId: String, terminalId: String): NativeTerminalConnection? =
		activeTimelineApi().attachTerminal(sessionId, terminalId)
	override suspend fun loadQuotaMeterReading(provider: String, model: String?): NativeQuotaReading? =
		if (modeRef.get() == TransportMode.BFF) null else direct.loadQuotaMeterReading(provider, model)
	override suspend fun cancel(sessionId: String): NativeMutationReceipt = withDirectFallback { _, api -> api.cancel(sessionId) }
	override suspend fun answerApproval(request: NativeApprovalRequest, decision: String): NativeInteractionReceipt =
		withDirectFallback { _, api -> api.answerApproval(request, decision) }
	override suspend fun answerQuestions(request: NativeQuestionRequest, answers: List<NativeQuestionAnswer>): NativeInteractionReceipt =
		withDirectFallback { _, api -> api.answerQuestions(request, answers) }

	override fun streamEvents(sessionId: String): Flow<NativeTimelineEvent> = flow {
		emitAll(activeTimelineApi().streamEvents(sessionId))
	}

	override fun evictIdleConnections() {
		direct.evictIdleConnections()
		if (bffLazy.isInitialized()) bffLazy.value.evictIdleConnections()
	}

	override fun close() {
		direct.close()
		if (bffLazy.isInitialized()) bffLazy.value.close()
	}

	companion object {
		private val modeCache = ConcurrentHashMap<String, AtomicReference<TransportMode>>()
	}
}
