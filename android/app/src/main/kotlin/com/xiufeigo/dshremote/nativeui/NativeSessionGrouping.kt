package com.xiufeigo.dshremote.nativeui

/**
 * Pure JVM-testable grouping and disambiguation of sessions/workspaces aligned with
 * official DeepSeek Harness 0.4.0-rc.1 (`ui-workspace/src/client/path-suffix.ts` & workspace tree).
 */
data class NativeWorkspaceGroup(
	val workspaceKey: String,
	val workspaceTitle: String,
	val workspacePath: String?,
	val sessions: List<NativeSessionSummary>,
	val workspaceId: String? = null,
	val pathSuffix: String? = null,
	val archivedCount: Int = 0,
	val isDefaultWorkspace: Boolean = false,
	val depth: Int = 0,
	val parentWorkspaceKey: String? = null,
)

enum class NativeSessionArchiveFilter { ACTIVE, ALL, ARCHIVED }
enum class NativeSessionGroupMode { WORKSPACE, WORKSPACE_TREE, FLAT }
enum class NativeSessionSortMode { MANUAL, RECENT }

const val NATIVE_UNGROUPED_WORKSPACE_KEY = "__other__"
const val NATIVE_DEFAULT_WORKSPACE_ID = "default"
const val NATIVE_DEFAULT_WORKSPACE_ALT_ID = "default-workspace"
const val NATIVE_UNGROUPED_LABEL = "未分组"
const val NATIVE_DEFAULT_WORKSPACE_LABEL = "默认工作区"

/**
 * Normalizes host filesystem paths so `C:\foo\bar\`, `c:/foo/bar`, and `C:/foo/bar/` merge into
 * one key while keeping display separators readable.
 */
fun normalizeNativeWorkspacePath(raw: String?): String {
	val trimmed = raw?.trim().orEmpty()
	if (trimmed.isEmpty()) return ""
	val withoutTrailing = if (trimmed.length <= 1) {
		trimmed
	} else if (trimmed.length == 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
		trimmed.substring(0, 2) + "/"
	} else {
		trimmed.trimEnd('/', '\\')
	}
	val slashes = withoutTrailing.replace('\\', '/')
	return if (slashes.length >= 2 && slashes[1] == ':' && slashes[0].isLetter()) {
		slashes[0].lowercaseChar() + slashes.substring(1)
	} else {
		slashes
	}
}

private fun displayWorkspaceTitle(path: String?, rawTitle: String? = null, workspaceId: String? = null): String {
	val trimmedTitle = rawTitle?.trim()
	val isDefaultTitle = trimmedTitle == NATIVE_DEFAULT_WORKSPACE_ALT_ID ||
		(workspaceId == NATIVE_DEFAULT_WORKSPACE_ID && (trimmedTitle.isNullOrEmpty() || trimmedTitle.equals("default", ignoreCase = true)))
	if (isDefaultTitle) {
		return NATIVE_DEFAULT_WORKSPACE_LABEL
	}
	if (!trimmedTitle.isNullOrEmpty()) return trimmedTitle
	return path
		?.trimEnd('/', '\\')
		?.substringAfterLast('/')
		?.substringAfterLast('\\')
		?.takeIf { it.isNotBlank() }
		?: path
		?: NATIVE_UNGROUPED_LABEL
}

/**
 * Direct port of official `ui-workspace/src/client/path-suffix.ts`:
 * maps each workspace whose display title is shared with another listed workspace to the shortest
 * run of trailing path segments that uniquely distinguishes it, keeping the path's own separators.
 */
fun distinguishingPathSuffixes(
	workspaces: List<Triple<String, String, String>>,
): Map<String, String> {
	val separatorRegex = Regex("([\\\\/])")
	val rows = workspaces.map { (id, title, path) ->
		val parts = splitKeepingSeparators(path, separatorRegex)
		Triple(id, title, parts)
	}
	fun suffix(parts: List<String>, count: Int): String {
		val take = (2 * count - 1).coerceAtMost(parts.size)
		return parts.subList(parts.size - take, parts.size).joinToString("")
	}
	val out = LinkedHashMap<String, String>()
	for (row in rows) {
		val peers = rows.filter { it !== row && it.second == row.second }
		if (peers.isEmpty()) continue
		var count = 1
		while (2 * count - 1 < row.third.size && (suffix(row.third, count).isEmpty() || peers.any { suffix(it.third, count) == suffix(row.third, count) })) {
			count++
		}
		val candidate = suffix(row.third, count)
		if (candidate.isNotEmpty()) out[row.first] = candidate
	}
	return out
}

