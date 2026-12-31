package com.xiufeigo.dshremote.nativeui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class NativeSettingsUiState(
	val endpoint: String,
	val credentialSummary: String,
	val certificateSummary: String,
	val isLoading: Boolean = true,
	val upstreamStatus: String? = null,
	val managedSession: Boolean? = null,
	val sessionCount: Int? = null,
	val accountState: NativeAccountState? = null,
	val accountProfile: NativeAccountProfile? = null,
	val accountBalance: NativeAccountBalance? = null,
	val accountNotifications: List<NativeAccountNotification> = emptyList(),
	val agentPresetRoster: NativeAgentPresetRoster? = null,
	val providerStatuses: List<NativeProviderStatusInfo> = emptyList(),
	val modelsSettings: NativeModelsSettingsSnapshot? = null,
	val isLoadingProviders: Boolean = false,
	val isSavingProvider: Boolean = false,
	val modelsSavedNotice: String? = null,
	val modelsErrorMessage: String? = null,
	val sessionLogUploadEnabled: Boolean? = null,
	val sessionLogRevision: Long? = null,
	val credentialStatusMessage: String? = null,
	val isSavingCredential: Boolean = false,
	val recoveryReport: NativeRecoveryReport? = null,
	val errorCode: String? = null,
	val errorMessage: String? = null,
	val hostSettings: NativeHostSettingsDirectory? = null,
	val hostSettingsErrorCode: String? = null,
	val hostSettingsErrorMessage: String? = null,
	val hostSettingsDetailOpen: Boolean = false,
	val hostSettingsDetail: NativeHostSettingsDetail? = null,
	val hostSettingsNamespace: String? = null,
	val hostSettingsDetailLoading: Boolean = false,
	val hostSettingsSaving: Boolean = false,
	val hostSettingsDetailErrorCode: String? = null,
	val hostSettingsDetailErrorMessage: String? = null,
)

