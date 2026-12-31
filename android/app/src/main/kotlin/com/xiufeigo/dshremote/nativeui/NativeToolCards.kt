package com.xiufeigo.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject

/** High-frequency tool card categories aligned with official 0.4 conversation UI (S10). */
enum class NativeToolKind(val badge: String) {
	SHELL("$"),
	READ("Read"),
	EDIT("Edit"),
	SEARCH("Search"),
	WEB("Web"),
	TODO("Todo"),
	GENERIC("Tool"),
}

data class NativeToolDiffLine(
	val prefix: Char,
	val content: String,
)

data class NativeToolTodoItem(
	val text: String,
	val done: Boolean,
	val status: String?,
)

data class NativeToolCardModel(
	val kind: NativeToolKind,
	val displayName: String,
	val headline: String,
	val body: String?,
	val rawArguments: String?,
	val diffLines: List<NativeToolDiffLine>,
	val todoItems: List<NativeToolTodoItem>,
	val isError: Boolean,
	val statusLabel: String?,
	val defaultExpanded: Boolean,
)

fun classifyNativeTool(toolName: String?): NativeToolKind {
	val normalized = toolName?.trim()?.lowercase().orEmpty()
	if (normalized.isEmpty()) return NativeToolKind.GENERIC
	return when {
		normalized in SHELL_TOOLS || normalized.contains("shell") || normalized.contains("command") || normalized.contains("bash") -> NativeToolKind.SHELL
		normalized in READ_TOOLS || normalized.startsWith("read_") || normalized.startsWith("view_") -> NativeToolKind.READ
		normalized in EDIT_TOOLS || normalized.startsWith("edit_") || normalized.startsWith("write_") || normalized.contains("patch") -> NativeToolKind.EDIT
		normalized in SEARCH_TOOLS || normalized.contains("grep") || normalized.contains("glob") -> NativeToolKind.SEARCH
		normalized in WEB_TOOLS || normalized.startsWith("web_") || normalized.contains("fetch") -> NativeToolKind.WEB
		normalized in TODO_TOOLS || normalized.contains("todo") || normalized.contains("plan") -> NativeToolKind.TODO
		else -> NativeToolKind.GENERIC
	}
}

fun parseNativeToolCard(message: NativeTimelineMessage): NativeToolCardModel {
	val hasToolName = !message.toolName.isNullOrBlank()
	val kind = classifyNativeTool(message.toolName)
	val displayName = message.toolName?.takeIf { it.isNotBlank() } ?: "Output"
	val argsObj = parseJsonObjectSafe(message.arguments)
	val isError = message.resultIsError == true || message.status == "error"
	val anyTruncated = message.textTruncated || message.reasoningTruncated || message.argumentsTruncated
	val statusLabel = when {
		message.status == "interrupted" && anyTruncated -> "Interrupted · truncated"
		message.status == "interrupted" -> "Interrupted"
		message.status == "running" -> "Running"
		isError -> "Error"
		anyTruncated -> "Truncated"
		else -> null
	}

	val headline = if (!hasToolName && !message.text.isBlank()) {
		message.text.lineSequence().first().trim().take(MAX_HEADLINE_CHARS)
	} else {
		buildHeadline(kind, displayName, argsObj, message.arguments)
	}
	val todoItems = if (kind == NativeToolKind.TODO) parseTodoItems(argsObj, message.text) else emptyList()
	val diffLines = if (kind == NativeToolKind.EDIT) parseDiffLines(message.text, argsObj) else emptyList()
	val body = message.text.takeIf { it.isNotBlank() }
	val lineCount = body?.lineSequence()?.count() ?: 0
	val defaultExpanded = isError ||
		todoItems.isNotEmpty() ||
		(diffLines.isNotEmpty() && diffLines.size <= DEFAULT_EXPANDED_DIFF_LINES) ||
		(lineCount in 1..DEFAULT_EXPANDED_LINES)

	return NativeToolCardModel(
		kind = kind,
		displayName = displayName,
		headline = headline,
		body = body,
		rawArguments = message.arguments?.takeIf { it.isNotBlank() },
		diffLines = diffLines,
		todoItems = todoItems,
		isError = isError,
		statusLabel = statusLabel,
		defaultExpanded = defaultExpanded,
	)
}

private fun parseJsonObjectSafe(raw: String?): JSONObject? {
	if (raw.isNullOrBlank()) return null
	val trimmed = raw.trim()
	if (!trimmed.startsWith("{")) return null
	return try {
		JSONObject(trimmed)
	} catch (_: Exception) {
		null
	}
}

