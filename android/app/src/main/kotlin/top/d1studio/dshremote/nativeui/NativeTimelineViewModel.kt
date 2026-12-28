package top.d1studio.dshremote.nativeui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class NativeTimelineUiState(
	val isLoading: Boolean = false,
	val isRefreshing: Boolean = false,
	val snapshot: NativeTimelineSnapshot? = null,
	val capabilities: NativeHello? = null,
	val draft: String = "",
	val attachments: List<NativeDraftAttachment> = emptyList(),
	val pendingPrompt: NativePendingPrompt? = null,
	val isRestoringComposer: Boolean = true,
	val isReconciling: Boolean = false,
	val isImportingAttachments: Boolean = false,
	val persistenceError: String? = null,
	val persistenceBlocked: Boolean = false,
	val isSending: Boolean = false,
	val isCancelling: Boolean = false,
	val isLoadingHistory: Boolean = false,
	val historyError: String? = null,
	val pendingApproval: NativeApprovalRequest? = null,
	val isAnsweringApproval: Boolean = false,
	val approvalNotice: String? = null,
	val pendingQuestion: NativeQuestionRequest? = null,
	val questionDrafts: Map<String, NativeQuestionDraft> = emptyMap(),
	val isAnsweringQuestion: Boolean = false,
	val questionNotice: String? = null,
	val controls: NativeSessionControls? = null,
	val controlsError: String? = null,
	val controlsStale: Boolean = false,
	val controlsPanel: String? = null,
	val isChangingModel: Boolean = false,
	val isChangingPermission: Boolean = false,
	val pendingDangerPermission: String? = null,
	val dangerConfirmed: Boolean = false,
	val controlsNotice: String? = null,
	val mutationNotice: String? = null,
	val workspaceFilesVisible: Boolean = false,
	val workspaceFileListing: NativeWorkspaceFileListing? = null,
	val workspaceFilesCanGoUp: Boolean = false,
	val isLoadingWorkspaceFiles: Boolean = false,
	val workspaceFilesError: String? = null,
	val workspaceFileNotice: String? = null,
	val savingWorkspaceFilePath: String? = null,
	val liveConnected: Boolean = false,
	val liveError: String? = null,
	val sessionActivity: String? = null,
	val errorCode: String? = null,
	val errorMessage: String? = null,
	val showingCachedReadModel: Boolean = false,
	val readModelCachedAt: Long? = null,
)

