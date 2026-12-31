package com.xiufeigo.dshremote.nativeui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.xiufeigo.dshremote.designsystem.DshAgentPresetIcon
import com.xiufeigo.dshremote.designsystem.DshAnchoredPopover
import com.xiufeigo.dshremote.designsystem.DshArrowUpIcon
import com.xiufeigo.dshremote.designsystem.DshBackIcon
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshCheckIcon
import com.xiufeigo.dshremote.designsystem.DshChecklistIcon
import com.xiufeigo.dshremote.designsystem.DshChevronDownIcon
import com.xiufeigo.dshremote.designsystem.DshChevronRightIcon
import com.xiufeigo.dshremote.designsystem.DshChevronUpIcon
import com.xiufeigo.dshremote.designsystem.DshChipButton
import com.xiufeigo.dshremote.designsystem.DshCloseIcon
import com.xiufeigo.dshremote.designsystem.DshContextRingIcon
import com.xiufeigo.dshremote.designsystem.DshDatabaseIcon
import com.xiufeigo.dshremote.designsystem.DshEditIcon
import com.xiufeigo.dshremote.designsystem.DshElevationLevel
import com.xiufeigo.dshremote.designsystem.DshFileTypeIcon
import com.xiufeigo.dshremote.designsystem.DshGaugeIcon
import com.xiufeigo.dshremote.designsystem.DshHairlineDivider
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshMenuDivider
import com.xiufeigo.dshremote.designsystem.DshMenuRow
import com.xiufeigo.dshremote.designsystem.DshMenuSectionHeader
import com.xiufeigo.dshremote.designsystem.DshMicIcon
import com.xiufeigo.dshremote.designsystem.DshModalDialog
import com.xiufeigo.dshremote.designsystem.DshPaperclipIcon
import com.xiufeigo.dshremote.designsystem.DshPermissionIcon
import com.xiufeigo.dshremote.designsystem.DshPlusIcon
import com.xiufeigo.dshremote.designsystem.DshReasoningEffortSlider
import com.xiufeigo.dshremote.designsystem.DshSearchIcon
import com.xiufeigo.dshremote.designsystem.DshSegmentedTaskProgressBar
import com.xiufeigo.dshremote.designsystem.DshSpinningArc
import com.xiufeigo.dshremote.designsystem.DshStatusDot
import com.xiufeigo.dshremote.designsystem.DshStopSquareIcon
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshSwitch
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.dshResizeViewport
import com.xiufeigo.dshremote.designsystem.DshTrashIcon
import com.xiufeigo.dshremote.designsystem.DshWarningIcon
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth
import com.xiufeigo.dshremote.glassspike.GlassMode
import java.util.Locale

private val slashCommands = listOf(
	"/model" to "切换当前会话模型与推理强度",
	"/compact" to "压缩当前会话上下文",
	"/clear" to "清理当前对话内容",
	"/plan" to "切换规划协作模式",
	"/review" to "审查当前改动与风险",
	"/init" to "初始化项目上下文规则",
)

private val offHiddenProviders = setOf("deepseek-account", "deepseek-official")

internal fun filteredModelEfforts(
	providerId: String,
	modelMeta: NativeModelCatalogModel?,
): List<NativeReasoningEffort> {
	val raw = modelMeta?.reasoningEfforts.orEmpty()
	if (raw.isEmpty()) return emptyList()
	if (providerId !in offHiddenProviders) return raw
	val defaultId = modelMeta?.defaultReasoningEffort
	return raw.filter { eff ->
		val id = eff.id.lowercase(Locale.ROOT)
		(id != "off" && id != "none") || eff.id == defaultId
	}
}

internal fun effortDisplayLabel(effort: NativeReasoningEffort): String {
	val id = effort.id.lowercase(Locale.ROOT)
	return when (id) {
		"none", "off" -> "关"
		"minimal" -> "极低"
		"low" -> "低"
		"medium", "med" -> "中"
		"high" -> "高"
		"xhigh" -> "极高"
		"max" -> "Max"
		"ultra" -> "Ultra"
		"default" -> "默认"
		else -> effort.name.ifBlank { effort.id }
	}
}

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 Composer dock:
 * Todo panel, R28 Composer card, attachment rail, `/` & `@` triggers, anchored Permission/Model popovers,
 * SINGLE 32dp circular primary action slot (never `■` + `↑` simultaneously), voice mic, and bottom telemetry bar.
 */
