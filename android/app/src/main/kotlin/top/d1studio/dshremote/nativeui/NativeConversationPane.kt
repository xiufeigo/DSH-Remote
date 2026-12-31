package top.d1studio.dshremote.nativeui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import top.d1studio.dshremote.designsystem.DshAgentPresetIcon
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshArrowUpIcon
import top.d1studio.dshremote.designsystem.DshBranchIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshCheckIcon
import top.d1studio.dshremote.designsystem.DshChevronDownIcon
import top.d1studio.dshremote.designsystem.DshChevronUpIcon
import top.d1studio.dshremote.designsystem.DshChipButton
import top.d1studio.dshremote.designsystem.DshCollapsedSidebarLeadingControls
import top.d1studio.dshremote.designsystem.DshCopyIcon
import top.d1studio.dshremote.designsystem.DshDatabaseIcon
import top.d1studio.dshremote.designsystem.DshEditIcon
import top.d1studio.dshremote.designsystem.DshElevationLevel
import top.d1studio.dshremote.designsystem.DshFilesDrawerIcon
import top.d1studio.dshremote.designsystem.DshFloatingScrollToBottomButton
import top.d1studio.dshremote.designsystem.DshFolderIcon
import top.d1studio.dshremote.designsystem.DshFolderOpenIcon
import top.d1studio.dshremote.designsystem.DshGlassContainer
import top.d1studio.dshremote.designsystem.DshGlobeIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshMenuDivider
import top.d1studio.dshremote.designsystem.DshMenuRow
import top.d1studio.dshremote.designsystem.DshMenuSectionHeader
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshMoreIcon
import top.d1studio.dshremote.designsystem.DshPermissionIcon
import top.d1studio.dshremote.designsystem.DshPluginPinwheelIcon
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshPreviewBadge
import top.d1studio.dshremote.designsystem.DshRefreshIcon
import top.d1studio.dshremote.designsystem.DshRunningWhaleTail
import top.d1studio.dshremote.designsystem.DshSidebarToggleIcon
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshUnderlineTabItem
import top.d1studio.dshremote.designsystem.dshPinToLiveEndEdge
import top.d1studio.dshremote.designsystem.dshPinToLiveStartEdge
import top.d1studio.dshremote.designsystem.dshResizeViewport
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshSwitch
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTextShimmer
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshThinkIcon
import top.d1studio.dshremote.designsystem.DshThumbsDownIcon
import top.d1studio.dshremote.designsystem.DshThumbsUpIcon
import top.d1studio.dshremote.designsystem.DshToast
import top.d1studio.dshremote.designsystem.DshWarningIcon
import top.d1studio.dshremote.designsystem.DshWhaleLogo
import top.d1studio.dshremote.designsystem.LocalDshGlassBackdrop
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import top.d1studio.dshremote.glassspike.GlassMode
import top.d1studio.dshremote.glassspike.glassBackdropSource
import top.d1studio.dshremote.glassspike.rememberGlassBackdropState

internal enum class NativeConversationTab(val label: String) {
	CHAT("对话"),
	TRAJECTORY("轨迹"),
	STATS("统计"),
}

internal sealed interface ChatRenderItem {
	val key: String
	data class UserBubble(val msg: NativeTimelineMessage, val turnIndex: Int) : ChatRenderItem {
		override val key: String = "u_${msg.id}"
	}
	data class TurnProcess(
		val id: String,
		val reasoning: String?,
		val timeline: List<NativeTimelineMessage>,
		val steps: List<NativeTimelineMessage>,
		val tools: List<NativeTimelineMessage>,
		val durationMs: Long?,
		val running: Boolean,
		val hasError: Boolean,
		val hasFinalAnswer: Boolean,
		val turnStatus: String = "completed",
	) : ChatRenderItem {
		override val key: String = "p_$id"
	}
	data class AssistantReply(
		val msg: NativeTimelineMessage,
		val turnMeta: NativeTurnEventMeta? = null,
	) : ChatRenderItem {
		override val key: String = "a_${msg.id}"
	}
	data class SystemNotice(val msg: NativeTimelineMessage) : ChatRenderItem {
		override val key: String = "s_${msg.id}"
	}
	data class TurnErrorBanner(val meta: NativeTurnEventMeta) : ChatRenderItem {
		override val key: String = "err_${meta.turn}_${meta.seq}"
	}
	data class StreamingBubble(val draft: NativeStreamingDraft) : ChatRenderItem {
		override val key: String = "stream_${draft.attemptId}"
	}
	data class RunningTail(val startedAtMs: Long?) : ChatRenderItem {
		override val key: String = "__running_tail__"
	}
}

private val heroSlashCommands = listOf(
	"/compact" to "压缩当前会话上下文",
	"/clear" to "清理当前对话内容",
	"/plan" to "切换规划协作模式",
	"/review" to "审查当前改动与风险",
	"/init" to "初始化项目上下文规则",
)

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 New Session Hero screen.
 */
