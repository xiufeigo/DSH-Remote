package top.d1studio.dshremote.nativeui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.designsystem.DshTheme
import java.io.File

class NativeSettingsActivity : ComponentActivity() {
	private lateinit var preferences: NativeNotificationPreferences
	private var notificationSettings by mutableStateOf(NativeNotificationSettings())
	private var notificationSystemStatus by mutableStateOf("Checking...")
	private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		if (granted && NativeNotificationAvailability.canNotify(this)) {
			preferences.setEnabled(true)
		}
		refreshNotificationState()
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!BuildConfig.NATIVE_UI_ENABLED) {
			finish()
			return
		}
		preferences = NativeNotificationPreferences(this)
		notificationSettings = preferences.snapshot()
		enableEdgeToEdge()
		val specializationEnabled = intent.getBooleanExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED, true)
		val config = try {
			NativeConnectionIntentResolver.resolve(this, intent)
		} catch (error: NativeApiException) {
			setContent {
				DshTheme(specializationEnabled = specializationEnabled) {
					NativeConfigurationErrorScreen(
						message = "Connect a gateway in the existing App before opening Native settings. (${error.code})",
						onOpenWebView = ::openWebView,
					)
				}
			}
			return
		}
		val viewModel = ViewModelProvider(
			this,
			NativeSettingsViewModelFactory(
				config,
				NativeComposerStore(File(File(filesDir, "native-composer"), config.storageNamespace())),
			),
		).get(NativeSettingsViewModel::class.java)
		setContent {
			val state by viewModel.state.collectAsState()
			BackHandler(enabled = state.hostSettingsDetailOpen && !state.hostSettingsSaving) {
				viewModel.closeHostSettings()
			}
			DshTheme(specializationEnabled = specializationEnabled) {
				NativeSettingsScreen(
					state = state,
					notifications = notificationSettings,
					notificationSystemStatus = notificationSystemStatus,
					onBack = { if (state.hostSettingsDetailOpen) viewModel.closeHostSettings() else finish() },
					onRefresh = { if (state.hostSettingsDetailOpen) viewModel.refreshHostSettingsDetail() else viewModel.refresh() },
					onOpenConnectionSettings = ::openConnectionSettings,
					onOpenWebView = ::openWebView,
					onOpenSystemNotificationSettings = ::openSystemNotificationSettings,
					onNotificationsEnabledChange = ::setNotificationsEnabled,
					onApprovalsChange = { preferences.setApprovals(it); refreshNotificationState() },
					onQuestionsChange = { preferences.setQuestions(it); refreshNotificationState() },
					onTurnCompletionChange = { preferences.setTurnCompletion(it); refreshNotificationState() },
					onOpenRecovery = ::openRecovery,
					onOpenHostSettings = viewModel::openHostSettings,
					onCloseHostSettings = viewModel::closeHostSettings,
					onRefreshHostSettings = viewModel::refreshHostSettingsDetail,
					onSaveHostSetting = viewModel::saveHostSetting,
				)
			}
		}
	}

	override fun onResume() {
		super.onResume()
		if (::preferences.isInitialized) refreshNotificationState()
	}

	private fun setNotificationsEnabled(enabled: Boolean) {
		if (!enabled) {
			preferences.setEnabled(false)
			refreshNotificationState()
			return
		}
		if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
			notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
			return
		}
		if (!NativeNotificationAvailability.canNotify(this)) {
			openSystemNotificationSettings()
			return
		}
		preferences.setEnabled(true)
		refreshNotificationState()
	}

	private fun refreshNotificationState() {
		notificationSettings = preferences.snapshot()
		notificationSystemStatus = NativeNotificationAvailability.status(this)
	}

	private fun openSystemNotificationSettings() {
		val settings = if (Build.VERSION.SDK_INT >= 26) {
			Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
		} else {
			Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
		}
		startActivity(settings)
	}

	private fun openConnectionSettings() {
		startActivity(Intent(this, MainActivity::class.java).apply {
			action = MainActivity.ACTION_OPEN_SETTINGS
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		})
	}

	private fun openRecovery(entry: NativeRecoveryEntry) {
		val detail = Intent(this, NativeSessionDetailActivity::class.java).apply {
			putExtra(NativeSessionDetailActivity.EXTRA_SESSION_ID, entry.sessionId)
			putExtra(NativeSessionDetailActivity.EXTRA_SESSION_TITLE, entry.sessionTitle)
		}
		NativeConnectionIntentResolver.copyFixtureExtras(intent, detail)
		startActivity(detail)
	}

	private fun openWebView() {
		startActivity(Intent(this, MainActivity::class.java).apply {
			action = MainActivity.ACTION_OPEN_WEBVIEW
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		})
		finish()
	}
}

private class NativeSettingsViewModelFactory(
	private val config: NativeConnectionConfig,
	private val composerStore: NativeComposerStore,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeSettingsViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeSettingsViewModel(OkHttpNativeSessionApi(config), composerStore, config) as T
	}
}
