package top.d1studio.dshremote.nativeui

/** The same sidebar actions serve both the inline workspace and the standalone activity. */
internal class NativeRightActions(vm: NativeTimelineViewModel) {
	val launches = RightTerminalLaunches()
	val retry = vm::retryWorkspaceFiles
	val cancelDownload = vm::cancelWorkspaceDownload
	val dismissDownloadNotice = vm::dismissWorkspaceDownloadNotice
	val toggleDirectory = vm::toggleWorkspaceTreeDirectory
	val toggleHidden = vm::toggleShowHiddenWorkspaceFiles
	val focus = vm::focusRightSidebarTab
	val close = vm::closeRightSidebarTab
	val closeOthers = vm::closeOtherRightTabs
	val closeAfter = vm::closeRightTabsToEnd
	val browserTitle = vm::updateBrowserTabTitle
	val refreshStalls = vm::refreshStallCaptures
	val split = vm::toggleRightSplit
	val resize = vm::setRightSplitFraction
	val open: (NativeRightTabKind, String?) -> Unit = vm::openRightSidebarKind
	val openPlugin = vm::openPluginRightSidebarTab
	val reload = vm::reloadWorkspaceFilePreview
	val more = vm::loadMoreWorkspaceFilePreview
	val terminals = vm::listTerminals
	val shells = vm::listTerminalShells
	val createTerminal = vm::createTerminal
	val closeTerminal = vm::closeTerminal
	val attachTerminal = vm::attachTerminal
}

internal const val RIGHT_TAB_ID_INSPECTOR = "tab:session-inspector"
internal val rightGuide = NativeRightSidebarTab(RIGHT_TAB_ID_GUIDE, NativeRightTabKind.GUIDE, "开始")
private val secondGuide = rightGuide.copy(id = "tab:guide:second", secondary = true)

private val panePages = setOf(NativeRightTabKind.FILES, NativeRightTabKind.TIMELINE, NativeRightTabKind.INSPECTOR)

internal fun NativeTimelineUiState.showingRight(kind: NativeRightTabKind) = workspaceFilesVisible &&
	rightSidebarTabs.any { it.kind == kind && (it.id == activeRightTabId || it.id == otherRightTabId) }

/** Activity-local navigation history. Never retain a ViewModel, previews, browser or shell connections. */
internal class NativeRightLayoutCache {
	private val layouts = LinkedHashMap<Pair<String, String>, NativeRightLayout>(32, .75f, true)
	fun get(server: String, session: String) = layouts[server to session]
	fun save(server: String, session: String, state: NativeTimelineUiState) {
		val tabs = state.rightSidebarTabs.filter {
			it.kind in panePages || it.kind == NativeRightTabKind.GUIDE || it.kind == NativeRightTabKind.FILE_PREVIEW
		}
		val active = state.rightSidebarTabs.firstOrNull { it.id == state.activeRightTabId }
		fun selected(pane: Boolean): String? =
			tabs.firstOrNull { it.secondary == pane && it.id == state.selectedRightTab(pane).id }?.id
				?: tabs.firstOrNull { it.secondary == pane }?.id
		val pane = active?.secondary == true
		layouts[server to session] = NativeRightLayout(
			tabs, selected(pane) ?: rightGuide.id, selected(!pane), state.workspaceFilesVisible, state.rightSplitFraction,
		)
		if (layouts.size > 32) layouts.remove(layouts.keys.first())
	}
}

internal data class NativeRightLayout(
	val tabs: List<NativeRightSidebarTab>, val active: String, val other: String?, val visible: Boolean, val fraction: Float,
) {
	fun restore(state: NativeTimelineUiState) = state.copy(
		rightSidebarTabs = tabs, activeRightTabId = active, otherRightTabId = other,
		workspaceFilesVisible = visible, rightSplitFraction = fraction,
	).focusRight(active)
}

/** The focused pane owns activeRightTabId. A split keeps the selection of the other pane too. */
internal fun NativeTimelineUiState.selectedRightTab(secondary: Boolean): NativeRightSidebarTab {
	val tabs = rightSidebarTabs
	return tabs.firstOrNull { it.secondary == secondary && (it.id == activeRightTabId || it.id == otherRightTabId) }
		?: if (secondary) secondGuide else rightGuide
}