@Composable
internal fun NativeHeroPane(
	state: NativeSessionsUiState,
	showSidebarToggle: Boolean,
	onToggleSidebar: () -> Unit,
	onNewSession: (() -> Unit)? = null,
	observeSidebarCollapse: Boolean = false,
	onOpenDirectoryPicker: () -> Unit,
	onHeroSend: (cwd: String, workspaceId: String?, agentPreset: String?, text: String) -> Unit,
	heroModelSelection: () -> NativeModelSelection? = { null },
	onHeroModelSelect: (NativeModelSelection) -> Unit = {},
	onHeroPermissionSelect: (String) -> Unit = {},
	onOpenWebView: () -> Unit,
	rightbarOpen: Boolean = false,
	onToggleRightbar: (() -> Unit)? = null,
	defaultAgentPreset: String = "standard",
	seedDraft: String? = null,
	seedPreset: String? = null,
	onConsumeSeed: () -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val heroBackdrop = rememberGlassBackdropState()

	val groups = remember(state.sessions, state.workspaceState) {
		groupNativeSessionsWithWorkspaces(
			sessions = state.sessions,
			workspaceState = state.workspaceState,
			archiveFilter = NativeSessionArchiveFilter.ACTIVE,
			includeEmptyWorkspaces = true,
		)
	}
	var selectedWorkspaceKey by remember { mutableStateOf<String?>(null) }
	val activeWorkspace = remember(groups, selectedWorkspaceKey, state.createCwd) {
		groups.firstOrNull { it.workspaceKey == selectedWorkspaceKey }
			?: if (state.createCwd.isNotBlank()) null else groups.firstOrNull { it.workspacePath != null }
	}
	val effectiveCwd = state.createCwd.ifBlank { activeWorkspace?.workspacePath.orEmpty() }
	var workspaceMenuOpen by remember { mutableStateOf(false) }
	var presetMenuOpen by remember { mutableStateOf(false) }
	var heroPlusMenuOpen by remember { mutableStateOf(false) }
	var heroPermMenuOpen by remember { mutableStateOf(false) }
	var heroModelMenuOpen by remember { mutableStateOf(false) }
	var heroModelStage by remember { mutableStateOf("effort") }
	var heroModelSearch by remember { mutableStateOf("") }
	var pendingHeroConfirmPerm by remember { mutableStateOf<String?>(null) }
	var heroConfirmAck by remember { mutableStateOf(false) }
	val presetOptions = remember(state.agentPresetRoster) { selectableAgentPresets(state.agentPresetRoster) }
	var agentPreset by remember(defaultAgentPreset) { mutableStateOf(defaultAgentPreset) }
	var draft by remember { mutableStateOf("") }
	LaunchedEffect(seedDraft, seedPreset) {
		if (!seedDraft.isNullOrBlank()) {
			draft = if (seedPreset == "cordis" && draft.isNotBlank()) "$draft\n$seedDraft" else seedDraft
			if (!seedPreset.isNullOrBlank() && presetOptions.any { it.id == seedPreset }) {
				agentPreset = seedPreset
			}
			onConsumeSeed()
		}
	}
	val hasWorkspace = effectiveCwd.isNotBlank() || activeWorkspace?.workspaceId != null

	pendingHeroConfirmPerm?.let { pendingPerm ->
		val isAuto = pendingPerm == "auto" || pendingPerm == "auto-review"
		DshModalDialog(
			onDismissRequest = { pendingHeroConfirmPerm = null },
			maxWidth = dims.modalFormWidth,
		) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
				if (isAuto) DshPermissionIcon("auto", colors.stateBusinessPrimary, dims.iconLg)
				else DshWarningIcon(colors.stateWarningPrimary, dims.iconLg)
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
					.clickable { heroConfirmAck = !heroConfirmAck }
					.padding(spacing.md),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				DshSwitch(
					checked = heroConfirmAck,
					onCheckedChange = { heroConfirmAck = it },
					contentDesc = ackLabel,
				)
				BasicText(ackLabel, style = typography.captionStrong12(colors.labelPrimary))
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { pendingHeroConfirmPerm = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = if (isAuto) NativeStrings.confirmAutoBtn else NativeStrings.confirmFullAccessBtn,
					variant = if (isAuto) DshButtonVariant.Primary else DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					enabled = heroConfirmAck,
					onClick = {
						val chosen = pendingPerm
						pendingHeroConfirmPerm = null
						onHeroPermissionSelect(chosen)
					},
				)
			}
		}
	}

	CompositionLocalProvider(LocalDshGlassBackdrop provides heroBackdrop) {
		Box(modifier = Modifier.fillMaxSize().background(colors.bgBase)) {
			// Ambient soft brand glow canvas behind Hero Liquid Glass Composer
			Box(
				modifier = Modifier
					.fillMaxSize()
					.glassBackdropSource(heroBackdrop)
					.background(colors.bgBase),
			) {
				Box(
					modifier = Modifier
						.align(Alignment.Center)
						.size(dims.heroGlowSize)
						.background(
							Brush.radialGradient(
								colors = listOf(colors.heroAmbientGlowStart, colors.heroAmbientGlowEnd, colors.transparent),
							),
							CircleShape,
						),
				)
			}

			Column(modifier = Modifier.fillMaxSize()) {
				// Official Hero top bar: hide globe, show right-sidebar ExpandButton only when closed and workspace exists.
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.topBarMinHeight - spacing.md)
						.padding(horizontal = spacing.lg),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					if (showSidebarToggle) {
						DshCollapsedSidebarLeadingControls(
							openSidebarDesc = NativeStrings.openSidebar,
							onOpenSidebar = onToggleSidebar,
							newSessionDesc = NativeStrings.newSession,
							onNewSession = onNewSession,
							observeEffectiveCollapse = observeSidebarCollapse,
							modifier = Modifier.dshPinToLiveStartEdge(),
						)
					}
					Spacer(Modifier.weight(1f))
					if (!rightbarOpen && hasWorkspace && onToggleRightbar != null) {
						DshIconButton(
							contentDesc = "打开右侧栏",
							onClick = onToggleRightbar,
							tint = colors.labelSecondary,
							modifier = Modifier.dshPinToLiveEndEdge(),
						) { tint, size -> DshFilesDrawerIcon(tint, size) }
					}
				}

				Box(
					modifier = Modifier
						.weight(1f)
						.fillMaxWidth()
						.padding(horizontal = spacing.xl),
					contentAlignment = Alignment.Center,
				) {
					Column(
						modifier = Modifier
							.widthIn(max = dims.composerCardMaxWidth)
							.fillMaxWidth(),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(spacing.lg),
					) {
						// Official Hero Greeting Row (`FishLogo` + 10dp + `探索未至之境` + 7dp + superscript monospace `预览版`)
						Row(
							verticalAlignment = Alignment.CenterVertically,
						) {
							DshWhaleLogo(size = dims.heroWhaleSize, color = colors.brandPrimary)
							Spacer(Modifier.width(dims.heroWhaleTitleGap))
							Row(verticalAlignment = Alignment.Top) {
								BasicText(
									text = NativeStrings.heroTitle,
									style = typography.hero26(colors.labelPrimary),
								)
								Spacer(Modifier.width(dims.heroTitleBadgeGap))
								DshPreviewBadge(NativeStrings.heroPreviewBadge)
							}
						}

						// Workspace & Preset selector chips above Composer
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.Start,
							verticalAlignment = Alignment.CenterVertically,
						) {
							Box {
								val wsLabel = activeWorkspace?.workspaceTitle
									?: effectiveCwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotBlank() }
									?: NativeStrings.heroSelectWorkspace
								DshChipButton(
									label = wsLabel,
									leadingTint = if (hasWorkspace) colors.labelPrimary else colors.labelSecondary,
									leadingIcon = { tint ->
										if (hasWorkspace) DshFolderOpenIcon(tint, dims.iconMd)
										else DshFolderIcon(tint, dims.iconMd)
									},
									trailingIcon = { DshChevronDownIcon(it, dims.iconXs) },
									onClick = { workspaceMenuOpen = true },
								)
								DshAnchoredPopover(
									expanded = workspaceMenuOpen,
									onDismissRequest = { workspaceMenuOpen = false },
									width = dims.popoverWideWidth,
								) {
									DshMenuSectionHeader("选择工作区")
									groups.filter { it.workspacePath != null }.forEach { g ->
										DshMenuRow(
											label = g.workspaceTitle,
											subtitle = g.pathSuffix ?: g.workspacePath,
											selected = activeWorkspace?.workspaceKey == g.workspaceKey,
											leadingIcon = { DshFolderIcon(it, dims.iconSm) },
											onClick = {
												selectedWorkspaceKey = g.workspaceKey
												workspaceMenuOpen = false
											},
										)
									}
									DshMenuDivider()
									DshMenuRow(
										label = "+ 添加工作区…",
										onClick = {
											workspaceMenuOpen = false
											onOpenDirectoryPicker()
										},
									)
								}
							}
							val showPresetChip = !(presetOptions.size == 1 && presetOptions.first().id == agentPreset)
							if (showPresetChip) {
								Spacer(Modifier.width(spacing.sm))
								Box {
									DshChipButton(
										label = resolveAgentPresetLabel(agentPreset, state.agentPresetRoster),
										leadingIcon = { DshAgentPresetIcon(it, dims.iconSm) },
										trailingIcon = { DshChevronDownIcon(it, dims.iconXs) },
										onClick = { presetMenuOpen = true },
									)
									DshAnchoredPopover(
										expanded = presetMenuOpen,
										onDismissRequest = { presetMenuOpen = false },
										width = dims.popoverWideWidth,
									) {
										PresetPickerPopoverContent(
											options = presetOptions,
											selectedId = agentPreset,
											roster = state.agentPresetRoster,
											onSelect = { id ->
												agentPreset = id
												presetMenuOpen = false
											},
										)
									}
								}
							}
						}

						// Hero R28 Composer card (matches official 0.4 InputBar.module.css 1:1)
						val dashedColor = colors.borderL4
						val dashStrokeWidth = dims.borderStandard
						val dashRadius = DshTheme.radii.xl
						DshSurfaceCard(
							modifier = Modifier
								.fillMaxWidth()
								.then(
									if (!hasWorkspace) {
										Modifier
											.drawBehind {
												drawRoundRect(
													color = dashedColor,
													cornerRadius = CornerRadius(dashRadius.toPx(), dashRadius.toPx()),
													style = Stroke(
														width = dashStrokeWidth.toPx(),
														pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
													),
												)
											}
											.clickable(onClick = onOpenDirectoryPicker)
									} else {
										Modifier
									},
								),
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
								Box(
									modifier = Modifier
										.fillMaxWidth()
										.heightIn(min = dims.heroEditorMinHeight)
										.padding(start = dims.composerTextStartPad, end = dims.composerTextEndPad, top = spacing.xs),
									contentAlignment = Alignment.TopStart,
								) {
									if (draft.isEmpty()) {
										BasicText(
											text = if (hasWorkspace) "描述你想要构建的内容, / 调用指令, @ 文件或对话" else "选择一个工作区开始",
											style = typography.body14(colors.labelCaption),
											maxLines = 2,
											overflow = TextOverflow.Ellipsis,
										)
									}
									BasicTextField(
										value = draft,
										onValueChange = { draft = it },
										enabled = hasWorkspace && !state.isCreatingSession,
										textStyle = typography.body14(colors.labelPrimary),
										cursorBrush = SolidColor(colors.stateBusinessPrimary),
										maxLines = 6,
										modifier = Modifier.fillMaxWidth(),
									)
								}
								BoxWithConstraints(
									modifier = Modifier
										.fillMaxWidth()
										.padding(
											start = dims.composerToolbarPad,
											end = dims.composerToolbarPad,
											bottom = dims.composerToolbarPad,
										),
								) {
									val compactToolbar = maxWidth < dims.composerCompactBreakpoint
									val toolbarGap = if (compactToolbar) spacing.md else dims.composerToolbarGap
									val heroControls = state.heroControls
									Row(
										modifier = Modifier.fillMaxWidth(),
										verticalAlignment = Alignment.CenterVertically,
									) {
										Box {
											Box(
												modifier = Modifier
													.size(dims.composerCircleSize)
													.clip(CircleShape)
													.background(colors.selectorBg)
													.clickable { heroPlusMenuOpen = true }
													.semantics {
														role = Role.Button
														contentDescription = "添加内容或指令"
													},
												contentAlignment = Alignment.Center,
											) {
												DshPlusIcon(color = colors.labelPrimary, size = dims.iconSm)
											}
											DshAnchoredPopover(
												expanded = heroPlusMenuOpen,
												onDismissRequest = { heroPlusMenuOpen = false },
												width = dims.popoverNarrowWidth,
												preferAbove = true,
												offsetY = dims.popoverAboveComposerOffset,
											) {
												DshMenuRow(
													label = "选择工作区目录…",
													leadingIcon = { DshFolderIcon(it, dims.iconSm) },
													onClick = {
														heroPlusMenuOpen = false
														onOpenDirectoryPicker()
													},
												)
												DshMenuDivider()
												heroSlashCommands.forEach { (cmd, desc) ->
													DshMenuRow(
														label = cmd,
														subtitle = desc,
														onClick = {
															heroPlusMenuOpen = false
															draft = if (draft.isBlank()) "$cmd " else "$draft $cmd "
														},
													)
												}
											}
										}

										if (heroControls != null) {
											Spacer(Modifier.width(toolbarGap))
											val curPerm = state.heroSelectedPermission ?: heroControls.currentPermission ?: heroControls.defaultPermission
											Box {
												DshChipButton(
													label = NativeStrings.permissionLabel(curPerm),
													iconOnly = compactToolbar,
													labelColor = colors.labelSecondary,
													leadingIcon = { DshPermissionIcon(curPerm, it, dims.iconSm) },
													trailingIcon = {
														if (heroPermMenuOpen) DshChevronUpIcon(it, dims.iconXs)
														else DshChevronDownIcon(it, dims.iconXs)
													},
													onClick = { heroPermMenuOpen = true },
												)
												DshAnchoredPopover(
													expanded = heroPermMenuOpen,
													onDismissRequest = { heroPermMenuOpen = false },
													width = dims.popoverNarrowWidth,
													preferAbove = true,
												) {
													heroControls.permissionOptions.forEach { opt ->
														val isAuto = opt.value == "auto" || opt.value == "auto-review" || (opt.requiresConfirmation && opt.value != "danger-full-access")
														DshMenuRow(
															label = NativeStrings.permissionLabel(opt.value),
															selected = opt.value == curPerm,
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
																heroPermMenuOpen = false
																if (opt.value == "auto" || opt.value == "danger-full-access" || opt.requiresConfirmation) {
																	heroConfirmAck = false
																	pendingHeroConfirmPerm = opt.value
																} else {
																	onHeroPermissionSelect(opt.value)
																}
															},
														)
													}
												}
											}
										}

										Spacer(Modifier.width(toolbarGap))

										Row(
											modifier = Modifier.weight(1f),
											horizontalArrangement = Arrangement.spacedBy(toolbarGap, Alignment.End),
											verticalAlignment = Alignment.CenterVertically,
										) {
											if (heroControls != null) {
												NativeModelEffortControl(
													controls = heroControls,
													overrideSelection = heroModelSelection,
													enabled = true,
													isChanging = false,
													expanded = heroModelMenuOpen,
													stage = heroModelStage,
													searchQuery = heroModelSearch,
													onSearchChange = { heroModelSearch = it },
													onOpen = {
														heroModelSearch = ""
														heroModelStage = "effort"
														heroModelMenuOpen = true
													},
													onDismiss = { heroModelMenuOpen = false },
													onStageChange = { heroModelStage = it },
													onSelectModel = onHeroModelSelect,
													onCloseAfterModelPick = { heroModelMenuOpen = false },
													modifier = Modifier.weight(1f, fill = false),
												)
											}

											val sendEnabled = draft.isNotBlank() && !state.isCreatingSession
											Box(
												modifier = Modifier
													.alpha(if (sendEnabled || state.isCreatingSession) 1f else 0.4f)
													.size(dims.composerCircleSize)
													.clip(CircleShape)
													.background(colors.buttonInfoFill)
													.clickable(enabled = sendEnabled) {
														if (!hasWorkspace) {
															onOpenDirectoryPicker()
														} else {
															val toSend = draft.trim()
															draft = ""
															onHeroSend(effectiveCwd, activeWorkspace?.workspaceId, agentPreset, toSend)
														}
													}
													.semantics {
														role = Role.Button
														contentDescription = NativeStrings.sendMessage
													},
												contentAlignment = Alignment.Center,
											) {
												if (state.isCreatingSession) {
													DshSpinningArc(size = dims.iconMd, color = colors.labelOnColor)
												} else {
													DshArrowUpIcon(
														color = colors.labelOnColor,
														size = dims.iconMd,
													)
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
}

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 Active Session Pane:
 * 76dp 2-row header (`对话 | 轨迹 | 统计`), in-flow non-overlapping `LazyColumn` + `ComposerDock`,
 * left-gutter `TurnNavigator`, right-aligned scroll-to-bottom button, two-level turn grouping,
 * borderless tool disclosures, and assistant feedback/branch footer.
 */
@Composable
internal fun NativeConversationPane(
	fallbackTitle: String,
	state: NativeTimelineUiState,
	appearance: NativeAppearanceSettings,
	showSidebarToggle: Boolean,
	rightbarOpenProvider: () -> Boolean,
	jumpToSeq: Long? = null,
	onJumpConsumed: () -> Unit = {},
	onToggleSidebar: () -> Unit,
	onNewSession: (() -> Unit)? = null,
	observeSidebarCollapse: Boolean = false,
	onToggleRightbar: () -> Unit,
	onOpenFilePreview: (String) -> Unit,
	onSaveDelivery: (NativeWorkspaceFileEntry) -> Unit,
	onRefresh: () -> Unit,
	onOpenWebView: () -> Unit,
	onDraftChange: (String) -> Unit,
	onSend: (mode: String) -> Unit,
	onCancel: () -> Unit,
	onLoadOlder: () -> Unit,
	onApproval: (String) -> Unit,
	onQuestionOption: (String, String) -> Unit,
	onQuestionCustom: (String, String) -> Unit,
	onAnswerQuestions: () -> Unit,
	onToggleControls: (String) -> Unit,
	onModelSelect: (NativeModelSelection) -> Unit,
	onPermission: (String) -> Unit,
	onRefreshQuota: () -> Unit = {},
	onDangerConfirmChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onSearchWorkspaceFiles: (String) -> Unit,
	onToggleFeedback: (messageId: String, rating: String) -> Unit,
	onForkSession: (atSeq: Long?) -> Unit,
	onRenameSession: (String) -> Unit,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onLoadLocalImage: (suspend (String) -> ByteArray?)? = null,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
	onToggleTimelineDock: () -> Unit = {},
	onReconcile: () -> Unit = {},
	onNewAttempt: () -> Unit = {},
	agentPresetRoster: NativeAgentPresetRoster? = null,
	onSelectAgentPreset: (String) -> Unit = {},
	composerPresetNoticeDismissed: Boolean = false,
	onDismissComposerPresetNotice: () -> Unit = {},
	onBrowsePlugins: () -> Unit = {},
	onCreatePluginDraft: (String) -> Unit = {},
	queueActions: NativeQueueActions?,
	pluginUiCatalog: NativePluginUiCatalog = NativePluginUiCatalog(),
	onOpenExtensionPanelForSession: (NativePluginSidebarPanel, String) -> Unit = { _, _ -> },
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current
	val scope = rememberCoroutineScope()

	var activeTab by remember { mutableStateOf(NativeConversationTab.CHAT) }
	LaunchedEffect(jumpToSeq) {
		if (jumpToSeq != null) activeTab = NativeConversationTab.CHAT
	}
	var headerMenuOpen by remember { mutableStateOf(false) }
	var renameOpen by remember { mutableStateOf(false) }

	val displayTitle = state.sessionTitleOverride?.takeIf { it.isNotBlank() }
		?: state.projections.title?.takeIf { it.isNotBlank() }
		?: fallbackTitle

	if (renameOpen) {
		var text by remember(displayTitle) { mutableStateOf(displayTitle) }
		DshModalDialog(onDismissRequest = { renameOpen = false }, maxWidth = dims.modalFormWidth) {
			BasicText("重命名会话", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.md))
			DshTextField(value = text, onValueChange = { text = it }, placeholder = "输入会话标题")
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { renameOpen = false })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = NativeStrings.save,
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Sm,
					enabled = text.isNotBlank(),
					onClick = {
						onRenameSession(text.trim())
						renameOpen = false
					},
				)
			}
		}
	}

	val density = LocalDensity.current
	val chatBackdrop = rememberGlassBackdropState()
	var headerHeightPx by remember { mutableIntStateOf(0) }
	var composerHeightPx by remember { mutableIntStateOf(0) }
	val headerHeightDp = with(density) { headerHeightPx.toDp() }
	val composerHeightDp = with(density) { composerHeightPx.toDp() }
	val renderItems = remember(state.snapshot?.messages, state.projections.admittingMessages, state.turnMetas, state.toolMetas, state.streamingDraft, state.sessionActivity) {
		buildChatRenderItems(
			messages = state.snapshot?.messages.orEmpty(),
			admittingMessages = state.projections.admittingMessages,
			turnMetas = state.turnMetas,
			toolMetas = state.toolMetas,
			streamingDraft = state.streamingDraft,
			sessionRunning = state.sessionActivity == "running",
		)
	}
	val listState = key(state.snapshot?.sessionId) { rememberLazyListState() }
	val userTurnIndices = remember(renderItems) {
		renderItems.mapIndexedNotNull { idx, item -> if (item is ChatRenderItem.UserBubble) idx else null }
	}
	val pluginPanelByToolName = remember(pluginUiCatalog) {
		val panelById = pluginUiCatalog.sidebarPanels.associateBy { it.panelId }
		val panelByPkg = pluginUiCatalog.sidebarPanels.associateBy { it.packageName }
		buildMap<String, NativePluginSidebarPanel> {
			pluginUiCatalog.toolViews.forEach { tv ->
				val target = tv.targetPanelId?.let { panelById[it] } ?: panelByPkg[tv.packageName]
				if (target != null) put(tv.toolName, target)
			}
		}
	}
	val sessionPluginPanel = remember(state.snapshot?.messages, pluginPanelByToolName) {
		if (pluginPanelByToolName.isEmpty()) null
		else state.snapshot?.messages.orEmpty()
			.asSequence()
			.mapNotNull { it.toolName?.let { name -> pluginPanelByToolName[name] } }
			.firstOrNull()
	}

	CompositionLocalProvider(LocalDshGlassBackdrop provides chatBackdrop) {
		Box(modifier = Modifier.fillMaxSize().background(colors.bgBase)) {
			// Full-height scrolling backdrop layer (ONLY raw scrollable content, never glass widgets!)
			// so messages visibly blur (G1) & refract (G2) behind header, floating button, and composer!
			when (activeTab) {
				NativeConversationTab.TRAJECTORY -> {
					Box(
						modifier = Modifier
							.fillMaxSize()
							.padding(top = headerHeightDp),
					) {
						NativeTrajectoryTab(state = state, onOpenFilePreview = onOpenFilePreview)
					}
				}
				NativeConversationTab.STATS -> {
					Box(
						modifier = Modifier
							.fillMaxSize()
							.padding(top = headerHeightDp),
					) {
						NativeStatsTab(state = state)
					}
				}
				NativeConversationTab.CHAT -> {
					val processExpanded = remember { mutableStateMapOf<String, Boolean>() }

					Box(
						modifier = Modifier
							.fillMaxSize()
							.glassBackdropSource(chatBackdrop)
							.background(colors.bgBase),
					) {

						LaunchedEffect(jumpToSeq, renderItems) {
							if (jumpToSeq != null) {
								val idx = renderItems.indexOfFirst { item ->
									when (item) {
										is ChatRenderItem.UserBubble -> item.msg.seq >= jumpToSeq
										is ChatRenderItem.AssistantReply -> item.msg.seq >= jumpToSeq
										else -> false
									}
								}
								if (idx >= 0) {
									listState.scrollToChatItem(renderItems.size, idx)
								}
								onJumpConsumed()
							}
						}

						Box(modifier = Modifier.fillMaxSize()) {
							when {
								state.isLoading && state.snapshot == null -> {
									Box(modifier = Modifier.fillMaxSize().padding(top = headerHeightDp, bottom = composerHeightDp), contentAlignment = Alignment.Center) {
										Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
											DshSpinningArc(color = colors.labelTertiary, size = dims.iconMd)
											BasicText(NativeStrings.loadingConversation, style = typography.secondary13(colors.labelSecondary))
										}
									}
								}
								state.errorMessage != null && state.snapshot == null -> {
									Box(modifier = Modifier.fillMaxSize().padding(top = headerHeightDp + spacing.xxl, bottom = composerHeightDp + spacing.xxl, start = spacing.xxl, end = spacing.xxl), contentAlignment = Alignment.Center) {
										DshSurfaceCard(
											modifier = Modifier.widthIn(max = dims.heroContentMaxWidth),
											variant = DshSurfaceCardVariant.Error,
											contentPadding = spacing.xl,
										) {
											BasicText(NativeStrings.conversationUnavailable, style = typography.heading16(colors.stateErrorPrimary))
											Spacer(Modifier.height(spacing.xs))
											BasicText(state.errorMessage, style = typography.body14(colors.labelPrimary))
											Spacer(Modifier.height(spacing.lg))
											DshButton(label = NativeStrings.retry, variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = onRefresh)
										}
									}
								}
								renderItems.isEmpty() -> {
									Box(modifier = Modifier.fillMaxSize().padding(top = headerHeightDp, bottom = composerHeightDp), contentAlignment = Alignment.Center) {
										Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
											DshWhaleLogo(size = dims.heroWhaleSize, color = colors.labelCaption)
											BasicText(NativeStrings.noMessagesYet, style = typography.bodyStrong14(colors.labelPrimary))
											BasicText(NativeStrings.noMessagesBody, style = typography.caption12(colors.labelTertiary))
										}
									}
								}
								else -> {
									Box(modifier = Modifier.fillMaxSize()) {
										Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
											LazyColumn(
												state = listState,
												// Keep the keyed tail at offset zero in the same measure pass
												// as text reflow, including during resize and streaming.
												reverseLayout = true,
												modifier = Modifier
													.widthIn(max = dims.chatContentMaxWidth + spacing.section * 2)
													.fillMaxSize(),
												contentPadding = PaddingValues(
													start = spacing.section,
													end = spacing.section,
													top = headerHeightDp + spacing.lg,
													bottom = composerHeightDp + spacing.lg,
												),
												verticalArrangement = Arrangement.spacedBy(spacing.lg, Alignment.Top),
											) {
										item(key = "__bottom_anchor__") {
											Spacer(Modifier.height(spacing.xxs))
										}

										items(renderItems.asReversed(), key = { it.key }, contentType = { it.javaClass }) { item ->
											when (item) {
												is ChatRenderItem.UserBubble -> {
													UserMessageBubble(
														msg = item.msg,
														chatFontSizeSp = appearance.chatFontSizeSp,
														imageEnabled = state.capabilities?.imageDownload == true,
														onLoadImage = onLoadImage,
														onSaveImage = onSaveImage,
													)
												}
												is ChatRenderItem.TurnProcess -> {
													if (!item.running) {
														val expanded = processExpanded[item.id]
															?: (item.hasError || !item.hasFinalAnswer)
														val hasProcessContent = !item.reasoning.isNullOrBlank() || item.steps.isNotEmpty() || item.tools.isNotEmpty()
														Column(modifier = Modifier.fillMaxWidth()) {
															Row(
																modifier = Modifier
																	.fillMaxWidth()
																	.heightIn(min = dims.turnProcessHeaderHeight)
																	.clip(shapes.xs)
																	.clickable(enabled = hasProcessContent) {
																		processExpanded[item.id] = !expanded
																	}
																	.padding(vertical = spacing.xs),
																verticalAlignment = Alignment.CenterVertically,
																horizontalArrangement = Arrangement.spacedBy(spacing.xs),
															) {
																when {
																	item.turnStatus == "interrupted" -> {
																		BasicText("已停止", style = typography.body14(colors.labelTertiary))
																	}
																	item.turnStatus == "error" || item.hasError && !item.hasFinalAnswer -> {
																		BasicText("处理失败", style = typography.body14(colors.labelTertiary))
																	}
																	item.durationMs != null -> {
																		BasicText("用时 ", style = typography.body14(colors.labelTertiary))
																		BasicText(
																			formatRunDurationWholeSeconds(item.durationMs),
																			style = typography.durationMono14(colors.labelTertiary),
																		)
																	}
																	else -> {
																		BasicText("已完成", style = typography.body14(colors.labelTertiary))
																	}
																}
																if (hasProcessContent) {
																	if (expanded) DshChevronUpIcon(colors.labelTertiary, dims.iconXs)
																	else DshChevronDownIcon(colors.labelTertiary, dims.iconXs)
																}
															}
															DshHairlineDivider(color = colors.borderL2)
															if (expanded && hasProcessContent) {
																Column(
																	modifier = Modifier
																		.fillMaxWidth()
																		.padding(top = spacing.sm, bottom = spacing.xs),
																	verticalArrangement = Arrangement.spacedBy(spacing.xs),
																) {
																	if (!item.reasoning.isNullOrBlank()) {
																		var reasoningOpen by remember(item.id) { mutableStateOf(false) }
																		val preview = remember(item.reasoning) {
																			item.reasoning.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
																		}
																		Column(modifier = Modifier.fillMaxWidth()) {
																			Row(
																				modifier = Modifier
																					.fillMaxWidth()
																					.heightIn(min = dims.disclosureRowHeight)
																					.clip(shapes.sm)
																					.clickable { reasoningOpen = !reasoningOpen }
																					.padding(horizontal = spacing.xxs, vertical = spacing.xxs),
																				verticalAlignment = Alignment.CenterVertically,
																			) {
																				if (reasoningOpen) DshChevronUpIcon(colors.labelTertiary, dims.iconSm)
																				else DshThinkIcon(colors.labelTertiary, dims.iconSm)
																				Spacer(Modifier.width(spacing.md))
																				BasicText("思考", style = typography.secondary13(colors.labelTertiary))
																				if (!reasoningOpen && preview.isNotBlank()) {
																					Spacer(Modifier.width(spacing.md))
																					Box(
																						modifier = Modifier
																							.size(dims.dotSeparatorSize)
																							.clip(CircleShape)
																							.background(colors.labelCaption),
																					)
																					Spacer(Modifier.width(spacing.md))
																					BasicText(
																						text = preview,
																						style = typography.secondary13(colors.labelTertiary),
																						maxLines = 1,
																						overflow = TextOverflow.Ellipsis,
																						modifier = Modifier.weight(1f),
																					)
																				}
																			}
																			if (reasoningOpen) {
																				BasicText(
																					text = item.reasoning,
																					style = typography.caption12(colors.labelTertiary),
																					modifier = Modifier.padding(start = dims.fileTreeIndentStep, top = spacing.xs, bottom = spacing.xs),
																				)
																			}
																		}
																	}
																	item.timeline.forEach { entry ->
																		when (entry.role) {
																			"tool" -> {
																				val targetPanel = entry.toolName?.let { pluginPanelByToolName[it] }
																				val sid = state.snapshot?.sessionId
																				NativeToolCardView(
																					message = entry,
																					meta = entry.callId?.let { state.toolMetas[it] },
																					autoReviewBadge = entry.callId?.let { state.projections.autoReviewByCallId[it] },
																					onOpenFilePreview = onOpenFilePreview,
																					pluginJumpLabel = if (targetPanel != null && !sid.isNullOrBlank()) targetPanel.label else null,
																					onOpenPluginPanel = if (targetPanel != null && !sid.isNullOrBlank()) {
																						{ onOpenExtensionPanelForSession(targetPanel, sid) }
																					} else {
																						null
																					},
																				)
																			}
																			"assistant" -> if (entry.text.isNotBlank()) {
																				NativeMarkdownView(
																					markdown = entry.text,
																					bodyFontSizeSp = (appearance.chatFontSizeSp - 1).coerceAtLeast(12),
																					codeFontSizeSp = appearance.codeFontSizeSp,
																					onLoadLocalImage = onLoadLocalImage,
																					onOpenFilePreview = onOpenFilePreview,
																				)
																			}
																		}
																	}
																}
															}
														}
													} else {
														// Running turn renders tools inline; live status lives ONCE at tail (`RunningTail`).
														Column(
															modifier = Modifier.fillMaxWidth(),
															verticalArrangement = Arrangement.spacedBy(spacing.xs),
														) {
															if (!item.reasoning.isNullOrBlank()) {
																BasicText(
																	text = item.reasoning,
																	style = typography.caption12(colors.labelTertiary),
																)
															}
															item.timeline.forEach { entry ->
																when (entry.role) {
																	"tool" -> {
																		val targetPanel = entry.toolName?.let { pluginPanelByToolName[it] }
																		val sid = state.snapshot?.sessionId
																		NativeToolCardView(
																			message = entry,
																			meta = entry.callId?.let { state.toolMetas[it] },
																			autoReviewBadge = entry.callId?.let { state.projections.autoReviewByCallId[it] },
																			onOpenFilePreview = onOpenFilePreview,
																			pluginJumpLabel = if (targetPanel != null && !sid.isNullOrBlank()) targetPanel.label else null,
																			onOpenPluginPanel = if (targetPanel != null && !sid.isNullOrBlank()) {
																				{ onOpenExtensionPanelForSession(targetPanel, sid) }
																			} else {
																				null
																			},
																		)
																	}
																	"assistant" -> if (entry.text.isNotBlank()) {
																		NativeMarkdownView(
																			markdown = entry.text,
																			bodyFontSizeSp = (appearance.chatFontSizeSp - 1).coerceAtLeast(12),
																			codeFontSizeSp = appearance.codeFontSizeSp,
																			onLoadLocalImage = onLoadLocalImage,
																			onOpenFilePreview = onOpenFilePreview,
																		)
																	}
																}
															}
														}
													}
												}
												is ChatRenderItem.AssistantReply -> {
													val msg = item.msg
													val feedback = state.feedbackByMessageId[msg.id]?.rating
													var copiedReply by remember(msg.id) { mutableStateOf(false) }
													var usageOpen by remember(msg.id) { mutableStateOf(false) }
													LaunchedEffect(copiedReply) {
														if (copiedReply) {
															delay(1_500L)
															copiedReply = false
														}
													}
													Column(
														modifier = Modifier.fillMaxWidth(),
														verticalArrangement = Arrangement.spacedBy(spacing.sm),
													) {
														if (msg.text.isNotBlank()) {
															NativeMarkdownView(
																markdown = msg.text,
																bodyFontSizeSp = appearance.chatFontSizeSp,
																codeFontSizeSp = appearance.codeFontSizeSp,
																onLoadLocalImage = onLoadLocalImage,
																onOpenFilePreview = onOpenFilePreview,
															)
														}
														msg.attachments.filter { it.kind == "image" }.forEach { img ->
															NativeImageAttachmentView(
																attachment = img,
																enabled = state.capabilities?.imageDownload == true,
																loadImage = onLoadImage,
																onSave = onSaveImage,
															)
														}
														item.turnMeta?.deliveries?.forEach { file ->
															NativeDeliveryCard(file, state, onOpenFilePreview, onSaveDelivery)
														}
														// Official TurnTailNodeView footer: optical -6dp start, 16dp icons, 8dp gap, [用量 X tok], HH:mm (no `· `).
														Row(
															modifier = Modifier
																.fillMaxWidth()
																.offset(x = dims.footerOpticalStartOffset),
															verticalAlignment = Alignment.CenterVertically,
															horizontalArrangement = Arrangement.spacedBy(spacing.md),
														) {
															DshIconButton(
																contentDesc = "复制回复",
																onClick = {
																	val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
																	cm.setPrimaryClip(ClipData.newPlainText("reply", msg.text))
																	copiedReply = true
																},
																tint = if (copiedReply) colors.stateSuccessPrimary else colors.labelTertiary,
																iconSize = dims.iconMd,
																containerSize = dims.actionIconButtonSize,
															) { tint, size ->
																if (copiedReply) DshCheckIcon(tint, size) else DshCopyIcon(tint, size)
															}
															DshIconButton(
																contentDesc = "有帮助",
																onClick = { onToggleFeedback(msg.id, "positive") },
																tint = colors.labelTertiary,
																iconSize = dims.iconMd,
																containerSize = dims.actionIconButtonSize,
															) { tint, size -> DshThumbsUpIcon(tint, size, filled = feedback == "positive") }
															DshIconButton(
																contentDesc = "需改进",
																onClick = { onToggleFeedback(msg.id, "negative") },
																tint = colors.labelTertiary,
																iconSize = dims.iconMd,
																containerSize = dims.actionIconButtonSize,
															) { tint, size -> DshThumbsDownIcon(tint, size, filled = feedback == "negative") }
															if (item.turnMeta?.status != "interrupted" && msg.text.isNotBlank()) {
																DshIconButton(
																	contentDesc = "在新对话中分支",
																	onClick = { onForkSession(msg.seq) },
																	tint = colors.labelTertiary,
																	iconSize = dims.iconMd,
																	containerSize = dims.actionIconButtonSize,
																) { tint, size -> DshBranchIcon(tint, size) }
															}
															val turnMeta = item.turnMeta
															if (turnMeta != null && turnMeta.totalTokens > 0L) {
																Box {
																	Row(
																		modifier = Modifier
																			.clip(shapes.xs)
																			.clickable { usageOpen = !usageOpen }
																			.padding(horizontal = spacing.xs, vertical = spacing.xxs),
																		verticalAlignment = Alignment.CenterVertically,
																		horizontalArrangement = Arrangement.spacedBy(spacing.xs),
																	) {
																		DshDatabaseIcon(color = colors.labelTertiary, size = dims.iconSm)
																		BasicText(
																			text = "用量 ${formatCompactTokens(turnMeta.totalTokens)} tok",
																			style = typography.secondary13(colors.labelTertiary),
																			maxLines = 1,
																		)
																	}
																	DshAnchoredPopover(
																		expanded = usageOpen,
																		onDismissRequest = { usageOpen = false },
																		width = dims.statsPopoverWidth,
																		preferAbove = true,
																	) {
																		Column(
																			modifier = Modifier.fillMaxWidth().padding(spacing.md),
																			verticalArrangement = Arrangement.spacedBy(spacing.sm),
																		) {
																			Row(
																				modifier = Modifier.fillMaxWidth(),
																				horizontalArrangement = Arrangement.SpaceBetween,
																				verticalAlignment = Alignment.CenterVertically,
																			) {
																				Row(
																					verticalAlignment = Alignment.CenterVertically,
																					horizontalArrangement = Arrangement.spacedBy(spacing.xs),
																				) {
																					DshDatabaseIcon(colors.labelPrimary, dims.iconSm)
																					BasicText("本轮用量", style = typography.secondaryStrong13(colors.labelPrimary))
																				}
																				BasicText("${formatExactCount(turnMeta.totalTokens)} tok", style = typography.secondaryStrong13(colors.labelPrimary))
																			}
																			DshHairlineDivider(color = colors.borderL2)
																			if (turnMeta.routes.isNotEmpty()) {
																				TurnUsageKvRow("模型", turnMeta.routes.joinToString(", ") { "${it.first}/${it.second}" })
																			}
																			val promptTokens = turnMeta.totalTokens - turnMeta.outputTokens
																			if (promptTokens > 0L && turnMeta.cacheReadTokens > 0L) {
																				val pct = ((turnMeta.cacheReadTokens * 100.0) / promptTokens).coerceIn(0.0, 100.0)
																				TurnUsageKvRow("缓存命中", String.format(Locale.US, "%.1f%%", pct))
																			}
																			TurnUsageKvRow("未缓存输入", "${formatExactCount(turnMeta.inputTokens)} tok")
																			if (turnMeta.cacheReadTokens > 0L) {
																				TurnUsageKvRow("缓存读取", "${formatExactCount(turnMeta.cacheReadTokens)} tok")
																			}
																			if (turnMeta.cacheWriteTokens > 0L) {
																				TurnUsageKvRow("缓存写入", "${formatExactCount(turnMeta.cacheWriteTokens)} tok")
																			}
																			val outLabel = if (turnMeta.reasoningTokens != null && turnMeta.reasoningTokens > 0L) {
																				"${formatExactCount(turnMeta.outputTokens)} tok（含思考 ${formatExactCount(turnMeta.reasoningTokens)}）"
																			} else {
																				"${formatExactCount(turnMeta.outputTokens)} tok"
																			}
																			TurnUsageKvRow("输出", outLabel)
																		}
																	}
																}
															}
															val clock = formatTurnTimestamp(msg.timestamp)
															if (clock.isNotBlank()) {
																BasicText(
																	text = clock,
																	style = typography.secondary13(colors.labelTertiary),
																)
															}
														}
													}
												}
												is ChatRenderItem.SystemNotice -> {
													Box(
														modifier = Modifier
															.fillMaxWidth()
															.clip(shapes.md)
															.background(colors.selectorBg)
															.padding(horizontal = spacing.md, vertical = spacing.sm),
													) {
														BasicText(item.msg.text, style = typography.caption12(colors.labelSecondary))
													}
												}
												is ChatRenderItem.TurnErrorBanner -> {
													val (primaryMsg, diagnosticMsg) = remember(item.meta.errorCode, item.meta.errorMessage) {
														NativeStrings.turnFailureCopy(item.meta.errorCode, item.meta.errorMessage)
													}
													DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.lg) {
														Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
															BasicText(primaryMsg, style = typography.secondary13(colors.stateErrorPrimary))
															diagnosticMsg?.let { diag ->
																BasicText(diag, style = typography.micro11(colors.labelTertiary))
															}
														}
													}
												}
												is ChatRenderItem.StreamingBubble -> {
													Column(
														modifier = Modifier.fillMaxWidth(),
														verticalArrangement = Arrangement.spacedBy(spacing.xs),
													) {
														if (item.draft.reasoning.isNotBlank()) {
															BasicText(
																text = item.draft.reasoning,
																style = typography.caption12(colors.labelTertiary),
															)
														}
														item.draft.toolCallNames.filter { it.isNotBlank() }.forEach { name ->
															BasicText("正在准备调用 $name", style = typography.caption12(colors.labelSecondary))
														}
														if (item.draft.text.isNotBlank()) {
															NativeMarkdownView(
																markdown = item.draft.text,
																bodyFontSizeSp = appearance.chatFontSizeSp,
																codeFontSizeSp = appearance.codeFontSizeSp,
																onLoadLocalImage = onLoadLocalImage,
																onOpenFilePreview = onOpenFilePreview,
															)
														}
													}
												}
												is ChatRenderItem.RunningTail -> {
													var nowMs by remember(item.startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
													LaunchedEffect(item.startedAtMs) {
														while (true) {
															delay(1_000L)
															nowMs = System.currentTimeMillis()
														}
													}
													val elapsedLabel = item.startedAtMs?.let { start ->
														"深度求索中，用时 ${formatRunDurationWholeSeconds((nowMs - start).coerceAtLeast(1_000L))} ···"
													} ?: "深度求索中 ···"
													Column(
														modifier = Modifier.fillMaxWidth(),
														verticalArrangement = Arrangement.spacedBy(spacing.sm),
													) {
														DshHairlineDivider(color = colors.borderL2)
														Row(
															verticalAlignment = Alignment.CenterVertically,
															horizontalArrangement = Arrangement.spacedBy(spacing.sm),
														) {
															DshRunningWhaleTail(color = colors.deepDivingLabel, size = dims.iconSm)
															DshTextShimmer(
																text = elapsedLabel,
																style = typography.secondaryStrong13(colors.deepDivingLabel),
																active = true,
															)
														}
													}
												}
											}
										}
										if (state.snapshot?.hasMore == true) {
											item(key = "__load_older__") {
												Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
													DshButton(
														label = when {
															state.isLoadingHistory -> NativeStrings.loadingOlder
															state.historyError != null -> "加载失败，点击重试"
															else -> NativeStrings.loadOlder
														},
														variant = DshButtonVariant.Ghost,
														size = DshButtonSize.Sm,
														enabled = !state.isLoadingHistory,
														onClick = onLoadOlder,
													)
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

			// Left-edge turn-outline rail OUTSIDE glassBackdropSource, pinned to live card edge via GPU layer.
			val showChatContent = activeTab == NativeConversationTab.CHAT &&
				renderItems.isNotEmpty() &&
				!(state.isLoading && state.snapshot == null) &&
				!(state.errorMessage != null && state.snapshot == null)
			if (showChatContent && userTurnIndices.size >= 2) {
				NativeTurnNavigator(
					listState = listState,
					turnIndices = userTurnIndices,
					itemCount = renderItems.size,
					preview = { turn ->
						val start = userTurnIndices[turn]
						val end = userTurnIndices.getOrNull(turn + 1) ?: renderItems.size
						val user = (renderItems[start] as ChatRenderItem.UserBubble).msg
						val reply = (start + 1 until end).firstNotNullOfOrNull { i ->
							when (val item = renderItems[i]) {
								is ChatRenderItem.AssistantReply -> item.msg.text
								is ChatRenderItem.StreamingBubble -> item.draft.text
								else -> null
							}
						}
						TurnPreview(user, reply)
					},
					onJump = { turn ->
						scope.launch { listState.scrollToChatItem(renderItems.size, userTurnIndices[turn]) }
					},
					modifier = Modifier
						.align(Alignment.CenterStart)
						.dshPinToLiveStartEdge()
						.padding(start = spacing.xs, top = headerHeightDp, bottom = composerHeightDp),
				)
			}

			// Floating scroll-to-bottom button OUTSIDE glassBackdropSource to prevent HWUI RenderNode cycle!
			if (activeTab == NativeConversationTab.CHAT && renderItems.isNotEmpty()) {
				DshFloatingScrollToBottomButton(
					visible = listState.canScrollBackward,
					onClick = {
						scope.launch { listState.animateScrollToItem(0) }
					},
					modifier = Modifier
						.align(Alignment.BottomEnd)
						.dshPinToLiveEndEdge()
						.padding(end = spacing.xl, bottom = composerHeightDp + spacing.sm),
				)
			}

			// Seamless Kimi-style frosted top overlay header with feathered bottom fade.
			// Outer header stays at constant width; edge control clusters slide in GPU layer via dshPinToLive*Edge().
			Column(
				modifier = Modifier
					.align(Alignment.TopCenter)
					.fillMaxWidth()
					.onSizeChanged { headerHeightPx = it.height },
			) {
			DshGlassContainer(
				solidColor = colors.bgBase,
				cornerRadius = spacing.zero,
				showSpecularRim = false,
				glassTintAlpha = if (colors.isDark) 0.66f else 0.74f,
				modifier = Modifier.fillMaxWidth(),
			) {
				Column(modifier = Modifier.fillMaxWidth()) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.heightIn(
								min = if (appearance.showCodeWorkView) dims.conversationTitleRowMinHeight + spacing.lg
								else dims.singleRowHeaderHeight,
							)
							.padding(horizontal = spacing.lg, vertical = spacing.xs),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						Row(
							modifier = Modifier
								.weight(1f)
								.dshPinToLiveStartEdge()
								.dshResizeViewport(),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						) {
							if (showSidebarToggle) {
								DshCollapsedSidebarLeadingControls(
									openSidebarDesc = NativeStrings.openSidebar,
									onOpenSidebar = onToggleSidebar,
									newSessionDesc = NativeStrings.newSession,
									onNewSession = onNewSession,
									observeEffectiveCollapse = observeSidebarCollapse,
								)
							}
							Row(
								modifier = Modifier.widthIn(max = dims.chatContentMaxWidth),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								BasicText(
									text = displayTitle,
									style = typography.bodyStrong14(colors.labelPrimary),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									modifier = Modifier
										.weight(1f, fill = false)
										.clip(shapes.xs)
										.clickable { renameOpen = true },
								)
								val selectablePresets = remember(agentPresetRoster) { selectableAgentPresets(agentPresetRoster) }
								val effectivePresetId = state.projections.agentPreset ?: resolveDefaultAgentPreset(appearance, agentPresetRoster)
								val presetLabel = resolveAgentPresetLabel(effectivePresetId, agentPresetRoster)
								val canSwitchPreset = state.projections.agentPresetSelectable in setOf("unrecorded", "recorded") &&
									state.sessionActivity != "running" &&
									selectablePresets.size > 1 &&
									state.liveConnected
								// Official 0.4.1-alpha.1 AgentPresetLabel.tsx: hide header label while composer still offers choice.
								if (!canSwitchPreset) {
									var headerPresetTipOpen by remember { mutableStateOf(false) }
									Box {
										Row(
											modifier = Modifier
												.clip(shapes.xs)
												.clickable { headerPresetTipOpen = true }
												.padding(horizontal = spacing.xs, vertical = spacing.xxs),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											DshAgentPresetIcon(colors.labelTertiary, dims.iconSm)
											BasicText(presetLabel, style = typography.caption12(colors.labelTertiary), maxLines = 1)
										}
										DshAnchoredPopover(
											expanded = headerPresetTipOpen,
											onDismissRequest = { headerPresetTipOpen = false },
											width = dims.popoverCompactWidth,
										) {
											Column(
												modifier = Modifier.fillMaxWidth().padding(spacing.md),
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												BasicText(presetLabel, style = typography.secondaryStrong13(colors.labelPrimary))
												BasicText(
													text = resolveAgentPresetDescription(effectivePresetId, agentPresetRoster)
														.ifBlank { "本任务开始时选择的会话模式" },
													style = typography.caption12(colors.labelSecondary),
												)
											}
										}
									}
								}
							}
						}
						Row(
							modifier = Modifier.dshPinToLiveEndEdge(),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						) {
							val headerPluginPanel = sessionPluginPanel
							val headerSessionId = state.snapshot?.sessionId
							if (headerPluginPanel != null && !headerSessionId.isNullOrBlank()) {
								DshButton(
									label = "打开「${headerPluginPanel.label}」",
									variant = DshButtonVariant.Outline,
									size = DshButtonSize.Sm,
									onClick = { onOpenExtensionPanelForSession(headerPluginPanel, headerSessionId) },
								)
							}
							Box {
								DshIconButton(
									contentDesc = NativeStrings.more,
									onClick = { headerMenuOpen = true },
									tint = colors.labelSecondary,
								) { tint, size -> DshMoreIcon(tint, size) }
								DshAnchoredPopover(
									expanded = headerMenuOpen,
									onDismissRequest = { headerMenuOpen = false },
									width = dims.popoverNarrowWidth,
									alignEnd = true,
								) {
									DshMenuRow(label = "重命名会话", leadingIcon = { DshEditIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										renameOpen = true
									})
									DshMenuRow(label = "分叉会话", leadingIcon = { DshBranchIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										onForkSession(null)
									})
									DshMenuRow(label = "刷新会话", leadingIcon = { DshRefreshIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										onRefresh()
									})
									DshMenuDivider()
									DshMenuRow(label = "浏览更多插件", leadingIcon = { DshPluginPinwheelIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										onBrowsePlugins()
									})
									DshMenuRow(label = "创建你的插件", leadingIcon = { DshPlusIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										onCreatePluginDraft("创建一个 DSH 会话视图插件。")
									})
									DshMenuDivider()
									DshMenuRow(label = NativeStrings.openWebView, leadingIcon = { DshGlobeIcon(it, dims.iconSm) }, onClick = {
										headerMenuOpen = false
										onOpenWebView()
									})
								}
							}
							// Official ExpandButton.tsx:33 — hide when right sidebar is already expanded.
							ConversationRightbarOpenSlot(
								rightbarOpenProvider = rightbarOpenProvider,
								onToggleRightbar = onToggleRightbar,
							)
						}
					}

					if (appearance.showCodeWorkView) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.dshPinToLiveStartEdge()
								.padding(horizontal = spacing.xl),
							horizontalArrangement = Arrangement.spacedBy(dims.chatTabGap),
							verticalAlignment = Alignment.Bottom,
						) {
							NativeConversationTab.entries.forEach { tab ->
								DshUnderlineTabItem(
									label = tab.label,
									selected = activeTab == tab,
									onClick = { activeTab = tab },
								)
							}
						}
					}
					if (DshTheme.glassMode == GlassMode.G0) {
						DshHairlineDivider(color = colors.borderL2)
					}
				}
			}
			if (DshTheme.glassMode != GlassMode.G0) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.headerFeatherHeight)
						.background(
							Brush.verticalGradient(
								colors = listOf(colors.glassHeaderFeather, colors.transparent),
							),
						),
				)
			}
			}

			// Transient toast for mutation & model/permission error notices
			(state.mutationNotice ?: state.controlsNotice)?.let { notice ->
				DshToast(
					message = notice,
					modifier = Modifier
						.align(Alignment.TopCenter)
						.padding(top = headerHeightDp + spacing.sm),
				)
			}

			// Liquid Glass bottom overlay Composer Dock (messages scroll directly behind it!)
			if (activeTab == NativeConversationTab.CHAT) {
				val selectablePresets = remember(agentPresetRoster) { selectableAgentPresets(agentPresetRoster) }
				val effectivePresetId = state.projections.agentPreset ?: resolveDefaultAgentPreset(appearance, agentPresetRoster)
				val composerOffersPreset = state.projections.agentPresetSelectable in setOf("unrecorded", "recorded") &&
					state.sessionActivity != "running" &&
					selectablePresets.size > 1 &&
					state.liveConnected
				NativeComposerDock(
					state = state,
					chatFontSizeSp = appearance.chatFontSizeSp,
					onDraftChange = onDraftChange,
					onSend = onSend,
					onCancel = onCancel,
					onAddAttachments = onAddAttachments,
					onRetryAttachment = onRetryAttachment,
					onRemoveAttachment = onRemoveAttachment,
					onModelSelect = onModelSelect,
					onPermission = onPermission,
					onRefreshQuota = onRefreshQuota,
					onDangerConfirmChange = onDangerConfirmChange,
					onDangerConfirm = onDangerConfirm,
					onToggleControls = onToggleControls,
					onSearchWorkspaceFiles = onSearchWorkspaceFiles,
					onApproval = onApproval,
					onQuestionOption = onQuestionOption,
					onQuestionCustom = onQuestionCustom,
					onAnswerQuestions = onAnswerQuestions,
					defaultBusySendBehavior = appearance.busySendBehavior,
					rightbarOpenProvider = {
						rightbarOpenProvider() && (state.activeRightTabId == RIGHT_TAB_ID_TIMELINE || state.otherRightTabId == RIGHT_TAB_ID_TIMELINE)
					},
					onToggleTimelineDock = onToggleTimelineDock,
					onReconcile = onReconcile,
					onNewAttempt = onNewAttempt,
					agentPresetRoster = if (composerOffersPreset) agentPresetRoster else null,
					selectedAgentPreset = effectivePresetId,
					showAgentPresetSeat = composerOffersPreset,
					composerPresetNoticeDismissed = composerPresetNoticeDismissed,
					onSelectAgentPreset = onSelectAgentPreset,
					onDismissComposerPresetNotice = onDismissComposerPresetNotice,
					queueActions = queueActions,
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.onSizeChanged { composerHeightPx = it.height },
				)
			}
		}
	}
}

private suspend fun LazyListState.scrollToChatItem(count: Int, chronologicalIndex: Int) {
	// In reverse layout the preceding row's bottom is one gap above our target's
	// top. Position that boundary, so even a reply taller than the viewport starts
	// below the header. The history button, when present, is the very last row.
	val info = layoutInfo
	val index = count - chronologicalIndex
	val height = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
	if (index + 1 < info.totalItemsCount && height > 0) {
		animateScrollToItem(index + 1, -height - info.mainAxisItemSpacing)
	} else {
		animateScrollToItem(index)
	}
}

@Composable
private fun UserMessageBubble(
	msg: NativeTimelineMessage,
	chatFontSizeSp: Int,
	imageEnabled: Boolean,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onLoadLocalImage: (suspend (String) -> ByteArray?)? = null,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current
	val images = msg.attachments.filter { it.kind == "image" }
	val files = msg.attachments.filter { it.kind == "file" }

	Column(
		modifier = Modifier.fillMaxWidth(),
		horizontalAlignment = Alignment.End,
		verticalArrangement = Arrangement.spacedBy(spacing.xs),
	) {
		if (images.isNotEmpty()) {
			Row(
				modifier = Modifier.horizontalScroll(rememberScrollState()),
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				val multi = images.size > 1
				images.forEach { img ->
					NativeImageAttachmentView(
						attachment = img,
						enabled = imageEnabled,
						compactThumb = multi,
						loadImage = onLoadImage,
						onSave = onSaveImage,
					)
				}
			}
		}
		if (files.isNotEmpty()) {
			Row(
				modifier = Modifier.horizontalScroll(rememberScrollState()),
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				files.forEach { file -> NativeFileAttachmentCard(attachment = file) }
			}
		}
		if (msg.text.isNotBlank()) {
			Box(
				modifier = Modifier
					.fillMaxWidth(dims.userBubbleMaxWidthFraction),
				contentAlignment = Alignment.CenterEnd,
			) {
				Box(
					modifier = Modifier
						.clip(RoundedCornerShape(DshTheme.radii.xl))
						.background(colors.userBubbleBg)
						.padding(horizontal = dims.userBubblePadH, vertical = dims.userBubblePadV),
				) {
					BasicText(
						text = msg.text,
						style = typography.body14(colors.labelPrimary).copy(
							fontSize = chatFontSizeSp.sp,
							lineHeight = (chatFontSizeSp + 7).sp,
						),
					)
				}
			}
		}
		var copiedUser by remember(msg.id) { mutableStateOf(false) }
		LaunchedEffect(copiedUser) {
			if (copiedUser) {
				delay(1_500L)
				copiedUser = false
			}
		}
		Row(
			modifier = Modifier.padding(top = spacing.xxs),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(dims.userFooterGap),
		) {
			val clock = formatTurnTimestamp(msg.timestamp)
			if (clock.isNotBlank()) {
				BasicText(clock, style = typography.secondary13(colors.labelTertiary))
			}
			DshIconButton(
				contentDesc = "复制消息",
				onClick = {
					val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
					cm.setPrimaryClip(ClipData.newPlainText("user_msg", msg.text))
					copiedUser = true
				},
				tint = if (copiedUser) colors.stateSuccessPrimary else colors.labelTertiary,
				iconSize = dims.iconSm + spacing.xxs,
				containerSize = dims.actionIconButtonSize,
			) { tint, size -> if (copiedUser) DshCheckIcon(tint, size) else DshCopyIcon(tint, size) }
		}
	}
}

internal fun buildChatRenderItems(
	messages: List<NativeTimelineMessage>,
	admittingMessages: List<NativeTimelineMessage> = emptyList(),
	turnMetas: List<NativeTurnEventMeta>,
	toolMetas: Map<String, NativeToolResultMeta>,
	streamingDraft: NativeStreamingDraft?,
	sessionRunning: Boolean,
): List<ChatRenderItem> {
	val merged = mergeNativeToolMessages(messages)
	val turnsByNumber = turnMetas.associateBy { it.turn }
	val out = ArrayList<ChatRenderItem>(merged.size + 4)
	var turnIdx = 0
	var currentTurnStartMs: Long? = null
	var lastProcessAnchorId = "start"
	val turnBuffer = ArrayList<NativeTimelineMessage>()

	fun flushTurn(isFinalOpenTurn: Boolean) {
		if (turnBuffer.isEmpty()) return
		val lastAssistant = turnBuffer.lastOrNull { it.role == "assistant" }
		val explicitTurn = lastAssistant?.turnNumber
		val meta = if (explicitTurn != null) turnsByNumber[explicitTurn] else {
			val seq = lastAssistant?.seq ?: turnBuffer.last().seq
			val index = turnMetas.binarySearchBy(seq) { it.seq }
			turnMetas.getOrNull(if (index >= 0) index else -index - 2)
		}
		// A tool after an assistant step means the turn has not produced a final reply yet.
		val finalReplyIdx = turnBuffer.indexOfLast { it.role == "assistant" || it.role == "tool" }
			.takeIf { index ->
				val last = turnBuffer.getOrNull(index)
				last?.role == "assistant" && (last.text.isNotBlank() || last.attachments.isNotEmpty())
			} ?: -1
		val hasFinalAnswer = finalReplyIdx >= 0
		val processEndIdx = if (hasFinalAnswer) finalReplyIdx else turnBuffer.size
		val processTools = ArrayList<NativeTimelineMessage>()
		val processSteps = ArrayList<NativeTimelineMessage>()
		val processTimeline = ArrayList<NativeTimelineMessage>()
		val reasoningBuf = StringBuilder()

		for (i in 0 until processEndIdx) {
			val m = turnBuffer[i]
			when (m.role) {
				"tool" -> {
					processTools += m
					processTimeline += m
				}
				"assistant" -> {
					if (!m.reasoning.isNullOrBlank()) {
						if (reasoningBuf.isNotEmpty()) reasoningBuf.append('\n')
						reasoningBuf.append(m.reasoning)
					}
					if (m.text.isNotBlank()) {
						processSteps += m
						processTimeline += m
					}
				}
			}
		}

		if (hasFinalAnswer) {
			val finalMsg = turnBuffer[finalReplyIdx]
			if (!finalMsg.reasoning.isNullOrBlank()) {
				if (reasoningBuf.isNotEmpty()) reasoningBuf.append('\n')
				reasoningBuf.append(finalMsg.reasoning)
			}
			val hasProcess = processTools.isNotEmpty() || processSteps.isNotEmpty() || reasoningBuf.isNotEmpty()
			if (hasProcess) {
				val hasErr = processTools.any {
					it.resultIsError == true || it.status == "error" || !toolMetas[it.callId]?.errorMessage.isNullOrBlank()
				}
				val startTs = meta?.startedAt ?: currentTurnStartMs ?: processTools.firstOrNull()?.timestamp ?: processSteps.firstOrNull()?.timestamp
				val endTs = meta?.endedAt ?: finalMsg.timestamp
				val dur = if (startTs != null && endTs >= startTs) (endTs - startTs).coerceAtLeast(1_000L) else null
				out += ChatRenderItem.TurnProcess(
					id = "${lastProcessAnchorId}_${processTools.firstOrNull()?.id ?: processSteps.firstOrNull()?.id ?: "r"}",
					reasoning = reasoningBuf.toString().takeIf { it.isNotBlank() },
					timeline = processTimeline,
					steps = processSteps,
					tools = processTools,
					durationMs = dur,
					running = false,
					hasError = hasErr,
					hasFinalAnswer = true,
					turnStatus = meta?.status ?: "completed",
				)
			}
			out += ChatRenderItem.AssistantReply(finalMsg, meta)
			for (i in turnBuffer.indices) {
				val tail = turnBuffer[i]
				if (tail.role == "system" && tail.text.isNotBlank()) out += ChatRenderItem.SystemNotice(tail)
			}
		} else {
			val hasErr = processTools.any {
				it.resultIsError == true || it.status == "error" || !toolMetas[it.callId]?.errorMessage.isNullOrBlank()
			}
			if (processTools.isNotEmpty() || processSteps.isNotEmpty() || reasoningBuf.isNotEmpty()) {
				out += ChatRenderItem.TurnProcess(
					id = "${lastProcessAnchorId}_${processTools.firstOrNull()?.id ?: processSteps.firstOrNull()?.id ?: "r"}",
					reasoning = reasoningBuf.toString().takeIf { it.isNotBlank() },
					timeline = processTimeline,
					steps = processSteps,
					tools = processTools,
					durationMs = null,
					running = isFinalOpenTurn && sessionRunning,
					hasError = hasErr,
					hasFinalAnswer = false,
					turnStatus = meta?.status ?: if (isFinalOpenTurn && sessionRunning) "running" else "completed",
				)
			}
			turnBuffer.filter { it.role == "system" && it.text.isNotBlank() }.forEach {
				out += ChatRenderItem.SystemNotice(it)
			}
		}
		turnBuffer.clear()
	}

	for (msg in merged) {
		when (msg.role) {
			"user" -> {
				flushTurn(isFinalOpenTurn = false)
				turnIdx += 1
				currentTurnStartMs = msg.timestamp
				lastProcessAnchorId = msg.id
				out += ChatRenderItem.UserBubble(msg, turnIdx)
			}
			"system" -> {
				if (turnBuffer.isEmpty()) {
					if (msg.text.isNotBlank()) out += ChatRenderItem.SystemNotice(msg)
				} else {
					turnBuffer += msg
				}
			}
			else -> turnBuffer += msg
		}
	}

	flushTurn(isFinalOpenTurn = true)
	if (admittingMessages.isNotEmpty()) {
		val existingIds = messages.mapTo(HashSet()) { it.id }
		val existingReqIds = messages.mapNotNullTo(HashSet()) { it.requestId }
		admittingMessages.forEach { adm ->
			val dupById = adm.id in existingIds
			val dupByReq = !adm.requestId.isNullOrBlank() && adm.requestId in existingReqIds
			if (!dupById && !dupByReq) {
				turnIdx += 1
				out += ChatRenderItem.UserBubble(adm, turnIdx)
			}
		}
	}
	val lastTurn = turnMetas.lastOrNull()
	if (lastTurn?.status == "error") {
		out += ChatRenderItem.TurnErrorBanner(lastTurn)
	}
	if (streamingDraft != null && streamingDraft.active) {
		out += ChatRenderItem.StreamingBubble(streamingDraft)
	}
	if (sessionRunning || (streamingDraft != null && streamingDraft.active)) {
		out += ChatRenderItem.RunningTail(lastTurn?.startedAt ?: currentTurnStartMs)
	}
	return out
}

@Composable
private fun TurnUsageKvRow(label: String, value: String) {
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	Row(
		modifier = Modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.SpaceBetween,
		verticalAlignment = Alignment.CenterVertically,
	) {
		BasicText(label, style = typography.secondary13(colors.labelSecondary))
		BasicText(value, style = typography.secondary13(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

internal fun formatExactCount(value: Long): String = NumberFormat.getIntegerInstance(Locale.US).format(value)

internal fun formatRunDurationWholeSeconds(ms: Long): String {
	val totalSec = (ms / 1_000L).coerceAtLeast(1L)
	val hours = totalSec / 3_600L
	val mins = (totalSec % 3_600L) / 60L
	val secs = totalSec % 60L
	return when {
		hours > 0L -> "${hours}时${mins}分${secs}秒"
		mins > 0L -> "${mins}分${secs}秒"
		else -> "${secs}秒"
	}
}

/** Shared 0.4.1-alpha.1 grouped `PresetPicker` menu content (`内置` / `自定义`). */
@Composable
internal fun PresetPickerPopoverContent(
	options: List<NativeAgentPresetOption>,
	selectedId: String,
	roster: NativeAgentPresetRoster?,
	onSelect: (String) -> Unit,
) {
	val builtIn = remember(options) { options.filter { isBuiltInAgentPreset(it) } }
	val custom = remember(options) { options.filter { !isBuiltInAgentPreset(it) } }
	if (custom.isNotEmpty() && builtIn.isNotEmpty()) {
		DshMenuSectionHeader("内置")
		builtIn.forEach { opt ->
			DshMenuRow(
				label = resolveAgentPresetLabel(opt.id, roster),
				subtitle = resolveAgentPresetDescription(opt.id, roster),
				selected = selectedId == opt.id,
				onClick = { onSelect(opt.id) },
			)
		}
		DshMenuDivider()
		DshMenuSectionHeader("自定义")
		custom.forEach { opt ->
			DshMenuRow(
				label = resolveAgentPresetLabel(opt.id, roster),
				subtitle = resolveAgentPresetDescription(opt.id, roster),
				selected = selectedId == opt.id,
				onClick = { onSelect(opt.id) },
			)
		}
	} else {
		options.forEach { opt ->
			DshMenuRow(
				label = resolveAgentPresetLabel(opt.id, roster),
				subtitle = resolveAgentPresetDescription(opt.id, roster),
				selected = selectedId == opt.id,
				onClick = { onSelect(opt.id) },
			)
		}
	}
}

@Composable
private fun ConversationRightbarOpenSlot(
	rightbarOpenProvider: () -> Boolean,
	onToggleRightbar: () -> Unit,
) {
	if (!rightbarOpenProvider()) {
		DshIconButton(
			contentDesc = "打开右侧栏",
			onClick = onToggleRightbar,
			tint = DshTheme.colors.labelSecondary,
		) { tint, size -> DshFilesDrawerIcon(tint, size) }
	}
}

private fun formatTurnTimestamp(epochMs: Long): String {
	if (epochMs <= 0L) return ""
	val now = Calendar.getInstance()
	val target = Calendar.getInstance().apply { timeInMillis = epochMs }
	val sameDay = now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
		now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
	val pattern = if (sameDay) "HH:mm" else "M月d日 HH:mm"
	return SimpleDateFormat(pattern, Locale.CHINA).format(Date(epochMs))
}
