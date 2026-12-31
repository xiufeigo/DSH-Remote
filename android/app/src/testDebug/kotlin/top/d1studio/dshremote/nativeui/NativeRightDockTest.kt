package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeRightDockTest {
	private val files = NativeRightSidebarTab(RIGHT_TAB_ID_FILES, NativeRightTabKind.FILES, "文件")
	private val timeline = NativeRightSidebarTab(RIGHT_TAB_ID_TIMELINE, NativeRightTabKind.TIMELINE, "时间线")
	private val plugin = NativeRightSidebarTab("ext:tool", NativeRightTabKind.PLUGIN_EXTENSION, "扩展")
	private val preview = NativeRightSidebarTab("file:a", NativeRightTabKind.FILE_PREVIEW, "a", filePath = "a")

	@Test fun duplicatePagesAreScopedToPaneAndMergedWithoutLosingFocus() {
		val state = NativeTimelineUiState().openRight(files).toggleRightSplit().openRight(files).openRight(files)
		assertEquals(2, state.rightSidebarTabs.count { it.kind == NativeRightTabKind.FILES })
		assertEquals(4, state.rightSidebarTabs.map { it.id }.distinct().size)
		assertTrue(state.selectedRightTab(true).secondary)
		assertEquals(files, state.selectedRightTab(false))
		val merged = state.toggleRightSplit()
		assertEquals(listOf(rightGuide, files), merged.rightSidebarTabs)
		assertEquals(files.id, merged.activeRightTabId)
		val reuse = state.openRight(preview).focusRight(files.id).openRight(preview)
		assertEquals(1, reuse.rightSidebarTabs.count { it.filePath == "a" })
		assertEquals(preview.id, reuse.selectedRightTab(true).id)
	}

	@Test fun restoreOnlyLayoutWithinServerAndSessionWithoutRevivingConnections() {
		val cache = NativeRightLayoutCache()
		val terminal = NativeRightSidebarTab(RIGHT_TAB_ID_TERMINAL, NativeRightTabKind.TERMINAL, "终端")
		val state = NativeTimelineUiState().openRight(terminal).openRight(files).toggleRightSplit().openRight(preview)
			.copy(rightSplitFraction = .65f, draft = "private", filePreviewsByPath = mapOf("a" to NativeOpenFilePreview("a")))
		cache.save("one", "s1", state)
		assertNull(cache.get("two", "s1"))
		assertNull(cache.get("one", "s2"))
		val restored = cache.get("one", "s1")!!.restore(NativeTimelineUiState())
		assertEquals("", restored.draft)
		assertTrue(restored.filePreviewsByPath.isEmpty())
		assertFalse(restored.rightSidebarTabs.any { it.kind == NativeRightTabKind.TERMINAL })
		assertEquals(files, restored.selectedRightTab(false))
		assertEquals(preview.id, restored.selectedRightTab(true).id)
		assertEquals(.65f, restored.rightSplitFraction)
		assertTrue(restored.workspaceFilesVisible)
	}

	@Test fun initialGuideIsTheOnlyTabAndCannotBeClosed() {
		val state = NativeTimelineUiState()
		assertFalse(state.workspaceFilesVisible)
		assertEquals(listOf(rightGuide), state.rightSidebarTabs)
		assertEquals(rightGuide.id, state.activeRightTabId)
		assertSame(state, state.closeRight(rightGuide.id, CloseRight.SINGLE))
	}

	@Test fun openingToolsFromGuideNeverReplacesItOrDuplicatesTabs() {
		val state = NativeTimelineUiState().openRight(files, rightGuide.id)
			.openRight(plugin, rightGuide.id).openRight(files, rightGuide.id)
		assertEquals(listOf(rightGuide, files, plugin), state.rightSidebarTabs)
		assertEquals(files.id, state.activeRightTabId)
		assertSame(state, state.closeRight(rightGuide.id, CloseRight.SINGLE))
		assertEquals(rightGuide.id, state.focusRight(rightGuide.id).activeRightTabId)
	}

	@Test fun closingLastToolReturnsToVisibleGuide() {
		val state = NativeTimelineUiState().openRight(timeline).closeRight(timeline.id, CloseRight.SINGLE)
		assertEquals(listOf(rightGuide), state.rightSidebarTabs)
		assertTrue(state.workspaceFilesVisible)
		assertEquals(rightGuide.id, state.activeRightTabId)
	}

	@Test fun bulkCloseKeepsGuideAndDropsOnlyClosedPreviewData() {
		val state = NativeTimelineUiState().openRight(files).openRight(preview).openRight(plugin)
			.copy(filePreviewsByPath = mapOf("a" to NativeOpenFilePreview("a", isLoading = true)))
		val kept = state.closeRight(preview.id, CloseRight.OTHERS)
		assertEquals(listOf(rightGuide, preview), kept.rightSidebarTabs)
		assertEquals("a", kept.workspaceFilePreviewPath)
		assertTrue(kept.isLoadingFilePreview)
		val after = state.closeRight(files.id, CloseRight.AFTER)
		assertEquals(listOf(rightGuide, files), after.rightSidebarTabs)
		assertTrue(after.filePreviewsByPath.isEmpty())
		assertNull(after.workspaceFilePreviewPath)
		assertEquals(files.id, after.activeRightTabId)
	}

	@Test fun latePreviewNeverReopensClosedTabOrUpdatesAnotherPane() {
		val loading = NativeOpenFilePreview("a", isLoading = true)
		val state = NativeTimelineUiState(filePreviewsByPath = mapOf("a" to loading))
			.openRight(preview).toggleRightSplit().openRight(files)
		val result = loading.copy(isLoading = false, error = "读取失败")
		val loaded = state.updateRightPreview(loading, result)
		assertNull(loaded.workspaceFilePreviewError)
		assertEquals("读取失败", loaded.focusRight(preview.id).workspaceFilePreviewError)
		val closed = state.closeRight(preview.id, CloseRight.SINGLE)
		assertSame(closed, closed.updateRightPreview(loading, result))
		val reopened = closed.copy(filePreviewsByPath = mapOf("a" to loading.copy())).openRight(preview)
		assertSame(reopened, reopened.updateRightPreview(loading, result))
	}

	@Test fun splitAndMergeKeepSelectionsAndScopeBulkCloseToOnePane() {
		val state = NativeTimelineUiState().openRight(files).toggleRightSplit()
		val guide = state.selectedRightTab(true)
		assertEquals(NativeRightTabKind.GUIDE, guide.kind)
		assertEquals(files, state.selectedRightTab(false))
		val split = state.openRight(timeline, guide.id).openRight(plugin, rightGuide.id)
		assertEquals(timeline.id, split.selectedRightTab(true).id)
		assertEquals(plugin.id, split.selectedRightTab(false).id)
		val cleared = split.closeRight(rightGuide.id, CloseRight.AFTER)
		assertEquals(rightGuide, cleared.selectedRightTab(false))
		assertEquals(timeline.id, cleared.selectedRightTab(true).id)
		val merged = cleared.focusRight(timeline.id).toggleRightSplit()
		assertNull(merged.otherRightTabId)
		assertEquals(listOf(rightGuide, timeline), merged.rightSidebarTabs)
		assertEquals(timeline.id, merged.activeRightTabId)
	}
}