private fun NativeTimelineUiState.selectRight(
	tabs: List<NativeRightSidebarTab>,
	target: NativeRightSidebarTab,
	show: Boolean = workspaceFilesVisible,
): NativeTimelineUiState {
	val other = tabs.firstOrNull {
		it.secondary != target.secondary && (it.id == activeRightTabId || it.id == otherRightTabId)
	} ?: tabs.firstOrNull { it.secondary != target.secondary }
	val preview = target.filePath?.let(filePreviewsByPath::get)
	return copy(
		rightSidebarTabs = tabs,
		activeRightTabId = target.id,
		otherRightTabId = other?.id,
		workspaceFilesVisible = show,
		workspaceFilePreviewPath = target.filePath,
		workspaceFilePreviewText = preview?.text,
		workspaceFilePreviewError = preview?.error,
		isLoadingFilePreview = preview?.isLoading == true,
	)
}

internal fun NativeTimelineUiState.focusRight(id: String): NativeTimelineUiState {
	val tab = rightSidebarTabs.firstOrNull { it.id == id } ?: return this
	return selectRight(rightSidebarTabs, tab)
}

/** Ignore a late read after closing, reloading or reopening the same path. */
internal fun NativeTimelineUiState.updateRightPreview(
	expected: NativeOpenFilePreview,
	result: NativeOpenFilePreview,
): NativeTimelineUiState {
	val path = expected.path
	if (filePreviewsByPath[path] !== expected) return this
	val updated = copy(filePreviewsByPath = filePreviewsByPath + (path to result))
	return if (workspaceFilePreviewPath == path) updated.focusRight(activeRightTabId) else updated
}

internal fun NativeTimelineUiState.openRight(
	tab: NativeRightSidebarTab,
	origin: String? = null,
): NativeTimelineUiState {
	val tabs = rightSidebarTabs
	val pane = tabs.firstOrNull { it.id == (origin ?: activeRightTabId) }?.secondary == true
	val target = if (tab.kind == NativeRightTabKind.GUIDE && pane) secondGuide else tab
	val existing = tabs.firstOrNull {
		if (target.kind in panePages) it.secondary == pane && it.kind == target.kind else it.id == target.id
	}
	if (existing != null) return selectRight(tabs, existing, show = true)
	val next = target.copy(secondary = pane, id = if (tabs.any { it.id == target.id }) "${target.id}:second" else target.id)
	return selectRight(tabs + next, next, show = true)
}

internal fun NativeTimelineUiState.toggleRightSplit(): NativeTimelineUiState {
	if (otherRightTabId == null) return selectRight(rightSidebarTabs + secondGuide, secondGuide)
	val merged = rightSidebarTabs.filterNot { it.id == secondGuide.id }.distinctBy {
		if (it.kind in panePages) it.kind.name else it.id
	}.map {
		if (it.secondary) it.copy(secondary = false) else it
	}
	val active = rightSidebarTabs.firstOrNull { it.id == activeRightTabId }
	val target = merged.firstOrNull { it.id == activeRightTabId || (it.kind in panePages && it.kind == active?.kind) }
		?: selectedRightTab(false)
	return selectRight(merged, target)
}

internal enum class CloseRight { SINGLE, OTHERS, AFTER }

internal fun NativeTimelineUiState.closeRight(id: String, mode: CloseRight): NativeTimelineUiState {
	val tabs = rightSidebarTabs
	val index = tabs.indexOfFirst { it.id == id }
	if (index < 0) return this
	val tab = tabs[index]
	val kept = tabs.filterIndexed { i, candidate ->
		candidate.kind == NativeRightTabKind.GUIDE || candidate.secondary != tab.secondary || when (mode) {
			CloseRight.SINGLE -> i != index
			CloseRight.OTHERS -> i == index
			CloseRight.AFTER -> i <= index
		}
	}
	if (kept.size == tabs.size) return this
	val current = selectedRightTab(tab.secondary)
	val next = if (mode == CloseRight.OTHERS) tab else kept.firstOrNull { it.id == current.id }
		?: tab.takeIf { mode == CloseRight.AFTER }
		?: tabs.take(index).lastOrNull { it.secondary == tab.secondary && it in kept }
		?: tab
	val paths = kept.mapNotNullTo(mutableSetOf()) { it.filePath }
	val retained = copy(filePreviewsByPath = filePreviewsByPath.filterKeys { it in paths })
	// Closing the last tool leaves the permanent guide visible in that pane.
	return retained.selectRight(kept, next)
}