@Composable
internal fun NativeComposerDock(
	state: NativeTimelineUiState,
	chatFontSizeSp: Int,
	onDraftChange: (String) -> Unit,
	onSend: (mode: String) -> Unit,
	onCancel: () -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onModelSelect: (NativeModelSelection) -> Unit,
	onPermission: (String) -> Unit,
	onRefreshQuota: () -> Unit = {},
	onDangerConfirmChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onToggleControls: (String) -> Unit,
	onSearchWorkspaceFiles: (String) -> Unit,
	onApproval: (String) -> Unit,
	onQuestionOption: (String, String) -> Unit,
	onQuestionCustom: (String, String) -> Unit,
	onAnswerQuestions: () -> Unit,
	defaultBusySendBehavior: String = "queue",
	rightbarOpenProvider: () -> Boolean = { false },
	onToggleTimelineDock: () -> Unit = {},
	onReconcile: () -> Unit = {},
	onNewAttempt: () -> Unit = {},
	agentPresetRoster: NativeAgentPresetRoster? = null,
	selectedAgentPreset: String = "ptc",
	showAgentPresetSeat: Boolean = false,
	composerPresetNoticeDismissed: Boolean = false,
	onSelectAgentPreset: (String) -> Unit = {},
	onDismissComposerPresetNotice: () -> Unit = {},
	queueActions: NativeQueueActions?,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current

	var plusMenuOpen by remember { mutableStateOf(false) }
	var permissionMenuOpen by remember { mutableStateOf(false) }
	var presetSeatMenuOpen by remember { mutableStateOf(false) }
	var presetNoticeYielded by remember(state.snapshot?.sessionId) { mutableStateOf(false) }
	var modelMenuOpen by remember { mutableStateOf(false) }
	LaunchedEffect(state.draft) {
		if (state.draft.isNotEmpty() && !presetNoticeYielded) {
			presetNoticeYielded = true
		}
	}
	var modelPopoverStage by remember { mutableStateOf("effort") }
	var modelSearch by remember { mutableStateOf("") }
	var statsPopoverOpen by remember { mutableStateOf<String?>(null) }
	var todoExpanded by remember { mutableStateOf(false) }

	val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		if (result.resultCode == Activity.RESULT_OK) {
			val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
			val spoken = matches?.firstOrNull()?.trim().orEmpty()
			if (spoken.isNotEmpty()) {
				val next = if (state.draft.isBlank()) spoken else "${state.draft} $spoken"
				onDraftChange(next)
			}
		}
	}

	// Detect trailing `/` slash command or `@` file mention
	val trailingSlash = remember(state.draft) {
		val match = Regex("""(?:^|\s)(/[a-zA-Z0-9_-]*)$""").find(state.draft)
		match?.groupValues?.get(1)
	}
	val trailingMention = remember(state.draft) {
		val match = Regex("""(?:^|\s)@([^\s]*)$""").find(state.draft)
		match?.groupValues?.get(1)
	}
	LaunchedEffect(trailingMention) {
		if (!trailingMention.isNullOrBlank()) {
			onSearchWorkspaceFiles(trailingMention)
		}
	}

	val isRunning = state.sessionActivity == "running"
	val hasDraftOrAttachments = state.draft.isNotBlank() || state.attachments.isNotEmpty()
	val canWrite = state.capabilities?.sessionPrompt == true &&
		state.pendingPrompt == null &&
		!state.persistenceBlocked &&
		state.attachments.none { it.status != "ready" }

	// Permission confirmation modal (official 0.4.1-alpha.1 Auto vs Danger full-access)
	state.pendingDangerPermission?.let { pendingPerm ->
		val isAuto = pendingPerm == "auto" || pendingPerm == "auto-review"
		DshModalDialog(
			onDismissRequest = { onToggleControls("permission") },
			maxWidth = dims.modalFormWidth,
		) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
				if (isAuto) {
					DshPermissionIcon("auto", colors.stateBusinessPrimary, dims.iconLg)
				} else {
					DshWarningIcon(colors.stateWarningPrimary, dims.iconLg)
				}
				BasicText(
					text = if (isAuto) NativeStrings.confirmAutoTitle else NativeStrings.confirmFullAccessTitle,
					style = typography.heading16(colors.labelPrimary),
					modifier = Modifier.weight(1f, fill = false),
				)
				if (isAuto) {
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(colors.stateBusinessTertiary)
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					) {
						BasicText("EXP", style = typography.micro10(colors.stateBusinessPrimary))
					}
				}
			}
			Spacer(Modifier.height(spacing.md))
			BasicText(
				text = if (isAuto) NativeStrings.confirmAutoDesc else NativeStrings.confirmFullAccessDesc,
				style = typography.secondary13(colors.labelSecondary),
			)
			if (isAuto) {
				Spacer(Modifier.height(spacing.sm))
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.sm)
						.background(colors.stateWarningSurface)
						.padding(horizontal = spacing.md, vertical = spacing.sm),
				) {
					BasicText(NativeStrings.confirmAutoCost, style = typography.caption12(colors.stateWarningPrimary))
				}
			}
			Spacer(Modifier.height(spacing.md))
			val ackLabel = if (isAuto) NativeStrings.confirmAutoAck else NativeStrings.confirmFullAccessAck
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shapes.md)
					.background(colors.selectorBg)
					.clickable { onDangerConfirmChange(!state.dangerConfirmed) }
					.padding(spacing.md),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				DshSwitch(
					checked = state.dangerConfirmed,
					onCheckedChange = onDangerConfirmChange,
					contentDesc = ackLabel,
				)
				BasicText(ackLabel, style = typography.captionStrong12(colors.labelPrimary))
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { onToggleControls("permission") })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = if (isAuto) NativeStrings.confirmAutoBtn else NativeStrings.confirmFullAccessBtn,
					variant = if (isAuto) DshButtonVariant.Primary else DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					enabled = state.dangerConfirmed && !state.isChangingPermission,
					onClick = onDangerConfirm,
				)
			}
		}
	}

	Column(
		modifier = modifier
			.fillMaxWidth()
			.then(
				if (DshTheme.glassMode == GlassMode.G0) {
					Modifier.background(colors.bgBase)
				} else {
					Modifier.background(
						Brush.verticalGradient(
							0.0f to colors.transparent,
							0.10f to colors.glassHeaderFeather,
							0.20f to colors.bgBase,
							1.0f to colors.bgBase,
						),
					)
				},
			)
			.padding(start = spacing.xl, end = spacing.xl, top = spacing.sm, bottom = spacing.xs),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		Column(
			modifier = Modifier
				.widthIn(max = dims.composerCardMaxWidth)
				.fillMaxWidth(),
			verticalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			// Interactive approval or user-questions card directly above composer
			state.pendingApproval?.let { approval ->
				NativeApprovalBannerCard(
					approval = approval,
					busy = state.isAnsweringApproval,
					onDecision = onApproval,
				)
			}
			state.pendingQuestion?.let { questionReq ->
				NativeQuestionBannerCard(
					request = questionReq,
					drafts = state.questionDrafts,
					busy = state.isAnsweringQuestion,
					onToggleOption = onQuestionOption,
					onCustomChange = onQuestionCustom,
					onSubmit = onAnswerQuestions,
				)
			}

			// Inline pending-prompt reconciliation banner (replaces removed DIAGNOSTICS right tab)
			state.pendingPrompt?.let { pending ->
				DshSurfaceCard(variant = DshSurfaceCardVariant.Notice, contentPadding = spacing.md) {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						BasicText(
							text = if (pending.state == "unknown") "上次发送结果待确认，请先核对历史记录" else "消息发送中…",
							style = typography.caption12(colors.labelPrimary),
							modifier = Modifier.weight(1f),
						)
						if (pending.state == "unknown") {
							DshButton(
								label = "核对历史",
								variant = DshButtonVariant.Outline,
								size = DshButtonSize.Sm,
								enabled = !state.isReconciling,
								onClick = onReconcile,
							)
							DshButton(
								label = "重新发送",
								variant = DshButtonVariant.Danger,
								size = DshButtonSize.Sm,
								enabled = !state.isReconciling,
								onClick = onNewAttempt,
							)
						}
					}
				}
			}

			// Official Timeline TaskDock bar (36dp R12) when an active task tree exists
			val timelineProj = state.projections.timeline
			val activeTree = timelineProj?.trees?.firstOrNull { it.id == timelineProj.activeTreeId }
				?: timelineProj?.trees?.firstOrNull()
			val progress = remember(activeTree?.tasks) { measureNativeTasks(activeTree?.tasks.orEmpty()) }
			if (activeTree != null && progress.count > 0) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = dims.todoPanelHorizontalInset)
						.height(dims.taskDockHeight)
						.shadow(
							elevation = dims.elevationSoft,
							shape = shapes.md,
							ambientColor = colors.glassAmbientShadow,
							spotColor = colors.glassAmbientShadow,
						)
						.clip(shapes.md)
						.background(if (colors.isDark) colors.bgLayer2 else colors.bgBase)
						.border(dshHairlineWidth(), colors.borderL2, shapes.md)
						.clickable(onClick = onToggleTimelineDock)
						.padding(horizontal = spacing.md),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					BasicText(
						text = activeTree.title,
						style = typography.captionStrong12(colors.labelPrimary),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.widthIn(max = dims.tableCellWidth),
					)
					DshSegmentedTaskProgressBar(
						doneFraction = progress.done.toFloat(),
						activeFraction = progress.active.toFloat(),
						blockedFraction = progress.blocked.toFloat(),
						modifier = Modifier.weight(1f),
					)
					BasicText(
						text = progress.label,
						style = typography.micro11(colors.labelSecondary),
						maxLines = 1,
					)
					TaskTreeExpandGlyph(rightbarOpenProvider = rightbarOpenProvider)
				}
			}

			// Official TodoPanel (-32dp width inset = 16dp each side, R16, ⌃ collapsed / ⌄ expanded, no strikethrough)
			val todos = state.projections.todos
			if (todos.isNotEmpty()) {
				val done = todos.count { it.status == "completed" }
				val active = todos.count { it.status == "in_progress" }
				val pendingCount = (todos.size - done - active).coerceAtLeast(0)
				DshSurfaceCard(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = dims.todoPanelHorizontalInset),
					variant = DshSurfaceCardVariant.Standard,
					contentPadding = spacing.zero,
				) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clickable { todoExpanded = !todoExpanded }
							.padding(horizontal = spacing.lg, vertical = spacing.sm),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						DshChecklistIcon(colors.labelSecondary, dims.iconSm)
						BasicText(
							text = "任务",
							style = typography.captionStrong12(colors.labelPrimary),
						)
						BasicText(
							text = "$done 已完成 · $active 进行中 · $pendingCount 待处理",
							style = typography.caption12(colors.labelTertiary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f),
						)
						if (todoExpanded) DshChevronDownIcon(colors.labelTertiary, dims.iconXs)
						else DshChevronUpIcon(colors.labelTertiary, dims.iconXs)
					}
					if (todoExpanded) {
						Column(
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(max = dims.todoDockMaxHeight)
								.verticalScroll(rememberScrollState())
								.padding(start = spacing.lg, end = spacing.lg, bottom = spacing.md),
							verticalArrangement = Arrangement.spacedBy(spacing.xs),
						) {
							todos.forEach { item ->
								Row(
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									when (item.status) {
										"completed" -> DshStatusDot(color = colors.stateSuccessPrimary, size = dims.smallDotSize)
										"in_progress" -> DshStatusDot(color = colors.stateBusinessPrimary, size = dims.smallDotSize)
										else -> DshStatusDot(color = colors.borderL4, size = dims.smallDotSize)
									}
									BasicText(
										text = item.content,
										style = typography.caption12(
											if (item.status == "completed") colors.labelTertiary else colors.labelPrimary,
										),
										maxLines = 2,
										overflow = TextOverflow.Ellipsis,
									)
								}
							}
						}
					}
				}
			}

			// Official 0.4.1-alpha.1 QueueDock above Composer
			val inboxItems = state.projections.inboxItems
			if (queueActions != null && (inboxItems.isNotEmpty() || state.queueEdit != null)) {
				NativeQueueDock(
					items = inboxItems,
					isRunning = isRunning,
					busy = state.isUpdatingQueue,
					edit = state.queueEdit,
					onEdit = queueActions.edit,
					onRemove = queueActions.remove,
					onSteer = queueActions.steer,
					onResume = queueActions.resume,
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = dims.todoPanelHorizontalInset),
				)
			}

			// Official R28 Composer card with `/` & `@` popovers anchored above it
			Box(modifier = Modifier.fillMaxWidth()) {
				DshSurfaceCard(
					modifier = Modifier.fillMaxWidth(),
					variant = DshSurfaceCardVariant.Composer,
					elevation = DshElevationLevel.Soft,
					contentPadding = spacing.zero,
				) {
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.padding(top = dims.composerToolbarPad),
						verticalArrangement = Arrangement.spacedBy(dims.composerToolbarGap),
					) {
						// Attachment rail inside top of Composer
						if (state.attachments.isNotEmpty()) {
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.horizontalScroll(rememberScrollState())
									.padding(horizontal = spacing.lg),
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								state.attachments.forEach { att ->
									Box(
										modifier = Modifier
											.widthIn(max = dims.fileCardWidth)
											.heightIn(min = dims.attachmentThumbSize)
											.clip(shapes.md)
											.background(colors.bgBase)
											.border(
												dshHairlineWidth(),
												if (att.status == "error" || att.status == "unknown") colors.stateErrorPrimary else colors.borderL2,
												shapes.md,
											)
											.padding(spacing.sm),
									) {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											DshFileTypeIcon(fileName = att.name, size = dims.fileTypeIconSize)
											Column(modifier = Modifier.weight(1f, fill = false)) {
												BasicText(
													text = att.name,
													style = typography.captionStrong12(colors.labelPrimary),
													maxLines = 1,
													overflow = TextOverflow.Ellipsis,
												)
												val sub = when (att.status) {
													"uploading" -> "上传中…"
													"ready" -> formatCompactFileSize(att.bytes)
													"unknown" -> "待确认 · 点此重试"
													else -> "上传失败 · 点此重试"
												}
												BasicText(
													text = sub,
													style = typography.micro10(
														if (att.status == "error" || att.status == "unknown") colors.stateErrorPrimary else colors.labelTertiary,
													),
													modifier = if (att.status == "error" || att.status == "unknown") {
														Modifier.clickable { onRetryAttachment(att.id) }
													} else {
														Modifier
													},
												)
											}
											if (att.status != "uploading") {
												DshIconButton(
													contentDesc = "移除附件",
													onClick = { onRemoveAttachment(att.id) },
													tint = colors.labelTertiary,
													iconSize = dims.iconXs,
													containerSize = dims.attachmentRemoveBadgeSize,
												) { tint, size -> DshCloseIcon(tint, size) }
											} else {
												DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
											}
										}
									}
								}
							}
						}

						// Text input
						Box(
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(min = dims.composerDockedInputMinHeight, max = dims.composerInputMaxHeight)
								.padding(start = dims.composerTextStartPad, end = dims.composerTextEndPad, top = spacing.xs),
							contentAlignment = Alignment.CenterStart,
						) {
							if (state.draft.isEmpty()) {
								BasicText(
									text = when {
										state.capabilities?.sessionPrompt != true && state.showingCachedReadModel -> "离线快照，刷新后可继续发送"
										state.capabilities?.sessionPrompt != true -> "当前主机未开启写入"
										state.projections.plan?.active == true -> "描述你的任务以生成计划"
										else -> "发消息或创建任务, / 调用指令, @ 文件或对话"
									},
									style = typography.body14(colors.labelCaption).copy(fontSize = chatFontSizeSp.sp),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
								)
							}
							BasicTextField(
								value = state.draft,
								onValueChange = onDraftChange,
								enabled = state.capabilities?.sessionPrompt == true && state.pendingPrompt == null && !state.persistenceBlocked,
								textStyle = typography.body14(colors.labelPrimary).copy(
									fontSize = chatFontSizeSp.sp,
									lineHeight = (chatFontSizeSp + 7).sp,
								),
								cursorBrush = SolidColor(colors.stateBusinessPrimary),
								maxLines = 8,
								modifier = Modifier.fillMaxWidth(),
							)
						}

						// Bottom toolbar inside Composer (1:1 InputBar.module.css: `[+][Perm]` left, `[Model Effort][Mic][↑/■]` right)
						// Only crossing the compact breakpoint changes the toolbar content.
						var compactToolbar by remember { mutableStateOf(false) }
						val compactWidthPx = with(LocalDensity.current) { dims.composerCompactBreakpoint.roundToPx() }
						Box(
							modifier = Modifier
								.fillMaxWidth()
								.padding(
									start = dims.composerToolbarPad,
									end = dims.composerToolbarPad,
									bottom = dims.composerToolbarPad,
								)
								.onSizeChanged { compactToolbar = it.width < compactWidthPx },
						) {
							val toolbarGap = if (compactToolbar) spacing.md else dims.composerToolbarGap
							val plusEnabled = state.capabilities?.sessionPrompt == true
							val controls = state.controls
							Row(
								modifier = Modifier.fillMaxWidth(),
								verticalAlignment = Alignment.CenterVertically,
							) {
								// Left cluster (intrinsic width, NO weight)
								Box {
									Box(
										modifier = Modifier
											.alpha(if (plusEnabled) 1f else 0.5f)
											.size(dims.composerCircleSize)
											.clip(CircleShape)
											.background(colors.selectorBg)
											.clickable(enabled = plusEnabled) { plusMenuOpen = true }
											.semantics {
												role = Role.Button
												contentDescription = "添加内容"
											},
										contentAlignment = Alignment.Center,
									) {
										DshPlusIcon(color = colors.labelPrimary, size = dims.iconSm)
									}
									DshAnchoredPopover(
										expanded = plusMenuOpen,
										onDismissRequest = { plusMenuOpen = false },
										width = dims.popoverCompactWidth,
										preferAbove = true,
										offsetY = dims.popoverAboveComposerOffset,
									) {
										DshMenuRow(
											label = "上传图片或文件",
											leadingIcon = { DshPaperclipIcon(it, dims.iconSm) },
											enabled = state.capabilities?.attachmentUpload == true,
											onClick = {
												plusMenuOpen = false
												onAddAttachments()
											},
										)
										DshMenuDivider()
										slashCommands.forEach { (cmd, desc) ->
											DshMenuRow(
												label = cmd,
												subtitle = desc,
												onClick = {
													plusMenuOpen = false
													if (cmd == "/model" && state.controls != null) {
														modelSearch = ""
														modelPopoverStage = "models"
														modelMenuOpen = true
													} else {
														onDraftChange(if (state.draft.isBlank()) "$cmd " else "${state.draft} $cmd ")
													}
												},
											)
										}
									}
								}

								if (showAgentPresetSeat) {
									val presetOptions = remember(agentPresetRoster) { selectableAgentPresets(agentPresetRoster) }
									val offersBothBuiltIn = remember(presetOptions) {
										presetOptions.any { it.id == "ptc" } && presetOptions.any { it.id == "chat" }
									}
									Spacer(Modifier.width(toolbarGap))
									Box {
										DshChipButton(
											label = resolveAgentPresetLabel(selectedAgentPreset, agentPresetRoster),
											iconOnly = compactToolbar,
											labelColor = colors.labelSecondary,
											leadingIcon = { DshAgentPresetIcon(it, dims.iconSm) },
											trailingIcon = {
												if (presetSeatMenuOpen) DshChevronUpIcon(it, dims.iconXs)
												else DshChevronDownIcon(it, dims.iconXs)
											},
											onClick = { presetSeatMenuOpen = true },
										)
										DshAnchoredPopover(
											expanded = presetSeatMenuOpen,
											onDismissRequest = { presetSeatMenuOpen = false },
											width = dims.popoverWideWidth,
											preferAbove = true,
											offsetY = dims.popoverAboveComposerOffset,
										) {
											PresetPickerPopoverContent(
												options = presetOptions,
												selectedId = selectedAgentPreset,
												roster = agentPresetRoster,
												onSelect = { id ->
													presetSeatMenuOpen = false
													onDismissComposerPresetNotice()
													onSelectAgentPreset(id)
												},
											)
										}
										DshAnchoredPopover(
											expanded = !presetSeatMenuOpen && !composerPresetNoticeDismissed && !presetNoticeYielded && offersBothBuiltIn,
											onDismissRequest = { presetNoticeYielded = true },
											width = dims.popoverWideWidth,
											preferAbove = true,
											offsetY = dims.popoverAboveComposerOffset,
										) {
											Column(
												modifier = Modifier
													.fillMaxWidth()
													.clickable { presetNoticeYielded = true }
													.padding(spacing.md),
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												Row(
													modifier = Modifier.fillMaxWidth(),
													verticalAlignment = Alignment.CenterVertically,
													horizontalArrangement = Arrangement.spacedBy(spacing.xs),
												) {
													DshAgentPresetIcon(colors.stateBusinessPrimary, dims.iconSm)
													BasicText(
														text = "开始对话前可以切换模式",
														style = typography.captionStrong12(colors.labelPrimary),
														modifier = Modifier.weight(1f),
													)
													DshIconButton(
														contentDesc = "关闭",
														onClick = onDismissComposerPresetNotice,
														tint = colors.labelTertiary,
														iconSize = dims.iconXs,
														containerSize = dims.codeToolbarIconButtonSize,
													) { tint, size -> DshCloseIcon(tint, size) }
												}
												BasicText(
													text = "编写代码、撰写文档或分析数据请选择「智能体模式」。提问和联网搜索可用「聊天模式」。",
													style = typography.caption12(colors.labelSecondary),
												)
											}
										}
									}
								}

								if (controls != null) {
									Spacer(Modifier.width(toolbarGap))
									// Single-line official Permission selector chip (chevron flips when open, EXP badge on auto-review)
									val currentPerm = controls.currentPermission ?: controls.defaultPermission
									Box {
										DshChipButton(
											label = NativeStrings.permissionLabel(currentPerm),
											iconOnly = compactToolbar,
											labelColor = colors.labelSecondary,
											leadingIcon = { DshPermissionIcon(currentPerm, it, dims.iconSm) },
											trailingIcon = {
												if (permissionMenuOpen) DshChevronUpIcon(it, dims.iconXs)
												else DshChevronDownIcon(it, dims.iconXs)
											},
											enabled = state.liveConnected && !state.isChangingPermission,
											onClick = { permissionMenuOpen = true },
										)
										DshAnchoredPopover(
											expanded = permissionMenuOpen,
											onDismissRequest = { permissionMenuOpen = false },
											width = dims.popoverNarrowWidth,
											preferAbove = true,
											offsetY = dims.popoverAboveComposerOffset,
										) {
											controls.permissionOptions.forEach { opt ->
												val isAuto = opt.value == "auto" || opt.value == "auto-review" || (opt.requiresConfirmation && opt.value != "danger-full-access")
												DshMenuRow(
													label = NativeStrings.permissionLabel(opt.value),
													selected = opt.value == currentPerm,
													leadingIcon = { DshPermissionIcon(opt.value, it, dims.iconMd) },
													trailing = if (isAuto) {
														{
															Box(
																modifier = Modifier
																	.clip(shapes.xs)
																	.background(colors.stateBusinessTertiary)
																	.padding(horizontal = spacing.xs, vertical = spacing.xxs),
															) {
																BasicText("EXP", style = typography.micro10(colors.stateBusinessPrimary))
															}
														}
													} else {
														null
													},
													onClick = {
														permissionMenuOpen = false
														onPermission(opt.value)
													},
												)
											}
										}
									}
								}

								Spacer(Modifier.width(toolbarGap))

								// Right cluster (single weighted Row pinning controls flush right)
								Row(
									modifier = Modifier.weight(1f).dshResizeViewport(Alignment.End),
									horizontalArrangement = Arrangement.spacedBy(toolbarGap, Alignment.End),
									verticalAlignment = Alignment.CenterVertically,
								) {
									if (showAgentPresetSeat) {
									val presetOptions = remember(agentPresetRoster) { selectableAgentPresets(agentPresetRoster) }
									val offersBothBuiltIn = remember(presetOptions) {
										presetOptions.any { it.id == "ptc" } && presetOptions.any { it.id == "chat" }
									}
									Spacer(Modifier.width(toolbarGap))
									Box {
										DshChipButton(
											label = resolveAgentPresetLabel(selectedAgentPreset, agentPresetRoster),
											iconOnly = compactToolbar,
											labelColor = colors.labelSecondary,
											leadingIcon = { DshAgentPresetIcon(it, dims.iconSm) },
											trailingIcon = {
												if (presetSeatMenuOpen) DshChevronUpIcon(it, dims.iconXs)
												else DshChevronDownIcon(it, dims.iconXs)
											},
											onClick = { presetSeatMenuOpen = true },
										)
										DshAnchoredPopover(
											expanded = presetSeatMenuOpen,
											onDismissRequest = { presetSeatMenuOpen = false },
											width = dims.popoverWideWidth,
											preferAbove = true,
											offsetY = dims.popoverAboveComposerOffset,
										) {
											PresetPickerPopoverContent(
												options = presetOptions,
												selectedId = selectedAgentPreset,
												roster = agentPresetRoster,
												onSelect = { id ->
													presetSeatMenuOpen = false
													onDismissComposerPresetNotice()
													onSelectAgentPreset(id)
												},
											)
										}
										DshAnchoredPopover(
											expanded = !presetSeatMenuOpen && !composerPresetNoticeDismissed && !presetNoticeYielded && offersBothBuiltIn,
											onDismissRequest = { presetNoticeYielded = true },
											width = dims.popoverWideWidth,
											preferAbove = true,
											offsetY = dims.popoverAboveComposerOffset,
										) {
											Column(
												modifier = Modifier
													.fillMaxWidth()
													.clickable { presetNoticeYielded = true }
													.padding(spacing.md),
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												Row(
													modifier = Modifier.fillMaxWidth(),
													verticalAlignment = Alignment.CenterVertically,
													horizontalArrangement = Arrangement.spacedBy(spacing.xs),
												) {
													DshAgentPresetIcon(colors.stateBusinessPrimary, dims.iconSm)
													BasicText(
														text = "开始对话前可以切换模式",
														style = typography.captionStrong12(colors.labelPrimary),
														modifier = Modifier.weight(1f),
													)
													DshIconButton(
														contentDesc = "关闭",
														onClick = onDismissComposerPresetNotice,
														tint = colors.labelTertiary,
														iconSize = dims.iconXs,
														containerSize = dims.codeToolbarIconButtonSize,
													) { tint, size -> DshCloseIcon(tint, size) }
												}
												BasicText(
													text = "编写代码、撰写文档或分析数据请选择「智能体模式」。提问和联网搜索可用「聊天模式」。",
													style = typography.caption12(colors.labelSecondary),
												)
											}
										}
									}
								}

								if (controls != null) {
										NativeModelEffortControl(
											controls = controls,
											enabled = state.liveConnected,
											isChanging = state.isChangingModel,
											expanded = modelMenuOpen,
											stage = modelPopoverStage,
											searchQuery = modelSearch,
											onSearchChange = { modelSearch = it },
											onOpen = {
												modelSearch = ""
												modelPopoverStage = "effort"
												modelMenuOpen = true
											},
											onDismiss = { modelMenuOpen = false },
											onStageChange = { modelPopoverStage = it },
											onSelectModel = { next ->
												onModelSelect(next)
											},
											onCloseAfterModelPick = { modelMenuOpen = false },
											modifier = Modifier.weight(1f, fill = false),
										)
									}

									// Voice mic button
									DshIconButton(
										contentDesc = "语音输入",
										enabled = state.capabilities?.sessionPrompt == true,
										onClick = {
											val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
												putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
												putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
											}
											try {
												speechLauncher.launch(intent)
											} catch (_: ActivityNotFoundException) {
												Toast.makeText(context, "当前设备未安装语音识别服务", Toast.LENGTH_SHORT).show()
											}
										},
										tint = colors.labelSecondary,
										iconSize = dims.iconMd,
										containerSize = dims.actionIconButtonSize,
									) { tint, size -> DshMicIcon(tint, size) }

									// SINGLE 32dp circular primary action slot (brand-blue Stop when running & empty, Send otherwise)
									when {
										state.isSending && state.capabilities?.sessionCancel != true -> {
											Box(
												modifier = Modifier
													.size(dims.composerCircleSize)
													.clip(CircleShape)
													.background(colors.buttonInfoFill),
												contentAlignment = Alignment.Center,
											) {
												DshSpinningArc(size = dims.iconMd, color = colors.labelOnColor)
											}
										}
										state.isSending || (isRunning && !hasDraftOrAttachments && state.capabilities?.sessionCancel == true) -> {
											Box(
												modifier = Modifier
													.size(dims.composerCircleSize)
													.clip(CircleShape)
													.background(colors.buttonInfoFill)
													.clickable(enabled = !state.isCancelling, onClick = onCancel)
													.semantics {
														role = Role.Button
														contentDescription = NativeStrings.stopTurn
													},
												contentAlignment = Alignment.Center,
											) {
												DshStopSquareIcon(color = colors.labelOnColor, size = dims.iconMd)
											}
										}
										else -> {
											val sendEnabled = canWrite && hasDraftOrAttachments
											Box(
												modifier = Modifier
													.alpha(if (sendEnabled) 1f else 0.4f)
													.size(dims.composerCircleSize)
													.clip(CircleShape)
													.background(colors.buttonInfoFill)
													.clickable(enabled = sendEnabled) {
														onSend(if (isRunning) defaultBusySendBehavior else "queue")
													}
													.semantics {
														role = Role.Button
														contentDescription = NativeStrings.sendMessage
													},
												contentAlignment = Alignment.Center,
											) {
												DshArrowUpIcon(color = colors.labelOnColor, size = dims.iconMd)
											}
										}
									}
								}
							}
						}
					}
				}

				// `/` Slash command popover anchored above Composer
				DshAnchoredPopover(
					expanded = trailingSlash != null,
					onDismissRequest = { /* clears when user edits */ },
					width = dims.popoverCompactWidth,
					preferAbove = true,
				) {
					val needle = trailingSlash.orEmpty()
					val matches = slashCommands.filter { it.first.startsWith(needle, ignoreCase = true) }
					DshMenuSectionHeader("快捷指令")
					if (matches.isEmpty()) {
						BasicText("无匹配指令", style = typography.caption12(colors.labelTertiary), modifier = Modifier.padding(spacing.md))
					} else {
						matches.forEach { (cmd, desc) ->
							DshMenuRow(
								label = cmd,
								subtitle = desc,
								onClick = {
									if (cmd == "/model" && state.controls != null) {
										val cleared = state.draft.replace(Regex("""(/[a-zA-Z0-9_-]*)$"""), "")
										onDraftChange(cleared)
										modelSearch = ""
										modelPopoverStage = "models"
										modelMenuOpen = true
									} else {
										val updated = state.draft.replace(Regex("""(/[a-zA-Z0-9_-]*)$"""), "$cmd ")
										onDraftChange(updated)
									}
								},
							)
						}
					}
				}

				// `@` File mention popover anchored above Composer
				DshAnchoredPopover(
					expanded = !trailingMention.isNullOrBlank() && state.workspaceSearchResult != null,
					onDismissRequest = { /* clears when user edits */ },
					width = dims.popoverWideWidth,
					preferAbove = true,
				) {
					DshMenuSectionHeader("引用工作区文件")
					val matches = state.workspaceSearchResult?.matches.orEmpty().take(12)
					if (matches.isEmpty()) {
						BasicText("未找到匹配文件", style = typography.caption12(colors.labelTertiary), modifier = Modifier.padding(spacing.md))
					} else {
						matches.forEach { match ->
							DshMenuRow(
								label = match.path.substringAfterLast('/'),
								subtitle = match.path,
								leadingIcon = { DshFileTypeIcon(fileName = match.path, size = dims.iconSm, isDirectory = match.type == "directory") },
								onClick = {
									val updated = state.draft.replace(Regex("""@([^\s]*)$"""), "@${match.path} ")
									onDraftChange(updated)
								},
							)
						}
					}
				}
			}

			// Centered bottom telemetry bar (1:1 with reference Images 1 & 2)
			val stats = state.projections.sessionStats
			val usage = state.projections.tokenUsage
			val pressure = state.projections.contextPressure
			val quota = state.quotaReading?.takeUnless { it.status == "unsupported" }
			if (stats != null || usage != null || pressure != null || quota != null) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.horizontalScroll(rememberScrollState())
						.padding(start = spacing.md, end = spacing.md, top = spacing.xs),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.lg, Alignment.CenterHorizontally),
				) {
					if (stats != null && (stats.turns > 0 || stats.steps > 0)) {
						Box {
							Row(
								modifier = Modifier
									.clip(shapes.xs)
									.clickable { statsPopoverOpen = if (statsPopoverOpen == "activity") null else "activity" }
									.padding(horizontal = spacing.xs, vertical = spacing.xxs),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								DshGaugeIcon(color = colors.labelTertiary, size = dims.iconXs)
								val tps = stats.tokensPerSecond?.let { String.format(Locale.US, " · %.0f tok/s", it) }.orEmpty()
								BasicText(
									text = "${stats.turns} 轮 ${stats.steps} 步$tps",
									style = typography.micro11(colors.labelTertiary),
									maxLines = 1,
								)
							}
							DshAnchoredPopover(
								expanded = statsPopoverOpen == "activity",
								onDismissRequest = { statsPopoverOpen = null },
								width = dims.statsPopoverWidth,
								preferAbove = true,
							) {
								Column(
									modifier = Modifier.fillMaxWidth().padding(spacing.md),
									verticalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									Row(
										modifier = Modifier.fillMaxWidth(),
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.SpaceBetween,
									) {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											DshGaugeIcon(color = colors.labelPrimary, size = dims.iconSm)
											BasicText("会话统计", style = typography.secondaryStrong13(colors.labelPrimary))
										}
										BasicText("${stats.turns} 轮 ${stats.steps} 步", style = typography.secondaryStrong13(colors.labelPrimary))
									}
									DshHairlineDivider(color = colors.borderL2)
									TelemetryKvRow("模型用时", formatDurationZh(stats.llmMs))
									TelemetryKvRow("工具调用用时", formatDurationZh(stats.toolMs))
									if (stats.ttftSteps > 0) {
										TelemetryKvRow("首 token 平均（TTFT）", formatDurationZh(stats.ttftMs / stats.ttftSteps))
									}
									stats.tokensPerSecond?.let { tps ->
										TelemetryKvRow("输出速度（TPS）", String.format(Locale.US, "%.0f tok/s", tps))
									}
								}
							}
						}
					}
					if (usage != null && usage.totalTokens > 0L) {
						Box {
							Row(
								modifier = Modifier
									.clip(shapes.xs)
									.clickable { statsPopoverOpen = if (statsPopoverOpen == "usage") null else "usage" }
									.padding(horizontal = spacing.xs, vertical = spacing.xxs),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								DshDatabaseIcon(color = colors.labelTertiary, size = dims.iconXs)
								val hit = usage.cacheHitPercent?.let { " · 缓存命中 $it%" }.orEmpty()
								BasicText(
									text = "${formatCompactTokens(usage.totalTokens)} tok$hit",
									style = typography.micro11(colors.labelTertiary),
									maxLines = 1,
								)
							}
							DshAnchoredPopover(
								expanded = statsPopoverOpen == "usage",
								onDismissRequest = { statsPopoverOpen = null },
								width = dims.statsPopoverWidth,
								preferAbove = true,
							) {
								Column(
									modifier = Modifier.fillMaxWidth().padding(spacing.md),
									verticalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									Row(
										modifier = Modifier.fillMaxWidth(),
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.SpaceBetween,
									) {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											DshDatabaseIcon(color = colors.labelPrimary, size = dims.iconSm)
											BasicText("Token 用量", style = typography.secondaryStrong13(colors.labelPrimary))
										}
										BasicText("${formatExactCount(usage.totalTokens)} tok", style = typography.secondaryStrong13(colors.labelPrimary))
									}
									DshHairlineDivider(color = colors.borderL2)
									usage.cacheHitPercent?.let { hit ->
										TelemetryKvRow("缓存命中", "$hit%")
									}
									TelemetryKvRow("未缓存输入", "${formatExactCount(usage.uncachedInputTokens)} tok")
									TelemetryKvRow("缓存读取", "${formatExactCount(usage.cacheReadTokens)} tok")
									TelemetryKvRow("缓存写入", "${formatExactCount(usage.cacheWriteTokens)} tok")
									TelemetryKvRow("输出", "${formatExactCount(usage.outputTokens)} tok")
								}
							}
						}
					}
					if (pressure != null && pressure.limitTokens > 0L) {
						Box {
							Row(
								modifier = Modifier
									.clip(shapes.xs)
									.clickable { statsPopoverOpen = if (statsPopoverOpen == "context") null else "context" }
									.padding(horizontal = spacing.xs, vertical = spacing.xxs),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								DshContextRingIcon(
									percent = pressure.percent,
									color = colors.labelTertiary,
									trackColor = colors.borderL3,
									size = dims.contextRingSize,
								)
								BasicText(
									text = "${pressure.percent}%",
									style = typography.micro11(colors.labelTertiary),
									maxLines = 1,
								)
							}
							DshAnchoredPopover(
								expanded = statsPopoverOpen == "context",
								onDismissRequest = { statsPopoverOpen = null },
								width = dims.statsPopoverWidth,
								preferAbove = true,
								alignEnd = true,
							) {
								val bd = state.projections.contextBreakdown
								val sysTok = bd.firstOrNull { it.key.contains("sys", true) }?.tokens ?: (pressure.usedTokens * 12 / 100)
								val toolTok = bd.firstOrNull { it.key.contains("tool", true) }?.tokens ?: (pressure.usedTokens * 23 / 100)
								val msgTok = bd.firstOrNull { it.key.contains("msg", true) || it.key.contains("conv", true) }?.tokens
									?: (pressure.usedTokens - sysTok - toolTok).coerceAtLeast(0L)
								val denom = pressure.limitTokens.coerceAtLeast(1L).toFloat()
								Column(
									modifier = Modifier.fillMaxWidth().padding(spacing.md),
									verticalArrangement = Arrangement.spacedBy(spacing.sm),
								) {
									Row(
										modifier = Modifier.fillMaxWidth(),
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.SpaceBetween,
									) {
										BasicText("上下文已用 ${pressure.percent}%", style = typography.secondaryStrong13(colors.labelPrimary))
										BasicText(
											"~${formatCompactTokens(pressure.usedTokens)} / ${formatCompactTokens(pressure.limitTokens)}",
											style = typography.caption12(colors.labelSecondary),
										)
									}
									Row(
										modifier = Modifier
											.fillMaxWidth()
											.height(dims.contextBarHeight)
											.clip(shapes.pill)
											.background(colors.selectorBg),
									) {
										val sysW = (sysTok.toFloat() / denom).coerceIn(0f, 1f)
										val toolW = (toolTok.toFloat() / denom).coerceIn(0f, 1f - sysW)
										val msgW = (msgTok.toFloat() / denom).coerceIn(0f, 1f - sysW - toolW)
										if (sysW > 0f) Box(Modifier.weight(sysW).height(dims.contextBarHeight).background(colors.labelTertiary))
										if (toolW > 0f) Box(Modifier.weight(toolW).height(dims.contextBarHeight).background(colors.effortNormalAccent))
										if (msgW > 0f) Box(Modifier.weight(msgW).height(dims.contextBarHeight).background(colors.stateBusinessPrimary))
										val rem = (1f - sysW - toolW - msgW).coerceAtLeast(0f)
										if (rem > 0f) Spacer(Modifier.weight(rem))
									}
									TelemetryKvRow("系统提示词", "~${formatCompactTokens(sysTok)}")
									TelemetryKvRow("工具定义", "~${formatCompactTokens(toolTok)}")
									TelemetryKvRow("对话消息", "~${formatCompactTokens(msgTok)}")
								}
							}
						}
					}
					if (quota != null) {
						NativeQuotaMeterDockItem(
							reading = quota,
							expanded = statsPopoverOpen == "quota",
							isRefreshing = state.isRefreshingQuota,
							onToggle = { statsPopoverOpen = if (statsPopoverOpen == "quota") null else "quota" },
							onDismiss = { if (statsPopoverOpen == "quota") statsPopoverOpen = null },
							onRefresh = onRefreshQuota,
						)
					}
				}
			}
		}
	}
}