private fun splitKeepingSeparators(input: String, regex: Regex): List<String> {
	val parts = ArrayList<String>()
	var last = 0
	for (match in regex.findAll(input)) {
		parts.add(input.substring(last, match.range.first))
		parts.add(match.value)
		last = match.range.last + 1
	}
	parts.add(input.substring(last))
	return parts
}

private fun isVisibleSession(
	session: NativeSessionSummary,
	selectedSessionId: String?,
	archivedIds: Set<String>,
	archiveFilter: NativeSessionArchiveFilter,
): Boolean {
	if (session.origin == "subagent" || session.origin == "side") return false
	if (session.blank == true && session.id != selectedSessionId) return false
	val isArchived = session.id in archivedIds
	return when (archiveFilter) {
		NativeSessionArchiveFilter.ACTIVE -> !isArchived
		NativeSessionArchiveFilter.ARCHIVED -> isArchived
		NativeSessionArchiveFilter.ALL -> true
	}
}

private fun sortGroupSessions(
	sessions: List<NativeSessionSummary>,
	pinnedOrder: Map<String, Int>,
	archivedIds: Set<String>,
	selectedSessionId: String?,
	sortRestByRecency: Boolean = false,
): List<NativeSessionSummary> {
	val placeholders = ArrayList<NativeSessionSummary>()
	val pinned = ArrayList<NativeSessionSummary>()
	val rest = ArrayList<NativeSessionSummary>()
	for (s in sessions) {
		when {
			s.blank == true && s.id == selectedSessionId -> placeholders += s
			s.id !in archivedIds && s.id in pinnedOrder -> pinned += s
			else -> rest += s
		}
	}
	pinned.sortBy { pinnedOrder[it.id] ?: Int.MAX_VALUE }
	if (sortRestByRecency) {
		rest.sortWith(compareByDescending<NativeSessionSummary> { parseSessionUpdatedAt(it.updatedAt) }.thenBy { it.id })
	}
	return placeholders + pinned + rest
}

internal fun parseSessionUpdatedAt(raw: String?): Long {
	if (raw.isNullOrBlank()) return 0L
	raw.toLongOrNull()?.let { return it }
	return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
}

/**
 * Authoritative grouping matching official DeepSeek Harness 0.4.0-rc.1
 * (`ui-workspace/src/client/tree.ts` `groupByWorkspace()`):
 * - When [workspaceState] is ready, ONLY registered Workspaces in `items` become folder groups.
 *   Closed/deleted Workspaces are NEVER resurrected from `session.cwd`.
 * - Sessions outside every open Workspace trail inside one single `未分组` bucket (filtered by archive state).
 * - Only when [workspaceState] is null (legacy BFF fallback) does it group by normalized `cwd`.
 */
