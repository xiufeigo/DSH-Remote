package top.d1studio.dshremote.nativeui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.flow.StateFlow
import top.d1studio.dshremote.ProfileStore
import top.d1studio.dshremote.designsystem.DshBackIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshTabletShellFrame
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshTopBar

/**
 * Unified 1:1 Official DeepSeek Harness 0.4.0-rc.1 Workspace Shell for BOTH tablets (`>=768dp`)
 * and phones (`<768dp`). Sidebars, hero, conversation tabs, tool disclosures, composer popovers,
 * and multi-tab right sidebar share one cohesive codebase with zero split-brain duplication.
 */
@Composable
internal fun NativeWorkspaceShellScreen(
	state: NativeSessionsUiState,
	appearance: NativeAppearanceSettings,
	serverSnapshot: NativeServerSnapshot,
	serverPickerOpen: Boolean,
	tunnelRunning: Boolean,
	isConnectingServer: Boolean,
	initialSidebarCollapsed: Boolean = false,
	mobileDrawerOpen: Boolean,
	activeSessionId: String?,
	activeSessionTitle: String,
	activeTimelineState: NativeTimelineUiState? = null,
	activeTimelineStateFlow: StateFlow<NativeTimelineUiState>? = null,
	initialLeftWidthDp: Float? = null,
	initialRightWidthDp: Float? = null,
	onPaneWidthsChanged: (leftDp: Float?, rightDp: Float?) -> Unit = { _, _ -> },
	onToggleMobileDrawer: () -> Unit,
	onDismissMobileDrawer: () -> Unit,
	onToggleServerPicker: () -> Unit,
	onDismissServerPicker: () -> Unit,
	onSelectServer: (NativeServerEntry) -> Unit,
	onFindTunnelProfile: (String) -> ProfileStore.Profile?,
	onFindDirectNode: (String) -> ProfileStore.DirectNode?,
	onSaveDirectNode: (existingId: String?, name: String, url: String) -> String?,
	onSaveTunnelProfile: (
		existingId: String?,
		name: String,
		addr: String,
		port: Int,
		tunnelName: String,
		authToken: String,
		secretKey: String,
		strategy: String,
	) -> String?,
	onDeleteDirectNode: (String) -> Unit,
	onDeleteTunnelProfile: (String) -> Unit,
	onResetPin: (kind: String, id: String, rawUrl: String?) -> Unit,
	onImportLink: (String) -> Boolean,
	onConnectAfterServerSave: (isTunnel: Boolean, name: String, urlOrAddr: String) -> Unit,
	onStopTunnel: () -> Unit,
	onRefresh: () -> Unit,
	onQueryChange: (String) -> Unit,
	onSetArchiveFilter: (NativeSessionArchiveFilter) -> Unit,
	onOpenWebView: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenSettings: () -> Unit,
	onOpenSession: (NativeSessionSummary) -> Unit,
	onNewSessionHero: () -> Unit,
	onCreateSessionInWorkspace: (cwd: String?, workspaceId: String?, agentPreset: String?) -> Unit,
	onHeroSend: (cwd: String, workspaceId: String?, agentPreset: String?, text: String) -> Unit,
	onHeroModelSelect: (NativeModelSelection) -> Unit = {},
	onHeroPermissionSelect: (String) -> Unit = {},
	onToggleDirectoryBrowser: () -> Unit,
	onBrowseDirectory: (String?) -> Unit,
	onCreateDirectory: (parentPath: String, name: String) -> Unit,
	onSelectDirectory: (String, createWorkspaceFirst: Boolean) -> Unit,
	onConfirmInstallationDirectory: () -> Unit = {},
	onDismissInstallationDirectory: () -> Unit = {},
	onToggleHiddenDirectories: () -> Unit,
	onRenameWorkspace: (String, String) -> Unit,
	onDeleteWorkspace: (String) -> Unit,
	onArchiveAllWorkspaceSessions: (String) -> Unit,
	onTogglePinSession: (String) -> Unit,
	onToggleArchiveSession: (String) -> Unit,
	onRenameSession: (String, String) -> Unit,
	onMarkSessionRead: (String, Boolean) -> Unit,
	onForkSession: (String) -> Unit,
	onLoadPlugins: () -> Unit,
	onLoadBundleDetail: (String) -> Unit = {},
	onTogglePluginBundle: (String, Boolean) -> Unit,
	onTogglePluginRow: (String, Boolean) -> Unit = { _, _ -> },
	onInstallPlugin: (String, String?, () -> Unit) -> Unit = { _, _, _ -> },
	onClearInstallError: () -> Unit = {},
	onClearPluginNotice: () -> Unit = {},
	onUninstallPlugin: (String) -> Unit = {},
	onLoadMarket: (Boolean) -> Unit = {},
	onMarketQueryChange: (String) -> Unit = {},
	onSelectMarketIndex: (String) -> Unit = {},
	onSetMarketIndexes: (List<String>, () -> Unit) -> Unit = { _, done -> done() },
	onLoadSchedules: () -> Unit = {},
	onCreateSchedule: (title: String, prompt: String, timingJson: String, onSuccess: () -> Unit) -> Unit = { _, _, _, done -> done() },
	onEditSchedule: (id: String, action: String, patchJson: String?, expectedUpdatedAt: String?, onSuccess: () -> Unit) -> Unit = { _, _, _, _, done -> done() },
	onRunSchedule: (String) -> Unit = {},
	onLoadScheduleHistory: (String) -> Unit = {},
	onDeleteInactiveSchedules: () -> Unit = {},
	onClearScheduleNotice: () -> Unit = {},
	onStartSchedulePrompt: (String) -> Unit = {},
	gatewayOrigin: String? = null,
	connectionConfig: NativeConnectionConfig? = null,
	onLoadQuotaProviders: (Boolean) -> Unit = {},
	onMutateQuotaGateway: (provider: String?, family: String?, resetSuppressed: Boolean) -> Unit = { _, _, _ -> },
	onLoadAutoReviewSafeCalls: () -> Unit = {},
	onSetAutoReviewSafeCalls: (Boolean) -> Unit = {},
	onSetSidebarPanelPinned: (String, Boolean) -> Unit = { _, _ -> },
	onDismissComposerPresetNotice: () -> Unit = {},
	onDismissAccountNotification: (String) -> Unit = {},
	heroSeedDraft: String? = null,
	heroSeedPreset: String? = null,
	onConsumeHeroSeed: () -> Unit = {},
	onSeedHeroDraft: (prompt: String, preset: String?) -> Unit = { _, _ -> },
	onRefreshQuota: () -> Unit = {},
	onListTerminals: suspend () -> List<NativeTerminalInfo> = { emptyList() },
	onListTerminalShells: suspend () -> List<NativeTerminalShell> = { emptyList() },
	onCreateTerminal: suspend (String, Int, Int, String?) -> NativeTerminalInfo = { _, _, _, _ ->
		throw NativeApiException("capability-unavailable", 503, "Remote terminal unavailable")
	},
	onCloseTerminal: suspend (String) -> Boolean = { false },
	onAttachTerminal: (String) -> NativeTerminalConnection? = { null },
	onSignOutAccount: () -> Unit,
	onTimelineRefresh: () -> Unit,
	onToggleWorkspaceFiles: () -> Unit,
	onPrefetchWorkspaceFiles: () -> Unit = {},
	onWorkspaceFilesRetry: () -> Unit,
	onWorkspaceFilesUp: () -> Unit,
	onOpenWorkspaceDirectory: (NativeWorkspaceFileEntry) -> Unit,
	onToggleWorkspaceTreeDirectory: (NativeWorkspaceFileEntry) -> Unit = {},
	onToggleHiddenWorkspaceFiles: () -> Unit = {},
	onFocusRightSidebarTab: (String) -> Unit = {},
	onCloseRightSidebarTab: (String) -> Unit = {},
	onCloseOtherRightTabs: (String) -> Unit = {},
	onCloseRightTabsToEnd: (String) -> Unit = {},
	onBrowserTitleChange: (String) -> Unit = {},
	onRefreshStallCaptures: () -> Unit = {},
	onToggleTimelineDock: () -> Unit = {},
	onAddRightSidebarGuideTab: () -> Unit = {},
	onOpenRightSidebarKind: (NativeRightTabKind, String?) -> Unit = { _, _ -> },
	onLivePluginCatalogHarvested: (String) -> Unit = {},
	onNavigateFromPluginToSession: (String) -> Unit = {},
	onOpenWorkspaceFilePreview: (String) -> Unit,
	onReloadWorkspaceFilePreview: (String) -> Unit = {},
	onCloseWorkspaceFilePreview: () -> Unit,
	onLoadMoreWorkspaceFilePreview: () -> Unit,
	onSearchWorkspaceFiles: (String) -> Unit,
	onSaveWorkspaceFile: (NativeWorkspaceFileEntry) -> Unit,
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
	onDangerConfirmChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onReconcile: () -> Unit,
	onNewAttempt: () -> Unit,
	onToggleFeedback: (String, String) -> Unit,
	onSelectAgentPreset: (String) -> Unit = {},
	queueActions: NativeQueueActions?,
	onForkTimelineSession: (Long?) -> Unit,
	onRenameTimelineSession: (String) -> Unit,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onLoadLocalImage: (suspend (String) -> ByteArray?)? = null,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	var rightPanelExpanded by remember { mutableStateOf(false) }
	var rightPanelMounted by remember(activeSessionId) { mutableStateOf(false) }
	var activeCenterPane by remember { mutableStateOf(NativeCenterPane.WORKSPACE) }
	var jumpToSeq by remember { mutableStateOf<Long?>(null) }
	var serverFormTarget by remember { mutableStateOf<NativeServerFormTarget?>(null) }
	var pasteImportOpen by remember { mutableStateOf(false) }

	val resolvedTimelineState = activeTimelineStateFlow?.collectAsState()?.value ?: activeTimelineState
	val isRightPanelOpen = resolvedTimelineState?.workspaceFilesVisible == true && activeCenterPane == NativeCenterPane.WORKSPACE
	val rightPanelOpenState = rememberUpdatedState(isRightPanelOpen)
	val rightbarOpenProvider = remember { { rightPanelOpenState.value } }
	val contentTimelineState = remember(resolvedTimelineState) {
		resolvedTimelineState?.copy(workspaceFilesVisible = false)
	}
	val currentOnToggleWorkspaceFiles by rememberUpdatedState(onToggleWorkspaceFiles)
	val currentOnSeedHeroDraft by rememberUpdatedState(onSeedHeroDraft)
	val screenWidthDp = LocalConfiguration.current.screenWidthDp
	val sidebarCollapsedState = rememberSaveable { mutableStateOf(initialSidebarCollapsed) }
	val onToggleSidebar = remember(sidebarCollapsedState) {
		{ sidebarCollapsedState.value = !sidebarCollapsedState.value }
	}
	val leftSidebarCollapsedProvider = remember(sidebarCollapsedState) {
		{ sidebarCollapsedState.value }
	}
	val currentOnDismissMobileDrawer by rememberUpdatedState(onDismissMobileDrawer)
	val currentOnNewSessionHero by rememberUpdatedState(onNewSessionHero)
	val currentScreenWidthDp by rememberUpdatedState(screenWidthDp)
	val currentOnFindTunnelProfile by rememberUpdatedState(onFindTunnelProfile)
	val currentOnFindDirectNode by rememberUpdatedState(onFindDirectNode)
	val currentOnOpenSession by rememberUpdatedState(onOpenSession)
	val currentOnCreateSessionInWorkspace by rememberUpdatedState(onCreateSessionInWorkspace)
	val onHeaderNewSession = remember {
		{
			rightPanelExpanded = false
			activeCenterPane = NativeCenterPane.WORKSPACE
			currentOnDismissMobileDrawer()
			currentOnNewSessionHero()
		}
	}
	val onSidebarOpenCenterPane = remember {
		{ pane: NativeCenterPane ->
			activeCenterPane = pane
			currentOnDismissMobileDrawer()
		}
	}
	val onSidebarAddServer = remember {
		{ serverFormTarget = NativeServerFormTarget(isTunnel = true) }
	}
	val onSidebarEditServer = remember<(NativeServerEntry) -> Unit> {
		{ entry: NativeServerEntry ->
			if (entry.kind == NativeExistingSessionResolver.KIND_TUNNEL) {
				currentOnFindTunnelProfile(entry.id)?.let { p ->
					serverFormTarget = NativeServerFormTarget(isTunnel = true, tunnel = p)
				}
			} else {
				currentOnFindDirectNode(entry.id)?.let { d ->
					serverFormTarget = NativeServerFormTarget(isTunnel = false, direct = d)
				}
			}
		}
	}
	val onSidebarPasteImport = remember { { pasteImportOpen = true } }
	val onSidebarOpenSession = remember {
		{ session: NativeSessionSummary ->
			activeCenterPane = NativeCenterPane.WORKSPACE
			currentOnDismissMobileDrawer()
			currentOnOpenSession(session)
		}
	}
	val onSidebarCreateSessionInWorkspace = remember {
		{ cwd: String?, wsId: String? ->
			activeCenterPane = NativeCenterPane.WORKSPACE
			currentOnDismissMobileDrawer()
			currentOnCreateSessionInWorkspace(cwd, wsId, null)
		}
	}
	val onSidebarCreatePluginDraft = remember {
		{ prompt: String ->
			activeCenterPane = NativeCenterPane.WORKSPACE
			currentOnDismissMobileDrawer()
			currentOnSeedHeroDraft(prompt, "cordis")
		}
	}
	val onOpenCollapsedLeftSidebar = remember(sidebarCollapsedState) {
		{
			val collapsedNow = sidebarCollapsedState.value
			if (!collapsedNow && rightPanelOpenState.value) {
				rightPanelExpanded = false
				currentOnToggleWorkspaceFiles()
			} else {
				if (collapsedNow && rightPanelOpenState.value && currentScreenWidthDp < 1024) {
					rightPanelExpanded = false
					currentOnToggleWorkspaceFiles()
				}
				sidebarCollapsedState.value = !collapsedNow
			}
		}
	}
	val onCloseRightPanel = remember {
		{
			rightPanelExpanded = false
			currentOnToggleWorkspaceFiles()
		}
	}
	val onToggleRightExpand = remember { { rightPanelExpanded = !rightPanelExpanded } }
	val onRightBrowsePlugins = remember {
		{
			rightPanelExpanded = false
			activeCenterPane = NativeCenterPane.PLUGINS
		}
	}
	val onRightCreatePluginDraft = remember {
		{ prompt: String ->
			rightPanelExpanded = false
			activeCenterPane = NativeCenterPane.WORKSPACE
			currentOnSeedHeroDraft(prompt, "cordis")
		}
	}
	val onRightJumpToSeq = remember { { seq: Long -> jumpToSeq = seq } }
	val onConvJumpConsumed = remember { { jumpToSeq = null } }
	val onConvBrowsePlugins = remember { { activeCenterPane = NativeCenterPane.PLUGINS } }
	val onConvCreatePluginDraft = remember { { prompt: String -> currentOnSeedHeroDraft(prompt, "cordis") } }
	LaunchedEffect(isRightPanelOpen) {
		if (isRightPanelOpen) rightPanelMounted = true
	}
	LaunchedEffect(activeSessionId, resolvedTimelineState?.capabilities?.workspaceFiles) {
		if (activeSessionId != null && resolvedTimelineState?.capabilities?.workspaceFiles == true) {
			kotlinx.coroutines.delay(220)
			onPrefetchWorkspaceFiles()
			rightPanelMounted = true
		}
	}
	LaunchedEffect(resolvedTimelineState?.workspaceFilesVisible) {
		if (resolvedTimelineState?.workspaceFilesVisible != true) rightPanelExpanded = false
	}
	LaunchedEffect(activeSessionId) {
		if (activeSessionId != null) activeCenterPane = NativeCenterPane.WORKSPACE
	}
	BackHandler(enabled = rightPanelExpanded && resolvedTimelineState?.workspaceFilesVisible == true) {
		rightPanelExpanded = false
	}

	// Modals hoisted above the 3-column shell
	if (state.directoryBrowserVisible) {
		NativeDirectoryPickerDialog(
			state = state,
			onDismiss = onToggleDirectoryBrowser,
			onBrowse = onBrowseDirectory,
			onCreateDirectory = onCreateDirectory,
			onToggleHidden = onToggleHiddenDirectories,
			onSelectDirectory = { path -> onSelectDirectory(path, true) },
		)
	}
	serverFormTarget?.let { target ->
		NativeServerEditDialog(
			initialTarget = target,
			onDismiss = { serverFormTarget = null },
			onSaveDirect = onSaveDirectNode,
			onSaveTunnel = onSaveTunnelProfile,
			onDeleteDirect = onDeleteDirectNode,
			onDeleteTunnel = onDeleteTunnelProfile,
			onResetPin = onResetPin,
			onConnectAfterSave = onConnectAfterServerSave,
		)
	}
	if (state.pendingInstallationDirPath != null) {
		val colors = DshTheme.colors
		val spacing = DshTheme.spacing
		val dims = DshTheme.dimensions
		val typography = DshTheme.typography
		top.d1studio.dshremote.designsystem.DshModalDialog(
			onDismissRequest = onDismissInstallationDirectory,
			maxWidth = dims.modalFormWidth,
		) {
			BasicText(NativeStrings.installDirTitle, style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText(NativeStrings.installDirDesc, style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.lg))
			androidx.compose.foundation.layout.Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
			) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismissInstallationDirectory)
				Spacer(Modifier.padding(start = spacing.sm))
				DshButton(label = NativeStrings.installDirProceed, variant = DshButtonVariant.Danger, size = DshButtonSize.Sm, onClick = onConfirmInstallationDirectory)
			}
		}
	}
	if (pasteImportOpen) {
		NativePasteImportDialog(
			onDismiss = { pasteImportOpen = false },
			onImport = onImportLink,
		)
	}

	val rightPanelContent: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? =
		if ((rightPanelMounted || isRightPanelOpen) && contentTimelineState != null && activeCenterPane == NativeCenterPane.WORKSPACE) {
			{
				NativeWorkspaceFilesOverlay(
					state = contentTimelineState,
					onClose = onCloseRightPanel,
					onRetry = onWorkspaceFilesRetry,
					onToggleTreeDirectory = onToggleWorkspaceTreeDirectory,
					onToggleHiddenFiles = onToggleHiddenWorkspaceFiles,
					onOpenFilePreview = onOpenWorkspaceFilePreview,
					onReloadFilePreview = onReloadWorkspaceFilePreview,
					onLoadMorePreview = onLoadMoreWorkspaceFilePreview,
					onSearchFiles = onSearchWorkspaceFiles,
					onFocusTab = onFocusRightSidebarTab,
					onCloseTab = onCloseRightSidebarTab,
					onCloseOtherTabs = onCloseOtherRightTabs,
					onCloseTabsToEnd = onCloseRightTabsToEnd,
					onAddGuideTab = onAddRightSidebarGuideTab,
					onOpenKindTab = onOpenRightSidebarKind,
					onBrowsePlugins = onRightBrowsePlugins,
					onCreatePluginDraft = onRightCreatePluginDraft,
					onBrowserTitleChange = onBrowserTitleChange,
					onRefreshStallCaptures = onRefreshStallCaptures,
					onSave = onSaveWorkspaceFile,
					onJumpToSeq = onRightJumpToSeq,
					onReconcile = onReconcile,
					onNewAttempt = onNewAttempt,
					sessionId = activeSessionId,
					gatewayOrigin = gatewayOrigin,
					connectionConfig = connectionConfig,
					onListTerminals = onListTerminals,
					onListTerminalShells = onListTerminalShells,
					onCreateTerminal = onCreateTerminal,
					onCloseTerminal = onCloseTerminal,
					onAttachTerminal = onAttachTerminal,
					codeFontSizeSp = appearance.codeFontSizeSp,
					terminalFontSizeSp = appearance.terminalFontSizeSp,
					expanded = rightPanelExpanded,
					onToggleExpand = onToggleRightExpand,
				)
			}
		} else {
			null
		}

	DshTabletShellFrame(
		leftSidebarCollapsedProvider = leftSidebarCollapsedProvider,
		stabilizeCenterMinWidth = if (activeCenterPane == NativeCenterPane.WORKSPACE) {
			DshTheme.dimensions.chatContentMaxWidth + DshTheme.spacing.section * 2
		} else {
			null
		},
		mobileDrawerOpen = mobileDrawerOpen,
		onDismissMobileDrawer = onDismissMobileDrawer,
		rightPanelExpanded = rightPanelExpanded,
		initialLeftWidthDp = initialLeftWidthDp,
		initialRightWidthDp = initialRightWidthDp,
		onPaneWidthsChanged = onPaneWidthsChanged,
		leftSidebar = { collapsed ->
			NativeSidebarPane(
				collapsed = collapsed,
				state = state,
				serverSnapshot = serverSnapshot,
				serverPickerOpen = serverPickerOpen,
				tunnelRunning = tunnelRunning,
				isConnectingServer = isConnectingServer,
				activeCenterPane = activeCenterPane,
				activeSessionId = activeSessionId,
				onToggleCollapse = onToggleSidebar,
				onNewSession = onHeaderNewSession,
				onOpenCenterPane = onSidebarOpenCenterPane,
				onToggleServerPicker = onToggleServerPicker,
				onDismissServerPicker = onDismissServerPicker,
				onSelectServer = onSelectServer,
				onAddServer = onSidebarAddServer,
				onEditServer = onSidebarEditServer,
				onPasteImport = onSidebarPasteImport,
				onStopTunnel = onStopTunnel,
				onManageServers = onOpenConnectionSettings,
				onOpenSettings = onOpenSettings,
				onOpenWebView = onOpenWebView,
				onQueryChange = onQueryChange,
				onSetArchiveFilter = onSetArchiveFilter,
				onOpenDirectoryPicker = onToggleDirectoryBrowser,
				onOpenSession = onSidebarOpenSession,
				onCreateSessionInWorkspace = onSidebarCreateSessionInWorkspace,
				onRenameWorkspace = onRenameWorkspace,
				onDeleteWorkspace = onDeleteWorkspace,
				onArchiveAllWorkspaceSessions = onArchiveAllWorkspaceSessions,
				onTogglePinSession = onTogglePinSession,
				onToggleArchiveSession = onToggleArchiveSession,
				onRenameSession = onRenameSession,
				onMarkSessionRead = onMarkSessionRead,
				onForkSession = onForkSession,
				onSignOutAccount = onSignOutAccount,
				unpinnedPanels = appearance.unpinnedSidebarPanels,
				onSetPanelPinned = onSetSidebarPanelPinned,
				onCreatePluginDraft = onSidebarCreatePluginDraft,
				onDismissAccountNotification = onDismissAccountNotification,
			)
		},
		rightPanel = rightPanelContent,
		rightPanelOpen = isRightPanelOpen,
	) {
		val isCompact = LocalConfiguration.current.screenWidthDp < DshTheme.dimensions.drawerBreakpoint.value.toInt()
		val toggleSidebarAction = if (isCompact) onToggleMobileDrawer else onOpenCollapsedLeftSidebar
		val headerNewSessionAction = if (isCompact) null else onHeaderNewSession
		when (val pane = activeCenterPane) {
			NativeCenterPane.Plugins -> {
				NativePluginManagerPane(
					state = state,
					showSidebarToggle = true,
					onToggleSidebar = toggleSidebarAction,
					onNewSession = headerNewSessionAction,
					observeSidebarCollapse = true,
					onLoadPlugins = onLoadPlugins,
					onLoadBundleDetail = onLoadBundleDetail,
					onToggleBundle = onTogglePluginBundle,
					onToggleRow = onTogglePluginRow,
					onInstallPlugin = onInstallPlugin,
					onClearInstallError = onClearInstallError,
					onClearNotice = onClearPluginNotice,
					onUninstallPlugin = onUninstallPlugin,
					onLoadMarket = onLoadMarket,
					onMarketQueryChange = onMarketQueryChange,
					onSelectMarketIndex = onSelectMarketIndex,
					onSetMarketIndexes = onSetMarketIndexes,
					onLoadQuotaProviders = onLoadQuotaProviders,
					onMutateQuotaGateway = onMutateQuotaGateway,
					onLoadAutoReviewSafeCalls = onLoadAutoReviewSafeCalls,
					onSetAutoReviewSafeCalls = onSetAutoReviewSafeCalls,
					connectionConfig = connectionConfig,
					chatFontSizeSp = appearance.chatFontSizeSp,
					onOpenExtensionPanel = { panel ->
						activeCenterPane = NativeCenterPane.ExtensionPanel(
							panelId = panel.panelId,
							packageName = panel.packageName,
							label = panel.label,
							targetSessionId = activeSessionId,
						)
					},
					onNavigateFromPluginToSession = { sid ->
						activeCenterPane = NativeCenterPane.WORKSPACE
						onNavigateFromPluginToSession(sid)
					},
					onLivePluginCatalogHarvested = onLivePluginCatalogHarvested,
					onOpenSettings = onOpenSettings,
					onOpenWebView = onOpenWebView,
				)
			}
			is NativeCenterPane.ExtensionPanel -> {
				if (connectionConfig != null) {
					NativePluginWebIsland(
						config = connectionConfig,
						target = NativePluginIslandTarget.MainPanel(
							panelId = pane.panelId,
							packageName = pane.packageName,
							label = pane.label,
							sessionId = pane.targetSessionId ?: activeSessionId,
						),
						chatFontSizeSp = appearance.chatFontSizeSp,
						onNavigateToSession = { sid ->
							activeCenterPane = NativeCenterPane.Workspace
							onNavigateFromPluginToSession(sid)
						},
						onLiveCatalogHarvested = onLivePluginCatalogHarvested,
						onExit = { activeCenterPane = NativeCenterPane.Workspace },
						onToggleLeftSidebar = toggleSidebarAction,
						onNewSession = headerNewSessionAction,
					)
				} else {
					Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
						NativeMessagePanel(
							title = pane.label,
							body = "当前连接未就绪，请先连接服务器后再打开该插件面板。",
						)
					}
				}
			}
			NativeCenterPane.Automations -> {
				NativeAutomationsPane(
					state = state,
					showSidebarToggle = true,
					onToggleSidebar = toggleSidebarAction,
					onNewSession = headerNewSessionAction,
					observeSidebarCollapse = true,
					onLoadSchedules = onLoadSchedules,
					onCreateSchedule = onCreateSchedule,
					onEditSchedule = onEditSchedule,
					onRunSchedule = onRunSchedule,
					onLoadScheduleHistory = onLoadScheduleHistory,
					onDeleteInactiveSchedules = onDeleteInactiveSchedules,
					onClearScheduleNotice = onClearScheduleNotice,
					onStartSchedulePrompt = { prompt ->
						activeCenterPane = NativeCenterPane.WORKSPACE
						onStartSchedulePrompt(prompt)
					},
				)
			}
			NativeCenterPane.Workspace -> {
				if (contentTimelineState != null && activeSessionId != null) {
					NativeConversationPane(
						fallbackTitle = activeSessionTitle.ifBlank { activeSessionId },
						state = contentTimelineState,
						appearance = appearance,
						showSidebarToggle = true,
						rightbarOpenProvider = rightbarOpenProvider,
						jumpToSeq = jumpToSeq,
						onJumpConsumed = onConvJumpConsumed,
						onToggleSidebar = toggleSidebarAction,
						onNewSession = headerNewSessionAction,
						observeSidebarCollapse = true,
						onToggleRightbar = onToggleWorkspaceFiles,
						onOpenFilePreview = onOpenWorkspaceFilePreview,
						onSaveDelivery = onSaveWorkspaceFile,
						onRefresh = onTimelineRefresh,
						onOpenWebView = onOpenWebView,
						onDraftChange = onDraftChange,
						onSend = onSend,
						onCancel = onCancel,
						onLoadOlder = onLoadOlder,
						onApproval = onApproval,
						onQuestionOption = onQuestionOption,
						onQuestionCustom = onQuestionCustom,
						onAnswerQuestions = onAnswerQuestions,
						onToggleControls = onToggleControls,
						onModelSelect = onModelSelect,
						onPermission = onPermission,
						onRefreshQuota = onRefreshQuota,
						onDangerConfirmChange = onDangerConfirmChange,
						onDangerConfirm = onDangerConfirm,
						onAddAttachments = onAddAttachments,
						onRetryAttachment = onRetryAttachment,
						onRemoveAttachment = onRemoveAttachment,
						onSearchWorkspaceFiles = onSearchWorkspaceFiles,
						onToggleFeedback = onToggleFeedback,
						onForkSession = onForkTimelineSession,
						onRenameSession = onRenameTimelineSession,
						onLoadImage = onLoadImage,
						onLoadLocalImage = onLoadLocalImage,
						onSaveImage = onSaveImage,
						onToggleTimelineDock = onToggleTimelineDock,
						onReconcile = onReconcile,
						onNewAttempt = onNewAttempt,
						agentPresetRoster = state.agentPresetRoster,
						onSelectAgentPreset = onSelectAgentPreset,
						composerPresetNoticeDismissed = appearance.composerPresetNoticeDismissed,
						onDismissComposerPresetNotice = onDismissComposerPresetNotice,
						onBrowsePlugins = onConvBrowsePlugins,
						onCreatePluginDraft = onConvCreatePluginDraft,
						queueActions = queueActions,
						pluginUiCatalog = state.pluginUiCatalog,
						onOpenExtensionPanelForSession = { panel, sid ->
							activeCenterPane = NativeCenterPane.ExtensionPanel(
								panelId = panel.panelId,
								packageName = panel.packageName,
								label = panel.label,
								targetSessionId = sid,
							)
						},
					)
				} else {
					NativeHeroPane(
						state = state,
						showSidebarToggle = true,
						onToggleSidebar = toggleSidebarAction,
						onNewSession = headerNewSessionAction,
						observeSidebarCollapse = true,
						onOpenDirectoryPicker = onToggleDirectoryBrowser,
						onHeroSend = onHeroSend,
						onHeroModelSelect = onHeroModelSelect,
						onHeroPermissionSelect = onHeroPermissionSelect,
						onOpenWebView = onOpenWebView,
						defaultAgentPreset = resolveDefaultAgentPreset(appearance, state.agentPresetRoster),
						seedDraft = heroSeedDraft,
						seedPreset = heroSeedPreset,
						onConsumeSeed = onConsumeHeroSeed,
					)
				}
			}
		}
	}
}