@Composable
private fun NativeQueueDock(
	items: List<NativeQueuedMessageItem>,
	isRunning: Boolean,
	busy: Boolean,
	edit: NativeQueueEdit?,
	onEdit: (NativeQueueEdit?) -> Unit,
	onRemove: (itemId: String) -> Unit,
	onSteer: (itemId: String) -> Unit,
	onResume: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	var expanded by remember { mutableStateOf(true) }

	DshSurfaceCard(
		modifier = modifier,
		variant = DshSurfaceCardVariant.Standard,
		contentPadding = spacing.zero,
	) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.clickable { expanded = !expanded }
				.padding(horizontal = spacing.lg, vertical = spacing.sm),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			BasicText(
				text = "${items.size} 条排队消息",
				style = typography.captionStrong12(colors.labelPrimary),
				modifier = Modifier.weight(1f),
			)
			if (!isRunning && items.isNotEmpty()) {
				DshButton(
					label = "继续发送",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
					enabled = !busy,
					onClick = onResume,
				)
			}
			if (expanded) DshChevronDownIcon(colors.labelTertiary, dims.iconXs)
			else DshChevronUpIcon(colors.labelTertiary, dims.iconXs)
		}
		if (expanded) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(max = dims.todoDockMaxHeight)
					.verticalScroll(rememberScrollState())
					.padding(start = spacing.lg, end = spacing.lg, bottom = spacing.sm),
				verticalArrangement = Arrangement.spacedBy(spacing.xs),
			) {
				if (edit != null && !edit.saving && items.none { it.id == edit.id }) {
					BasicText("消息已离队，草稿暂时无法追加。请缩短内容或稍后再试。", style = typography.caption12(colors.stateWarningPrimary))
					DshTextField(value = edit.text, onValueChange = { onEdit(edit.copy(text = it)) }, placeholder = "未保存的编辑")
					DshButton("放弃编辑", onClick = { onEdit(null) }, variant = DshButtonVariant.Ghost)
				}
				items.forEach { item ->
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clip(shapes.sm)
							.background(colors.selectorBg)
							.padding(horizontal = spacing.md, vertical = spacing.xs),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						if (edit != null && edit.id == item.id) {
							DshTextField(
								value = edit.text,
								onValueChange = { if (!busy) onEdit(edit.copy(text = it)) },
								placeholder = "编辑排队消息",
								compact = true,
								modifier = Modifier.weight(1f),
							)
							DshIconButton(
								contentDesc = "保存",
								enabled = edit.text.isNotBlank() && !busy,
								onClick = { onEdit(edit.copy(saving = true)) },
								tint = colors.stateSuccessPrimary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshCheckIcon(tint, size) }
							DshIconButton(
								contentDesc = "取消编辑",
								enabled = !busy,
								onClick = { onEdit(null) },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshCloseIcon(tint, size) }
						} else {
							BasicText(
								text = item.text.ifBlank { if (item.attachments.isNotEmpty()) "[附件]" else "排队消息" },
								style = typography.caption12(colors.labelPrimary),
								maxLines = 2,
								overflow = TextOverflow.Ellipsis,
								modifier = Modifier.weight(1f),
							)
							if (!item.hasNonText) {
								DshIconButton(
									contentDesc = "编辑排队消息",
									enabled = !busy && edit == null,
									onClick = { onEdit(NativeQueueEdit(item.id, item.text)) },
									tint = colors.labelSecondary,
									iconSize = dims.iconXs,
									containerSize = dims.codeToolbarIconButtonSize,
								) { tint, size -> DshEditIcon(tint, size) }
							}
							if (isRunning) {
								DshIconButton(
									contentDesc = "插话发送",
									enabled = !busy,
									onClick = { onSteer(item.id) },
									tint = colors.stateBusinessPrimary,
									iconSize = dims.iconXs,
									containerSize = dims.codeToolbarIconButtonSize,
								) { tint, size -> DshArrowUpIcon(tint, size) }
							}
							DshIconButton(
								contentDesc = "移除排队消息",
								enabled = !busy,
								onClick = { onRemove(item.id) },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshTrashIcon(tint, size) }
						}
					}
				}
			}
		}
	}
}

