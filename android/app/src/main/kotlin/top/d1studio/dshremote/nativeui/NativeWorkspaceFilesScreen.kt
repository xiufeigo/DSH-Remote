package top.d1studio.dshremote.nativeui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshApiTerminalIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshCheckIcon
import top.d1studio.dshremote.designsystem.DshBackIcon
import top.d1studio.dshremote.designsystem.DshChevronRightIcon
import top.d1studio.dshremote.designsystem.DshChevronDownIcon
import top.d1studio.dshremote.designsystem.DshCloseFillIcon
import top.d1studio.dshremote.designsystem.DshCloseIcon
import top.d1studio.dshremote.designsystem.DshCollapseExpandIcon
import top.d1studio.dshremote.designsystem.DshCollapsedSidebarLeadingControls
import top.d1studio.dshremote.designsystem.DshCompassIcon
import top.d1studio.dshremote.designsystem.DshCopyIcon
import top.d1studio.dshremote.designsystem.DshDownloadIcon
import top.d1studio.dshremote.designsystem.DshExpandIcon
import top.d1studio.dshremote.designsystem.DshFileTypeIcon
import top.d1studio.dshremote.designsystem.DshFilledFolderTabIcon
import top.d1studio.dshremote.designsystem.DshFolderIcon
import top.d1studio.dshremote.designsystem.DshFolderOpenIcon
import top.d1studio.dshremote.designsystem.DshGaugeIcon
import top.d1studio.dshremote.designsystem.DshGlobeIcon
import top.d1studio.dshremote.designsystem.DshCubeIcon
import top.d1studio.dshremote.designsystem.DshSplitPaneIcon
import top.d1studio.dshremote.designsystem.DshTimelineIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshMenuDivider
import top.d1studio.dshremote.designsystem.DshMenuRow
import top.d1studio.dshremote.designsystem.DshPluginPinwheelIcon
import top.d1studio.dshremote.designsystem.DshRefreshIcon
import top.d1studio.dshremote.designsystem.DshRightSidebarCollapseIcon
import top.d1studio.dshremote.designsystem.DshSearchIcon
import top.d1studio.dshremote.designsystem.DshSegmentedTaskProgressBar
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.LocalDshGlassBackdrop
import top.d1studio.dshremote.designsystem.LocalDshLeftSidebarEffectiveCollapsed
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import top.d1studio.dshremote.designsystem.dshResizeViewport
import top.d1studio.dshremote.glassspike.glassBackdropSource
import top.d1studio.dshremote.glassspike.rememberGlassBackdropState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TimelineSubTab(val label: String) {
	TREES("任务树"),
	REPORTS("报告"),
}

private enum class FileViewerMode(val label: String) {
	MARKDOWN("Markdown"),
	CODE("代码"),
}

private fun downloadEntry(path: String) = NativeWorkspaceFileEntry(
	name = path.substringAfterLast('/').substringAfterLast('\\'), path = path, type = "file",
)

@Composable
private fun WorkspaceDownloadButton(entry: NativeWorkspaceFileEntry, enabled: Boolean, save: (NativeWorkspaceFileEntry) -> Unit) {
	val dims = DshTheme.dimensions
	DshIconButton(
		contentDesc = "下载到本地：${entry.name}",
		onClick = { save(entry) },
		enabled = enabled,
		tint = DshTheme.colors.labelSecondary,
		iconSize = dims.iconSm,
		containerSize = dims.sidebarActionButtonSize,
	) { tint, size -> DshDownloadIcon(tint, size) }
}