/** Standalone timeline screen used by `NativeSessionDetailActivity` (deep links / recovery intents). */
@Composable
internal fun NativeTimelineScreen(
	fallbackTitle: String,
	queueActions: NativeQueueActions,
	state: NativeTimelineUiState,
	appearance: NativeAppearanceSettings = NativeAppearanceSettings(),
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onOpenWebView: () -> Unit,
	onToggleWorkspaceFiles: () -> Unit,
	onPrefetchWorkspaceFiles: () -> Unit = {},
	onWorkspaceFilesRetry: () -> Unit,
	onWorkspaceFilesUp: () -> Unit,
	onOpenWorkspaceDirectory: (NativeWorkspaceFileEntry) -> Unit,
	onToggleWorkspaceTreeDirectory: (NativeWorkspaceFileEntry) -> Unit = {},
	onToggleHiddenWorkspaceFiles: () -> Unit = {},
	onFocusRightSidebarTab: (String) -> Unit = {},
	onCloseRightSidebarTab: (String) -> Unit = {},
	onCloseOtherRightTabs: (String) -> Unit = {},
	onCloseRightTabsToEnd: (String) -> Unit = {},
	onBrowserTitleChange: (String) -> Unit = {},
	onRefreshStallCaptures: () -> Unit = {},
	onToggleTimelineDock: () -> Unit = {},
	onAddRightSidebarGuideTab: () -> Unit = {},
	onOpenRightSidebarKind: (NativeRightTabKind, String?) -> Unit = { _, _ -> },
	onOpenWorkspaceFilePreview: (String) -> Unit = {},
	onReloadWorkspaceFilePreview: (String) -> Unit = {},
	onCloseWorkspaceFilePreview: () -> Unit = {},
	onLoadMoreWorkspaceFilePreview: () -> Unit = {},
	onSearchWorkspaceFiles: (String) -> Unit = {},
	onSaveWorkspaceFile: (NativeWorkspaceFileEntry) -> Unit,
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
	onDangerConfirmChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onReconcile: () -> Unit,
	onNewAttempt: () -> Unit,
	onToggleFeedback: (String, String) -> Unit = { _, _ -> },
	onForkSession: (Long?) -> Unit = {},
	onRenameSession: (String) -> Unit = {},
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onLoadLocalImage: (suspend (String) -> ByteArray?)? = null,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	var jumpToSeq by remember { mutableStateOf<Long?>(null) }
	var rightPanelMounted by remember { mutableStateOf(state.workspaceFilesVisible) }
	val rightOpenState = rememberUpdatedState(state.workspaceFilesVisible)
	val rightbarOpenProvider = remember { { rightOpenState.value } }
	val contentState = remember(state) { state.copy(workspaceFilesVisible = false) }
	LaunchedEffect(state.workspaceFilesVisible) {
		if (state.workspaceFilesVisible) rightPanelMounted = true
	}
	LaunchedEffect(state.capabilities?.workspaceFiles) {
		if (state.capabilities?.workspaceFiles == true) {
			kotlinx.coroutines.delay(220)
			onPrefetchWorkspaceFiles()
			rightPanelMounted = true
		}
	}
	DshTabletShellFrame(
		rightPanel = if (rightPanelMounted || state.workspaceFilesVisible) {
			{
				NativeWorkspaceFilesOverlay(
					state = contentState,
					onClose = onToggleWorkspaceFiles,
					onRetry = onWorkspaceFilesRetry,
					onToggleTreeDirectory = onToggleWorkspaceTreeDirectory,
					onToggleHiddenFiles = onToggleHiddenWorkspaceFiles,
					onOpenFilePreview = onOpenWorkspaceFilePreview,
					onReloadFilePreview = onReloadWorkspaceFilePreview,
					onLoadMorePreview = onLoadMoreWorkspaceFilePreview,
					onSearchFiles = onSearchWorkspaceFiles,
					onFocusTab = onFocusRightSidebarTab,
					onCloseTab = onCloseRightSidebarTab,
					onCloseOtherTabs = onCloseOtherRightTabs,
					onCloseTabsToEnd = onCloseRightTabsToEnd,
					onAddGuideTab = onAddRightSidebarGuideTab,
					onOpenKindTab = onOpenRightSidebarKind,
					onBrowserTitleChange = onBrowserTitleChange,
					onRefreshStallCaptures = onRefreshStallCaptures,
					onSave = onSaveWorkspaceFile,
					onJumpToSeq = { seq -> jumpToSeq = seq },
					onReconcile = onReconcile,
					onNewAttempt = onNewAttempt,
					codeFontSizeSp = appearance.codeFontSizeSp,
					terminalFontSizeSp = appearance.terminalFontSizeSp,
				)
			}
		} else {
			null
		},
		rightPanelOpen = state.workspaceFilesVisible,
	) {
		NativeConversationPane(
			fallbackTitle = fallbackTitle,
			state = contentState,
			appearance = appearance,
			showSidebarToggle = true,
			rightbarOpenProvider = rightbarOpenProvider,
			jumpToSeq = jumpToSeq,
			onJumpConsumed = { jumpToSeq = null },
			onToggleSidebar = onBack,
			onToggleRightbar = onToggleWorkspaceFiles,
			onOpenFilePreview = onOpenWorkspaceFilePreview,
			onSaveDelivery = onSaveWorkspaceFile,
			onRefresh = onRefresh,
			onOpenWebView = onOpenWebView,
			onDraftChange = onDraftChange,
			onSend = onSend,
			onCancel = onCancel,
			onLoadOlder = onLoadOlder,
			onApproval = onApproval,
			onQuestionOption = onQuestionOption,
			onQuestionCustom = onQuestionCustom,
			onAnswerQuestions = onAnswerQuestions,
			onToggleControls = onToggleControls,
			onModelSelect = onModelSelect,
			onPermission = onPermission,
			onDangerConfirmChange = onDangerConfirmChange,
			onDangerConfirm = onDangerConfirm,
			onAddAttachments = onAddAttachments,
			onRetryAttachment = onRetryAttachment,
			onRemoveAttachment = onRemoveAttachment,
			onSearchWorkspaceFiles = onSearchWorkspaceFiles,
			onToggleFeedback = onToggleFeedback,
			onForkSession = onForkSession,
			onRenameSession = onRenameSession,
			onLoadImage = onLoadImage,
			onLoadLocalImage = onLoadLocalImage,
			onSaveImage = onSaveImage,
			onToggleTimelineDock = onToggleTimelineDock,
			queueActions = queueActions,
			onReconcile = onReconcile,
			onNewAttempt = onNewAttempt,
		)
	}
}