@Composable
internal fun NativeApprovalBannerCard(
	approval: NativeApprovalRequest,
	busy: Boolean,
	onDecision: (String) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	var rememberChoice by remember(approval.eventId) { mutableStateOf(false) }
	DshSurfaceCard(
		variant = DshSurfaceCardVariant.Notice,
		elevation = DshElevationLevel.Panel,
		contentPadding = spacing.lg,
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
			DshWarningIcon(colors.stateWarningPrimary, dims.iconMd)
			BasicText("等待审批", style = typography.bodyStrong14(colors.labelPrimary))
		}
		Spacer(Modifier.height(spacing.xs))
		BasicText("工具：${approval.toolName}", style = typography.secondaryStrong13(colors.labelPrimary))
		approval.reason?.takeIf { it.isNotBlank() }?.let { reason ->
			Spacer(Modifier.height(spacing.xxs))
			BasicText(reason, style = typography.caption12(colors.labelSecondary))
		}
		Spacer(Modifier.height(spacing.sm))
		Row(
			modifier = Modifier
				.clip(shapes.xs)
				.clickable { rememberChoice = !rememberChoice }
				.padding(vertical = spacing.xxs),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			DshSwitch(
				checked = rememberChoice,
				onCheckedChange = { rememberChoice = it },
				contentDesc = "记住我的选择",
			)
			BasicText("记住我的选择", style = typography.caption12(colors.labelSecondary))
		}
		Spacer(Modifier.height(spacing.md))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(
				label = NativeStrings.reject,
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				enabled = !busy,
				onClick = { onDecision("rejected") },
			)
			Spacer(Modifier.width(spacing.sm))
			DshButton(
				label = NativeStrings.allowOnce,
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = !busy,
				onClick = { onDecision("allowed-once") },
			)
		}
	}
}