@Composable
private fun WorkspaceDownloadStatus(state: NativeTimelineUiState, actions: NativeRightActions) {
	val path = state.savingWorkspaceFilePath
	val notice = state.workspaceFileNotice
	if (path == null && notice == null) return
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Row(
		modifier = Modifier.fillMaxWidth().padding(start = spacing.lg, end = spacing.sm, top = spacing.xs, bottom = spacing.xs),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		if (path != null) {
			val percent = state.workspaceDownloadPercent
			DshSpinningArc(size = dims.iconSm, color = colors.stateBusinessPrimary)
			BasicText(
				text = if (percent < 100) "下载中 $percent% · ${nativeAttachmentName(path)}" else "正在保存…",
				style = typography.caption12(colors.labelSecondary),
				modifier = Modifier.weight(1f),
				maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
			if (percent < 100) DshButton(
				label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm,
				onClick = actions.cancelDownload,
			)
		} else if (notice != null) {
			BasicText(
				text = notice,
				style = typography.caption12(if (notice.startsWith("已保存")) colors.stateSuccessPrimary else colors.stateErrorPrimary),
				modifier = Modifier.weight(1f),
				maxLines = 2, overflow = TextOverflow.Ellipsis,
			)
			DshIconButton("关闭下载提示", onClick = actions.dismissDownloadNotice, iconSize = dims.iconXs) { tint, size ->
				DshCloseIcon(tint, size)
			}
		}
	}
}

/**
 * Native right sidebar with a permanent first guide tab in each pane.
 * - `38dp` bottom-aligned dockkit strip with quiet sole guide tab, long-press close menu, overlaid `DshCloseFillIcon`.
 * - `开始` guide pane with official compass tint, `380dp` cards, and shell picker on `新建终端`.
 * - `文件` pane with `[🗂️ | ⌄]` OpenTargetButton, regular-leaf `PathLabel`, toggleable search with match highlight,
 *   hidden-items hint, and long-press file context menu.
 * - `FILE_PREVIEW` with viewer mode dropdown, sticky line-number column, auto-loading chunks, and pinch-zoom images.
 * - `时间线` pane with `任务树` | `报告` underline tabs.
 * - Bottom-right floating `34dp` `(◔)` button opening Liquid Glass `卡顿采样` popover.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NativeWorkspaceFilesOverlay(
	state: NativeTimelineUiState,
	onClose: () -> Unit,
	actions: NativeRightActions,
	onOpenFilePreview: (String) -> Unit = {},
	onSearchFiles: (String) -> Unit = {},
	onLoadOlder: () -> Unit = {},
	pluginRightTabs: List<NativePluginRightTabSpec> = emptyList(),
	onNavigateFromPluginToSession: (String) -> Unit = {},
	onLivePluginCatalogHarvested: (String) -> Unit = {},
	chatFontSizeSp: Int = 14,
	onBrowsePlugins: (() -> Unit)? = null,
	onCreatePluginDraft: ((String) -> Unit)? = null,
	onSave: (NativeWorkspaceFileEntry) -> Unit,
	onJumpToSeq: (Long) -> Unit = {},
	sessionId: String? = null,
	gatewayOrigin: String? = null,
	connectionConfig: NativeConnectionConfig? = null,
	codeFontSizeSp: Int = 11,
	terminalFontSizeSp: Int = 12,
	modifier: Modifier = Modifier,
	expanded: Boolean = false,
	onToggleExpand: () -> Unit = {},
	onToggleLeftSidebar: (() -> Unit)? = null,
	onNewSession: (() -> Unit)? = null,
	isOpen: Boolean = true,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current
	val split = state.otherRightTabId != null
	val browserOpen = state.rightSidebarTabs.any { it.kind == NativeRightTabKind.BROWSER }
	val browser = remember(sessionId, connectionConfig, browserOpen) {
		if (browserOpen && connectionConfig != null) NativeRemoteBrowserClient(connectionConfig) else null
	}
	DisposableEffect(browser) {
		browser?.connect()
		onDispose { browser?.close() }
	}
	NativeRightPanes(split, modifier, sessionId, state.rightSplitFraction, actions.resize) { secondary, showSplit ->
	val rightBackdrop = rememberGlassBackdropState()
	val tabs = remember(state.rightSidebarTabs, secondary) { state.rightSidebarTabs.filter { it.secondary == secondary } }
	val activeTab = state.selectedRightTab(secondary)
	val isSoleGuideTab = tabs.size == 1 && activeTab.kind == NativeRightTabKind.GUIDE
	val lastPane = !split || secondary
	fun focusPane() {
		if (state.activeRightTabId != activeTab.id) actions.focus(activeTab.id)
	}
	fun openPreview(path: String) {
		focusPane()
		onOpenFilePreview(path)
	}
	val canDownload = state.savingWorkspaceFilePath == null
	fun download(entry: NativeWorkspaceFileEntry) {
		focusPane()
		onSave(entry)
	}

	var filesSearchOpen by remember(sessionId) { mutableStateOf(false) }
	var openTargetMenuOpen by remember { mutableStateOf(false) }
	var diagPopoverOpen by remember { mutableStateOf(false) }
	var tabMenuId by remember { mutableStateOf<String?>(null) }
	var rowMenuEntry by remember { mutableStateOf<NativeWorkspaceFileEntry?>(null) }
	val filesSearchFocusRequester = remember { FocusRequester() }
	LaunchedEffect(filesSearchOpen) {
		if (filesSearchOpen) {
			try {
				filesSearchFocusRequester.requestFocus()
			} catch (_: Exception) {
			}
		}
	}
	BackHandler(enabled = isOpen && filesSearchOpen && activeTab.kind == NativeRightTabKind.FILES) {
		if (state.workspaceSearchQuery.isNotEmpty()) onSearchFiles("")
		filesSearchOpen = false
	}

	val rootPath = state.workspaceRootPath
		?: state.workspaceFileListing?.path
		?: state.projections.workingDirectory
	val treeRows = remember(
		rootPath,
		state.workspaceTreeByDir,
		state.expandedWorkspaceDirs,
		state.loadingWorkspaceDirs,
		state.failedWorkspaceDirs,
		state.showHiddenWorkspaceFiles,
	) {
		if (rootPath.isNullOrBlank()) emptyList()
		else flattenWorkspaceFileTree(
			rootPath = rootPath,
			treeByDir = state.workspaceTreeByDir,
			expandedDirs = state.expandedWorkspaceDirs,
			loadingDirs = state.loadingWorkspaceDirs,
			failedDirs = state.failedWorkspaceDirs,
			showHidden = state.showHiddenWorkspaceFiles,
		)
	}
	val hasHiddenEntries = remember(rootPath, state.workspaceTreeByDir, state.showHiddenWorkspaceFiles) {
		if (state.showHiddenWorkspaceFiles) false
		else state.workspaceTreeByDir.values.any { list -> list.any { it.name.startsWith(".") } }
	}

	fun copyToClipboard(label: String, value: String, toast: String = "已复制") {
		val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
		cm.setPrimaryClip(ClipData.newPlainText(label, value))
		Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
	}

	CompositionLocalProvider(LocalDshGlassBackdrop provides rightBackdrop) {
		Box(modifier = Modifier.fillMaxSize().background(colors.bgBase).pointerInput(split, actions, activeTab.id) {
			if (split) awaitEachGesture {
				awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
				actions.focus(activeTab.id)
			}
		}) {
			Column(modifier = Modifier.fillMaxSize()) {
				// Official 38dp bottom-aligned Dockkit strip.
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.rightTabBarHeight)
						.padding(
							start = dims.rightTabStartPad,
							end = dims.rightTabEndPad,
							top = dims.rightTabTopPad,
							bottom = spacing.zero,
						),
					verticalAlignment = Alignment.CenterVertically,
				) {
					if (!secondary && expanded && LocalDshLeftSidebarEffectiveCollapsed.current && onToggleLeftSidebar != null) {
						DshCollapsedSidebarLeadingControls(
							openSidebarDesc = NativeStrings.openSidebar,
							onOpenSidebar = onToggleLeftSidebar,
							newSessionDesc = NativeStrings.newSession,
							onNewSession = onNewSession,
						)
						Spacer(Modifier.width(spacing.sm))
					}
					val guide = tabs.first()
					DockStripTabChip(
						tab = guide,
						selected = activeTab.id == guide.id,
						quiet = isSoleGuideTab,
						onSelect = { actions.focus(guide.id) },
						onLongPress = { if (tabs.size > 1) tabMenuId = guide.id },
						onClose = {},
					)
					DshAnchoredPopover(
						expanded = tabMenuId == guide.id,
						onDismissRequest = { tabMenuId = null },
						width = dims.popoverNarrowWidth,
					) {
						DshMenuRow("关闭右侧标签页", onClick = { tabMenuId = null; actions.closeAfter(guide.id) })
					}
					Row(
						modifier = Modifier
							.weight(1f)
							.dshResizeViewport()
							.horizontalScroll(rememberScrollState()),
						verticalAlignment = Alignment.CenterVertically,
					) {
						tabs.forEachIndexed { idx, tab ->
							if (idx == 0) return@forEachIndexed
							val selected = tab.id == activeTab.id
							if (idx > 0) {
								val prevSelected = tabs[idx - 1].id == activeTab.id
								Box(
									modifier = Modifier
										.width(dims.rightTabSlotWidth)
										.height(dims.rightTabHeight),
									contentAlignment = Alignment.Center,
								) {
									if (!selected && !prevSelected) {
										Box(
											modifier = Modifier
												.width(dshHairlineWidth())
												.height(dims.rightTabDividerHeight)
												.background(colors.borderL4),
										)
									}
								}
							}
							val tabIdx = idx
							val hasTabsAfter = tabIdx < tabs.lastIndex
							val reveal = remember(tab.id) { BringIntoViewRequester() }
							LaunchedEffect(tab.id, selected, isOpen) {
								if (selected && isOpen) reveal.bringIntoView()
							}
							Box(Modifier.bringIntoViewRequester(reveal)) {
								DockStripTabChip(
									tab = tab,
									selected = selected,
									quiet = false,
									onSelect = { actions.focus(tab.id) },
									onLongPress = { tabMenuId = tab.id },
									onClose = { actions.close(tab.id) },
								)
								DshAnchoredPopover(
									expanded = tabMenuId == tab.id,
									onDismissRequest = { tabMenuId = null },
									width = dims.popoverNarrowWidth,
								) {
									DshMenuRow(
										label = "关闭",
										onClick = {
											tabMenuId = null
											actions.close(tab.id)
										},
									)
									if (tabs.size > 2) {
										DshMenuRow(
											label = "关闭其他标签页",
											onClick = {
												tabMenuId = null
												actions.closeOthers(tab.id)
											},
										)
									}
									if (hasTabsAfter) {
										DshMenuRow(
											label = "关闭右侧标签页",
											onClick = {
												tabMenuId = null
												actions.closeAfter(tab.id)
											},
										)
									}
								}
							}
						}
					}
					if (lastPane) {
					if (showSplit || split) {
						DshIconButton(
							contentDesc = if (split) "合并分栏" else "分栏",
							onClick = actions.split,
							tint = colors.labelSecondary,
							iconSize = dims.iconMd,
							containerSize = dims.rightTabHeight,
						) { tint, size -> DshSplitPaneIcon(tint, size) }
					}
					DshIconButton(
						contentDesc = if (expanded) "退出全屏" else "全屏",
						onClick = onToggleExpand,
						tint = colors.labelSecondary,
						iconSize = dims.iconSm,
						containerSize = dims.rightTabHeight,
					) { tint, size ->
						if (expanded) DshCollapseExpandIcon(tint, size) else DshExpandIcon(tint, size)
					}
					DshIconButton(
						contentDesc = "收起侧边栏",
						onClick = onClose,
						tint = colors.labelSecondary,
						iconSize = dims.iconSm,
						containerSize = dims.rightTabHeight,
					) { tint, size -> DshRightSidebarCollapseIcon(tint, size) }
					}
				}
				if (activeTab.kind != NativeRightTabKind.GUIDE && activeTab.kind != NativeRightTabKind.FILES) {
					DshHairlineDivider(color = colors.borderL3)
				}

				when (activeTab.kind) {
					NativeRightTabKind.GUIDE -> NativeRightGuide(
						modifier = Modifier.weight(1f).fillMaxWidth().glassBackdropSource(rightBackdrop),
						tools = pluginRightTabs,
						onListShells = actions.shells,
						onOpen = { kind, shell ->
							if (kind == NativeRightTabKind.TERMINAL) actions.launches.request(shell)
							actions.open(kind, activeTab.id)
						},
						onPlugin = { actions.openPlugin(it, activeTab.id) },
						onBrowse = onBrowsePlugins,
						onCreate = onCreatePluginDraft,
					)
					NativeRightTabKind.INSPECTOR -> NativeSessionInspectorPane(
						state = state,
						isOpen = isOpen,
						onJumpToSeq = onJumpToSeq,
						onLoadOlder = onLoadOlder,
						modifier = Modifier.weight(1f).fillMaxWidth(),
					)

					NativeRightTabKind.FILES -> {
						Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
							// Official 38dp FilesBody header: PathLabel + [↻] + [🔍] + [🗂️ | ⌄].
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.height(dims.filesHeaderHeight)
									.padding(start = spacing.xl, end = spacing.sm),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								DshPathLabel(
									path = rootPath.orEmpty(),
									modifier = Modifier.weight(1f).dshResizeViewport(),
								)
								DshIconButton(
									contentDesc = "重新读取",
									enabled = !state.isLoadingWorkspaceFiles,
									onClick = actions.retry,
									tint = colors.labelSecondary,
									iconSize = dims.iconSm,
									containerSize = dims.sidebarActionButtonSize,
								) { tint, size -> DshRefreshIcon(tint, size) }
								Box(
									modifier = Modifier
										.size(dims.sidebarActionButtonSize)
										.clip(shapes.sm)
										.background(if (filesSearchOpen) colors.interactiveBgHover else colors.transparent)
										.clickable {
											filesSearchOpen = !filesSearchOpen
											if (!filesSearchOpen && state.workspaceSearchQuery.isNotEmpty()) {
												onSearchFiles("")
											}
										}
										.semantics {
											role = Role.Button
											contentDescription = "搜索文件"
										},
									contentAlignment = Alignment.Center,
								) {
									DshSearchIcon(
										color = if (filesSearchOpen) colors.labelPrimary else colors.labelSecondary,
										size = dims.iconSm,
									)
								}
								Box {
									Row(
										modifier = Modifier
											.height(dims.openTargetButtonHeight)
											.clip(shapes.sm)
											.border(dshHairlineWidth(), colors.borderL3, shapes.sm)
											.background(colors.bgLayer1)
											.clickable { openTargetMenuOpen = !openTargetMenuOpen }
											.padding(horizontal = spacing.sm)
											.semantics { contentDescription = "打开工作区菜单" },
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.spacedBy(spacing.xs),
									) {
										DshFilledFolderTabIcon(size = dims.iconSm)
										Box(
											modifier = Modifier
												.width(dshHairlineWidth())
												.height(dims.rightTabDividerHeight)
												.background(colors.borderL3),
										)
										DshChevronDownIcon(color = colors.labelSecondary, size = dims.iconXs)
									}
									DshAnchoredPopover(
										expanded = openTargetMenuOpen,
										onDismissRequest = { openTargetMenuOpen = false },
										width = dims.popoverNarrowWidth,
										alignEnd = true,
									) {
										DshMenuRow(
											label = "复制工作区路径",
											enabled = !rootPath.isNullOrBlank(),
											leadingIcon = { DshCopyIcon(it, dims.iconSm) },
											onClick = {
												openTargetMenuOpen = false
												if (!rootPath.isNullOrBlank()) {
													copyToClipboard("workspace-path", rootPath, "已复制工作区路径")
												}
											},
										)
										DshMenuRow(
											label = "在终端中打开",
											leadingIcon = { DshApiTerminalIcon(it, dims.iconSm) },
											onClick = {
												openTargetMenuOpen = false
												actions.open(NativeRightTabKind.TERMINAL, activeTab.id)
											},
										)
										DshMenuDivider()
										DshMenuRow(
											label = "显示隐藏项",
											trailing = {
												if (state.showHiddenWorkspaceFiles) DshCheckIcon(colors.stateBusinessPrimary, dims.iconSm)
											},
											onClick = {
												openTargetMenuOpen = false
												actions.toggleHidden()
											},
										)
									}
								}
							}
							DshHairlineDivider(color = colors.borderL3)

							// Search bar hidden by default, toggled only via 🔍.
							if (filesSearchOpen) {
								Box(
									modifier = Modifier
										.fillMaxWidth()
										.padding(horizontal = spacing.md, vertical = spacing.xs),
								) {
									DshTextField(
										value = state.workspaceSearchQuery,
										onValueChange = onSearchFiles,
										placeholder = "搜索文件",
										compact = true,
										focusRequester = filesSearchFocusRequester,
										leading = { DshSearchIcon(colors.labelTertiary, dims.iconSm) },
										trailing = {
											if (state.workspaceSearchQuery.isNotEmpty()) {
												DshIconButton(
													contentDesc = "清空搜索",
													onClick = { onSearchFiles("") },
													tint = colors.labelTertiary,
													iconSize = dims.iconSm,
													containerSize = dims.codeToolbarIconButtonSize,
												) { tint, size -> DshCloseFillIcon(tint, size) }
											}
										},
									)
								}
							}

							if (!split || activeTab.id == state.activeRightTabId) WorkspaceDownloadStatus(state, actions)

							if (filesSearchOpen && state.workspaceSearchQuery.isNotBlank()) {
								val results = state.workspaceSearchResult?.matches.orEmpty()
								val warning = when {
									state.workspaceSearchResult?.incomplete == true -> "部分目录未能搜索，结果可能不完整"
									state.workspaceSearchResult?.truncated == true -> "仅显示部分结果，请缩小搜索范围"
									else -> null
								}
								if (warning != null) BasicText(
									warning, style = typography.caption12(colors.stateWarningPrimary),
									modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
								)
								when {
									state.workspaceSearchError != null -> Column(Modifier.padding(spacing.lg)) {
										BasicText(state.workspaceSearchError, style = typography.caption12(colors.stateErrorPrimary))
										DshButton("重试", onClick = { onSearchFiles(state.workspaceSearchQuery) }, variant = DshButtonVariant.Ghost)
									}
									state.isSearchingWorkspaceFiles -> Row(
										horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										verticalAlignment = Alignment.CenterVertically,
										modifier = Modifier.padding(spacing.lg),
									) {
										DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
										BasicText("搜索中…", style = typography.caption12(colors.labelSecondary))
									}
									results.isEmpty() -> BasicText(
										if (warning == null) "没有匹配项" else "已搜索的目录中没有匹配项",
										style = typography.caption12(colors.labelTertiary),
										modifier = Modifier.padding(spacing.lg),
									)
									else -> Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
										BasicText(
											text = "${results.size} 个结果",
											style = typography.caption12(colors.labelTertiary),
											modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
										)
										LazyColumn(
											modifier = Modifier
												.weight(1f)
												.fillMaxWidth()
												.glassBackdropSource(rightBackdrop)
												.padding(horizontal = spacing.xs, vertical = spacing.xs),
										) {
											items(results, key = { it.path }) { match ->
												val isDir = match.type == "directory"
												val resolved = joinWorkspacePath(rootPath, match.path)
												val highlighted = remember(match.path, state.workspaceSearchQuery, colors.stateBusinessPrimary) {
													highlightSearchMatch(match.path, state.workspaceSearchQuery.trim(), colors.stateBusinessPrimary)
												}
												Row(
													modifier = Modifier
														.fillMaxWidth()
														.clip(shapes.md)
														.clickable {
															if (isDir) {
																filesSearchOpen = false
																onSearchFiles("")
																actions.toggleDirectory(
																	NativeWorkspaceFileEntry(match.path.substringAfterLast('/'), resolved, "directory"),
																)
															} else {
																openPreview(resolved)
															}
														}
														.padding(horizontal = dims.fileTreeRowHorizPad, vertical = dims.fileTreeRowVertPad),
													verticalAlignment = Alignment.CenterVertically,
													horizontalArrangement = Arrangement.spacedBy(dims.fileTreeIconGap),
												) {
													if (isDir) {
														DshFolderIcon(color = colors.labelTertiary, size = dims.fileTreeGlyphSize)
													} else {
														DshFileTypeIcon(fileName = match.path, size = dims.fileTreeGlyphSize)
													}
													BasicText(
														text = highlighted,
														modifier = Modifier.weight(1f),
														style = typography.secondary13(colors.labelPrimary),
														maxLines = 1,
														overflow = TextOverflow.Ellipsis,
													)
													if (match.type == "file") WorkspaceDownloadButton(downloadEntry(resolved), canDownload, ::download)
												}
											}
										}
									}
								}
							} else {
								when {
									state.isLoadingWorkspaceFiles && treeRows.isEmpty() -> {
										Box(modifier = Modifier.fillMaxWidth().padding(spacing.xxl), contentAlignment = Alignment.Center) {
											Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
												DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
												BasicText("正在读取…", style = typography.secondary13(colors.labelSecondary))
											}
										}
									}
									state.workspaceFilesError != null && treeRows.isEmpty() -> {
										Box(modifier = Modifier.fillMaxWidth().padding(spacing.lg)) {
											DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.lg) {
												BasicText("无法读取此目录，请重试", style = typography.secondary13(colors.stateErrorPrimary))
												Spacer(Modifier.height(spacing.md))
												DshButton(label = NativeStrings.retry, onClick = actions.retry, variant = DshButtonVariant.Outline, size = DshButtonSize.Sm)
											}
										}
									}
									treeRows.isEmpty() -> {
										Box(modifier = Modifier.fillMaxWidth().padding(spacing.xxl), contentAlignment = Alignment.Center) {
											BasicText(
												text = if (state.workspaceRootPath == null && rootPath == null) "这个会话没有工作区目录。" else "空目录",
												style = typography.secondary13(colors.labelTertiary),
											)
										}
									}
									else -> {
										// File names are single-line. Reveal the same layer as the
										// divider moves instead of remeasuring every icon and label.
										LazyColumn(
											modifier = Modifier
												.weight(1f)
												.fillMaxWidth()
												.dshResizeViewport()
												.glassBackdropSource(rightBackdrop)
												.background(colors.bgBase)
												.padding(horizontal = spacing.xs, vertical = spacing.xs),
										) {
											items(treeRows, key = { it.entry.path }) { row ->
												val isDir = row.entry.type == "directory"
												val isFile = row.entry.type == "file"
												val isHiddenDot = row.entry.name.startsWith(".")
												val isCurrent = !isDir && state.workspaceFilePreviewPath == row.entry.path
												Box(modifier = Modifier.fillMaxWidth()) {
													Column(modifier = Modifier.fillMaxWidth()) {
														Row(
															modifier = Modifier
																.fillMaxWidth()
																.padding(start = dims.fileTreeIndentStep * row.depth)
																.clip(shapes.md)
																.background(if (isCurrent) colors.interactiveBgActive else colors.transparent)
																.combinedClickable(
																	enabled = isDir || isFile,
																	onClick = {
																		if (isDir) actions.toggleDirectory(row.entry)
																		else if (isFile) openPreview(row.entry.path)
																	},
																	onLongClick = { rowMenuEntry = row.entry },
																)
																.padding(horizontal = dims.fileTreeRowHorizPad, vertical = if (isFile) spacing.xxs else dims.fileTreeRowVertPad),
															verticalAlignment = Alignment.CenterVertically,
															horizontalArrangement = Arrangement.spacedBy(dims.fileTreeIconGap),
														) {
															if (isDir) {
																if (row.expanded) DshFolderOpenIcon(colors.labelTertiary, dims.fileTreeGlyphSize)
																else DshFolderIcon(colors.labelTertiary, dims.fileTreeGlyphSize)
															} else {
																DshFileTypeIcon(fileName = row.entry.name, size = dims.fileTreeGlyphSize)
															}
															BasicText(
																text = row.entry.name,
																style = typography.secondary13(
																	when {
																		!isDir && !isFile -> colors.labelTertiary
																		isHiddenDot -> colors.labelSecondary
																		else -> colors.labelPrimary
																	},
																),
																maxLines = 1,
																overflow = TextOverflow.Ellipsis,
																modifier = Modifier.weight(1f),
															)
															if (isFile) WorkspaceDownloadButton(row.entry, canDownload, ::download)
														}
														if (row.loading) {
															Row(
																modifier = Modifier.padding(
																	start = dims.fileTreeIndentStep * (row.depth + 1) + dims.fileTreeRowHorizPad,
																	top = spacing.xxs,
																	bottom = spacing.xxs,
																),
																verticalAlignment = Alignment.CenterVertically,
																horizontalArrangement = Arrangement.spacedBy(spacing.xs),
															) {
																DshSpinningArc(size = dims.iconXs, color = colors.labelTertiary)
																BasicText("正在读取…", style = typography.caption12(colors.labelTertiary))
															}
														} else if (row.failed != null) {
															BasicText(
																text = "无法读取此目录，请重试",
																style = typography.caption12(colors.stateErrorPrimary),
																modifier = Modifier.padding(
																	start = dims.fileTreeIndentStep * (row.depth + 1) + dims.fileTreeRowHorizPad,
																	top = spacing.xxs,
																	bottom = spacing.xxs,
																),
															)
														}
													}
													DshAnchoredPopover(
														expanded = rowMenuEntry?.path == row.entry.path,
														onDismissRequest = { rowMenuEntry = null },
														width = dims.popoverNarrowWidth,
														alignEnd = true,
													) {
														if (isFile) {
															DshMenuRow(
																label = "在侧边栏打开",
																onClick = {
																	rowMenuEntry = null
																	openPreview(row.entry.path)
																},
															)
														}
														DshMenuRow(
															label = "复制文件路径",
															leadingIcon = { DshCopyIcon(it, dims.iconSm) },
															onClick = {
																rowMenuEntry = null
																copyToClipboard("file-path", row.entry.path, "已复制文件路径")
															},
														)
														if (isFile) {
															DshMenuRow(
																label = "下载到本地",
																enabled = canDownload,
																leadingIcon = { DshDownloadIcon(it, dims.iconSm) },
																onClick = {
																	rowMenuEntry = null
																	download(row.entry)
																},
															)
														}
													}
												}
											}
											if (hasHiddenEntries) {
												item(key = "__hidden_hint__") {
													BasicText(
														text = "隐藏项未显示",
														style = typography.micro11(colors.labelCaption),
														modifier = Modifier
															.fillMaxWidth()
															.clickable { actions.toggleHidden() }
															.padding(horizontal = spacing.lg, vertical = spacing.sm),
													)
												}
											}
										}
									}
								}
							}
						}
					}

					NativeRightTabKind.FILE_PREVIEW -> {
						val path = activeTab.filePath
						val preview = path?.let { state.filePreviewsByPath[it] }
						val textPreview = preview?.text
						val imageBytes = preview?.imageBytes
						val pdfBytes = preview?.pdfBytes
						val bitmap = remember(imageBytes) {
							imageBytes?.let { bytes ->
								runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
							}
						}
						val isMarkdown = path?.endsWith(".md", ignoreCase = true) == true || preview?.isMarkdownPreview == true
						val extLower = remember(path) { path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty() }
						val skipSyntaxHighlight = extLower == "txt" || extLower == "log"
						val viewerModes = remember(isMarkdown) {
							if (isMarkdown) listOf(FileViewerMode.MARKDOWN, FileViewerMode.CODE)
							else listOf(FileViewerMode.CODE)
						}
						var viewerMode by remember(path, isMarkdown) { mutableStateOf(if (isMarkdown) FileViewerMode.MARKDOWN else FileViewerMode.CODE) }
						var viewerMenuOpen by remember { mutableStateOf(false) }
						var findInFileOpen by remember(path) { mutableStateOf(false) }
						var findInFileQuery by remember(path) { mutableStateOf("") }
						var copiedAll by remember(path) { mutableStateOf(false) }
						var imgScale by remember(path) { mutableFloatStateOf(1f) }
						var imgOffsetX by remember(path) { mutableFloatStateOf(0f) }
						var imgOffsetY by remember(path) { mutableFloatStateOf(0f) }
						val codeListState = rememberLazyListState()
						val totalLines = remember(textPreview?.text) { textPreview?.text?.count { it == '\n' }?.plus(1) ?: 0 }
						val nearBottom by remember(totalLines) {
							derivedStateOf {
								val lastVisible = codeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
								totalLines > 0 && lastVisible >= totalLines - 24
							}
						}
						LaunchedEffect(isOpen, path, nearBottom, textPreview?.eof, preview?.isLoading) {
							if (isOpen && nearBottom && textPreview != null && !textPreview.eof &&
								!preview.isLoading && preview.error == null
							) {
								actions.more(preview.path)
							}
						}
						LaunchedEffect(copiedAll) {
							if (copiedAll) {
								delay(1_500L)
								copiedAll = false
							}
						}

						Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
							if (path != null) {
								Row(
									modifier = Modifier
										.fillMaxWidth()
										.height(dims.filesHeaderHeight)
										.padding(start = spacing.xl, end = spacing.sm),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.xs),
								) {
									DshPathLabel(path = path, modifier = Modifier.weight(1f))
									if (textPreview != null && viewerModes.size > 1) {
										Box {
											Row(
												modifier = Modifier
													.height(dims.openTargetButtonHeight)
													.clip(shapes.sm)
													.background(colors.selectorBg)
													.clickable { viewerMenuOpen = !viewerMenuOpen }
													.padding(horizontal = spacing.sm),
												verticalAlignment = Alignment.CenterVertically,
												horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
											) {
												BasicText(viewerMode.label, style = typography.caption12(colors.labelPrimary))
												DshChevronDownIcon(colors.labelSecondary, dims.iconXs)
											}
											DshAnchoredPopover(
												expanded = viewerMenuOpen,
												onDismissRequest = { viewerMenuOpen = false },
												width = dims.popoverNarrowWidth,
												alignEnd = true,
											) {
												viewerModes.forEach { mode ->
													DshMenuRow(
														label = mode.label,
														selected = mode == viewerMode,
														onClick = {
															viewerMode = mode
															viewerMenuOpen = false
														},
													)
												}
											}
										}
									}
									if (textPreview != null || bitmap != null || pdfBytes != null || preview?.isLoading == true) {
										WorkspaceDownloadButton(downloadEntry(path), canDownload, ::download)
									}
									DshIconButton(
										contentDesc = "重新读取",
										onClick = { actions.reload(path) },
										tint = colors.labelSecondary,
										iconSize = dims.iconSm,
										containerSize = dims.sidebarActionButtonSize,
									) { tint, size -> DshRefreshIcon(tint, size) }
									DshIconButton(
										contentDesc = "在文件树中查看",
										onClick = { actions.open(NativeRightTabKind.FILES, activeTab.id) },
										tint = colors.labelSecondary,
										iconSize = dims.iconSm,
										containerSize = dims.sidebarActionButtonSize,
									) { tint, size -> DshFolderIcon(tint, size) }
								}
								DshHairlineDivider(color = colors.borderL3)
							}

							if (!split || activeTab.id == state.activeRightTabId) WorkspaceDownloadStatus(state, actions)
							when {
								preview?.isLoading == true && textPreview == null && bitmap == null && pdfBytes == null -> {
									Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
										Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
											DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
											BasicText("正在读取…", style = typography.secondary13(colors.labelSecondary))
										}
									}
								}
								pdfBytes != null -> {
									NativePdfBytesPreviewPane(
										pdfBytes = pdfBytes,
										cacheKey = path.orEmpty(),
										modifier = Modifier
											.weight(1f)
											.fillMaxWidth()
											.glassBackdropSource(rightBackdrop),
									)
								}
								bitmap != null -> {
									Box(
										modifier = Modifier
											.weight(1f)
											.fillMaxWidth()
											.glassBackdropSource(rightBackdrop)
											.pointerInput(path) {
												detectTransformGestures { _, pan, zoom, _ ->
													val next = (imgScale * zoom).coerceIn(1f, 4f)
													imgScale = next
													if (next > 1f) {
														imgOffsetX += pan.x
														imgOffsetY += pan.y
													} else {
														imgOffsetX = 0f
														imgOffsetY = 0f
													}
												}
											}
											.padding(spacing.lg),
										contentAlignment = Alignment.Center,
									) {
										Image(
											bitmap = bitmap,
											contentDescription = path,
											contentScale = ContentScale.Fit,
											modifier = Modifier
												.fillMaxWidth()
												.clip(shapes.md)
												.graphicsLayer(
													scaleX = imgScale,
													scaleY = imgScale,
													translationX = imgOffsetX,
													translationY = imgOffsetY,
												),
										)
									}
								}
								textPreview == null -> {
									Box(modifier = Modifier.fillMaxSize().padding(spacing.xl), contentAlignment = Alignment.Center) {
										Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
											if (path != null) {
												Box(modifier = Modifier.alpha(0.55f)) {
													DshFileTypeIcon(fileName = path, size = dims.pluginRailArtworkSize)
												}
											}
											BasicText(
												text = preview?.error ?: "该格式文件暂时无法预览",
												style = typography.secondary13(colors.labelSecondary),
											)
											if (path != null) {
												DshButton(
													label = "下载到本地",
													enabled = canDownload,
													variant = DshButtonVariant.Outline,
													size = DshButtonSize.Sm,
													leadingIcon = { DshDownloadIcon(it, dims.iconSm) },
													onClick = { download(downloadEntry(path)) },
												)
											}
										}
									}
								}
								isMarkdown && viewerMode == FileViewerMode.MARKDOWN -> {
									Column(
										modifier = Modifier
											.weight(1f)
											.fillMaxWidth()
											.glassBackdropSource(rightBackdrop)
											.verticalScroll(rememberScrollState())
											.padding(spacing.lg),
									) {
										NativeMarkdownView(markdown = textPreview.text, codeFontSizeSp = codeFontSizeSp)
										if (!textPreview.eof) {
											Spacer(Modifier.height(spacing.md))
											DshButton(
												label = if (preview.isLoading) "加载中…" else "加载更多",
												variant = DshButtonVariant.Outline,
												size = DshButtonSize.Sm,
												onClick = { actions.more(preview.path) },
											)
										}
									}
								}
								else -> {
									val lines = remember(textPreview.text) { textPreview.text.split('\n') }
									val hScrollState = rememberScrollState()
									val langLabel = remember(path) {
										path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.ifBlank { "text" } ?: "text"
									}
									val codeStyle = remember(codeFontSizeSp, colors.labelPrimary) {
										typography.code11(colors.labelPrimary).copy(
											fontSize = codeFontSizeSp.sp,
											lineHeight = (codeFontSizeSp + 6).sp,
										)
									}
									val matchCount = remember(lines, findInFileQuery) {
										if (findInFileQuery.isBlank()) 0
										else lines.count { it.contains(findInFileQuery, ignoreCase = true) }
									}
									Column(
										modifier = Modifier
											.weight(1f)
											.fillMaxWidth()
											.glassBackdropSource(rightBackdrop)
											.background(colors.bgBase),
									) {
										// CodeViewer sub-toolbar
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.height(dims.rightTabHeight + spacing.xs)
												.padding(horizontal = spacing.md),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											BasicText(
												text = langLabel,
												style = typography.codeBanner11(colors.labelTertiary),
												modifier = Modifier.weight(1f),
											)
											DshIconButton(
												contentDesc = "在文件中查找",
												onClick = { findInFileOpen = !findInFileOpen },
												tint = if (findInFileOpen) colors.labelPrimary else colors.labelTertiary,
												iconSize = dims.iconSm,
												containerSize = dims.codeToolbarIconButtonSize,
											) { tint, size -> DshSearchIcon(tint, size) }
											DshIconButton(
												contentDesc = "复制全文",
												onClick = {
													val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
													cm.setPrimaryClip(ClipData.newPlainText("file", textPreview.text))
													copiedAll = true
												},
												tint = if (copiedAll) colors.stateSuccessPrimary else colors.labelTertiary,
												iconSize = dims.iconSm,
												containerSize = dims.codeToolbarIconButtonSize,
											) { tint, size -> if (copiedAll) DshCheckIcon(tint, size) else DshCopyIcon(tint, size) }
										}
										if (findInFileOpen) {
											Row(
												modifier = Modifier
													.fillMaxWidth()
													.padding(horizontal = spacing.md, vertical = spacing.xs),
												verticalAlignment = Alignment.CenterVertically,
												horizontalArrangement = Arrangement.spacedBy(spacing.sm),
											) {
												DshTextField(
													value = findInFileQuery,
													onValueChange = { findInFileQuery = it },
													placeholder = "查找内容",
													compact = true,
													modifier = Modifier.weight(1f),
													trailing = {
														if (findInFileQuery.isNotEmpty()) {
															DshIconButton(
																contentDesc = "清空",
																onClick = { findInFileQuery = "" },
																tint = colors.labelTertiary,
																iconSize = dims.iconXs,
																containerSize = dims.codeToolbarIconButtonSize,
															) { tint, size -> DshCloseFillIcon(tint, size) }
														}
													},
												)
												if (findInFileQuery.isNotBlank()) {
													BasicText("$matchCount 行", style = typography.micro11(colors.labelTertiary))
												}
											}
										}
										DshHairlineDivider(color = colors.borderL2)
										// Sticky left line-number column outside horizontal scroll!
										Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
											LazyColumn(
												state = codeListState,
												modifier = Modifier.weight(1f).fillMaxHeight(),
											) {
												items(lines.size) { idx ->
													val line = lines[idx]
													val isHit = findInFileQuery.isNotBlank() && line.contains(findInFileQuery, ignoreCase = true)
													Row(
														modifier = Modifier
															.fillMaxWidth()
															.background(if (isHit) colors.stateWarningSurface else colors.transparent),
													) {
														BasicText(
															text = (textPreview.offset + idx).toString(),
															style = typography.micro10(colors.labelCaption),
															modifier = Modifier
																.width(dims.codeViewerLineNoWidth)
																.padding(start = spacing.sm, end = spacing.sm, top = spacing.xxs, bottom = spacing.xxs),
														)
														Box(
															modifier = Modifier
																.weight(1f)
																.horizontalScroll(hScrollState)
																.padding(end = spacing.md, top = spacing.xxs, bottom = spacing.xxs),
														) {
															if (skipSyntaxHighlight) {
																BasicText(text = line, style = codeStyle, softWrap = false)
															} else {
																val highlighted = remember(line, colors) { highlightShikiLine(line, colors) }
																BasicText(text = highlighted, style = codeStyle, softWrap = false)
															}
														}
													}
												}
												if (!textPreview.eof && preview.error != null) {
													item(key = "__retry_more__") {
														DshButton("读取失败，点击重试", onClick = { actions.more(preview.path) })
													}
												} else if (!textPreview.eof && preview.isLoading) {
													item(key = "__loading_more__") {
														Row(
															modifier = Modifier.padding(spacing.md),
															horizontalArrangement = Arrangement.spacedBy(spacing.xs),
															verticalAlignment = Alignment.CenterVertically,
														) {
															DshSpinningArc(size = dims.iconXs, color = colors.labelTertiary)
															BasicText("正在加载更多…", style = typography.micro11(colors.labelTertiary))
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

					NativeRightTabKind.TERMINAL -> {
						NativeTerminalTabPane(
							sessionId = sessionId,
							launches = actions.launches,
							codeFontSizeSp = terminalFontSizeSp,
							onListTerminals = actions.terminals,
							onListShells = actions.shells,
							onCreateTerminal = actions.createTerminal,
							onCloseTerminal = actions.closeTerminal,
							onAttachTerminal = actions.attachTerminal,
							modifier = Modifier.weight(1f).fillMaxWidth(),
						)
					}

					NativeRightTabKind.BROWSER -> {
						val recentUrls = remember(state.snapshot?.messages) {
							val urlRegex = Regex("""https?://[^\s<>"')\]`]+""")
							state.snapshot?.messages.orEmpty().asReversed().asSequence()
								.flatMap { m -> urlRegex.findAll(m.text).map { it.value } }
								.distinct().take(4).toList()
						}
						NativeBrowserTabPane(
							gatewayOrigin = gatewayOrigin,
							client = browser,
							recentUrls = recentUrls,
							onTitleChange = actions.browserTitle,
							modifier = Modifier.weight(1f).fillMaxWidth(),
						)
					}

					NativeRightTabKind.PLUGIN_EXTENSION -> {
						val extKindId = activeTab.extensionKindId
						if (!isOpen) {
							Box(modifier = Modifier.weight(1f).fillMaxWidth())
						} else if (connectionConfig != null && !sessionId.isNullOrBlank() && !extKindId.isNullOrBlank()) {
							NativePluginWebIsland(
								config = connectionConfig,
								target = NativePluginIslandTarget.RightSidebarTab(
									tabKindId = extKindId,
									title = activeTab.title,
									sessionId = sessionId,
								),
								chatFontSizeSp = chatFontSizeSp,
								onNavigateToSession = onNavigateFromPluginToSession,
								onLiveCatalogHarvested = onLivePluginCatalogHarvested,
								onExit = { actions.close(activeTab.id) },
								modifier = Modifier.weight(1f).fillMaxWidth(),
							)
						} else {
							Box(
								modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl),
								contentAlignment = Alignment.Center,
							) {
								BasicText(
									text = "请先打开一个会话以加载此插件标签页",
									style = typography.secondary13(colors.labelTertiary),
								)
							}
						}
					}

					NativeRightTabKind.TIMELINE -> {
						var subTab by remember { mutableStateOf(TimelineSubTab.TREES) }
						val timeline = state.projections.timeline
						val trees = timeline?.trees.orEmpty()
						val reports = timeline?.reports.orEmpty()
						val reportCount = reports.count { it.source != "no-activity" }
						Column(
							modifier = Modifier
								.weight(1f)
								.fillMaxWidth()
								.glassBackdropSource(rightBackdrop)
								.background(colors.bgBase),
						) {
							Column(
								modifier = Modifier
									.fillMaxWidth()
									.padding(horizontal = spacing.xl, vertical = spacing.md),
								verticalArrangement = Arrangement.spacedBy(spacing.xxs),
							) {
								BasicText("时间线", style = typography.bodyStrong14(colors.labelPrimary))
								BasicText("任务树与定时报告", style = typography.caption12(colors.labelTertiary))
							}
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.padding(horizontal = spacing.xl),
								horizontalArrangement = Arrangement.spacedBy(dims.chatTabGap),
							) {
								TimelineSubTab.entries.forEach { tab ->
									val selected = tab == subTab
									Column(
										modifier = Modifier
											.width(IntrinsicSize.Max)
											.clickable { subTab = tab },
										horizontalAlignment = Alignment.CenterHorizontally,
									) {
										Row(
											modifier = Modifier.padding(vertical = spacing.sm),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											BasicText(
												text = tab.label,
												style = typography.secondary13(
													if (selected) colors.stateBusinessPrimary else colors.labelTertiary,
												).copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
											)
											if (tab == TimelineSubTab.REPORTS && reportCount > 0) {
												BasicText(
													text = reportCount.toString(),
													style = typography.micro11(colors.labelTertiary),
												)
											}
										}
										Box(
											modifier = Modifier
												.fillMaxWidth()
												.height(dims.tabUnderlineHeight)
												.background(if (selected) colors.stateBusinessPrimary else colors.transparent),
										)
									}
								}
							}
							DshHairlineDivider(color = colors.borderL3)

							when (subTab) {
								TimelineSubTab.TREES -> {
									if (trees.isEmpty()) {
										Box(
											modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xxl),
											contentAlignment = Alignment.Center,
										) {
											Column(
												horizontalAlignment = Alignment.CenterHorizontally,
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												BasicText("还没有任务树", style = typography.bodyStrong14(colors.labelPrimary))
												BasicText(
													"把需要多步完成的任务交给智能体，它会在这里列出任务和进度；简单回复不会建任务树",
													style = typography.caption12(colors.labelTertiary),
												)
											}
										}
									} else {
										var chosenTree by remember(timeline?.activeTreeId) { mutableStateOf(timeline?.activeTreeId) }
										val index = trees.indexOfFirst { it.id == chosenTree }.coerceAtLeast(0)
										val tree = trees[index]
										val progress = remember(tree.tasks) { measureNativeTasks(tree.tasks) }
										var collapsed by remember(sessionId, tree.id) { mutableStateOf(emptySet<String>()) }
										val rows = remember(progress, collapsed) { progress.visibleRows(collapsed) }
										Row(
											modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl, vertical = spacing.md),
											verticalAlignment = Alignment.CenterVertically,
										) {
											DshIconButton("上一棵任务树", enabled = index > 0, onClick = { chosenTree = trees[index - 1].id }) { c, s -> DshBackIcon(c, s) }
											Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
												BasicText(trees[index].title, style = typography.body14(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
												BasicText("${index + 1} / ${trees.size}", style = typography.micro11(colors.labelSecondary))
											}
											DshIconButton("下一棵任务树", enabled = index < trees.lastIndex, onClick = { chosenTree = trees[index + 1].id }) { c, s -> DshChevronRightIcon(c, s) }
										}
										LazyColumn(
											modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.lg),
											verticalArrangement = Arrangement.spacedBy(spacing.lg),
										) {
											item(key = "tree:${tree.id}") {
												Column(
													modifier = Modifier
														.fillMaxWidth()
														.clip(shapes.lg)
														.background(if (progress.overall.status == "done") colors.stateSuccessPrimary.copy(alpha = .04f) else colors.bgLayer1)
														.padding(spacing.lg),
													verticalArrangement = Arrangement.spacedBy(spacing.sm),
												) {
													Row(
														modifier = Modifier.fillMaxWidth(),
														horizontalArrangement = Arrangement.SpaceBetween,
														verticalAlignment = Alignment.CenterVertically,
													) {
														BasicText("进度", style = typography.secondaryStrong13(colors.labelPrimary), modifier = Modifier.weight(1f))
														BasicText(
															text = progress.label,
															style = typography.display24(colors.labelPrimary),
														)
													}
													DshSegmentedTaskProgressBar(
														doneFraction = progress.done.toFloat(),
														activeFraction = progress.active.toFloat(),
														blockedFraction = progress.blocked.toFloat(),
														modifier = Modifier.fillMaxWidth(),
													)
													BasicText("${progress.completed}/${progress.count} 项任务已完成", style = typography.micro11(colors.labelSecondary))
												}
											}
											items(rows, key = { "task:${tree.id}:${it.task.id}" }) { row ->
												val id = row.task.id
												NativeTimelineTaskRow(row, progress.byId.getValue(id), id in collapsed) {
													collapsed = if (id in collapsed) collapsed - id else collapsed + id
												}
											}
										}
									}
								}
								TimelineSubTab.REPORTS -> {
									if (reports.isEmpty()) {
										Box(
											modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xxl),
											contentAlignment = Alignment.Center,
										) {
											BasicText("这个时间范围内还没有报告", style = typography.secondary13(colors.labelTertiary))
										}
									} else {
										LazyColumn(
											modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.lg),
											verticalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											items(reports, key = { it.id }) { report ->
												Column(
													modifier = Modifier
														.fillMaxWidth()
														.clip(shapes.lg)
														.background(colors.bgLayer1)
														.border(dshHairlineWidth(), colors.borderL2, shapes.lg)
														.padding(spacing.md),
													verticalArrangement = Arrangement.spacedBy(spacing.xs),
												) {
													val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
													BasicText(
														text = "${fmt.format(Date(report.startMs))} – ${fmt.format(Date(report.endMs))}",
														style = typography.microStrong11(colors.labelTertiary),
													)
													report.progressItems.forEach { item ->
														BasicText("• $item", style = typography.caption12(colors.labelPrimary))
													}
													report.uncertainties.forEach { item ->
														BasicText("? $item", style = typography.caption12(colors.stateWarningPrimary))
													}
													if (report.userActions.isNotEmpty()) {
														BasicText("你可以做的事", style = typography.captionStrong12(colors.labelPrimary))
														report.userActions.forEach { action ->
															BasicText("• $action", style = typography.caption12(colors.labelPrimary))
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

			// A single stall control for the whole dock.
			if (lastPane) Box(
				modifier = Modifier
					.align(Alignment.BottomEnd)
					.padding(spacing.xl),
			) {
				Box(
					modifier = Modifier
						.size(dims.floatingDiagSize)
						.shadow(elevation = dims.elevationSoft, shape = CircleShape)
						.clip(CircleShape)
						.background(colors.buttonFloatingFill)
						.border(dshHairlineWidth(), colors.borderL2, CircleShape)
						.clickable {
							diagPopoverOpen = !diagPopoverOpen
							if (diagPopoverOpen) actions.refreshStalls()
						}
						.semantics {
							role = Role.Button
							contentDescription = "NodeJS 诊断与 Host CPU 采样"
						},
					contentAlignment = Alignment.Center,
				) {
					DshGaugeIcon(color = colors.labelPrimary, size = dims.iconMd)
				}
				DshAnchoredPopover(
					expanded = diagPopoverOpen,
					onDismissRequest = { diagPopoverOpen = false },
					width = dims.popoverCompactWidth,
					preferAbove = true,
					alignEnd = true,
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
							BasicText("卡顿采样", style = typography.secondaryStrong13(colors.labelPrimary))
							DshIconButton(
								contentDesc = "刷新",
								enabled = !state.isLoadingStallCaptures,
								onClick = actions.refreshStalls,
								tint = colors.labelSecondary,
								iconSize = dims.iconSm,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshRefreshIcon(tint, size) }
						}
						DshHairlineDivider(color = colors.borderL2)
						when {
							state.isLoadingStallCaptures -> Row(
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
								verticalAlignment = Alignment.CenterVertically,
							) {
								DshSpinningArc(size = dims.iconXs, color = colors.labelTertiary)
								BasicText("读取中…", style = typography.caption12(colors.labelTertiary))
							}
							state.stallCaptureError != null -> {
								BasicText(state.stallCaptureError, style = typography.caption12(colors.stateWarningPrimary))
							}
							state.stallCaptures.isEmpty() -> {
								BasicText("暂无卡顿采样", style = typography.caption12(colors.labelTertiary))
							}
							else -> state.stallCaptures.forEach { cap ->
								val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
								Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
									BasicText(
										text = "${fmt.format(Date(cap.capturedAtMs))} · ${cap.durationMs}ms",
										style = typography.captionStrong12(colors.labelPrimary),
									)
									cap.summary?.takeIf { it.isNotBlank() }?.let {
										BasicText(it, style = typography.micro11(colors.labelTertiary), maxLines = 2, overflow = TextOverflow.Ellipsis)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockStripTabChip(
	tab: NativeRightSidebarTab,
	selected: Boolean,
	quiet: Boolean,
	onSelect: () -> Unit,
	onLongPress: () -> Unit,
	onClose: () -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	Box(
		modifier = Modifier
			.widthIn(min = dims.rightTabMinWidth, max = dims.rightTabMaxWidth)
			.height(dims.rightTabHeight)
			.clip(shapes.sm)
			.background(
				when {
					quiet -> colors.transparent
					selected -> colors.markdownTagBg
					else -> colors.transparent
				},
			)
			.combinedClickable(onClick = onSelect, onLongClick = onLongPress)
			.semantics { role = Role.Tab },
	) {
		Row(
			modifier = Modifier
				.align(Alignment.CenterStart)
				.padding(
					start = dims.fileTreeRowHorizPad,
					end = if (selected && tab.kind != NativeRightTabKind.GUIDE) dims.sidebarActionButtonSize else dims.fileTreeRowHorizPad,
				),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(dims.fileTreeIconGap),
		) {
			when (tab.kind) {
				NativeRightTabKind.TIMELINE -> DshTimelineIcon(colors.labelSecondary, dims.fileTreeGlyphSize)
				NativeRightTabKind.INSPECTOR -> DshCubeIcon(colors.labelTertiary, dims.fileTreeGlyphSize)
				NativeRightTabKind.FILES -> DshFilledFolderTabIcon(size = dims.fileTreeGlyphSize)
				NativeRightTabKind.FILE_PREVIEW -> DshFileTypeIcon(fileName = tab.filePath ?: tab.title, size = dims.fileTreeGlyphSize)
				NativeRightTabKind.TERMINAL -> DshApiTerminalIcon(if (selected) colors.labelPrimary else colors.labelTertiary, dims.fileTreeGlyphSize)
				NativeRightTabKind.BROWSER -> DshGlobeIcon(if (selected) colors.labelPrimary else colors.labelTertiary, dims.fileTreeGlyphSize)
				NativeRightTabKind.GUIDE -> DshCompassIcon(colors.labelTertiary, dims.fileTreeGlyphSize)
				NativeRightTabKind.PLUGIN_EXTENSION -> DshPluginPinwheelIcon(
					if (selected) colors.labelPrimary else colors.labelTertiary,
					dims.fileTreeGlyphSize,
				)
			}
			BasicText(
				text = tab.title,
				style = DshTheme.typography.secondary13(
					if (selected) colors.labelPrimary else colors.labelSecondary,
				).copy(fontWeight = FontWeight.Normal),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
		if (selected && tab.kind != NativeRightTabKind.GUIDE) {
			Box(
				modifier = Modifier
					.align(Alignment.CenterEnd)
					.padding(end = DshTheme.spacing.xs)
					.size(dims.iconXl)
					.clip(CircleShape)
					.clickable(onClick = onClose)
					.semantics {
						role = Role.Button
						contentDescription = "关闭标签页"
					},
				contentAlignment = Alignment.Center,
			) {
				DshCloseIcon(color = colors.labelTertiary, size = dims.iconXs)
			}
		}
	}
}

@Composable
private fun NativeTimelineTaskRow(row: NativeTaskRow, value: NativeTaskMeasure, collapsed: Boolean, toggle: () -> Unit) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val tint = when (value.status) {
		"done" -> colors.stateSuccessPrimary
		"active" -> colors.stateBusinessPrimary
		"blocked" -> colors.stateErrorPrimary
		else -> colors.labelSecondary
	}
	Row(
		modifier = Modifier.fillMaxWidth().then(if (row.group) Modifier.clickable(onClick = toggle) else Modifier)
			.padding(start = dims.treeIndentStep * row.depth.coerceAtMost(5), top = spacing.xxs, bottom = spacing.xxs),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		when {
			row.group && collapsed -> DshChevronRightIcon(tint, dims.iconSm)
			row.group -> DshChevronDownIcon(tint, dims.iconSm)
			value.status == "done" -> DshCheckIcon(tint, dims.iconSm)
			else -> Box(Modifier.size(dims.smallDotSize).clip(CircleShape).background(tint))
		}
		Column(Modifier.weight(1f)) {
			BasicText(row.task.title, style = typography.secondary13(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
			Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
				BasicText(value.statusLabel, style = typography.micro11(tint), maxLines = 1)
				if (row.task.note.isNotBlank()) BasicText(row.task.note, style = typography.micro11(colors.labelTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		DshSegmentedTaskProgressBar(
			doneFraction = value.done.toFloat(), activeFraction = value.active.toFloat(), blockedFraction = value.blocked.toFloat(),
			modifier = Modifier.width(dims.filesHeaderHeight),
		)
		BasicText(value.label, style = typography.micro11(colors.labelTertiary))
	}
}

@Composable
private fun DshPathLabel(
	path: String,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	val clean = path.trim()
	if (clean.isEmpty()) {
		BasicText(text = "", modifier = modifier, style = typography.secondary13(colors.labelTertiary))
		return
	}
	val lastSep = maxOf(clean.lastIndexOf('/'), clean.lastIndexOf('\\'))
	val prefix = if (lastSep >= 0) clean.substring(0, lastSep + 1) else ""
	val leaf = if (lastSep >= 0) clean.substring(lastSep + 1) else clean
	Row(
		modifier = modifier,
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (prefix.isNotEmpty()) {
			BasicText(
				text = prefix,
				style = typography.caption12(colors.labelTertiary),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f, fill = false),
			)
		}
		BasicText(
			text = leaf,
			style = typography.caption12(colors.labelPrimary),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}

private fun highlightSearchMatch(text: String, query: String, highlightColor: androidx.compose.ui.graphics.Color) =
	buildAnnotatedString {
		append(text)
		if (query.isEmpty()) return@buildAnnotatedString
		val idx = text.indexOf(query, ignoreCase = true)
		if (idx >= 0) {
			addStyle(
				style = SpanStyle(color = highlightColor, fontWeight = FontWeight.Medium),
				start = idx,
				end = (idx + query.length).coerceAtMost(text.length),
			)
		}
	}

private fun joinWorkspacePath(root: String?, relative: String): String {
	if (root.isNullOrBlank()) return relative
	val sep = if (root.contains('\\')) '\\' else '/'
	val trimmedRoot = root.trimEnd('/', '\\')
	val normalizedRel = relative.trimStart('/', '\\').replace('/', sep)
	return if (relative.startsWith('/') || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(relative)) {
		relative
	} else {
		"$trimmedRoot$sep$normalizedRel"
	}
}

@Composable
private fun NativePdfBytesPreviewPane(
	pdfBytes: ByteArray,
	cacheKey: String,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current

	var pageCount by remember(cacheKey, pdfBytes.size) { mutableIntStateOf(0) }
	var currentPage by remember(cacheKey, pdfBytes.size) { mutableIntStateOf(0) }
	var renderedBitmap by remember(cacheKey, pdfBytes.size) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
	var renderError by remember(cacheKey, pdfBytes.size) { mutableStateOf<String?>(null) }
	var pdfScale by remember(cacheKey) { mutableFloatStateOf(1f) }
	var pdfOffsetX by remember(cacheKey) { mutableFloatStateOf(0f) }
	var pdfOffsetY by remember(cacheKey) { mutableFloatStateOf(0f) }

	val tempFile = remember(cacheKey, pdfBytes.size) {
		runCatching {
			val dir = File(context.cacheDir, "pdf_preview").apply { mkdirs() }
			val safeHash = cacheKey.hashCode().toUInt().toString(16)
			File(dir, "doc_$safeHash.pdf").apply { writeBytes(pdfBytes) }
		}.getOrNull()
	}
	DisposableEffect(tempFile) {
		onDispose {
			runCatching { tempFile?.delete() }
		}
	}

	LaunchedEffect(tempFile, currentPage) {
		val file = tempFile
		if (file == null || !file.isFile) {
			renderError = "无法缓存 PDF 文档用于预览"
			return@LaunchedEffect
		}
		val outcome = withContext(Dispatchers.IO) {
			runCatching {
				ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
					PdfRenderer(fd).use { renderer ->
						val total = renderer.pageCount
						if (total <= 0) return@use Triple(0, null as androidx.compose.ui.graphics.ImageBitmap?, "PDF 没有可渲染的页面")
						val idx = currentPage.coerceIn(0, total - 1)
						renderer.openPage(idx).use { page ->
							val maxDim = 1600
							val scale = (maxDim.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)).coerceIn(1f, 2.5f)
							val w = (page.width * scale).toInt().coerceAtLeast(1)
							val h = (page.height * scale).toInt().coerceAtLeast(1)
							val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
							bmp.eraseColor(android.graphics.Color.WHITE)
							page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
							Triple(total, bmp.asImageBitmap(), null as String?)
						}
					}
				}
			}.getOrElse { err -> Triple(0, null, err.message ?: "PDF 渲染失败") }
		}
		pageCount = outcome.first
		renderedBitmap = outcome.second
		renderError = outcome.third
	}

	Column(modifier = modifier.fillMaxSize().background(colors.bgBase)) {
		if (pageCount > 1) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = spacing.lg, vertical = spacing.xs),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterHorizontally),
			) {
				DshButton(
					label = "上一页",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
					enabled = currentPage > 0,
					onClick = {
						currentPage = (currentPage - 1).coerceAtLeast(0)
						pdfScale = 1f; pdfOffsetX = 0f; pdfOffsetY = 0f
					},
				)
				BasicText(
					text = "第 ${currentPage + 1} / $pageCount 页",
					style = typography.captionStrong12(colors.labelSecondary),
				)
				DshButton(
					label = "下一页",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
					enabled = currentPage < pageCount - 1,
					onClick = {
						currentPage = (currentPage + 1).coerceAtMost(pageCount - 1)
						pdfScale = 1f; pdfOffsetX = 0f; pdfOffsetY = 0f
					},
				)
			}
			DshHairlineDivider(color = colors.borderL2)
		}
		Box(
			modifier = Modifier
				.weight(1f)
				.fillMaxWidth()
				.pointerInput(cacheKey, currentPage) {
					detectTransformGestures { _, pan, zoom, _ ->
						val next = (pdfScale * zoom).coerceIn(1f, 4f)
						pdfScale = next
						if (next > 1f) {
							pdfOffsetX += pan.x
							pdfOffsetY += pan.y
						} else {
							pdfOffsetX = 0f
							pdfOffsetY = 0f
						}
					}
				}
				.padding(spacing.lg),
			contentAlignment = Alignment.Center,
		) {
			when {
				renderError != null -> BasicText(renderError!!, style = typography.secondary13(colors.stateErrorPrimary))
				renderedBitmap == null -> Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
					DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
					BasicText("正在渲染 PDF…", style = typography.secondary13(colors.labelSecondary))
				}
				else -> Image(
					bitmap = renderedBitmap!!,
					contentDescription = cacheKey,
					contentScale = ContentScale.Fit,
					modifier = Modifier
						.fillMaxSize()
						.clip(shapes.sm)
						.graphicsLayer(
							scaleX = pdfScale,
							scaleY = pdfScale,
							translationX = pdfOffsetX,
							translationY = pdfOffsetY,
						),
				)
			}
		}
	}
}