fun groupNativeSessionsWithWorkspaces(
	sessions: List<NativeSessionSummary>,
	workspaceState: NativeWorkspaceState? = null,
	selectedSessionId: String? = null,
	archiveFilter: NativeSessionArchiveFilter = NativeSessionArchiveFilter.ACTIVE,
	includeEmptyWorkspaces: Boolean = false,
	groupMode: NativeSessionGroupMode = NativeSessionGroupMode.WORKSPACE,
	sortMode: NativeSessionSortMode = NativeSessionSortMode.RECENT,
): List<NativeWorkspaceGroup> {
	val archivedIds = workspaceState?.archivedSessionIds.orEmpty()
	val pinnedOrder = workspaceState?.pinnedSessionIds
		?.mapIndexed { index, id -> id to index }
		?.toMap()
		.orEmpty()
	val sortByRecency = sortMode == NativeSessionSortMode.RECENT

	if (groupMode == NativeSessionGroupMode.FLAT) {
		val visible = sortGroupSessions(
			sessions = sessions.filter { isVisibleSession(it, selectedSessionId, archivedIds, archiveFilter) },
			pinnedOrder = pinnedOrder,
			archivedIds = archivedIds,
			selectedSessionId = selectedSessionId,
			sortRestByRecency = sortByRecency,
		)
		return if (visible.isEmpty()) emptyList() else listOf(
			NativeWorkspaceGroup(
				workspaceKey = "__flat__",
				workspaceTitle = "会话",
				workspacePath = null,
				sessions = visible,
				archivedCount = sessions.count { it.id in archivedIds },
			),
		)
	}

	val sessionById = sessions.associateBy { it.id }

	if (workspaceState != null && (workspaceState.ready || workspaceState.items.isNotEmpty())) {
		val assigned = HashSet<String>()
		val groups = ArrayList<NativeWorkspaceGroup>(workspaceState.items.size + 1)
		for (ws in workspaceState.items) {
			val rawMembers = ws.sessionIds.mapNotNull { id -> sessionById[id]?.also { assigned += id } }
			val archivedCount = rawMembers.count { it.id in archivedIds && it.origin != "subagent" && it.origin != "side" }
			val visible = sortGroupSessions(
				sessions = rawMembers.filter { isVisibleSession(it, selectedSessionId, archivedIds, archiveFilter) },
				pinnedOrder = pinnedOrder,
				archivedIds = archivedIds,
				selectedSessionId = selectedSessionId,
				sortRestByRecency = sortByRecency,
			)
			if (archiveFilter == NativeSessionArchiveFilter.ARCHIVED && visible.isEmpty()) continue
			if (!includeEmptyWorkspaces && visible.isEmpty()) continue
			val cleanPath = ws.path.trim().trimEnd('/', '\\').takeIf { it.isNotEmpty() }
			val isDefault = ws.title.trim() == NATIVE_DEFAULT_WORKSPACE_ALT_ID ||
				ws.workspaceId == NATIVE_DEFAULT_WORKSPACE_ID ||
				ws.workspaceId == NATIVE_DEFAULT_WORKSPACE_ALT_ID
			val title = displayWorkspaceTitle(cleanPath, ws.title, ws.workspaceId)
			groups += NativeWorkspaceGroup(
				workspaceKey = ws.workspaceId,
				workspaceTitle = title,
				workspacePath = cleanPath ?: ws.path,
				sessions = visible,
				workspaceId = ws.workspaceId,
				archivedCount = archivedCount,
				isDefaultWorkspace = isDefault,
			)
		}
		val strayRaw = sessions.filter { it.id !in assigned }
		val strayArchivedCount = strayRaw.count { it.id in archivedIds && it.origin != "subagent" && it.origin != "side" }
		val strayVisible = sortGroupSessions(
			sessions = strayRaw.filter { isVisibleSession(it, selectedSessionId, archivedIds, archiveFilter) },
			pinnedOrder = pinnedOrder,
			archivedIds = archivedIds,
			selectedSessionId = selectedSessionId,
			sortRestByRecency = sortByRecency,
		)
		if (sortByRecency) {
			groups.sortWith(
				compareByDescending<NativeWorkspaceGroup> { g ->
					g.sessions.maxOfOrNull { parseSessionUpdatedAt(it.updatedAt) } ?: 0L
				},
			)
		}
		if (strayVisible.isNotEmpty()) {
			groups += NativeWorkspaceGroup(
				workspaceKey = NATIVE_UNGROUPED_WORKSPACE_KEY,
				workspaceTitle = NATIVE_UNGROUPED_LABEL,
				workspacePath = null,
				sessions = strayVisible,
				workspaceId = null,
				archivedCount = strayArchivedCount,
			)
		}
		val suffixed = attachSuffixes(groups)
		return if (groupMode == NativeSessionGroupMode.WORKSPACE_TREE) nestWorkspaceTree(suffixed) else suffixed
	}

	if (sessions.isEmpty()) return emptyList()
	val buckets = LinkedHashMap<String, MutableList<NativeSessionSummary>>()
	val paths = LinkedHashMap<String, String?>()
	val archivedCounts = HashMap<String, Int>()
	for (session in sessions) {
		val norm = normalizeNativeWorkspacePath(session.cwd)
		val key = if (norm.isEmpty()) NATIVE_UNGROUPED_WORKSPACE_KEY else norm
		val displayPath = session.cwd?.trim()?.trimEnd('/', '\\')?.takeIf { it.isNotEmpty() }
		paths.putIfAbsent(key, displayPath)
		if (session.id in archivedIds && session.origin != "subagent" && session.origin != "side") {
			archivedCounts[key] = (archivedCounts[key] ?: 0) + 1
		}
		if (!isVisibleSession(session, selectedSessionId, archivedIds, archiveFilter)) continue
		buckets.getOrPut(key) { mutableListOf() }.add(session)
	}
	val groups = buckets.entries.map { (key, groupSessions) ->
		val path = paths[key]
		NativeWorkspaceGroup(
			workspaceKey = key,
			workspaceTitle = displayWorkspaceTitle(path),
			workspacePath = path,
			sessions = sortGroupSessions(groupSessions, pinnedOrder, archivedIds, selectedSessionId, sortRestByRecency = sortByRecency),
			archivedCount = archivedCounts[key] ?: 0,
		)
	}
	val suffixed = attachSuffixes(groups)
	return if (groupMode == NativeSessionGroupMode.WORKSPACE_TREE) nestWorkspaceTree(suffixed) else suffixed
}