class NativeTimelineViewModel(
	private val api: NativeTimelineApi,
	private val sessionId: String,
	private val composerStore: NativeComposerStore,
	private val notificationController: NativeNotificationController? = null,
	private val readCache: NativeReadCache? = null,
) : ViewModel() {
	private val mutableState = MutableStateFlow(NativeTimelineUiState(isLoading = true))
	val state: StateFlow<NativeTimelineUiState> = mutableState.asStateFlow()
	private var generation = 0L
	private var refreshJob: Job? = null
	private var promptJob: Job? = null
	private var cancelJob: Job? = null
	private var eventsJob: Job? = null
	private var historyJob: Job? = null
	private var approvalJob: Job? = null
	private var questionJob: Job? = null
	private var controlsJob: Job? = null
	private var modelJob: Job? = null
	private var permissionJob: Job? = null
	private var workspaceFilesJob: Job? = null
	private var workspaceFileSaveJob: Job? = null
	private var workspaceFilesGeneration = 0L
	private var workspaceFilesRequestPath: String? = null
	private val workspaceFilesBackStack = ArrayDeque<String>()
	private var controlsGeneration = 0L
	private var historyEpoch = 0L
	private var historyThroughSeq: Long? = null
	private val persistenceMutex = Mutex()
	private var persistenceGeneration = 0L
	private var activeAttachmentImports = 0
	private val closedApprovalIds = mutableSetOf<String>()
	private val closedQuestionIds = mutableSetOf<String>()
	private val imageCacheMutex = Mutex()
	private val imageCache = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
	private var imageCacheBytes = 0L
	private val timelineCacheWrites = Channel<NativeTimelineSnapshot>(capacity = Channel.CONFLATED)

	init {
		if (readCache != null) {
			viewModelScope.launch(Dispatchers.IO) {
				for (snapshot in timelineCacheWrites) {
					try {
						readCache.saveTimeline(nativeTimelineCacheProjection(snapshot), System.currentTimeMillis())
					} catch (_: Exception) {
						// Rebuildable cache I/O is best-effort; Host read success remains authoritative.
					}
				}
			}
		}
		require(sessionId.isNotBlank() && sessionId.length <= 256 && sessionId.none { it.isISOControl() })
		viewModelScope.launch {
			try {
				val restored = withContext(Dispatchers.IO) { composerStore.load(sessionId) }
				mutableState.update {
					it.copy(
						draft = restored.draft,
						attachments = restored.attachments,
						pendingPrompt = restored.pendingPrompt,
						isRestoringComposer = false,
						mutationNotice = if (restored.pendingPrompt?.state == "unknown") {
							"Recovered an unknown prompt outcome; reconcile before creating a new attempt"
						} else {
							null
						},
					)
				}
			} catch (error: Exception) {
				mutableState.update {
					it.copy(
						isRestoringComposer = false,
						persistenceError = "Persistent composer state is unreadable; it was not overwritten",
						persistenceBlocked = true,
					)
				}
			}
			val cached = withContext(Dispatchers.IO) {
				try {
					readCache?.loadTimeline(sessionId)
				} catch (_: Exception) {
					null
				}
			}
			if (cached != null) {
				historyEpoch += 1
				mutableState.update {
					it.copy(
						isLoading = false,
						snapshot = cached.value,
						capabilities = nativeCachedReadOnlyHello(),
						showingCachedReadModel = true,
						readModelCachedAt = cached.savedAt,
					)
				}
			}
			refresh()
		}
	}

	private fun scheduleTimelineCache(snapshot: NativeTimelineSnapshot) {
		if (readCache != null) timelineCacheWrites.trySend(snapshot)
	}

	private fun persistedComposer(): NativePersistedComposer {
		val current = mutableState.value
		return NativePersistedComposer(current.draft, current.attachments, current.pendingPrompt)
	}

	private fun schedulePersist() {
		if (mutableState.value.persistenceBlocked) return
		val ticket = ++persistenceGeneration
		viewModelScope.launch(Dispatchers.IO) {
			persistenceMutex.withLock {
				if (ticket != persistenceGeneration) return@withLock
				try {
					composerStore.save(sessionId, persistedComposer())
					mutableState.update { it.copy(persistenceError = null) }
				} catch (error: Exception) {
					mutableState.update { it.copy(persistenceError = "Draft persistence failed; no write was sent automatically") }
				}
			}
		}
	}

	private suspend fun saveStateNow(): Boolean {
		if (mutableState.value.persistenceBlocked) return false
		++persistenceGeneration
		return withContext(Dispatchers.IO) {
			persistenceMutex.withLock {
				try {
					composerStore.save(sessionId, persistedComposer())
					mutableState.update { it.copy(persistenceError = null) }
					true
				} catch (error: Exception) {
					mutableState.update { it.copy(persistenceError = "Composer persistence failed; write was not sent") }
					false
				}
			}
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
				val capabilities = api.loadCapabilities()
				val snapshot = api.loadTimeline(sessionId)
				if (generation != currentGeneration) return@launch
				historyEpoch += 1
				historyThroughSeq = snapshot.cursor
				historyJob?.cancel()
				scheduleTimelineCache(snapshot)
				mutableState.update { current ->
					current.copy(
						isLoading = false,
						isRefreshing = false,
						snapshot = snapshot,
						capabilities = capabilities,
						showingCachedReadModel = false,
						readModelCachedAt = null,
						isLoadingHistory = false,
						historyError = null,
					)
				}
				if (capabilities.sessionEvents) startEventStream() else {
					eventsJob?.cancel()
					mutableState.update { it.copy(liveConnected = false) }
				}
				reconcileVisibleSnapshot(snapshot)
				if (capabilities.sessionControls) refreshControls()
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
						errorMessage = apiError?.message ?: "Unable to load Native timeline",
					)
				}
			}
		}
	}

	private fun startEventStream() {
		if (eventsJob?.isActive == true) return
		eventsJob = viewModelScope.launch {
			var failures = 0
			while (true) {
				var streamError: NativeApiException? = null
				mutableState.update {
					it.copy(
						pendingApproval = null,
						pendingQuestion = null,
						questionDrafts = emptyMap(),
						controlsStale = true,
						controlsPanel = null,
						pendingDangerPermission = null,
						dangerConfirmed = false,
					)
				}
				try {
					mutableState.update { it.copy(liveError = null) }
					api.streamEvents(sessionId).collect { event ->
						notificationController?.onEvent(event)
						when (event) {
							is NativeTimelineSnapshotEvent -> {
								failures = 0
								historyEpoch += 1
								historyThroughSeq = event.snapshot.cursor
								historyJob?.cancel()
								scheduleTimelineCache(event.snapshot)
								mutableState.update {
									it.copy(
										snapshot = event.snapshot,
										isLoading = false,
										showingCachedReadModel = false,
										readModelCachedAt = null,
										liveConnected = true,
										liveError = null,
										isLoadingHistory = false,
										historyError = null,
										errorCode = null,
										errorMessage = null,
									)
								}
								refreshControls()
								reconcileVisibleSnapshot(event.snapshot)
							}
							is NativeTimelineEntryEvent -> {
								mutableState.update { current ->
									val snapshot = current.snapshot ?: return@update current
									current.copy(snapshot = applyNativeTimelineEntry(snapshot, event), liveConnected = true)
								}
								mutableState.value.snapshot?.let { snapshot ->
									reconcileVisibleSnapshot(snapshot)
									scheduleTimelineCache(snapshot)
								}
							}
							is NativeTimelineActivityEvent -> {
								mutableState.update {
									it.copy(
										sessionActivity = event.state,
										liveConnected = true,
										pendingApproval = if (event.state == "running") it.pendingApproval else null,
										pendingQuestion = if (event.state == "running") it.pendingQuestion else null,
									)
								}
								if (event.state != "running") refresh()
							}
							is NativeApprovalRequest -> {
								closedApprovalIds.remove(event.eventId)
								mutableState.update {
									it.copy(pendingApproval = if (it.capabilities?.approvals == true) event else null, liveConnected = true)
								}
							}
							is NativeApprovalCancel -> {
								closedApprovalIds += event.eventId
								mutableState.update { current ->
									current.copy(
										pendingApproval = current.pendingApproval?.takeUnless { it.eventId == event.eventId },
										approvalNotice = if (current.pendingApproval?.eventId == event.eventId) "Approval closed by the Host" else current.approvalNotice,
									)
								}
							}
							is NativeQuestionRequest -> {
								closedQuestionIds.remove(event.eventId)
								mutableState.update {
									it.copy(
										pendingQuestion = if (it.capabilities?.userQuestions == true) event else null,
										questionDrafts = if (it.capabilities?.userQuestions == true) {
											event.questions.associate { question -> question.id to NativeQuestionDraft() }
										} else {
											emptyMap()
										},
										liveConnected = true,
									)
								}
							}
							is NativeInteractionCancel -> {
								closedQuestionIds += event.eventId
								mutableState.update { current ->
									val matches = current.pendingQuestion?.eventId == event.eventId
									current.copy(
										pendingQuestion = if (matches) null else current.pendingQuestion,
										questionDrafts = if (matches) emptyMap() else current.questionDrafts,
										questionNotice = if (matches) "Question closed by the Host" else current.questionNotice,
									)
								}
							}
							is NativeControlsInvalidate -> refreshControls()
							is NativeTimelineStreamError -> {
								streamError = NativeApiException(event.code, null, "Native event stream failed (${event.code})")
								mutableState.update { it.copy(liveConnected = false, liveError = event.code, pendingApproval = null, pendingQuestion = null, questionDrafts = emptyMap()) }
							}
						}
					}
					throw streamError ?: NativeApiException("stream-ended", null, "Native event stream ended")
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					val apiError = error as? NativeApiException
					val connectionIssue = nativeConnectionIssue(apiError?.code)
					mutableState.update {
						it.copy(
							liveConnected = false,
							liveError = apiError?.code ?: "stream-reconnecting",
							pendingApproval = null,
							pendingQuestion = null,
							questionDrafts = emptyMap(),
							controlsStale = true,
							controlsPanel = null,
							pendingDangerPermission = null,
							dangerConfirmed = false,
							errorCode = if (connectionIssue?.stopsAutomaticReconnect == true) apiError?.code else it.errorCode,
							errorMessage = if (connectionIssue?.stopsAutomaticReconnect == true) apiError?.message else it.errorMessage,
						)
					}
					if (connectionIssue?.stopsAutomaticReconnect == true) return@launch
				}
				failures = (failures + 1).coerceAtMost(5)
				delay((500L * (1L shl failures)).coerceAtMost(10_000L))
			}
		}
	}

	fun refreshControls() {
		val currentGeneration = ++controlsGeneration
		controlsJob?.cancel()
		controlsJob = viewModelScope.launch {
			try {
				val controls = api.loadControls(sessionId)
				if (currentGeneration != controlsGeneration) return@launch
				mutableState.update {
					it.copy(controls = controls, controlsError = null, controlsStale = false)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (currentGeneration != controlsGeneration) return@launch
				val apiError = error as? NativeApiException
				mutableState.update { it.copy(controlsError = apiError?.code ?: "controls-load-failed") }
			}
		}
	}

	fun toggleControlsPanel(panel: String) {
		val current = mutableState.value
		if (current.controls == null || !current.liveConnected) return
		mutableState.update {
			it.copy(
				controlsPanel = if (it.controlsPanel == panel) null else panel,
				pendingDangerPermission = null,
				dangerConfirmed = false,
				controlsNotice = null,
			)
		}
	}

	fun selectModel(selection: NativeModelSelection) {
		val current = mutableState.value
		if (!current.liveConnected || current.isChangingModel || current.capabilities?.modelSelection != true) return
		modelJob = viewModelScope.launch {
			mutableState.update { it.copy(isChangingModel = true, controlsNotice = null) }
			try {
				val receipt = api.selectModel(sessionId, selection)
				mutableState.update {
					it.copy(
						isChangingModel = false,
						controls = it.controls?.copy(pendingModel = receipt.selected),
						controlsPanel = null,
						controlsNotice = "Model selection accepted by the Host",
					)
				}
				refreshControls()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(isChangingModel = false, controlsNotice = apiError?.message ?: "Model selection failed; not retried")
				}
			}
		}
	}

	fun requestPermission(preset: String) {
		if (preset == "danger-full-access") {
			mutableState.update { it.copy(pendingDangerPermission = preset, dangerConfirmed = false, controlsNotice = null) }
			return
		}
		selectPermission(preset, false)
	}

	fun updateDangerConfirmation(confirmed: Boolean) {
		mutableState.update { it.copy(dangerConfirmed = confirmed) }
	}

	fun confirmDangerPermission() {
		val current = mutableState.value
		val preset = current.pendingDangerPermission ?: return
		if (!current.dangerConfirmed) return
		selectPermission(preset, true)
	}

	private fun selectPermission(preset: String, dangerConfirmed: Boolean) {
		val current = mutableState.value
		if (!current.liveConnected || current.isChangingPermission || current.capabilities?.permissionSelection != true) return
		permissionJob = viewModelScope.launch {
			mutableState.update { it.copy(isChangingPermission = true, controlsNotice = null) }
			try {
				val receipt = api.selectPermission(sessionId, preset, dangerConfirmed)
				mutableState.update {
					it.copy(
						isChangingPermission = false,
						controls = it.controls?.copy(currentPermission = receipt.currentValue),
						controlsPanel = null,
						pendingDangerPermission = null,
						dangerConfirmed = false,
						controlsNotice = "Permission selection accepted by the Host",
					)
				}
				refreshControls()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isChangingPermission = false,
						controlsNotice = apiError?.message ?: "Permission selection failed; not retried",
					)
				}
			}
		}
	}

	private fun reconcileVisibleSnapshot(snapshot: NativeTimelineSnapshot) {
		val pending = mutableState.value.pendingPrompt ?: return
		if (pending.state != "unknown") return
		if (snapshot.messages.any { it.requestId == pending.requestId }) {
			completePendingPrompt("Prompt confirmed in Host history; local outbox cleared")
		}
	}

	private fun completePendingPrompt(message: String) {
		val completedAttachments = mutableState.value.attachments
		mutableState.update {
			it.copy(
				draft = "",
				attachments = emptyList(),
				pendingPrompt = null,
				isSending = false,
				isReconciling = false,
				mutationNotice = message,
				errorCode = null,
				errorMessage = null,
			)
		}
		viewModelScope.launch {
			if (saveStateNow()) {
				withContext(Dispatchers.IO) {
					for (attachment in completedAttachments) composerStore.removeAttachmentBytes(sessionId, attachment.id)
				}
			}
		}
	}

	fun reconcilePendingPrompt() {
		val pending = mutableState.value.pendingPrompt ?: return
		if (pending.state != "unknown" || mutableState.value.isReconciling) return
		viewModelScope.launch {
			mutableState.update { it.copy(isReconciling = true, mutationNotice = null, errorCode = null, errorMessage = null) }
			try {
				val latest = api.loadTimeline(sessionId)
				var found = latest.messages.any { it.requestId == pending.requestId }
				var page = latest
				var scannedPages = 0
				while (!found && page.hasMore && scannedPages < MAX_RECONCILE_PAGES) {
					val before = page.messages.minOfOrNull { it.seq } ?: break
					val older = api.loadHistory(sessionId, before, latest.cursor)
					if (older.messages.isEmpty()) break
					found = older.messages.any { it.requestId == pending.requestId }
					val nextBefore = older.messages.minOf { it.seq }
					if (nextBefore >= before) break
					page = older
					scannedPages += 1
				}
				if (found) {
					completePendingPrompt("Prompt confirmed in Host history; local outbox cleared")
				} else {
					mutableState.update {
						it.copy(mutationNotice = "Request ID not found in scanned Host history; outcome remains unknown and was not resent")
					}
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val code = (error as? NativeApiException)?.code ?: "reconcile-failed"
				mutableState.update { it.copy(mutationNotice = "Reconciliation failed ($code); no prompt was resent") }
			} finally {
				mutableState.update { it.copy(isReconciling = false) }
			}
		}
	}

	fun createNewAttempt() {
		val current = mutableState.value
		if (current.pendingPrompt?.state != "unknown" || current.isReconciling) return
		mutableState.update {
			it.copy(
				pendingPrompt = null,
				attachments = it.attachments.map { attachment ->
					attachment.copy(status = "unknown", receiptId = null, attachmentId = null, errorCode = "reupload-required")
				},
				mutationNotice = "New attempt enabled with a future request ID; re-upload attachments before sending",
				errorCode = null,
				errorMessage = null,
			)
		}
		schedulePersist()
	}

	fun toggleWorkspaceFiles() {
		if (mutableState.value.workspaceFilesVisible) closeWorkspaceFiles() else openWorkspaceFiles()
	}

	fun openWorkspaceFiles() {
		if (mutableState.value.capabilities?.workspaceFiles != true) return
		workspaceFilesBackStack.clear()
		mutableState.update {
			it.copy(
				workspaceFilesVisible = true,
				workspaceFilesCanGoUp = false,
				workspaceFilesError = null,
				workspaceFileNotice = null,
			)
		}
		browseWorkspaceFiles(null)
	}

	fun closeWorkspaceFiles() {
		workspaceFilesGeneration += 1
		workspaceFilesJob?.cancel()
		mutableState.update { it.copy(workspaceFilesVisible = false, isLoadingWorkspaceFiles = false) }
	}

	private fun browseWorkspaceFiles(path: String?) {
		if (mutableState.value.capabilities?.workspaceFiles != true) return
		val generation = ++workspaceFilesGeneration
		workspaceFilesRequestPath = path
		workspaceFilesJob?.cancel()
		workspaceFilesJob = viewModelScope.launch {
			mutableState.update {
				it.copy(workspaceFilesVisible = true, workspaceFileListing = null, isLoadingWorkspaceFiles = true, workspaceFilesError = null)
			}
			try {
				val listing = api.listWorkspaceFiles(sessionId, path)
				if (generation != workspaceFilesGeneration) return@launch
				mutableState.update { it.copy(workspaceFileListing = listing, isLoadingWorkspaceFiles = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (generation != workspaceFilesGeneration) return@launch
				val code = (error as? NativeApiException)?.code ?: "workspace-files-load-failed"
				mutableState.update { it.copy(isLoadingWorkspaceFiles = false, workspaceFilesError = code) }
			}
		}
	}

	fun retryWorkspaceFiles() {
		browseWorkspaceFiles(workspaceFilesRequestPath)
	}

	fun openWorkspaceDirectory(entry: NativeWorkspaceFileEntry) {
		if (entry.type != "directory") return
		val currentPath = mutableState.value.workspaceFileListing?.path ?: return
		workspaceFilesBackStack.addLast(currentPath)
		mutableState.update { it.copy(workspaceFilesCanGoUp = true, workspaceFileNotice = null) }
		browseWorkspaceFiles(entry.path)
	}

	fun workspaceFilesUp() {
		val path = workspaceFilesBackStack.removeLastOrNull() ?: return
		mutableState.update { it.copy(workspaceFilesCanGoUp = workspaceFilesBackStack.isNotEmpty(), workspaceFileNotice = null) }
		browseWorkspaceFiles(path)
	}

	fun saveWorkspaceFile(file: NativeWorkspaceFileEntry, output: OutputStream) {
		if (file.type != "file" || mutableState.value.savingWorkspaceFilePath != null) {
			output.close()
			return
		}
		mutableState.update { it.copy(savingWorkspaceFilePath = file.path, workspaceFileNotice = null) }
		workspaceFileSaveJob = viewModelScope.launch {
			try {
				withContext(Dispatchers.IO) {
					output.use { target ->
						writeNativeWorkspaceFile(file, { path, offset, length ->
							api.readWorkspaceFile(sessionId, path, offset, length)
						}, target)
					}
				}
				mutableState.update { it.copy(workspaceFileNotice = "File saved: ${file.name}") }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val code = (error as? NativeApiException)?.code ?: "workspace-file-save-failed"
				mutableState.update { it.copy(workspaceFileNotice = "File save failed ($code); output may be incomplete") }
			} finally {
				mutableState.update { it.copy(savingWorkspaceFilePath = null) }
			}
		}
	}

	suspend fun loadImage(attachment: NativeTimelineAttachment): ByteArray {
		val cached = imageCacheMutex.withLock { imageCache[attachment.attachmentId] }
		if (cached != null) return cached
		val bytes = api.loadImage(sessionId, attachment)
		imageCacheMutex.withLock {
			imageCache.remove(attachment.attachmentId)?.let { imageCacheBytes -= it.size }
			val iterator = imageCache.entries.iterator()
			while (imageCacheBytes + bytes.size > MAX_IMAGE_CACHE_BYTES && iterator.hasNext()) {
				val eldest = iterator.next()
				imageCacheBytes -= eldest.value.size
				iterator.remove()
			}
			if (bytes.size <= MAX_IMAGE_CACHE_BYTES) {
				imageCache[attachment.attachmentId] = bytes
				imageCacheBytes += bytes.size
			}
		}
		return bytes
	}

	fun loadOlderHistory() {
		val current = mutableState.value
		val snapshot = current.snapshot ?: return
		if (current.isLoadingHistory || !snapshot.hasMore || current.capabilities?.sessionHistory != true) return
		val throughSeq = historyThroughSeq ?: snapshot.cursor
		val beforeSeq = snapshot.messages.minOfOrNull { it.seq } ?: throughSeq
		if (beforeSeq < 0L || throughSeq < beforeSeq) return
		val epoch = historyEpoch
		historyJob = viewModelScope.launch {
			mutableState.update { it.copy(isLoadingHistory = true, historyError = null) }
			try {
				val older = api.loadHistory(sessionId, beforeSeq, throughSeq)
				if (epoch != historyEpoch) return@launch
				mutableState.update { state ->
					val latest = state.snapshot ?: return@update state
					state.copy(
						snapshot = mergeNativeHistoryPage(latest, older),
						isLoadingHistory = false,
						historyError = null,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				if (epoch != historyEpoch) return@launch
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(isLoadingHistory = false, historyError = apiError?.code ?: "history-load-failed")
				}
			}
		}
	}

	fun answerApproval(decision: String) {
		val current = mutableState.value
		val approval = current.pendingApproval ?: return
		if (!current.liveConnected || current.isAnsweringApproval || current.capabilities?.approvals != true) return
		approvalJob = viewModelScope.launch {
			mutableState.update { it.copy(isAnsweringApproval = true, approvalNotice = null) }
			try {
				api.answerApproval(approval, decision)
				mutableState.update {
					it.copy(
						isAnsweringApproval = false,
						pendingApproval = null,
						approvalNotice = if (approval.eventId in closedApprovalIds) {
							"Approval closed by the Host"
						} else {
							"Decision accepted; waiting for Host closure"
						},
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isAnsweringApproval = false,
						approvalNotice = apiError?.message ?: "Approval answer failed; not retried",
					)
				}
			}
		}
	}

	fun toggleQuestionOption(questionId: String, label: String) {
		val question = mutableState.value.pendingQuestion?.questions?.firstOrNull { it.id == questionId } ?: return
		mutableState.update { current ->
			val old = current.questionDrafts[questionId] ?: NativeQuestionDraft()
			val selected = if (question.multiSelect) {
				old.selected.toMutableSet().apply { if (!add(label)) remove(label) }
			} else {
				setOf(label)
			}
			current.copy(questionDrafts = current.questionDrafts + (questionId to old.copy(selected = selected)), questionNotice = null)
		}
	}

	fun updateQuestionCustom(questionId: String, value: String) {
		if (value.length > MAX_QUESTION_CUSTOM_LENGTH) return
		mutableState.update { current ->
			val old = current.questionDrafts[questionId] ?: NativeQuestionDraft()
			current.copy(questionDrafts = current.questionDrafts + (questionId to old.copy(custom = value)), questionNotice = null)
		}
	}

	fun answerQuestions() {
		val current = mutableState.value
		val request = current.pendingQuestion ?: return
		if (!current.liveConnected || current.isAnsweringQuestion || current.capabilities?.userQuestions != true) return
		val answers = ArrayList<NativeQuestionAnswer>(request.questions.size)
		for (question in request.questions) {
			val draft = current.questionDrafts[question.id] ?: NativeQuestionDraft()
			val selected = question.options.mapNotNull { option -> option.label.takeIf { it in draft.selected } }
			val custom = draft.custom.takeIf { it.isNotBlank() }
			if (selected.isEmpty() && custom == null) return
			answers += NativeQuestionAnswer(question.id, selected, custom)
		}
		questionJob = viewModelScope.launch {
			mutableState.update { it.copy(isAnsweringQuestion = true, questionNotice = null) }
			try {
				api.answerQuestions(request, answers)
				mutableState.update {
					it.copy(
						isAnsweringQuestion = false,
						pendingQuestion = null,
						questionDrafts = emptyMap(),
						questionNotice = if (request.eventId in closedQuestionIds) {
							"Question closed by the Host"
						} else {
							"Answers accepted; waiting for Host closure"
						},
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isAnsweringQuestion = false,
						questionNotice = apiError?.message ?: "Question answer failed; not retried",
					)
				}
			}
		}
	}

	fun addAttachment(name: String, imageMediaType: String?, input: InputStream) {
		val current = mutableState.value
		if (current.isRestoringComposer || current.pendingPrompt != null || current.isSending ||
			current.capabilities?.attachmentUpload != true ||
			current.attachments.size + activeAttachmentImports >= MAX_COMPOSER_ATTACHMENTS ||
			name.isBlank() || name.length > MAX_ATTACHMENT_NAME_LENGTH) {
			input.close()
			return
		}
		val id = UUID.randomUUID().toString()
		activeAttachmentImports += 1
		mutableState.update { it.copy(isImportingAttachments = true, mutationNotice = null) }
		viewModelScope.launch {
			try {
				val bytes = withContext(Dispatchers.IO) { composerStore.importAttachment(sessionId, id, input) }
				val attachment = NativeDraftAttachment(id = id, name = name, bytes = bytes, imageMediaType = imageMediaType)
				mutableState.update { it.copy(attachments = it.attachments + attachment) }
				uploadDraftAttachment(attachment)
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val code = (error as? NativeApiException)?.code ?: "attachment-import-failed"
				mutableState.update { it.copy(mutationNotice = "Attachment was not added ($code)") }
			} finally {
				activeAttachmentImports = (activeAttachmentImports - 1).coerceAtLeast(0)
				mutableState.update { it.copy(isImportingAttachments = activeAttachmentImports > 0) }
			}
		}
	}

	fun retryAttachment(attachmentId: String) {
		val current = mutableState.value
		if (current.pendingPrompt != null || current.isSending) return
		val attachment = current.attachments.firstOrNull { it.id == attachmentId } ?: return
		if (attachment.status != "unknown" && attachment.status != "error") return
		val retry = attachment.copy(status = "uploading", receiptId = null, attachmentId = null, errorCode = null)
		mutableState.update { state ->
			state.copy(attachments = state.attachments.map { if (it.id == attachmentId) retry else it }, mutationNotice = null)
		}
		viewModelScope.launch { uploadDraftAttachment(retry) }
	}

	fun removeAttachment(attachmentId: String) {
		val current = mutableState.value
		if (current.pendingPrompt != null || current.isSending) return
		val attachment = current.attachments.firstOrNull { it.id == attachmentId } ?: return
		if (attachment.status == "uploading") return
		mutableState.update { state ->
			state.copy(attachments = state.attachments.filterNot { it.id == attachmentId }, mutationNotice = null)
		}
		schedulePersist()
		viewModelScope.launch(Dispatchers.IO) { composerStore.removeAttachmentBytes(sessionId, attachmentId) }
	}

	private suspend fun uploadDraftAttachment(attachment: NativeDraftAttachment) {
		if (!saveStateNow()) {
			mutableState.update { state ->
				state.copy(attachments = state.attachments.map {
					if (it.id == attachment.id) it.copy(status = "error", errorCode = "persistence-error") else it
				})
			}
			return
		}
		val file = composerStore.attachmentFile(sessionId, attachment.id)
		if (!file.isFile) {
			mutableState.update { state ->
				state.copy(attachments = state.attachments.map {
					if (it.id == attachment.id) it.copy(status = "error", errorCode = "local-file-missing") else it
				})
			}
			schedulePersist()
			return
		}
		val receipt = try {
			api.uploadAttachment(sessionId, file, attachment.name, attachment.imageMediaType)
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			val apiError = error as? NativeApiException
			val code = apiError?.code ?: "attachment-upload-failed"
			val status = if (code == "submission-unknown") "unknown" else "error"
			mutableState.update { state ->
				state.copy(
					attachments = state.attachments.map {
						if (it.id == attachment.id) it.copy(status = status, errorCode = code, receiptId = null, attachmentId = null) else it
					},
					mutationNotice = if (status == "unknown") "Attachment upload outcome is unknown; retry only explicitly" else "Attachment upload failed ($code)",
				)
			}
			saveStateNow()
			return
		}
		mutableState.update { state ->
			state.copy(
				attachments = state.attachments.map {
					if (it.id == attachment.id) it.copy(
						status = "ready",
						receiptId = receipt.receiptId,
						attachmentId = receipt.attachmentId,
						errorCode = null,
					) else it
				},
				mutationNotice = "Attachment staged by the Host",
			)
		}
		saveStateNow()
	}

	fun updateDraft(value: String) {
		if (value.length > MAX_DRAFT_LENGTH || mutableState.value.pendingPrompt != null ||
			mutableState.value.isSending || mutableState.value.isRestoringComposer || mutableState.value.persistenceBlocked) return
		mutableState.update { it.copy(draft = value, mutationNotice = null) }
		schedulePersist()
	}

	fun sendPrompt() {
		val current = mutableState.value
		if (current.isRestoringComposer || current.persistenceBlocked || current.pendingPrompt != null || current.isSending ||
			current.isImportingAttachments || activeAttachmentImports > 0 ||
			current.capabilities?.sessionPrompt != true || current.attachments.any { it.status != "ready" } ||
			(current.draft.isBlank() && current.attachments.isEmpty())) return
		val receiptIds = current.attachments.mapNotNull { it.receiptId }
		if (receiptIds.size != current.attachments.size || receiptIds.toSet().size != receiptIds.size) return
		val draft = current.draft
		val submittedAttachments = current.attachments
		val requestId = UUID.randomUUID().toString()
		promptJob = viewModelScope.launch {
			mutableState.update {
				it.copy(
					isSending = true,
					pendingPrompt = NativePendingPrompt(requestId, "sending"),
					mutationNotice = null,
					errorCode = null,
					errorMessage = null,
				)
			}
			if (!saveStateNow()) {
				mutableState.update {
					it.copy(isSending = false, pendingPrompt = null, errorCode = "persistence-error", errorMessage = "Prompt was not sent because its recovery state could not be saved")
				}
				return@launch
			}
			try {
				api.sendPrompt(sessionId, draft, requestId, receiptIds)
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				val unknown = apiError?.code == "submission-unknown"
				mutableState.update {
					it.copy(
						isSending = false,
						pendingPrompt = if (unknown) NativePendingPrompt(requestId, "unknown") else null,
						errorCode = apiError?.code ?: "internal-error",
						errorMessage = if (unknown) "Prompt outcome is UNKNOWN; reconcile by request ID before any new attempt" else apiError?.message ?: "Unable to send prompt; draft retained",
					)
				}
				saveStateNow()
				return@launch
			}
			mutableState.update {
				it.copy(
					isSending = false,
					draft = "",
					attachments = emptyList(),
					pendingPrompt = null,
					mutationNotice = "Prompt accepted by the Host inbox",
				)
			}
			if (saveStateNow()) {
				withContext(Dispatchers.IO) {
					for (attachment in submittedAttachments) composerStore.removeAttachmentBytes(sessionId, attachment.id)
				}
			}
			refresh()
		}
	}

	fun cancelTurn() {
		if (mutableState.value.isCancelling || mutableState.value.capabilities?.sessionCancel != true) return
		cancelJob?.cancel()
		cancelJob = viewModelScope.launch {
			mutableState.update { it.copy(isCancelling = true, mutationNotice = null) }
			try {
				api.cancel(sessionId)
				mutableState.update { it.copy(isCancelling = false, mutationNotice = "Cancellation accepted by the Host") }
				refresh()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isCancelling = false,
						errorCode = apiError?.code ?: "internal-error",
						errorMessage = apiError?.message ?: "Unable to cancel the active turn",
					)
				}
			}
		}
	}

	fun onNotificationForeground() {
		notificationController?.onForeground()
	}

	fun onNotificationBackground() {
		notificationController?.onBackground()
	}

	override fun onCleared() {
		refreshJob?.cancel()
		promptJob?.cancel()
		cancelJob?.cancel()
		eventsJob?.cancel()
		historyJob?.cancel()
		approvalJob?.cancel()
		questionJob?.cancel()
		controlsJob?.cancel()
		modelJob?.cancel()
		permissionJob?.cancel()
		workspaceFilesJob?.cancel()
		workspaceFileSaveJob?.cancel()
		workspaceFilesGeneration += 1
		imageCache.clear()
		imageCacheBytes = 0L
		notificationController?.close()
		api.close()
		super.onCleared()
	}
}

private const val MAX_DRAFT_LENGTH = 65_536
private const val MAX_QUESTION_CUSTOM_LENGTH = 8_192
private const val MAX_COMPOSER_ATTACHMENTS = 16
private const val MAX_ATTACHMENT_NAME_LENGTH = 256
private const val MAX_RECONCILE_PAGES = 50
private const val MAX_IMAGE_CACHE_BYTES = 32L * 1024L * 1024L
