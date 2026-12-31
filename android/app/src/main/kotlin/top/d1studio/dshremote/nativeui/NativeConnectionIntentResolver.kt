package top.d1studio.dshremote.nativeui

import android.content.Context
import android.content.Intent
import org.json.JSONObject

/** Shared launch/config resolution; isolated fixture files are consumed once and then deleted. */
internal object NativeConnectionIntentResolver {
	private const val MAX_FIXTURE_FILE_BYTES = 16_384L
	private val fixtureKeys = listOf(
		NativeSessionsActivity.EXTRA_BASE_URL,
		NativeSessionsActivity.EXTRA_DEVICE_COOKIE,
		NativeSessionsActivity.EXTRA_CERT_SHA256,
	)

	fun resolve(context: Context, intent: Intent): NativeConnectionConfig {
		val fixtureFile = intent.getStringExtra(NativeSessionsActivity.EXTRA_FIXTURE_FILE)
		if (fixtureFile != null) {
			val config = resolveFixtureFile(context, fixtureFile)
			intent.removeExtra(NativeSessionsActivity.EXTRA_FIXTURE_FILE)
			return config
		}
		val explicitFixture = fixtureKeys.any(intent::hasExtra)
		if (!explicitFixture) return NativeExistingSessionResolver(context).resolve()
		val config = NativeConnectionConfig.create(
			rawBaseUrl = intent.getStringExtra(NativeSessionsActivity.EXTRA_BASE_URL).orEmpty(),
			rawCookie = intent.getStringExtra(NativeSessionsActivity.EXTRA_DEVICE_COOKIE).orEmpty(),
			rawCertificateSha256 = intent.getStringExtra(NativeSessionsActivity.EXTRA_CERT_SHA256).orEmpty(),
		)
		if (intent.getBooleanExtra(NativeSessionsActivity.EXTRA_SEED_EXISTING_SESSION, false)) {
			NativeFixtureSessionStore.seed(context, config)
		}
		return config
	}

	private fun resolveFixtureFile(context: Context, fileName: String): NativeConnectionConfig {
		if (!Regex("[A-Za-z0-9._~-]{1,128}").matches(fileName)) {
			throw NativeApiException("invalid-fixture-file", null, "Invalid isolated fixture file name")
		}
		val config = try {
			val file = context.getFileStreamPath(fileName)
			if (!file.isFile || file.length() <= 0L || file.length() > MAX_FIXTURE_FILE_BYTES) {
				throw NativeApiException("invalid-fixture-file", null, "Isolated fixture file is missing or too large")
			}
			val json = JSONObject(file.readText(Charsets.UTF_8))
			NativeConnectionConfig.create(
				rawBaseUrl = json.getString("baseUrl"),
				rawCookie = json.getString("cookie"),
				rawCertificateSha256 = json.getString("certificateSha256"),
			)
		} catch (error: NativeApiException) {
			throw error
		} catch (_: Throwable) {
			throw NativeApiException("invalid-fixture-file", null, "Unable to read isolated fixture file")
		}
		NativeFixtureSessionStore.seed(context, config)
		if (!context.deleteFile(fileName)) {
			throw NativeApiException("fixture-store-failed", null, "Unable to delete imported isolated fixture file")
		}
		return config
	}

	fun copyFixtureExtras(source: Intent, destination: Intent) {
		for (key in fixtureKeys) {
			if (source.hasExtra(key)) destination.putExtra(key, source.getStringExtra(key))
		}
		if (source.hasExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED)) {
			destination.putExtra(
				NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED,
				source.getBooleanExtra(NativeSessionsActivity.EXTRA_SPECIALIZATION_ENABLED, true),
			)
		}
		if (source.hasExtra(NativeSessionsActivity.EXTRA_GLASS_MODE)) {
			destination.putExtra(
				NativeSessionsActivity.EXTRA_GLASS_MODE,
				source.getStringExtra(NativeSessionsActivity.EXTRA_GLASS_MODE),
			)
		}
	}
}