@Composable
internal fun NativeQuestionBannerCard(
	request: NativeQuestionRequest,
	drafts: Map<String, NativeQuestionDraft>,
	busy: Boolean,
	onToggleOption: (String, String) -> Unit,
	onCustomChange: (String, String) -> Unit,
	onSubmit: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	var stepIdx by remember(request.eventId) { mutableIntStateOf(0) }
	val safeIdx = stepIdx.coerceIn(0, (request.questions.size - 1).coerceAtLeast(0))
	val item = request.questions[safeIdx]
	val draft = drafts[item.id] ?: NativeQuestionDraft()
	val allAnswered = request.questions.all { q ->
		val d = drafts[q.id] ?: NativeQuestionDraft()
		d.selected.isNotEmpty() || d.custom.isNotBlank()
	}

	DshSurfaceCard(
		variant = DshSurfaceCardVariant.Notice,
		elevation = DshElevationLevel.Panel,
		contentPadding = spacing.lg,
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween,
		) {
			BasicText(
				text = if (item.planReviewApprove != null) NativeStrings.planReview else NativeStrings.inputRequired,
				style = typography.bodyStrong14(colors.labelPrimary),
			)
			if (request.questions.size > 1) {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
					DshIconButton(
						contentDesc = "上一题",
						enabled = safeIdx > 0,
						onClick = { stepIdx = (safeIdx - 1).coerceAtLeast(0) },
						iconSize = dims.iconXs,
						containerSize = dims.codeToolbarIconButtonSize,
					) { tint, size -> DshChevronUpIcon(tint, size) }
					BasicText("${safeIdx + 1} / ${request.questions.size}", style = typography.microStrong11(colors.labelSecondary))
					DshIconButton(
						contentDesc = "下一题",
						enabled = safeIdx < request.questions.lastIndex,
						onClick = { stepIdx = (safeIdx + 1).coerceAtMost(request.questions.lastIndex) },
						iconSize = dims.iconXs,
						containerSize = dims.codeToolbarIconButtonSize,
					) { tint, size -> DshChevronRightIcon(tint, size) }
				}
			}
		}
		Spacer(Modifier.height(spacing.xs))
		BasicText(item.question, style = typography.body14(colors.labelPrimary))
		item.detail?.takeIf { it.isNotBlank() }?.let {
			Spacer(Modifier.height(spacing.xxs))
			BasicText(it, style = typography.caption12(colors.labelSecondary))
		}
		Spacer(Modifier.height(spacing.sm))
		item.options.forEach { opt ->
			val selected = opt.label in draft.selected
			val recommended = opt.label.contains("推荐") || opt.label.contains("Recommended", ignoreCase = true)
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(vertical = spacing.xxs)
					.clip(shapes.md)
					.background(if (selected) colors.stateBusinessTertiary else colors.bgBase)
					.border(
						dshHairlineWidth(),
						if (selected) colors.stateBusinessPrimary else colors.borderL2,
						shapes.md,
					)
					.clickable { onToggleOption(item.id, opt.label) }
					.padding(horizontal = spacing.md, vertical = spacing.sm),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				Column(modifier = Modifier.weight(1f)) {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
						BasicText(opt.label, style = typography.secondaryStrong13(colors.labelPrimary))
						if (recommended) {
							Box(
								modifier = Modifier
									.clip(shapes.xs)
									.background(colors.stateBusinessTertiary)
									.padding(horizontal = spacing.xs, vertical = spacing.xxs),
							) {
								BasicText("推荐", style = typography.micro10(colors.stateBusinessPrimary))
							}
						}
					}
					opt.description?.takeIf { it.isNotBlank() }?.let {
						BasicText(it, style = typography.micro11(colors.labelTertiary))
					}
				}
				if (selected) DshCheckIcon(colors.stateBusinessPrimary, dims.iconSm)
			}
		}
		Spacer(Modifier.height(spacing.sm))
		DshTextField(
			value = draft.custom,
			onValueChange = { onCustomChange(item.id, it) },
			placeholder = "或者输入自定义回复…",
		)
		Spacer(Modifier.height(spacing.md))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(
				label = if (busy) NativeStrings.submitting else "提交回答",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = allAnswered && !busy,
				onClick = onSubmit,
			)
		}
	}
}