private fun firstNonBlank(obj: JSONObject?, vararg keys: String): String? {
	if (obj == null) return null
	for (key in keys) {
		if (!obj.has(key) || obj.isNull(key)) continue
		val value = obj.opt(key)
		val str = when (value) {
			is String -> value
			is Number, is Boolean -> value.toString()
			else -> null
		}
		if (!str.isNullOrBlank()) return str.trim()
	}
	return null
}

private fun compactPath(path: String): String {
	val normalized = path.trim()
	return if (normalized.length <= 56) {
		normalized
	} else {
		val tail = normalized.substringAfterLast('/').substringAfterLast('\\')
		if (tail.isNotBlank() && tail.length < 48) "…/$tail" else "${normalized.take(53)}…"
	}
}

private fun buildHeadline(
	kind: NativeToolKind,
	displayName: String,
	args: JSONObject?,
	rawArgs: String?,
): String = when (kind) {
	NativeToolKind.SHELL -> {
		val cmd = firstNonBlank(args, "command", "CommandLine", "cmd", "script")
		if (cmd != null) cmd.lineSequence().first().take(MAX_HEADLINE_CHARS) else rawArgs?.lineSequence()?.first()?.take(MAX_HEADLINE_CHARS) ?: displayName
	}
	NativeToolKind.READ -> {
		val path = firstNonBlank(args, "path", "Path", "file", "filePath", "file_path")
		val start = firstNonBlank(args, "StartLine", "startLine", "start_line", "offset")
		val end = firstNonBlank(args, "EndLine", "endLine", "end_line")
		when {
			path != null && start != null && end != null -> "${compactPath(path)} ($start–$end)"
			path != null && start != null -> "${compactPath(path)}:$start"
			path != null -> compactPath(path)
			else -> displayName
		}
	}
	NativeToolKind.EDIT -> {
		val path = firstNonBlank(args, "path", "Path", "file", "filePath", "file_path", "target")
		if (path != null) compactPath(path) else displayName
	}
	NativeToolKind.SEARCH -> {
		val query = firstNonBlank(args, "query", "pattern", "regex", "glob", "name", "command")
		if (query != null) query.take(MAX_HEADLINE_CHARS) else displayName
	}
	NativeToolKind.WEB -> {
		val target = firstNonBlank(args, "url", "Url", "query", "Query")
		if (target != null) target.take(MAX_HEADLINE_CHARS) else displayName
	}
	NativeToolKind.TODO -> {
		val items = parseTodoItems(args, "")
		if (items.isNotEmpty()) {
			val doneCount = items.count { it.done }
			"$doneCount/${items.size} completed"
		} else {
			displayName
		}
	}
	NativeToolKind.GENERIC -> {
		val summary = firstNonBlank(args, "summary", "title", "toolSummary", "description", "command", "path", "query")
		summary?.take(MAX_HEADLINE_CHARS) ?: displayName
	}
}

private fun parseTodoItems(args: JSONObject?, body: String): List<NativeToolTodoItem> {
	val array: JSONArray? = args?.optJSONArray("todos")
		?: args?.optJSONArray("items")
		?: args?.optJSONArray("steps")
		?: args?.optJSONArray("tasks")
	if (array != null && array.length() > 0) {
		val out = ArrayList<NativeToolTodoItem>(array.length())
		for (i in 0 until array.length()) {
			val item = array.optJSONObject(i) ?: continue
			val text = firstNonBlank(item, "title", "content", "text", "description", "step") ?: continue
			val status = firstNonBlank(item, "status", "state")?.lowercase()
			val done = item.optBoolean("done", false) ||
				item.optBoolean("completed", false) ||
				status in setOf("done", "completed", "complete", "finished")
			out += NativeToolTodoItem(text = text, done = done, status = status)
		}
		if (out.isNotEmpty()) return out
	}
	if (body.isNotBlank()) {
		val parsed = body.lineSequence().mapNotNull { raw ->
			val line = raw.trim()
			when {
				line.startsWith("- [x] ", ignoreCase = true) || line.startsWith("* [x] ", ignoreCase = true) ->
					NativeToolTodoItem(line.substring(6).trim(), done = true, status = "done")
				line.startsWith("- [ ] ") || line.startsWith("* [ ] ") ->
					NativeToolTodoItem(line.substring(6).trim(), done = false, status = "pending")
				else -> null
			}
		}.toList()
		if (parsed.isNotEmpty()) return parsed
	}
	return emptyList()
}

