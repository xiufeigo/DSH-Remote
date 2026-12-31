package top.d1studio.dshremote.nativeui

import java.util.Locale

internal data class NativeTaskMeasure(
	val done: Double = 0.0,
	val active: Double = 0.0,
	val blocked: Double = 0.0,
	val count: Int = 0,
	val completed: Int = 0,
	val status: String = "pending",
) {
	val label: String get() = String.format(Locale.US, "%.2f%%", if (status == "done") 100.0 else (done * 100).coerceAtMost(99.99))
	val statusLabel: String get() = when (status) {
		"done" -> "已完成"
		"active" -> "进行中"
		"blocked" -> "受阻"
		"paused" -> "已暂停"
		else -> "待处理"
	}
}

internal data class NativeTaskRow(val task: NativeTimelineTask, val depth: Int, val group: Boolean)

internal class NativeTaskProgress(
	val overall: NativeTaskMeasure,
	val byId: Map<String, NativeTaskMeasure>,
	val rows: List<NativeTaskRow>,
) {
	val done get() = overall.done
	val active get() = overall.active
	val blocked get() = overall.blocked
	val completed get() = overall.completed
	val count get() = overall.count
	val label get() = overall.label

	fun visibleRows(collapsed: Set<String>): List<NativeTaskRow> {
		if (collapsed.isEmpty()) return rows
		var hiddenBelow = Int.MAX_VALUE
		return rows.filter { row ->
			if (row.depth > hiddenBelow) false else {
				hiddenBelow = if (row.task.id in collapsed) row.depth else Int.MAX_VALUE
				true
			}
		}
	}
}

/** Match timeline/tasks.ts: only sibling weights are comparable. Ignore unreachable and retired branches. */
internal fun measureNativeTasks(tasks: List<NativeTimelineTask>): NativeTaskProgress {
	val children = tasks.distinctBy { it.id }.filterNot { it.status == "retired" }.groupBy { it.parent }
	val rows = mutableListOf<NativeTaskRow>()
	val values = mutableMapOf<String, NativeTaskMeasure>()
	fun weight(task: NativeTimelineTask) = task.timeShare.takeIf { it.isFinite() && it > 0 } ?: 1.0
	fun leaf(task: NativeTimelineTask): NativeTaskMeasure {
		val state = when (task.status) {
			"completed" -> "done"
			"running", "in_progress" -> "active"
			"failed" -> "blocked"
			else -> task.status
		}
		val done = if (state == "done") 1.0 else (task.doneUnits / task.totalUnits)
			.takeIf { it.isFinite() && task.totalUnits > 0 }?.coerceIn(0.0, 1.0) ?: 0.0
		return NativeTaskMeasure(
			done, if (state == "active") 1 - done else 0.0, if (state == "blocked") 1 - done else 0.0,
			1, if (state == "done") 1 else 0, state,
		)
	}
	fun visit(parent: String?, depth: Int): NativeTaskMeasure {
		val siblings = children[parent] ?: return NativeTaskMeasure()
		val maxWeight = siblings.maxOf(::weight)
		var total = 0.0
		var done = 0.0
		var active = 0.0
		var blocked = 0.0
		var count = 0
		var completed = 0
		val states = mutableSetOf<String>()
		for (task in siblings) {
			val group = task.id in children
			rows += NativeTaskRow(task, depth, group)
			val child = if (group) visit(task.id, depth + 1) else leaf(task)
			values[task.id] = child
			val w = weight(task) / maxWeight
			total += w
			done += w * child.done
			active += w * child.active
			blocked += w * child.blocked
			count += child.count
			completed += child.completed
			states += child.status
		}
		val status = when {
			count == completed -> "done"
			"active" in states -> "active"
			"blocked" in states -> "blocked"
			"paused" in states -> "paused"
			else -> "pending"
		}
		val fraction = if (status == "done") 1.0 else (done / total).coerceAtMost(.9999)
		val remainder = total - done
		val scale = if (remainder > 0) (1.0 - fraction) / remainder else 0.0
		return NativeTaskMeasure(
			fraction,
			if (remainder <= 0 && status == "active") 1 - fraction else active * scale,
			if (remainder <= 0 && status == "blocked") 1 - fraction else blocked * scale,
			count, completed, status,
		)
	}
	return NativeTaskProgress(visit(null, 0), values, rows)
}
