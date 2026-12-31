package top.d1studio.dshremote.nativeui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshMenuSectionHeader
import top.d1studio.dshremote.designsystem.DshSegmentedControl
import top.d1studio.dshremote.designsystem.DshTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Inspect the timeline's loaded messages. The native projection has no full event log.
 */
@Composable
internal fun NativeSessionInspectorPane(
	state: NativeTimelineUiState,
	onJumpToSeq: (Long) -> Unit,
	onLoadOlder: () -> Unit,
	isOpen: Boolean,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	val snapshot = state.snapshot
	var presentation by remember(snapshot?.sessionId) { mutableStateOf(0) }
	var selectedId by remember(snapshot?.sessionId) { mutableStateOf<String?>(null) }
	BackHandler(enabled = isOpen && selectedId != null) { selectedId = null }
	val rows = remember(snapshot?.messages, state.turnMetas, presentation) {
		buildInspectorRows(resolveInspectorToolStates(snapshot?.messages.orEmpty()), state.turnMetas, grouped = presentation == 1)
	}
	val selected = rows.firstOrNull { it.msg?.id == selectedId }?.msg
	// Official chat-target fallback: tool and system records reveal the nearest preceding user/Assistant record.
	val jumpSeq = selected?.let { t -> rows.lastOrNull { it.msg != null && it.msg.seq <= t.seq && it.msg.role != "tool" && it.msg.role != "system" }?.msg?.seq }
	val utc = remember { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") } }

	Column(modifier = modifier.fillMaxSize().background(colors.bgBase)) {
		Row(modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl, vertical = spacing.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
			DshSegmentedControl(
				options = listOf("消息记录", "对话分组"), selectedIndex = presentation,
				onSelect = { presentation = it; selectedId = null }, compact = true,
			)
			BasicText("${snapshot?.messages.orEmpty().size} 条", style = typography.caption12(colors.labelTertiary), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
			if (rows.isEmpty()) {
				BasicText(if (state.isLoading && snapshot == null) "加载中…" else "暂无记录", style = typography.secondary13(colors.labelTertiary), modifier = Modifier.align(Alignment.Center))
			} else {
				LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = spacing.section)) {
					if (snapshot?.hasMore == true) item(key = "__older__") {
						Box(modifier = Modifier.fillMaxWidth().padding(vertical = spacing.sm), contentAlignment = Alignment.Center) {
							DshButton(
								label = when {
									state.isLoadingHistory -> NativeStrings.loadingOlder
									state.historyError != null -> "加载失败，点击重试"
									else -> NativeStrings.loadOlder
								},
								variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, enabled = !state.isLoadingHistory, onClick = onLoadOlder,
							)
						}
					}
					items(rows, key = { it.key }) { row ->
						val msg = row.msg
						if (msg == null) {
							DshMenuSectionHeader(row.header.orEmpty(), modifier = Modifier.fillMaxWidth().padding(top = spacing.sm))
						} else {
							InspectorRecordRow(row, selected = msg.id == selectedId, grouped = presentation == 1, utc = utc) { selectedId = msg.id }
						}
					}
				}
			}
		}
		if (selected != null) {
			DshHairlineDivider(color = colors.borderL2)
			Row(modifier = Modifier.fillMaxWidth().padding(start = spacing.xl, end = spacing.md, top = spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
				BasicText("记录详情 · #${selected.seq}", style = typography.captionStrong12(colors.labelPrimary), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
				DshButton(label = "定位到对话", onClick = { jumpSeq?.let(onJumpToSeq) }, enabled = jumpSeq != null, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm)
				DshButton(label = NativeStrings.close, onClick = { selectedId = null }, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm)
			}
			Column(
				modifier = Modifier.fillMaxWidth().heightIn(max = dims.toolBadgeMaxHeight).verticalScroll(rememberScrollState())
					.padding(horizontal = spacing.xl, vertical = spacing.sm),
				verticalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				detailFields(selected, utc).forEach { (key, value) ->
					BasicText(key, style = typography.micro10(colors.labelTertiary))
					BasicText(value.ifEmpty { "（空）" }, style = typography.secondary13(colors.labelPrimary))
				}
			}
		}
	}
}

@Composable
private fun InspectorRecordRow(row: InspectorRow, selected: Boolean, grouped: Boolean, utc: SimpleDateFormat, onClick: () -> Unit) {
	val msg = row.msg ?: return
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val failed = msg.resultIsError == true || msg.status == "error"
	val meta = listOfNotNull(row.turn?.let { "第 $it 轮" }, msg.status.takeIf { it != "completed" }?.let(::statusLabel)).joinToString(" · ")
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.background(if (selected) colors.interactiveBgHoverSolid else colors.bgBase)
			.clickable(onClick = onClick)
			.padding(start = spacing.xl + DshTheme.dimensions.treeIndentStep * row.depth, end = spacing.xl, top = spacing.xs, bottom = spacing.xs),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
			BasicText("#${msg.seq}", style = typography.micro10(colors.labelTertiary), modifier = Modifier.width(DshTheme.dimensions.codeViewerLineNoWidth), maxLines = 1, overflow = TextOverflow.Ellipsis)
			BasicText(roleLabel(msg.role), style = typography.microStrong11(if (failed) colors.stateErrorPrimary else colors.labelSecondary))
			BasicText(meta, style = typography.micro10(if (failed) colors.stateErrorPrimary else colors.labelCaption), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (!grouped && msg.timestamp > 0L) BasicText(utc.format(Date(msg.timestamp)), style = typography.micro10(colors.labelCaption))
		}
		BasicText(previewOf(msg).ifEmpty { "（无文本内容）" }, style = typography.secondary13(colors.labelPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

private const val INSPECTOR_PREVIEW_LIMIT = 240
internal fun resolveInspectorToolStates(messages: List<NativeTimelineMessage>): List<NativeTimelineMessage> {
	val results = mutableMapOf<String, String>()
	val resolved = messages.toMutableList()
	for (i in messages.indices.reversed()) {
		val message = messages[i]
		val callId = message.callId?.takeIf { it.isNotBlank() } ?: continue
		if (message.role != "tool") continue
		if (message.status != "running") {
			results[callId] = if (message.resultIsError == true) "error" else message.status
		} else {
			results.remove(callId)?.let { resolved[i] = message.copy(status = it) }
		}
	}
	return resolved
}
private val inspectorWhitespace = Regex("\\s+")

/** One table position: a known Turn header (`msg == null`) or a loaded record. */
private data class InspectorRow(val key: String, val depth: Int, val turn: Int?, val header: String?, val msg: NativeTimelineMessage?)

/** Records before the first known `turn/start` stay ungrouped; missing starts are never synthesized. */
private fun buildInspectorRows(messages: List<NativeTimelineMessage>, turns: List<NativeTurnEventMeta>, grouped: Boolean): List<InspectorRow> {
	val starts = turns.sortedBy { it.seq }
	val rows = ArrayList<InspectorRow>(messages.size + starts.size)
	var index = -1
	for (msg in messages) {
		while (index + 1 < starts.size && msg.seq >= starts[index + 1].seq) {
			val start = starts[++index]
			if (grouped) rows += InspectorRow("turn:${start.seq}", 0, start.turn, "第 ${start.turn} 轮", null)
		}
		rows += InspectorRow("msg:${msg.id}", if (!grouped || index < 0) 0 else if (msg.role == "tool") 2 else 1, starts.getOrNull(index)?.turn, null, msg)
	}
	return rows
}

/** Mirrors the official bounded preview: content fields only; seq, time and type stay in their own columns. */
private fun previewOf(msg: NativeTimelineMessage): String = when (msg.role) {
	"tool" -> listOfNotNull(msg.toolName, msg.arguments?.takeIf { it.isNotBlank() }, msg.text.takeIf { it.isNotBlank() }).joinToString(" · ")
	"assistant" -> msg.text.ifBlank { msg.reasoning.orEmpty() }
	else -> msg.text
}.replace(inspectorWhitespace, " ").trim().take(INSPECTOR_PREVIEW_LIMIT)

/** Only fields the native timeline parsed; server-side truncation is surfaced on the key. */
private fun detailFields(msg: NativeTimelineMessage, utc: SimpleDateFormat): List<Pair<String, String>> = listOfNotNull(
	"id" to msg.id, "seq" to msg.seq.toString(), "role" to msg.role, "status" to msg.status,
	"time (UTC)" to if (msg.timestamp > 0L) utc.format(Date(msg.timestamp)) else "",
	(if (msg.textTruncated) "text（已截断）" else "text") to msg.text,
	msg.reasoning?.let { (if (msg.reasoningTruncated) "reasoning（已截断）" else "reasoning") to it },
	msg.toolName?.let { "toolName" to it }, msg.callId?.let { "callId" to it },
	msg.arguments?.let { (if (msg.argumentsTruncated) "arguments（已截断）" else "arguments") to it },
	msg.resultIsError?.let { "resultIsError" to it.toString() }, msg.requestId?.let { "requestId" to it },
	msg.attachments.takeIf { it.isNotEmpty() }?.let { "attachments" to it.joinToString(", ") { a -> a.name ?: a.attachmentId } },
)

private fun roleLabel(role: String) = when (role) { "user" -> "用户"; "assistant" -> "助手"; "tool" -> "工具"; else -> "系统" }
private fun statusLabel(status: String) = when (status) { "running" -> "运行中"; "interrupted" -> "已中断"; "error" -> "失败"; else -> status }
