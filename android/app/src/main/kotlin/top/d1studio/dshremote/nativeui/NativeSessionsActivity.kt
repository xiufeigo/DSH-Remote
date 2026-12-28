package top.d1studio.dshremote.nativeui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.designsystem.DshTheme

/** MainActivity is the sole production launcher; the debug overlay also permits explicit fixture launches. */
class NativeSessionsActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!BuildConfig.NATIVE_UI_ENABLED) {
			finish()
			return
		}
		enableEdgeToEdge()
		val specializationEnabled = intent.getBooleanExtra(EXTRA_SPECIALIZATION_ENABLED, true)
		val config = try {
			NativeConnectionIntentResolver.resolve(this, intent)
		} catch (error: NativeApiException) {
			setContent {
				DshTheme(specializationEnabled = specializationEnabled) {
					NativeConfigurationErrorScreen(
						message = "Connect a gateway in this debug App's existing MainActivity first, or start with an isolated " +
							"fixture URL, device Cookie and SHA-256 pin. (${error.code})",
						onOpenWebView = ::openWebView,
					)
				}
			}
			return
		}
		val viewModel = ViewModelProvider(this, NativeSessionsViewModelFactory(applicationContext, config))
			.get(NativeSessionsViewModel::class.java)
		setContent {
			val state by viewModel.state.collectAsState()
			DshTheme(specializationEnabled = specializationEnabled) {
				NativeSessionsScreen(
					state = state,
					onRefresh = viewModel::refresh,
					onQueryChange = viewModel::onQueryChange,
					onOpenWebView = ::openWebView,
					onOpenConnectionSettings = ::openConnectionSettings,
					onOpenSettings = ::openSettings,
					onOpenSession = ::openSession,
					onToggleCreateSession = viewModel::toggleCreateSession,
					onCreateCwdChange = viewModel::onCreateCwdChange,
					onCreateSession = viewModel::createSession,
					onToggleDirectoryBrowser = viewModel::toggleDirectoryBrowser,
					onBrowseDirectory = viewModel::browseDirectories,
					onSelectDirectory = viewModel::selectDirectory,
					onToggleHiddenDirectories = viewModel::toggleHiddenDirectories,
				)
			}
		}
	}

	private fun openSession(session: NativeSessionSummary) {
		val detail = Intent(this, NativeSessionDetailActivity::class.java).apply {
			putExtra(NativeSessionDetailActivity.EXTRA_SESSION_ID, session.id)
			putExtra(NativeSessionDetailActivity.EXTRA_SESSION_TITLE, session.displayTitle)
		}
		NativeConnectionIntentResolver.copyFixtureExtras(intent, detail)
		startActivity(detail)
	}

	private fun openSettings() {
		val settings = Intent(this, NativeSettingsActivity::class.java)
		NativeConnectionIntentResolver.copyFixtureExtras(intent, settings)
		startActivity(settings)
	}

	private fun openConnectionSettings() {
		startActivity(Intent(this, MainActivity::class.java).apply {
			action = MainActivity.ACTION_OPEN_SETTINGS
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		})
	}

	private fun openWebView() {
		startActivity(
			Intent(this, MainActivity::class.java).apply {
				action = MainActivity.ACTION_OPEN_WEBVIEW
				addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
			},
		)
		finish()
	}

	companion object {
		const val EXTRA_BASE_URL = "native_test_base_url"
		const val EXTRA_DEVICE_COOKIE = "native_test_device_cookie"
		const val EXTRA_CERT_SHA256 = "native_test_cert_sha256"
		const val EXTRA_FIXTURE_FILE = "native_test_fixture_file"
		const val EXTRA_SEED_EXISTING_SESSION = "native_test_seed_existing_session"
		const val EXTRA_SPECIALIZATION_ENABLED = "native_specialization_enabled"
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
			OkHttpNativeSessionApi(config),
			NativeReadCacheProvider.forConnection(context, config.storageNamespace()),
		) as T
	}
}
