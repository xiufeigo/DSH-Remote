package com.xiufeigo.dshremote.nativeui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import com.xiufeigo.dshremote.designsystem.DshAnchoredPopover
import com.xiufeigo.dshremote.designsystem.DshAppsAddIcon
import com.xiufeigo.dshremote.designsystem.DshArchiveIcon
import com.xiufeigo.dshremote.designsystem.DshBellNoticeIcon
import com.xiufeigo.dshremote.designsystem.DshBranchIcon
import com.xiufeigo.dshremote.designsystem.DshBrandHeader
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshCheckIcon
import com.xiufeigo.dshremote.designsystem.DshClockIcon
import com.xiufeigo.dshremote.designsystem.DshCloseFillIcon
import com.xiufeigo.dshremote.designsystem.DshCloseIcon
import com.xiufeigo.dshremote.designsystem.DshCopyIcon
import com.xiufeigo.dshremote.designsystem.DshDynamicPluginSvgIcon
import com.xiufeigo.dshremote.designsystem.DshEditIcon
import com.xiufeigo.dshremote.designsystem.DshFolderIcon
import com.xiufeigo.dshremote.designsystem.DshFolderOpenIcon
import com.xiufeigo.dshremote.designsystem.DshGlobeIcon
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshMenuDivider
import com.xiufeigo.dshremote.designsystem.DshMenuRow
import com.xiufeigo.dshremote.designsystem.DshMenuSectionHeader
import com.xiufeigo.dshremote.designsystem.DshModalDialog
import com.xiufeigo.dshremote.designsystem.DshMoreIcon
import com.xiufeigo.dshremote.designsystem.DshNewChatIcon
import com.xiufeigo.dshremote.designsystem.DshPinIcon
import com.xiufeigo.dshremote.designsystem.DshPluginPinwheelIcon
import com.xiufeigo.dshremote.designsystem.DshPlusIcon
import com.xiufeigo.dshremote.designsystem.DshProjectAddIcon
import com.xiufeigo.dshremote.designsystem.DshSearchIcon
import com.xiufeigo.dshremote.designsystem.DshServerIcon
import com.xiufeigo.dshremote.designsystem.DshSettingsIcon
import com.xiufeigo.dshremote.designsystem.DshSidebarToggleIcon
import com.xiufeigo.dshremote.designsystem.DshSlidersIcon
import com.xiufeigo.dshremote.designsystem.DshSpinningArc
import com.xiufeigo.dshremote.designsystem.DshStatusDot
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.DshToast
import com.xiufeigo.dshremote.designsystem.DshTrashIcon
import com.xiufeigo.dshremote.designsystem.DshWarningIcon
import com.xiufeigo.dshremote.designsystem.DshWhaleLogo
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth

internal sealed interface NativeCenterPane {
	data object Workspace : NativeCenterPane
	data object Plugins : NativeCenterPane
	data object Automations : NativeCenterPane
	data class ExtensionPanel(
		val panelId: String,
		val packageName: String,
		val label: String,
		val targetSessionId: String? = null,
	) : NativeCenterPane

	companion object {
		val WORKSPACE: NativeCenterPane = Workspace
		val PLUGINS: NativeCenterPane = Plugins
		val AUTOMATIONS: NativeCenterPane = Automations
	}
}

