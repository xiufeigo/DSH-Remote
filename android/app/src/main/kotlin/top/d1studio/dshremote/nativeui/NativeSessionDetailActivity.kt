package top.d1studio.dshremote.nativeui

import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.designsystem.DshTheme
import java.io.File

class NativeSessionDetailActivity : ComponentActivity() {
	private var nativeViewModel: NativeTimelineViewModel? = null
	private var nativeGatewayUrl: String = ""
	private var streamNotificationsAllowed = true
	private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
		val viewModel = nativeViewModel ?: return@registerForActivityResult
		for (uri in uris) {
			val rawName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
				if (cursor.moveToFirst()) cursor.getString(0) else null
			}
			val name = attachmentName(rawName)
			val mime = contentResolver.getType(uri)
			val imageMediaType = mime?.takeIf { it in IMAGE_MEDIA_TYPES }
			val stream = contentResolver.openInputStream(uri) ?: continue
			viewModel.addAttachment(name, imageMediaType, stream)
		}
	}
	private var pendingImageSave: NativePendingImageSave? = null
	private var pendingWorkspaceFileSave: NativeWorkspaceFileEntry? = null
	private val workspaceFileSaver = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		val pending = pendingWorkspaceFileSave ?: return@registerForActivityResult
		pendingWorkspaceFileSave = null
		val uri = result.data?.data
		if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
		try {
			val output = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("No output stream")
			nativeViewModel?.saveWorkspaceFile(pending, output) ?: output.close()
		} catch (_: Exception) {
			Toast.makeText(this, "File save failed", Toast.LENGTH_SHORT).show()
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
			Toast.makeText(this, "Image saved", Toast.LENGTH_SHORT).show()
		} catch (_: Exception) {
			Toast.makeText(this, "Image save failed", Toast.LENGTH_SHORT).show()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!BuildConfig.NATIVE_UI_ENABLED) {
			finish()
			return
		}
		enableEdgeToEdge()
		onBackPressedDispatcher.addCallback(this) {
			if (nativeViewModel?.state?.value?.workspaceFilesVisible == true) {
				nativeViewModel?.closeWorkspaceFiles()
			} else {
				openSessionList()
			}
		}
		val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
		val fallbackTitle = intent.getStringExtra(EXTRA_SESSION_TITLE)?.takeIf { it.isNotBlank() } ?: sessionId
		val specializationEnabled = intent.getBooleanExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED, true)
		val config = try {
			if (!SESSION_ID_PATTERN.matches(sessionId)) {
				throw NativeApiException("invalid-session-id", 400, "Invalid session id")
			}
			NativeConnectionIntentResolver.resolve(this, intent)
		} catch (error: NativeApiException) {
			setContent {
				DshTheme(specializationEnabled = specializationEnabled) {
					NativeConfigurationErrorScreen(
						message = "Connect a gateway in the existing App and open a valid Native session. (${error.code})",
						onOpenWebView = ::openWebView,
					)
				}
			}
			return
		}
		nativeGatewayUrl = config.baseUrl.toString()
		val viewModel = ViewModelProvider(
			this,
			NativeTimelineViewModelFactory(
				applicationContext,
				config,
				sessionId,
				NativeComposerStore(File(File(filesDir, "native-composer"), config.storageNamespace())),
			),
		).get(NativeTimelineViewModel::class.java)
		nativeViewModel = viewModel
		setContent {
			val state by viewModel.state.collectAsState()
			DshTheme(specializationEnabled = specializationEnabled) {
				NativeTimelineScreen(
					fallbackTitle = fallbackTitle,
					state = state,
					onBack = ::openSessionList,
					onRefresh = viewModel::refresh,
					onOpenWebView = ::openWebView,
					onOpenConnectionSettings = ::openConnectionSettings,
					onToggleWorkspaceFiles = viewModel::toggleWorkspaceFiles,
					onWorkspaceFilesRetry = viewModel::retryWorkspaceFiles,
					onWorkspaceFilesUp = viewModel::workspaceFilesUp,
					onOpenWorkspaceDirectory = viewModel::openWorkspaceDirectory,
					onSaveWorkspaceFile = ::saveWorkspaceFile,
					onDraftChange = viewModel::updateDraft,
					onSend = viewModel::sendPrompt,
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
					onLoadImage = viewModel::loadImage,
					onSaveImage = ::saveImage,
				)
			}
		}
	}

	override fun onResume() {
		super.onResume()
		streamNotificationsAllowed = true
		nativeViewModel?.onNotificationForeground()
	}

	override fun onPause() {
		if (streamNotificationsAllowed) nativeViewModel?.onNotificationBackground()
		super.onPause()
	}

	private fun saveWorkspaceFile(file: NativeWorkspaceFileEntry) {
		if (file.type != "file" || file.size == null || file.size !in 0..NATIVE_WORKSPACE_FILE_MAX_BYTES ||
			nativeViewModel?.state?.value?.savingWorkspaceFilePath != null) return
		pendingWorkspaceFileSave = file
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
			addCategory(Intent.CATEGORY_OPENABLE)
			type = "application/octet-stream"
			putExtra(Intent.EXTRA_TITLE, attachmentName(file.name))
		}
		workspaceFileSaver.launch(intent)
	}

	private fun saveImage(attachment: NativeTimelineAttachment, bytes: ByteArray) {
		pendingImageSave = NativePendingImageSave(attachment, bytes)
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
			addCategory(Intent.CATEGORY_OPENABLE)
			type = attachment.mediaType ?: "application/octet-stream"
			putExtra(Intent.EXTRA_TITLE, attachmentName(attachment.name ?: "harness-image.${imageExtension(attachment.mediaType)}"))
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
		startActivity(Intent(this, MainActivity::class.java).apply {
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
				addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
			},
		)
		finish()
	}

	companion object {
		const val EXTRA_SESSION_ID = "native_session_id"
		const val EXTRA_SESSION_TITLE = "native_session_title"
		private val SESSION_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
		private val IMAGE_MEDIA_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
	}
}

private data class NativePendingImageSave(val attachment: NativeTimelineAttachment, val bytes: ByteArray)

private fun imageExtension(mediaType: String?): String = when (mediaType) {
	"image/jpeg" -> "jpg"
	"image/webp" -> "webp"
	"image/gif" -> "gif"
	else -> "png"
}

private fun attachmentName(raw: String?): String {
	val leaf = raw?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
	val cleaned = buildString(leaf.length) {
		for (char in leaf) append(if (char.isISOControl()) '_' else char)
	}.trim().take(256)
	return cleaned.ifBlank { "attachment" }
}

private class NativeTimelineViewModelFactory(
	private val context: Context,
	private val config: NativeConnectionConfig,
	private val sessionId: String,
	private val composerStore: NativeComposerStore,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeTimelineViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeTimelineViewModel(
			OkHttpNativeSessionApi(config),
			sessionId,
			composerStore,
			NativeNotificationController(context, sessionId),
			NativeReadCacheProvider.forConnection(context, config.storageNamespace()),
		) as T
	}
}
