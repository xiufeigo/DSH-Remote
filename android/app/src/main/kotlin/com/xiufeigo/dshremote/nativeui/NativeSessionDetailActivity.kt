package com.xiufeigo.dshremote.nativeui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.xiufeigo.dshremote.BuildConfig
import com.xiufeigo.dshremote.MainActivity
import com.xiufeigo.dshremote.ProfileStore
import com.xiufeigo.dshremote.TunnelReady
import com.xiufeigo.dshremote.TunnelService
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.glassspike.GlassMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class NativeSessionDetailActivity : ComponentActivity() {
	private var pausedAt: Long? = null
	private val initialStopGen: Int by lazy { TunnelService.userStopGeneration() }
	private var lastDetailRepairKickMs = 0L
	internal var rightShortcuts: NativeRightActions? = null

	override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
		rightShortcuts?.handleShortcut(event) == true || super.dispatchKeyEvent(event)

	private var nativeViewModel: NativeTimelineViewModel? = null
	private var nativeGatewayUrl: String = ""
	private var streamNotificationsAllowed = true
	private lateinit var appearancePreferences: NativeAppearancePreferences
	private var debugGlassOverride: GlassMode? = null

	private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
		val viewModel = nativeViewModel ?: return@registerForActivityResult
		importPickedAttachments(this, uris, viewModel)
	}
	private var pendingImageSave: NativePendingImageSave? = null
	private val workspaceFileSaver = NativeWorkspaceDocumentSaver(this) { nativeViewModel }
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
		debugGlassOverride = if (BuildConfig.DEBUG) {
			GlassMode.parse(intent.getStringExtra(NativeSessionsActivity.EXTRA_GLASS_MODE))
		} else {
			null
		}
		enableEdgeToEdge()
		requestPeakDisplayRefreshRate(this)
		onBackPressedDispatcher.addCallback(this) {
			val current = nativeViewModel?.state?.value
			when {
				current?.workspaceFilesVisible == true -> {
					if (current.workspaceFilePreviewPath != null) nativeViewModel?.closeWorkspaceFilePreview()
					else if (current.activeRightTabId == RIGHT_TAB_ID_FILES && current.workspaceFilesCanGoUp) nativeViewModel?.workspaceFilesUp()
					else nativeViewModel?.closeWorkspaceFiles()
				}
				current?.controlsPanel != null -> nativeViewModel?.toggleControlsPanel(current.controlsPanel)
				else -> openSessionList()
			}
		}
		val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
		val fallbackTitle = intent.getStringExtra(EXTRA_SESSION_TITLE)?.takeIf { it.isNotBlank() } ?: sessionId
		val initialRunning = intent.getBooleanExtra(EXTRA_SESSION_RUNNING, false)
		val specializationEnabled = intent.getBooleanExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED, true)
		val config = try {
			if (!SESSION_ID_PATTERN.matches(sessionId)) {
				throw NativeApiException("invalid-session-id", 400, "无效的会话 ID")
			}
			NativeConnectionIntentResolver.resolve(this, intent)
		} catch (error: NativeApiException) {
			setContent {
				val appearanceSettings by NativeAppearancePreferences.settingsFlow.collectAsState()
				val darkTheme = when (appearanceSettings.themeMode) {
					DshThemeMode.LIGHT -> false
					DshThemeMode.DARK -> true
					DshThemeMode.SYSTEM -> isSystemInDarkTheme()
				}
				DshTheme(
					darkTheme = darkTheme,
					specializationEnabled = specializationEnabled,
					glassMode = debugGlassOverride ?: appearanceSettings.glassMode,
					glassShimmer = appearanceSettings.glassShimmer,
				) {
					NativeConfigurationErrorScreen(
						message = "请先连接服务器再打开会话。(${error.code})",
						onOpenWebView = ::openWebView,
					)
				}
			}
			return
		}
		nativeGatewayUrl = config.baseUrl.toString()
		TunnelService.setNativeDetailAttached(true)
		val viewModel = ViewModelProvider(
			this,
			NativeTimelineViewModelFactory(
				applicationContext,
				config,
				sessionId,
				NativeComposerStore(File(File(filesDir, "native-composer"), config.storageNamespace())),
				initialRunning = initialRunning,
				onRequestTunnelRepair = ::repairActiveTunnelFromDetail,
			),
		).get(NativeTimelineViewModel::class.java)
		nativeViewModel = viewModel
		val rightActions = NativeRightActions(viewModel)
		val queueActions = NativeQueueActions(viewModel)
		setContent {
			val appearanceSettings by NativeAppearancePreferences.settingsFlow.collectAsState()
			val state by viewModel.state.collectAsState()
			val effectiveGlassMode = debugGlassOverride ?: appearanceSettings.glassMode
			val darkTheme = when (appearanceSettings.themeMode) {
				DshThemeMode.LIGHT -> false
				DshThemeMode.DARK -> true
				DshThemeMode.SYSTEM -> isSystemInDarkTheme()
			}
			DshTheme(
				darkTheme = darkTheme,
				specializationEnabled = specializationEnabled,
				glassMode = effectiveGlassMode,
				glassShimmer = appearanceSettings.glassShimmer,
			) {
				NativeTimelineScreen(
					fallbackTitle = fallbackTitle,
					sessionId = sessionId,
					connectionConfig = config,
					rightActions = rightActions,
					queueActions = queueActions,
					state = state,
					appearance = appearanceSettings.copy(glassMode = effectiveGlassMode),
					onBack = ::openSessionList,
					onRefresh = {
						lifecycleScope.launch {
							repairActiveTunnelFromDetail()
							viewModel.refresh()
						}
					},
					onOpenWebView = ::openWebView,
					onToggleWorkspaceFiles = viewModel::toggleWorkspaceFiles,
					onToggleTimelineDock = viewModel::toggleTimelineDock,
					onOpenWorkspaceFilePreview = viewModel::openWorkspaceFilePreview,
					onSearchWorkspaceFiles = viewModel::searchWorkspaceFiles,
					onSaveWorkspaceFile = workspaceFileSaver::save,
					onDraftChange = viewModel::updateDraft,
					onSend = { mode -> viewModel.sendPrompt(mode) },
					onCancel = viewModel::cancelTurn,
					onLoadOlder = viewModel::loadOlderHistory,
					onApproval = viewModel::answerApproval,
					onQuestionOption = viewModel::toggleQuestionOption,
					onQuestionCustom = viewModel::updateQuestionCustom,
					onAnswerQuestions = viewModel::answerQuestions,
					onToggleControls = viewModel::toggleControlsPanel,
					onModelSelect = viewModel::selectModel,
					onPermission = viewModel::requestPermission,
					onDangerConfirmChange = viewModel::updateDangerConfirmation,
					onDangerConfirm = viewModel::confirmDangerPermission,
					onAddAttachments = ::openAttachmentPicker,
					onRetryAttachment = viewModel::retryAttachment,
					onRemoveAttachment = viewModel::removeAttachment,
					onReconcile = viewModel::reconcilePendingPrompt,
					onNewAttempt = viewModel::createNewAttempt,
					onToggleFeedback = viewModel::toggleFeedback,
					onForkSession = viewModel::forkSession,
					onRenameSession = viewModel::renameSession,
					onLoadImage = viewModel::loadImage,
					onLoadLocalImage = viewModel::loadLocalMedia,
					onSaveImage = ::saveImage,
				)
			}
		}
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (hasFocus) requestPeakDisplayRefreshRate(this)
	}

	override fun onResume() {
		super.onResume()
		if (::appearancePreferences.isInitialized) appearancePreferences.snapshot()
		streamNotificationsAllowed = true
		TunnelService.setNativeDetailAttached(true)
		nativeViewModel?.onNotificationForeground()
		val previousPause = pausedAt ?: return
		pausedAt = null
		val elapsed = SystemClock.elapsedRealtime() - previousPause
		lifecycleScope.launch {
			val restarted = repairActiveTunnelFromDetail()
			nativeViewModel?.resumeTimeline(restarted, elapsed)
		}
	}

	override fun onDestroy() {
		TunnelService.setNativeDetailAttached(false)
		super.onDestroy()
	}

	private suspend fun repairActiveTunnelFromDetail(): Boolean {
		val prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
		val active = ProfileStore.getActive(prefs) ?: return false
		if (!active.isValid || ProfileStore.tunnelUnavailable(active)) return false
		if (TunnelService.userStopGeneration() != initialStopGen) return false
		val healthy = TunnelService.isRunning() && TunnelService.isAnyFleetVisitorListening()
		val now = System.currentTimeMillis()
		if (healthy && now - lastDetailRepairKickMs < 15_000L) return false
		lastDetailRepairKickMs = now
		val token = TunnelService.issueSyncToken()
		val svc = Intent(this, TunnelService::class.java).apply {
			action = TunnelService.ACTION_SYNC
			putExtra(
				TunnelService.EXTRA_FLEET_SCOPE,
				if (ProfileStore.preconnectSameFrps(prefs)) TunnelService.SCOPE_SAME_FRPS else TunnelService.SCOPE_ACTIVE,
			)
			putExtra(TunnelService.EXTRA_SYNC_TOKEN, token)
			putExtra(TunnelService.EXTRA_REPAIR_UNHEALTHY, true)
		}
		try {
			if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc)
			else startService(svc)
		} catch (_: Exception) {
			return false
		}
		if (token > 0) withContext(Dispatchers.IO) { TunnelService.awaitSync(token, 5_000L) }
		val deadline = System.currentTimeMillis() + 8_000L
		var attempts = 0
		while (System.currentTimeMillis() < deadline) {
			if (TunnelService.isRunning() && TunnelService.isAnyFleetVisitorListening()) return true
			delay(TunnelReady.nextDelayMs(++attempts).toLong())
		}
		return TunnelService.isRunning() && TunnelService.isAnyFleetVisitorListening()
	}

	override fun onPause() {
		pausedAt = SystemClock.elapsedRealtime()
		if (streamNotificationsAllowed) nativeViewModel?.onNotificationBackground()
		super.onPause()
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
		if (nativeViewModel?.state?.value?.capabilities?.attachmentUpload == true) {
			attachmentPicker.launch(arrayOf("*/*"))
		}
	}

	private fun openSessionList() {
		streamNotificationsAllowed = false
		nativeViewModel?.onNotificationForeground()
		val list = Intent(this, NativeSessionsActivity::class.java).apply {
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		}
		NativeConnectionIntentResolver.copyFixtureExtras(intent, list)
		startActivity(list)
		finish()
	}

	private fun openConnectionSettings() {
		streamNotificationsAllowed = false
		nativeViewModel?.onNotificationForeground()
		startActivity(Intent(this, NativeSessionsActivity::class.java).apply {
			action = MainActivity.ACTION_OPEN_SETTINGS
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		})
	}

	private fun openWebView() {
		streamNotificationsAllowed = false
		nativeViewModel?.onNotificationForeground()
		startActivity(
			Intent(this, MainActivity::class.java).apply {
				action = MainActivity.ACTION_OPEN_WEBVIEW
				putExtra(MainActivity.EXTRA_NATIVE_SESSION_ID, intent.getStringExtra(EXTRA_SESSION_ID))
				putExtra(MainActivity.EXTRA_NATIVE_GATEWAY_URL, nativeGatewayUrl)
			},
		)
	}

	companion object {
		const val EXTRA_SESSION_ID = "native_session_id"
		const val EXTRA_SESSION_TITLE = "native_session_title"
		const val EXTRA_SESSION_RUNNING = "native_session_running"
		internal val SESSION_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
		internal val IMAGE_MEDIA_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
	}
}