private data class RenameDialogTarget(
	val isWorkspace: Boolean,
	val id: String,
	val initialTitle: String,
)

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 left sidebar (expanded 264..420dp + collapsed 56dp rail).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NativeSidebarPane(
	collapsed: Boolean,
	state: NativeSessionsUiState,
	serverSnapshot: NativeServerSnapshot,
	serverPickerOpen: Boolean,
	tunnelRunning: Boolean,
	isConnectingServer: Boolean,
	activeCenterPane: NativeCenterPane,
	activeSessionId: String?,
	onToggleCollapse: () -> Unit,
	onNewSession: () -> Unit,
	onOpenCenterPane: (NativeCenterPane) -> Unit,
	onToggleServerPicker: () -> Unit,
	onDismissServerPicker: () -> Unit,
	onSelectServer: (NativeServerEntry) -> Unit,
	onAddServer: () -> Unit,
	onEditServer: (NativeServerEntry) -> Unit,
	onPasteImport: () -> Unit,
	onStopTunnel: () -> Unit,
	onManageServers: () -> Unit,
	onOpenSettings: () -> Unit,
	onOpenWebView: () -> Unit,
	onQueryChange: (String) -> Unit,
	onSetArchiveFilter: (NativeSessionArchiveFilter) -> Unit,
	onOpenDirectoryPicker: () -> Unit,
	onOpenSession: (NativeSessionSummary) -> Unit,
	onCreateSessionInWorkspace: (cwd: String?, workspaceId: String?) -> Unit,
	onRenameWorkspace: (workspaceId: String, title: String) -> Unit,
	onDeleteWorkspace: (workspaceId: String) -> Unit,
	onArchiveAllWorkspaceSessions: (workspaceId: String) -> Unit,
	onTogglePinSession: (sessionId: String) -> Unit,
	onToggleArchiveSession: (sessionId: String) -> Unit,
	onRenameSession: (sessionId: String, title: String) -> Unit,
	onMarkSessionRead: (sessionId: String, read: Boolean) -> Unit,
	onForkSession: (sessionId: String) -> Unit,
	onSignOutAccount: () -> Unit,
	unpinnedPanels: Set<String> = emptySet(),
	onSetPanelPinned: (String, Boolean) -> Unit = { _, _ -> },
	onCreatePluginDraft: (String) -> Unit = {},
	onDismissAccountNotification: (String) -> Unit = {},
	onRefresh: () -> Unit = {},
	onReauthenticate: () -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current

	var pendingSearchExpand by remember { mutableStateOf(false) }
	var railAccountMenuOpen by remember { mutableStateOf(false) }
	var signOutConfirmOpen by remember { mutableStateOf(false) }
	val signedIn = state.accountState?.status == "credential-stored"
	val profileName = state.accountProfile?.name?.takeIf { signedIn && it.isNotBlank() }

	if (signOutConfirmOpen) {
		DshModalDialog(onDismissRequest = { signOutConfirmOpen = false }, maxWidth = dims.modalFormWidth) {
			BasicText("确定退出 DeepSeek 账号？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText("退出登录不会丢失任何数据，你仍可以登录此账号。", style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { signOutConfirmOpen = false })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "退出登录",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = {
						signOutConfirmOpen = false
						onSignOutAccount()
					},
				)
			}
		}
	}

	if (collapsed) {
		CollapsedSidebarRail(
			state = state,
			serverSnapshot = serverSnapshot,
			serverPickerOpen = serverPickerOpen,
			isConnectingServer = isConnectingServer,
			activeCenterPane = activeCenterPane,
			signedIn = signedIn,
			unpinnedPanels = unpinnedPanels,
			railAccountMenuOpen = railAccountMenuOpen,
			onRailAccountMenuOpenChange = { railAccountMenuOpen = it },
			onToggleCollapse = onToggleCollapse,
			onNewSession = onNewSession,
			onOpenCenterPane = onOpenCenterPane,
			onToggleServerPicker = onToggleServerPicker,
			onDismissServerPicker = onDismissServerPicker,
			onSelectServer = onSelectServer,
			onAddServer = onAddServer,
			onManageServers = onManageServers,
			onOpenSettings = onOpenSettings,
			onOpenDirectoryPicker = onOpenDirectoryPicker,
			onExpandForSearch = {
				pendingSearchExpand = true
				onToggleCollapse()
			},
			onRequestSignOut = { signOutConfirmOpen = true },
			onCreatePluginDraft = onCreatePluginDraft,
		)
		return
	}

	var searchOpen by remember { mutableStateOf(state.query.isNotEmpty() || pendingSearchExpand) }
	LaunchedEffect(pendingSearchExpand) {
		if (pendingSearchExpand) {
			searchOpen = true
			pendingSearchExpand = false
		}
	}
	val searchFocusRequester = remember { FocusRequester() }
	var viewOptionsOpen by remember { mutableStateOf(false) }
	var panelMoreMenuOpen by remember { mutableStateOf(false) }
	var groupMode by remember { mutableStateOf(NativeSessionGroupMode.WORKSPACE) }
	var sortMode by remember { mutableStateOf(NativeSessionSortMode.RECENT) }
	var footerMenuOpen by remember { mutableStateOf(false) }
	var deleteWorkspaceTarget by remember { mutableStateOf<NativeWorkspaceGroup?>(null) }
	var sidebarToast by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(sidebarToast) {
		if (sidebarToast != null) {
			delay(2_400L)
			sidebarToast = null
		}
	}
	val workspaceViewPrefs = remember(context) {
		context.getSharedPreferences("dsh_workspace_view_v5", Context.MODE_PRIVATE)
	}
	val expansionPrefPrefix = remember(serverSnapshot.currentName) {
		"exp:${serverSnapshot.currentName}:"
	}
	val expandedGroups = remember(expansionPrefPrefix) {
		mutableStateMapOf<String, Boolean>().apply {
			for ((k, v) in workspaceViewPrefs.all) {
				if (k.startsWith(expansionPrefPrefix) && v is Boolean) {
					put(k.removePrefix(expansionPrefPrefix), v)
				}
			}
		}
	}
	fun persistGroupExpansion(key: String, expanded: Boolean) {
		expandedGroups[key] = expanded
		workspaceViewPrefs.edit().putBoolean(expansionPrefPrefix + key, expanded).apply()
	}
	fun persistAllGroupExpansion(keys: Collection<String>, expanded: Boolean) {
		val editor = workspaceViewPrefs.edit()
		for (key in keys) {
			expandedGroups[key] = expanded
			editor.putBoolean(expansionPrefPrefix + key, expanded)
		}
		editor.apply()
	}
	val expandedGroupLists = remember { mutableStateMapOf<String, Boolean>() }
	var openWorkspaceMenuKey by remember { mutableStateOf<String?>(null) }
	var openSessionMenuId by remember { mutableStateOf<String?>(null) }
	var renameTarget by remember { mutableStateOf<RenameDialogTarget?>(null) }

	LaunchedEffect(searchOpen) {
		if (searchOpen) {
			try {
				searchFocusRequester.requestFocus()
			} catch (_: Exception) {
			}
		}
	}
	BackHandler(enabled = searchOpen) {
		if (state.query.isNotEmpty()) onQueryChange("")
		searchOpen = false
	}

	val groups = remember(state.filteredSessions, state.workspaceState, activeSessionId, state.archiveFilter, groupMode, sortMode) {
		groupNativeSessionsWithWorkspaces(
			sessions = state.filteredSessions,
			workspaceState = state.workspaceState,
			selectedSessionId = activeSessionId,
			archiveFilter = state.archiveFilter,
			includeEmptyWorkspaces = state.query.isBlank() && state.archiveFilter == NativeSessionArchiveFilter.ACTIVE,
			groupMode = groupMode,
			sortMode = sortMode,
		)
	}
	LaunchedEffect(activeSessionId, groups) {
		val targetId = activeSessionId ?: return@LaunchedEffect
		val owner = groups.firstOrNull { g -> g.sessions.any { it.id == targetId } } ?: return@LaunchedEffect
		if (expandedGroups[owner.workspaceKey] == null) {
			persistGroupExpansion(owner.workspaceKey, true)
		}
	}
	val pinnedSet = remember(state.workspaceState.pinnedSessionIds) {
		state.workspaceState.pinnedSessionIds.toSet()
	}
	val archivedSet = state.workspaceState.archivedSessionIds

	renameTarget?.let { target ->
		var input by remember(target) { mutableStateOf(target.initialTitle) }
		DshModalDialog(onDismissRequest = { renameTarget = null }, maxWidth = dims.modalFormWidth) {
			BasicText(
				text = if (target.isWorkspace) "重命名工作区" else "重命名会话",
				style = typography.heading16(colors.labelPrimary),
			)
			Spacer(Modifier.height(spacing.md))
			DshTextField(
				value = input,
				onValueChange = { input = it },
				placeholder = "输入新名称",
			)
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { renameTarget = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = NativeStrings.save,
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Sm,
					enabled = input.isNotBlank(),
					onClick = {
						val trimmed = input.trim()
						if (target.isWorkspace) onRenameWorkspace(target.id, trimmed)
						else onRenameSession(target.id, trimmed)
						renameTarget = null
					},
				)
			}
		}
	}

	deleteWorkspaceTarget?.let { target ->
		val wsId = target.workspaceId ?: return@let
		DshModalDialog(onDismissRequest = { deleteWorkspaceTarget = null }, maxWidth = dims.modalFormWidth) {
			BasicText("删除工作区「${target.workspaceTitle}」？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText("仅从侧边栏移除该工作区，不会删除磁盘上的文件或已有会话。", style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { deleteWorkspaceTarget = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "删除工作区",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = {
						deleteWorkspaceTarget = null
						onDeleteWorkspace(wsId)
					},
				)
			}
		}
	}

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.fillMaxHeight()
			.background(colors.sidebarFill),
	) {
		// Clean static sidebar header (Kimi-style, no full-width 0dp glass slab)
		Column(modifier = Modifier.fillMaxWidth().background(colors.sidebarFill)) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.height(dims.sidebarHeaderHeight)
					.padding(start = dims.sidebarHeaderStartPad, end = dims.sidebarInlinePadding),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween,
			) {
				DshBrandHeader(modifier = Modifier.clickable(onClickLabel = "新会话", onClick = onNewSession))
				DshIconButton(
					contentDesc = NativeStrings.collapseSidebar,
					onClick = onToggleCollapse,
					tint = colors.labelSecondary,
					containerSize = dims.sidebarActionButtonSize,
				) { tint, size -> DshSidebarToggleIcon(tint, size) }
			}

			Column(
				modifier = Modifier.padding(horizontal = dims.sidebarControlOuterInset),
				verticalArrangement = Arrangement.spacedBy(dims.sidebarLabelGap),
			) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.sidebarNewSessionHeight)
						.clip(shapes.md)
						.background(if (colors.isDark) colors.bgLayer1 else colors.buttonElevatedFill)
						.border(dshHairlineWidth(), colors.borderL3, shapes.md)
						.clickable(onClick = onNewSession)
						.padding(horizontal = spacing.lg)
						.semantics { role = Role.Button },
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.Center,
				) {
					DshNewChatIcon(color = colors.labelPrimary, size = dims.iconSm)
					Spacer(Modifier.width(dims.sidebarLabelGap))
					BasicText(
						text = NativeStrings.newSession,
						style = typography.body14(colors.labelPrimary).copy(fontWeight = FontWeight.Medium),
						maxLines = 1,
					)
				}

				NativeServerPickerPill(
					serverSnapshot = serverSnapshot,
					expanded = serverPickerOpen,
					tunnelRunning = tunnelRunning,
					hasError = state.errorCode != null,
					isConnecting = isConnectingServer,
					onToggle = onToggleServerPicker,
					onDismiss = onDismissServerPicker,
					onSelectServer = onSelectServer,
					onAddServer = onAddServer,
					onEditServer = onEditServer,
					onPasteImport = onPasteImport,
					onStopTunnel = onStopTunnel,
					onManageServers = onManageServers,
				)
			}

			Spacer(Modifier.height(spacing.md))

			ExpandedSidebarPanelsSection(
				extensionPanels = state.pluginUiCatalog.sidebarPanels,
				activeCenterPane = activeCenterPane,
				unpinnedPanels = unpinnedPanels,
				panelMoreMenuOpen = panelMoreMenuOpen,
				onPanelMoreMenuOpenChange = { panelMoreMenuOpen = it },
				onOpenCenterPane = onOpenCenterPane,
				onSetPanelPinned = onSetPanelPinned,
				onCreatePluginDraft = onCreatePluginDraft,
			)

			Spacer(Modifier.height(spacing.sm))

			if (searchOpen) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.sidebarSectionHeaderHeight)
						.padding(horizontal = dims.sidebarControlOuterInset),
					verticalAlignment = Alignment.CenterVertically,
				) {
					DshTextField(
						value = state.query,
						onValueChange = onQueryChange,
						placeholder = "搜索会话",
						compact = true,
						focusRequester = searchFocusRequester,
						leading = { DshSearchIcon(color = colors.labelTertiary, size = dims.iconSm) },
						trailing = {
							DshIconButton(
								contentDesc = if (state.query.isNotEmpty()) "清空搜索" else "关闭搜索",
								onClick = {
									if (state.query.isNotEmpty()) onQueryChange("")
									else searchOpen = false
								},
								tint = colors.labelTertiary,
								iconSize = dims.iconSm,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshCloseFillIcon(tint, size) }
						},
						modifier = Modifier.weight(1f),
					)
				}
			} else {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.sidebarSectionHeaderHeight)
						.padding(start = dims.sidebarSectionStartPad, end = dims.sidebarInlinePadding),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					BasicText(
						text = if (groupMode == NativeSessionGroupMode.FLAT) "会话" else NativeStrings.workspaces,
						style = typography.body14(colors.labelTertiary),
						modifier = Modifier.weight(1f),
					)
					DshIconButton(
						contentDesc = "搜索会话",
						onClick = { searchOpen = true },
						tint = colors.labelSecondary,
						iconSize = dims.iconMd,
						containerSize = dims.sidebarActionButtonSize,
					) { tint, size -> DshSearchIcon(tint, size) }
					Box {
						DshIconButton(
							contentDesc = "视图选项",
							onClick = { viewOptionsOpen = true },
							tint = if (state.archiveFilter != NativeSessionArchiveFilter.ACTIVE || groupMode != NativeSessionGroupMode.WORKSPACE || sortMode != NativeSessionSortMode.RECENT) colors.stateBusinessPrimary else colors.labelSecondary,
							iconSize = dims.iconMd,
							containerSize = dims.sidebarActionButtonSize,
						) { tint, size -> DshSlidersIcon(tint, size) }
						DshAnchoredPopover(
							expanded = viewOptionsOpen,
							onDismissRequest = { viewOptionsOpen = false },
							width = dims.popoverCompactWidth,
							alignEnd = true,
						) {
							DshMenuSectionHeader("分组方式")
							DshMenuRow(
								label = "按工作区",
								selected = groupMode == NativeSessionGroupMode.WORKSPACE,
								onClick = { groupMode = NativeSessionGroupMode.WORKSPACE; viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "按工作区树",
								selected = groupMode == NativeSessionGroupMode.WORKSPACE_TREE,
								onClick = { groupMode = NativeSessionGroupMode.WORKSPACE_TREE; viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "单列表",
								selected = groupMode == NativeSessionGroupMode.FLAT,
								onClick = { groupMode = NativeSessionGroupMode.FLAT; viewOptionsOpen = false },
							)
							DshMenuDivider()
							DshMenuSectionHeader("排序方式")
							DshMenuRow(
								label = "手动排序",
								selected = sortMode == NativeSessionSortMode.MANUAL,
								onClick = { sortMode = NativeSessionSortMode.MANUAL; viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "最近更新",
								selected = sortMode == NativeSessionSortMode.RECENT,
								onClick = { sortMode = NativeSessionSortMode.RECENT; viewOptionsOpen = false },
							)
							DshMenuDivider()
							DshMenuSectionHeader("筛选会话")
							DshMenuRow(
								label = "隐藏已归档",
								selected = state.archiveFilter == NativeSessionArchiveFilter.ACTIVE,
								onClick = { onSetArchiveFilter(NativeSessionArchiveFilter.ACTIVE); viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "全部对话（显示已归档）",
								selected = state.archiveFilter == NativeSessionArchiveFilter.ALL,
								onClick = { onSetArchiveFilter(NativeSessionArchiveFilter.ALL); viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "仅显示已归档",
								selected = state.archiveFilter == NativeSessionArchiveFilter.ARCHIVED,
								onClick = { onSetArchiveFilter(NativeSessionArchiveFilter.ARCHIVED); viewOptionsOpen = false },
							)
							DshMenuDivider()
							DshMenuRow(
								label = "展开全部工作区",
								onClick = { persistAllGroupExpansion(groups.map { it.workspaceKey }, true); viewOptionsOpen = false },
							)
							DshMenuRow(
								label = "折叠全部工作区",
								onClick = { persistAllGroupExpansion(groups.map { it.workspaceKey }, false); viewOptionsOpen = false },
							)
						}
					}
					DshIconButton(
						contentDesc = "添加工作区",
						onClick = onOpenDirectoryPicker,
						tint = colors.labelSecondary,
						iconSize = dims.iconMd,
						containerSize = dims.sidebarActionButtonSize,
					) { tint, size -> DshProjectAddIcon(tint, size) }
				}
			}
		}

		Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
			LazyColumn(
				modifier = Modifier
					.fillMaxWidth()
					.fillMaxHeight()
					.background(colors.sidebarFill)
					.padding(horizontal = dims.sidebarRowOuterInset),
				contentPadding = PaddingValues(top = spacing.xs, bottom = spacing.md),
				verticalArrangement = Arrangement.spacedBy(spacing.xxs),
			) {
			if (state.snapshot?.hello?.sessionEvents == true && !state.workspaceState.ready) {
				item(key = "__syncing_ws__") {
					Box(modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.md, vertical = spacing.xl)) {
						BasicText(
							text = "正在同步工作区…",
							style = typography.caption12(colors.labelTertiary),
						)
					}
				}
			} else if (groups.isEmpty()) {
				item(key = "__empty__") {
					val hasLoadError = state.errorCode != null && !state.isLoading && state.query.isBlank()
					val issue = if (hasLoadError) nativeConnectionIssue(state.errorCode) else null
					Column(
						modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.md, vertical = spacing.xxl),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						if (hasLoadError) {
							DshWarningIcon(colors.stateErrorPrimary, dims.iconXl)
							BasicText(
								text = issue?.title ?: "无法加载会话",
								style = typography.captionStrong12(colors.labelSecondary),
							)
							DshButton(
								label = if (state.errorCode == "unauthenticated") "重新登录" else NativeStrings.retry,
								variant = DshButtonVariant.Ghost,
								size = DshButtonSize.Sm,
								onClick = {
									if (state.errorCode == "unauthenticated") onReauthenticate() else onRefresh()
								},
							)
						} else {
							DshSearchIcon(colors.labelCaption, dims.iconXl)
							BasicText(
								text = when {
									state.isLoading -> "正在加载会话…"
									state.query.isNotBlank() -> "无匹配会话"
									else -> "暂无会话"
								},
								style = typography.captionStrong12(colors.labelSecondary),
							)
							if (state.query.isNotBlank() || state.archiveFilter != NativeSessionArchiveFilter.ACTIVE) {
								DshButton(
									label = "查看其他会话",
									variant = DshButtonVariant.Ghost,
									size = DshButtonSize.Sm,
									onClick = {
										if (state.query.isNotBlank()) onQueryChange("")
										if (state.archiveFilter != NativeSessionArchiveFilter.ACTIVE) {
											onSetArchiveFilter(NativeSessionArchiveFilter.ACTIVE)
										}
									},
								)
							}
						}
					}
				}
			} else {
				groups.forEachIndexed { groupIndex, group ->
					val isFlat = groupMode == NativeSessionGroupMode.FLAT
					val treeIndent = if (!isFlat && group.depth > 0) dims.fileTreeIndentStep * group.depth.coerceAtMost(4) else spacing.zero
					val hasActiveChild = activeSessionId != null && group.sessions.any { it.id == activeSessionId }
					val isCollapsed = !isFlat && !(expandedGroups[group.workspaceKey] ?: hasActiveChild)
					val folderActive = !isCollapsed && hasActiveChild
					val showWorkspaceActions = group.workspaceId != null && (!isCollapsed || openWorkspaceMenuKey == group.workspaceKey)
					if (!isFlat) {
					item(key = "ws_${group.workspaceKey}") {
						Box(
							modifier = Modifier
								.fillMaxWidth()
								.then(if (groupIndex > 0) Modifier.padding(top = spacing.xxs) else Modifier),
						) {
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.height(dims.workspaceRowHeight)
									.clip(shapes.md)
									.background(if (openWorkspaceMenuKey == group.workspaceKey) colors.interactiveBgHover else colors.transparent)
									.combinedClickable(
										onClick = { persistGroupExpansion(group.workspaceKey, isCollapsed) },
										onLongClick = if (group.workspaceId != null) ({ openWorkspaceMenuKey = group.workspaceKey }) else null,
									)
									.padding(start = dims.sidebarRowInnerStartPad + treeIndent, end = dims.sidebarRowInnerEndPad),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(dims.sidebarLabelGap),
							) {
								Box(
									modifier = Modifier.width(dims.sidebarLeadingSlotWidth),
									contentAlignment = Alignment.Center,
								) {
									val folderTint = if (folderActive) colors.stateBusinessPrimary else colors.labelTertiary
									if (isCollapsed) DshFolderIcon(folderTint, dims.iconMd)
									else DshFolderOpenIcon(folderTint, dims.iconMd)
								}
								BasicText(
									text = group.workspaceTitle,
									style = typography.body14(colors.labelPrimary),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									modifier = Modifier.weight(1f),
								)
								if (group.workspaceId != null && showWorkspaceActions) {
									Box {
										DshIconButton(
											contentDesc = "工作区操作",
											onClick = { openWorkspaceMenuKey = group.workspaceKey },
											tint = colors.labelTertiary,
											iconSize = dims.iconXs,
											containerSize = dims.codeToolbarIconButtonSize,
										) { tint, size -> DshMoreIcon(tint, size) }
										DshAnchoredPopover(
											expanded = openWorkspaceMenuKey == group.workspaceKey,
											onDismissRequest = { openWorkspaceMenuKey = null },
											width = dims.popoverNarrowWidth,
											alignEnd = true,
										) {
											DshMenuRow(
												label = "在此工作区新建会话",
												leadingIcon = { DshNewChatIcon(it, dims.iconSm) },
												onClick = {
													openWorkspaceMenuKey = null
													onCreateSessionInWorkspace(group.workspacePath, group.workspaceId)
												},
											)
											DshMenuRow(
												label = "编辑工作区…",
												leadingIcon = { DshEditIcon(it, dims.iconSm) },
												onClick = {
													openWorkspaceMenuKey = null
													renameTarget = RenameDialogTarget(true, group.workspaceId, group.workspaceTitle)
												},
											)
											DshMenuRow(
												label = "归档所有会话",
												leadingIcon = { DshArchiveIcon(it, dims.iconSm) },
												onClick = {
													openWorkspaceMenuKey = null
													onArchiveAllWorkspaceSessions(group.workspaceId)
												},
											)
											DshMenuDivider()
											DshMenuRow(
												label = "删除工作区",
												destructive = true,
												leadingIcon = { DshTrashIcon(it, dims.iconSm) },
												onClick = {
													openWorkspaceMenuKey = null
													deleteWorkspaceTarget = group
												},
											)
										}
									}
									DshIconButton(
										contentDesc = "新建会话",
										onClick = { onCreateSessionInWorkspace(group.workspacePath, group.workspaceId) },
										tint = colors.labelTertiary,
										iconSize = dims.iconSm,
										containerSize = dims.codeToolbarIconButtonSize,
									) { tint, size -> DshNewChatIcon(tint, size) }
								}
							}
						}
					}
					}

					if (!isCollapsed) {
						val showAll = isFlat || expandedGroupLists[group.workspaceKey] == true ||
							state.query.isNotBlank() ||
							group.sessions.size <= MAX_VISIBLE_SESSIONS_PER_GROUP
						val visibleSessions = if (showAll) group.sessions else group.sessions.take(MAX_VISIBLE_SESSIONS_PER_GROUP)

						visibleSessions.forEach { session ->
							item(key = "sess_${group.workspaceKey}_${session.id}") {
								val isSelected = session.id == activeSessionId
								val isPinned = session.id in pinnedSet
								val isArchived = session.id in archivedSet
								val isUnread = session.id !in state.readSessionIds
								val age = formatCompactAge(session.updatedAt)
								val pendingLabel = when {
									isArchived -> null
									session.pendingInteraction == "approval" -> "待审批"
									session.pendingInteraction == "plan-review" -> "计划待审"
									session.pendingInteraction == "question" -> "待回答"
									else -> null
								}

								Row(
									modifier = Modifier
										.fillMaxWidth()
										.height(dims.sessionRowCompactHeight)
										.clip(shapes.md)
										.background(
											if (isSelected || openSessionMenuId == session.id) colors.interactiveBgHover
											else colors.transparent,
										)
										.combinedClickable(
											onClick = {
												if (isArchived) {
													sidebarToast = "已归档对话暂时无法查看，请取消归档后查看"
												} else {
													onOpenSession(session)
												}
											},
											onLongClick = { openSessionMenuId = session.id },
										)
										.padding(start = dims.sidebarRowInnerStartPad + treeIndent, end = dims.sidebarRowInnerEndPad),
									verticalAlignment = Alignment.CenterVertically,
								) {
									// Leading 16dp 5-state StateDot slot (`20..36dp`, aligned with Workspace folder icons)
									Box(modifier = Modifier.width(dims.sidebarLeadingSlotWidth), contentAlignment = Alignment.Center) {
										if (!isArchived) {
											when {
												session.running == true -> DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
												pendingLabel != null || session.formatStatus == "migration-required" ->
													DshStatusDot(color = colors.stateWarningPrimary, size = dims.smallDotSize)
												isUnread && session.lastTurnStatus == "error" ->
													DshStatusDot(color = colors.stateErrorPrimary, size = dims.smallDotSize)
												isUnread && session.lastTurnStatus == "completed" ->
													DshStatusDot(color = colors.stateSuccessPrimary, size = dims.smallDotSize)
												session.hasActiveSchedule -> DshClockIcon(color = colors.labelTertiary, size = dims.iconSm)
											}
										}
									}
									Spacer(Modifier.width(dims.sidebarLabelGap))
									BasicText(
										text = session.displayTitle,
										style = typography.body14(
											color = if (isArchived) colors.labelCaption else colors.labelPrimary,
										),
										maxLines = 1,
										overflow = TextOverflow.Ellipsis,
										modifier = Modifier.weight(1f),
									)
									Spacer(Modifier.width(spacing.md))
									Box {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(dims.sidebarLabelGap),
										) {
											if (pendingLabel != null) {
												BasicText(
													text = pendingLabel,
													style = typography.micro10(colors.stateWarningPrimary),
													maxLines = 1,
												)
											} else if (age != null) {
												BasicText(
													text = age,
													style = typography.micro10(colors.labelTertiary),
													maxLines = 1,
												)
											}
											if (isPinned && !isArchived) {
												DshPinIcon(color = colors.labelCaption, size = dims.iconSm, filled = true)
											}
										}
										DshAnchoredPopover(
											expanded = openSessionMenuId == session.id,
											onDismissRequest = { openSessionMenuId = null },
											width = dims.popoverNarrowWidth,
											alignEnd = true,
										) {
											if (!isArchived) {
												DshMenuRow(
													label = if (isPinned) "取消置顶" else "置顶会话",
													leadingIcon = { DshPinIcon(it, dims.iconSm, filled = isPinned) },
													onClick = {
														openSessionMenuId = null
														onTogglePinSession(session.id)
													},
												)
											}
											DshMenuRow(
												label = "重命名",
												leadingIcon = { DshEditIcon(it, dims.iconSm) },
												onClick = {
													openSessionMenuId = null
													renameTarget = RenameDialogTarget(false, session.id, session.displayTitle)
												},
											)
											if (!isArchived) {
												DshMenuRow(
													label = if (session.id in state.readSessionIds) "标为未读" else "标为已读",
													leadingIcon = { DshCheckIcon(it, dims.iconSm) },
													onClick = {
														openSessionMenuId = null
														onMarkSessionRead(session.id, session.id !in state.readSessionIds)
													},
												)
												DshMenuRow(
													label = "分叉会话",
													leadingIcon = { DshBranchIcon(it, dims.iconSm) },
													onClick = {
														openSessionMenuId = null
														onForkSession(session.id)
													},
												)
											}
											DshMenuRow(
												label = "复制 Session ID",
												leadingIcon = { DshCopyIcon(it, dims.iconSm) },
												onClick = {
													openSessionMenuId = null
													val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
													cm.setPrimaryClip(ClipData.newPlainText("sessionId", session.id))
													sidebarToast = "已复制 Session ID"
												},
											)
											DshMenuDivider()
											DshMenuRow(
												label = if (isArchived) "取消归档" else "归档会话",
												destructive = false,
												leadingIcon = { DshArchiveIcon(it, dims.iconSm) },
												onClick = {
													openSessionMenuId = null
													onToggleArchiveSession(session.id)
												},
											)
										}
									}
								}
							}
						}

						if (!isFlat && group.sessions.size > MAX_VISIBLE_SESSIONS_PER_GROUP && state.query.isBlank()) {
							val remaining = group.sessions.size - MAX_VISIBLE_SESSIONS_PER_GROUP
							item(key = "more_${group.workspaceKey}") {
								Row(
									modifier = Modifier
										.fillMaxWidth()
										.height(dims.sidebarOverflowRowHeight)
										.clip(shapes.sm)
										.clickable {
											expandedGroupLists[group.workspaceKey] = !showAll
										}
										.padding(start = dims.sidebarOverflowTitleStartPad + treeIndent, end = dims.sidebarRowInnerEndPad),
									verticalAlignment = Alignment.CenterVertically,
								) {
									BasicText(
										text = if (showAll) "收起" else "展开其余 $remaining 个会话",
										style = typography.caption12(colors.labelTertiary),
										maxLines = 1,
									)
								}
							}
						}
					}
				}
			}
			}

			sidebarToast?.let { msg ->
				DshToast(
					message = msg,
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.padding(bottom = spacing.sm),
				)
			}
		}

		// 5b. Official 0.4.1-alpha.1 AccountNoticeStack above Account row
		if (signedIn && state.accountNotifications.isNotEmpty()) {
			val notice = state.accountNotifications.first()
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = dims.sidebarControlOuterInset, vertical = spacing.xs),
			) {
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.md)
						.background(if (colors.isDark) colors.bgLayer1 else colors.bgBase)
						.border(dshHairlineWidth(), colors.borderL3, shapes.md)
						.padding(spacing.md),
					verticalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						DshBellNoticeIcon(color = colors.stateBusinessPrimary, size = dims.iconSm)
						BasicText(
							text = notice.title,
							style = typography.captionStrong12(colors.labelPrimary),
							maxLines = 2,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f),
						)
						DshIconButton(
							contentDesc = "关闭",
							onClick = { onDismissAccountNotification(notice.id) },
							tint = colors.labelTertiary,
							iconSize = dims.iconXs,
							containerSize = dims.codeToolbarIconButtonSize,
						) { tint, size -> DshCloseIcon(tint, size) }
					}
					notice.body?.takeIf { it.isNotBlank() }?.let { body ->
						BasicText(
							text = body,
							style = typography.micro11(colors.labelSecondary),
						)
					}
					if (notice.actions.isNotEmpty()) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(spacing.xs),
						) {
							notice.actions.forEach { act ->
								DshButton(
									label = act.label,
									variant = if (act.style == "primary") DshButtonVariant.Primary else DshButtonVariant.Outline,
									size = DshButtonSize.Sm,
									onClick = {
										if (act.targetType == "app_route") onOpenSettings()
										else onDismissAccountNotification(notice.id)
									},
								)
							}
						}
					}
				}
			}
		}

		// 6. Single full-width AccountMenu trigger without top hairline
		Box(
			modifier = Modifier
				.fillMaxWidth()
				.padding(
					start = dims.sidebarRowOuterInset,
					end = dims.sidebarRowOuterInset,
					top = spacing.xs,
					bottom = spacing.sm,
				),
		) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(min = dims.sidebarFooterRowHeight)
					.clip(shapes.md)
					.clickable { footerMenuOpen = true }
					.padding(start = dims.sidebarRowInnerStartPad, end = dims.sidebarRowInnerEndPad, top = spacing.xs, bottom = spacing.xs),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				NativeAccountAvatar(state.accountProfile.takeIf { signedIn }, dims.avatarCircleSize, dims.iconSm)
				BasicText(
					text = profileName ?: if (signedIn) "DeepSeek 账号" else "设置与账号",
					style = typography.body14(colors.labelPrimary),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f),
				)
				DshMoreIcon(color = colors.labelTertiary, size = dims.iconMd)
			}
			DshAnchoredPopover(
				expanded = footerMenuOpen,
				onDismissRequest = { footerMenuOpen = false },
				width = dims.popoverNarrowWidth,
				preferAbove = true,
			) {
				DshMenuRow(
					label = "设置",
					leadingIcon = { DshSettingsIcon(it, dims.iconSm) },
					onClick = {
						footerMenuOpen = false
						onOpenSettings()
					},
				)
				DshMenuRow(
					label = "服务器管理",
					leadingIcon = { DshServerIcon(it, dims.iconSm) },
					onClick = {
						footerMenuOpen = false
						onManageServers()
					},
				)
				DshMenuRow(
					label = "网页兼容视图",
					leadingIcon = { DshGlobeIcon(it, dims.iconSm) },
					onClick = {
						footerMenuOpen = false
						onOpenWebView()
					},
				)
				if (signedIn) {
					DshMenuDivider()
					DshMenuRow(
						label = "退出登录",
						destructive = true,
						onClick = {
							footerMenuOpen = false
							signOutConfirmOpen = true
						},
					)
				}
			}
		}
	}
}

