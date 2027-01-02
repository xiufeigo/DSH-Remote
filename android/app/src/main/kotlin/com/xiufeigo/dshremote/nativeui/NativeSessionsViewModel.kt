package com.xiufeigo.dshremote.nativeui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope as lifecycleViewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class NativeSessionsUiState(
	val isLoading: Boolean = false,
	val isRefreshing: Boolean = false,
	val snapshot: NativeSessionSnapshot? = null,
	val workspaceState: NativeWorkspaceState = NativeWorkspaceState(),
	val archiveFilter: NativeSessionArchiveFilter = NativeSessionArchiveFilter.ACTIVE,
	val query: String = "",
	val showCreateSession: Boolean = false,
	val createCwd: String = "",
	val selectedWorkspaceId: String? = null,
	val isCreatingSession: Boolean = false,
	val createNotice: String? = null,
	val createError: String? = null,
	val lastCreatedSessionId: String? = null,
	val directoryListing: NativeDirectoryListing? = null,
	val directoryBrowserVisible: Boolean = false,
	val isBrowsingDirectories: Boolean = false,
	val isCreatingDirectory: Boolean = false,
	val directoryError: String? = null,
	val showHiddenDirectories: Boolean = false,
	val accountState: NativeAccountState? = null,
	val accountProfile: NativeAccountProfile? = null,
	val accountBalance: NativeAccountBalance? = null,
	val accountNotifications: List<NativeAccountNotification> = emptyList(),
	val autoReviewSafeCalls: Boolean? = null,
	val autoReviewSafeCallsWritable: Boolean = true,
	val isSavingAutoReviewSafeCalls: Boolean = false,
	val heroControls: NativeSessionControls? = null,
	val heroSelectedPermission: String? = null,
	val agentPresetRoster: NativeAgentPresetRoster? = null,
	val pendingInstallationDirPath: String? = null,
	val pluginBundles: List<NativePluginBundleInfo> = emptyList(),
	val runtimePlugins: List<NativeRuntimePluginInfo> = emptyList(),
	val bundleDetails: Map<String, NativePluginBundleDetail> = emptyMap(),
	val isLoadingPlugins: Boolean = false,
	val isInstallingPlugin: Boolean = false,
	val pluginError: String? = null,
	val pluginNotice: String? = null,
	val installError: String? = null,
	val marketIndexes: List<NativeMarketIndexSummary> = emptyList(),
	val selectedMarketUrl: String? = null,
	val marketQuery: String = "",
	val marketEntries: List<NativeMarketEntry> = emptyList(),
	val isLoadingMarket: Boolean = false,
	val marketError: String? = null,
	val schedules: List<NativeScheduleEntry> = emptyList(),
	val isLoadingSchedules: Boolean = false,
	val scheduleError: String? = null,
	val scheduleHistoryById: Map<String, List<NativeScheduleDeliveryRecord>> = emptyMap(),
	val isLoadingScheduleHistory: Boolean = false,
	val scheduleNotice: String? = null,
	val quotaProviders: List<NativeQuotaProviderEntry>? = null,
	val isLoadingQuotaProviders: Boolean = false,
	val isMutatingQuotaGateway: Boolean = false,
	val pluginUiCatalog: NativePluginUiCatalog = NativePluginUiCatalog(),
	val readSessionIds: Set<String> = emptySet(),
	val errorCode: String? = null,
	val errorMessage: String? = null,
	val showingCachedReadModel: Boolean = false,
	val readModelCachedAt: Long? = null,
) {
	val sessions: List<NativeSessionSummary>
		get() = snapshot?.sessions.orEmpty()
	val filteredSessions: List<NativeSessionSummary>
		get() = filterNativeSessions(sessions, query)
}