class NativeSettingsViewModel(
	private val api: NativeSessionApi,
	private val composerStore: NativeComposerStore,
	config: NativeConnectionConfig,
	initialAccountSignedIn: Boolean = false,
	initialAccountName: String? = null,
	initialAccountContact: String? = null,
	private val accountCache: NativeAccountSnapshotCache? = null,
	private val accountCacheNamespace: String? = config.storageNamespace(),
	initialAccountState: NativeAccountState? = null,
	initialAccountProfile: NativeAccountProfile? = null,
	initialAccountBalance: NativeAccountBalance? = null,
	initialAccountNotifications: List<NativeAccountNotification> = emptyList(),
	initialAgentPresetRoster: NativeAgentPresetRoster? = null,
) : ViewModel() {
	private val cachedAccount = if (
		initialAccountState == null &&
		!initialAccountSignedIn &&
		accountCache != null &&
		!accountCacheNamespace.isNullOrBlank()
	) {
		accountCache.load(accountCacheNamespace)
	} else {
		null
	}

	private val mutableState = MutableStateFlow(
		NativeSettingsUiState(
			endpoint = config.baseUrl.toString(),
			credentialSummary = "已授权此设备",
			certificateSummary = if (config.certificateSha256() != null) "已锁定服务器证书指纹" else "系统证书链信任",
			accountState = initialAccountState
				?: if (initialAccountSignedIn) NativeAccountState(status = "credential-stored")
				else cachedAccount?.state,
			accountProfile = initialAccountProfile
				?: if (initialAccountSignedIn) {
					NativeAccountSnapshotCache.initialProfile(accountCacheNamespace, initialAccountName, initialAccountContact)
						?: NativeAccountProfile(name = initialAccountName, contact = initialAccountContact)
				} else {
					cachedAccount?.profile
				},
			accountBalance = initialAccountBalance ?: cachedAccount?.balance,
			accountNotifications = initialAccountNotifications,
			agentPresetRoster = initialAgentPresetRoster,
		),
	)
	val state: StateFlow<NativeSettingsUiState> = mutableState.asStateFlow()
	private var refreshJob: Job? = null
	private var hostSettingsJob: Job? = null
	private var generation = 0L
	private var hostSettingsGeneration = 0L
	private var selectedHostNamespace: String? = null

	init {
		refresh()
	}

	/** Keep inline Tablet Settings modal instantaneously synced with live workspace account & presets. */
	fun syncFromWorkspaceState(
		accountState: NativeAccountState?,
		accountProfile: NativeAccountProfile?,
		accountBalance: NativeAccountBalance?,
		accountNotifications: List<NativeAccountNotification>,
		agentPresetRoster: NativeAgentPresetRoster?,
	) {
		mutableState.update { cur ->
			cur.copy(
				accountState = accountState ?: cur.accountState,
				accountProfile = if (accountState?.status == "signed-out") null else accountProfile ?: cur.accountProfile,
				accountBalance = if (accountState?.status == "signed-out") null else accountBalance ?: cur.accountBalance,
				accountNotifications = if (accountState?.status == "signed-out") emptyList() else accountNotifications.ifEmpty { cur.accountNotifications },
				agentPresetRoster = agentPresetRoster ?: cur.agentPresetRoster,
			)
		}
	}

	fun refresh() {
		val ticket = ++generation
		refreshJob?.cancel()
		refreshJob = viewModelScope.launch {
			mutableState.update {
				it.copy(
					isLoading = true,
					errorCode = null,
					errorMessage = null,
					hostSettingsErrorCode = null,
					hostSettingsErrorMessage = null,
					modelsErrorMessage = null,
				)
			}
			var snapshotFailure: Exception? = null
			var settingsFailure: Exception? = null
			val loaded = coroutineScope {
				val snapshotDef = async {
					try {
						api.loadSnapshot()
					} catch (error: CancellationException) {
						throw error
					} catch (error: Exception) {
						snapshotFailure = error
						null
					}
				}
				val hostDirDef = async {
					try {
						api.loadHostSettingsDirectory()
					} catch (error: CancellationException) {
						throw error
					} catch (error: Exception) {
						settingsFailure = error
						null
					}
				}
				val accStateDef = async { try { api.loadAccountState() } catch (_: Exception) { null } }
				val presetRosterDef = async { try { api.loadAgentPresets() } catch (_: Exception) { null } }
				val modelsDef = async {
					try {
						api.loadModelsSettingsSnapshot()
					} catch (error: CancellationException) {
						throw error
					} catch (_: Exception) {
						null
					}
				}

				val accState = accStateDef.await()
				val isSignedIn = accState?.status == "credential-stored"
				val accProfileDef = async { if (isSignedIn) try { api.loadAccountProfile("zh-CN") } catch (_: Exception) { null } else null }
				val accBalanceDef = async { if (isSignedIn) try { api.loadAccountBalance("zh-CN") } catch (_: Exception) { null } else null }
				val accNotifsDef = async { if (isSignedIn) try { api.loadAccountNotifications("zh-CN") } catch (_: Exception) { emptyList() } else emptyList() }
				val hostDir = hostDirDef.await()
				val sessionLogDef = async {
					if (hostDir?.namespaces?.any { it.ns == "session-log-deepseek" } == true) {
						try { api.loadHostSettingsDetail("session-log-deepseek") } catch (_: Exception) { null }
					} else {
						null
					}
				}
				SettingsParallelBundle(
					snapshot = snapshotDef.await(),
					hostSettings = hostDir,
					accState = accState,
					accProfile = accProfileDef.await(),
					accBalance = accBalanceDef.await(),
					accNotifs = accNotifsDef.await(),
					presetRoster = presetRosterDef.await(),
					modelsSnapshot = modelsDef.await(),
					sessionLogDetail = sessionLogDef.await(),
				)
			}
			if (generation != ticket) return@launch
			val snapshot = loaded.snapshot
			val accState = loaded.accState
			val accProfile = loaded.accProfile
			val accBalance = loaded.accBalance
			val sessionLogDetail = loaded.sessionLogDetail
			val sessionLogField = sessionLogDetail?.fields?.firstOrNull { it.kind == "boolean" }
			if (accState != null && accountCache != null && !accountCacheNamespace.isNullOrBlank()) {
				if (accState.status == "credential-stored") {
					accountCache.save(
						accountCacheNamespace,
						accState,
						accProfile ?: mutableState.value.accountProfile,
						accBalance ?: mutableState.value.accountBalance,
					)
				} else if (accState.status == "signed-out") {
					accountCache.clear(accountCacheNamespace)
				}
			}
			try {
				val report = withContext(Dispatchers.IO) {
					NativeLocalRecoveryInspector.inspect(composerStore, snapshot?.sessions.orEmpty())
				}
				if (generation != ticket) return@launch
				val apiError = snapshotFailure as? NativeApiException
				mutableState.update {
					it.copy(
						isLoading = false,
						upstreamStatus = snapshot?.hello?.upstreamStatus ?: it.upstreamStatus,
						managedSession = snapshot?.hello?.managedSession ?: it.managedSession,
						sessionCount = snapshot?.sessions?.size ?: it.sessionCount,
						accountState = accState ?: it.accountState,
						accountProfile = accProfile ?: if (accState?.status == "signed-out") null else it.accountProfile,
						accountBalance = accBalance ?: if (accState?.status == "signed-out") null else it.accountBalance,
						accountNotifications = if (accState?.status == "signed-out") emptyList() else loaded.accNotifs,
						agentPresetRoster = loaded.presetRoster ?: it.agentPresetRoster,
						modelsSettings = loaded.modelsSnapshot ?: it.modelsSettings,
						providerStatuses = loaded.modelsSnapshot?.providers ?: it.providerStatuses,
						sessionLogUploadEnabled = sessionLogField?.let { f -> f.valueJson == "true" } ?: it.sessionLogUploadEnabled,
						sessionLogRevision = sessionLogDetail?.revision ?: it.sessionLogRevision,
						recoveryReport = report,
						hostSettings = loaded.hostSettings ?: it.hostSettings,
						hostSettingsErrorCode = (settingsFailure as? NativeApiException)?.code,
						hostSettingsErrorMessage = settingsFailure?.message,
						errorCode = if (snapshot == null && loaded.hostSettings == null && accState == null) apiError?.code ?: "internal-error" else null,
						errorMessage = if (snapshot == null && loaded.hostSettings == null && accState == null) apiError?.message ?: "无法刷新设置" else null,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (generation != ticket) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isLoading = false,
						errorCode = apiError?.code ?: "recovery-inspection-failed",
						errorMessage = "本地恢复检查失败，数据未被覆盖",
					)
				}
			}
		}
	}

	fun openHostSettings(ns: String) {
		selectedHostNamespace = ns
		val ticket = ++hostSettingsGeneration
		hostSettingsJob?.cancel()
		mutableState.update {
			it.copy(
				hostSettingsDetailOpen = true,
				hostSettingsDetail = null,
				hostSettingsNamespace = ns,
				hostSettingsDetailLoading = true,
				hostSettingsSaving = false,
				hostSettingsDetailErrorCode = null,
				hostSettingsDetailErrorMessage = null,
			)
		}
		hostSettingsJob = viewModelScope.launch {
			try {
				val detail = api.loadHostSettingsDetail(ns)
				if (hostSettingsGeneration != ticket || selectedHostNamespace != ns) return@launch
				mutableState.update { it.copy(hostSettingsDetail = detail, hostSettingsDetailLoading = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (hostSettingsGeneration != ticket) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						hostSettingsDetailLoading = false,
						hostSettingsDetailErrorCode = apiError?.code ?: "internal-error",
						hostSettingsDetailErrorMessage = apiError?.message ?: "Unable to load Host settings",
					)
				}
			}
		}
	}

	fun closeHostSettings() {
		selectedHostNamespace = null
		hostSettingsGeneration += 1
		hostSettingsJob?.cancel()
		mutableState.update {
			it.copy(
				hostSettingsDetailOpen = false,
				hostSettingsDetail = null,
				hostSettingsNamespace = null,
				hostSettingsDetailLoading = false,
				hostSettingsSaving = false,
				hostSettingsDetailErrorCode = null,
				hostSettingsDetailErrorMessage = null,
			)
		}
	}

	fun refreshHostSettingsDetail() {
		selectedHostNamespace?.let(::openHostSettings)
	}

	fun signOutAccount() {
		viewModelScope.launch {
			if (api.signOutAccount()) {
				generation++
				refreshJob?.cancel()
				if (accountCache != null && !accountCacheNamespace.isNullOrBlank()) {
					accountCache.clear(accountCacheNamespace)
				}
				mutableState.update {
					it.copy(
						isLoading = false,
						accountState = it.accountState?.copy(status = "signed-out"),
						accountProfile = null,
						accountBalance = null,
						accountNotifications = emptyList(),
					)
				}
			}
		}
	}

	fun clearModelsNotice() {
		mutableState.update { it.copy(modelsSavedNotice = null, modelsErrorMessage = null) }
	}

	fun refreshModelsSettings() {
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingProviders = true, modelsErrorMessage = null) }
			val snap = runCatching { api.loadModelsSettingsSnapshot() }.getOrNull()
			mutableState.update {
				it.copy(
					isLoadingProviders = false,
					modelsSettings = snap ?: it.modelsSettings,
					providerStatuses = snap?.providers ?: it.providerStatuses,
					modelsErrorMessage = if (snap == null) "加载提供商目录失败" else null,
				)
			}
		}
	}

	suspend fun discoverModels(
		settingsNs: String,
		provider: String?,
		baseUrl: String?,
		apiProtocol: String?,
		apiKey: String?,
	): Result<List<NativeDiscoveredModel>> = api.discoverProviderModels(
		settingsNs = settingsNs,
		provider = provider,
		baseUrl = baseUrl,
		apiProtocol = apiProtocol,
		apiKey = apiKey,
	)

	/** Path-addressed editor save matching official ProviderEditor.tsx (keeps untouched fields like retryPolicy). */
	fun saveProviderEditor(
		target: NativeProviderStatusInfo,
		newKey: String,
		clearStoredKey: Boolean,
		baseUrl: String?,
		displayName: String?,
		apiProtocol: String?,
		models: List<NativeConfiguredModelDraft>?,
		resetModels: Boolean,
		onResult: (errorMessage: String?) -> Unit,
	) {
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true, modelsSavedNotice = null, modelsErrorMessage = null) }
			val keyTrimmed = newKey.trim()
			val keyRef = target.explicitApiKeyEnv?.takeIf { it.isNotBlank() }
				?: target.derivedApiKeyEnv.ifBlank { DshDirectWireParser.deriveProviderKeyRef(target.provider) }
			val isPiAi = target.adapterNs == "llm-pi-ai"
			val clearsDerivedRef = clearStoredKey && isPiAi &&
				target.nativeAuthEnvs.isNotEmpty() &&
				target.explicitApiKeyEnv == DshDirectWireParser.deriveProviderKeyRef(target.provider)

			val ops = JSONArray()
			fun addSet(seg: String, value: Any) {
				ops.put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray(target.settingsPath + seg))
						.put("value", value),
				)
			}
			fun addUnset(seg: String) {
				ops.put(
					JSONObject()
						.put("op", "unset")
						.put("path", JSONArray(target.settingsPath + seg)),
				)
			}

			val cleanBaseUrl = baseUrl?.trim().orEmpty()
			val prevUserBaseUrl = target.userBaseUrl?.trim().orEmpty()
			if (cleanBaseUrl != prevUserBaseUrl) {
				if (cleanBaseUrl.isEmpty()) addUnset("baseURL") else addSet("baseURL", cleanBaseUrl)
			}
			if (target.declared && isPiAi) {
				val cleanName = displayName?.trim().orEmpty()
				val prevName = target.userDisplayName?.trim().orEmpty()
				if (cleanName != prevName) {
					if (cleanName.isEmpty()) addUnset("displayName") else addSet("displayName", cleanName)
				}
				val cleanApi = apiProtocol?.trim().orEmpty()
				val prevApi = target.userApiProtocol?.trim().orEmpty()
				if (cleanApi != prevApi) {
					if (cleanApi.isEmpty()) addUnset("api") else addSet("api", cleanApi)
				}
			}
			if (resetModels && target.modelsOverridden) {
				addUnset("models")
			} else if (models != null) {
				val modelsArr = JSONArray()
				for (m in models) {
					val base = runCatching {
						if (!m.rawExtraJson.isNullOrBlank()) JSONObject(m.rawExtraJson) else JSONObject()
					}.getOrDefault(JSONObject())
					base.put("id", m.id.trim())
					if (!m.name.isNullOrBlank()) base.put("name", m.name.trim()) else base.remove("name")
					if (m.contextWindow != null && m.contextWindow > 0L) base.put("contextWindow", m.contextWindow) else base.remove("contextWindow")
					if (m.maxTokens != null && m.maxTokens > 0L) base.put("maxTokens", m.maxTokens) else base.remove("maxTokens")
					modelsArr.put(base)
				}
				addSet("models", modelsArr)
			}
			if (clearsDerivedRef) {
				addUnset("apiKeyEnv")
			} else if (isPiAi && target.explicitApiKeyEnv.isNullOrBlank() && keyTrimmed.isNotEmpty()) {
				addSet("apiKeyEnv", keyRef)
			}

			// Materialize an empty profile when adopting a dormant keyless catalog provider.
			val shouldMaterializeEmpty = !target.configured && isPiAi && ops.length() == 0 && target.settingsPath.isNotEmpty()
			if (shouldMaterializeEmpty) {
				ops.put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray(target.settingsPath))
						.put("value", JSONObject()),
				)
			}

			if (clearStoredKey) {
				val removed = api.unsetCredential(keyRef)
				if (!removed) {
					mutableState.update { it.copy(isSavingProvider = false) }
					onResult("清除 API 密钥失败，请重试")
					return@launch
				}
			}
			if (ops.length() > 0 && target.settingsNs.isNotBlank()) {
				val (ok, errMsg) = api.mutateSettingsOps(
					ns = target.settingsNs,
					opsJsonArray = ops.toString(),
					expectedRevision = target.namespaceRevision.takeIf { it >= 0L },
				)
				if (!ok) {
					mutableState.update { it.copy(isSavingProvider = false) }
					onResult(errMsg ?: "保存设置失败")
					return@launch
				}
			}
			if (keyTrimmed.isNotEmpty()) {
				val stored = api.setCredential(keyRef, keyTrimmed)
				if (!stored) {
					mutableState.update { it.copy(isSavingProvider = false) }
					onResult("保存 API 密钥失败，请重试")
					return@launch
				}
			}
			val updatedSnap = runCatching { api.loadModelsSettingsSnapshot() }.getOrNull()
			val freshDisplay = updatedSnap?.providers?.firstOrNull { it.provider == target.provider }?.displayName ?: target.displayName
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = updatedSnap ?: it.modelsSettings,
					providerStatuses = updatedSnap?.providers ?: it.providerStatuses,
					modelsSavedNotice = "已保存 $freshDisplay。",
				)
			}
			onResult(null)
		}
	}

	/** Creates a hand-declared pi-ai provider matching CustomProviderCard.tsx. */
	fun createCustomProviderFull(
		routeId: String,
		displayName: String,
		apiProtocol: String,
		baseUrl: String,
		apiKey: String,
		models: List<NativeConfiguredModelDraft>,
		onResult: (errorMessage: String?) -> Unit,
	) {
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true, modelsSavedNotice = null, modelsErrorMessage = null) }
			val cleanRoute = routeId.trim()
			val keyTrimmed = apiKey.trim()
			val keyRef = DshDirectWireParser.deriveProviderKeyRef(cleanRoute)
			val modelsArr = JSONArray()
			for (m in models) {
				val obj = JSONObject().put("id", m.id.trim())
				m.name?.trim()?.takeIf { it.isNotEmpty() }?.let { obj.put("name", it) }
				m.contextWindow?.takeIf { it > 0L }?.let { obj.put("contextWindow", it) }
				m.maxTokens?.takeIf { it > 0L }?.let { obj.put("maxTokens", it) }
				modelsArr.put(obj)
			}
			val profile = JSONObject()
				.put("api", apiProtocol)
				.put("baseURL", baseUrl.trim())
				.put("models", modelsArr)
				.apply {
					displayName.trim().takeIf { it.isNotEmpty() }?.let { put("displayName", it) }
					if (keyTrimmed.isNotEmpty()) put("apiKeyEnv", keyRef)
				}
			val ops = JSONArray().put(
				JSONObject()
					.put("op", "set")
					.put("path", JSONArray(listOf("providers", cleanRoute)))
					.put("value", profile),
			)
			val rev = mutableState.value.modelsSettings?.piAiRevision?.takeIf { it >= 0L }
			val (ok, errMsg) = api.mutateSettingsOps("llm-pi-ai", ops.toString(), rev)
			if (!ok) {
				mutableState.update { it.copy(isSavingProvider = false) }
				onResult(errMsg ?: "创建提供商失败")
				return@launch
			}
			if (keyTrimmed.isNotEmpty()) {
				val stored = api.setCredential(keyRef, keyTrimmed)
				if (!stored) {
					val snap = runCatching { api.loadModelsSettingsSnapshot() }.getOrNull()
					mutableState.update {
						it.copy(
							isSavingProvider = false,
							modelsSettings = snap ?: it.modelsSettings,
							providerStatuses = snap?.providers ?: it.providerStatuses,
						)
					}
					onResult("提供商已创建，但 API 密钥保存失败，请在编辑中重试")
					return@launch
				}
			}
			val updatedSnap = runCatching { api.loadModelsSettingsSnapshot() }.getOrNull()
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = updatedSnap ?: it.modelsSettings,
					providerStatuses = updatedSnap?.providers ?: it.providerStatuses,
					modelsSavedNotice = "已保存 ${displayName.trim().ifEmpty { cleanRoute }}。",
				)
			}
			onResult(null)
		}
	}

	/** Deletes a removable provider profile matching removeProviderProfile in ModelsSection.tsx. */
	fun deleteProviderProfile(
		target: NativeProviderStatusInfo,
		onResult: (errorMessage: String?) -> Unit,
	) {
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true, modelsSavedNotice = null, modelsErrorMessage = null) }
			val managedRef = DshDirectWireParser.deriveProviderKeyRef(target.provider)
			if (target.explicitApiKeyEnv == managedRef && target.keyConfigured) {
				val removed = api.unsetCredential(managedRef)
				if (!removed) {
					mutableState.update { it.copy(isSavingProvider = false) }
					onResult("删除存储的 API 密钥失败")
					return@launch
				}
			}
			val ops = JSONArray().put(
				JSONObject()
					.put("op", "unset")
					.put("path", JSONArray(target.settingsPath)),
			)
			val (ok, errMsg) = api.mutateSettingsOps(
				ns = target.settingsNs,
				opsJsonArray = ops.toString(),
				expectedRevision = null,
			)
			if (!ok) {
				mutableState.update { it.copy(isSavingProvider = false) }
				onResult(errMsg ?: "删除提供商失败")
				return@launch
			}
			val updatedSnap = runCatching { api.loadModelsSettingsSnapshot() }.getOrNull()
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = updatedSnap ?: it.modelsSettings,
					providerStatuses = updatedSnap?.providers ?: it.providerStatuses,
				)
			}
			onResult(null)
		}
	}

	/** Saves auxiliary-model namespace preference matching AuxiliaryModels.tsx. */
	fun saveAuxiliaryPreference(
		provider: String?,
		model: String?,
		effort: String?,
		onResult: (errorMessage: String?) -> Unit = {},
	) {
		val aux = mutableState.value.modelsSettings?.auxiliary ?: return
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true) }
			val ops = JSONArray()
			if (effort != null) {
				if (effort.isEmpty()) {
					ops.put(JSONObject().put("op", "unset").put("path", JSONArray(listOf("reasoningEffort"))))
				} else {
					ops.put(
						JSONObject()
							.put("op", "set")
							.put("path", JSONArray(listOf("reasoningEffort")))
							.put("value", effort),
					)
				}
			} else {
				val modelVal: Any = if (provider.isNullOrBlank() || model.isNullOrBlank()) {
					"automatic"
				} else {
					JSONObject().put("provider", provider).put("model", model)
				}
				ops.put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray(listOf("model")))
						.put("value", modelVal),
				)
				ops.put(JSONObject().put("op", "unset").put("path", JSONArray(listOf("reasoningEffort"))))
			}
			val (ok, errMsg) = api.mutateSettingsOps(
				ns = "auxiliary-model",
				opsJsonArray = ops.toString(),
				expectedRevision = aux.namespaceRevision.takeIf { it >= 0L },
			)
			val updatedSnap = if (ok) runCatching { api.loadModelsSettingsSnapshot() }.getOrNull() else null
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = updatedSnap ?: it.modelsSettings,
					providerStatuses = updatedSnap?.providers ?: it.providerStatuses,
				)
			}
			onResult(if (ok) null else errMsg ?: "无法确认是否已保存，请重新加载设置后再试")
		}
	}

	fun saveCredential(ref: String, value: String) {
		val trimmed = value.trim()
		if (ref.isBlank() || trimmed.isEmpty()) return
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingCredential = true, credentialStatusMessage = null) }
			val ok = api.setCredential(ref, trimmed)
			val snap = if (ok) runCatching { api.loadModelsSettingsSnapshot() }.getOrNull() else null
			mutableState.update {
				it.copy(
					isSavingCredential = false,
					modelsSettings = snap ?: it.modelsSettings,
					providerStatuses = snap?.providers ?: it.providerStatuses,
					credentialStatusMessage = if (ok) "已保存 $ref" else "保存 $ref 失败",
				)
			}
		}
	}

	fun removeCredential(ref: String) {
		if (ref.isBlank()) return
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingCredential = true, credentialStatusMessage = null) }
			val ok = api.unsetCredential(ref)
			val snap = if (ok) runCatching { api.loadModelsSettingsSnapshot() }.getOrNull() else null
			mutableState.update {
				it.copy(
					isSavingCredential = false,
					modelsSettings = snap ?: it.modelsSettings,
					providerStatuses = snap?.providers ?: it.providerStatuses,
					credentialStatusMessage = if (ok) "已移除 $ref" else "移除 $ref 失败",
				)
			}
		}
	}

	fun refreshProviderStatuses() = refreshModelsSettings()

	fun saveCustomProvider(
		providerId: String,
		apiProtocol: String,
		baseUrl: String,
		apiKeyRef: String?,
		modelId: String,
		onSuccess: () -> Unit = {},
	) {
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true, credentialStatusMessage = null) }
			val ok = runCatching {
				api.saveCustomProvider(providerId, apiProtocol, baseUrl, apiKeyRef, modelId)
			}.getOrDefault(false)
			val snap = if (ok) runCatching { api.loadModelsSettingsSnapshot() }.getOrNull() else null
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = snap ?: it.modelsSettings,
					providerStatuses = snap?.providers ?: it.providerStatuses,
					credentialStatusMessage = if (ok) "已添加自定义服务商 $providerId" else "添加服务商失败，请检查配置",
				)
			}
			if (ok) onSuccess()
		}
	}

	fun removeCustomProvider(providerId: String) {
		viewModelScope.launch {
			mutableState.update { it.copy(isSavingProvider = true, credentialStatusMessage = null) }
			val ok = runCatching { api.removeCustomProvider(providerId) }.getOrDefault(false)
			val snap = if (ok) runCatching { api.loadModelsSettingsSnapshot() }.getOrNull() else null
			mutableState.update {
				it.copy(
					isSavingProvider = false,
					modelsSettings = snap ?: it.modelsSettings,
					providerStatuses = snap?.providers ?: it.providerStatuses,
					credentialStatusMessage = if (ok) "已移除服务商 $providerId" else "移除服务商失败",
				)
			}
		}
	}

	fun setSessionLogUpload(enabled: Boolean) {
		viewModelScope.launch {
			try {
				val detail = api.loadHostSettingsDetail("session-log-deepseek")
				val field = detail.fields.firstOrNull { it.kind == "boolean" } ?: return@launch
				val updated = api.mutateHostSetting("session-log-deepseek", field.path, if (enabled) "true" else "false", detail.revision)
				val updatedField = updated.fields.firstOrNull { it.kind == "boolean" }
				mutableState.update {
					it.copy(
						sessionLogUploadEnabled = updatedField?.let { f -> f.valueJson == "true" } ?: enabled,
						sessionLogRevision = updated.revision,
					)
				}
			} catch (_: Exception) {
			}
		}
	}

	fun resetHostSetting(field: NativeHostSettingField) {
		val detail = mutableState.value.hostSettingsDetail ?: return
		if (!detail.mutationsEnabled || mutableState.value.hostSettingsSaving) return
		val ns = detail.ns
		val ticket = ++hostSettingsGeneration
		hostSettingsJob?.cancel()
		mutableState.update {
			it.copy(hostSettingsSaving = true, hostSettingsDetailErrorCode = null, hostSettingsDetailErrorMessage = null)
		}
		hostSettingsJob = viewModelScope.launch {
			try {
				val updated = api.unsetHostSetting(ns, field.path, detail.revision)
				if (hostSettingsGeneration != ticket || selectedHostNamespace != ns) return@launch
				mutableState.update { current ->
					current.copy(
						hostSettingsDetail = updated,
						hostSettingsSaving = false,
						hostSettingsDetailErrorCode = null,
						hostSettingsDetailErrorMessage = null,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (hostSettingsGeneration != ticket) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						hostSettingsSaving = false,
						hostSettingsDetailErrorCode = apiError?.code ?: "internal-error",
						hostSettingsDetailErrorMessage = apiError?.message ?: "无法恢复默认值",
					)
				}
			}
		}
	}

	fun saveHostSetting(field: NativeHostSettingField, input: String, onSuccess: () -> Unit) {
		val detail = mutableState.value.hostSettingsDetail ?: return
		if (!detail.mutationsEnabled || mutableState.value.hostSettingsSaving) return
		val authoritativeField = detail.fields.firstOrNull { it.pathKey == field.pathKey } ?: return
		val valueJson = try {
			encodeNativeHostSettingValue(authoritativeField, input)
		} catch (error: NativeContractException) {
			mutableState.update { it.copy(hostSettingsDetailErrorCode = "invalid-request", hostSettingsDetailErrorMessage = error.message) }
			return
		}
		val ns = detail.ns
		val ticket = ++hostSettingsGeneration
		hostSettingsJob?.cancel()
		mutableState.update {
			it.copy(hostSettingsSaving = true, hostSettingsDetailErrorCode = null, hostSettingsDetailErrorMessage = null)
		}
		hostSettingsJob = viewModelScope.launch {
			try {
				val updated = api.mutateHostSetting(ns, authoritativeField.path, valueJson, detail.revision)
				if (hostSettingsGeneration != ticket || selectedHostNamespace != ns) return@launch
				mutableState.update { current ->
					val directory = current.hostSettings?.let { held ->
						held.copy(namespaces = held.namespaces.map { entry ->
							if (entry.ns == ns) entry.copy(revision = updated.revision, userOverride = true) else entry
						})
					}
					current.copy(
						hostSettings = directory,
						hostSettingsDetail = updated,
						hostSettingsSaving = false,
						hostSettingsDetailErrorCode = null,
						hostSettingsDetailErrorMessage = null,
					)
				}
				onSuccess()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (hostSettingsGeneration != ticket) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						hostSettingsSaving = false,
						hostSettingsDetailErrorCode = apiError?.code ?: "internal-error",
						hostSettingsDetailErrorMessage = apiError?.message ?: "Unable to save Host setting; no retry was attempted",
					)
				}
			}
		}
	}

	fun setAgentPresetChatEnabled(enabled: Boolean) {
		val dir = mutableState.value.hostSettings ?: return
		if (!dir.hostWritable) return
		val nsEntry = dir.namespaces.firstOrNull { it.ns == "ui-agent-preset" } ?: return
		viewModelScope.launch {
			try {
				val ops = JSONArray().put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray().put("chatEnabled"))
						.put("value", enabled),
				)
				val (ok, errMsg) = api.mutateSettingsOps("ui-agent-preset", ops.toString(), nsEntry.revision)
				val refreshedDir = runCatching { api.loadHostSettingsDirectory() }.getOrNull()
				val refreshedRoster = runCatching { api.loadAgentPresets() }.getOrNull()
				mutableState.update {
					it.copy(
						hostSettings = refreshedDir ?: it.hostSettings,
						agentPresetRoster = refreshedRoster ?: it.agentPresetRoster,
						errorMessage = if (ok) null else errMsg ?: "无法保存聊天模式设置，请重试",
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				mutableState.update { it.copy(errorMessage = error.message ?: "无法保存聊天模式设置，请重试") }
			}
		}
	}

	fun setAgentPresetLegacyEnabled(enabled: Boolean) {
		val dir = mutableState.value.hostSettings ?: return
		if (!dir.hostWritable) return
		val nsEntry = dir.namespaces.firstOrNull { it.ns == "agent-preset-registry" } ?: return
		val currentDefault = mutableState.value.agentPresetRoster?.presets?.firstOrNull { it.isDefault }?.id
		viewModelScope.launch {
			try {
				val ops = JSONArray().put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray().put("legacyEnabled"))
						.put("value", enabled),
				)
				if (enabled && !currentDefault.isNullOrBlank()) {
					ops.put(
						JSONObject()
							.put("op", "set")
							.put("path", JSONArray().put("selectedDefault"))
							.put("value", currentDefault),
					)
				}
				val (ok, errMsg) = api.mutateSettingsOps("agent-preset-registry", ops.toString(), nsEntry.revision)
				val refreshedRoster = runCatching { api.loadAgentPresets() }.getOrNull()
				val refreshedDir = runCatching { api.loadHostSettingsDirectory() }.getOrNull()
				mutableState.update {
					it.copy(
						agentPresetRoster = refreshedRoster ?: it.agentPresetRoster,
						hostSettings = refreshedDir ?: it.hostSettings,
						errorMessage = if (ok) null else errMsg ?: "无法保存传统模式设置，请重试",
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				mutableState.update { it.copy(errorMessage = error.message ?: "无法保存传统模式设置，请重试") }
			}
		}
	}

	fun setAgentPresetHostDefault(presetId: String) {
		val dir = mutableState.value.hostSettings ?: return
		if (!dir.hostWritable) return
		val nsEntry = dir.namespaces.firstOrNull { it.ns == "agent-preset-registry" } ?: return
		viewModelScope.launch {
			try {
				val ops = JSONArray().put(
					JSONObject()
						.put("op", "set")
						.put("path", JSONArray().put("selectedDefault"))
						.put("value", presetId),
				)
				val (ok, errMsg) = api.mutateSettingsOps("agent-preset-registry", ops.toString(), nsEntry.revision)
				val refreshedRoster = runCatching { api.loadAgentPresets() }.getOrNull()
				val refreshedDir = runCatching { api.loadHostSettingsDirectory() }.getOrNull()
				mutableState.update {
					it.copy(
						agentPresetRoster = refreshedRoster ?: it.agentPresetRoster,
						hostSettings = refreshedDir ?: it.hostSettings,
						errorMessage = if (ok) null else errMsg ?: "无法更新默认会话模式，请重试",
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				mutableState.update { it.copy(errorMessage = error.message ?: "无法更新默认会话模式，请重试") }
			}
		}
	}

	suspend fun readAgentPresetSource(id: String): String? = api.readAgentPresetSource(id)

	override fun onCleared() {
		refreshJob?.cancel()
		hostSettingsJob?.cancel()
		api.close()
		super.onCleared()
	}
}

private data class SettingsParallelBundle(
	val snapshot: NativeSessionSnapshot?,
	val hostSettings: NativeHostSettingsDirectory?,
	val accState: NativeAccountState?,
	val accProfile: NativeAccountProfile?,
	val accBalance: NativeAccountBalance?,
	val accNotifs: List<NativeAccountNotification>,
	val presetRoster: NativeAgentPresetRoster?,
	val modelsSnapshot: NativeModelsSettingsSnapshot?,
	val sessionLogDetail: NativeHostSettingsDetail?,
)
