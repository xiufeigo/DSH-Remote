package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.designsystem.DshAgentsIcon
import com.xiufeigo.dshremote.designsystem.DshApiTerminalIcon
import com.xiufeigo.dshremote.designsystem.DshAutoReviewOffIcon
import com.xiufeigo.dshremote.designsystem.DshBrowseDocIcon
import com.xiufeigo.dshremote.designsystem.DshCheckIcon
import com.xiufeigo.dshremote.designsystem.DshChecklistIcon
import com.xiufeigo.dshremote.designsystem.DshChevronUpIcon
import com.xiufeigo.dshremote.designsystem.DshEditIcon
import com.xiufeigo.dshremote.designsystem.DshGlobeIcon
import com.xiufeigo.dshremote.designsystem.DshPermissionIcon
import com.xiufeigo.dshremote.designsystem.DshSearchIcon
import com.xiufeigo.dshremote.designsystem.DshSpinningArc
import com.xiufeigo.dshremote.designsystem.DshStatusDot
import com.xiufeigo.dshremote.designsystem.DshTextShimmer
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth

private const val MAX_COLLAPSED_DIFF_PREVIEW = 16

/**
 * Official DeepSeek Harness 0.4.0-rc.1 borderless `24dp` `DisclosureRow` for tool calls/results.
 * Strips XML/exit-code noise, renders structured diffs & checklists, and links file paths to preview.
 */
