package top.d1studio.dshremote.nativeui

import androidx.compose.runtime.Immutable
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class NativeRightTabKind {
	GUIDE,
	TIMELINE,
	FILES,
	FILE_PREVIEW,
	TERMINAL,
	BROWSER,
}

@Immutable
data class NativeRightSidebarTab(
	val id: String,
	val kind: NativeRightTabKind,
	val title: String,
	val filePath: String? = null,
)

data class NativeOpenFilePreview(
	val path: String,
	val text: NativeWorkspaceFileText? = null,
	val imageBytes: ByteArray? = null,
	val pdfBytes: ByteArray? = null,
	val isMarkdownPreview: Boolean = false,
	val isLoading: Boolean = false,
	val error: String? = null,
)

data class NativeFlattenedFileTreeRow(
	val entry: NativeWorkspaceFileEntry,
	val depth: Int,
	val expanded: Boolean = false,
	val loading: Boolean = false,
	val failed: String? = null,
)

internal const val RIGHT_TAB_ID_TIMELINE = "tab:timeline"
internal const val RIGHT_TAB_ID_FILES = "tab:files"
internal const val RIGHT_TAB_ID_GUIDE = "tab:guide"
internal const val RIGHT_TAB_ID_TERMINAL = "tab:terminal"
internal const val RIGHT_TAB_ID_BROWSER = "tab:browser"

private val zhCollatorThreadLocal: ThreadLocal<java.text.Collator> = object : ThreadLocal<java.text.Collator>() {
	override fun initialValue(): java.text.Collator =
		java.text.Collator.getInstance(java.util.Locale.CHINA).apply {
			strength = java.text.Collator.PRIMARY
		}
}

private fun isHanChar(ch: Char): Boolean =
	ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF' || ch in '\uF900'..'\uFAFF'

private fun fileNameBucket(ch: Char): Int = when {
	ch in '0'..'9' -> 1
	isHanChar(ch) -> 2
	ch.isLetter() -> 3
	else -> 0
}

internal fun compareNaturalFileNames(a: String, b: String): Int {
	val collator = zhCollatorThreadLocal.get()!!
	var ia = 0
	var ib = 0
	var zeroTie = 0
	while (ia < a.length && ib < b.length) {
		val ca = a[ia]
		val cb = b[ib]
		val ba = fileNameBucket(ca)
		val bb = fileNameBucket(cb)
		if (ba != bb) return ba.compareTo(bb)
		when (ba) {
			1 -> {
				var ea = ia
				while (ea < a.length && a[ea] in '0'..'9') ea++
				var eb = ib
				while (eb < b.length && b[eb] in '0'..'9') eb++
				var sa = ia
				while (sa < ea && a[sa] == '0') sa++
				var sb = ib
				while (sb < eb && b[sb] == '0') sb++
				val lenA = ea - sa
				val lenB = eb - sb
				if (lenA != lenB) return lenA.compareTo(lenB)
				for (k in 0 until lenA) {
					val da = a[sa + k]
					val db = b[sb + k]
					if (da != db) return da.compareTo(db)
				}
				if (zeroTie == 0) {
					val zA = sa - ia
					val zB = sb - ib
					if (zA != zB) zeroTie = zA.compareTo(zB)
				}
				ia = ea
				ib = eb
			}
			2 -> {
				var ea = ia
				while (ea < a.length && isHanChar(a[ea])) ea++
				var eb = ib
				while (eb < b.length && isHanChar(b[eb])) eb++
				val cmp = collator.compare(a.substring(ia, ea), b.substring(ib, eb))
				if (cmp != 0) return cmp
				ia = ea
				ib = eb
			}
			3 -> {
				val la = ca.lowercaseChar()
				val lb = cb.lowercaseChar()
				if (la != lb) return la.compareTo(lb)
				ia++
				ib++
			}
			else -> {
				val cmp = collator.compare(ca.toString(), cb.toString())
				if (cmp != 0) return cmp
				val raw = ca.compareTo(cb)
				if (raw != 0) return raw
				ia++
				ib++
			}
		}
	}
	if (ia != a.length || ib != b.length) {
		return (a.length - ia).compareTo(b.length - ib)
	}
	if (zeroTie != 0) return zeroTie
	return a.compareTo(b)
}

internal fun flattenWorkspaceFileTree(
	rootPath: String,
	treeByDir: Map<String, List<NativeWorkspaceFileEntry>>,
	expandedDirs: Set<String>,
	loadingDirs: Set<String>,
	failedDirs: Map<String, String>,
	showHidden: Boolean,
): List<NativeFlattenedFileTreeRow> {
	val out = ArrayList<NativeFlattenedFileTreeRow>(64)
	val visited = HashSet<String>()
	fun walk(dirPath: String, depth: Int) {
		if (!visited.add(dirPath)) return
		val raw = treeByDir[dirPath].orEmpty()
		val visible = raw.filter { showHidden || !it.name.startsWith(".") }
		val sorted = visible.sortedWith { a, b ->
			val aDir = a.type == "directory"
			val bDir = b.type == "directory"
			when {
				aDir != bDir -> if (aDir) -1 else 1
				else -> compareNaturalFileNames(a.name, b.name)
			}
		}
		for (entry in sorted) {
			val isDir = entry.type == "directory"
			val expanded = isDir && entry.path in expandedDirs
			out += NativeFlattenedFileTreeRow(
				entry = entry,
				depth = depth,
				expanded = expanded,
				loading = isDir && entry.path in loadingDirs,
				failed = if (isDir) failedDirs[entry.path] else null,
			)
			if (expanded) walk(entry.path, depth + 1)
		}
	}
	walk(rootPath, 0)
	return out
}

internal fun isPreviewableImagePath(path: String): Boolean {
	val ext = path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
	return ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
}

internal fun isPreviewablePdfPath(path: String): Boolean =
	path.substringAfterLast('.', "").equals("pdf", ignoreCase = true)

internal fun isOfficeDocumentPath(path: String): Boolean {
	val ext = path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
	return ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")
}

