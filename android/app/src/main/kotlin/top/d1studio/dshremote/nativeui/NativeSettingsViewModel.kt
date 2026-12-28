package top.d1studio.dshremote.nativeui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NativeSettingsUiState(
	val endpoint: String,
	val credentialSummary: String,
	val certificateSummary: String,
	val isLoading: Boolean = true,
	val upstreamStatus: String? = null,
	val managedSession: Boolean? = null,
	val sessionCount: Int? = null,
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
) : ViewModel() {
	private val mutableState = MutableStateFlow(NativeSettingsUiState(
		endpoint = config.baseUrl.toString(),
		credentialSummary = "Device Cookie available · private local key ${config.storageNamespace().take(12)}...",
		certificateSummary = config.certificateSha256()?.let { pin ->
			"Pinned SHA-256 ${pin.take(12)}...${pin.takeLast(8)}"
		} ?: "System CA first · existing App TOFU pin not stored",
	))
	val state: StateFlow<NativeSettingsUiState> = mutableState.asStateFlow()
	private var refreshJob: Job? = null
	private var hostSettingsJob: Job? = null
	private var generation = 0L
	private var hostSettingsGeneration = 0L
	private var selectedHostNamespace: String? = null

	init {
		refresh()
	}

	fun refresh() {
		val ticket = ++generation
		refreshJob?.cancel()
		refreshJob = viewModelScope.launch {
			mutableState.update { it.copy(isLoading = true, errorCode = null, errorMessage = null, hostSettingsErrorCode = null, hostSettingsErrorMessage = null) }
			var failure: Exception? = null
			val snapshot = try {
				api.loadSnapshot()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				failure = error
				null
			}
			var settingsFailure: Exception? = null
			val hostSettings = if (snapshot == null) null else try {
				api.loadHostSettingsDirectory()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				settingsFailure = error
				null
			}
			try {
				val report = withContext(Dispatchers.IO) {
					NativeLocalRecoveryInspector.inspect(composerStore, snapshot?.sessions.orEmpty())
				}
				if (generation != ticket) return@launch
				if (snapshot != null) {
					mutableState.update {
						it.copy(
							isLoading = false,
							upstreamStatus = snapshot.hello.upstreamStatus,
							managedSession = snapshot.hello.managedSession,
							sessionCount = snapshot.sessions.size,
							recoveryReport = report,
							hostSettings = hostSettings ?: it.hostSettings,
							hostSettingsErrorCode = (settingsFailure as? NativeApiException)?.code,
							hostSettingsErrorMessage = settingsFailure?.message,
						)
					}
				} else {
					val apiError = failure as? NativeApiException
					mutableState.update {
						it.copy(
							isLoading = false,
							recoveryReport = report,
							errorCode = apiError?.code ?: "internal-error",
							errorMessage = apiError?.message ?: "Unable to refresh Native settings",
						)
					}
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
						errorMessage = "Local recovery inspection failed; no state was overwritten",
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

	override fun onCleared() {
		refreshJob?.cancel()
		hostSettingsJob?.cancel()
		api.close()
		super.onCleared()
	}
}
