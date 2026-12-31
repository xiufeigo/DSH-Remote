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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.glassspike.GlassMode
import java.io.File

class NativeSettingsActivity : ComponentActivity() {
	private lateinit var preferences: NativeNotificationPreferences
	private lateinit var appearancePreferences: NativeAppearancePreferences
	private var notificationSettings by mutableStateOf(NativeNotificationSettings())
	private var notificationSystemStatus by mutableStateOf("检查中…")
	private var activeCategory by mutableStateOf<NativeSettingsCategory?>(null)
	private var debugGlassOverride: GlassMode? = null
	private var gatewayUrlString: String = ""
	private var friendlyServerName: String = "当前服务器"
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
		appearancePreferences = NativeAppearancePreferences(this)
		notificationSettings = preferences.snapshot()
		appearancePreferences.snapshot()
		debugGlassOverride = if (BuildConfig.DEBUG) {
			GlassMode.parse(intent.getStringExtra(NativeSessionsActivity.EXTRA_GLASS_MODE))
		} else {
			null
		}
		enableEdgeToEdge()
		requestPeakDisplayRefreshRate(this)
		val specializationEnabled = intent.getBooleanExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED, true)
		val config = try {
			NativeConnectionIntentResolver.resolve(this, intent)
		} catch (error: NativeApiException) {
			setContent {
				val appearanceSettings by NativeAppearancePreferences.settingsFlow.collectAsState()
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
					NativeConfigurationErrorScreen(
						message = "请先连接服务器再打开设置。(${error.code})",
						onOpenWebView = ::openWebView,
					)
				}
			}
			return
		}
		gatewayUrlString = config.baseUrl.toString()
		friendlyServerName = loadNativeServerSnapshot(this, gatewayUrlString).currentName
		val initialSignedIn = intent.getBooleanExtra(EXTRA_INITIAL_ACCOUNT_SIGNED_IN, false)
		val initialAccountName = intent.getStringExtra(EXTRA_INITIAL_ACCOUNT_NAME)
		val initialAccountContact = intent.getStringExtra(EXTRA_INITIAL_ACCOUNT_CONTACT)
		val viewModel = ViewModelProvider(
			this,
			NativeSettingsViewModelFactory(
				config,
				NativeComposerStore(File(File(filesDir, "native-composer"), config.storageNamespace())),
				accountCache = NativeAccountSnapshotCache(File(filesDir, "native-account-cache")),
				initialSignedIn = initialSignedIn,
				initialAccountName = initialAccountName,
				initialAccountContact = initialAccountContact,
			),
		).get(NativeSettingsViewModel::class.java)
		setContent {
			val appearanceSettings by NativeAppearancePreferences.settingsFlow.collectAsState()
			val state by viewModel.state.collectAsState()
			val effectiveGlassMode = debugGlassOverride ?: appearanceSettings.glassMode
			val darkTheme = when (appearanceSettings.themeMode) {
				DshThemeMode.LIGHT -> false
				DshThemeMode.DARK -> true
				DshThemeMode.SYSTEM -> isSystemInDarkTheme()
			}
			val isTablet = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 768
			BackHandler(enabled = (state.hostSettingsDetailOpen && !state.hostSettingsSaving) || (!isTablet && activeCategory != null)) {
				when {
					state.hostSettingsDetailOpen && !state.hostSettingsSaving -> viewModel.closeHostSettings()
					!isTablet && activeCategory != null -> activeCategory = null
				}
			}
			DshTheme(
				darkTheme = darkTheme,
				specializationEnabled = specializationEnabled,
				glassMode = effectiveGlassMode,
				glassShimmer = appearanceSettings.glassShimmer,
			) {
				if (isTablet) {
					NativeTabletSettingsModal(
						state = state,
						friendlyServerName = friendlyServerName,
						notifications = notificationSettings,
						notificationSystemStatus = notificationSystemStatus,
						appearance = appearanceSettings.copy(glassMode = effectiveGlassMode),
						fullScreenHost = true,
						onDismiss = { finish() },
						onOpenConnectionSettings = ::openConnectionSettings,
						onOpenWebView = ::openWebView,
						onOpenSystemNotificationSettings = ::openSystemNotificationSettings,
						onNotificationsEnabledChange = ::setNotificationsEnabled,
						onApprovalsChange = { preferences.setApprovals(it); refreshNotificationState() },
						onQuestionsChange = { preferences.setQuestions(it); refreshNotificationState() },
						onTurnCompletionChange = { preferences.setTurnCompletion(it); refreshNotificationState() },
						onThemeModeChange = { appearancePreferences.setThemeMode(it) },
						onChatFontSizeChange = { appearancePreferences.setChatFontSizeSp(it) },
						onCodeFontSizeChange = { appearancePreferences.setCodeFontSizeSp(it) },
						onTerminalFontSizeChange = { appearancePreferences.setTerminalFontSizeSp(it) },
						onShowCodeWorkViewChange = { appearancePreferences.setShowCodeWorkView(it) },
						onDefaultAgentPresetChange = {
							appearancePreferences.setDefaultAgentPreset(it)
							viewModel.setAgentPresetHostDefault(it)
						},
						onDefaultPermissionPresetChange = { appearancePreferences.setDefaultPermissionPreset(it) },
						onBusySendBehaviorChange = { appearancePreferences.setBusySendBehavior(it) },
						onSessionLogUploadChange = viewModel::setSessionLogUpload,
						onGlassModeChange = ::setGlassMode,
						onGlassShimmerChange = ::setGlassShimmer,
						onRefreshModels = viewModel::refreshModelsSettings,
						onDiscoverModels = viewModel::discoverModels,
						onSaveProvider = viewModel::saveProviderEditor,
						onCreateCustomProvider = viewModel::createCustomProviderFull,
						onDeleteProvider = viewModel::deleteProviderProfile,
						onSaveAuxiliary = viewModel::saveAuxiliaryPreference,
						onClearModelsNotice = viewModel::clearModelsNotice,
						onOpenRecovery = ::openRecovery,
						onOpenHostSettings = viewModel::openHostSettings,
						onCloseHostSettings = viewModel::closeHostSettings,
						onRefreshHostSettings = viewModel::refreshHostSettingsDetail,
						onSaveHostSetting = viewModel::saveHostSetting,
						onResetHostSetting = viewModel::resetHostSetting,
						onReadAgentPresetSource = viewModel::readAgentPresetSource,
						onStartModeDraft = ::startModeDraftAndFinish,
						onTogglePresetChatEnabled = viewModel::setAgentPresetChatEnabled,
						onTogglePresetLegacyEnabled = viewModel::setAgentPresetLegacyEnabled,
					)
				} else {
					NativeSettingsScreen(
						state = state,
						friendlyServerName = friendlyServerName,
						activeCategory = activeCategory,
						notifications = notificationSettings,
						notificationSystemStatus = notificationSystemStatus,
						appearance = appearanceSettings.copy(glassMode = effectiveGlassMode),
						onOpenCategory = { activeCategory = it },
						onBack = {
							when {
								state.hostSettingsDetailOpen -> viewModel.closeHostSettings()
								activeCategory != null -> activeCategory = null
								else -> finish()
							}
						},
						onRefresh = { if (state.hostSettingsDetailOpen) viewModel.refreshHostSettingsDetail() else viewModel.refresh() },
						onOpenConnectionSettings = ::openConnectionSettings,
						onOpenWebView = ::openWebView,
						onOpenSystemNotificationSettings = ::openSystemNotificationSettings,
						onNotificationsEnabledChange = ::setNotificationsEnabled,
						onApprovalsChange = { preferences.setApprovals(it); refreshNotificationState() },
						onQuestionsChange = { preferences.setQuestions(it); refreshNotificationState() },
						onTurnCompletionChange = { preferences.setTurnCompletion(it); refreshNotificationState() },
						onThemeModeChange = { appearancePreferences.setThemeMode(it) },
						onChatFontSizeChange = { appearancePreferences.setChatFontSizeSp(it) },
						onCodeFontSizeChange = { appearancePreferences.setCodeFontSizeSp(it) },
						onTerminalFontSizeChange = { appearancePreferences.setTerminalFontSizeSp(it) },
						onShowCodeWorkViewChange = { appearancePreferences.setShowCodeWorkView(it) },
						onDefaultAgentPresetChange = {
							appearancePreferences.setDefaultAgentPreset(it)
							viewModel.setAgentPresetHostDefault(it)
						},
						onDefaultPermissionPresetChange = { appearancePreferences.setDefaultPermissionPreset(it) },
						onBusySendBehaviorChange = { appearancePreferences.setBusySendBehavior(it) },
						onSessionLogUploadChange = viewModel::setSessionLogUpload,
						onGlassModeChange = ::setGlassMode,
						onGlassShimmerChange = ::setGlassShimmer,
						onSignOutAccount = viewModel::signOutAccount,
						onSaveCredential = viewModel::saveCredential,
						onRemoveCredential = viewModel::removeCredential,
						onSaveCustomProvider = viewModel::saveCustomProvider,
						onRemoveCustomProvider = viewModel::removeCustomProvider,
						onRefreshModels = viewModel::refreshModelsSettings,
						onDiscoverModels = viewModel::discoverModels,
						onSaveProvider = viewModel::saveProviderEditor,
						onCreateCustomProvider = viewModel::createCustomProviderFull,
						onDeleteProvider = viewModel::deleteProviderProfile,
						onSaveAuxiliary = viewModel::saveAuxiliaryPreference,
						onClearModelsNotice = viewModel::clearModelsNotice,
						onOpenRecovery = ::openRecovery,
						onOpenHostSettings = viewModel::openHostSettings,
						onCloseHostSettings = viewModel::closeHostSettings,
						onRefreshHostSettings = viewModel::refreshHostSettingsDetail,
						onSaveHostSetting = viewModel::saveHostSetting,
						onResetHostSetting = viewModel::resetHostSetting,
						onReadAgentPresetSource = viewModel::readAgentPresetSource,
						onStartModeDraft = ::startModeDraftAndFinish,
					)
				}
			}
		}
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (hasFocus) requestPeakDisplayRefreshRate(this)
	}

	override fun onResume() {
		super.onResume()
		if (::preferences.isInitialized) refreshNotificationState()
		if (::appearancePreferences.isInitialized) appearancePreferences.snapshot()
		if (gatewayUrlString.isNotEmpty()) {
			friendlyServerName = loadNativeServerSnapshot(this, gatewayUrlString).currentName
		}
	}

	private fun setGlassMode(mode: GlassMode) {
		debugGlassOverride = null
		appearancePreferences.setGlassMode(mode)
	}

	private fun setGlassShimmer(enabled: Boolean) {
		appearancePreferences.setGlassShimmer(enabled)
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
		startActivity(Intent(this, NativeSessionsActivity::class.java).apply {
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

	private fun startModeDraftAndFinish() {
		setResult(
			RESULT_OK,
			Intent()
				.putExtra(RESULT_EXTRA_DRAFT_PROMPT, "帮我创建一个自定义会话模式。")
				.putExtra(RESULT_EXTRA_DRAFT_PRESET, "ptc"),
		)
		finish()
	}

	companion object {
		const val EXTRA_INITIAL_ACCOUNT_SIGNED_IN = "native_settings_initial_account_signed_in"
		const val EXTRA_INITIAL_ACCOUNT_NAME = "native_settings_initial_account_name"
		const val EXTRA_INITIAL_ACCOUNT_CONTACT = "native_settings_initial_account_contact"
		const val RESULT_EXTRA_DRAFT_PROMPT = "native_settings_result_draft_prompt"
		const val RESULT_EXTRA_DRAFT_PRESET = "native_settings_result_draft_preset"
	}

	private fun openWebView() {
		startActivity(Intent(this, MainActivity::class.java).apply {
			action = MainActivity.ACTION_OPEN_WEBVIEW
			if (gatewayUrlString.isNotEmpty()) {
				putExtra(MainActivity.EXTRA_NATIVE_GATEWAY_URL, gatewayUrlString)
			}
		})
	}
}

private class NativeSettingsViewModelFactory(
	private val config: NativeConnectionConfig,
	private val composerStore: NativeComposerStore,
	private val accountCache: NativeAccountSnapshotCache? = null,
	private val initialSignedIn: Boolean = false,
	private val initialAccountName: String? = null,
	private val initialAccountContact: String? = null,
) : ViewModelProvider.Factory {
	override fun <T : ViewModel> create(modelClass: Class<T>): T {
		require(modelClass.isAssignableFrom(NativeSettingsViewModel::class.java)) { "Unknown ViewModel type" }
		@Suppress("UNCHECKED_CAST")
		return NativeSettingsViewModel(
			HybridNativeSessionApi(config),
			composerStore,
			config,
			initialAccountSignedIn = initialSignedIn,
			initialAccountName = initialAccountName,
			initialAccountContact = initialAccountContact,
			accountCache = accountCache,
			accountCacheNamespace = config.storageNamespace(),
		) as T
	}
}