/** Generation + job cancellation prevent late responses from an older refresh replacing newer state. */
class NativeSessionsViewModel(
	private val api: NativeSessionApi,
	private val readCache: NativeReadCache? = null,
	private val accountCache: NativeAccountSnapshotCache? = null,
	private val accountCacheNamespace: String? = null,
	private val pluginUiCache: NativePluginUiExtensionCache? = null,
	startPaused: Boolean = false,
	private val onRequestTunnelRepair: (suspend () -> Boolean)? = null,
	private val autoReconnectBaseDelayMs: Long = 2_000L,
	private val injectedScope: CoroutineScope? = null,
) : ViewModel() {
	private val viewModelScope: CoroutineScope
		get() = injectedScope ?: lifecycleViewModelScope
	@Volatile
	private var networkPaused: Boolean = startPaused
	@Volatile
	private var hadInitialCachedAccount: Boolean = false
	private val mutableState = MutableStateFlow(NativeSessionsUiState(isLoading = true))
	val state: StateFlow<NativeSessionsUiState> = mutableState.asStateFlow()
	private var generation = 0L
	private var refreshJob: Job? = null
	private var autoReconnectJob: Job? = null
	private var consecutiveRefreshFailures = 0
	private var createJob: Job? = null
	private var directoryJob: Job? = null
	private var workspaceStreamJob: Job? = null
	private var sessionEventsJob: Job? = null
	private var accountJob: Job? = null
	private var pluginsJob: Job? = null
	private var pluginUiCatalogJob: Job? = null
	private var directoryGeneration = 0L

	init {
		viewModelScope.launch {
			val ns = accountCacheNamespace
			val (cachedSessions, cachedWorkspaces, cachedAccount, cachedPluginCatalog) = withContext(Dispatchers.IO) {
				val sessions = try {
					readCache?.loadSessions()
				} catch (_: Exception) {
					null
				}
				val workspaces = try {
					readCache?.loadWorkspaceState()
				} catch (_: Exception) {
					null
				}
				val account = try {
					if (accountCache != null && !ns.isNullOrBlank()) accountCache.load(ns) else null
				} catch (_: Exception) {
					null
				}
				val pluginCatalog = try {
					if (pluginUiCache != null && !ns.isNullOrBlank()) pluginUiCache.loadServerCatalog(ns) else null
				} catch (_: Exception) {
					null
				}
				CachedStartupBundle(sessions, workspaces, account, pluginCatalog)
			}
			hadInitialCachedAccount = cachedAccount != null
			if (cachedSessions != null || cachedWorkspaces != null || cachedAccount != null || cachedPluginCatalog != null) {
				mutableState.update { current ->
					current.copy(
						isLoading = if (current.snapshot == null && cachedSessions != null) false else current.isLoading,
						snapshot = current.snapshot ?: cachedSessions?.let { NativeSessionSnapshot(nativeCachedReadOnlyHello(), it.value) },
						workspaceState = if (!current.workspaceState.ready && current.workspaceState.items.isEmpty() && cachedWorkspaces != null) {
							cachedWorkspaces.value
						} else {
							current.workspaceState
						},
						showingCachedReadModel = if (current.snapshot == null && cachedSessions != null) true else current.showingCachedReadModel,
						readModelCachedAt = if (current.snapshot == null && cachedSessions != null) cachedSessions.savedAt else current.readModelCachedAt,
						accountState = current.accountState ?: cachedAccount?.state,
						accountProfile = current.accountProfile ?: cachedAccount?.profile,
						accountBalance = current.accountBalance ?: cachedAccount?.balance,
						pluginUiCatalog = if (current.pluginUiCatalog.isEmpty() && cachedPluginCatalog != null) {
							cachedPluginCatalog
						} else {
							current.pluginUiCatalog
						},
					)
				}
			}
			if (!networkPaused && generation == 0L) refresh()
		}
	}

	internal fun onTransportReady() {
		if (!networkPaused) return
		networkPaused = false
		if (generation == 0L) refresh()
	}

	internal fun resumeSessions(tunnelRestarted: Boolean, backgroundMs: Long = 0L) {
		val current = state.value
		if (nativeConnectionIssue(current.errorCode)?.stopsAutomaticReconnect == true) return
		val staleAfterBackground = backgroundMs >= 20_000L
		if (tunnelRestarted || staleAfterBackground) {
			api.evictIdleConnections()
			workspaceStreamJob?.cancel()
			sessionEventsJob?.cancel()
			workspaceStreamJob = null
			sessionEventsJob = null
		}
		if (tunnelRestarted || staleAfterBackground || current.errorCode != null || current.showingCachedReadModel) refresh()
	}

	fun refresh() {
		val currentGeneration = ++generation
		autoReconnectJob?.cancel()
		autoReconnectJob = null
		refreshJob?.cancel()
		refreshJob = viewModelScope.launch {
			mutableState.update { current ->
				current.copy(
					isLoading = current.snapshot == null,
					isRefreshing = current.snapshot != null,
					errorCode = null,
					errorMessage = null,
				)
			}
			// Run workspace/follow WebSocket in parallel with POST /api/session/list (single-wave cold load).
			ensureWorkspaceStream()
			try {
				val snapshot = try {
					api.loadSnapshot()
				} catch (error: NativeApiException) {
					if (error.code != "network-unavailable" && error.code != "timeout") throw error
					api.evictIdleConnections()
					runCatching { onRequestTunnelRepair?.invoke() }
					kotlinx.coroutines.delay(250L)
					if (generation != currentGeneration) return@launch
					api.loadSnapshot()
				}
				if (generation != currentGeneration) return@launch
				consecutiveRefreshFailures = 0
				withContext(Dispatchers.IO) {
					try {
						readCache?.saveSessions(snapshot.sessions, System.currentTimeMillis())
					} catch (_: Exception) {
						// A cache miss or write failure must never reject an authoritative Host response.
					}
				}
				if (generation != currentGeneration) return@launch
				mutableState.update { current ->
					current.copy(
						isLoading = false,
						isRefreshing = false,
						snapshot = snapshot,
						showingCachedReadModel = false,
						readModelCachedAt = null,
					)
				}
				if (snapshot.hello.sessionEvents) {
					ensureSessionListStream()
				} else {
					workspaceStreamJob?.cancel()
					workspaceStreamJob = null
					mutableState.update { current ->
						current.copy(workspaceState = current.workspaceState.copy(ready = true))
					}
				}
				// Secondary metadata runs after first paint so it reuses the warm HTTP/1.1 connection pool.
				if (mutableState.value.accountState == null || hadInitialCachedAccount) {
					refreshAccount()
				}
				if (mutableState.value.heroControls == null) {
					loadHeroControls()
				}
				if (mutableState.value.agentPresetRoster == null) {
					loadAgentPresets()
				}
				refreshPluginUiCatalog()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (generation != currentGeneration) return@launch
				val apiError = error as? NativeApiException
				val code = apiError?.code ?: "internal-error"
				consecutiveRefreshFailures += 1
				mutableState.update { current ->
					current.copy(
						isLoading = false,
						isRefreshing = false,
						errorCode = code,
						errorMessage = apiError?.message ?: "无法加载会话列表",
					)
				}
				if (nativeConnectionIssue(code)?.stopsAutomaticReconnect != true &&
					code != "upstream-rpc-unavailable" &&
					code != "http-404"
				) {
					scheduleAutoReconnect()
				}
			}
		}
	}

	private fun scheduleAutoReconnect() {
		if (autoReconnectJob?.isActive == true) return
		val exponent = (consecutiveRefreshFailures - 1).coerceIn(0, 3)
		val delayMs = (autoReconnectBaseDelayMs * (1L shl exponent)).coerceAtMost(15_000L)
		autoReconnectJob = viewModelScope.launch {
			kotlinx.coroutines.delay(delayMs)
			val curErr = mutableState.value.errorCode
			if (curErr == null || nativeConnectionIssue(curErr)?.stopsAutomaticReconnect == true) return@launch
			api.evictIdleConnections()
			runCatching { onRequestTunnelRepair?.invoke() }
			if (refreshJob?.isActive != true) {
				refresh()
			}
		}
	}

	private fun ensureWorkspaceStream() {
		if (workspaceStreamJob?.isActive == true) return
		workspaceStreamJob = viewModelScope.launch {
			var failures = 0
			while (true) {
				try {
					api.streamWorkspaces().collect { event ->
						failures = 0
						var nextWs: NativeWorkspaceState? = null
						mutableState.update { current ->
							val reduced = reduceWorkspaceState(current.workspaceState, event)
							nextWs = reduced
							current.copy(workspaceState = reduced)
						}
						val toSave = nextWs
						if (toSave != null && toSave.ready) {
							viewModelScope.launch(Dispatchers.IO) {
								try {
									readCache?.saveWorkspaceState(toSave, System.currentTimeMillis())
								} catch (_: Exception) {
								}
							}
						}
						val err = mutableState.value.errorCode
						if ((err == "network-unavailable" || err == "timeout") && refreshJob?.isActive != true) {
							refresh()
						}
					}
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					val code = (error as? NativeApiException)?.code
					if (code == "upstream-rpc-unavailable" || code == "unauthenticated" || code == "certificate-untrusted") {
						mutableState.update { it.copy(workspaceState = it.workspaceState.copy(ready = true)) }
						return@launch
					}
					failures += 1
					if (failures >= 3 && !mutableState.value.workspaceState.ready) {
						mutableState.update { it.copy(workspaceState = it.workspaceState.copy(ready = true)) }
					}
					api.evictIdleConnections()
					runCatching { onRequestTunnelRepair?.invoke() }
				}
				kotlinx.coroutines.delay(autoReconnectBaseDelayMs)
			}
		}
	}

	private fun ensureSessionListStream() {
		if (sessionEventsJob?.isActive == true) return
		sessionEventsJob = viewModelScope.launch {
			while (true) {
				try {
					api.streamSessionListEvents().collect { event ->
						mutableState.update { current ->
							val snapshot = current.snapshot ?: return@update current
							val updatedSessions = when (event.eventType) {
								"added" -> {
									val s = event.summary ?: return@update current
									val exists = snapshot.sessions.any { it.id == s.id }
									if (exists) snapshot.sessions.map { if (it.id == s.id) s else it }
									else listOf(s) + snapshot.sessions
								}
								"removed" -> snapshot.sessions.filterNot { it.id == event.sessionId }
								"status" -> snapshot.sessions.map {
									if (it.id == event.sessionId) it.copy(running = event.running) else it
								}
								else -> snapshot.sessions
							}
							current.copy(snapshot = snapshot.copy(sessions = updatedSessions))
						}
					}
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					val code = (error as? NativeApiException)?.code
					if (code == "upstream-rpc-unavailable" || code == "unauthenticated" || code == "certificate-untrusted") {
						return@launch
					}
				}
				kotlinx.coroutines.delay(2_000L)
			}
		}
	}

	private fun reduceWorkspaceState(current: NativeWorkspaceState, event: NativeWorkspaceFollowEvent): NativeWorkspaceState =
		when (event) {
			is NativeWorkspaceFollowEvent.Baseline -> event.state.copy(ready = true)
			is NativeWorkspaceFollowEvent.Replace -> event.state.copy(ready = true)
			is NativeWorkspaceFollowEvent.Upsert -> {
				val exists = current.items.any { it.workspaceId == event.workspace.workspaceId }
				val items = if (exists) current.items.map { if (it.workspaceId == event.workspace.workspaceId) event.workspace else it }
				else current.items + event.workspace
				current.copy(items = items, ready = true)
			}
			is NativeWorkspaceFollowEvent.Remove -> current.copy(items = current.items.filterNot { it.workspaceId == event.workspaceId }, ready = true)
			is NativeWorkspaceFollowEvent.Order -> {
				val byId = current.items.associateBy { it.workspaceId }
				val ordered = event.workspaceIds.mapNotNull { byId[it] }
				val rest = current.items.filterNot { it.workspaceId in event.workspaceIds.toSet() }
				current.copy(items = ordered + rest, ready = true)
			}
			is NativeWorkspaceFollowEvent.Archived -> current.copy(archivedSessionIds = event.archivedSessionIds, ready = true)
			is NativeWorkspaceFollowEvent.Pinned -> current.copy(pinnedSessionIds = event.pinnedSessionIds, ready = true)
		}

	fun setArchiveFilter(filter: NativeSessionArchiveFilter) {
		mutableState.update { it.copy(archiveFilter = filter) }
	}

	fun markSessionRead(sessionId: String) {
		mutableState.update { it.copy(readSessionIds = it.readSessionIds + sessionId) }
	}

	fun markSessionUnread(sessionId: String) {
		mutableState.update { it.copy(readSessionIds = it.readSessionIds - sessionId) }
	}

	fun toggleCreateSession() {
		mutableState.update {
			it.copy(
				showCreateSession = !it.showCreateSession,
				createCwd = if (it.showCreateSession) "" else it.createCwd.ifBlank { it.sessions.firstOrNull()?.cwd.orEmpty() },
				createNotice = null,
				createError = null,
				directoryBrowserVisible = false,
				directoryError = null,
			)
		}
	}

	fun onCreateCwdChange(value: String) {
		if (value.length > MAX_CREATE_CWD_LENGTH) return
		mutableState.update { it.copy(createCwd = value, createError = null, createNotice = null) }
	}

	fun toggleDirectoryBrowser() {
		val current = mutableState.value
		if (current.directoryBrowserVisible) {
			directoryJob?.cancel()
			mutableState.update { it.copy(directoryBrowserVisible = false, isBrowsingDirectories = false, directoryError = null) }
			return
		}
		if (current.snapshot?.hello?.directoryBrowser != true) return
		mutableState.update { it.copy(directoryBrowserVisible = true, directoryError = null) }
		browseDirectories(null)
	}

	fun browseDirectories(path: String?) {
		if (mutableState.value.snapshot?.hello?.directoryBrowser != true) return
		val generation = ++directoryGeneration
		directoryJob?.cancel()
		directoryJob = viewModelScope.launch {
			mutableState.update {
				it.copy(directoryBrowserVisible = true, isBrowsingDirectories = true, directoryError = null)
			}
			try {
				val listing = api.listDirectories(path)
				if (generation != directoryGeneration) return@launch
				mutableState.update { it.copy(directoryListing = listing, isBrowsingDirectories = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (generation != directoryGeneration) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(isBrowsingDirectories = false, directoryError = apiError?.message ?: apiError?.code ?: "无法加载目录列表")
				}
			}
		}
	}

	fun createDirectory(parentPath: String, name: String) {
		val trimmed = name.trim()
		if (trimmed.isEmpty() || mutableState.value.isCreatingDirectory) return
		viewModelScope.launch {
			mutableState.update { it.copy(isCreatingDirectory = true, directoryError = null) }
			try {
				val createdPath = api.createDirectory(parentPath, trimmed)
				mutableState.update { it.copy(isCreatingDirectory = false) }
				browseDirectories(createdPath)
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(isCreatingDirectory = false, directoryError = apiError?.message ?: "无法创建文件夹")
				}
			}
		}
	}

	fun selectDirectory(path: String, createWorkspaceFirst: Boolean = false) {
		if (path.isBlank() || path.length > MAX_CREATE_CWD_LENGTH) return
		mutableState.update {
			it.copy(
				createCwd = path,
				directoryBrowserVisible = false,
				directoryError = null,
				createError = null,
				createNotice = null,
			)
		}
		if (createWorkspaceFirst) {
			viewModelScope.launch {
				try {
					val ws = api.createWorkspace(path, acceptInstallationDirectory = false)
					if (ws != null) {
						mutableState.update { cur ->
							val exists = cur.workspaceState.items.any { it.workspaceId == ws.workspaceId }
							val nextItems = if (exists) cur.workspaceState.items.map { if (it.workspaceId == ws.workspaceId) ws else it }
							else cur.workspaceState.items + ws
							cur.copy(workspaceState = cur.workspaceState.copy(items = nextItems, ready = true), selectedWorkspaceId = ws.workspaceId)
						}
					}
				} catch (error: NativeApiException) {
					if (error.code == "workspace/installation-directory") {
						mutableState.update { it.copy(pendingInstallationDirPath = path) }
					}
				}
			}
		}
	}

	fun dismissInstallationDirectoryWarning() {
		mutableState.update { it.copy(pendingInstallationDirPath = null) }
	}

	fun confirmInstallationDirectoryWorkspace() {
		val path = mutableState.value.pendingInstallationDirPath ?: return
		mutableState.update { it.copy(pendingInstallationDirPath = null) }
		viewModelScope.launch {
			try {
				val ws = api.createWorkspace(path, acceptInstallationDirectory = true)
				if (ws != null) {
					mutableState.update { cur ->
						val exists = cur.workspaceState.items.any { it.workspaceId == ws.workspaceId }
						val nextItems = if (exists) cur.workspaceState.items.map { if (it.workspaceId == ws.workspaceId) ws else it }
						else cur.workspaceState.items + ws
						cur.copy(workspaceState = cur.workspaceState.copy(items = nextItems, ready = true), selectedWorkspaceId = ws.workspaceId)
					}
				}
			} catch (_: Exception) {
				mutableState.update { it.copy(createError = "无法添加工作区，请重试") }
			}
		}
	}

	fun loadAgentPresets() {
		viewModelScope.launch {
			val roster = api.loadAgentPresets() ?: return@launch
			mutableState.update { it.copy(agentPresetRoster = roster) }
		}
	}

	fun toggleHiddenDirectories() {
		mutableState.update { it.copy(showHiddenDirectories = !it.showHiddenDirectories) }
	}

	fun selectWorkspace(workspaceId: String?) {
		mutableState.update { it.copy(selectedWorkspaceId = workspaceId) }
	}

	fun createSession() {
		createSessionAt(mutableState.value.createCwd)
	}

	fun createSessionAt(cwd: String, workspaceId: String? = null, agentPreset: String? = null) {
		val current = mutableState.value
		if ((workspaceId.isNullOrBlank() && cwd.isBlank()) || current.isCreatingSession || current.snapshot?.hello?.sessionCreate != true) return
		createJob = viewModelScope.launch {
			mutableState.update { it.copy(isCreatingSession = true, createError = null, createNotice = null) }
			try {
				val receipt = api.createSessionInWorkspace(
					workspaceId = workspaceId,
					cwd = cwd.takeIf { it.isNotBlank() },
					agentPreset = agentPreset,
				)
				mutableState.update {
					it.copy(
						isCreatingSession = false,
						showCreateSession = false,
						createCwd = "",
						directoryListing = null,
						directoryBrowserVisible = false,
						createNotice = "会话已创建",
						lastCreatedSessionId = receipt.sessionId,
					)
				}
				refresh()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isCreatingSession = false,
						createError = apiError?.message ?: "无法创建会话，未自动重试",
					)
				}
			}
		}
	}

	fun renameWorkspace(workspaceId: String, title: String) {
		if (title.isBlank()) return
		viewModelScope.launch {
			val updated = api.renameWorkspace(workspaceId, title.trim()) ?: return@launch
			mutableState.update { cur ->
				cur.copy(
					workspaceState = cur.workspaceState.copy(
						items = cur.workspaceState.items.map { if (it.workspaceId == workspaceId) updated else it },
						ready = true,
					),
				)
			}
		}
	}

	fun deleteWorkspace(workspaceId: String) {
		viewModelScope.launch {
			if (api.deleteWorkspace(workspaceId)) {
				mutableState.update { cur ->
					cur.copy(
						workspaceState = cur.workspaceState.copy(
							items = cur.workspaceState.items.filterNot { it.workspaceId == workspaceId },
							ready = true,
						),
						selectedWorkspaceId = cur.selectedWorkspaceId?.takeUnless { it == workspaceId },
					)
				}
			}
		}
	}

	fun archiveAllWorkspaceSessions(workspaceId: String) {
		viewModelScope.launch {
			val archived = api.archiveAllWorkspaceSessions(workspaceId) ?: return@launch
			mutableState.update { cur -> cur.copy(workspaceState = cur.workspaceState.copy(archivedSessionIds = archived, ready = true)) }
		}
	}

	fun togglePinSession(sessionId: String) {
		val isPinned = sessionId in mutableState.value.workspaceState.pinnedSessionIds
		viewModelScope.launch {
			val updated = if (isPinned) api.unpinSession(sessionId) else api.pinSession(sessionId)
			if (updated != null) {
				mutableState.update { cur -> cur.copy(workspaceState = cur.workspaceState.copy(pinnedSessionIds = updated, ready = true)) }
			}
		}
	}

	fun toggleArchiveSession(sessionId: String) {
		val isArchived = sessionId in mutableState.value.workspaceState.archivedSessionIds
		viewModelScope.launch {
			val updated = if (isArchived) api.unarchiveSession(sessionId) else api.archiveSession(sessionId, stopActivity = true)
			if (updated != null) {
				mutableState.update { cur -> cur.copy(workspaceState = cur.workspaceState.copy(archivedSessionIds = updated, ready = true)) }
			}
		}
	}

	fun renameSession(sessionId: String, title: String) {
		if (title.isBlank()) return
		viewModelScope.launch {
			val normalized = api.renameSession(sessionId, title.trim()) ?: return@launch
			mutableState.update { cur ->
				val snap = cur.snapshot ?: return@update cur
				cur.copy(snapshot = snap.copy(sessions = snap.sessions.map { if (it.id == sessionId) it.copy(title = normalized) else it }))
			}
		}
	}

	fun forkSession(sessionId: String) {
		viewModelScope.launch {
			val forkedId = api.forkSession(sessionId) ?: return@launch
			mutableState.update { it.copy(lastCreatedSessionId = forkedId, createNotice = "已分叉新会话") }
			refresh()
		}
	}

	fun refreshAccount() {
		accountJob?.cancel()
		accountJob = viewModelScope.launch {
			val state = api.loadAccountState() ?: return@launch
			ensureActive()
			mutableState.update { it.copy(accountState = state) }
			if (state.status == "credential-stored") {
				val profile = api.loadAccountProfile("zh-CN")
				ensureActive()
				if (profile != null) {
					if (!accountCacheNamespace.isNullOrBlank()) {
						NativeAccountSnapshotCache.updateLiveProfile(accountCacheNamespace, profile)
					}
					mutableState.update { it.copy(accountProfile = profile) }
				}
				val balance = api.loadAccountBalance("zh-CN")
				val notifications = api.loadAccountNotifications("zh-CN")
				ensureActive()
				mutableState.update { cur ->
					val mergedProfile = profile ?: cur.accountProfile
					val mergedBalance = balance ?: cur.accountBalance
					if (accountCache != null && !accountCacheNamespace.isNullOrBlank()) {
						accountCache.save(accountCacheNamespace, state, mergedProfile, mergedBalance)
					}
					cur.copy(
						accountProfile = mergedProfile,
						accountBalance = mergedBalance,
						accountNotifications = notifications,
					)
				}
			} else {
				if (state.status == "signed-out" && accountCache != null && !accountCacheNamespace.isNullOrBlank()) {
					accountCache.clear(accountCacheNamespace)
				}
				mutableState.update { it.copy(accountProfile = null, accountBalance = null, accountNotifications = emptyList()) }
			}
		}
	}

	fun dismissAccountNotification(id: String) {
		mutableState.update { cur ->
			cur.copy(accountNotifications = cur.accountNotifications.filterNot { it.id == id })
		}
		viewModelScope.launch {
			runCatching { api.dismissAccountNotification(id) }
		}
	}

	fun loadAutoReviewSafeCalls() {
		viewModelScope.launch {
			val result = runCatching { api.loadAutoReviewSafeCalls() }.getOrNull() ?: return@launch
			mutableState.update {
				it.copy(
					autoReviewSafeCalls = result.first,
					autoReviewSafeCallsWritable = result.second,
				)
			}
		}
	}

	fun setAutoReviewSafeCalls(enabled: Boolean) {
		val previous = mutableState.value.autoReviewSafeCalls
		mutableState.update { it.copy(autoReviewSafeCalls = enabled, isSavingAutoReviewSafeCalls = true) }
		viewModelScope.launch {
			val saved = runCatching { api.setAutoReviewSafeCalls(enabled) }.getOrDefault(false)
			mutableState.update {
				it.copy(
					autoReviewSafeCalls = if (saved) enabled else previous,
					isSavingAutoReviewSafeCalls = false,
					pluginNotice = if (saved) null else "设置未保存",
				)
			}
		}
	}

	fun signOutAccount() {
		viewModelScope.launch {
			if (api.signOutAccount()) {
				accountJob?.cancel()
				if (accountCache != null && !accountCacheNamespace.isNullOrBlank()) {
					accountCache.clear(accountCacheNamespace)
				}
				mutableState.update {
					it.copy(
						accountState = it.accountState?.copy(status = "signed-out"),
						accountProfile = null,
						accountBalance = null,
						accountNotifications = emptyList(),
					)
				}
			}
		}
	}

	fun loadHeroControls() {
		viewModelScope.launch {
			val controls = api.loadGlobalControls() ?: return@launch
			mutableState.update { it.copy(heroControls = controls) }
		}
	}

	// Only the home model chip and new-session creation consume this draft.
	// Do not invalidate the entire workspace on every slider release.
	var heroSelectedModel by mutableStateOf<NativeModelSelection?>(null)
		private set

	fun selectHeroModel(selection: NativeModelSelection) {
		heroSelectedModel = selection
	}

	fun selectHeroPermission(preset: String) {
		mutableState.update { it.copy(heroSelectedPermission = preset) }
	}

	fun applyLiveSessionTitle(sessionId: String, title: String) {
		val clean = title.trim()
		if (clean.isEmpty()) return
		mutableState.update { cur ->
			val snap = cur.snapshot ?: return@update cur
			if (snap.sessions.none { it.id == sessionId && it.title != clean }) return@update cur
			cur.copy(snapshot = snap.copy(sessions = snap.sessions.map { if (it.id == sessionId) it.copy(title = clean) else it }))
		}
	}

	fun loadPlugins() {
		pluginsJob?.cancel()
		pluginsJob = viewModelScope.launch {
			mutableState.update { it.copy(isLoadingPlugins = true, pluginError = null) }
			try {
				val bundles = api.listPluginBundles()
				val runtime = api.listRuntimePlugins()
				mutableState.update {
					it.copy(
						pluginBundles = bundles,
						runtimePlugins = runtime,
						isLoadingPlugins = false,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				mutableState.update { it.copy(isLoadingPlugins = false, pluginError = error.message ?: "无法加载插件列表") }
			}
		}
	}

	fun loadBundleDetail(name: String) {
		if (mutableState.value.bundleDetails.containsKey(name)) return
		viewModelScope.launch {
			val detail = api.readPluginBundleDetail(name, "zh-CN")
			mutableState.update { cur ->
				cur.copy(bundleDetails = cur.bundleDetails + (name to detail))
			}
		}
	}

	fun setPluginBundleEnabled(name: String, enabled: Boolean) {
		viewModelScope.launch {
			val ok = api.setPluginBundleEnabled(name, enabled)
			if (ok) {
				mutableState.update { cur ->
					cur.copy(
						pluginBundles = cur.pluginBundles.map { if (it.name == name) it.copy(enabled = enabled) else it },
						pluginNotice = if (enabled) "已启用插件" else "已停用插件",
					)
				}
				loadPlugins()
				refreshPluginUiCatalog()
			} else {
				mutableState.update { it.copy(pluginNotice = "切换插件状态失败，请稍后重试") }
			}
		}
	}

	fun setPluginRowEnabled(entryId: String, enabled: Boolean) {
		viewModelScope.launch {
			val ok = api.setPluginRowEnabled(entryId, enabled)
			if (ok) {
				mutableState.update { cur ->
					cur.copy(
						runtimePlugins = cur.runtimePlugins.map { if (it.entryId == entryId) it.copy(enabled = enabled) else it },
						pluginNotice = if (enabled) "已启用组件" else "已停用组件",
					)
				}
				refreshPluginUiCatalog()
			} else {
				mutableState.update { it.copy(pluginNotice = "切换组件状态失败") }
			}
		}
	}

	fun installPlugin(spec: String, registry: String? = null, onSuccess: (() -> Unit)? = null) {
		val trimmed = spec.trim()
		if (trimmed.isEmpty()) {
			mutableState.update { it.copy(installError = "请输入包名、Git 仓库地址或本地目录路径") }
			return
		}
		viewModelScope.launch {
			mutableState.update { it.copy(isInstallingPlugin = true, installError = null, pluginNotice = null) }
			val res = api.installPluginBundle(trimmed, registry)
			if (res.application == "failed") {
				mutableState.update {
					it.copy(
						isInstallingPlugin = false,
						installError = res.errorDiagnostic?.takeIf { d -> d.isNotBlank() }
							?: "安装失败（${res.errorCode ?: "未知原因"}）",
					)
				}
			} else {
				mutableState.update {
					it.copy(
						isInstallingPlugin = false,
						installError = null,
						pluginNotice = if (res.application == "restart-required") "已安装，重启 DSH 后生效" else "插件安装成功",
					)
				}
				loadPlugins()
				refreshPluginUiCatalog()
				onSuccess?.invoke()
			}
		}
	}

	fun clearInstallError() {
		mutableState.update { it.copy(installError = null) }
	}

	fun clearPluginNotice() {
		mutableState.update { it.copy(pluginNotice = null) }
	}

	fun uninstallPlugin(name: String) {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingPlugins = true, pluginNotice = null) }
			val res = api.removePluginBundle(name)
			if (res.application == "failed") {
				mutableState.update {
					it.copy(
						isLoadingPlugins = false,
						pluginNotice = res.errorDiagnostic?.takeIf { d -> d.isNotBlank() } ?: "卸载失败（${res.errorCode ?: "未知错误"}）",
					)
				}
			} else {
				mutableState.update { it.copy(pluginNotice = if (res.application == "restart-required") "已移除，重启 DSH 后生效" else "已卸载插件") }
				loadPlugins()
				refreshPluginUiCatalog()
			}
		}
	}

	fun loadPluginMarket(refresh: Boolean = false) {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingMarket = true, marketError = null) }
			val indexes = if (refresh || mutableState.value.marketIndexes.isEmpty()) {
				api.listPluginMarketIndexes()
			} else {
				mutableState.value.marketIndexes
			}
			val selectedUrl = mutableState.value.selectedMarketUrl?.takeIf { u -> indexes.any { it.url == u } }
				?: indexes.firstOrNull()?.url
			if (selectedUrl == null) {
				mutableState.update { it.copy(marketIndexes = indexes, selectedMarketUrl = null, marketEntries = emptyList(), isLoadingMarket = false) }
				return@launch
			}
			val entries = api.searchPluginMarket(selectedUrl, mutableState.value.marketQuery)
			mutableState.update {
				it.copy(
					marketIndexes = indexes,
					selectedMarketUrl = selectedUrl,
					marketEntries = entries,
					isLoadingMarket = false,
				)
			}
		}
	}

	fun updateMarketQuery(query: String) {
		mutableState.update { it.copy(marketQuery = query.take(MAX_QUERY_LENGTH)) }
	}

	fun selectMarketIndex(url: String) {
		mutableState.update { it.copy(selectedMarketUrl = url) }
		loadPluginMarket(refresh = false)
	}

	fun loadSchedules() {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingSchedules = true, scheduleError = null) }
			try {
				val list = api.listSchedules()
				mutableState.update { it.copy(schedules = list, isLoadingSchedules = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				mutableState.update { it.copy(isLoadingSchedules = false, scheduleError = error.message ?: "无法加载自动化任务") }
			}
		}
	}

	fun createSchedule(
		title: String,
		prompt: String,
		timingJson: String,
		targetJson: String? = null,
		onSuccess: (() -> Unit)? = null,
	) {
		viewModelScope.launch {
			try {
				val created = api.createSchedule(title, prompt, timingJson, targetJson)
				if (created != null) {
					mutableState.update { it.copy(scheduleNotice = "已创建自动化任务") }
					loadSchedules()
					onSuccess?.invoke()
				} else {
					mutableState.update { it.copy(scheduleNotice = "创建失败，请检查规则后重试") }
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(scheduleNotice = "创建失败，请稍后重试") }
			}
		}
	}

	fun editSchedule(
		id: String,
		action: String,
		patchJson: String? = null,
		expectedUpdatedAt: String? = null,
		onSuccess: (() -> Unit)? = null,
	) {
		viewModelScope.launch {
			try {
				val ok = api.editSchedule(id, action, patchJson, expectedUpdatedAt)
				if (ok) {
					val notice = when (action) {
						"delete" -> "已删除任务"
						else -> "已更新任务"
					}
					mutableState.update { it.copy(scheduleNotice = notice) }
					loadSchedules()
					onSuccess?.invoke()
				} else {
					mutableState.update { it.copy(scheduleNotice = "操作失败，请刷新后重试") }
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(scheduleNotice = "操作失败，请稍后重试") }
			}
		}
	}

	fun runSchedule(id: String) {
		viewModelScope.launch {
			try {
				val ok = api.runSchedule(id)
				mutableState.update {
					it.copy(scheduleNotice = if (ok) "已触发立即执行" else "触发执行失败")
				}
				if (ok) {
					loadScheduleHistory(id)
					loadSchedules()
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(scheduleNotice = "触发执行失败") }
			}
		}
	}

	fun loadScheduleHistory(id: String) {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingScheduleHistory = true) }
			try {
				val records = api.loadScheduleHistory(id, limit = 20)
				mutableState.update { cur ->
					cur.copy(
						scheduleHistoryById = cur.scheduleHistoryById + (id to records),
						isLoadingScheduleHistory = false,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(isLoadingScheduleHistory = false) }
			}
		}
	}

	fun deleteInactiveSchedules() {
		viewModelScope.launch {
			try {
				val count = api.deleteInactiveSchedules()
				mutableState.update {
					it.copy(scheduleNotice = if (count > 0) "已清空 $count 个已结束任务" else "没有可清空的已结束任务")
				}
				loadSchedules()
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(scheduleNotice = "清空失败，请稍后重试") }
			}
		}
	}

	fun clearScheduleNotice() {
		mutableState.update { it.copy(scheduleNotice = null) }
	}

	fun setPluginMarketIndexes(urls: List<String>, onSuccess: (() -> Unit)? = null) {
		viewModelScope.launch {
			try {
				val ok = api.setPluginMarketIndexes(urls)
				if (ok) {
					mutableState.update { it.copy(pluginNotice = "已更新插件索引源") }
					loadPluginMarket(refresh = true)
					onSuccess?.invoke()
				} else {
					mutableState.update { it.copy(pluginNotice = "保存索引源失败") }
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(pluginNotice = "保存索引源失败") }
			}
		}
	}

	fun loadQuotaMeterProviders(probe: Boolean = true) {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingQuotaProviders = true) }
			try {
				val list = api.loadQuotaMeterProviders(probe)
				mutableState.update { it.copy(quotaProviders = list, isLoadingQuotaProviders = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(isLoadingQuotaProviders = false) }
			}
		}
	}

	fun mutateQuotaMeterGateway(
		provider: String? = null,
		family: String? = null,
		resetSuppressed: Boolean = false,
	) {
		viewModelScope.launch {
			mutableState.update { it.copy(isMutatingQuotaGateway = true) }
			try {
				val updated = api.mutateQuotaMeterGateway(provider, family, resetSuppressed)
				mutableState.update { cur ->
					cur.copy(
						quotaProviders = updated ?: cur.quotaProviders,
						isMutatingQuotaGateway = false,
						pluginNotice = if (updated != null) "已更新网关识别配置" else "更新网关识别失败",
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update {
					it.copy(
						isMutatingQuotaGateway = false,
						pluginNotice = "更新网关识别失败",
					)
				}
			}
		}
	}

	fun consumeCreatedSessionId() {
		mutableState.update { it.copy(lastCreatedSessionId = null) }
	}

	fun onQueryChange(query: String) {
		mutableState.update { it.copy(query = query.take(MAX_QUERY_LENGTH)) }
	}

	fun refreshPluginUiCatalog() {
		if (pluginUiCatalogJob?.isActive == true) return
		pluginUiCatalogJob = viewModelScope.launch {
			try {
				val ns = accountCacheNamespace
				val cachedFrags = withContext(Dispatchers.IO) {
					if (pluginUiCache != null && !ns.isNullOrBlank()) pluginUiCache.loadBundleFragments(ns)
					else emptyMap()
				}
				val (catalog, nextFrags) = api.loadPluginUiCatalog(cachedFrags)
				val current = mutableState.value.pluginUiCatalog
				val preserved = if (catalog.bootRev.isNotBlank() && catalog.bootRev == current.bootRev) {
					NativePluginUiExtensionCache.mergeCatalogs(catalog, current.copy(
						sidebarPanels = current.sidebarPanels.filter { c -> catalog.sidebarPanels.any { it.panelId == c.panelId } },
						rightTabs = current.rightTabs.filter { c -> catalog.rightTabs.any { it.tabKindId == c.tabKindId } },
						detailActions = current.detailActions.filter { c -> catalog.detailActions.any { it.packageName == c.packageName && it.actionId == c.actionId } },
						toolViews = current.toolViews.filter { c -> catalog.toolViews.any { it.toolName == c.toolName } },
					))
				} else {
					catalog
				}
				mutableState.update { it.copy(pluginUiCatalog = preserved) }
				if (pluginUiCache != null && !ns.isNullOrBlank()) {
					withContext(Dispatchers.IO) {
						pluginUiCache.saveServerCatalog(ns, preserved)
						pluginUiCache.saveBundleFragments(ns, nextFrags)
					}
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				// Extension discovery is strictly best-effort and never breaks workspace loading.
			}
		}
	}

	fun onLivePluginCatalogHarvested(rawJson: String) {
		val parsed = DshDirectWireParser.parseUiExtensionsCatalogJson(rawJson) ?: return
		if (parsed.isEmpty()) return
		val merged = NativePluginUiExtensionCache.mergeCatalogs(mutableState.value.pluginUiCatalog, parsed)
		if (merged == mutableState.value.pluginUiCatalog) return
		mutableState.update { it.copy(pluginUiCatalog = merged) }
		val ns = accountCacheNamespace
		if (pluginUiCache != null && !ns.isNullOrBlank()) {
			viewModelScope.launch(Dispatchers.IO) {
				pluginUiCache.saveServerCatalog(ns, merged)
			}
		}
	}

	override fun onCleared() {
		refreshJob?.cancel()
		autoReconnectJob?.cancel()
		createJob?.cancel()
		directoryJob?.cancel()
		workspaceStreamJob?.cancel()
		sessionEventsJob?.cancel()
		accountJob?.cancel()
		pluginsJob?.cancel()
		pluginUiCatalogJob?.cancel()
		directoryGeneration += 1
		api.close()
		super.onCleared()
	}

	companion object {
		private const val MAX_QUERY_LENGTH = 256
		private const val MAX_CREATE_CWD_LENGTH = 4_096
	}
}

private data class CachedStartupBundle(
	val sessions: NativeCacheEntry<List<NativeSessionSummary>>?,
	val workspaces: NativeCacheEntry<NativeWorkspaceState>?,
	val account: CachedAccountSnapshot?,
	val pluginCatalog: NativePluginUiCatalog?,
)