private fun parseDiffLines(body: String, args: JSONObject?): List<NativeToolDiffLine> {
	val candidates = buildList {
		if (body.isNotBlank()) add(body)
		firstNonBlank(args, "diff", "patch")?.let { add(it) }
	}
	for (source in candidates) {
		val lines = source.lineSequence().toList()
		val hasDiffMarker = lines.any { it.startsWith("@@") || (it.startsWith("+") && !it.startsWith("+++")) || (it.startsWith("-") && !it.startsWith("---")) }
		if (hasDiffMarker && lines.any { it.startsWith("+") || it.startsWith("-") }) {
			return lines.take(MAX_DIFF_LINES).map { line ->
				val prefix = when {
					line.startsWith("@@") -> '@'
					line.startsWith("+") && !line.startsWith("+++") -> '+'
					line.startsWith("-") && !line.startsWith("---") -> '-'
					else -> ' '
				}
				NativeToolDiffLine(prefix = prefix, content = line)
			}
		}
	}
	return emptyList()
}

private const val MAX_HEADLINE_CHARS = 96
private const val DEFAULT_EXPANDED_LINES = 4
private const val DEFAULT_EXPANDED_DIFF_LINES = 12
private const val MAX_DIFF_LINES = 120

/**
 * Collapses matching `tool/call` and `tool/result` records sharing a `callId` into one card
 * while preserving message order and leaving unmatched entries intact.
 */
internal fun mergeNativeToolMessages(messages: List<NativeTimelineMessage>): List<NativeTimelineMessage> {
	if (messages.size < 2) return messages
	val callIndexById = HashMap<String, Int>()
	val merged = ArrayList<NativeTimelineMessage>(messages.size)
	for (msg in messages) {
		val callId = msg.callId?.takeIf { it.isNotBlank() }
		if (msg.role.equals("tool", ignoreCase = true) && callId != null) {
			val existingIndex = callIndexById[callId]
			val isResult = msg.status != "running" || msg.text.isNotEmpty() || msg.resultIsError != null || msg.attachments.isNotEmpty()
			if (existingIndex != null) {
				val existing = merged[existingIndex]
				merged[existingIndex] = existing.copy(
					toolName = existing.toolName?.takeIf { it.isNotBlank() } ?: msg.toolName,
					arguments = existing.arguments?.takeIf { it.isNotBlank() } ?: msg.arguments,
					argumentsTruncated = existing.argumentsTruncated || msg.argumentsTruncated,
					status = if (isResult && msg.status != "running") msg.status else existing.status,
					text = if (msg.text.isNotEmpty()) msg.text else existing.text,
					textTruncated = existing.textTruncated || msg.textTruncated,
					resultIsError = msg.resultIsError ?: existing.resultIsError,
					attachments = if (msg.attachments.isNotEmpty()) msg.attachments else existing.attachments,
					timestamp = maxOf(existing.timestamp, msg.timestamp),
				)
				continue
			}
			callIndexById[callId] = merged.size
			merged += msg
			continue
		}
		if (msg.role.equals("tool", ignoreCase = true) && callId != null && existingIndexOrNull(callIndexById, callId) == null) {
			callIndexById[callId] = merged.size
		}
		merged += msg
	}
	return merged
}

private fun existingIndexOrNull(map: Map<String, Int>, key: String): Int? = map[key]

private val CODE_EXEC_TOOLS = setOf("run_code", "execute_code", "code_execution")
private val SHELL_TOOLS = setOf("shell", "bash", "sh", "pwsh", "powershell", "exec", "terminal", "run_command", "command")
private val READ_TOOLS = setOf("read", "read_file", "view_file", "cat", "open_file", "read_media")
private val EDIT_TOOLS = setOf("write", "edit", "write_file", "edit_file", "apply_patch", "patch", "replace", "multi_edit")
private val SEARCH_TOOLS = setOf("grep", "glob", "search", "find", "ripgrep", "list_dir", "list_files", "find_files", "search_files")
private val WEB_TOOLS = setOf("web", "web_search", "search_web", "fetch", "http", "browse")
private val TODO_TOOLS = setOf("todo", "todo_write", "update_plan", "plan", "checklist", "timeline_tasks", "update_steps")

