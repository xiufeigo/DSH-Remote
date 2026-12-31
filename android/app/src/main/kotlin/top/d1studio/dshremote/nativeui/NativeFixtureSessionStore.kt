package top.d1studio.dshremote.nativeui

import android.content.Context
import android.webkit.CookieManager
import top.d1studio.dshremote.CertPin
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.ProfileStore

/** Isolated fixture adapter. Production activities are non-exported; adb entry exists only in debug. */
internal object NativeFixtureSessionStore {
	private const val FIXTURE_NODE_ID = "native-readonly-isolated-fixture"

	fun seed(context: Context, config: NativeConnectionConfig) {
		require(!config.systemTrustAllowed()) { "Fixture seeding requires explicit isolated configuration" }
		val prefs = context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
		val node = ProfileStore.DirectNode().apply {
			id = FIXTURE_NODE_ID
			name = "Native isolated fixture"
			url = config.baseUrl.toString()
		}
		ProfileStore.upsertDirect(prefs, node)
		val pinKey = CertPin.HOST_PREFIX + CertPin.hostLabel(config.baseUrl.host, config.baseUrl.port)
		val committed = prefs.edit()
			.putString(NativeExistingSessionResolver.KEY_LAST_KIND, NativeExistingSessionResolver.KIND_DIRECT)
			.putString(NativeExistingSessionResolver.KEY_LAST_ID, node.id)
			.putString(ProfileStore.KEY_DIRECT_ACTIVE, node.id)
			.putString(pinKey, config.certificateSha256())
			.commit()
		if (!committed) {
			throw NativeApiException("fixture-store-failed", null, "Unable to seed isolated fixture preferences")
		}
		try {
			val cookies = CookieManager.getInstance()
			cookies.setCookie(
				config.baseUrl.toString(),
				"${config.cookieHeader()}; Path=/; HttpOnly; Secure; SameSite=Strict",
			)
			cookies.flush()
			val restored = cookies.getCookie(config.baseUrl.toString()).orEmpty()
			if (!restored.contains(config.cookieHeader())) {
				throw NativeApiException("fixture-store-failed", null, "Unable to seed isolated fixture Cookie")
			}
		} catch (error: NativeApiException) {
			throw error
		} catch (_: Throwable) {
			throw NativeApiException("fixture-store-failed", null, "Unable to initialize isolated fixture Cookie store")
		}
	}
}
