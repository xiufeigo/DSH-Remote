package top.d1studio.dshremote.nativeui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.glassspike.GlassMode
import java.io.File

/**
 * Primary Kotlin/Compose root Activity for DSH Remote.
 * Unified phone (`<768dp`) and tablet (`>=768dp`) workspace shell with inline sessions,
 * server picker, tunnel startup, TLS cert verification, gateway login/pairing, and root Back.
 */
class NativeSessionsActivity : ComponentActivity() {
	private lateinit var appearancePreferences: NativeAppearancePreferences
	private lateinit var notificationPreferences: NativeNotificationPreferences
	private var notificationSettings by mutableStateOf(NativeNotificationSettings())
	private var notificationSystemStatus by mutableStateOf("检查中…")
	private var settingsModalOpen by mutableStateOf(false)
	private var settingsModalInitialSection by mutableStateOf<String?>(null)
	private var inlineSettingsStore: ViewModelStore? = null
	private var inlineSettingsViewModel by mutableStateOf<NativeSettingsViewModel?>(null)
	private val inlineNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		if (granted && NativeNotificationAvailability.canNotify(this)) {
			notificationPreferences.setEnabled(true)
		}
		refreshInlineNotificationState()
	}
	private lateinit var connectionController: NativeConnectionController
	private var debugGlassOverride: GlassMode? = null
	private var specializationEnabled by mutableStateOf(true)
	private var serverSnapshot by mutableStateOf(NativeServerSnapshot("当前服务器", emptyList()))
	private var sidebarCollapsed by mutableStateOf(false)
	private var serverPickerOpen by mutableStateOf(false)
	private var mobileDrawerOpen by mutableStateOf(false)
	private var showServerManager by mutableStateOf(false)

	private var activeConfig: NativeConnectionConfig? = null
	private var sessionsConfigKey: String? = null
	private var sessionsStore: ViewModelStore? = null
	private var sessionsViewModel by mutableStateOf<NativeSessionsViewModel?>(null)

	private var activeSessionId by mutableStateOf<String?>(null)
	private var activeSessionTitle by mutableStateOf("")
	private var activeTimelineStore: ViewModelStore? = null
	private var activeTimelineViewModel by mutableStateOf<NativeTimelineViewModel?>(null)
	private var pendingHeroPrompt: String? = null
	private var heroSeedDraft by mutableStateOf<String?>(null)
	private var heroSeedPreset by mutableStateOf<String?>(null)
	private var streamNotificationsAllowed = true

	private val settingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		if (result.resultCode == RESULT_OK) {
			val prompt = result.data?.getStringExtra(NativeSettingsActivity.RESULT_EXTRA_DRAFT_PROMPT)?.takeIf { it.isNotBlank() }
			val preset = result.data?.getStringExtra(NativeSettingsActivity.RESULT_EXTRA_DRAFT_PRESET)?.takeIf { it.isNotBlank() }
			if (prompt != null) {
				clearInlineSession()
				heroSeedDraft = prompt
				heroSeedPreset = preset
			}
		}
	}

	private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
		val viewModel = activeTimelineViewModel ?: return@registerForActivityResult
		importPickedAttachments(this, uris, viewModel)
	}
	private var pendingImageSave: NativePendingImageSave? = null
	private var pendingWorkspaceFileSave: Pair<NativeTimelineViewModel, NativeWorkspaceFileEntry>? = null
	private val workspaceFileSaver = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		val pending = pendingWorkspaceFileSave ?: return@registerForActivityResult
		pendingWorkspaceFileSave = null
		val uri = result.data?.data
		if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
		if (pending.first !== activeTimelineViewModel) {
			Toast.makeText(this, "会话已切换，请重新选择要保存的文件", Toast.LENGTH_SHORT).show()
			return@registerForActivityResult
		}
		try {
			val output = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("No output stream")
			pending.first.saveWorkspaceFile(pending.second, output)
		} catch (_: Exception) {
			Toast.makeText(this, "文件保存失败", Toast.LENGTH_SHORT).show()
		}
	}
	private val imageSaver = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		val pending = pendingImageSave ?: return@registerForActivityResult
		pendingImageSave = null
		val uri = result.data?.data
		if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
		try {
			val output = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("No output stream")
			output.use { it.write(pending.bytes) }
			Toast.makeText(this, "图片已保存", Toast.LENGTH_SHORT).show()
		} catch (_: Exception) {
			Toast.makeText(this, "图片保存失败", Toast.LENGTH_SHORT).show()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!BuildConfig.NATIVE_UI_ENABLED) {
			finish()
			return
		}
		appearancePreferences = NativeAppearancePreferences(this)
		appearancePreferences.snapshot()
		notificationPreferences = NativeNotificationPreferences(this)
		refreshInlineNotificationState()
		connectionController = NativeConnectionController(this)
		applyIntentOverrides(intent)
		enableEdgeToEdge()
		requestPeakDisplayRefreshRate(this)
		connectionController.bootstrapFromIntent(intent)

		setContent {
			val appearanceSettings by NativeAppearancePreferences.settingsFlow.collectAsState()
			val connectionState by connectionController.state.collectAsState()
			val pendingImport by connectionController.pendingImportState.collectAsState()
			val effectiveGlassMode = debugGlassOverride ?: appearanceSettings.glassMode
			val darkTheme = when (appearanceSettings.themeMode) {
				DshThemeMode.LIGHT -> false
				DshThemeMode.DARK -> true
				DshThemeMode.SYSTEM -> isSystemInDarkTheme()
			}

			LaunchedEffect(connectionState) {
				val ready = connectionState as? NativeConnectionUiState.Ready ?: return@LaunchedEffect
				ensureSessionsViewModel(ready.config)
				showServerManager = false
			}

			val currentSessionsVm = sessionsViewModel
			val sessionsState = currentSessionsVm?.state?.collectAsState()?.value
			val inlineTimelineVm = activeTimelineViewModel

			// Open newly created or forked sessions uniformly inline on BOTH phone and tablet.
			LaunchedEffect(sessionsState?.lastCreatedSessionId) {
				val createdId = sessionsState?.lastCreatedSessionId ?: return@LaunchedEffect
				currentSessionsVm.consumeCreatedSessionId()
				if (NativeSessionDetailActivity.SESSION_ID_PATTERN.matches(createdId)) {
					val title = sessionsState.sessions.firstOrNull { it.id == createdId }?.displayTitle ?: NativeStrings.newSession
					openInlineSession(createdId, title)
				}
			}
			LaunchedEffect(inlineTimelineVm) {
				val vm = inlineTimelineVm ?: return@LaunchedEffect
				vm.state
					.map { it.lastForkedSessionId }
					.distinctUntilChanged()
					.collect { forkedId ->
						if (forkedId == null) return@collect
						vm.consumeForkedSessionId()
						sessionsViewModel?.refresh()
						if (NativeSessionDetailActivity.SESSION_ID_PATTERN.matches(forkedId)) {
							openInlineSession(forkedId, NativeStrings.newSession)
						}
					}
			}

			LaunchedEffect(activeSessionId, inlineTimelineVm) {
				val id = activeSessionId ?: return@LaunchedEffect
				val vm = inlineTimelineVm ?: return@LaunchedEffect
				vm.state
					.map { it.sessionTitleOverride?.takeIf { title -> title.isNotBlank() } }
					.distinctUntilChanged()
					.collect { overrideTitle ->
						if (overrideTitle == null) return@collect
						activeSessionTitle = overrideTitle
						sessionsViewModel?.applyLiveSessionTitle(id, overrideTitle)
					}
			}

			LaunchedEffect(inlineTimelineVm, activeSessionId, pendingHeroPrompt) {
				val queued = pendingHeroPrompt ?: return@LaunchedEffect
				val vm = inlineTimelineVm ?: return@LaunchedEffect
				if (activeSessionId == null) return@LaunchedEffect
				vm.state
					.map { it.capabilities?.sessionPrompt == true && it.liveConnected }
					.distinctUntilChanged()
					.collect { ready ->
						if (ready && pendingHeroPrompt == queued) {
							pendingHeroPrompt = null
							sessionsViewModel?.state?.value?.heroSelectedModel?.let { vm.selectModel(it) }
							sessionsViewModel?.state?.value?.heroSelectedPermission?.let { vm.requestPermission(it) }
							vm.updateDraft(queued)
							vm.sendPrompt()
						}
					}
			}

			LaunchedEffect(
				sessionsState?.accountState,
				sessionsState?.accountProfile,
				sessionsState?.accountBalance,
				sessionsState?.accountNotifications,
				sessionsState?.agentPresetRoster,
				inlineSettingsViewModel,
			) {
				val vm = inlineSettingsViewModel ?: return@LaunchedEffect
				val ss = sessionsState ?: return@LaunchedEffect
				vm.syncFromWorkspaceState(
					accountState = ss.accountState,
					accountProfile = ss.accountProfile,
					accountBalance = ss.accountBalance,
					accountNotifications = ss.accountNotifications,
					agentPresetRoster = ss.agentPresetRoster,
				)
			}

			val hasTimelineBackOverlay by remember(inlineTimelineVm) {
				inlineTimelineVm?.state
					?.map { it.workspaceFilesVisible || it.controlsPanel != null }
					?.distinctUntilChanged()
					?: flowOf(false)
			}.collectAsState(initial = false)

			val hasOverlayBack = pendingImport != null ||
				settingsModalOpen ||
				(showServerManager && connectionState is NativeConnectionUiState.Ready) ||
				(!showServerManager && (
					connectionState is NativeConnectionUiState.NeedsCertTrust ||
						connectionState is NativeConnectionUiState.NeedsAuth ||
						connectionState is NativeConnectionUiState.Failed
					)) ||
				hasTimelineBackOverlay ||
				(sessionsState?.directoryBrowserVisible == true) ||
				serverPickerOpen ||
				mobileDrawerOpen ||
				activeSessionId != null

			BackHandler(enabled = hasOverlayBack && !settingsModalOpen) {
				val currentTimelineState = inlineTimelineVm?.state?.value
				when {
					pendingImport != null -> connectionController.dismissImportLink()
					showServerManager && connectionState is NativeConnectionUiState.Ready -> showServerManager = false
					!showServerManager && connectionState is NativeConnectionUiState.NeedsCertTrust -> {
						connectionController.rejectCurrentCertificate()
						showServerManager = true
					}
					!showServerManager && (connectionState is NativeConnectionUiState.NeedsAuth || connectionState is NativeConnectionUiState.Failed) -> {
						showServerManager = true
					}
					currentTimelineState?.workspaceFilesVisible == true && inlineTimelineVm != null -> {
						if (currentTimelineState.workspaceFilePreviewPath != null) inlineTimelineVm.closeWorkspaceFilePreview()
						else if (currentTimelineState.workspaceFilesCanGoUp) inlineTimelineVm.workspaceFilesUp()
						else inlineTimelineVm.closeWorkspaceFiles()
					}
					currentTimelineState?.controlsPanel != null && inlineTimelineVm != null -> {
						inlineTimelineVm.toggleControlsPanel(currentTimelineState.controlsPanel)
					}
					sessionsState?.directoryBrowserVisible == true -> currentSessionsVm.toggleDirectoryBrowser()
					serverPickerOpen -> serverPickerOpen = false
					mobileDrawerOpen -> mobileDrawerOpen = false
					activeSessionId != null -> clearInlineSession()
				}
			}

			BackHandler(enabled = !hasOverlayBack && !settingsModalOpen) {
				moveTaskToBack(true)
			}

			DshTheme(
				darkTheme = darkTheme,
				specializationEnabled = specializationEnabled,
				glassMode = effectiveGlassMode,
				glassShimmer = appearanceSettings.glassShimmer,
			) {
				when {
					pendingImport != null -> {
						NativeImportConfirmScreen(
							cfg = pendingImport!!,
							onConfirm = { connectionController.confirmImportLink(pendingImport!!) },
							onDismiss = { connectionController.dismissImportLink() },
						)
					}
					showServerManager -> {
						NativeServerManagerScreen(
							tunnels = connectionController.listTunnelProfiles(),
							directNodes = connectionController.listDirectNodes(),
							canClose = connectionState is NativeConnectionUiState.Ready,
							onClose = { showServerManager = false },
							onConnectTunnel = { profile ->
								showServerManager = false
								connectionController.connectProfile(profile)
							},
							onConnectDirect = { node ->
								showServerManager = false
								connectionController.connectDirect(node)
							},
							onSaveDirect = connectionController::saveDirectNode,
							onDeleteDirect = connectionController::deleteDirectNode,
							onSaveTunnel = connectionController::saveTunnelProfile,
							onDeleteTunnel = connectionController::deleteTunnelProfile,
							onImportLink = connectionController::importUriText,
							onResetPin = connectionController::clearServerPin,
						)
					}
					else -> when (val conn = connectionState) {
						NativeConnectionUiState.NeedsServerSetup -> {
							NativeServerManagerScreen(
								tunnels = connectionController.listTunnelProfiles(),
								directNodes = connectionController.listDirectNodes(),
								canClose = false,
								onClose = {},
								onConnectTunnel = connectionController::connectProfile,
								onConnectDirect = connectionController::connectDirect,
								onSaveDirect = connectionController::saveDirectNode,
								onDeleteDirect = connectionController::deleteDirectNode,
								onSaveTunnel = connectionController::saveTunnelProfile,
								onDeleteTunnel = connectionController::deleteTunnelProfile,
								onImportLink = connectionController::importUriText,
								onResetPin = connectionController::clearServerPin,
							)
						}
						is NativeConnectionUiState.Connecting -> {
							NativeConnectingScreen(
								serverName = conn.serverName,
								stage = conn.stage,
								onManageServers = { showServerManager = true },
							)
						}
						is NativeConnectionUiState.NeedsCertTrust -> {
							NativeCertTrustScreen(
								target = conn.target,
								actualSha256 = conn.actualSha256,
								decision = conn.decision,
								onTrust = connectionController::trustCurrentCertificate,
								onCancel = connectionController::rejectCurrentCertificate,
							)
						}
						is NativeConnectionUiState.NeedsAuth -> {
							NativeAuthScreen(
								state = conn,
								onSubmit = connectionController::submitAuth,
								onManageServers = { showServerManager = true },
							)
						}
						is NativeConnectionUiState.Failed -> {
							NativeConnectionFailedScreen(
								serverName = conn.serverName,
								message = conn.message,
								onRetry = connectionController::retryCurrent,
								onManageServers = { showServerManager = true },
							)
						}
						is NativeConnectionUiState.Ready -> {
							val readySessionsState = sessionsState ?: NativeSessionsUiState(isLoading = true)
							Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
								RenderReadyWorkspaceBranch(
									conn = conn,
									readySessionsState = readySessionsState,
									currentSessionsVm = currentSessionsVm,
									inlineTimelineVm = inlineTimelineVm,
									appearanceSettings = appearanceSettings,
									effectiveGlassMode = effectiveGlassMode,
								)
								val inlineSettingsVm = inlineSettingsViewModel
								if (settingsModalOpen && inlineSettingsVm != null) {
									RenderInlineTabletSettingsOverlay(
										conn = conn,
										readySessionsState = readySessionsState,
										inlineSettingsVm = inlineSettingsVm,
										appearanceSettings = appearanceSettings,
										effectiveGlassMode = effectiveGlassMode,
									)
								}
							}
						}
					}
				}
			}
		}
	}

	@Composable
	private fun RenderReadyWorkspaceBranch(
		conn: NativeConnectionUiState.Ready,
		readySessionsState: NativeSessionsUiState,
		currentSessionsVm: NativeSessionsViewModel?,
		inlineTimelineVm: NativeTimelineViewModel?,
		appearanceSettings: NativeAppearanceSettings,
		effectiveGlassMode: GlassMode,
	) {
		NativeWorkspaceShellScreen(
			state = readySessionsState,
			appearance = appearanceSettings.copy(glassMode = effectiveGlassMode),
			serverSnapshot = serverSnapshot,
			serverPickerOpen = serverPickerOpen,
			tunnelRunning = connectionController.isTunnelRunning(),
			isConnectingServer = false,
			sidebarCollapsed = sidebarCollapsed,
			mobileDrawerOpen = mobileDrawerOpen,
			activeSessionId = activeSessionId,
			activeSessionTitle = activeSessionTitle,
			activeTimelineStateFlow = inlineTimelineVm?.state,
			initialLeftWidthDp = appearanceSettings.leftSidebarWidthDp,
			initialRightWidthDp = appearanceSettings.rightPanelWidthDp,
			onPaneWidthsChanged = { leftDp, rightDp ->
				appearancePreferences.setLeftSidebarWidthDp(leftDp)
				appearancePreferences.setRightPanelWidthDp(rightDp)
			},
			onToggleSidebar = { sidebarCollapsed = !sidebarCollapsed },
			onToggleMobileDrawer = { mobileDrawerOpen = !mobileDrawerOpen },
			onDismissMobileDrawer = { mobileDrawerOpen = false },
			onToggleServerPicker = {
				serverSnapshot = loadNativeServerSnapshot(this@NativeSessionsActivity, conn.config.baseUrl.toString())
				serverPickerOpen = !serverPickerOpen
			},
			onDismissServerPicker = { serverPickerOpen = false },
			onSelectServer = ::switchServer,
			onFindTunnelProfile = { id -> connectionController.listTunnelProfiles().firstOrNull { it.id == id } },
			onFindDirectNode = { id -> connectionController.listDirectNodes().firstOrNull { it.id == id } },
			onSaveDirectNode = { id, name, url ->
				val err = connectionController.saveDirectNode(id, name, url)
				if (err == null) serverSnapshot = loadNativeServerSnapshot(this@NativeSessionsActivity, conn.config.baseUrl.toString())
				err
			},
			onSaveTunnelProfile = { id, name, addr, port, tunnelName, token, secret, strategy ->
				val err = connectionController.saveTunnelProfile(id, name, addr, port, tunnelName, token, secret, strategy)
				if (err == null) serverSnapshot = loadNativeServerSnapshot(this@NativeSessionsActivity, conn.config.baseUrl.toString())
				err
			},
			onDeleteDirectNode = { id ->
				connectionController.deleteDirectNode(id)
				serverSnapshot = loadNativeServerSnapshot(this@NativeSessionsActivity, conn.config.baseUrl.toString())
			},
			onDeleteTunnelProfile = { id ->
				connectionController.deleteTunnelProfile(id)
				serverSnapshot = loadNativeServerSnapshot(this@NativeSessionsActivity, conn.config.baseUrl.toString())
			},
			onResetPin = connectionController::clearServerPin,
			onImportLink = connectionController::importUriText,
			onConnectAfterServerSave = { isTunnel, name, urlOrAddr ->
				if (isTunnel) {
					val match = connectionController.listTunnelProfiles().lastOrNull {
						it.serverAddr == urlOrAddr.trim() || it.name == name.trim()
					}
					if (match != null) connectionController.connectProfile(match)
				} else {
					val match = connectionController.listDirectNodes().lastOrNull {
						it.url.startsWith(urlOrAddr.trim().trimEnd('/')) || it.name == name.trim()
					}
					if (match != null) connectionController.connectDirect(match)
				}
			},
			onStopTunnel = {
				connectionController.stopActiveTunnel()
				Toast.makeText(this@NativeSessionsActivity, "隧道已停止", Toast.LENGTH_SHORT).show()
			},
			onRefresh = {
				currentSessionsVm?.refresh()
				activeTimelineViewModel?.refresh()
			},
			onQueryChange = { currentSessionsVm?.onQueryChange(it) },
			onSetArchiveFilter = { currentSessionsVm?.setArchiveFilter(it) },
			onOpenWebView = ::openWebView,
			onOpenConnectionSettings = {
				if (readySessionsState.errorCode == "unauthenticated" && !conn.isFixture) {
					connectionController.requestReAuthCurrent()
				} else {
					showServerManager = true
				}
			},
			onOpenSettings = { openSettings() },
			onOpenSession = { session ->
				mobileDrawerOpen = false
				currentSessionsVm?.markSessionRead(session.id)
				if (NativeSessionDetailActivity.SESSION_ID_PATTERN.matches(session.id)) {
					openInlineSession(session.id, session.displayTitle, session.running == true)
				}
			},
			onNewSessionHero = { clearInlineSession() },
			onCreateSessionInWorkspace = { cwd, wsId, preset ->
				currentSessionsVm?.createSessionAt(cwd.orEmpty(), wsId, preset)
			},
			onHeroSend = { cwd, wsId, preset, prompt ->
				val targetCwd = cwd.ifBlank {
					readySessionsState.sessions.firstOrNull { !it.cwd.isNullOrBlank() }?.cwd.orEmpty()
				}
				if (wsId.isNullOrBlank() && targetCwd.isBlank()) {
					currentSessionsVm?.toggleDirectoryBrowser()
				} else {
					pendingHeroPrompt = prompt
					currentSessionsVm?.createSessionAt(targetCwd, wsId, preset)
				}
			},
			onHeroModelSelect = { currentSessionsVm?.selectHeroModel(it) },
			onHeroPermissionSelect = { currentSessionsVm?.selectHeroPermission(it) },
			onToggleDirectoryBrowser = { currentSessionsVm?.toggleDirectoryBrowser() },
			onBrowseDirectory = { currentSessionsVm?.browseDirectories(it) },
			onCreateDirectory = { parent, name -> currentSessionsVm?.createDirectory(parent, name) },
			onSelectDirectory = { path, createWs -> currentSessionsVm?.selectDirectory(path, createWs) },
			onConfirmInstallationDirectory = { currentSessionsVm?.confirmInstallationDirectoryWorkspace() },
			onDismissInstallationDirectory = { currentSessionsVm?.dismissInstallationDirectoryWarning() },
			onToggleHiddenDirectories = { currentSessionsVm?.toggleHiddenDirectories() },
			onRenameWorkspace = { id, title -> currentSessionsVm?.renameWorkspace(id, title) },
			onDeleteWorkspace = { id -> currentSessionsVm?.deleteWorkspace(id) },
			onArchiveAllWorkspaceSessions = { id -> currentSessionsVm?.archiveAllWorkspaceSessions(id) },
			onTogglePinSession = { id -> currentSessionsVm?.togglePinSession(id) },
			onToggleArchiveSession = { id -> currentSessionsVm?.toggleArchiveSession(id) },
			onRenameSession = { id, title -> currentSessionsVm?.renameSession(id, title) },
			onMarkSessionRead = { id, read ->
				if (read) currentSessionsVm?.markSessionRead(id)
				else currentSessionsVm?.markSessionUnread(id)
			},
			onForkSession = { id -> currentSessionsVm?.forkSession(id) },
			onLoadPlugins = { currentSessionsVm?.loadPlugins() },
			onLoadBundleDetail = { currentSessionsVm?.loadBundleDetail(it) },
			onTogglePluginBundle = { name, enabled -> currentSessionsVm?.setPluginBundleEnabled(name, enabled) },
			onTogglePluginRow = { entryId, enabled -> currentSessionsVm?.setPluginRowEnabled(entryId, enabled) },
			onInstallPlugin = { spec, registry, onSuccess -> currentSessionsVm?.installPlugin(spec, registry, onSuccess) },
			onClearInstallError = { currentSessionsVm?.clearInstallError() },
			onClearPluginNotice = { currentSessionsVm?.clearPluginNotice() },
			onUninstallPlugin = { name -> currentSessionsVm?.uninstallPlugin(name) },
			onLoadMarket = { refresh -> currentSessionsVm?.loadPluginMarket(refresh) },
			onMarketQueryChange = { currentSessionsVm?.updateMarketQuery(it) },
			onSelectMarketIndex = { currentSessionsVm?.selectMarketIndex(it) },
			onSetMarketIndexes = { urls, onDone -> currentSessionsVm?.setPluginMarketIndexes(urls, onDone) },
			onLoadSchedules = { currentSessionsVm?.loadSchedules() },
			onCreateSchedule = { title, prompt, timing, onDone ->
				currentSessionsVm?.createSchedule(title, prompt, timing, null, onDone)
			},
			onEditSchedule = { id, action, patch, expectedUpdatedAt, onDone ->
				currentSessionsVm?.editSchedule(id, action, patch, expectedUpdatedAt, onDone)
			},
			onRunSchedule = { id -> currentSessionsVm?.runSchedule(id) },
			onLoadScheduleHistory = { id -> currentSessionsVm?.loadScheduleHistory(id) },
			onDeleteInactiveSchedules = { currentSessionsVm?.deleteInactiveSchedules() },
			onClearScheduleNotice = { currentSessionsVm?.clearScheduleNotice() },
			onStartSchedulePrompt = { prompt ->
				val targetCwd = readySessionsState.createCwd.ifBlank {
					readySessionsState.sessions.firstOrNull { !it.cwd.isNullOrBlank() }?.cwd.orEmpty()
				}
				if (targetCwd.isBlank()) {
					currentSessionsVm?.toggleDirectoryBrowser()
				} else {
					pendingHeroPrompt = prompt
					currentSessionsVm?.createSessionAt(targetCwd, null, resolveDefaultAgentPreset(appearanceSettings, readySessionsState.agentPresetRoster))
				}
			},
			gatewayOrigin = conn.config.originHeader(),
			connectionConfig = conn.config,
			onLoadQuotaProviders = { probe -> currentSessionsVm?.loadQuotaMeterProviders(probe) },
			onMutateQuotaGateway = { provider, family, reset ->
				currentSessionsVm?.mutateQuotaMeterGateway(provider, family, reset)
			},
			onLoadAutoReviewSafeCalls = { currentSessionsVm?.loadAutoReviewSafeCalls() },
			onSetAutoReviewSafeCalls = { enabled -> currentSessionsVm?.setAutoReviewSafeCalls(enabled) },
			onSetSidebarPanelPinned = { panelId, pinned -> appearancePreferences.setSidebarPanelPinned(panelId, pinned) },
			onDismissComposerPresetNotice = { appearancePreferences.dismissComposerPresetNotice() },
			onDismissAccountNotification = { id -> currentSessionsVm?.dismissAccountNotification(id) },
			heroSeedDraft = heroSeedDraft,
			heroSeedPreset = heroSeedPreset,
			onConsumeHeroSeed = {
				heroSeedDraft = null
				heroSeedPreset = null
			},
			onSeedHeroDraft = { prompt, preset ->
				clearInlineSession()
				heroSeedDraft = prompt
				heroSeedPreset = preset
			},
			onRefreshQuota = { inlineTimelineVm?.refreshQuotaMeter(force = true) },
			onListTerminals = { inlineTimelineVm?.listTerminals().orEmpty() },
			onListTerminalShells = { inlineTimelineVm?.listTerminalShells().orEmpty() },
			onCreateTerminal = { id, cols, rows, shellPath ->
				val vm = inlineTimelineVm ?: throw NativeApiException("no-session", null, "请先打开一个会话")
				vm.createTerminal(id, cols, rows, shellPath)
			},
			onCloseTerminal = { id -> inlineTimelineVm?.closeTerminal(id) ?: false },
			onAttachTerminal = { id -> inlineTimelineVm?.attachTerminal(id) },
			onSignOutAccount = { currentSessionsVm?.signOutAccount() },
			onTimelineRefresh = { inlineTimelineVm?.refresh() },
			onToggleWorkspaceFiles = { inlineTimelineVm?.toggleWorkspaceFiles() },
			onPrefetchWorkspaceFiles = { inlineTimelineVm?.prefetchWorkspaceFilesIfNeeded() },
			onWorkspaceFilesRetry = { inlineTimelineVm?.retryWorkspaceFiles() },
			onWorkspaceFilesUp = { inlineTimelineVm?.workspaceFilesUp() },
			onOpenWorkspaceDirectory = { inlineTimelineVm?.openWorkspaceDirectory(it) },
			onToggleWorkspaceTreeDirectory = { inlineTimelineVm?.toggleWorkspaceTreeDirectory(it) },
			onToggleHiddenWorkspaceFiles = { inlineTimelineVm?.toggleShowHiddenWorkspaceFiles() },
			onFocusRightSidebarTab = { inlineTimelineVm?.focusRightSidebarTab(it) },
			onCloseRightSidebarTab = { inlineTimelineVm?.closeRightSidebarTab(it) },
			onCloseOtherRightTabs = { inlineTimelineVm?.closeOtherRightTabs(it) },
			onCloseRightTabsToEnd = { inlineTimelineVm?.closeRightTabsToEnd(it) },
			onBrowserTitleChange = { inlineTimelineVm?.updateBrowserTabTitle(it) },
			onRefreshStallCaptures = { inlineTimelineVm?.refreshStallCaptures() },
			onToggleTimelineDock = { inlineTimelineVm?.toggleTimelineDock() },
			onAddRightSidebarGuideTab = { inlineTimelineVm?.addRightSidebarGuideTab() },
			onOpenRightSidebarKind = { kind, replaceId -> inlineTimelineVm?.openRightSidebarKind(kind, replaceId) },
			onOpenWorkspaceFilePreview = { inlineTimelineVm?.openWorkspaceFilePreview(it) },
			onReloadWorkspaceFilePreview = { inlineTimelineVm?.reloadWorkspaceFilePreview(it) },
			onCloseWorkspaceFilePreview = { inlineTimelineVm?.closeWorkspaceFilePreview() },
			onLoadMoreWorkspaceFilePreview = { inlineTimelineVm?.loadMoreWorkspaceFilePreview() },
			onSearchWorkspaceFiles = { inlineTimelineVm?.searchWorkspaceFiles(it) },
			onSaveWorkspaceFile = ::saveWorkspaceFile,
			onDraftChange = { inlineTimelineVm?.updateDraft(it) },
			onSend = { mode -> inlineTimelineVm?.sendPrompt(mode) },
			onCancel = { inlineTimelineVm?.cancelTurn() },
			onLoadOlder = { inlineTimelineVm?.loadOlderHistory() },
			onApproval = { inlineTimelineVm?.answerApproval(it) },
			onQuestionOption = { q, opt -> inlineTimelineVm?.toggleQuestionOption(q, opt) },
			onQuestionCustom = { q, txt -> inlineTimelineVm?.updateQuestionCustom(q, txt) },
			onAnswerQuestions = { inlineTimelineVm?.answerQuestions() },
			onToggleControls = { inlineTimelineVm?.toggleControlsPanel(it) },
			onModelSelect = { inlineTimelineVm?.selectModel(it) },
			onPermission = { inlineTimelineVm?.requestPermission(it) },
			onDangerConfirmChange = { inlineTimelineVm?.updateDangerConfirmation(it) },
			onDangerConfirm = { inlineTimelineVm?.confirmDangerPermission() },
			onAddAttachments = ::openAttachmentPicker,
			onRetryAttachment = { inlineTimelineVm?.retryAttachment(it) },
			onRemoveAttachment = { inlineTimelineVm?.removeAttachment(it) },
			onReconcile = { inlineTimelineVm?.reconcilePendingPrompt() },
			onNewAttempt = { inlineTimelineVm?.createNewAttempt() },
			onToggleFeedback = { msgId, rating -> inlineTimelineVm?.toggleFeedback(msgId, rating) },
			onSelectAgentPreset = { presetId -> inlineTimelineVm?.selectAgentPreset(presetId) },
			onEditQueueItem = { itemId, text -> inlineTimelineVm?.editQueuedMessage(itemId, text) },
			onRemoveQueueItem = { itemId -> inlineTimelineVm?.removeQueuedMessage(itemId) },
			onSteerQueueItem = { itemId -> inlineTimelineVm?.steerQueuedMessage(itemId) },
			onResumeQueue = { inlineTimelineVm?.resumeMessageQueue() },
			onForkTimelineSession = { atSeq -> inlineTimelineVm?.forkSession(atSeq) },
			onRenameTimelineSession = { title -> inlineTimelineVm?.renameSession(title) },
			onLoadImage = { attachment ->
				val vm = inlineTimelineVm ?: throw NativeApiException("no-session", null, "当前无打开的会话")
				vm.loadImage(attachment)
			},
			onLoadLocalImage = { path ->
				inlineTimelineVm?.loadLocalMedia(path)
			},
			onSaveImage = ::saveImage,
		)
	}

	@Composable
	private fun RenderInlineTabletSettingsOverlay(
		conn: NativeConnectionUiState.Ready,
		readySessionsState: NativeSessionsUiState,
		inlineSettingsVm: NativeSettingsViewModel,
		appearanceSettings: NativeAppearanceSettings,
		effectiveGlassMode: GlassMode,
	) {
		val inlineSettingsState by inlineSettingsVm.state.collectAsState()
		NativeTabletSettingsModal(
			state = inlineSettingsState,
			friendlyServerName = serverSnapshot.currentName,
			notifications = notificationSettings,
			notificationSystemStatus = notificationSystemStatus,
			appearance = appearanceSettings.copy(glassMode = effectiveGlassMode),
			initialSectionId = settingsModalInitialSection,
			onDismiss = { settingsModalOpen = false },
			onOpenConnectionSettings = {
				settingsModalOpen = false
				if (readySessionsState.errorCode == "unauthenticated" && !conn.isFixture) {
					connectionController.requestReAuthCurrent()
				} else {
					showServerManager = true
				}
			},
			onOpenWebView = {
				settingsModalOpen = false
				openWebView()
			},
			onOpenSystemNotificationSettings = ::openInlineSystemNotificationSettings,
			onNotificationsEnabledChange = ::setInlineNotificationsEnabled,
			onApprovalsChange = { notificationPreferences.setApprovals(it); refreshInlineNotificationState() },
			onQuestionsChange = { notificationPreferences.setQuestions(it); refreshInlineNotificationState() },
			onTurnCompletionChange = { notificationPreferences.setTurnCompletion(it); refreshInlineNotificationState() },
			onThemeModeChange = { appearancePreferences.setThemeMode(it) },
			onChatFontSizeChange = { appearancePreferences.setChatFontSizeSp(it) },
			onCodeFontSizeChange = { appearancePreferences.setCodeFontSizeSp(it) },
			onTerminalFontSizeChange = { appearancePreferences.setTerminalFontSizeSp(it) },
			onShowCodeWorkViewChange = { appearancePreferences.setShowCodeWorkView(it) },
			onDefaultAgentPresetChange = {
				appearancePreferences.setDefaultAgentPreset(it)
				inlineSettingsVm.setAgentPresetHostDefault(it)
			},
			onDefaultPermissionPresetChange = { appearancePreferences.setDefaultPermissionPreset(it) },
			onBusySendBehaviorChange = { appearancePreferences.setBusySendBehavior(it) },
			onSessionLogUploadChange = inlineSettingsVm::setSessionLogUpload,
			onGlassModeChange = { mode ->
				debugGlassOverride = null
				appearancePreferences.setGlassMode(mode)
			},
			onGlassShimmerChange = { appearancePreferences.setGlassShimmer(it) },
			onRefreshModels = inlineSettingsVm::refreshModelsSettings,
			onDiscoverModels = inlineSettingsVm::discoverModels,
			onSaveProvider = inlineSettingsVm::saveProviderEditor,
			onCreateCustomProvider = inlineSettingsVm::createCustomProviderFull,
			onDeleteProvider = inlineSettingsVm::deleteProviderProfile,
			onSaveAuxiliary = inlineSettingsVm::saveAuxiliaryPreference,
			onClearModelsNotice = inlineSettingsVm::clearModelsNotice,
			onOpenRecovery = { entry ->
				settingsModalOpen = false
				openInlineSession(entry.sessionId, entry.sessionTitle)
			},
			onOpenHostSettings = inlineSettingsVm::openHostSettings,
			onCloseHostSettings = inlineSettingsVm::closeHostSettings,
			onRefreshHostSettings = inlineSettingsVm::refreshHostSettingsDetail,
			onSaveHostSetting = inlineSettingsVm::saveHostSetting,
			onResetHostSetting = inlineSettingsVm::resetHostSetting,
			onReadAgentPresetSource = inlineSettingsVm::readAgentPresetSource,
			onStartModeDraft = {
				clearInlineSession()
				heroSeedDraft = "帮我创建一个自定义会话模式。"
				heroSeedPreset = "ptc"
			},
			onTogglePresetChatEnabled = inlineSettingsVm::setAgentPresetChatEnabled,
			onTogglePresetLegacyEnabled = inlineSettingsVm::setAgentPresetLegacyEnabled,
		)
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (hasFocus) requestPeakDisplayRefreshRate(this)
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)
		applyIntentOverrides(intent)
		if (intent.action == MainActivity.ACTION_OPEN_SETTINGS) {
			intent.action = null
			showServerManager = true
			return
		}
		val hasFixture = intent.hasExtra(EXTRA_FIXTURE_FILE) ||
			intent.hasExtra(EXTRA_BASE_URL) ||
			intent.hasExtra(EXTRA_DEVICE_COOKIE) ||
			intent.hasExtra(EXTRA_CERT_SHA256)
		if (hasFixture) {
			connectionController.bootstrapFromIntent(intent)
			return
		}
		connectionController.handleIncomingIntent(intent)
	}

	private fun applyIntentOverrides(source: Intent?) {
		if (source == null) return
		specializationEnabled = source.getBooleanExtra(EXTRA_SPECIALIZATION_ENABLED, true)
		debugGlassOverride = if (BuildConfig.DEBUG) {
			GlassMode.parse(source.getStringExtra(EXTRA_GLASS_MODE))
		} else {
			null
		}
	}

	private fun ensureSessionsViewModel(config: NativeConnectionConfig) {
		val key = config.storageNamespace()
		if (sessionsConfigKey == key && sessionsViewModel != null) {
			serverSnapshot = loadNativeServerSnapshot(this, config.baseUrl.toString())
			return
		}
		clearInlineSession()
		settingsModalOpen = false
		inlineSettingsStore?.clear()
		inlineSettingsStore = null
		inlineSettingsViewModel = null
		sessionsStore?.clear()
		val store = ViewModelStore()
		val vm = ViewModelProvider(
			store,
			NativeSessionsViewModelFactory(applicationContext, config),
		).get(NativeSessionsViewModel::class.java)
		sessionsStore = store
		sessionsViewModel = vm
		sessionsConfigKey = key
		activeConfig = config
		serverSnapshot = loadNativeServerSnapshot(this, config.baseUrl.toString())
	}

	override fun onResume() {
		super.onResume()
		if (::appearancePreferences.isInitialized) appearancePreferences.snapshot()
		if (::notificationPreferences.isInitialized) refreshInlineNotificationState()
		activeConfig?.let { serverSnapshot = loadNativeServerSnapshot(this, it.baseUrl.toString()) }
		streamNotificationsAllowed = true
		activeTimelineViewModel?.onNotificationForeground()
	}

	override fun onPause() {
		if (streamNotificationsAllowed) activeTimelineViewModel?.onNotificationBackground()
		super.onPause()
	}

	override fun onDestroy() {
		activeTimelineStore?.clear()
		activeTimelineStore = null
		activeTimelineViewModel = null
		inlineSettingsStore?.clear()
		inlineSettingsStore = null
		inlineSettingsViewModel = null
		sessionsStore?.clear()
		sessionsStore = null
		sessionsViewModel = null
		if (::connectionController.isInitialized) connectionController.dispose()
		super.onDestroy()
	}

	private fun openInlineSession(sessionId: String, title: String, initialRunning: Boolean = false) {
		val config = activeConfig ?: return
		if (activeSessionId == sessionId && activeTimelineViewModel != null) {
			activeSessionTitle = title
			return
		}
		activeTimelineStore?.clear()
		val store = ViewModelStore()
		val vm = ViewModelProvider(
			store,
			NativeTimelineViewModelFactory(
				applicationContext,
				config,
				sessionId,
				NativeComposerStore(File(File(filesDir, "native-composer"), config.storageNamespace())),
				initialRunning = initialRunning,
			),
		).get(NativeTimelineViewModel::class.java)
		activeTimelineStore = store
		activeTimelineViewModel = vm
		activeSessionId = sessionId
		activeSessionTitle = title
		streamNotificationsAllowed = true
		vm.onNotificationForeground()
	}

	private fun clearInlineSession() {
		activeTimelineViewModel?.onNotificationForeground()
		activeTimelineStore?.clear()
		activeTimelineStore = null
		activeTimelineViewModel = null
		activeSessionId = null
		activeSessionTitle = ""
	}

	private fun saveWorkspaceFile(file: NativeWorkspaceFileEntry) {
		if (file.type != "file" || (file.size != null && file.size !in 0..NATIVE_WORKSPACE_FILE_MAX_BYTES) ||
			activeTimelineViewModel?.state?.value?.savingWorkspaceFilePath != null
		) return
		pendingWorkspaceFileSave = (activeTimelineViewModel ?: return) to file
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
			addCategory(Intent.CATEGORY_OPENABLE)
			type = "application/octet-stream"
			putExtra(Intent.EXTRA_TITLE, nativeAttachmentName(file.name))
		}
		workspaceFileSaver.launch(intent)
	}

	private fun saveImage(attachment: NativeTimelineAttachment, bytes: ByteArray) {
		pendingImageSave = NativePendingImageSave(attachment, bytes)
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
			addCategory(Intent.CATEGORY_OPENABLE)
			type = attachment.mediaType ?: "application/octet-stream"
			putExtra(
				Intent.EXTRA_TITLE,
				nativeAttachmentName(attachment.name ?: "harness-image.${nativeImageExtension(attachment.mediaType)}"),
			)
		}
		imageSaver.launch(intent)
	}

	private fun openAttachmentPicker() {
		if (activeTimelineViewModel?.state?.value?.capabilities?.attachmentUpload == true) {
			attachmentPicker.launch(arrayOf("*/*"))
		}
	}

	private fun switchServer(entry: NativeServerEntry) {
		serverPickerOpen = false
		if (!entry.enabled || entry.isCurrent) return
		streamNotificationsAllowed = false
		activeTimelineViewModel?.onNotificationForeground()
		clearInlineSession()
		connectionController.connectById(entry.kind, entry.id)
	}

	private fun refreshInlineNotificationState() {
		notificationSettings = notificationPreferences.snapshot()
		notificationSystemStatus = NativeNotificationAvailability.status(this)
	}

	private fun setInlineNotificationsEnabled(enabled: Boolean) {
		if (!enabled) {
			notificationPreferences.setEnabled(false)
			refreshInlineNotificationState()
			return
		}
		if (android.os.Build.VERSION.SDK_INT >= 33 &&
			checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
		) {
			inlineNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
			return
		}
		if (!NativeNotificationAvailability.canNotify(this)) {
			openInlineSystemNotificationSettings()
			return
		}
		notificationPreferences.setEnabled(true)
		refreshInlineNotificationState()
	}

	private fun openInlineSystemNotificationSettings() {
		val settings = if (android.os.Build.VERSION.SDK_INT >= 26) {
			Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
		} else {
			Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))
		}
		startActivity(settings)
	}

	private fun ensureInlineSettingsViewModel(config: NativeConnectionConfig): NativeSettingsViewModel {
		inlineSettingsViewModel?.let { return it }
		val store = ViewModelStore()
		val s = sessionsViewModel?.state?.value
		val vm = ViewModelProvider(
			store,
			NativeInlineSettingsViewModelFactory(
				applicationContext,
				config,
				initialAccountState = s?.accountState,
				initialAccountProfile = s?.accountProfile,
				initialAccountBalance = s?.accountBalance,
				initialAccountNotifications = s?.accountNotifications.orEmpty(),
				initialAgentPresetRoster = s?.agentPresetRoster,
			),
		).get(NativeSettingsViewModel::class.java)
		inlineSettingsStore = store
		inlineSettingsViewModel = vm
		return vm
	}

	private fun openSettings(sectionId: String? = null) {
		val cfg = activeConfig
		val isTablet = resources.configuration.screenWidthDp >= 768
		if (isTablet && cfg != null) {
			val vm = ensureInlineSettingsViewModel(cfg)
			val s = sessionsViewModel?.state?.value
			if (s != null) {
				vm.syncFromWorkspaceState(
					accountState = s.accountState,
					accountProfile = s.accountProfile,
					accountBalance = s.accountBalance,
					accountNotifications = s.accountNotifications,
					agentPresetRoster = s.agentPresetRoster,
				)
			}
			vm.refresh()
			settingsModalInitialSection = sectionId
			settingsModalOpen = true
			return
		}
		streamNotificationsAllowed = false
		activeTimelineViewModel?.onNotificationForeground()
		val s = sessionsViewModel?.state?.value
		val settings = Intent(this, NativeSettingsActivity::class.java).apply {
			putExtra(NativeSettingsActivity.EXTRA_INITIAL_ACCOUNT_SIGNED_IN, s?.accountState?.status == "credential-stored")
			putExtra(NativeSettingsActivity.EXTRA_INITIAL_ACCOUNT_NAME, s?.accountProfile?.name)
			putExtra(NativeSettingsActivity.EXTRA_INITIAL_ACCOUNT_CONTACT, s?.accountProfile?.contact)
		}
		NativeConnectionIntentResolver.copyFixtureExtras(intent, settings)
		settingsLauncher.launch(settings)
	}

	private fun openWebView() {
		streamNotificationsAllowed = false
		activeTimelineViewModel?.onNotificationForeground()
		startActivity(
			Intent(this, MainActivity::class.java).apply {
				action = MainActivity.ACTION_OPEN_WEBVIEW
				activeConfig?.baseUrl?.toString()?.let { url ->
					putExtra(MainActivity.EXTRA_NATIVE_GATEWAY_URL, url)
				}
				activeSessionId?.let { id ->
					putExtra(MainActivity.EXTRA_NATIVE_SESSION_ID, id)
				}
			},
		)
	}

	companion object {
		const val EXTRA_BASE_URL = "native_test_base_url"
		const val EXTRA_DEVICE_COOKIE = "native_test_device_cookie"
		const val EXTRA_CERT_SHA256 = "native_test_cert_sha256"
		const val EXTRA_FIXTURE_FILE = "native_test_fixture_file"
		const val EXTRA_SEED_EXISTING_SESSION = "native_test_seed_existing_session"
		const val EXTRA_SPECIALIZATION_ENABLED = "native_specialization_enabled"
		const val EXTRA_GLASS_MODE = "native_glass_mode"
	}
}