/** Rich UI disclosure model aligned with official DeepSeek Harness 0.4.0-rc.1 `DisclosureRow`. */
internal data class OfficialToolDisclosure(
	val kind: NativeToolKind,
	val verb: String,
	val subject: String,
	val filePath: String? = null,
	val cleanBody: String? = null,
	val exitCode: Int? = null,
	val diffLines: List<NativeToolDiffLine> = emptyList(),
	val addedCount: Int = 0,
	val removedCount: Int = 0,
	val todoItems: List<NativeToolTodoItem> = emptyList(),
	val webSources: List<NativeToolWebSource> = emptyList(),
	val foundFiles: List<String> = emptyList(),
	val isRunning: Boolean = false,
	val isError: Boolean = false,
	val isSubagent: Boolean = false,
	val defaultExpanded: Boolean = false,
)

private val exitCodeSuffixRegex = Regex("""\s*\[exit code:\s*(-?\d+)\]\s*$""", RegexOption.IGNORE_CASE)
private val xmlContentRegex = Regex("""<content>([\s\S]*?)</content>""")
private val xmlPathRegex = Regex("""<path>([\s\S]*?)</path>""")
private val xmlTypeRegex = Regex("""<type>[\s\S]*?</type>""")

internal fun parseOfficialToolDisclosure(
	message: NativeTimelineMessage,
	meta: NativeToolResultMeta? = null,
): OfficialToolDisclosure {
	val name = message.toolName?.trim().orEmpty()
	val lower = name.lowercase()
	val kind = classifyNativeTool(message.toolName)
	val args = parseJsonObjectSafe(message.arguments)
	val isSubagent = lower.contains("subagent") || lower.contains("agent") || lower.contains("task_delegate")
	val isError = message.resultIsError == true || message.status == "error" || !meta?.errorMessage.isNullOrBlank()
	val isRunning = message.status == "running"

	val rawFilePath = firstNonBlank(args, "path", "Path", "file", "filePath", "file_path", "target")
		?: meta?.diffs?.firstOrNull()?.path
		?: xmlPathRegex.find(message.text)?.groupValues?.get(1)?.trim()

	val verb = when {
		isSubagent -> "创建子智能体"
		lower in CODE_EXEC_TOOLS -> "执行代码"
		lower in setOf("write", "write_file") -> "写入"
		lower == "apply_patch" -> "编辑"
		kind == NativeToolKind.EDIT -> "编辑"
		lower == "read_media" || (kind == NativeToolKind.READ && message.attachments.any { it.kind == "image" }) -> "读取图片"
		kind == NativeToolKind.READ -> "读取"
		kind == NativeToolKind.SHELL -> "运行命令"
		kind == NativeToolKind.SEARCH && (lower.contains("glob") || lower.contains("find") || lower.contains("list")) -> "查找文件"
		kind == NativeToolKind.SEARCH -> "搜索文件内容"
		kind == NativeToolKind.WEB && (lower.contains("fetch") || lower.contains("http") || lower.contains("browse")) -> "网页获取"
		kind == NativeToolKind.WEB -> "网页搜索"
		kind == NativeToolKind.TODO && lower.contains("task") -> "更新任务进展"
		kind == NativeToolKind.TODO -> "更新任务清单"
		else -> if (name.isNotBlank()) name else "工具输出"
	}

	var exitCode: Int? = meta?.exitCode
	val cleanBody = when {
		kind == NativeToolKind.SHELL -> {
			val match = exitCodeSuffixRegex.find(message.text)
			if (match != null) {
				if (exitCode == null) exitCode = match.groupValues[1].toIntOrNull()
				message.text.removeRange(match.range).trimEnd().takeIf { it.isNotBlank() }
			} else {
				message.text.trimEnd().takeIf { it.isNotBlank() }
			}
		}
		kind == NativeToolKind.READ -> {
			val inner = xmlContentRegex.find(message.text)?.groupValues?.get(1)
			if (inner != null) {
				inner.trim('\n', '\r')
			} else {
				message.text
					.replace(xmlPathRegex, "")
					.replace(xmlTypeRegex, "")
					.trim()
					.takeIf { it.isNotBlank() }
			}
		}
		else -> (meta?.errorMessage ?: message.text).takeIf { it.isNotBlank() }
	}

	val diffLines = if (kind == NativeToolKind.EDIT) {
		val fromMeta = buildMetaDiffLines(meta)
		if (fromMeta.isNotEmpty()) fromMeta else parseDiffLines(message.text, args)
	} else {
		emptyList()
	}
	val addedCount = diffLines.count { it.prefix == '+' }
	val removedCount = diffLines.count { it.prefix == '-' }

	val todoItems = if (kind == NativeToolKind.TODO) {
		val parsed = parseTodoItems(args, message.text)
		if (parsed.isNotEmpty()) parsed else parseJsonArrayTodoFallback(message.text)
	} else {
		emptyList()
	}

	val subject = when {
		lower in CODE_EXEC_TOOLS -> firstNonBlank(args, "summary", "title", "toolSummary", "description", "command", "code")
			?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(MAX_HEADLINE_CHARS)
			?: cleanBody?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(MAX_HEADLINE_CHARS)
			?: ""
		kind == NativeToolKind.SHELL -> firstNonBlank(args, "command", "CommandLine", "cmd", "script")
			?.lineSequence()?.firstOrNull()?.take(MAX_HEADLINE_CHARS)
			?: message.arguments?.lineSequence()?.firstOrNull()?.take(MAX_HEADLINE_CHARS)
			?: ""
		kind == NativeToolKind.READ || kind == NativeToolKind.EDIT -> rawFilePath?.let(::compactPath).orEmpty()
		kind == NativeToolKind.SEARCH -> firstNonBlank(args, "query", "pattern", "regex", "glob", "name")?.take(MAX_HEADLINE_CHARS)
			?: rawFilePath?.let(::compactPath).orEmpty()
		kind == NativeToolKind.WEB -> firstNonBlank(args, "url", "Url", "query", "Query")?.take(MAX_HEADLINE_CHARS).orEmpty()
		kind == NativeToolKind.TODO && todoItems.isNotEmpty() -> {
			val done = todoItems.count { it.done }
			"已完成 $done/${todoItems.size}"
		}
		else -> firstNonBlank(args, "summary", "title", "toolSummary", "description", "command", "path", "query")
			?.take(MAX_HEADLINE_CHARS)
			?: cleanBody?.lineSequence()?.firstOrNull()?.trim()?.take(MAX_HEADLINE_CHARS)
			?: ""
	}

	val defaultExpanded = isError ||
		(kind == NativeToolKind.TODO && todoItems.isNotEmpty())

	return OfficialToolDisclosure(
		kind = kind,
		verb = verb,
		subject = subject,
		filePath = rawFilePath,
		cleanBody = if (todoItems.isNotEmpty()) null else cleanBody,
		exitCode = exitCode,
		diffLines = diffLines,
		addedCount = addedCount,
		removedCount = removedCount,
		todoItems = todoItems,
		webSources = meta?.sources.orEmpty(),
		foundFiles = meta?.files.orEmpty(),
		isRunning = isRunning,
		isError = isError,
		isSubagent = isSubagent,
		defaultExpanded = defaultExpanded,
	)
}

