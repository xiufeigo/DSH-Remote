package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth

internal data class TurnPreview(val user: NativeTimelineMessage, val reply: String?)

// Chronological render indices; reversed lazy row 0 is the permanent tail spacer.
internal fun activeChatTurn(turns: List<Int>, itemCount: Int, topRow: Int): Int {
	val match = turns.binarySearch(itemCount - topRow)
	return if (match >= 0) match else (-match - 2).coerceAtLeast(0)
}

/** Draw and hit-test the same centered scale, including histories taller than the viewport. */
internal class TurnScale(val count: Int, height: Float, maxPitch: Float) {
	val pitch = min(maxPitch, height / count)
	private val first = (height - pitch * (count - 1)) / 2f
	fun y(index: Int) = first + pitch * index
	fun index(y: Float) = if (pitch > 0f) ((y - first) / pitch).roundToInt().coerceIn(0, count - 1) else 0
}

@Composable
internal fun NativeTurnNavigator(
	listState: LazyListState,
	turnIndices: List<Int>,
	itemCount: Int,
	preview: (Int) -> TurnPreview,
	onJump: (Int) -> Unit,
	modifier: Modifier = Modifier,
) {
	val dims = DshTheme.dimensions
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val count = turnIndices.size
	val active by remember(listState, turnIndices, itemCount) {
		derivedStateOf {
			if (!listState.canScrollBackward) return@derivedStateOf count - 1
			val info = listState.layoutInfo
			val height = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
			val row = info.visibleItemsInfo.lastOrNull { it.offset < height }?.index ?: 0
			activeChatTurn(turnIndices, itemCount, row)
		}
	}
	var selected by remember(listState, count) { mutableIntStateOf(-1) }
	val jump by rememberUpdatedState(onJump)
	val pitch = dims.turnNavDotPitch
	Box(modifier = modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
		Canvas(
			modifier = Modifier
				.width(dims.turnNavRailWidth)
				.height(pitch * count + spacing.xl)
				.semantics {
					contentDescription = "对话轮次，第 ${active + 1} 轮，共 $count 轮"
					progressBarRangeInfo = ProgressBarRangeInfo(active + 1f, 1f..count.toFloat(), count - 2)
					setProgress {
						jump((it.roundToInt() - 1).coerceIn(0, count - 1))
						true
					}
				}
				.pointerInput(listState, count, pitch) {
					awaitPointerEventScope {
						while (true) {
							val event = awaitPointerEvent()
							when (event.type) {
								PointerEventType.Exit -> selected = -1
								PointerEventType.Enter, PointerEventType.Move -> {
									val change = event.changes.firstOrNull() ?: continue
									if (!change.pressed) selected = TurnScale(count, size.height.toFloat(), pitch.toPx()).index(change.position.y)
								}
							}
						}
					}
				}
				.pointerInput(listState, count, pitch) {
					awaitEachGesture {
						val down = awaitFirstDown()
						val scale = TurnScale(count, size.height.toFloat(), pitch.toPx())
						down.consume()
						selected = scale.index(down.position.y)
						try {
							while (true) {
								val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
								if (change.isConsumed) break
								val p = change.position
								val slop = viewConfiguration.touchSlop
								selected = if (p.x in -slop..(size.width + slop) && p.y in -slop..(size.height + slop)) {
									scale.index(p.y)
								} else -1
								change.consume()
								if (!change.pressed) {
									if (selected >= 0) jump(selected)
									break
								}
							}
						} finally {
							selected = -1
						}
					}
				},
		) {
			val scale = TurnScale(count, size.height, pitch.toPx())
			val radius = dims.turnNavDotDiameter.toPx() / 2f
			val idle = colors.labelPrimary.copy(alpha = if (selected >= 0) 0.23f else 0.13f)
			val x = center.x
			// Sample only when dots would overlap. Active and inspected turns are always drawn.
			val slots = min(count, (size.height / (radius * 2.5f)).toInt().coerceAtLeast(2))
			repeat(slots) { slot ->
				val i = (slot.toFloat() * (count - 1) / (slots - 1)).roundToInt()
				drawCircle(idle, radius, Offset(x, scale.y(i)))
			}
			drawCircle(colors.labelPrimary, radius, Offset(x, scale.y(active)))
			if (selected >= 0 && selected != active) {
				drawCircle(colors.labelSecondary, radius * 1.25f, Offset(x, scale.y(selected)))
			}
		}
		if (selected >= 0) {
			val turn = selected
			TurnPreviewCard(
				preview(turn), turn, count,
				modifier = Modifier
					.padding(start = dims.turnNavRailWidth + spacing.lg, end = spacing.lg)
					.layout { measurable, constraints ->
						val card = measurable.measure(constraints)
						val height = constraints.maxHeight
						val y = TurnScale(count, height.toFloat(), pitch.toPx()).y(turn)
						layout(card.width, height) {
							card.placeRelative(0, (y - card.height / 2).roundToInt().coerceIn(0, height - card.height))
						}
					}
					.width(dims.turnNavPreviewWidth),
			)
		}
	}
}

@Composable
private fun TurnPreviewCard(preview: TurnPreview, turn: Int, count: Int, modifier: Modifier) {
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	val spacing = DshTheme.spacing
	val shape = DshTheme.shapes.lg
	val user = preview.user
	val title = remember(user) {
		val attachments = user.attachments.size
		val suffix = if (attachments > 0) "（$attachments 个附件）" else ""
		(user.text.take(320).trim() + suffix).ifEmpty { "第 ${turn + 1} 轮" }
	}
	val reply = remember(preview.reply) { stripMarkdownForPreview(preview.reply.orEmpty().take(480)) }
	val timestamp = remember(user.timestamp) {
		if (user.timestamp > 0) SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(user.timestamp)) else ""
	}
	Column(
		modifier = modifier
			.shadow(DshTheme.dimensions.elevationPanel, shape)
			.background(colors.bgBase, shape)
			.border(dshHairlineWidth(), colors.borderL2, shape)
			.padding(spacing.lg),
		verticalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		BasicText(title, style = typography.heading16(colors.labelPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
		if (reply.isNotBlank()) {
			BasicText(reply, style = typography.body14(colors.labelSecondary), maxLines = 3, overflow = TextOverflow.Ellipsis)
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
			BasicText("${turn + 1}/$count", style = typography.caption12(colors.labelTertiary))
			BasicText(timestamp, style = typography.caption12(colors.labelTertiary), maxLines = 1)
		}
	}
}