/**
 * Direct port of official `ui-workspace/src/client/tree.ts` `owningParentFolder`:
 * finds the nearest registered ancestor path strictly containing [path].
 */
fun owningParentFolder(path: String, parents: List<String>): String? {
	fun foldFolder(raw: String): String {
		val windows = Regex("^[A-Za-z]:[/\\\\]").containsMatchIn(raw) || raw.startsWith("\\\\")
		return (if (windows) raw.replace('\\', '/') else raw).trimEnd('/')
	}
	val child = foldFolder(path)
	var owner: String? = null
	var ownerLen = -1
	for (parent in parents) {
		val root = foldFolder(parent)
		if (root.isNotEmpty() && root.length > ownerLen && child != root && child.startsWith("$root/")) {
			owner = parent
			ownerLen = root.length
		}
	}
	return owner
}

private fun nestWorkspaceTree(groups: List<NativeWorkspaceGroup>): List<NativeWorkspaceGroup> {
	val ungrouped = groups.filter { it.workspaceKey == NATIVE_UNGROUPED_WORKSPACE_KEY || it.workspacePath.isNullOrBlank() }
	val folders = groups.filter { it.workspaceKey != NATIVE_UNGROUPED_WORKSPACE_KEY && !it.workspacePath.isNullOrBlank() }
	if (folders.size < 2) return groups
	val allPaths = folders.mapNotNull { it.workspacePath }
	val keyByPath = LinkedHashMap<String, String>()
	for (g in folders) {
		val p = g.workspacePath ?: continue
		keyByPath.putIfAbsent(p, g.workspaceKey)
	}
	val parentOf = HashMap<String, String>()
	val childrenOf = LinkedHashMap<String, MutableList<NativeWorkspaceGroup>>()
	val roots = ArrayList<NativeWorkspaceGroup>()
	for (g in folders) {
		val p = g.workspacePath ?: continue
		val parentPath = owningParentFolder(p, allPaths)
		val parentKey = parentPath?.let { keyByPath[it] }?.takeIf { it != g.workspaceKey }
		if (parentKey != null) {
			parentOf[g.workspaceKey] = parentKey
			childrenOf.getOrPut(parentKey) { mutableListOf() }.add(g)
		} else {
			roots += g
		}
	}
	if (parentOf.isEmpty()) return groups
	val out = ArrayList<NativeWorkspaceGroup>(groups.size)
	val visited = HashSet<String>()
	fun emit(node: NativeWorkspaceGroup, depth: Int, parentKey: String?) {
		if (!visited.add(node.workspaceKey)) return
		out += node.copy(depth = depth, parentWorkspaceKey = parentKey)
		childrenOf[node.workspaceKey]?.forEach { child -> emit(child, depth + 1, node.workspaceKey) }
	}
	roots.forEach { emit(it, 0, null) }
	folders.forEach { if (it.workspaceKey !in visited) emit(it, 0, null) }
	ungrouped.forEach { out += it.copy(depth = 0, parentWorkspaceKey = null) }
	return out
}

private fun attachSuffixes(groups: List<NativeWorkspaceGroup>): List<NativeWorkspaceGroup> {
	val suffixInputs = groups.mapNotNull { group ->
		val path = group.workspacePath ?: return@mapNotNull null
		Triple(group.workspaceKey, group.workspaceTitle, path)
	}
	val suffixes = distinguishingPathSuffixes(suffixInputs)
	if (suffixes.isEmpty()) return groups
	return groups.map { group ->
		val suffix = suffixes[group.workspaceKey]
		if (suffix != null) group.copy(pathSuffix = suffix) else group
	}
}

fun groupNativeSessionsByWorkspace(sessions: List<NativeSessionSummary>): List<NativeWorkspaceGroup> =
	groupNativeSessionsWithWorkspaces(
		sessions = sessions,
		workspaceState = null,
		selectedSessionId = null,
		archiveFilter = NativeSessionArchiveFilter.ALL,
	)
