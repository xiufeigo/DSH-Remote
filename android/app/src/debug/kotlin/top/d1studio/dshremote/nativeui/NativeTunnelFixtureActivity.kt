package top.d1studio.dshremote.nativeui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.json.JSONObject
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.CertPin
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.ProfileStore

/** Debug-only private-file bootstrap for a real isolated frpc visitor; secrets never enter adb arguments. */
class NativeTunnelFixtureActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!BuildConfig.NATIVE_UI_ENABLED) {
			finish()
			return
		}
		try {
			seedTunnelFromPrivateFile()
			startActivity(Intent(this, MainActivity::class.java).apply {
				addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
			})
			finish()
		} catch (error: Exception) {
			val code = (error as? NativeApiException)?.code ?: "invalid-fixture-file"
			setContent {
				NativeConfigurationErrorScreen(
					message = "Unable to import the isolated real-frpc visitor configuration. ($code)",
					onOpenWebView = {
						startActivity(Intent(this, MainActivity::class.java))
						finish()
					},
				)
			}
		}
	}

	private fun seedTunnelFromPrivateFile() {
		val fileName = intent.getStringExtra(NativeSessionsActivity.EXTRA_FIXTURE_FILE).orEmpty()
		if (!Regex("[A-Za-z0-9._~-]{1,128}").matches(fileName)) {
			throw NativeApiException("invalid-fixture-file", null, "Invalid fixture file name")
		}
		val file = getFileStreamPath(fileName)
		if (!file.isFile || file.length() <= 0L || file.length() > MAX_FIXTURE_BYTES) {
			throw NativeApiException("invalid-fixture-file", null, "Fixture file missing or too large")
		}
		val json = try {
			JSONObject(file.readText(Charsets.UTF_8))
		} catch (_: Throwable) {
			throw NativeApiException("invalid-fixture-file", null, "Invalid fixture JSON")
		}
		val fingerprint = json.getString("fingerprint").replace(":", "").lowercase()
		val bindPort = json.getInt("bindPort")
		val profile = ProfileStore.Profile().apply {
			id = FIXTURE_PROFILE_ID
			name = "Native real frpc isolated fixture"
			serverAddr = json.getString("serverAddr")
			serverPort = json.getInt("serverPort")
			authToken = json.getString("authToken")
			secretKey = json.getString("secretKey")
			tunnelName = json.getString("tunnelName")
			mode = "stcp"
			pcMode = "stcp"
			strategy = "relay"
			this.fingerprint = fingerprint
			this.bindPort = bindPort
		}
		if (!profile.isValid || bindPort !in 1..65535 || !Regex("[0-9a-f]{64}").matches(fingerprint)) {
			throw NativeApiException("invalid-fixture-file", null, "Invalid visitor configuration")
		}
		val prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
		ProfileStore.upsert(prefs, profile)
		ProfileStore.setActiveId(prefs, profile.id)
		val committed = prefs.edit()
			.putString(NativeExistingSessionResolver.KEY_LAST_KIND, NativeExistingSessionResolver.KIND_TUNNEL)
			.putString(NativeExistingSessionResolver.KEY_LAST_ID, profile.id)
			.putInt(ProfileStore.KEY_BOUND_PORT, bindPort)
			.putString(ProfileStore.KEY_TUNNEL_PROFILE, profile.id)
			.putString(CertPin.profileKey(profile.id), fingerprint)
			.commit()
		if (!committed) throw NativeApiException("fixture-store-failed", null, "Unable to persist visitor profile")
		if (!deleteFile(fileName)) throw NativeApiException("fixture-store-failed", null, "Unable to delete imported visitor file")
	}

	companion object {
		private const val FIXTURE_PROFILE_ID = "native-real-frpc-isolated-fixture"
		private const val MAX_FIXTURE_BYTES = 16_384L
	}
}