@Composable
private fun TelemetryKvRow(label: String, value: String) {
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	Row(
		modifier = Modifier.fillMaxWidth(),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.SpaceBetween,
	) {
		BasicText(label, style = typography.secondary13(colors.labelSecondary))
		BasicText(value, style = typography.secondary13(colors.labelPrimary))
	}
}

/** Measure the short labels once. Crossing a stop only toggles their draw layers;
 * accessibility gets the current label, never the hidden alternatives. */
@Composable
private fun EffortPreviewLabel(
	labels: List<String>,
	current: () -> Int,
	style: TextStyle,
	lastStyle: TextStyle = style,
) {
	Box(
		modifier = Modifier.clearAndSetSemantics {
			labels.getOrNull(current())?.let { contentDescription = it }
		},
		contentAlignment = Alignment.Center,
	) {
		labels.forEachIndexed { index, text ->
			BasicText(
				text = text,
				modifier = Modifier.graphicsLayer { alpha = if (current() == index) 1f else 0f },
				style = if (index == labels.lastIndex) lastStyle else style,
				maxLines = 1,
			)
		}
	}
}

/**
 * Shared GPT-style adaptive model + reasoning effort control (used in Composer & Hero).
 * Stage `"effort"`: effort title, model switcher and adaptive slider.
 * Stage `"models"` (Image 4): Inline search + pill-tinted group headers + clean single-line model rows + checkmark.
 */