@Composable
internal fun NativeToolCardView(
	message: NativeTimelineMessage,
	meta: NativeToolResultMeta? = null,
	autoReviewBadge: NativeAutoReviewBadge? = null,
	onOpenFilePreview: ((String) -> Unit)? = null,
	pluginJumpLabel: String? = null,
	onOpenPluginPanel: (() -> Unit)? = null,
	modifier: Modifier = Modifier,
) {
	val model = remember(message.id, message.toolName, message.arguments, message.text, message.status, message.resultIsError, meta) {
		parseOfficialToolDisclosure(message, meta)
	}
	val effectiveBadge = remember(autoReviewBadge, meta) {
		autoReviewBadge ?: DshDirectWireParser.synthesizeAutoReviewFallback(meta)
	}
	var expanded by remember(message.id) { mutableStateOf(model.defaultExpanded) }
	var showAllDiff by remember(message.id) { mutableStateOf(false) }
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	val hasDetails = model.cleanBody != null ||
		model.diffLines.isNotEmpty() ||
		model.todoItems.isNotEmpty() ||
		model.webSources.isNotEmpty() ||
		model.foundFiles.isNotEmpty()

	Column(modifier = modifier.fillMaxWidth()) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(min = dims.disclosureRowHeight)
				.clip(shapes.sm)
				.then(
					if (hasDetails) {
						Modifier
							.clickable { expanded = !expanded }
							.semantics { role = Role.Button }
					} else {
						Modifier
					},
				)
				.padding(horizontal = spacing.xxs, vertical = spacing.xxs),
			verticalAlignment = Alignment.CenterVertically,
		) {
			val iconTint = if (model.isError) colors.stateErrorPrimary else colors.labelTertiary
			if (expanded && hasDetails) {
				DshChevronUpIcon(colors.labelTertiary, dims.iconSm)
			} else {
				when {
					model.isSubagent -> DshAgentsIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.SHELL -> DshApiTerminalIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.READ -> DshBrowseDocIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.EDIT -> DshEditIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.SEARCH -> DshSearchIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.WEB -> DshGlobeIcon(iconTint, dims.iconSm)
					model.kind == NativeToolKind.TODO -> DshChecklistIcon(iconTint, dims.iconSm)
					else -> DshApiTerminalIcon(iconTint, dims.iconSm)
				}
			}

			Box(modifier = Modifier.width(spacing.md))

			val verbStyle = typography.secondary13(
				if (model.isError) colors.stateErrorPrimary else colors.labelTertiary,
			).copy(fontWeight = FontWeight.Normal)
			if (model.isRunning) {
				DshTextShimmer(text = model.verb, style = verbStyle, active = true)
			} else {
				BasicText(text = model.verb, style = verbStyle, maxLines = 1)
			}

			if (model.subject.isNotBlank()) {
				Box(modifier = Modifier.width(spacing.md))
				Box(
					modifier = Modifier
						.width(dims.dotSeparatorSize)
						.height(dims.dotSeparatorSize)
						.clip(CircleShape)
						.background(colors.labelCaption),
				)
				Box(modifier = Modifier.width(spacing.md))

				val canOpenFile = onOpenFilePreview != null &&
					!model.filePath.isNullOrBlank() &&
					(model.kind == NativeToolKind.READ || model.kind == NativeToolKind.EDIT)
				val subjectStyle = typography.secondary13(colors.labelTertiary).copy(fontWeight = FontWeight.Normal)
				val underlineColor = colors.labelCaption
				val linkMod = if (canOpenFile) {
					Modifier
						.clip(shapes.xs)
						.clickable { onOpenFilePreview?.invoke(model.filePath!!) }
						.drawBehind {
							val y = size.height - 1f
							drawLine(
								color = underlineColor,
								start = Offset(0f, y),
								end = Offset(size.width, y),
								strokeWidth = 1.2f,
								pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f), 0f),
							)
						}
				} else {
					Modifier
				}
				if (model.isRunning) {
					DshTextShimmer(
						text = model.subject,
						style = subjectStyle,
						active = true,
						modifier = Modifier.weight(1f, fill = false).then(linkMod),
					)
				} else {
					BasicText(
						text = model.subject,
						style = subjectStyle,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.weight(1f, fill = false).then(linkMod),
					)
				}
			} else {
				Box(modifier = Modifier.weight(1f))
			}

			if (model.addedCount > 0 || model.removedCount > 0) {
				Box(modifier = Modifier.width(spacing.sm))
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
					if (model.addedCount > 0) {
						BasicText(
							"+${model.addedCount}",
							style = typography.code11(if (expanded) colors.stateSuccessPrimary else colors.labelTertiary),
							maxLines = 1,
						)
					}
					if (model.removedCount > 0) {
						BasicText(
							"-${model.removedCount}",
							style = typography.code11(if (expanded) colors.stateErrorPrimary else colors.labelTertiary),
							maxLines = 1,
						)
					}
				}
			}

			if (effectiveBadge != null) {
				Box(modifier = Modifier.width(spacing.sm))
				val isDeniedOrFailed = effectiveBadge.outcome == "rejected" || effectiveBadge.decider == "nobody"
				val isWarning = effectiveBadge.outcome == "stopped" || (effectiveBadge.outcome == "allowed" && effectiveBadge.risk == "high")
				val badgeBg = when {
					isDeniedOrFailed -> colors.stateErrorSurface
					isWarning -> colors.stateWarningSurface
					effectiveBadge.decider == "safe-call" -> colors.transparent
					else -> colors.selectorBg
				}
				val badgeFg = when {
					isDeniedOrFailed -> colors.stateErrorPrimary
					isWarning -> colors.stateWarningPrimary
					else -> colors.labelTertiary
				}
				Row(
					modifier = Modifier
						.clip(shapes.xs)
						.background(badgeBg)
						.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
				) {
					when (effectiveBadge.decider) {
						"safe-call" -> DshPermissionIcon("read-only", badgeFg, dims.iconXs)
						"user", "nobody" -> DshAutoReviewOffIcon(badgeFg, dims.iconXs)
						else -> DshPermissionIcon("auto", badgeFg, dims.iconXs)
					}
					effectiveBadge.markLabel?.let { label ->
						BasicText(label, style = typography.micro10(badgeFg), maxLines = 1)
					}
				}
			}

			if (model.exitCode != null && model.exitCode != 0) {
				Box(modifier = Modifier.width(spacing.sm))
				Box(
					modifier = Modifier
						.clip(shapes.xs)
						.background(colors.stateErrorSurface)
						.padding(horizontal = spacing.xs, vertical = spacing.xxs),
				) {
					BasicText("退出码 ${model.exitCode}", style = typography.micro10(colors.stateErrorPrimary), maxLines = 1)
				}
			}

			if (!pluginJumpLabel.isNullOrBlank() && onOpenPluginPanel != null) {
				Box(modifier = Modifier.width(spacing.sm))
				Box(
					modifier = Modifier
						.clip(shapes.xs)
						.background(colors.stateBusinessTertiary)
						.clickable(onClick = onOpenPluginPanel)
						.padding(horizontal = spacing.sm, vertical = spacing.xxs)
						.semantics { role = Role.Button },
				) {
					BasicText(
						text = "在「$pluginJumpLabel」中打开",
						style = typography.micro10(colors.stateBusinessPrimary),
						maxLines = 1,
					)
				}
			}
		}

		if (expanded && hasDetails) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.padding(start = dims.toolCardOuterStartPad, top = spacing.xs, bottom = spacing.xs),
				verticalArrangement = Arrangement.spacedBy(spacing.xs),
			) {
				when {
					model.todoItems.isNotEmpty() -> {
						Column(
							modifier = Modifier
								.fillMaxWidth()
								.clip(shapes.md)
								.background(colors.bgLayer1)
								.border(dshHairlineWidth(), colors.borderL2, shapes.md)
								.padding(spacing.md),
							verticalArrangement = Arrangement.spacedBy(spacing.xs),
						) {
							model.todoItems.forEach { item ->
								Row(
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									when {
										item.done -> DshCheckIcon(colors.stateSuccessPrimary, dims.iconXs)
										item.status == "in_progress" -> DshSpinningArc(size = dims.iconXs, color = colors.labelPrimaryBluish)
										else -> DshStatusDot(color = colors.borderL4, size = dims.smallDotSize)
									}
									BasicText(
										text = item.text,
										style = typography.caption12(
											if (item.done) colors.labelTertiary else colors.labelPrimary,
										),
										modifier = Modifier.weight(1f),
									)
								}
							}
						}
					}
					model.diffLines.isNotEmpty() -> {
						val shown = if (showAllDiff || model.diffLines.size <= MAX_COLLAPSED_DIFF_PREVIEW) {
							model.diffLines
						} else {
							model.diffLines.take(MAX_COLLAPSED_DIFF_PREVIEW)
						}
						SelectionContainer {
							Column(
								modifier = Modifier
									.fillMaxWidth()
									.clip(shapes.md)
									.background(colors.codeBlockBg)
									.border(dshHairlineWidth(), colors.borderL2, shapes.md)
									.horizontalScroll(rememberScrollState()),
							) {
								shown.forEach { line ->
									val rowBg = when (line.prefix) {
										'+' -> colors.diffAddedBg
										'-' -> colors.stateErrorSurface
										else -> colors.transparent
									}
									val markerColor = when (line.prefix) {
										'+' -> colors.diffAddedMarker
										'-' -> colors.diffDeletedMarker
										else -> colors.transparent
									}
									Row(
										modifier = Modifier
											.fillMaxWidth()
											.height(IntrinsicSize.Min)
											.background(rowBg),
									) {
										Box(
											modifier = Modifier
												.width(dims.diffMarkerWidth)
												.fillMaxHeight()
												.background(markerColor),
										)
										BasicText(
											text = line.content,
											style = typography.code11(
												if (line.prefix == '@') colors.labelTertiary else colors.labelPrimary,
											),
											softWrap = false,
											modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xxs),
										)
									}
								}
							}
						}
						if (!showAllDiff && model.diffLines.size > MAX_COLLAPSED_DIFF_PREVIEW) {
							val rest = model.diffLines.size - MAX_COLLAPSED_DIFF_PREVIEW
							BasicText(
								text = "… 其余 $rest 行",
								style = typography.caption12(colors.labelTertiary),
								modifier = Modifier
									.clip(shapes.xs)
									.clickable { showAllDiff = true }
									.padding(vertical = spacing.xxs),
							)
						}
					}
					model.webSources.isNotEmpty() -> {
						Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
							model.webSources.forEach { src ->
								Row(
									modifier = Modifier
										.fillMaxWidth()
										.clip(shapes.sm)
										.background(colors.bgLayer1)
										.padding(horizontal = spacing.md, vertical = spacing.xs),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									DshGlobeIcon(colors.labelLink, dims.iconXs)
									BasicText(
										text = src.title?.takeIf { it.isNotBlank() } ?: src.url,
										style = typography.caption12(colors.labelLink),
										maxLines = 1,
										overflow = TextOverflow.Ellipsis,
									)
								}
							}
						}
					}
					model.foundFiles.isNotEmpty() -> {
						Column(
							modifier = Modifier
								.fillMaxWidth()
								.clip(shapes.md)
								.background(colors.codeBlockBg)
								.border(dshHairlineWidth(), colors.borderL2, shapes.md)
								.padding(spacing.sm),
							verticalArrangement = Arrangement.spacedBy(spacing.xxs),
						) {
							model.foundFiles.take(30).forEach { filePath ->
								BasicText(
									text = filePath,
									style = typography.code11(
										if (onOpenFilePreview != null) colors.labelLink else colors.labelPrimary,
									),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									modifier = if (onOpenFilePreview != null) {
										Modifier.clickable { onOpenFilePreview(filePath) }
									} else {
										Modifier
									},
								)
							}
						}
					}
					else -> {
						model.cleanBody?.let { body ->
							SelectionContainer {
								BasicText(
									text = body,
									style = typography.code11(
										if (model.isError) colors.stateErrorPrimary else colors.labelSecondary,
									),
									modifier = Modifier
										.fillMaxWidth()
										.clip(shapes.md)
										.background(if (model.isError) colors.stateErrorSurface else colors.codeBlockBg)
										.border(dshHairlineWidth(), colors.borderL2, shapes.md)
										.heightIn(max = dims.toolBadgeMaxHeight)
										.verticalScroll(rememberScrollState())
										.padding(spacing.md),
								)
							}
						}
					}
				}
			}
		}
	}
}