private fun buildMetaDiffLines(meta: NativeToolResultMeta?): List<NativeToolDiffLine> {
	val diffs = meta?.diffs ?: return emptyList()
	if (diffs.isEmpty()) return emptyList()
	val out = ArrayList<NativeToolDiffLine>()
	for (hunk in diffs) {
		val oldLines = hunk.oldText?.split('\n').orEmpty()
		val newLines = hunk.newText?.split('\n').orEmpty()
		if (oldLines.isEmpty() && newLines.isEmpty()) continue
		for (line in oldLines) {
			if (out.size >= MAX_DIFF_LINES) break
			if (line !in newLines) out += NativeToolDiffLine('-', "-$line")
		}
		for (line in newLines) {
			if (out.size >= MAX_DIFF_LINES) break
			if (line !in oldLines) out += NativeToolDiffLine('+', "+$line")
		}
	}
	return out
}

private fun parseJsonArrayTodoFallback(body: String): List<NativeToolTodoItem> {
	val trimmed = body.trim()
	if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()
	return try {
		val arr = if (trimmed.startsWith("[")) {
			JSONArray(trimmed)
		} else {
			val obj = JSONObject(trimmed)
			obj.optJSONArray("todos") ?: obj.optJSONArray("items") ?: obj.optJSONArray("tasks") ?: obj.optJSONArray("steps")
		} ?: return emptyList()
		val out = ArrayList<NativeToolTodoItem>(arr.length())
		for (i in 0 until arr.length()) {
			val o = arr.optJSONObject(i) ?: continue
			val text = firstNonBlank(o, "content", "title", "text", "description", "step") ?: continue
			val st = firstNonBlank(o, "status", "state")?.lowercase()
			val done = o.optBoolean("done", false) || st in setOf("done", "completed", "complete", "finished")
			out += NativeToolTodoItem(text = text, done = done, status = st)
		}
		out
	} catch (_: Exception) {
		emptyList()
	}
}
