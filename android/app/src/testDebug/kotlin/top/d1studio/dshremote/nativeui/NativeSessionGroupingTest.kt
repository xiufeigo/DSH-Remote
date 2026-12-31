package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSessionGroupingTest {
	private fun summary(id: String, cwd: String?, title: String? = null) = NativeSessionSummary(
		id = id,
		title = title,
		updatedAt = null,
		cwd = cwd,
		agentAvailable = true,
		running = false,
		blank = false,
		formatStatus = "ready",
	)

	@Test
	fun `groups sessions by normalized cwd preserving first-seen order`() {
		val groups = groupNativeSessionsByWorkspace(
			listOf(
				summary("s1", "/workspace/DSH-Remote/"),
				summary("s2", "/workspace/other"),
				summary("s3", "/workspace/DSH-Remote"),
				summary("s4", null),
			),
		)
		assertEquals(3, groups.size)
		assertEquals("DSH-Remote", groups[0].workspaceTitle)
		assertEquals(listOf("s1", "s3"), groups[0].sessions.map { it.id })
		assertEquals("other", groups[1].workspaceTitle)
		assertEquals(listOf("s2"), groups[1].sessions.map { it.id })
		assertEquals("未分组", groups[2].workspaceTitle)
		assertNull(groups[2].workspacePath)
		assertEquals(listOf("s4"), groups[2].sessions.map { it.id })
	}

	@Test
	fun `normalizes Windows paths and disambiguates duplicate folder names`() {
		val groups = groupNativeSessionsByWorkspace(
			listOf(
				summary("s1", "C:\\work\\alpha\\rune\\"),
				summary("s2", "c:/work/alpha/rune"),
				summary("s3", "C:\\work\\beta\\rune"),
			),
		)
		assertEquals(2, groups.size)
		assertEquals(listOf("s1", "s2"), groups[0].sessions.map { it.id })
		assertEquals(listOf("s3"), groups[1].sessions.map { it.id })
		assertEquals("alpha\\rune", groups[0].pathSuffix)
		assertEquals("beta\\rune", groups[1].pathSuffix)
	}

	@Test
	fun `workspace grouping filters subagents blank and archived sessions and floats pins`() {
		val sessions = listOf(
			summary("s-main", "/w/app", "Main").copy(updatedAt = "100"),
			summary("s-pin", "/w/app", "Pinned").copy(updatedAt = "50"),
			summary("s-sub", "/w/app", "Sub").copy(origin = "subagent"),
			summary("s-blank", "/w/app", "Blank").copy(blank = true),
			summary("s-arch", "/w/app", "Archived"),
		)
		val state = NativeWorkspaceState(
			items = listOf(NativeWorkspaceView("ws-1", "/w/app", "app", listOf("s-main", "s-pin", "s-sub", "s-blank", "s-arch"))),
			archivedSessionIds = setOf("s-arch"),
			pinnedSessionIds = listOf("s-pin"),
		)
		val active = groupNativeSessionsWithWorkspaces(sessions, state, selectedSessionId = null, archiveFilter = NativeSessionArchiveFilter.ACTIVE)
		assertEquals(1, active.size)
		assertEquals(listOf("s-pin", "s-main"), active[0].sessions.map { it.id })
		assertEquals(1, active[0].archivedCount)

		val archivedOnly = groupNativeSessionsWithWorkspaces(sessions, state, archiveFilter = NativeSessionArchiveFilter.ARCHIVED)
		assertEquals(listOf("s-arch"), archivedOnly[0].sessions.map { it.id })
	}

	@Test
	fun `workspace grouping never resurrects closed workspaces and hides archived stray sessions`() {
		val sessions = listOf(
			summary("s-open", "C:\\work\\open_ws", "Open Session").copy(updatedAt = "200"),
			summary("s-closed-active", "C:\\work\\closed_ws", "Loose Active").copy(updatedAt = "300"),
			summary("s-closed-arch", "C:\\work\\closed_ws", "Closed Archived").copy(updatedAt = "100"),
		)
		val state = NativeWorkspaceState(
			items = listOf(
				NativeWorkspaceView("ws-open", "C:\\work\\open_ws", "open_ws", listOf("s-open")),
				NativeWorkspaceView("ws-empty", "C:\\work\\empty_ws", "empty_ws", emptyList()),
			),
			archivedSessionIds = setOf("s-closed-arch"),
			pinnedSessionIds = emptyList(),
			ready = true,
		)
		val active = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			archiveFilter = NativeSessionArchiveFilter.ACTIVE,
			includeEmptyWorkspaces = true,
		)
		assertEquals(listOf("open_ws", "empty_ws", "未分组"), active.map { it.workspaceTitle })
		assertEquals(listOf("s-open"), active[0].sessions.map { it.id })
		assertTrue(active[1].sessions.isEmpty())
		assertEquals(listOf("s-closed-active"), active[2].sessions.map { it.id })
		assertNull(active[2].workspaceId)
		assertNull(active[2].workspacePath)

		val archivedOnly = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			archiveFilter = NativeSessionArchiveFilter.ARCHIVED,
			includeEmptyWorkspaces = true,
		)
		assertEquals(listOf("未分组"), archivedOnly.map { it.workspaceTitle })
		assertEquals(listOf("s-closed-arch"), archivedOnly[0].sessions.map { it.id })
	}

	@Test
	fun `localizes default-workspace title even when workspaceId is a UUID and sorts by recency`() {
		val sessions = listOf(
			summary("s-old", "C:\\docs\\default-workspace", "Old").copy(updatedAt = "100"),
			summary("s-new", "C:\\docs\\default-workspace", "New").copy(updatedAt = "500"),
		)
		val state = NativeWorkspaceState(
			items = listOf(
				NativeWorkspaceView("ws-uuid-123", "C:\\docs\\default-workspace", "default-workspace", listOf("s-old", "s-new")),
			),
			ready = true,
		)
		val groups = groupNativeSessionsWithWorkspaces(sessions, state, includeEmptyWorkspaces = true)
		assertEquals(1, groups.size)
		assertEquals("默认工作区", groups[0].workspaceTitle)
		assertTrue(groups[0].isDefaultWorkspace)
		assertEquals(listOf("s-new", "s-old"), groups[0].sessions.map { it.id })
	}

	@Test
	fun `returns empty list when there are no sessions`() {
		assertTrue(groupNativeSessionsByWorkspace(emptyList()).isEmpty())
	}

	@Test
	fun `displayTitle falls back to Chinese unnamed without leaking raw id`() {
		val blank = summary("sess-raw-id-123", "/work/secret-dir", null)
		assertEquals("未命名", blank.displayTitle)
		assertEquals("新会话", blank.copy(blank = true).displayTitle)
	}

	@Test
	fun `supports flat group mode and manual vs recent sorting`() {
		val sessions = listOf(
			summary("s1", "/w/alpha", "Old").copy(updatedAt = "100"),
			summary("s2", "/w/beta", "New").copy(updatedAt = "900"),
		)
		val state = NativeWorkspaceState(
			items = listOf(
				NativeWorkspaceView("ws-a", "/w/alpha", "alpha", listOf("s1")),
				NativeWorkspaceView("ws-b", "/w/beta", "beta", listOf("s2")),
			),
			ready = true,
		)
		val flat = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			groupMode = NativeSessionGroupMode.FLAT,
			sortMode = NativeSessionSortMode.RECENT,
		)
		assertEquals(1, flat.size)
		assertEquals(listOf("s2", "s1"), flat[0].sessions.map { it.id })

		val manualWs = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			groupMode = NativeSessionGroupMode.WORKSPACE,
			sortMode = NativeSessionSortMode.MANUAL,
		)
		assertEquals(listOf("alpha", "beta"), manualWs.map { it.workspaceTitle })

		val recentWs = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			groupMode = NativeSessionGroupMode.WORKSPACE,
			sortMode = NativeSessionSortMode.RECENT,
		)
		assertEquals(listOf("beta", "alpha"), recentWs.map { it.workspaceTitle })
	}

	@Test
	fun `workspace tree mode nests child workspaces under nearest registered ancestor`() {
		val sessions = listOf(
			summary("s1", "C:\\work\\parent", "Parent").copy(updatedAt = "100"),
			summary("s2", "C:\\work\\parent\\child", "Child").copy(updatedAt = "200"),
			summary("s3", "C:\\work\\parent\\child\\grand", "Grand").copy(updatedAt = "300"),
			summary("s4", null, "Stray").copy(updatedAt = "400"),
		)
		val state = NativeWorkspaceState(
			items = listOf(
				NativeWorkspaceView("ws-p", "C:\\work\\parent", "parent", listOf("s1")),
				NativeWorkspaceView("ws-c", "C:\\work\\parent\\child", "child", listOf("s2")),
				NativeWorkspaceView("ws-g", "C:\\work\\parent\\child\\grand", "grand", listOf("s3")),
			),
			ready = true,
		)
		val flatMode = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			groupMode = NativeSessionGroupMode.WORKSPACE,
			sortMode = NativeSessionSortMode.MANUAL,
		)
		assertEquals(listOf(0, 0, 0, 0), flatMode.map { it.depth })

		val treeMode = groupNativeSessionsWithWorkspaces(
			sessions = sessions,
			workspaceState = state,
			groupMode = NativeSessionGroupMode.WORKSPACE_TREE,
			sortMode = NativeSessionSortMode.RECENT,
		)
		assertEquals(listOf("parent", "child", "grand", "未分组"), treeMode.map { it.workspaceTitle })
		assertEquals(listOf(0, 1, 2, 0), treeMode.map { it.depth })
		assertEquals("ws-p", treeMode[1].parentWorkspaceKey)
		assertEquals("ws-c", treeMode[2].parentWorkspaceKey)
	}
}