@Composable
private fun SidebarNavRow(
	label: String,
	selected: Boolean,
	icon: @Composable (androidx.compose.ui.graphics.Color) -> Unit,
	onClick: () -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.height(dims.sidebarNavRowHeight)
			.clip(shapes.md)
			.background(if (selected) colors.interactiveBgHover else colors.transparent)
			.clickable(onClick = onClick)
			.padding(start = dims.sidebarRowInnerStartPad, end = dims.sidebarRowInnerEndPad)
			.semantics { role = Role.Button },
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(dims.sidebarLabelGap),
	) {
		Box(
			modifier = Modifier.width(dims.sidebarLeadingSlotWidth),
			contentAlignment = Alignment.Center,
		) {
			icon(colors.labelPrimary)
		}
		BasicText(
			text = label,
			style = DshTheme.typography.body14(colors.labelPrimary),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}

private fun formatCompactAge(raw: String?): String? {
	val ts = parseSessionUpdatedAt(raw)
	if (ts <= 0L) return null
	val now = System.currentTimeMillis()
	val diffSec = ((now - ts) / 1000L).coerceAtLeast(0L)
	return when {
		diffSec < 60L -> "刚刚"
		diffSec < 3600L -> "${diffSec / 60L}分钟"
		diffSec < 86400L -> "${diffSec / 3600L}小时"
		diffSec < 86400L * 30L -> "${diffSec / 86400L}天"
		diffSec < 86400L * 365L -> "${diffSec / (86400L * 30L)}个月"
		else -> "${diffSec / (86400L * 365L)}年"
	}
}

private const val MAX_VISIBLE_SESSIONS_PER_GROUP = 5

@Composable
private fun CollapsedSidebarRail(
	state: NativeSessionsUiState,
	serverSnapshot: NativeServerSnapshot,
	serverPickerOpen: Boolean,
	isConnectingServer: Boolean,
	activeCenterPane: NativeCenterPane,
	signedIn: Boolean,
	unpinnedPanels: Set<String>,
	railAccountMenuOpen: Boolean,
	onRailAccountMenuOpenChange: (Boolean) -> Unit,
	onToggleCollapse: () -> Unit,
	onNewSession: () -> Unit,
	onOpenCenterPane: (NativeCenterPane) -> Unit,
	onToggleServerPicker: () -> Unit,
	onDismissServerPicker: () -> Unit,
	onSelectServer: (NativeServerEntry) -> Unit,
	onAddServer: () -> Unit,
	onManageServers: () -> Unit,
	onOpenSettings: () -> Unit,
	onOpenDirectoryPicker: () -> Unit,
	onExpandForSearch: () -> Unit,
	onRequestSignOut: () -> Unit,
	onCreatePluginDraft: (String) -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.fillMaxHeight()
			.background(colors.sidebarFill)
			.padding(
				top = dims.railTopPad,
				bottom = dims.railBottomPad,
				start = dims.railHorizPad,
				end = dims.railHorizPad,
			),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(dims.railItemGap),
	) {
		Box(
			modifier = Modifier
				.size(dims.sidebarRailButtonSize)
				.clip(shapes.md)
				.clickable(onClick = onToggleCollapse)
				.semantics {
					role = Role.Button
					contentDescription = "打开侧边栏"
				},
			contentAlignment = Alignment.Center,
		) {
			DshWhaleLogo(size = dims.iconBrandWidth, color = colors.labelPrimary)
		}
		Box(
			modifier = Modifier
				.size(dims.sidebarRailButtonSize)
				.clip(shapes.md)
				.clickable(onClick = onNewSession)
				.semantics {
					role = Role.Button
					contentDescription = NativeStrings.newSession
				},
			contentAlignment = Alignment.Center,
		) {
			DshNewChatIcon(color = colors.labelPrimary, size = dims.iconLg)
		}
		Box {
			Box(
				modifier = Modifier
					.size(dims.sidebarRailButtonSize)
					.clip(shapes.md)
					.clickable(onClick = onToggleServerPicker)
					.semantics {
						role = Role.Button
						contentDescription = NativeStrings.switchServer
					},
				contentAlignment = Alignment.Center,
			) {
				DshStatusDot(
					color = when {
						state.errorCode != null -> colors.stateErrorPrimary
						isConnectingServer -> colors.stateWarningPrimary
						else -> colors.stateSuccessPrimary
					},
					size = dims.statusDotSize,
				)
			}
			DshAnchoredPopover(
				expanded = serverPickerOpen,
				onDismissRequest = onDismissServerPicker,
				width = dims.popoverCompactWidth,
			) {
				DshMenuSectionHeader(NativeStrings.switchServer)
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.heightIn(max = dims.serverPickerMenuMaxHeight)
						.verticalScroll(rememberScrollState()),
				) {
					if (serverSnapshot.entries.isEmpty()) {
						BasicText(
							text = "尚未配置服务器",
							style = typography.caption12(colors.labelTertiary),
							modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
						)
					} else {
						serverSnapshot.entries.forEach { entry ->
							DshMenuRow(
								label = entry.name,
								subtitle = entry.detail,
								selected = entry.isCurrent,
								enabled = entry.enabled,
								onClick = {
									onDismissServerPicker()
									onSelectServer(entry)
								},
							)
						}
					}
				}
				DshMenuDivider()
				DshMenuRow(label = "添加服务器", leadingIcon = { DshPlusIcon(it, dims.iconSm) }, onClick = {
					onDismissServerPicker()
					onAddServer()
				})
				DshMenuRow(label = "服务器管理…", leadingIcon = { DshSettingsIcon(it, dims.iconSm) }, onClick = {
					onDismissServerPicker()
					onManageServers()
				})
			}
		}
		if ("plugins" !in unpinnedPanels) {
			Box(
				modifier = Modifier
					.size(dims.sidebarRailButtonSize)
					.clip(shapes.md)
					.background(if (activeCenterPane == NativeCenterPane.PLUGINS) colors.interactiveBgHover else colors.transparent)
					.clickable { onOpenCenterPane(NativeCenterPane.PLUGINS) }
					.semantics {
						role = Role.Button
						contentDescription = "插件"
					},
				contentAlignment = Alignment.Center,
			) {
				DshPluginPinwheelIcon(color = colors.labelPrimary, size = dims.iconLg)
			}
		}
		if ("automations" !in unpinnedPanels) {
			Box(
				modifier = Modifier
					.size(dims.sidebarRailButtonSize)
					.clip(shapes.md)
					.background(if (activeCenterPane == NativeCenterPane.AUTOMATIONS) colors.interactiveBgHover else colors.transparent)
					.clickable { onOpenCenterPane(NativeCenterPane.AUTOMATIONS) }
					.semantics {
						role = Role.Button
						contentDescription = "自动化任务"
					},
				contentAlignment = Alignment.Center,
			) {
				DshClockIcon(color = colors.labelPrimary, size = dims.iconLg)
			}
		}
		state.pluginUiCatalog.sidebarPanels.forEach { panel ->
			if (panel.panelId !in unpinnedPanels) {
				val selected = (activeCenterPane as? NativeCenterPane.ExtensionPanel)?.panelId == panel.panelId
				Box(
					modifier = Modifier
						.size(dims.sidebarRailButtonSize)
						.clip(shapes.md)
						.background(if (selected) colors.interactiveBgHover else colors.transparent)
						.clickable {
							onOpenCenterPane(
								NativeCenterPane.ExtensionPanel(
									panelId = panel.panelId,
									packageName = panel.packageName,
									label = panel.label,
								),
							)
						}
						.semantics {
							role = Role.Button
							contentDescription = panel.label
						},
					contentAlignment = Alignment.Center,
				) {
					DshDynamicPluginSvgIcon(
						svgMarkup = panel.svgMarkup,
						tint = colors.labelPrimary,
						size = dims.iconLg,
						selected = selected,
					)
				}
			}
		}
		Box {
			var railMoreOpen by remember { mutableStateOf(false) }
			Box(
				modifier = Modifier
					.size(dims.sidebarRailButtonSize)
					.clip(shapes.md)
					.clickable { railMoreOpen = true }
					.semantics {
						role = Role.Button
						contentDescription = "更多"
					},
				contentAlignment = Alignment.Center,
			) {
				DshAppsAddIcon(color = colors.labelPrimary, size = dims.iconLg)
			}
			DshAnchoredPopover(
				expanded = railMoreOpen,
				onDismissRequest = { railMoreOpen = false },
				width = dims.popoverNarrowWidth,
			) {
				if ("plugins" in unpinnedPanels) {
					DshMenuRow(
						label = "插件",
						leadingIcon = { DshPluginPinwheelIcon(it, dims.iconSm) },
						onClick = { railMoreOpen = false; onOpenCenterPane(NativeCenterPane.PLUGINS) },
					)
				}
				if ("automations" in unpinnedPanels) {
					DshMenuRow(
						label = "自动化任务",
						leadingIcon = { DshClockIcon(it, dims.iconSm) },
						onClick = { railMoreOpen = false; onOpenCenterPane(NativeCenterPane.AUTOMATIONS) },
					)
				}
				state.pluginUiCatalog.sidebarPanels.forEach { panel ->
					if (panel.panelId in unpinnedPanels) {
						DshMenuRow(
							label = panel.label,
							leadingIcon = {
								DshDynamicPluginSvgIcon(
									svgMarkup = panel.svgMarkup,
									tint = it,
									size = dims.iconSm,
								)
							},
							onClick = {
								railMoreOpen = false
								onOpenCenterPane(
									NativeCenterPane.ExtensionPanel(
										panelId = panel.panelId,
										packageName = panel.packageName,
										label = panel.label,
									),
								)
							},
						)
					}
				}
				if (unpinnedPanels.isNotEmpty()) DshMenuDivider()
				DshMenuRow(
					label = "浏览更多插件",
					leadingIcon = { DshPluginPinwheelIcon(it, dims.iconSm) },
					onClick = { railMoreOpen = false; onOpenCenterPane(NativeCenterPane.PLUGINS) },
				)
				DshMenuRow(
					label = "创建你的插件",
					leadingIcon = { DshPlusIcon(it, dims.iconSm) },
					onClick = { railMoreOpen = false; onCreatePluginDraft("创建一个带左侧栏入口的 DSH 插件。") },
				)
			}
		}
		Box(
			modifier = Modifier
				.size(dims.sidebarRailButtonSize)
				.clip(shapes.md)
				.clickable(onClick = onOpenDirectoryPicker)
				.semantics {
					role = Role.Button
					contentDescription = "添加工作区"
				},
			contentAlignment = Alignment.Center,
		) {
			DshProjectAddIcon(color = colors.labelPrimary, size = dims.iconLg)
		}
		Box(
			modifier = Modifier
				.size(dims.sidebarRailButtonSize)
				.clip(shapes.md)
				.clickable(onClick = onExpandForSearch)
				.semantics {
					role = Role.Button
					contentDescription = "搜索会话"
				},
			contentAlignment = Alignment.Center,
		) {
			DshSearchIcon(color = colors.labelPrimary, size = dims.iconLg)
		}
		Spacer(Modifier.weight(1f))
		Box {
			Box(
				modifier = Modifier
					.size(dims.sidebarRailButtonSize)
					.clip(shapes.md)
					.clickable { onRailAccountMenuOpenChange(true) }
					.semantics {
						role = Role.Button
						contentDescription = "账号与设置"
					},
				contentAlignment = Alignment.Center,
			) {
				NativeAccountAvatar(state.accountProfile.takeIf { signedIn }, dims.avatarCircleSize, dims.iconSm)
			}
			DshAnchoredPopover(
				expanded = railAccountMenuOpen,
				onDismissRequest = { onRailAccountMenuOpenChange(false) },
				width = dims.popoverNarrowWidth,
				preferAbove = true,
			) {
				DshMenuRow(label = "设置", leadingIcon = { DshSettingsIcon(it, dims.iconSm) }, onClick = {
					onRailAccountMenuOpenChange(false)
					onOpenSettings()
				})
				DshMenuRow(label = "服务器管理", leadingIcon = { DshServerIcon(it, dims.iconSm) }, onClick = {
					onRailAccountMenuOpenChange(false)
					onManageServers()
				})
				if (signedIn) {
					DshMenuDivider()
					DshMenuRow(label = "退出登录", destructive = true, onClick = {
						onRailAccountMenuOpenChange(false)
						onRequestSignOut()
					})
				}
			}
		}
	}
}

