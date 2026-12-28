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

data class NativeSessionsUiState(
	val isLoading: Boolean = false,
	val isRefreshing: Boolean = false,
	val snapshot: NativeSessionSnapshot? = null,
	val query: String = "",
	val showCreateSession: Boolean = false,
	val createCwd: String = "",
	val isCreatingSession: Boolean = false,
	val createNotice: String? = null,
	val createError: String? = null,
	val directoryListing: NativeDirectoryListing? = null,
	val directoryBrowserVisible: Boolean = false,
	val isBrowsingDirectories: Boolean = false,
	val directoryError: String? = null,
	val showHiddenDirectories: Boolean = false,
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
) : ViewModel() {
	private val mutableState = MutableStateFlow(NativeSessionsUiState(isLoading = true))
	val state: StateFlow<NativeSessionsUiState> = mutableState.asStateFlow()
	private var generation = 0L
	private var refreshJob: Job? = null
	private var createJob: Job? = null
	private var directoryJob: Job? = null
	private var directoryGeneration = 0L

	init {
		viewModelScope.launch {
			val cached = withContext(Dispatchers.IO) {
				try {
					readCache?.loadSessions()
				} catch (_: Exception) {
					null
				}
			}
			if (cached != null && generation == 0L) {
				mutableState.update {
					it.copy(
						isLoading = false,
						snapshot = NativeSessionSnapshot(nativeCachedReadOnlyHello(), cached.value),
						showingCachedReadModel = true,
						readModelCachedAt = cached.savedAt,
					)
				}
			}
			if (generation == 0L) refresh()
		}
	}

	fun refresh() {
		val currentGeneration = ++generation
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
			try {
				val snapshot = api.loadSnapshot()
				if (generation != currentGeneration) return@launch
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
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (generation != currentGeneration) return@launch
				val apiError = error as? NativeApiException
				mutableState.update { current ->
					current.copy(
						isLoading = false,
						isRefreshing = false,
						errorCode = apiError?.code ?: "internal-error",
						errorMessage = apiError?.message ?: "Unable to load Native sessions",
					)
				}
			}
		}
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
					it.copy(isBrowsingDirectories = false, directoryError = apiError?.code ?: "directory-load-failed")
				}
			}
		}
	}

	fun selectDirectory(path: String) {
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
	}

	fun toggleHiddenDirectories() {
		mutableState.update { it.copy(showHiddenDirectories = !it.showHiddenDirectories) }
	}

	fun createSession() {
		val current = mutableState.value
		if (current.createCwd.isBlank() || current.isCreatingSession || current.snapshot?.hello?.sessionCreate != true) return
		createJob = viewModelScope.launch {
			mutableState.update { it.copy(isCreatingSession = true, createError = null, createNotice = null) }
			try {
				val receipt = api.createSession(current.createCwd)
				mutableState.update {
					it.copy(
						isCreatingSession = false,
						showCreateSession = false,
						createCwd = "",
						directoryListing = null,
						directoryBrowserVisible = false,
						createNotice = "Session accepted by the Host",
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
						createError = apiError?.message ?: "Unable to create session; not retried",
					)
				}
			}
		}
	}

	fun onQueryChange(query: String) {
		mutableState.update { it.copy(query = query.take(MAX_QUERY_LENGTH)) }
	}

	override fun onCleared() {
		refreshJob?.cancel()
		createJob?.cancel()
		directoryJob?.cancel()
		directoryGeneration += 1
		api.close()
		super.onCleared()
	}

	companion object {
		private const val MAX_QUERY_LENGTH = 256
		private const val MAX_CREATE_CWD_LENGTH = 4_096
	}
}