@Immutable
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
	val isChangingAgentPreset: Boolean = false,
	val isUpdatingQueue: Boolean = false,
	val queueEdit: NativeQueueEdit? = null,
	val quotaReading: NativeQuotaReading? = null,
	val isRefreshingQuota: Boolean = false,
	val mutationNotice: String? = null,
	val workspaceFilesVisible: Boolean = false,
	val workspaceFileListing: NativeWorkspaceFileListing? = null,
	val workspaceFilesCanGoUp: Boolean = false,
	val isLoadingWorkspaceFiles: Boolean = false,
	val workspaceFilesError: String? = null,
	val workspaceFileNotice: String? = null,
	val savingWorkspaceFilePath: String? = null,
	val workspaceFilePreviewPath: String? = null,
	val workspaceFilePreviewText: NativeWorkspaceFileText? = null,
	val isLoadingFilePreview: Boolean = false,
	val workspaceFilePreviewError: String? = null,
	val workspaceSearchQuery: String = "",
	val workspaceSearchResult: NativeWorkspaceSearchResult? = null,
	val workspaceSearchError: String? = null,
	val isSearchingWorkspaceFiles: Boolean = false,
	val rightSidebarTabs: List<NativeRightSidebarTab> = emptyList(),
	val activeRightTabId: String = "",
	val workspaceRootPath: String? = null,
	val workspaceTreeByDir: Map<String, List<NativeWorkspaceFileEntry>> = emptyMap(),
	val expandedWorkspaceDirs: Set<String> = emptySet(),
	val loadingWorkspaceDirs: Set<String> = emptySet(),
	val failedWorkspaceDirs: Map<String, String> = emptyMap(),
	val showHiddenWorkspaceFiles: Boolean = false,
	val filePreviewsByPath: Map<String, NativeOpenFilePreview> = emptyMap(),
	val stallCaptures: List<NativeStallCaptureSummary> = emptyList(),
	val isLoadingStallCaptures: Boolean = false,
	val stallCaptureError: String? = null,
	val projections: NativeSessionProjections = NativeSessionProjections(),
	val toolMetas: Map<String, NativeToolResultMeta> = emptyMap(),
	val turnMetas: List<NativeTurnEventMeta> = emptyList(),
	val streamingDraft: NativeStreamingDraft? = null,
	val feedbackByMessageId: Map<String, NativeFeedbackItem> = emptyMap(),
	val sessionTitleOverride: String? = null,
	val lastForkedSessionId: String? = null,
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
	initialRunning: Boolean = false,
) : ViewModel() {
	private val mutableState = MutableStateFlow(
		NativeTimelineUiState(
			isLoading = true,
			sessionActivity = if (initialRunning) "running" else null,
		),
	)
	val state: StateFlow<NativeTimelineUiState> = mutableState.asStateFlow()
	private var generation = 0L
	private var refreshJob: Job? = null
	private var promptJob: Job? = null
	private var cancelJob: Job? = null
	private var eventsJob: Job? = null
	private var historyJob: Job? = null
	private var fileSearchJob: Job? = null
	private var approvalJob: Job? = null
	private var questionJob: Job? = null
	private var controlsJob: Job? = null
	private var modelJob: Job? = null
	private var permissionJob: Job? = null
	private var controlsNoticeJob: Job? = null
	private var quotaJob: Job? = null
	private var quotaPollJob: Job? = null
	private var quotaUnsupportedOnHost = false
	private var lastQuotaModelKey: String? = null
	private var consecutiveQuotaErrors = 0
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
	private val replaceCoalescer = NativeReplaceCoalescer(windowMs = STREAM_REPLACE_COALESCE_WINDOW_MS)
	private var replaceFlushJob: Job? = null

	init {
		viewModelScope.launch {
			state.collect { current ->
				if (current.queueEdit == null) return@collect
				val recovered = current.recoverDepartedQueueEdit()
				if (recovered !== current && mutableState.compareAndSet(current, recovered) && recovered.draft != current.draft) {
					schedulePersist()
				}
			}
		}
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

	private fun applyTimelineEntryImmediate(event: NativeTimelineEntryEvent, saveCache: Boolean) {
		mutableState.update { current ->
			val snapshot = current.snapshot ?: return@update current
			current.copy(snapshot = applyNativeTimelineEntry(snapshot, event), liveConnected = true)
		}
		mutableState.value.snapshot?.let { snapshot ->
			reconcileVisibleSnapshot(snapshot)
			if (saveCache) scheduleTimelineCache(snapshot)
		}
	}

	private fun flushPendingReplace(saveCache: Boolean) {
		replaceFlushJob?.cancel()
		replaceFlushJob = null
		val pending = replaceCoalescer.flushDue(System.currentTimeMillis()) ?: return
		applyTimelineEntryImmediate(pending, saveCache)
	}

	private fun handleIncomingTimelineEntry(event: NativeTimelineEntryEvent) {
		val decision = replaceCoalescer.onEntry(event, System.currentTimeMillis())
		decision.toFlushNow?.let { applyTimelineEntryImmediate(it, saveCache = false) }
		decision.toApplyNow?.let { applyTimelineEntryImmediate(it, saveCache = event.operation != "replace") }
		val delayMs = decision.scheduleDelayMs
		if (delayMs != null && replaceFlushJob?.isActive != true) {
			replaceFlushJob = viewModelScope.launch {
				delay(delayMs)
				replaceFlushJob = null
				val flushed = replaceCoalescer.flushDue(System.currentTimeMillis()) ?: return@launch
				applyTimelineEntryImmediate(flushed, saveCache = true)
			}
		}
	}

	private fun clearPendingReplace() {
		replaceFlushJob?.cancel()
		replaceFlushJob = null
		replaceCoalescer.clear()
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
				if (generation != currentGeneration) return@launch
				mutableState.update { it.copy(capabilities = capabilities) }
				if (capabilities.sessionEvents) {
					// Single-WS opening bootstrap delivers snapshot + projections + toolMetas + turn states.
					if (eventsJob?.isActive == true) {
						val snapshot = api.loadTimeline(sessionId)
						if (generation != currentGeneration) return@launch
						applyAuthoritativeSnapshot(snapshot)
					} else {
						startEventStream()
					}
				} else {
					val snapshot = api.loadTimeline(sessionId)
					if (generation != currentGeneration) return@launch
					eventsJob?.cancel()
					mutableState.update { it.copy(liveConnected = false) }
					applyAuthoritativeSnapshot(snapshot)
				}
				if (capabilities.sessionControls) refreshControls()
				loadFeedback()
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
						errorMessage = apiError?.message ?: "无法加载会话内容",
					)
				}
			}
		}
	}

	private fun applyAuthoritativeSnapshot(snapshot: NativeTimelineSnapshot) {
		historyEpoch += 1
		historyThroughSeq = snapshot.cursor
		historyJob?.cancel()
		clearPendingReplace()
		scheduleTimelineCache(snapshot)
		mutableState.update { current ->
			val refreshed = snapshot.withLoadedPrefix(current.snapshot)
			current.copy(
				isLoading = false,
				isRefreshing = false,
				snapshot = refreshed,
				turnMetas = if (refreshed.historyExpanded) mergeHistoryTurns(snapshot.pageTurns, current.turnMetas)
					else snapshot.pageTurns.ifEmpty { current.turnMetas },
				showingCachedReadModel = false,
				readModelCachedAt = null,
				isLoadingHistory = false,
				historyError = null,
			)
		}
		reconcileVisibleSnapshot(snapshot)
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
							is NativeTimelineBootstrapEvent -> {
								failures = 0
								historyEpoch += 1
								historyThroughSeq = event.snapshot.cursor
								historyJob?.cancel()
								clearPendingReplace()
								scheduleTimelineCache(event.snapshot)
								val resolvedActivity = when {
									event.initialRunning -> "running"
									event.turns.lastOrNull()?.status == "error" -> "error"
									else -> "idle"
								}
								mutableState.update { current ->
									val refreshed = event.snapshot.withLoadedPrefix(current.snapshot)
									current.copy(
										snapshot = refreshed,
										projections = event.projections?.let { mergeProjections(current.projections, it) } ?: current.projections,
										toolMetas = if (event.toolMetas.isNotEmpty()) current.toolMetas + event.toolMetas else current.toolMetas,
										turnMetas = if (refreshed.historyExpanded) mergeHistoryTurns(event.turns, current.turnMetas)
											else event.turns.ifEmpty { current.turnMetas },
										streamingDraft = event.streamingDraft,
										sessionTitleOverride = event.projections?.title ?: current.sessionTitleOverride,
										sessionActivity = resolvedActivity,
										isLoading = false,
										isRefreshing = false,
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
							is NativeTimelineSnapshotEvent -> {
								failures = 0
								historyEpoch += 1
								historyThroughSeq = event.snapshot.cursor
								historyJob?.cancel()
								clearPendingReplace()
								scheduleTimelineCache(event.snapshot)
								mutableState.update {
									it.copy(
										snapshot = event.snapshot.withLoadedPrefix(it.snapshot),
										isLoading = false,
										isRefreshing = false,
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
								if (event.entry.role == "assistant") {
									mutableState.update { it.copy(streamingDraft = null) }
								}
								val hadPendingQueues = mutableState.value.projections.inboxItems.isNotEmpty() ||
									mutableState.value.projections.admittingMessages.isNotEmpty()
								handleIncomingTimelineEntry(event)
								if (event.entry.role == "user" && hadPendingQueues) {
									refreshProjections()
								}
							}
							is NativeTimelineAssistantStreamEvent -> {
								handleAssistantStreamEvent(event)
							}
							is NativeTimelineToolMetaEvent -> {
								mutableState.update { it.copy(toolMetas = it.toolMetas + (event.callId to event.meta)) }
							}
							is NativeTimelineProjectionsEvent -> {
								mutableState.update {
									it.copy(
										projections = mergeProjections(it.projections, event.projections),
										sessionTitleOverride = event.projections.title ?: it.sessionTitleOverride,
									)
								}
							}
							is NativeTimelineTitleEvent -> {
								mutableState.update { it.copy(sessionTitleOverride = event.title) }
							}
							is NativeTimelineTurnEvent -> {
								mutableState.update { current ->
									if (event.phase == "delivery") {
										val prev = current.turnMetas.firstOrNull { it.turn == event.meta.turn }
										val merged = prev?.copy(deliveries = prev.deliveries.mergeDeliveries(event.meta.deliveries)) ?: event.meta
										return@update current.copy(turnMetas = (current.turnMetas.filterNot { it.turn == merged.turn } + merged).sortedBy { it.turn })
									}
									val updatedTurns = if (event.phase == "start") {
										current.turnMetas.filterNot { it.turn == event.meta.turn } + event.meta
									} else {
										val existing = current.turnMetas.firstOrNull { it.turn == event.meta.turn }
										val merged = if (existing != null) {
											existing.copy(
												endedAt = event.meta.endedAt,
												status = event.meta.status,
												errorCode = event.meta.errorCode,
												errorMessage = event.meta.errorMessage,
												retryable = event.meta.retryable,
											)
										} else {
											event.meta
										}
										current.turnMetas.filterNot { it.turn == event.meta.turn } + merged
									}
									current.copy(
										turnMetas = updatedTurns.sortedBy { it.turn },
										sessionActivity = if (event.phase == "start") "running" else event.meta.status,
										streamingDraft = if (event.phase == "start") current.streamingDraft else null,
									)
								}
								if (mutableState.value.projections.inboxItems.isNotEmpty() ||
									mutableState.value.projections.admittingMessages.isNotEmpty()
								) {
									refreshProjections()
								}
							}
							is NativeTimelineActivityEvent -> {
								flushPendingReplace(saveCache = true)
								mutableState.update {
									it.copy(
										sessionActivity = event.state,
										liveConnected = true,
										pendingApproval = if (event.state == "running") it.pendingApproval else null,
										pendingQuestion = if (event.state == "running") it.pendingQuestion else null,
									)
								}
								if (event.state != "running") refreshControls()
							}
							is NativeApprovalRequest -> {
								flushPendingReplace(saveCache = true)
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
										approvalNotice = if (current.pendingApproval?.eventId == event.eventId) "审批已由主机关闭" else current.approvalNotice,
									)
								}
							}
							is NativeQuestionRequest -> {
								flushPendingReplace(saveCache = true)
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
										questionNotice = if (matches) "提问已由主机关闭" else current.questionNotice,
									)
								}
							}
							is NativeControlsInvalidate -> refreshControls()
							is NativeTimelineStreamError -> {
								flushPendingReplace(saveCache = true)
								streamError = NativeApiException(event.code, null, "实时连接中断 (${event.code})")
								mutableState.update { it.copy(liveConnected = false, liveError = event.code, pendingApproval = null, pendingQuestion = null, questionDrafts = emptyMap()) }
							}
						}
					}
					throw streamError ?: NativeApiException("stream-ended", null, "实时连接已断开")
				} catch (error: CancellationException) {
					clearPendingReplace()
					throw error
				} catch (error: Exception) {
					flushPendingReplace(saveCache = true)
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

	private fun handleAssistantStreamEvent(event: NativeTimelineAssistantStreamEvent) {
		mutableState.update { current ->
			when (event.kind) {
				"start" -> current.copy(
					streamingDraft = NativeStreamingDraft(
						attemptId = event.attemptId,
						startedAfterSeq = event.startedAfterSeq,
						turn = event.turn,
						step = event.step,
						active = true,
					),
					sessionActivity = "running",
					liveConnected = true,
				)
				"chunk" -> {
					val draft = current.streamingDraft ?: return@update current
					if (draft.attemptId != event.attemptId) return@update current
					val nextText = if (event.textDelta != null) (draft.text + event.textDelta).take(MAX_DRAFT_LENGTH) else draft.text
					val nextReasoning = if (event.reasoningDelta != null) (draft.reasoning + event.reasoningDelta).take(MAX_DRAFT_LENGTH) else draft.reasoning
					val nextTools = if (event.toolCallName != null && event.toolCallName !in draft.toolCallNames) {
						draft.toolCallNames + event.toolCallName
					} else {
						draft.toolCallNames
					}
					current.copy(
						streamingDraft = draft.copy(text = nextText, reasoning = nextReasoning, toolCallNames = nextTools),
						liveConnected = true,
					)
				}
				"end" -> {
					val draft = current.streamingDraft
					if (draft != null && draft.attemptId == event.attemptId) current.copy(streamingDraft = null) else current
				}
				else -> current
			}
		}
	}

	private fun mergeProjections(base: NativeSessionProjections, delta: NativeSessionProjections): NativeSessionProjections =
		NativeSessionProjections(
			title = delta.title ?: base.title,
			agentPreset = delta.agentPreset ?: base.agentPreset,
			agentPresetSelectable = delta.agentPresetSelectable ?: base.agentPresetSelectable,
			workingDirectory = delta.workingDirectory ?: base.workingDirectory,
			workingDirectoryHost = delta.workingDirectoryHost ?: base.workingDirectoryHost,
			tokenUsage = delta.tokenUsage ?: base.tokenUsage,
			sessionStats = delta.sessionStats ?: base.sessionStats,
			contextPressure = delta.contextPressure ?: base.contextPressure,
			contextBreakdown = if (delta.contextBreakdown.isNotEmpty()) delta.contextBreakdown else base.contextBreakdown,
			turnOutline = if (delta.turnOutline.isNotEmpty()) delta.turnOutline else base.turnOutline,
			todos = if (delta.todos.isNotEmpty()) delta.todos else base.todos,
			plan = delta.plan ?: base.plan,
			subagents = if (delta.subagents.isNotEmpty()) delta.subagents else base.subagents,
			timeline = delta.timeline ?: base.timeline,
			autoReviewByCallId = if (delta.hasAutoReviewProjection) delta.autoReviewByCallId else base.autoReviewByCallId,
			hasAutoReviewProjection = base.hasAutoReviewProjection || delta.hasAutoReviewProjection,
			inboxItems = if (delta.hasInboxProjection) delta.inboxItems else base.inboxItems,
			hasInboxProjection = base.hasInboxProjection || delta.hasInboxProjection,
			admittingMessages = if (delta.hasAdmittingProjection) delta.admittingMessages else base.admittingMessages,
			hasAdmittingProjection = base.hasAdmittingProjection || delta.hasAdmittingProjection,
		)

	fun refreshProjections() {
		viewModelScope.launch {
			val proj = api.loadSessionProjections(sessionId) ?: return@launch
			mutableState.update { cur ->
				cur.copy(
					projections = mergeProjections(cur.projections, proj),
					sessionTitleOverride = proj.title ?: cur.sessionTitleOverride,
				)
			}
		}
	}

	fun selectAgentPreset(presetId: String) {
		val current = mutableState.value
		if (!current.liveConnected || current.isChangingAgentPreset || presetId.isBlank()) return
		viewModelScope.launch {
			mutableState.update { it.copy(isChangingAgentPreset = true, controlsNotice = null) }
			try {
				val committed = api.selectAgentPreset(sessionId, presetId)
				if (committed != null) {
					mutableState.update { cur ->
						cur.copy(
							isChangingAgentPreset = false,
							projections = cur.projections.copy(agentPreset = committed),
						)
					}
					refreshControls()
					refreshProjections()
				} else {
					mutableState.update { it.copy(isChangingAgentPreset = false) }
					showTransientControlsNotice("当前主机不支持切换会话模式")
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				val msg = if (apiError?.code == "agent-preset/locked") {
					"会话已开始，无法再切换模式"
				} else {
					localizeControlsError(apiError)
				}
				mutableState.update { it.copy(isChangingAgentPreset = false) }
				showTransientControlsNotice(msg)
			}
		}
	}

	fun editQueuedMessage(edit: NativeQueueEdit?) {
		val current = mutableState.value
		if (current.isUpdatingQueue) return
		if (edit == null || !edit.saving) {
			if (edit != null && current.queueEdit?.id != null && current.queueEdit.id != edit.id) return
			mutableState.update { it.copy(queueEdit = edit) }
			return
		}
		if (edit.text.isBlank() || current.queueEdit != edit.copy(saving = false) ||
			current.projections.inboxItems.none { it.id == edit.id }) return
		mutableState.update { it.copy(isUpdatingQueue = true, queueEdit = edit) }
		viewModelScope.launch {
			val ok = try {
				api.updateQueueItem(sessionId, edit.id, "edit", edit.text)
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (_: Exception) {
				false
			}
			mutableState.update { it.finishQueueEdit(ok) }
			if (!ok) showTransientControlsNotice("编辑排队消息失败，可能已开始发送")
			refreshProjections()
		}
	}

	fun removeQueuedMessage(itemId: String) {
		if (mutableState.value.isUpdatingQueue) return
		viewModelScope.launch {
			mutableState.update { it.copy(isUpdatingQueue = true) }
			val ok = api.updateQueueItem(sessionId, itemId, "remove", null)
			mutableState.update { it.copy(isUpdatingQueue = false) }
			if (!ok) showTransientControlsNotice("移除排队消息失败，可能已开始发送")
			refreshProjections()
		}
	}

	fun steerQueuedMessage(itemId: String) {
		if (mutableState.value.isUpdatingQueue) return
		viewModelScope.launch {
			mutableState.update { it.copy(isUpdatingQueue = true) }
			val ok = api.updateQueueItem(sessionId, itemId, "steer", null)
			mutableState.update { it.copy(isUpdatingQueue = false) }
			if (!ok) showTransientControlsNotice("插话失败，请稍后重试")
			refreshProjections()
		}
	}

	fun resumeMessageQueue() {
		if (mutableState.value.isUpdatingQueue) return
		viewModelScope.launch {
			mutableState.update { it.copy(isUpdatingQueue = true) }
			val ok = api.resumeQueue(sessionId)
			mutableState.update { it.copy(isUpdatingQueue = false) }
			if (!ok) showTransientControlsNotice("恢复排队发送失败，请稍后重试")
			refreshProjections()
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
				val nextKey = "${controls.effectiveModel.provider}/${controls.effectiveModel.model}"
				if (!quotaUnsupportedOnHost && (nextKey != lastQuotaModelKey || mutableState.value.quotaReading == null)) {
					refreshQuotaMeter(force = false)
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

	fun refreshQuotaMeter(force: Boolean = false) {
		val eff = mutableState.value.controls?.effectiveModel ?: return
		if (quotaUnsupportedOnHost && !force) return
		val modelKey = "${eff.provider}/${eff.model}"
		quotaJob?.cancel()
		quotaJob = viewModelScope.launch {
			mutableState.update { it.copy(isRefreshingQuota = true) }
			try {
				val reading = api.loadQuotaMeterReading(eff.provider, eff.model)
				if (reading == null) {
					quotaUnsupportedOnHost = true
					quotaPollJob?.cancel()
					quotaPollJob = null
					consecutiveQuotaErrors = 0
					mutableState.update { it.copy(quotaReading = null, isRefreshingQuota = false) }
				} else {
					quotaUnsupportedOnHost = false
					val modelChanged = modelKey != lastQuotaModelKey
					if (modelChanged) consecutiveQuotaErrors = 0
					lastQuotaModelKey = modelKey
					val prev = mutableState.value.quotaReading
					val keepPreviousOk = !force &&
						!modelChanged &&
						prev?.status == "ok" &&
						reading.status == "error" &&
						consecutiveQuotaErrors < 1
					if (reading.status == "error") {
						consecutiveQuotaErrors += 1
					} else {
						consecutiveQuotaErrors = 0
					}
					mutableState.update {
						it.copy(
							quotaReading = if (keepPreviousOk) prev else reading,
							isRefreshingQuota = false,
						)
					}
					if (quotaPollJob?.isActive != true) {
						quotaPollJob = viewModelScope.launch {
							while (true) {
								delay(QUOTA_REFRESH_INTERVAL_MS)
								refreshQuotaMeter(force = false)
							}
						}
					}
				}
			} catch (error: CancellationException) {
				throw error
			} catch (_: Exception) {
				mutableState.update { it.copy(isRefreshingQuota = false) }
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

	private fun showTransientControlsNotice(message: String) {
		controlsNoticeJob?.cancel()
		mutableState.update { it.copy(controlsNotice = message) }
		controlsNoticeJob = viewModelScope.launch {
			delay(3_500L)
			mutableState.update { if (it.controlsNotice == message) it.copy(controlsNotice = null) else it }
		}
	}

	private fun localizeControlsError(error: NativeApiException?): String = when (error?.code) {
		"session/model-unavailable" -> "所选模型或推理档位当前不可用"
		"session/writer-held" -> "当前会话正在写入，请稍后切换"
		"unauthenticated", "upstream-unauthorized" -> "登录状态已失效，请重新连接"
		"forbidden" -> "当前主机拒绝切换此选项"
		else -> "切换失败：${error?.message?.takeIf { it.isNotBlank() } ?: "请稍后重试"}"
	}

	fun selectModel(selection: NativeModelSelection) {
		val current = mutableState.value
		if (!current.liveConnected || current.isChangingModel || current.capabilities?.modelSelection != true) return
		modelJob = viewModelScope.launch {
			controlsNoticeJob?.cancel()
			mutableState.update { it.copy(isChangingModel = true, controlsNotice = null) }
			try {
				val receipt = api.selectModel(sessionId, selection)
				mutableState.update {
					it.copy(
						isChangingModel = false,
						controls = it.controls?.copy(pendingModel = receipt.selected),
						controlsPanel = null,
						controlsNotice = null,
					)
				}
				refreshQuotaMeter(force = true)
				refreshControls()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update { it.copy(isChangingModel = false) }
				showTransientControlsNotice(localizeControlsError(apiError))
			}
		}
	}

	fun requestPermission(preset: String) {
		val needsConfirm = preset == "danger-full-access" ||
			preset == "auto" ||
			mutableState.value.controls?.permissionOptions?.firstOrNull { it.value == preset }?.requiresConfirmation == true
		if (needsConfirm) {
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
			controlsNoticeJob?.cancel()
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
						controlsNotice = null,
					)
				}
				refreshControls()
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update { it.copy(isChangingPermission = false) }
				showTransientControlsNotice(localizeControlsError(apiError))
			}
		}
	}

	suspend fun listTerminals(): List<NativeTerminalInfo> = api.listTerminals(sessionId)
	suspend fun listTerminalShells(): List<NativeTerminalShell> = api.listTerminalShells(sessionId)
	suspend fun createTerminal(id: String, cols: Int = 80, rows: Int = 24, shellPath: String? = null): NativeTerminalInfo =
		api.createTerminal(sessionId, id, cols, rows, shellPath)
	suspend fun closeTerminal(id: String): Boolean = api.closeTerminal(sessionId, id)
	fun attachTerminal(terminalId: String): NativeTerminalConnection? = api.attachTerminal(sessionId, terminalId)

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

	private fun defaultRightTabs(): List<NativeRightSidebarTab> = listOf(
		NativeRightSidebarTab(id = RIGHT_TAB_ID_TIMELINE, kind = NativeRightTabKind.TIMELINE, title = "时间线"),
		NativeRightSidebarTab(id = RIGHT_TAB_ID_FILES, kind = NativeRightTabKind.FILES, title = "文件"),
	)

	fun toggleWorkspaceFiles() {
		if (mutableState.value.workspaceFilesVisible) closeWorkspaceFiles() else openWorkspaceFiles()
	}

	fun openWorkspaceFiles() {
		if (mutableState.value.capabilities?.workspaceFiles != true) return
		workspaceFilesBackStack.clear()
		mutableState.update { cur ->
			val seeded = if (cur.rightSidebarTabs.isEmpty()) defaultRightTabs() else {
				if (cur.rightSidebarTabs.any { it.id == RIGHT_TAB_ID_FILES }) cur.rightSidebarTabs
				else cur.rightSidebarTabs + NativeRightSidebarTab(RIGHT_TAB_ID_FILES, NativeRightTabKind.FILES, "文件")
			}
			val nextActive = if (cur.activeRightTabId.isBlank() || seeded.none { it.id == cur.activeRightTabId }) {
				RIGHT_TAB_ID_FILES
			} else {
				cur.activeRightTabId
			}
			cur.copy(
				workspaceFilesVisible = true,
				workspaceFilesCanGoUp = false,
				workspaceFilesError = null,
				workspaceFileNotice = null,
				rightSidebarTabs = seeded,
				activeRightTabId = nextActive,
			)
		}
		if (mutableState.value.workspaceRootPath == null || mutableState.value.workspaceFileListing == null) {
			browseWorkspaceFiles(null)
		}
	}

	fun closeWorkspaceFiles() {
		workspaceFilesGeneration += 1
		workspaceFilesJob?.cancel()
		mutableState.update { it.copy(workspaceFilesVisible = false, isLoadingWorkspaceFiles = false) }
	}

	fun focusRightSidebarTab(tabId: String) {
		val tab = mutableState.value.rightSidebarTabs.firstOrNull { it.id == tabId } ?: return
		mutableState.update { cur ->
			val preview = tab.filePath?.let { cur.filePreviewsByPath[it] }
			cur.copy(
				activeRightTabId = tabId,
				workspaceFilePreviewPath = tab.filePath,
				workspaceFilePreviewText = preview?.text,
				isLoadingFilePreview = preview?.isLoading == true,
				workspaceFilePreviewError = preview?.error,
			)
		}
		if (tab.kind == NativeRightTabKind.FILES && mutableState.value.workspaceRootPath == null) {
			browseWorkspaceFiles(null)
		}
	}

	fun addRightSidebarGuideTab() {
		mutableState.update { cur ->
			val existing = cur.rightSidebarTabs.firstOrNull { it.kind == NativeRightTabKind.GUIDE }
			if (existing != null) {
				cur.copy(workspaceFilesVisible = true, activeRightTabId = existing.id)
			} else {
				val guide = NativeRightSidebarTab(RIGHT_TAB_ID_GUIDE, NativeRightTabKind.GUIDE, "开始")
				cur.copy(workspaceFilesVisible = true, rightSidebarTabs = cur.rightSidebarTabs + guide, activeRightTabId = guide.id)
			}
		}
	}

	fun openRightSidebarKind(kind: NativeRightTabKind, replaceTabId: String? = null) {
		val (id, title) = when (kind) {
			NativeRightTabKind.GUIDE -> RIGHT_TAB_ID_GUIDE to "开始"
			NativeRightTabKind.TIMELINE -> RIGHT_TAB_ID_TIMELINE to "时间线"
			NativeRightTabKind.FILES -> RIGHT_TAB_ID_FILES to "文件"
			NativeRightTabKind.TERMINAL -> RIGHT_TAB_ID_TERMINAL to "终端"
			NativeRightTabKind.BROWSER -> RIGHT_TAB_ID_BROWSER to "浏览器"
			NativeRightTabKind.FILE_PREVIEW -> return
		}
		mutableState.update { cur ->
			val baseTabs = if (replaceTabId != null) cur.rightSidebarTabs.filterNot { it.id == replaceTabId && it.id != id } else cur.rightSidebarTabs
			val tabs = if (baseTabs.any { it.id == id }) baseTabs else baseTabs + NativeRightSidebarTab(id, kind, title)
			cur.copy(workspaceFilesVisible = true, rightSidebarTabs = tabs, activeRightTabId = id)
		}
		if (kind == NativeRightTabKind.FILES && mutableState.value.workspaceRootPath == null) {
			browseWorkspaceFiles(null)
		}
	}

	fun toggleTimelineDock() {
		val cur = mutableState.value
		val timelineOpen = cur.workspaceFilesVisible && cur.activeRightTabId == RIGHT_TAB_ID_TIMELINE
		if (timelineOpen) {
			closeWorkspaceFiles()
		} else {
			openRightSidebarKind(NativeRightTabKind.TIMELINE, null)
		}
	}

	fun updateBrowserTabTitle(title: String) {
		val clean = title.trim().take(48)
		if (clean.isEmpty()) return
		mutableState.update { cur ->
			cur.copy(
				rightSidebarTabs = cur.rightSidebarTabs.map { tab ->
					if (tab.id == RIGHT_TAB_ID_BROWSER) tab.copy(title = clean) else tab
				},
			)
		}
	}

	fun refreshStallCaptures() {
		if (mutableState.value.isLoadingStallCaptures) return
		mutableState.update { it.copy(isLoadingStallCaptures = true, stallCaptureError = null) }
		viewModelScope.launch {
			try {
				val captures = api.loadStallCaptures()
				mutableState.update { it.copy(stallCaptures = captures, isLoadingStallCaptures = false) }
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val message = readFailureMessage(error, "卡顿采样")
				mutableState.update { it.copy(isLoadingStallCaptures = false, stallCaptureError = message) }
			}
		}
	}

	fun reloadWorkspaceFilePreview(path: String) {
		mutableState.update { cur ->
			cur.copy(
				filePreviewsByPath = cur.filePreviewsByPath - path,
				workspaceFilePreviewText = if (cur.workspaceFilePreviewPath == path) null else cur.workspaceFilePreviewText,
				workspaceFilePreviewError = if (cur.workspaceFilePreviewPath == path) null else cur.workspaceFilePreviewError,
			)
		}
		openWorkspaceFilePreview(path)
	}

	fun closeOtherRightTabs(tabId: String) {
		mutableState.update { cur ->
			val keep = cur.rightSidebarTabs.firstOrNull { it.id == tabId } ?: return@update cur
			val preview = keep.filePath?.let { cur.filePreviewsByPath[it] }
			cur.copy(
				rightSidebarTabs = listOf(keep),
				activeRightTabId = keep.id,
				filePreviewsByPath = if (keep.filePath != null && preview != null) mapOf(keep.filePath to preview) else emptyMap(),
				workspaceFilePreviewPath = keep.filePath,
				workspaceFilePreviewText = preview?.text,
				isLoadingFilePreview = preview?.isLoading == true,
				workspaceFilePreviewError = preview?.error,
			)
		}
	}

	fun closeRightTabsToEnd(tabId: String) {
		mutableState.update { cur ->
			val idx = cur.rightSidebarTabs.indexOfFirst { it.id == tabId }
			if (idx < 0) return@update cur
			val nextTabs = cur.rightSidebarTabs.take(idx + 1)
			val nextActive = if (nextTabs.any { it.id == cur.activeRightTabId }) cur.activeRightTabId else nextTabs.last().id
			val activeTab = nextTabs.firstOrNull { it.id == nextActive }
			val preview = activeTab?.filePath?.let { cur.filePreviewsByPath[it] }
			cur.copy(
				rightSidebarTabs = nextTabs,
				activeRightTabId = nextActive,
				workspaceFilePreviewPath = activeTab?.filePath,
				workspaceFilePreviewText = preview?.text,
				isLoadingFilePreview = preview?.isLoading == true,
				workspaceFilePreviewError = preview?.error,
			)
		}
	}

	fun closeRightSidebarTab(tabId: String) {
		mutableState.update { cur ->
			val idx = cur.rightSidebarTabs.indexOfFirst { it.id == tabId }
			if (idx < 0) return@update cur
			val closed = cur.rightSidebarTabs[idx]
			val remaining = cur.rightSidebarTabs.filterNot { it.id == tabId }
			val collapseSidebar = remaining.isEmpty() || (closed.kind != NativeRightTabKind.GUIDE && remaining.all { it.kind == NativeRightTabKind.GUIDE })
			val nextTabs = remaining.ifEmpty { listOf(NativeRightSidebarTab(RIGHT_TAB_ID_GUIDE, NativeRightTabKind.GUIDE, "开始")) }
			val nextActive = if (cur.activeRightTabId == tabId) {
				nextTabs.getOrNull((idx - 1).coerceAtLeast(0))?.id ?: nextTabs.first().id
			} else {
				cur.activeRightTabId
			}
			val nextActiveTab = nextTabs.firstOrNull { it.id == nextActive }
			val nextPreviews = if (closed.filePath != null) cur.filePreviewsByPath - closed.filePath else cur.filePreviewsByPath
			val preview = nextActiveTab?.filePath?.let { nextPreviews[it] }
			cur.copy(
				workspaceFilesVisible = if (collapseSidebar) false else cur.workspaceFilesVisible,
				rightSidebarTabs = nextTabs,
				activeRightTabId = nextActive,
				filePreviewsByPath = nextPreviews,
				workspaceFilePreviewPath = nextActiveTab?.filePath,
				workspaceFilePreviewText = preview?.text,
				isLoadingFilePreview = preview?.isLoading == true,
				workspaceFilePreviewError = preview?.error,
			)
		}
	}

	fun toggleShowHiddenWorkspaceFiles() {
		mutableState.update { it.copy(showHiddenWorkspaceFiles = !it.showHiddenWorkspaceFiles) }
		mutableState.value.workspaceSearchQuery.takeIf { it.isNotBlank() }?.let(::searchWorkspaceFiles)
	}

	fun toggleWorkspaceTreeDirectory(entry: NativeWorkspaceFileEntry) {
		if (entry.type != "directory") return
		val path = entry.path
		val alreadyExpanded = path in mutableState.value.expandedWorkspaceDirs
		if (alreadyExpanded) {
			mutableState.update { it.copy(expandedWorkspaceDirs = it.expandedWorkspaceDirs - path) }
			return
		}
		mutableState.update {
			it.copy(
				expandedWorkspaceDirs = it.expandedWorkspaceDirs + path,
				failedWorkspaceDirs = it.failedWorkspaceDirs - path,
			)
		}
		if (path !in mutableState.value.workspaceTreeByDir) {
			loadWorkspaceTreeDirectory(path)
		}
	}

	private fun loadWorkspaceTreeDirectory(path: String) {
		if (mutableState.value.capabilities?.workspaceFiles != true) return
		mutableState.update {
			it.copy(
				loadingWorkspaceDirs = it.loadingWorkspaceDirs + path,
				failedWorkspaceDirs = it.failedWorkspaceDirs - path,
			)
		}
		viewModelScope.launch {
			try {
				val listing = api.listWorkspaceFiles(sessionId, path)
				mutableState.update { cur ->
					cur.copy(
						workspaceTreeByDir = cur.workspaceTreeByDir + (path to listing.entries),
						loadingWorkspaceDirs = cur.loadingWorkspaceDirs - path,
						failedWorkspaceDirs = cur.failedWorkspaceDirs - path,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val code = (error as? NativeApiException)?.code ?: "workspace-files-load-failed"
				mutableState.update { cur ->
					cur.copy(
						loadingWorkspaceDirs = cur.loadingWorkspaceDirs - path,
						failedWorkspaceDirs = cur.failedWorkspaceDirs + (path to code),
					)
				}
			}
		}
	}

	fun prefetchWorkspaceFilesIfNeeded() {
		val cur = mutableState.value
		if (cur.capabilities?.workspaceFiles != true) return
		if (cur.workspaceRootPath != null || cur.workspaceFileListing != null || cur.isLoadingWorkspaceFiles) return
		browseWorkspaceFiles(null, makeVisible = false)
	}

	private fun browseWorkspaceFiles(path: String?, makeVisible: Boolean = true) {
		if (mutableState.value.capabilities?.workspaceFiles != true) return
		val generation = ++workspaceFilesGeneration
		workspaceFilesRequestPath = path
		workspaceFilesJob?.cancel()
		workspaceFilesJob = viewModelScope.launch {
			mutableState.update {
				it.copy(
					workspaceFilesVisible = if (makeVisible) true else it.workspaceFilesVisible,
					isLoadingWorkspaceFiles = true,
					workspaceFilesError = null,
				)
			}
			try {
				val listing = api.listWorkspaceFiles(sessionId, path)
				if (generation != workspaceFilesGeneration) return@launch
				val root = listing.path
				mutableState.update { cur ->
					val isInitialRoot = path == null || cur.workspaceRootPath == null
					cur.copy(
						workspaceFileListing = listing,
						workspaceRootPath = if (isInitialRoot) root else cur.workspaceRootPath,
						workspaceTreeByDir = cur.workspaceTreeByDir + (root to listing.entries),
						isLoadingWorkspaceFiles = false,
						workspaceFilesError = null,
					)
				}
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
		val root = mutableState.value.workspaceRootPath ?: workspaceFilesRequestPath
		browseWorkspaceFiles(root)
		val expanded = mutableState.value.expandedWorkspaceDirs.toList()
		expanded.forEach { dir -> loadWorkspaceTreeDirectory(dir) }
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
				mutableState.update { it.copy(workspaceFileNotice = "已保存：${file.name}") }
				showTransientControlsNotice("已保存：${file.name}")
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val notice = if ((error as? NativeApiException)?.code == "workspace-file-too-large")
					"文件超过 32 MiB，无法保存" else "保存失败，请检查文件是否完整"
				mutableState.update { it.copy(workspaceFileNotice = notice) }
				showTransientControlsNotice(notice)
			} finally {
				mutableState.update { it.copy(savingWorkspaceFilePath = null) }
			}
		}
	}

	fun openWorkspaceFilePreview(path: String) {
		val tabId = "file:$path"
		val title = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "文件" }
		val isImage = isPreviewableImagePath(path)
		val isPdf = isPreviewablePdfPath(path)
		val isOffice = isOfficeDocumentPath(path)
		mutableState.update { cur ->
			val baseTabs = if (cur.rightSidebarTabs.isEmpty()) defaultRightTabs() else cur.rightSidebarTabs
			val tabs = if (baseTabs.any { it.id == tabId }) {
				baseTabs
			} else {
				val newTab = NativeRightSidebarTab(id = tabId, kind = NativeRightTabKind.FILE_PREVIEW, title = title, filePath = path)
				val filesIdx = baseTabs.indexOfFirst { it.id == RIGHT_TAB_ID_FILES }
				if (filesIdx >= 0) {
					baseTabs.toMutableList().apply { add(filesIdx, newTab) }
				} else {
					baseTabs + newTab
				}
			}
			val existing = cur.filePreviewsByPath[path]
			val initialPreview = existing ?: NativeOpenFilePreview(path = path, isLoading = true)
			cur.copy(
				workspaceFilesVisible = true,
				rightSidebarTabs = tabs,
				activeRightTabId = tabId,
				filePreviewsByPath = cur.filePreviewsByPath + (path to initialPreview),
				workspaceFilePreviewPath = path,
				workspaceFilePreviewText = initialPreview.text,
				isLoadingFilePreview = initialPreview.isLoading,
				workspaceFilePreviewError = initialPreview.error,
			)
		}
		if (mutableState.value.filePreviewsByPath[path]?.let { it.text != null || it.imageBytes != null || it.pdfBytes != null } == true) {
			return
		}
		viewModelScope.launch {
			try {
				when {
					isImage -> {
						val bytes = readBoundedWorkspaceFileBytes(path, MAX_PREVIEW_IMAGE_BYTES)
						val loaded = NativeOpenFilePreview(
							path = path,
							imageBytes = bytes.takeIf { it.isNotEmpty() },
							isLoading = false,
							error = if (bytes.isEmpty()) "图片内容为空或暂不支持预览" else null,
						)
						mutableState.update { cur ->
							cur.copy(
								filePreviewsByPath = cur.filePreviewsByPath + (path to loaded),
								isLoadingFilePreview = if (cur.activeRightTabId == tabId) false else cur.isLoadingFilePreview,
								workspaceFilePreviewError = if (cur.activeRightTabId == tabId) loaded.error else cur.workspaceFilePreviewError,
							)
						}
					}
					isPdf -> {
						val bytes = readBoundedWorkspaceFileBytes(path, MAX_PREVIEW_DOC_BYTES)
						val loaded = NativeOpenFilePreview(
							path = path,
							pdfBytes = bytes.takeIf { it.size >= 4 },
							isLoading = false,
							error = if (bytes.size < 4) "PDF 内容为空或超出预览上限（16 MB），可下载查看" else null,
						)
						mutableState.update { cur ->
							cur.copy(
								filePreviewsByPath = cur.filePreviewsByPath + (path to loaded),
								isLoadingFilePreview = if (cur.activeRightTabId == tabId) false else cur.isLoadingFilePreview,
								workspaceFilePreviewError = if (cur.activeRightTabId == tabId) loaded.error else cur.workspaceFilePreviewError,
							)
						}
					}
					isOffice -> {
						val renderedPdf = api.renderOfficeDocumentPdf(sessionId, path)
						val ext = path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
						val loaded = if (renderedPdf != null && renderedPdf.size >= 4) {
							NativeOpenFilePreview(path = path, pdfBytes = renderedPdf, isLoading = false)
						} else if (ext in setOf("docx", "xlsx", "pptx")) {
							val rawBytes = readBoundedWorkspaceFileBytes(path, MAX_PREVIEW_DOC_BYTES)
							val md = withContext(Dispatchers.Default) {
								NativeOfficePreviewParser.extractMarkdown(ext, rawBytes)
							}
							if (md != null) {
								NativeOpenFilePreview(
									path = path,
									text = NativeWorkspaceFileText(
										absolutePath = path,
										version = "office-preview",
										offset = 1,
										text = md,
										lines = md.count { it == '\n' } + 1,
										eof = true,
										totalBytes = rawBytes.size.toLong(),
									),
									isMarkdownPreview = true,
									isLoading = false,
								)
							} else {
								NativeOpenFilePreview(path = path, isLoading = false, error = "暂无法预览此 Office 文档，可下载查看")
							}
						} else {
							NativeOpenFilePreview(path = path, isLoading = false, error = "旧版 Office 文档需要服务端启用文档转换，可下载查看")
						}
						mutableState.update { cur ->
							cur.copy(
								filePreviewsByPath = cur.filePreviewsByPath + (path to loaded),
								isLoadingFilePreview = if (cur.activeRightTabId == tabId) false else cur.isLoadingFilePreview,
								workspaceFilePreviewText = if (cur.activeRightTabId == tabId) loaded.text else cur.workspaceFilePreviewText,
								workspaceFilePreviewError = if (cur.activeRightTabId == tabId) loaded.error else cur.workspaceFilePreviewError,
							)
						}
					}
					else -> {
						val text = api.readWorkspaceFileText(sessionId, path, offset = 1, limit = 400)
						val loaded = NativeOpenFilePreview(
							path = path,
							text = text,
							isLoading = false,
							error = if (text == null) "暂不支持预览此文件，可下载查看" else null,
						)
						mutableState.update { cur ->
							cur.copy(
								filePreviewsByPath = cur.filePreviewsByPath + (path to loaded),
								isLoadingFilePreview = if (cur.activeRightTabId == tabId) false else cur.isLoadingFilePreview,
								workspaceFilePreviewText = if (cur.activeRightTabId == tabId) text else cur.workspaceFilePreviewText,
								workspaceFilePreviewError = if (cur.activeRightTabId == tabId) loaded.error else cur.workspaceFilePreviewError,
							)
						}
					}
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val errMsg = error.message ?: "读取文件失败"
				val loaded = NativeOpenFilePreview(path = path, isLoading = false, error = errMsg)
				mutableState.update { cur ->
					cur.copy(
						filePreviewsByPath = cur.filePreviewsByPath + (path to loaded),
						isLoadingFilePreview = if (cur.activeRightTabId == tabId) false else cur.isLoadingFilePreview,
						workspaceFilePreviewError = if (cur.activeRightTabId == tabId) errMsg else cur.workspaceFilePreviewError,
					)
				}
			}
		}
	}

	private suspend fun readBoundedWorkspaceFileBytes(path: String, maxBytes: Long): ByteArray {
		val bytesOut = java.io.ByteArrayOutputStream()
		var offset = 0L
		var eof = false
		while (!eof && offset < maxBytes) {
			val chunk = api.readWorkspaceFile(sessionId, path, offset, 262_144)
			if (chunk.data.isEmpty()) break
			bytesOut.write(chunk.data)
			offset += chunk.data.size
			eof = chunk.eof
		}
		return bytesOut.toByteArray()
	}

	fun loadMoreWorkspaceFilePreview() {
		val current = mutableState.value
		val path = current.workspaceFilePreviewPath ?: return
		val existing = current.filePreviewsByPath[path]?.text ?: current.workspaceFilePreviewText ?: return
		if (existing.eof || current.isLoadingFilePreview) return
		val nextOffset = existing.offset + existing.lines
		viewModelScope.launch {
			mutableState.update { it.copy(isLoadingFilePreview = true) }
			val page = api.readWorkspaceFileText(sessionId, path, offset = nextOffset, limit = 400)
			if (page != null) {
				val mergedText = if (existing.text.isEmpty()) page.text else existing.text + "\n" + page.text
				val merged = page.copy(
					offset = existing.offset,
					text = mergedText,
					lines = existing.lines + page.lines,
				)
				mutableState.update { cur ->
					val prev = cur.filePreviewsByPath[path] ?: NativeOpenFilePreview(path)
					cur.copy(
						isLoadingFilePreview = false,
						workspaceFilePreviewText = if (cur.workspaceFilePreviewPath == path) merged else cur.workspaceFilePreviewText,
						filePreviewsByPath = cur.filePreviewsByPath + (path to prev.copy(text = merged, isLoading = false)),
					)
				}
			} else {
				mutableState.update { it.copy(isLoadingFilePreview = false) }
			}
		}
	}

	fun closeWorkspaceFilePreview() {
		val path = mutableState.value.workspaceFilePreviewPath
		if (path != null) {
			closeRightSidebarTab("file:$path")
		} else {
			mutableState.update {
				it.copy(
					workspaceFilePreviewPath = null,
					workspaceFilePreviewText = null,
					isLoadingFilePreview = false,
					workspaceFilePreviewError = null,
				)
			}
		}
	}

	fun searchWorkspaceFiles(query: String) {
		fileSearchJob?.cancel()
		val current = mutableState.value
		val root = current.workspaceRootPath ?: current.workspaceFileListing?.path ?: current.projections.workingDirectory
		val trimmed = query.trim()
		mutableState.update {
			it.copy(
				workspaceSearchQuery = query, workspaceSearchResult = null,
				isSearchingWorkspaceFiles = trimmed.isNotEmpty() && root != null,
				workspaceSearchError = if (root == null && trimmed.isNotEmpty()) "当前会话没有工作区目录" else null,
			)
		}
		if (trimmed.isEmpty() || root == null) return
		fileSearchJob = viewModelScope.launch {
			delay(180)
			try {
				val result = api.searchWorkspaceFiles(sessionId, root, trimmed, includeHidden = current.showHiddenWorkspaceFiles)
					?: throw UnsupportedOperationException()
				if (!isActive) return@launch
				mutableState.update { it.copy(workspaceSearchResult = result, isSearchingWorkspaceFiles = false) }
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (error: Exception) {
				if (!isActive) return@launch
				val message = readFailureMessage(error, "文件搜索")
				mutableState.update { it.copy(workspaceSearchError = message, isSearchingWorkspaceFiles = false) }
			}
		}
	}

	private fun readFailureMessage(error: Exception, feature: String): String {
		val status = (error as? NativeApiException)?.httpStatus
		return when {
			status == 401 || status == 403 -> "当前连接无权使用$feature"
			status == 404 || status == 501 || error is UnsupportedOperationException -> "当前连接不支持$feature"
			else -> "${feature}失败，请重试"
		}
	}

	fun loadFeedback() {
		viewModelScope.launch {
			val items = api.listMessageFeedback(sessionId)
			if (items.isNotEmpty()) {
				mutableState.update { it.copy(feedbackByMessageId = items) }
			}
		}
	}

	fun toggleFeedback(messageId: String, rating: String) {
		val current = mutableState.value.feedbackByMessageId[messageId]
		viewModelScope.launch {
			if (current != null && current.rating == rating) {
				if (api.deleteMessageFeedback(sessionId, messageId, current.version)) {
					mutableState.update { it.copy(feedbackByMessageId = it.feedbackByMessageId - messageId) }
				}
			} else {
				val updated = api.putMessageFeedback(sessionId, messageId, rating, current?.version)
				if (updated != null) {
					mutableState.update { it.copy(feedbackByMessageId = it.feedbackByMessageId + (messageId to updated)) }
				}
			}
		}
	}

	fun forkSession(atSeq: Long? = null) {
		viewModelScope.launch {
			val forkedId = api.forkTimelineSession(sessionId, atSeq)
			if (forkedId != null) {
				mutableState.update { it.copy(lastForkedSessionId = forkedId, mutationNotice = "已分叉新会话") }
			} else {
				mutableState.update { it.copy(mutationNotice = "分叉会话失败") }
			}
		}
	}

	fun consumeForkedSessionId() {
		mutableState.update { it.copy(lastForkedSessionId = null) }
	}

	fun renameSession(title: String) {
		if (title.isBlank()) return
		viewModelScope.launch {
			val normalized = api.renameTimelineSession(sessionId, title.trim())
			if (normalized != null) {
				mutableState.update { it.copy(sessionTitleOverride = normalized) }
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

	suspend fun loadLocalMedia(path: String): ByteArray? {
		val rawTrimmed = path.trim()
		if (rawTrimmed.isEmpty()) return null
		val noScheme = if (rawTrimmed.startsWith("file://", ignoreCase = true)) rawTrimmed.substring(7) else rawTrimmed
		val trimmed = if (Regex("^/[A-Za-z]:[/\\\\]").containsMatchIn(noScheme)) noScheme.substring(1) else noScheme
		val resolvedPath = if (trimmed.startsWith("./") || trimmed.startsWith("../")) {
			val root = mutableState.value.workspaceRootPath ?: mutableState.value.projections.workingDirectory
			if (!root.isNullOrBlank()) {
				val sep = if (root.contains('\\')) '\\' else '/'
				"${root.trimEnd('/', '\\')}$sep${trimmed.removePrefix("./").replace('/', sep)}"
			} else {
				trimmed
			}
		} else {
			trimmed
		}
		val cacheKey = "local:$resolvedPath"
		val cached = imageCacheMutex.withLock { imageCache[cacheKey] }
		if (cached != null) return cached
		var bytes = try {
			api.loadLocalMedia(resolvedPath)
		} catch (cancel: CancellationException) {
			throw cancel
		} catch (_: Exception) {
			null
		}
		if (bytes == null || bytes.isEmpty()) {
			bytes = try {
				val bytesOut = java.io.ByteArrayOutputStream()
				var offset = 0L
				var eof = false
				while (!eof && bytesOut.size() < 8 * 1024 * 1024) {
					val chunk = api.readWorkspaceFile(sessionId, resolvedPath, offset, 262_144)
					if (chunk.data.isEmpty()) break
					bytesOut.write(chunk.data)
					offset += chunk.data.size
					eof = chunk.eof
				}
				bytesOut.toByteArray().takeIf { it.isNotEmpty() }
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (_: Exception) {
				null
			}
		}
		val finalBytes = bytes ?: return null
		imageCacheMutex.withLock {
			imageCache.remove(cacheKey)?.let { imageCacheBytes -= it.size }
			val iterator = imageCache.entries.iterator()
			while (imageCacheBytes + finalBytes.size > MAX_IMAGE_CACHE_BYTES && iterator.hasNext()) {
				val eldest = iterator.next()
				imageCacheBytes -= eldest.value.size
				iterator.remove()
			}
			if (finalBytes.size <= MAX_IMAGE_CACHE_BYTES) {
				imageCache[cacheKey] = finalBytes
				imageCacheBytes += finalBytes.size
			}
		}
		return finalBytes
	}

	fun loadOlderHistory() {
		val current = mutableState.value
		val snapshot = current.snapshot ?: return
		if (current.isLoadingHistory || !snapshot.hasMore || current.capabilities?.sessionHistory != true) return
		val throughSeq = historyThroughSeq ?: snapshot.cursor
		val beforeSeq = snapshot.historyBoundary()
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
						turnMetas = mergeHistoryTurns(state.turnMetas, older.pageTurns),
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

	fun sendPrompt(mode: String = "queue") {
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
					it.copy(isSending = false, pendingPrompt = null, errorCode = "persistence-error", errorMessage = "草稿恢复状态保存失败，未发送消息")
				}
				return@launch
			}
			try {
				api.sendPromptWithMode(sessionId, draft, requestId, receiptIds, mode)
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
						errorMessage = if (unknown) "发送结果待确认，请先核对历史消息再重试" else apiError?.message ?: "发送失败，草稿已保留",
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
					mutationNotice = null,
				)
			}
			if (saveStateNow()) {
				withContext(Dispatchers.IO) {
					for (attachment in submittedAttachments) composerStore.removeAttachmentBytes(sessionId, attachment.id)
				}
			}
			if (eventsJob?.isActive != true) {
				refresh()
			} else if (mutableState.value.sessionActivity == "running") {
				refreshProjections()
			}
		}
	}

	fun cancelTurn() {
		if (mutableState.value.isCancelling || mutableState.value.capabilities?.sessionCancel != true) return
		cancelJob?.cancel()
		cancelJob = viewModelScope.launch {
			mutableState.update { it.copy(isCancelling = true, mutationNotice = null) }
			try {
				api.cancel(sessionId)
				mutableState.update { it.copy(isCancelling = false, mutationNotice = "已请求停止") }
				if (eventsJob?.isActive != true) {
				refresh()
			} else if (mutableState.value.sessionActivity == "running") {
				refreshProjections()
			}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				val apiError = error as? NativeApiException
				mutableState.update {
					it.copy(
						isCancelling = false,
						errorCode = apiError?.code ?: "internal-error",
						errorMessage = apiError?.message ?: "无法停止当前生成",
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
		clearPendingReplace()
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
		controlsNoticeJob?.cancel()
		quotaJob?.cancel()
		quotaPollJob?.cancel()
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

internal const val MAX_DRAFT_LENGTH = 65_536
private const val MAX_QUESTION_CUSTOM_LENGTH = 8_192
private const val MAX_COMPOSER_ATTACHMENTS = 16
private const val MAX_ATTACHMENT_NAME_LENGTH = 256
private const val MAX_RECONCILE_PAGES = 50
private const val MAX_IMAGE_CACHE_BYTES = 32L * 1024L * 1024L
private const val MAX_PREVIEW_IMAGE_BYTES = 8L * 1024L * 1024L
private const val MAX_PREVIEW_DOC_BYTES = 16L * 1024L * 1024L
private const val STREAM_REPLACE_COALESCE_WINDOW_MS = 64L
private const val QUOTA_REFRESH_INTERVAL_MS = 180_000L

internal data class NativeReplaceDecision(
	val toFlushNow: NativeTimelineEntryEvent? = null,
	val toApplyNow: NativeTimelineEntryEvent? = null,
	val scheduleDelayMs: Long? = null,
)

/**
 * Pure JVM-testable coalescer for high-frequency SSE `replace` ticks.
 * Preserves ordering across entry changes and non-replace events while capping UI recomposition
 * rate during 30ms streaming bursts so Android 17 maintains smooth 120Hz frame pacing.
 */
internal class NativeReplaceCoalescer(
	private val windowMs: Long = STREAM_REPLACE_COALESCE_WINDOW_MS,
	private val minDelayMs: Long = 16L,
) {
	private var pending: NativeTimelineEntryEvent? = null
	private var lastAppliedAtMs: Long = Long.MIN_VALUE

	fun onEntry(event: NativeTimelineEntryEvent, nowMs: Long): NativeReplaceDecision {
		if (event.operation != "replace") {
			val prev = pending
			pending = null
			return NativeReplaceDecision(toFlushNow = prev, toApplyNow = event)
		}
		val prev = pending
		if (prev != null && !sameReplaceSlot(prev, event)) {
			pending = null
			lastAppliedAtMs = nowMs
			return NativeReplaceDecision(toFlushNow = prev, toApplyNow = event)
		}
		val elapsed = if (lastAppliedAtMs == Long.MIN_VALUE) windowMs else (nowMs - lastAppliedAtMs).coerceAtLeast(0L)
		if (pending == null && elapsed >= windowMs) {
			lastAppliedAtMs = nowMs
			return NativeReplaceDecision(toApplyNow = event)
		}
		pending = event
		val waitMs = (windowMs - elapsed).coerceAtLeast(minDelayMs)
		return NativeReplaceDecision(scheduleDelayMs = waitMs)
	}

	fun flushDue(nowMs: Long): NativeTimelineEntryEvent? {
		val current = pending ?: return null
		pending = null
		lastAppliedAtMs = nowMs
		return current
	}

	fun clear() {
		pending = null
		lastAppliedAtMs = Long.MIN_VALUE
	}

	private fun sameReplaceSlot(a: NativeTimelineEntryEvent, b: NativeTimelineEntryEvent): Boolean =
		a.entry.id == b.entry.id &&
			a.replaceStartSeq == b.replaceStartSeq &&
			a.replaceEndSeq == b.replaceEndSeq
}