@Composable
internal fun NativeModelEffortControl(
	controls: NativeSessionControls,
	overrideSelection: () -> NativeModelSelection? = { null },
	enabled: Boolean,
	isChanging: Boolean,
	expanded: Boolean,
	stage: String,
	searchQuery: String,
	onSearchChange: (String) -> Unit,
	onOpen: () -> Unit,
	onDismiss: () -> Unit,
	onStageChange: (String) -> Unit,
	onSelectModel: (NativeModelSelection) -> Unit,
	onCloseAfterModelPick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	// Only a provider/model change should recompose the popover anchor. Read the
	// effort independently inside the chip label and the popover content.
	val selection = { overrideSelection() ?: controls.effectiveModel }
	val effModel by remember(selection) {
		derivedStateOf { selection().copy(reasoningEffort = null) }
	}
	val selectedModelMeta = remember(controls, effModel) {
		controls.modelGroups
			.firstOrNull { it.id == effModel.provider }
			?.models
			?.firstOrNull { it.id == effModel.model }
	}
	val modelDisplayName = selectedModelMeta?.name ?: effModel.model
	val efforts = remember(effModel.provider, selectedModelMeta) {
		filteredModelEfforts(effModel.provider, selectedModelMeta)
	}
	val labels = remember(efforts) { efforts.map(::effortDisplayLabel) }
	val activeEffortId by remember(selection, selectedModelMeta) {
		derivedStateOf { selection().reasoningEffort ?: selectedModelMeta?.defaultReasoningEffort }
	}
	val activeEffortIdx by remember(efforts, selection, selectedModelMeta) {
		derivedStateOf { efforts.indexOfFirst { it.id == activeEffortId } }
	}
	val currentLabel = {
		labels.getOrNull(activeEffortIdx) ?: activeEffortId?.takeIf { it.isNotBlank() }?.let(::effortLabelZh)
	}

	Box(modifier = modifier) {
		DshChipButton(
			label = modelDisplayName,
			secondaryContent = {
				val normal = typography.secondary13(colors.labelTertiary)
				if (labels.size >= 2 && labels.all { it.length <= 5 } && activeEffortIdx >= 0) {
					EffortPreviewLabel(labels, { activeEffortIdx }, normal, typography.secondary13(colors.effortUltraAccent))
				} else {
					currentLabel()?.let { BasicText(it, style = normal, maxLines = 1) }
				}
			},
			shape = shapes.pill,
			trailingIcon = {
				if (isChanging) DshSpinningArc(size = dims.iconXs, color = colors.labelTertiary)
				else if (expanded) DshChevronUpIcon(it, dims.iconXs)
				else DshChevronDownIcon(it, dims.iconXs)
			},
			enabled = enabled && !isChanging,
			active = expanded,
			onClick = onOpen,
		)
		DshAnchoredPopover(
			expanded = expanded,
			onDismissRequest = onDismiss,
			width = if (stage == "models") dims.modelListPopoverWidth else dims.effortPopoverWidth,
			preferAbove = true,
			alignEnd = true,
			offsetY = spacing.md,
		) {
			if (stage == "effort") {
				var dragPreviewIdx by remember(efforts) { mutableStateOf<Int?>(null) }
				// Keep the requested stop until the live session confirms or rejects it.
				var requestedIdx by remember(effModel, efforts, activeEffortId) { mutableStateOf<Int?>(null) }
				val selectedIdx = requestedIdx?.takeIf { isChanging } ?: activeEffortIdx
				val displayIdx = { dragPreviewIdx ?: selectedIdx }
				val hasSlider = activeEffortIdx >= 0 && efforts.size >= 2
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = spacing.lg, vertical = spacing.md),
					horizontalAlignment = Alignment.CenterHorizontally,
					verticalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					Column(
						modifier = Modifier.fillMaxWidth(),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(spacing.xxs),
					) {
						if (hasSlider) {
							EffortPreviewLabel(
								labels = labels,
								current = displayIdx,
								style = typography.heading16(colors.effortNormalAccent),
								lastStyle = typography.heading16(colors.effortUltraAccent),
							)
						} else {
							BasicText(currentLabel() ?: "默认", style = typography.heading16(colors.effortNormalAccent), maxLines = 1)
						}
						Row(
							modifier = Modifier
								.clip(shapes.xs)
								.clickable { onStageChange("models") }
								.padding(horizontal = spacing.xs, vertical = spacing.xxs),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
						) {
							BasicText(
								text = modelDisplayName,
								style = typography.secondary13(colors.labelSecondary),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
							)
							DshChevronRightIcon(color = colors.labelTertiary, size = dims.iconXs)
						}
					}
					if (hasSlider) {
						EffortPreviewLabel(
							labels = listOf("拖动调节推理强度", "使用额度消耗更快"),
							current = { if (displayIdx() == efforts.lastIndex) 1 else 0 },
							style = typography.caption12(colors.labelTertiary),
						)
					}
					if (activeEffortIdx == -1 && efforts.isNotEmpty()) {
						efforts.forEach { effort ->
							DshButton(effortDisplayLabel(effort), enabled = !isChanging, variant = DshButtonVariant.Ghost,
								onClick = { onSelectModel(effModel.copy(reasoningEffort = effort.id)) })
						}
					} else if (efforts.size >= 2) {
						DshReasoningEffortSlider(
							stopCount = efforts.size,
							selectedIndex = selectedIdx,
							enabled = enabled && !isChanging,
							isUltraMax = selectedIdx == efforts.lastIndex,
							onPreviewIndexChange = { dragPreviewIdx = it },
							onSelectIndex = { idx ->
								val targetEffort = efforts.getOrNull(idx) ?: return@DshReasoningEffortSlider
								if (idx == activeEffortIdx) return@DshReasoningEffortSlider
								requestedIdx = idx
								onSelectModel(effModel.copy(reasoningEffort = targetEffort.id))
							},
							modifier = Modifier.padding(top = spacing.xxs, bottom = spacing.xxs),
						)
					} else {
						BasicText(
							text = "当前模型为固定推理档位，点击上方模型名可切换",
							style = typography.caption12(colors.labelTertiary),
							modifier = Modifier.padding(vertical = spacing.xs),
						)
					}
				}
			} else {
				// Stage "models" (Image 4: inline search + pill group headers + single-line rows + checkmark)
				Column(modifier = Modifier.fillMaxWidth()) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.heightIn(min = dims.menuRowHeight)
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						DshIconButton(
							contentDesc = "返回推理强度",
							onClick = { onStageChange("effort") },
							tint = colors.labelSecondary,
							iconSize = dims.iconSm,
							containerSize = dims.actionIconButtonSize,
						) { tint, size -> DshBackIcon(tint, size) }
						BasicTextField(
							value = searchQuery,
							onValueChange = onSearchChange,
							singleLine = true,
							textStyle = typography.secondary13(colors.labelPrimary),
							cursorBrush = SolidColor(colors.stateBusinessPrimary),
							modifier = Modifier
								.weight(1f)
								.padding(vertical = spacing.xs)
								.semantics { contentDescription = NativeStrings.searchModelsPlaceholder },
							decorationBox = { innerTextField ->
								Box(
									modifier = Modifier.fillMaxWidth(),
									contentAlignment = Alignment.CenterStart,
								) {
									if (searchQuery.isEmpty()) {
										BasicText(
											text = NativeStrings.searchModelsPlaceholder,
											style = typography.secondary13(colors.labelCaption),
											maxLines = 1,
											overflow = TextOverflow.Ellipsis,
										)
									}
									innerTextField()
								}
							},
						)
						if (searchQuery.isNotEmpty()) {
							DshIconButton(
								contentDesc = "清空搜索",
								onClick = { onSearchChange("") },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshCloseIcon(tint, size) }
						}
					}
					val needle = searchQuery.trim()
					val modelRows = remember(controls.modelGroups, needle, effModel) {
						buildList {
							controls.modelGroups.forEach { group ->
								val matching = group.models.filter {
									needle.isEmpty() ||
										it.name.contains(needle, ignoreCase = true) ||
										it.id.contains(needle, ignoreCase = true) ||
										group.name.contains(needle, ignoreCase = true)
								}
								if (matching.isNotEmpty()) {
									add(ModelListRow.Header(group.id, group.name))
									matching.forEach { m ->
										add(
											ModelListRow.Item(
												group = group,
												model = m,
												selected = group.id == effModel.provider && m.id == effModel.model,
											),
										)
									}
								}
							}
						}
					}
					val selectedFlatIdx = remember(modelRows) {
						modelRows.indexOfFirst { it is ModelListRow.Item && it.selected }
					}
					val listState = rememberLazyListState()
					LaunchedEffect(expanded, stage, needle, selectedFlatIdx) {
						if (expanded && stage == "models" && needle.isEmpty() && selectedFlatIdx >= 0) {
							listState.scrollToItem((selectedFlatIdx - 2).coerceAtLeast(0))
						}
					}
					if (modelRows.isEmpty()) {
						BasicText(
							text = NativeStrings.noMatchingModels,
							style = typography.caption12(colors.labelTertiary),
							modifier = Modifier.padding(spacing.md),
						)
					} else {
						LazyColumn(
							state = listState,
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(max = dims.modelListMaxHeight),
							contentPadding = PaddingValues(bottom = spacing.sm),
						) {
							itemsIndexed(modelRows, key = { idx, row ->
								when (row) {
									is ModelListRow.Header -> "h_${row.id}_$idx"
									is ModelListRow.Item -> "m_${row.group.id}_${row.model.id}_$idx"
								}
							}) { _, row ->
								when (row) {
									is ModelListRow.Header -> {
										BasicText(
											text = row.name,
											style = typography.captionStrong12(colors.labelTertiary),
											maxLines = 1,
											overflow = TextOverflow.Ellipsis,
											modifier = Modifier
												.fillMaxWidth()
												.padding(
													start = spacing.md,
													end = spacing.md,
													top = spacing.sm,
													bottom = spacing.xs,
												),
										)
									}
									is ModelListRow.Item -> {
										val nextEffort = remember(row.group.id, row.model, activeEffortId) {
											val avail = filteredModelEfforts(row.group.id, row.model)
											avail.firstOrNull { it.id == activeEffortId }?.id ?: row.model.defaultReasoningEffort
										}
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.heightIn(min = dims.menuRowHeight)
												.padding(horizontal = spacing.xs)
												.clip(shapes.sm)
												.background(if (row.selected) colors.interactiveBgHover else colors.transparent)
												.clickable(enabled = !isChanging) {
													onSelectModel(
														NativeModelSelection(
															provider = row.group.id,
															model = row.model.id,
															reasoningEffort = nextEffort,
														),
													)
													onCloseAfterModelPick()
												}
												.padding(horizontal = spacing.md, vertical = spacing.xs + spacing.xxs),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											BasicText(
												text = row.model.name,
												style = typography.secondary13(colors.labelPrimary),
												maxLines = 1,
												overflow = TextOverflow.Ellipsis,
												modifier = Modifier.weight(1f),
											)
											if (row.selected) {
												DshCheckIcon(color = colors.labelPrimary, size = dims.iconSm)
											}
										}
									}
								}
							}
						}
					}
				}
			}
		}
	}
}

private sealed interface ModelListRow {
	data class Header(val id: String, val name: String) : ModelListRow
	data class Item(val group: NativeModelCatalogGroup, val model: NativeModelCatalogModel, val selected: Boolean) : ModelListRow
}

@Composable
private fun TaskTreeExpandGlyph(rightbarOpenProvider: () -> Boolean) {
	BasicText(
		text = if (rightbarOpenProvider()) "↙" else "↗",
		style = DshTheme.typography.captionStrong12(DshTheme.colors.labelTertiary),
	)
}

private fun effortLabelZh(id: String): String = effortDisplayLabel(NativeReasoningEffort(id, id))