private class NativeSessionsViewModelFactory(
	private val context: Context,
	private val config: NativeConnectionConfig,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeSessionsViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeSessionsViewModel(
			HybridNativeSessionApi(config),
			NativeReadCacheProvider.forConnection(context, config.storageNamespace()),
			NativeAccountSnapshotCache(File(context.filesDir, "native-account-cache")),
			config.storageNamespace(),
			NativePluginUiExtensionCache(File(context.filesDir, "plugin_ui_extensions")),
		) as T
	}
}

private class NativeInlineSettingsViewModelFactory(
	private val context: Context,
	private val config: NativeConnectionConfig,
	private val initialAccountState: NativeAccountState?,
	private val initialAccountProfile: NativeAccountProfile?,
	private val initialAccountBalance: NativeAccountBalance?,
	private val initialAccountNotifications: List<NativeAccountNotification>,
	private val initialAgentPresetRoster: NativeAgentPresetRoster?,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeSettingsViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeSettingsViewModel(
			api = HybridNativeSessionApi(config),
			composerStore = NativeComposerStore(File(File(context.filesDir, "native-composer"), config.storageNamespace())),
			config = config,
			accountCache = NativeAccountSnapshotCache(File(context.filesDir, "native-account-cache")),
			accountCacheNamespace = config.storageNamespace(),
			initialAccountState = initialAccountState,
			initialAccountProfile = initialAccountProfile,
			initialAccountBalance = initialAccountBalance,
			initialAccountNotifications = initialAccountNotifications,
			initialAgentPresetRoster = initialAgentPresetRoster,
		) as T
	}
}