@Composable
internal fun NativeMessagePanel(
	title: String,
	body: String,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	DshSurfaceCard(modifier = modifier.fillMaxWidth(), variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.xl) {
		Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
			BasicText(text = title, style = typography.bodyStrong14(colors.labelPrimary))
			BasicText(text = body, style = typography.secondary13(colors.labelSecondary))
		}
	}
}

@Composable
fun NativeConfigurationErrorScreen(
	message: String,
	onOpenWebView: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DshTopBar(
				title = NativeStrings.settings,
				leading = {
					DshIconButton(
						contentDesc = NativeStrings.back,
						onClick = onOpenWebView,
						tint = colors.labelPrimary,
					) { tint, size -> DshBackIcon(tint, size) }
				},
			)
			Box(modifier = Modifier.fillMaxSize().padding(spacing.xxl), contentAlignment = Alignment.Center) {
				DshSurfaceCard(
					modifier = Modifier.widthIn(max = dims.heroContentMaxWidth),
					variant = DshSurfaceCardVariant.Error,
					contentPadding = spacing.xl,
				) {
					BasicText("连接未就绪", style = typography.heading16(colors.stateErrorPrimary))
					Spacer(Modifier.height(spacing.xs))
					BasicText(message, style = typography.body14(colors.labelPrimary))
					Spacer(Modifier.height(spacing.lg))
					DshButton(
						label = NativeStrings.openWebView,
						variant = DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
						onClick = onOpenWebView,
					)
				}
			}
		}
	}
}