internal data class NativePendingImageSave(val attachment: NativeTimelineAttachment, val bytes: ByteArray)

internal fun importPickedAttachments(
	context: Context,
	uris: List<android.net.Uri>,
	viewModel: NativeTimelineViewModel,
) {
	for (uri in uris) {
		val rawName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
			if (cursor.moveToFirst()) cursor.getString(0) else null
		}
		val name = nativeAttachmentName(rawName)
		val mime = context.contentResolver.getType(uri)
		val imageMediaType = mime?.takeIf { it in NativeSessionDetailActivity.IMAGE_MEDIA_TYPES }
		val stream = context.contentResolver.openInputStream(uri) ?: continue
		viewModel.addAttachment(name, imageMediaType, stream)
	}
}

internal fun nativeImageExtension(mediaType: String?): String = when (mediaType) {
	"image/jpeg" -> "jpg"
	"image/webp" -> "webp"
	"image/gif" -> "gif"
	else -> "png"
}

internal fun nativeAttachmentName(raw: String?): String {
	val leaf = raw?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
	val cleaned = buildString(leaf.length) {
		for (char in leaf) append(if (char.isISOControl()) '_' else char)
	}.trim().take(256)
	return cleaned.ifBlank { "attachment" }
}

internal class NativeTimelineViewModelFactory(
	private val context: Context,
	private val config: NativeConnectionConfig,
	private val sessionId: String,
	private val composerStore: NativeComposerStore,
	private val initialRunning: Boolean = false,
	private val onRequestTunnelRepair: (suspend () -> Boolean)? = null,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeTimelineViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeTimelineViewModel(
			HybridNativeSessionApi(config),
			sessionId,
			composerStore,
			NativeNotificationController(context, sessionId),
			NativeReadCacheProvider.forConnection(context, config.storageNamespace()),
			initialRunning = initialRunning,
			onRequestTunnelRepair = onRequestTunnelRepair,
		) as T
	}
}