@Composable
private fun ExpandedSidebarPanelsSection(
	extensionPanels: List<NativePluginSidebarPanel>,
	activeCenterPane: NativeCenterPane,
	unpinnedPanels: Set<String>,
	panelMoreMenuOpen: Boolean,
	onPanelMoreMenuOpenChange: (Boolean) -> Unit,
	onOpenCenterPane: (NativeCenterPane) -> Unit,
	onSetPanelPinned: (String, Boolean) -> Unit,
	onCreatePluginDraft: (String) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	Column(
		modifier = Modifier.padding(horizontal = dims.sidebarRowOuterInset),
		verticalArrangement = Arrangement.spacedBy(spacing.xxs),
	) {
		if ("plugins" !in unpinnedPanels) {
			SidebarNavRow(
				label = "插件",
				selected = activeCenterPane == NativeCenterPane.PLUGINS,
				icon = { tint -> DshPluginPinwheelIcon(tint, dims.iconMd) },
				onClick = { onOpenCenterPane(NativeCenterPane.PLUGINS) },
			)
		}
		if ("automations" !in unpinnedPanels) {
			SidebarNavRow(
				label = "自动化任务",
				selected = activeCenterPane == NativeCenterPane.AUTOMATIONS,
				icon = { tint -> DshClockIcon(tint, dims.iconMd) },
				onClick = { onOpenCenterPane(NativeCenterPane.AUTOMATIONS) },
			)
		}
		extensionPanels.forEach { panel ->
			if (panel.panelId !in unpinnedPanels) {
				val selected = (activeCenterPane as? NativeCenterPane.ExtensionPanel)?.panelId == panel.panelId
				SidebarNavRow(
					label = panel.label,
					selected = selected,
					icon = { tint ->
						DshDynamicPluginSvgIcon(
							svgMarkup = panel.svgMarkup,
							tint = tint,
							size = dims.iconMd,
							selected = selected,
						)
					},
					onClick = {
						onOpenCenterPane(
							NativeCenterPane.ExtensionPanel(
								panelId = panel.panelId,
								packageName = panel.packageName,
								label = panel.label,
							),
						)
					},
				)
			}
		}
		Box {
			SidebarNavRow(
				label = "更多",
				selected = panelMoreMenuOpen,
				icon = { tint -> DshAppsAddIcon(tint, dims.iconMd) },
				onClick = { onPanelMoreMenuOpenChange(!panelMoreMenuOpen) },
			)
			DshAnchoredPopover(
				expanded = panelMoreMenuOpen,
				onDismissRequest = { onPanelMoreMenuOpenChange(false) },
				width = dims.popoverNarrowWidth,
			) {
				val showUnpinnedPlugins = "plugins" in unpinnedPanels
				val showUnpinnedAuto = "automations" in unpinnedPanels
				val unpinnedExtPanels = extensionPanels.filter { it.panelId in unpinnedPanels }
				val pinnedExtPanels = extensionPanels.filter { it.panelId !in unpinnedPanels }
				if (showUnpinnedPlugins) {
					DshMenuRow(
						label = "插件",
						selected = activeCenterPane == NativeCenterPane.PLUGINS,
						leadingIcon = { DshPluginPinwheelIcon(it, dims.iconSm) },
						trailing = {
							DshIconButton(
								contentDesc = "固定到左侧栏",
								onClick = { onPanelMoreMenuOpenChange(false); onSetPanelPinned("plugins", true) },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshPinIcon(tint, size, filled = false) }
						},
						onClick = { onPanelMoreMenuOpenChange(false); onOpenCenterPane(NativeCenterPane.PLUGINS) },
					)
				}
				if (showUnpinnedAuto) {
					DshMenuRow(
						label = "自动化任务",
						selected = activeCenterPane == NativeCenterPane.AUTOMATIONS,
						leadingIcon = { DshClockIcon(it, dims.iconSm) },
						trailing = {
							DshIconButton(
								contentDesc = "固定到左侧栏",
								onClick = { onPanelMoreMenuOpenChange(false); onSetPanelPinned("automations", true) },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshPinIcon(tint, size, filled = false) }
						},
						onClick = { onPanelMoreMenuOpenChange(false); onOpenCenterPane(NativeCenterPane.AUTOMATIONS) },
					)
				}
				unpinnedExtPanels.forEach { panel ->
					DshMenuRow(
						label = panel.label,
						selected = (activeCenterPane as? NativeCenterPane.ExtensionPanel)?.panelId == panel.panelId,
						leadingIcon = { DshDynamicPluginSvgIcon(panel.svgMarkup, it, dims.iconSm) },
						trailing = {
							DshIconButton(
								contentDesc = "固定到左侧栏",
								onClick = { onPanelMoreMenuOpenChange(false); onSetPanelPinned(panel.panelId, true) },
								tint = colors.labelTertiary,
								iconSize = dims.iconXs,
								containerSize = dims.codeToolbarIconButtonSize,
							) { tint, size -> DshPinIcon(tint, size, filled = false) }
						},
						onClick = {
							onPanelMoreMenuOpenChange(false)
							onOpenCenterPane(
								NativeCenterPane.ExtensionPanel(
									panelId = panel.panelId,
									packageName = panel.packageName,
									label = panel.label,
								),
							)
						},
					)
				}
				if (showUnpinnedPlugins || showUnpinnedAuto || unpinnedExtPanels.isNotEmpty()) {
					DshMenuDivider()
				}
				DshMenuRow(
					label = "浏览更多插件",
					leadingIcon = { DshPluginPinwheelIcon(it, dims.iconSm) },
					onClick = {
						onPanelMoreMenuOpenChange(false)
						onOpenCenterPane(NativeCenterPane.PLUGINS)
					},
				)
				DshMenuRow(
					label = "创建你的插件",
					leadingIcon = { DshPlusIcon(it, dims.iconSm) },
					onClick = {
						onPanelMoreMenuOpenChange(false)
						onCreatePluginDraft("创建一个带左侧栏入口的 DSH 插件。")
					},
				)
				if (!showUnpinnedAuto || pinnedExtPanels.isNotEmpty()) {
					DshMenuDivider()
				}
				if (!showUnpinnedAuto) {
					DshMenuRow(
						label = "取消固定自动化任务",
						leadingIcon = { DshPinIcon(it, dims.iconSm, filled = true) },
						onClick = {
							onPanelMoreMenuOpenChange(false)
							onSetPanelPinned("automations", false)
						},
					)
				}
				pinnedExtPanels.forEach { panel ->
					DshMenuRow(
						label = "取消固定${panel.label}",
						leadingIcon = { DshPinIcon(it, dims.iconSm, filled = true) },
						onClick = {
							onPanelMoreMenuOpenChange(false)
							onSetPanelPinned(panel.panelId, false)
						},
					)
				}
			}
		}
	}
}
